// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

/** Buffer little-endian crescente, só para montar arquivos de teste. */
class LeBuf {
    var bytes = ByteArray(256)
        private set
    var size = 0
        private set

    private fun ensure(n: Int) {
        if (n > bytes.size) bytes = bytes.copyOf(maxOf(n, bytes.size * 2))
    }

    fun u8At(off: Int, v: Int) {
        ensure(off + 1)
        bytes[off] = v.toByte()
        if (off + 1 > size) size = off + 1
    }

    fun u16At(off: Int, v: Int) {
        u8At(off, v and 0xFF)
        u8At(off + 1, (v ushr 8) and 0xFF)
    }

    fun u32At(off: Int, v: Long) {
        u16At(off, (v and 0xFFFF).toInt())
        u16At(off + 2, ((v ushr 16) and 0xFFFF).toInt())
    }

    fun u32(v: Long) = u32At(size, v)
    fun u16(v: Int) = u16At(size, v)
    fun bytes(b: ByteArray) {
        ensure(size + b.size)
        System.arraycopy(b, 0, bytes, size, b.size)
        size += b.size
    }

    fun align(a: Int) {
        while (size % a != 0) u8At(size, 0)
    }

    fun padTo(off: Int) {
        while (size < off) u8At(size, 0)
    }

    fun toArray() = bytes.copyOf(size)
}

/** Tabela de strings estilo ELF (começa com NUL). */
class StrTab {
    private val buf = LeBuf().also { it.u8At(0, 0) }
    private val index = HashMap<String, Int>()
    fun add(s: String): Int = index.getOrPut(s) {
        val off = buf.size
        buf.bytes(s.toByteArray(Charsets.UTF_8))
        buf.u8At(buf.size, 0)
        off
    }

    fun bytes() = buf.toArray()
}

/**
 * Monta uma `.so` ELF32 ARM sintética. Layout com vaddr == offset:
 * cabeçalho, program headers, `.text` em [TEXT_BASE], depois `.rodata`, `.dynstr`, `.dynsym`,
 * `.hash`, `.strtab`, `.symtab`, `.init_array`, `.dynamic`, `.ARM.exidx`, `.shstrtab` e as
 * section headers. PT_LOAD 0 (R+X) cobre do zero ao fim do `.text`; PT_LOAD 1 (R) o resto.
 */
class TestElfBuilder {
    class Sym(
        val name: String,
        val value: Long,
        val size: Long,
        val type: Int,
        val bind: Int,
        val section: Int, // 0 = indefinido, 1 = .text, 2 = .rodata
    )

    val text = LeBuf()
    var rodata = ByteArray(0)
    val dynSyms = ArrayList<Sym>()
    val staticSyms = ArrayList<Sym>()
    val exidxFunctions = ArrayList<Long>()
    val initArray = ArrayList<Long>()
    val needed = ArrayList<String>()
    var soname: String? = null
    var withSections = true
    var textSize = 0x500

    fun func(name: String, addr: Long, size: Long, thumb: Boolean, dynamic: Boolean = true, bind: Int = Elf32File.STB_GLOBAL) {
        val s = Sym(name, if (thumb) addr or 1 else addr, size, Elf32File.STT_FUNC, bind, 1)
        if (dynamic) dynSyms.add(s) else staticSyms.add(s)
    }

    fun import(name: String, type: Int = Elf32File.STT_FUNC) {
        dynSyms.add(Sym(name, 0, 0, type, Elf32File.STB_GLOBAL, 0))
    }

    fun mapping(name: String, addr: Long) {
        staticSyms.add(Sym(name, addr, 0, Elf32File.STT_NOTYPE, Elf32File.STB_LOCAL, 1))
    }

    /** Escreve uma palavra ARM em [addr] (endereço virtual dentro do `.text`). */
    fun arm(addr: Long, word: Long) = text.u32At((addr - TEXT_BASE).toInt(), word)
    fun thumb(addr: Long, vararg hws: Int) {
        var a = addr
        for (h in hws) {
            text.u16At((a - TEXT_BASE).toInt(), h)
            a += 2
        }
    }

    fun byte(addr: Long, v: Int) = text.u8At((addr - TEXT_BASE).toInt(), v)

    fun build(): ByteArray {
        val f = LeBuf()
        val phnum = 4
        f.padTo(TEXT_BASE.toInt())
        text.padTo(textSize)
        f.bytes(text.toArray())
        val textEnd = f.size
        f.align(16)
        val roOff = f.size
        f.bytes(rodata)
        f.align(4)

        val dynstr = StrTab()
        val neededOffs = needed.map { dynstr.add(it) }
        val sonameOff = soname?.let { dynstr.add(it) }
        val dynNameOffs = dynSyms.map { dynstr.add(it.name) }
        val dynstrBytes = dynstr.bytes()
        val dynstrOff = f.size
        f.bytes(dynstrBytes)
        f.align(4)

        val dynsymOff = f.size
        writeSym(f, 0, 0, 0, 0, 0)
        dynSyms.forEachIndexed { i, s -> writeSym(f, dynNameOffs[i], s.value, s.size, (s.bind shl 4) or s.type, s.section) }
        val dynsymSize = f.size - dynsymOff

        val hashOff = f.size
        val nsyms = dynSyms.size + 1
        f.u32(1); f.u32(nsyms.toLong()); f.u32(0)
        repeat(nsyms) { f.u32(0) }
        val hashSize = f.size - hashOff

        val strtab = StrTab()
        val stNameOffs = staticSyms.map { strtab.add(it.name) }
        val strtabOff = f.size
        f.bytes(strtab.bytes())
        f.align(4)
        val strtabSize = f.size - strtabOff
        val symtabOff = f.size
        writeSym(f, 0, 0, 0, 0, 0)
        staticSyms.forEachIndexed { i, s -> writeSym(f, stNameOffs[i], s.value, s.size, (s.bind shl 4) or s.type, s.section) }
        val symtabSize = f.size - symtabOff

        val initOff = f.size
        initArray.forEach { f.u32(it) }

        val dynOff = f.size
        fun dyn(tag: Long, v: Long) {
            f.u32(tag); f.u32(v)
        }
        neededOffs.forEach { dyn(Elf32File.DT_NEEDED, it.toLong()) }
        sonameOff?.let { dyn(Elf32File.DT_SONAME, it.toLong()) }
        dyn(Elf32File.DT_STRTAB, dynstrOff.toLong())
        dyn(Elf32File.DT_SYMTAB, dynsymOff.toLong())
        dyn(Elf32File.DT_STRSZ, dynstrBytes.size.toLong())
        dyn(Elf32File.DT_SYMENT, 16)
        dyn(Elf32File.DT_HASH, hashOff.toLong())
        if (initArray.isNotEmpty()) {
            dyn(Elf32File.DT_INIT_ARRAY, initOff.toLong())
            dyn(Elf32File.DT_INIT_ARRAYSZ, initArray.size * 4L)
        }
        dyn(Elf32File.DT_NULL, 0)
        val dynSize = f.size - dynOff

        val exidxOff = f.size
        exidxFunctions.forEachIndexed { i, fn ->
            val place = exidxOff + i * 8L
            f.u32((fn - place) and 0x7FFFFFFF)
            f.u32(Elf32File.EXIDX_CANTUNWIND)
        }
        val exidxSize = f.size - exidxOff

        val shstr = StrTab()
        val names = listOf("", ".text", ".rodata", ".dynstr", ".dynsym", ".hash", ".strtab", ".symtab", ".dynamic", ".ARM.exidx", ".shstrtab")
        val nameOffs = names.map { shstr.add(it) }
        val shstrOff = f.size
        f.bytes(shstr.bytes())
        val shstrSize = f.size - shstrOff
        f.align(4)
        val fileEndNoSh = f.size

        val shoff = f.size
        if (withSections) {
            fun sh(i: Int, type: Long, flags: Long, off: Int, size: Int, link: Int = 0, info: Int = 0, ent: Int = 0) {
                f.u32(nameOffs[i].toLong()); f.u32(type); f.u32(flags); f.u32(off.toLong()); f.u32(off.toLong())
                f.u32(size.toLong()); f.u32(link.toLong()); f.u32(info.toLong()); f.u32(4); f.u32(ent.toLong())
            }
            repeat(10) { f.u32(0) }
            sh(1, Elf32File.SHT_PROGBITS, 6, TEXT_BASE.toInt(), textEnd - TEXT_BASE.toInt())
            sh(2, Elf32File.SHT_PROGBITS, 2, roOff, rodata.size)
            sh(3, Elf32File.SHT_STRTAB, 2, dynstrOff, dynstrBytes.size)
            sh(4, Elf32File.SHT_DYNSYM, 2, dynsymOff, dynsymSize, link = 3, info = 1, ent = 16)
            sh(5, 5, 2, hashOff, hashSize, link = 4)
            sh(6, Elf32File.SHT_STRTAB, 0, strtabOff, strtabSize)
            sh(7, Elf32File.SHT_SYMTAB, 0, symtabOff, symtabSize, link = 6, info = 1, ent = 16)
            sh(8, Elf32File.SHT_DYNAMIC, 3, dynOff, dynSize, link = 3, ent = 8)
            sh(9, Elf32File.SHT_ARM_EXIDX, 0x82, exidxOff, exidxSize, link = 1)
            sh(10, Elf32File.SHT_STRTAB, 0, shstrOff, shstrSize)
        }

        // cabeçalho ELF
        f.u8At(0, 0x7F); f.u8At(1, 'E'.code); f.u8At(2, 'L'.code); f.u8At(3, 'F'.code)
        f.u8At(4, 1); f.u8At(5, 1); f.u8At(6, 1)
        f.u16At(16, Elf32File.ET_DYN); f.u16At(18, Elf32File.EM_ARM); f.u32At(20, 1)
        f.u32At(24, 0); f.u32At(28, 52); f.u32At(32, if (withSections) shoff.toLong() else 0)
        f.u32At(36, 0x05000000); f.u16At(40, 52); f.u16At(42, 32); f.u16At(44, phnum)
        f.u16At(46, 40); f.u16At(48, if (withSections) 11 else 0); f.u16At(50, if (withSections) 10 else 0)
        fun ph(i: Int, type: Long, off: Int, size: Int, flags: Long) {
            val o = 52 + i * 32
            f.u32At(o, type); f.u32At(o + 4, off.toLong()); f.u32At(o + 8, off.toLong()); f.u32At(o + 12, off.toLong())
            f.u32At(o + 16, size.toLong()); f.u32At(o + 20, size.toLong()); f.u32At(o + 24, flags); f.u32At(o + 28, 4)
        }
        ph(0, Elf32File.PT_LOAD, 0, textEnd, Elf32File.PF_R or Elf32File.PF_X)
        ph(1, Elf32File.PT_LOAD, roOff, fileEndNoSh - roOff, Elf32File.PF_R)
        ph(2, Elf32File.PT_DYNAMIC, dynOff, dynSize, Elf32File.PF_R)
        ph(3, Elf32File.PT_ARM_EXIDX, exidxOff, exidxSize, Elf32File.PF_R)
        return f.toArray()
    }

    private fun writeSym(f: LeBuf, name: Int, value: Long, size: Long, info: Int, shndx: Int) {
        f.u32(name.toLong()); f.u32(value); f.u32(size); f.u8At(f.size, info); f.u8At(f.size, 0); f.u16(shndx)
    }

    companion object {
        const val TEXT_BASE = 0x1000L
    }
}

/** Montador mínimo das instruções de desvio usadas nos testes (inverso do decodificador). */
object Asm {
    fun armB(pc: Long, target: Long, cond: Int = 0xE, link: Boolean = false): Long {
        val imm24 = ((target - pc - 8) shr 2) and 0xFFFFFF
        return (cond.toLong() shl 28) or 0x0A000000L or (if (link) 0x01000000L else 0) or imm24
    }

    fun armBlx(pc: Long, thumbTarget: Long): Long {
        val off = (thumbTarget and 1L.inv()) - pc - 8
        val h = (off shr 1) and 1
        return 0xFA000000L or (h shl 24) or ((off shr 2) and 0xFFFFFF)
    }

    fun tB16(pc: Long, target: Long): Int = 0xE000 or (((target - pc - 4) shr 1).toInt() and 0x7FF)
    fun tBcond16(pc: Long, target: Long, cond: Int): Int = 0xD000 or (cond shl 8) or (((target - pc - 4) shr 1).toInt() and 0xFF)

    private fun t4(off: Long, link: Boolean, blx: Boolean): IntArray {
        val s = ((off shr 24) and 1).toInt()
        val i1 = ((off shr 23) and 1).toInt()
        val i2 = ((off shr 22) and 1).toInt()
        val j1 = (1 xor i1) xor s
        val j2 = (1 xor i2) xor s
        val hw1 = 0xF000 or (s shl 10) or ((off shr 12).toInt() and 0x3FF)
        val low = if (blx) ((off shr 2).toInt() and 0x3FF) shl 1 else (off shr 1).toInt() and 0x7FF
        val op = when {
            blx -> 0xC000
            link -> 0xD000
            else -> 0x9000
        }
        return intArrayOf(hw1, op or (j1 shl 13) or (j2 shl 11) or low)
    }

    fun tBW(pc: Long, target: Long) = t4(target - (pc + 4), link = false, blx = false)
    fun tBL(pc: Long, target: Long) = t4(target - (pc + 4), link = true, blx = false)
    fun tBLX(pc: Long, armTarget: Long) = t4(armTarget - ((pc + 4) and 3L.inv()), link = true, blx = true)

    fun tBcondW(pc: Long, target: Long, cond: Int): IntArray {
        val off = target - (pc + 4)
        val s = ((off shr 20) and 1).toInt()
        val j2 = ((off shr 19) and 1).toInt()
        val j1 = ((off shr 18) and 1).toInt()
        val hw1 = 0xF000 or (s shl 10) or (cond shl 6) or ((off shr 12).toInt() and 0x3F)
        val hw2 = 0x8000 or (j1 shl 13) or (j2 shl 11) or ((off shr 1).toInt() and 0x7FF)
        return intArrayOf(hw1, hw2)
    }
}

/** Validador/parser JSON mínimo e estrito (só para testes): devolve Map/List/String/Number/Boolean/null. */
class MiniJson(private val s: String) {
    private var i = 0

    fun parse(): Any? {
        val v = value()
        ws()
        if (i != s.length) error("lixo após o valor em $i")
        return v
    }

    private fun ws() {
        while (i < s.length && s[i] in " \t\n\r") i++
    }

    private fun value(): Any? {
        ws()
        if (i >= s.length) error("fim inesperado")
        return when (s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> lit("true", true)
            'f' -> lit("false", false)
            'n' -> lit("null", null)
            else -> num()
        }
    }

    private fun lit(w: String, v: Any?): Any? {
        if (!s.startsWith(w, i)) error("literal inválido em $i")
        i += w.length
        return v
    }

    private fun obj(): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        i++
        ws()
        if (s[i] == '}') { i++; return m }
        while (true) {
            ws()
            val k = str()
            ws()
            if (s[i] != ':') error("':' esperado em $i")
            i++
            if (m.containsKey(k)) error("chave duplicada $k")
            m[k] = value()
            ws()
            when (s[i]) {
                ',' -> i++
                '}' -> { i++; return m }
                else -> error("',' ou '}' esperado em $i")
            }
        }
    }

    private fun arr(): List<Any?> {
        val l = ArrayList<Any?>()
        i++
        ws()
        if (s[i] == ']') { i++; return l }
        while (true) {
            l.add(value())
            ws()
            when (s[i]) {
                ',' -> i++
                ']' -> { i++; return l }
                else -> error("',' ou ']' esperado em $i")
            }
        }
    }

    private fun str(): String {
        if (s[i] != '"') error("string esperada em $i")
        i++
        val b = StringBuilder()
        while (true) {
            val c = s[i++]
            when {
                c == '"' -> return b.toString()
                c == '\\' -> {
                    when (val e = s[i++]) {
                        '"' -> b.append('"'); '\\' -> b.append('\\'); '/' -> b.append('/')
                        'b' -> b.append('\b'); 'f' -> b.append('\u000C'); 'n' -> b.append('\n')
                        'r' -> b.append('\r'); 't' -> b.append('\t')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> error("escape inválido \\$e")
                    }
                }
                c < ' ' -> error("caractere de controle cru em ${i - 1}")
                else -> b.append(c)
            }
        }
    }

    private fun num(): Number {
        val st = i
        if (s[i] == '-') i++
        while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
        val t = s.substring(st, i)
        if (t.isEmpty() || t == "-") error("número inválido em $st")
        return t.toLongOrNull() ?: t.toDouble()
    }
}
