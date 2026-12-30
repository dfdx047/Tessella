// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Parser ELF32 little-endian (ARM, ET_DYN) tolerante a arquivos malformados.
 *
 * Trabalha direto sobre um [ByteBuffer] (que pode ser um mapeamento de memória de um
 * `libil2cpp.so` de 50+ MB): nada é copiado em bloco, toda leitura passa por checagem de
 * limites e todos os laços têm teto. Nunca lança exceção por entrada ruim: o que não dá
 * para ler vira uma linha em [warnings] e o resultado fica parcial.
 *
 * Endereços são mantidos em `Long` (0..2^32-1) para não sofrer com sinal; offsets de
 * arquivo também. Um buffer maior que 2 GiB não é suportado (limite do `ByteBuffer`).
 */
class Elf32File private constructor(source: ByteBuffer, private val limits: ParseLimits) {

    /** Tetos de parsing; os padrões aguentam um `libil2cpp.so` grande com folga. */
    data class ParseLimits(
        val maxProgramHeaders: Int = 256,
        val maxSections: Int = 4096,
        val maxSymbolsPerTable: Int = 4_000_000,
        val maxDynamicEntries: Int = 4096,
        val maxExidxEntries: Int = 4_000_000,
        val maxNameLength: Int = 4096,
        val maxWarnings: Int = 200,
    )

    class ProgramHeader(
        val type: Long,
        val offset: Long,
        val vaddr: Long,
        val fileSize: Long,
        val memSize: Long,
        val flags: Long,
        val align: Long,
    ) {
        val isLoad get() = type == PT_LOAD
        val isExecutable get() = flags and PF_X != 0L
        val isWritable get() = flags and PF_W != 0L
        val isReadable get() = flags and PF_R != 0L
    }

    class Section(
        val index: Int,
        val name: String,
        val type: Long,
        val flags: Long,
        val addr: Long,
        val offset: Long,
        val size: Long,
        val link: Long,
        val info: Long,
        val entSize: Long,
    ) {
        val isAlloc get() = flags and SHF_ALLOC != 0L
        val isExecutable get() = flags and SHF_EXECINSTR != 0L
        val isWritable get() = flags and SHF_WRITE != 0L
    }

    /**
     * Um símbolo de `.dynsym` ou `.symtab`. [value] é o `st_value` cru (com o bit 0 de Thumb,
     * quando houver); [address] é o endereço sem esse bit.
     */
    class Symbol(
        val name: String,
        val value: Long,
        val size: Long,
        val type: Int,
        val bind: Int,
        val sectionIndex: Int,
        val fromDynsym: Boolean,
    ) {
        val isDefined get() = sectionIndex != SHN_UNDEF
        val isImport get() = !isDefined && name.isNotEmpty()
        val isFunction get() = type == STT_FUNC || type == STT_GNU_IFUNC
        val isObject get() = type == STT_OBJECT || type == STT_TLS || type == STT_COMMON
        val isGlobal get() = bind == STB_GLOBAL || bind == STB_WEAK || bind == STB_GNU_UNIQUE

        /** Só faz sentido para FUNC: bit 0 do valor = código Thumb. */
        val isThumb get() = isFunction && (value and 1L) != 0L
        val address get() = if (isFunction) value and 0xFFFFFFFEL else value

        val typeName: String
            get() = when (type) {
                STT_NOTYPE -> "NOTYPE"
                STT_OBJECT -> "OBJECT"
                STT_FUNC -> "FUNC"
                STT_SECTION -> "SECTION"
                STT_FILE -> "FILE"
                STT_COMMON -> "COMMON"
                STT_TLS -> "TLS"
                STT_GNU_IFUNC -> "IFUNC"
                else -> "TYPE_$type"
            }

        val bindName: String
            get() = when (bind) {
                STB_LOCAL -> "LOCAL"
                STB_GLOBAL -> "GLOBAL"
                STB_WEAK -> "WEAK"
                STB_GNU_UNIQUE -> "UNIQUE"
                else -> "BIND_$bind"
            }

        override fun toString() = "$name@0x${value.toString(16)}($typeName/$bindName)"
    }

    /**
     * Uma entrada de `.ARM.exidx`: [functionAddress] já decodificado do prel31 (sem o bit 0);
     * [thumbHint] é true quando o próprio prel31 trouxe o bit 0 aceso (relocação contra um
     * símbolo Thumb). A maioria dos montadores reloca contra o símbolo da seção, então na
     * prática o modo costuma ficar desconhecido aqui.
     */
    class ExidxEntry(val functionAddress: Long, val thumbHint: Boolean, val cantUnwind: Boolean)

    /** Faixa `[start, end)` em endereço virtual com bytes no arquivo (filesz, não memsz). */
    class AddressRange(val start: Long, val end: Long, val fileOffset: Long) {
        operator fun contains(addr: Long) = addr in start until end
        val size get() = end - start
    }

    private val buf: ByteBuffer = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    private val base: Int = buf.position()
    /** Tamanho em bytes do arquivo visto pelo parser. */
    val length: Long = (buf.limit() - base).toLong()

    private val warningList = ArrayList<String>()
    val warnings: List<String> get() = warningList

    /** True quando o cabeçalho é um ELF32 LE legível; o resto pode estar parcial mesmo assim. */
    var isValid: Boolean = false
        private set
    var elfClass = 0; private set
    var dataEncoding = 0; private set
    var fileType = 0; private set
    var machine = 0; private set
    var entry = 0L; private set
    var flags = 0L; private set
    val isArm get() = machine == EM_ARM

    var programHeaders: List<ProgramHeader> = emptyList(); private set
    var sections: List<Section> = emptyList(); private set
    var dynamicSymbols: List<Symbol> = emptyList(); private set
    var staticSymbols: List<Symbol> = emptyList(); private set
    var needed: List<String> = emptyList(); private set
    var soname: String? = null; private set
    var exidx: List<ExidxEntry> = emptyList(); private set

    /** Ponteiros de DT_INIT/DT_FINI/DT_INIT_ARRAY/DT_FINI_ARRAY (com bit 0 de Thumb). */
    var initFunctions: LongArray = LongArray(0); private set

    /** Faixas executáveis (PT_LOAD com PF_X; sem program headers, seções SHF_EXECINSTR). */
    var codeRanges: List<AddressRange> = emptyList(); private set

    /** Todas as faixas carregáveis com bytes no arquivo (para traduzir vaddr → offset). */
    var loadRanges: List<AddressRange> = emptyList(); private set

    private val dynamicTags = HashMap<Long, Long>()
    private val initArrays = ArrayList<Pair<Long, Long>>()

    init {
        try {
            parseAll()
        } catch (t: Throwable) {
            // Rede de segurança: qualquer surpresa vira aviso, nunca exceção para o chamador.
            if (t is VirtualMachineError && t !is OutOfMemoryError) throw t
            warn("parse abortado: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    // ------------------------------------------------------------------ leitura crua

    fun inBounds(off: Long, n: Long): Boolean = off >= 0 && n >= 0 && off <= length - n

    fun u8(off: Long): Int = if (inBounds(off, 1)) buf.get(base + off.toInt()).toInt() and 0xFF else -1

    fun u16(off: Long): Int =
        if (inBounds(off, 2)) buf.getShort(base + off.toInt()).toInt() and 0xFFFF else -1

    /** u32 como Long; -1 fora dos limites. */
    fun u32(off: Long): Long =
        if (inBounds(off, 4)) buf.getInt(base + off.toInt()).toLong() and 0xFFFFFFFFL else -1L

    /** u32 como Int cru (sem checagem extra de sinal); 0 fora dos limites. */
    fun i32(off: Long): Int = if (inBounds(off, 4)) buf.getInt(base + off.toInt()) else 0

    /** Lê uma string C a partir de [off], parando em NUL, em [end] ou no teto de tamanho. */
    fun cString(off: Long, end: Long = length): String? {
        val stop = minOf(end, length, off + limits.maxNameLength)
        if (off < 0 || off >= stop) return null
        var p = off
        while (p < stop && buf.get(base + p.toInt()) != 0.toByte()) p++
        val n = (p - off).toInt()
        if (n == 0) return ""
        val bytes = ByteArray(n)
        val dup = buf.duplicate()
        dup.position(base + off.toInt())
        dup.get(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    /** Traduz endereço virtual para offset de arquivo, ou -1 se não há bytes no arquivo. */
    fun vaddrToOffset(vaddr: Long): Long {
        for (r in loadRanges) if (vaddr in r) return r.fileOffset + (vaddr - r.start)
        if (loadRanges.isEmpty()) {
            for (s in sections) {
                if (s.isAlloc && s.type != SHT_NOBITS && vaddr >= s.addr && vaddr < s.addr + s.size) {
                    return s.offset + (vaddr - s.addr)
                }
            }
        }
        return -1L
    }

    fun isExecutableAddress(vaddr: Long): Boolean = codeRanges.any { vaddr in it }

    fun section(name: String): Section? = sections.firstOrNull { it.name == name }

    /** Visão só-leitura de uma faixa do arquivo (sem cópia). Null fora dos limites. */
    fun slice(off: Long, size: Long): ByteBuffer? {
        if (!inBounds(off, size) || size > Int.MAX_VALUE) return null
        val d = buf.duplicate()
        d.position(base + off.toInt())
        d.limit(base + off.toInt() + size.toInt())
        return d.slice().order(ByteOrder.LITTLE_ENDIAN)
    }

    /** Todos os símbolos (dinâmicos primeiro, depois `.symtab`). */
    val allSymbols: List<Symbol> by lazy { dynamicSymbols + staticSymbols }

    private fun warn(msg: String) {
        if (warningList.size < limits.maxWarnings) warningList.add(msg)
        else if (warningList.size == limits.maxWarnings) warningList.add("avisos demais; o restante foi omitido")
    }

    // ------------------------------------------------------------------ parsing

    private fun parseAll() {
        if (!parseHeader()) return
        parseProgramHeaders()
        parseSections()
        buildRanges()
        parseDynamic()
        parseSymbols()
        parseExidx()
        parseInitFunctions()
    }

    private fun parseHeader(): Boolean {
        if (length < EHDR_SIZE) {
            warn("arquivo menor que o cabeçalho ELF ($length bytes)")
            return false
        }
        if (u8(0) != 0x7F || u8(1) != 'E'.code || u8(2) != 'L'.code || u8(3) != 'F'.code) {
            warn("assinatura ELF ausente")
            return false
        }
        elfClass = u8(4)
        dataEncoding = u8(5)
        if (elfClass != ELFCLASS32) {
            warn("não é ELF32 (EI_CLASS=$elfClass)")
            return false
        }
        if (dataEncoding != ELFDATA2LSB) {
            warn("não é little-endian (EI_DATA=$dataEncoding)")
            return false
        }
        fileType = u16(16)
        machine = u16(18)
        entry = u32(24)
        flags = u32(36)
        if (machine != EM_ARM) warn("e_machine=$machine não é ARM (40)")
        if (fileType != ET_DYN) warn("e_type=$fileType não é ET_DYN")
        isValid = true
        return true
    }

    private fun parseProgramHeaders() {
        val phoff = u32(28)
        val phentsize = u16(42)
        var phnum = u16(44)
        if (phnum == 0 || phoff <= 0) return
        if (phentsize < PHDR_SIZE) {
            warn("e_phentsize=$phentsize inválido")
            return
        }
        if (phnum > limits.maxProgramHeaders) {
            warn("e_phnum=$phnum acima do teto; limitado a ${limits.maxProgramHeaders}")
            phnum = limits.maxProgramHeaders
        }
        val list = ArrayList<ProgramHeader>(phnum)
        for (i in 0 until phnum) {
            val o = phoff + i.toLong() * phentsize
            if (!inBounds(o, PHDR_SIZE.toLong())) {
                warn("program header $i fora do arquivo")
                break
            }
            list.add(
                ProgramHeader(
                    type = u32(o), offset = u32(o + 4), vaddr = u32(o + 8),
                    fileSize = u32(o + 16), memSize = u32(o + 20), flags = u32(o + 24), align = u32(o + 28),
                ),
            )
        }
        programHeaders = list
    }

    private fun parseSections() {
        val shoff = u32(32)
        val shentsize = u16(46)
        var shnum = u16(48)
        val shstrndx = u16(50)
        if (shnum == 0 || shoff <= 0) return
        if (shentsize < SHDR_SIZE) {
            warn("e_shentsize=$shentsize inválido; seções ignoradas")
            return
        }
        if (shnum > limits.maxSections) {
            warn("e_shnum=$shnum acima do teto; limitado a ${limits.maxSections}")
            shnum = limits.maxSections
        }
        class Raw(val name: Long, val type: Long, val flags: Long, val addr: Long, val off: Long,
                  val size: Long, val link: Long, val info: Long, val ent: Long)
        val raws = ArrayList<Raw>(shnum)
        for (i in 0 until shnum) {
            val o = shoff + i.toLong() * shentsize
            if (!inBounds(o, SHDR_SIZE.toLong())) {
                warn("section header $i fora do arquivo")
                break
            }
            raws.add(Raw(u32(o), u32(o + 4), u32(o + 8), u32(o + 12), u32(o + 16), u32(o + 20),
                u32(o + 24), u32(o + 28), u32(o + 36)))
        }
        val strSec = raws.getOrNull(shstrndx)
        val list = ArrayList<Section>(raws.size)
        raws.forEachIndexed { i, r ->
            val name = if (strSec != null && strSec.type != SHT_NOBITS && r.name < strSec.size) {
                cString(strSec.off + r.name, strSec.off + strSec.size) ?: ""
            } else ""
            list.add(Section(i, name, r.type, r.flags, r.addr, r.off, r.size, r.link, r.info, r.ent))
        }
        if (strSec == null && raws.isNotEmpty()) warn("e_shstrndx=$shstrndx inválido; seções sem nome")
        sections = list
    }

    private fun buildRanges() {
        val loads = ArrayList<AddressRange>()
        val code = ArrayList<AddressRange>()
        for (ph in programHeaders) {
            if (!ph.isLoad) continue
            val fs = minOf(ph.fileSize, ph.memSize.coerceAtLeast(ph.fileSize))
            if (fs <= 0) continue
            if (!inBounds(ph.offset, 0) || ph.offset >= length) {
                warn("PT_LOAD em 0x${ph.vaddr.toString(16)} aponta fora do arquivo")
                continue
            }
            val avail = minOf(fs, length - ph.offset)
            if (avail < fs) warn("PT_LOAD em 0x${ph.vaddr.toString(16)} truncado ($avail de $fs bytes)")
            val end = (ph.vaddr + avail).coerceAtMost(ADDR_LIMIT)
            val r = AddressRange(ph.vaddr, end, ph.offset)
            loads.add(r)
            if (ph.isExecutable) code.add(r)
        }
        if (loads.isEmpty()) {
            // Sem program headers úteis: usa as seções alocadas como mapa.
            for (s in sections) {
                if (!s.isAlloc || s.type == SHT_NOBITS || s.size <= 0) continue
                if (!inBounds(s.offset, 1)) continue
                val avail = minOf(s.size, length - s.offset)
                val r = AddressRange(s.addr, (s.addr + avail).coerceAtMost(ADDR_LIMIT), s.offset)
                loads.add(r)
                if (s.isExecutable) code.add(r)
            }
        }
        loadRanges = loads
        codeRanges = code
    }

    private fun parseDynamic() {
        var off = -1L
        var size = 0L
        val ph = programHeaders.firstOrNull { it.type == PT_DYNAMIC }
        if (ph != null) {
            off = ph.offset
            size = ph.fileSize
        } else {
            val s = sections.firstOrNull { it.type == SHT_DYNAMIC }
            if (s != null) {
                off = s.offset
                size = s.size
            }
        }
        if (off < 0 || size <= 0) return
        if (!inBounds(off, 8)) {
            warn("segmento dinâmico fora do arquivo")
            return
        }
        val neededOffsets = ArrayList<Long>()
        var sonameOff = -1L
        val count = minOf(size / 8, limits.maxDynamicEntries.toLong()).toInt()
        for (i in 0 until count) {
            val o = off + i * 8L
            if (!inBounds(o, 8)) {
                warn("entrada dinâmica $i truncada")
                break
            }
            val tag = buf.getInt(base + o.toInt()).toLong()
            val v = u32(o + 4)
            if (tag == DT_NULL) break
            when (tag) {
                DT_NEEDED -> neededOffsets.add(v)
                DT_SONAME -> sonameOff = v
                DT_INIT_ARRAY, DT_FINI_ARRAY -> initArrays.add(Pair(tag, v))
                else -> if (!dynamicTags.containsKey(tag)) dynamicTags[tag] = v
            }
        }
        val strtabAddr = dynamicTags[DT_STRTAB]
        val strsz = dynamicTags[DT_STRSZ] ?: 0L
        var strOff = if (strtabAddr != null) vaddrToOffset(strtabAddr) else -1L
        var strEnd = if (strOff >= 0) strOff + (if (strsz > 0) strsz else length - strOff) else -1L
        if (strOff < 0) {
            // Plano B: o .dynstr das seções.
            val dynsym = sections.firstOrNull { it.type == SHT_DYNSYM }
            val s = dynsym?.let { sections.getOrNull(it.link.toInt()) }
            if (s != null) {
                strOff = s.offset
                strEnd = s.offset + s.size
            }
        }
        if (strOff < 0) {
            if (neededOffsets.isNotEmpty() || sonameOff >= 0) warn("DT_STRTAB ilegível; DT_NEEDED/DT_SONAME sem nome")
            return
        }
        needed = neededOffsets.mapNotNull { v -> if (strOff + v < strEnd) cString(strOff + v, strEnd) else null }
            .filter { it.isNotEmpty() }
        if (sonameOff >= 0 && strOff + sonameOff < strEnd) soname = cString(strOff + sonameOff, strEnd)
    }

    private fun parseSymbols() {
        val dynsymSec = sections.firstOrNull { it.type == SHT_DYNSYM }
        if (dynsymSec != null) {
            val str = sections.getOrNull(dynsymSec.link.toInt())
            dynamicSymbols = readSymbolTable(dynsymSec.offset, dynsymSec.size / SYM_SIZE,
                str?.offset ?: -1, str?.size ?: 0, true, ".dynsym")
        } else {
            dynamicSymbols = readDynsymFromDynamic()
        }
        val symtab = sections.firstOrNull { it.type == SHT_SYMTAB }
        if (symtab != null) {
            val str = sections.getOrNull(symtab.link.toInt())
            staticSymbols = readSymbolTable(symtab.offset, symtab.size / SYM_SIZE,
                str?.offset ?: -1, str?.size ?: 0, false, ".symtab")
        }
    }

    /** Sem seções: acha `.dynsym` por DT_SYMTAB e conta símbolos por DT_HASH/DT_GNU_HASH. */
    private fun readDynsymFromDynamic(): List<Symbol> {
        val symAddr = dynamicTags[DT_SYMTAB] ?: return emptyList()
        val strAddr = dynamicTags[DT_STRTAB] ?: return emptyList()
        val symOff = vaddrToOffset(symAddr)
        val strOff = vaddrToOffset(strAddr)
        if (symOff < 0 || strOff < 0) {
            warn("DT_SYMTAB/DT_STRTAB fora dos segmentos carregados")
            return emptyList()
        }
        val strSize = dynamicTags[DT_STRSZ]?.takeIf { it > 0 } ?: (length - strOff)
        var count = -1L
        dynamicTags[DT_HASH]?.let { h ->
            val ho = vaddrToOffset(h)
            if (ho >= 0) count = u32(ho + 4) // nchain == número de símbolos
        }
        if (count < 0) dynamicTags[DT_GNU_HASH]?.let { h -> count = gnuHashSymbolCount(h) }
        if (count < 0 && strAddr > symAddr) {
            count = (strAddr - symAddr) / SYM_SIZE
            warn("sem DT_HASH/DT_GNU_HASH; contagem de .dynsym estimada pelo layout")
        }
        if (count < 0) {
            warn("não foi possível contar os símbolos dinâmicos")
            return emptyList()
        }
        return readSymbolTable(symOff, count, strOff, strSize, true, "dynsym(DT_SYMTAB)")
    }

    private fun gnuHashSymbolCount(addr: Long): Long {
        val o = vaddrToOffset(addr)
        if (o < 0) return -1
        val nbuckets = u32(o)
        val symoffset = u32(o + 4)
        val bloomSize = u32(o + 8)
        if (nbuckets < 0 || symoffset < 0 || bloomSize < 0 || nbuckets > 1L shl 24 || bloomSize > 1L shl 24) return -1
        val buckets = o + 16 + bloomSize * 4
        var maxIdx = 0L
        for (i in 0 until nbuckets) {
            val b = u32(buckets + i * 4)
            if (b < 0) return -1
            if (b > maxIdx) maxIdx = b
        }
        if (maxIdx < symoffset) return symoffset
        val chains = buckets + nbuckets * 4
        var idx = maxIdx
        var guard = 0
        while (guard++ < limits.maxSymbolsPerTable) {
            val c = u32(chains + (idx - symoffset) * 4)
            if (c < 0) return -1
            if (c and 1L != 0L) return idx + 1
            idx++
        }
        return -1
    }

    private fun readSymbolTable(
        off: Long, countIn: Long, strOff: Long, strSize: Long, dyn: Boolean, label: String,
    ): List<Symbol> {
        if (off < 0 || countIn <= 0) return emptyList()
        var count = countIn
        if (count > limits.maxSymbolsPerTable) {
            warn("$label: $count símbolos; limitado a ${limits.maxSymbolsPerTable}")
            count = limits.maxSymbolsPerTable.toLong()
        }
        val fits = if (off < length) (length - off) / SYM_SIZE else 0
        if (fits < count) {
            warn("$label truncado: $fits de $count símbolos cabem no arquivo")
            count = fits
        }
        val strEnd = if (strOff >= 0) minOf(length, strOff + strSize) else -1L
        if (strOff < 0) warn("$label sem tabela de strings; nomes vazios")
        val list = ArrayList<Symbol>(count.toInt())
        for (i in 0 until count) {
            val o = off + i * SYM_SIZE
            val nameOff = u32(o)
            val info = u8(o + 12)
            val shndx = u16(o + 14)
            val name = if (strOff >= 0 && nameOff in 0 until (strEnd - strOff)) cString(strOff + nameOff, strEnd) ?: "" else ""
            if (i == 0L && name.isEmpty() && info == 0 && shndx == 0) continue // símbolo nulo
            list.add(Symbol(name, u32(o + 4), u32(o + 8), info and 0xF, info ushr 4, shndx, dyn))
        }
        return list
    }

    private fun parseExidx() {
        var off = -1L
        var vaddr = 0L
        var size = 0L
        val ph = programHeaders.firstOrNull { it.type == PT_ARM_EXIDX }
        if (ph != null) {
            off = ph.offset; vaddr = ph.vaddr; size = ph.fileSize
        } else {
            val s = sections.firstOrNull { it.type == SHT_ARM_EXIDX }
            if (s != null) {
                off = s.offset; vaddr = s.addr; size = s.size
            }
        }
        if (off < 0 || size <= 0) return
        var n = size / 8
        if (n > limits.maxExidxEntries) {
            warn(".ARM.exidx com $n entradas; limitado a ${limits.maxExidxEntries}")
            n = limits.maxExidxEntries.toLong()
        }
        val list = ArrayList<ExidxEntry>(minOf(n, 1L shl 20).toInt())
        for (i in 0 until n) {
            val o = off + i * 8
            if (!inBounds(o, 8)) {
                warn(".ARM.exidx truncado na entrada $i")
                break
            }
            val w0 = i32(o)
            val w1 = u32(o + 4)
            if (w0 < 0) continue // bit 31 aceso: não é prel31 válido
            val place = vaddr + i * 8
            val fn = (place + prel31(w0)) and 0xFFFFFFFFL
            list.add(ExidxEntry(fn and 0xFFFFFFFEL, (fn and 1L) != 0L, w1 == EXIDX_CANTUNWIND))
        }
        exidx = list
    }

    private fun parseInitFunctions() {
        val out = ArrayList<Long>()
        dynamicTags[DT_INIT]?.let { if (it != 0L) out.add(it) }
        dynamicTags[DT_FINI]?.let { if (it != 0L) out.add(it) }
        for ((tag, addr) in initArrays) {
            val szTag = if (tag == DT_INIT_ARRAY) DT_INIT_ARRAYSZ else DT_FINI_ARRAYSZ
            val sz = minOf(dynamicTags[szTag] ?: 0L, 4096L * 4)
            val o = vaddrToOffset(addr)
            if (o < 0) continue
            var i = 0L
            while (i < sz / 4) {
                val p = u32(o + i * 4)
                if (p > 0 && p != 0xFFFFFFFFL) out.add(p)
                i++
            }
        }
        initFunctions = out.toLongArray()
    }

    companion object {
        const val EHDR_SIZE = 52
        const val PHDR_SIZE = 32
        const val SHDR_SIZE = 40
        const val SYM_SIZE = 16L
        const val ADDR_LIMIT = 0x1_0000_0000L

        const val ELFCLASS32 = 1
        const val ELFDATA2LSB = 1
        const val ET_DYN = 3
        const val EM_ARM = 40

        const val PT_LOAD = 1L
        const val PT_DYNAMIC = 2L
        const val PT_ARM_EXIDX = 0x70000001L
        const val PF_X = 1L
        const val PF_W = 2L
        const val PF_R = 4L

        const val SHT_PROGBITS = 1L
        const val SHT_SYMTAB = 2L
        const val SHT_STRTAB = 3L
        const val SHT_DYNAMIC = 6L
        const val SHT_NOBITS = 8L
        const val SHT_DYNSYM = 11L
        const val SHT_ARM_EXIDX = 0x70000001L
        const val SHF_WRITE = 1L
        const val SHF_ALLOC = 2L
        const val SHF_EXECINSTR = 4L

        const val SHN_UNDEF = 0

        const val STT_NOTYPE = 0
        const val STT_OBJECT = 1
        const val STT_FUNC = 2
        const val STT_SECTION = 3
        const val STT_FILE = 4
        const val STT_COMMON = 5
        const val STT_TLS = 6
        const val STT_GNU_IFUNC = 10
        const val STB_LOCAL = 0
        const val STB_GLOBAL = 1
        const val STB_WEAK = 2
        const val STB_GNU_UNIQUE = 10

        const val DT_NULL = 0L
        const val DT_NEEDED = 1L
        const val DT_HASH = 4L
        const val DT_STRTAB = 5L
        const val DT_SYMTAB = 6L
        const val DT_STRSZ = 10L
        const val DT_SYMENT = 11L
        const val DT_INIT = 12L
        const val DT_FINI = 13L
        const val DT_SONAME = 14L
        const val DT_INIT_ARRAY = 25L
        const val DT_FINI_ARRAY = 26L
        const val DT_INIT_ARRAYSZ = 27L
        const val DT_FINI_ARRAYSZ = 28L
        const val DT_GNU_HASH = 0x6ffffef5L

        const val EXIDX_CANTUNWIND = 1L

        /** Estende o sinal de um offset prel31 (bits 0..30). */
        fun prel31(word: Int): Long = ((word shl 1) shr 1).toLong()

        /** Faz o parse de um buffer já em memória (ou mapeado). Nunca lança por conteúdo ruim. */
        fun parse(buffer: ByteBuffer, limits: ParseLimits = ParseLimits()): Elf32File = Elf32File(buffer, limits)

        /** Mapeia o arquivo só-leitura e faz o parse; o mapeamento vive enquanto o objeto viver. */
        fun open(file: File, limits: ParseLimits = ParseLimits()): Elf32File {
            val len = file.length()
            if (len > Int.MAX_VALUE) {
                return Elf32File(ByteBuffer.allocate(0), limits).also { it.warn("arquivo maior que 2 GiB não suportado") }
            }
            RandomAccessFile(file, "r").use { raf ->
                val mapped = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, len)
                return Elf32File(mapped, limits)
            }
        }

        /** Checagem rápida: os primeiros bytes são de um ELF32 LE ARM? */
        fun looksLikeArmElf32(header: ByteArray): Boolean =
            header.size >= 20 && header[0] == 0x7F.toByte() && header[1] == 'E'.code.toByte() &&
                header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[4].toInt() == ELFCLASS32 && header[5].toInt() == ELFDATA2LSB &&
                ((header[18].toInt() and 0xFF) or ((header[19].toInt() and 0xFF) shl 8)) == EM_ARM
    }
}
