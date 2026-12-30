// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Elf32FileTest {

    private val bytes = Programs.mixed().build()
    private val elf = Programs.parse(bytes)

    @Test
    fun parsesHeaderAndProgramHeaders() {
        assertTrue(elf.warnings.toString(), elf.isValid)
        assertEquals(Elf32File.EM_ARM, elf.machine)
        assertEquals(Elf32File.ET_DYN, elf.fileType)
        assertEquals(4, elf.programHeaders.size)
        assertEquals(1, elf.codeRanges.size)
        assertEquals(0L, elf.codeRanges[0].start)
        assertTrue(elf.isExecutableAddress(0x1000))
        assertFalse(elf.isExecutableAddress(0x1600))
        assertTrue(elf.programHeaders.any { it.type == Elf32File.PT_ARM_EXIDX })
        assertTrue(elf.warnings.toString(), elf.warnings.isEmpty())
    }

    @Test
    fun parsesSectionNames() {
        val names = elf.sections.map { it.name }
        for (n in listOf(".text", ".rodata", ".dynsym", ".dynstr", ".symtab", ".strtab", ".dynamic", ".ARM.exidx")) {
            assertTrue("faltou $n em $names", n in names)
        }
        assertTrue(elf.section(".text")!!.isExecutable)
    }

    @Test
    fun parsesDynamicSymbolsWithThumbBitAndImports() {
        val byName = elf.dynamicSymbols.associateBy { it.name }
        val armFn = byName.getValue("arm_fn")
        assertEquals(Elf32File.STT_FUNC, armFn.type)
        assertEquals(Elf32File.STB_GLOBAL, armFn.bind)
        assertTrue(armFn.isDefined)
        assertFalse(armFn.isThumb)
        assertEquals(0x1000L, armFn.address)
        assertEquals(0x20L, armFn.size)

        val thumbFn = byName.getValue("thumb_fn")
        assertTrue(thumbFn.isThumb)
        assertEquals(0x1201L, thumbFn.value)
        assertEquals(0x1200L, thumbFn.address)
        assertEquals("FUNC", thumbFn.typeName)

        val imp = byName.getValue("eglSwapInterval")
        assertTrue(imp.isImport)
        assertFalse(imp.isDefined)
        val obj = byName.getValue("SL_IID_ENGINE")
        assertTrue(obj.isImport)
        assertEquals("OBJECT", obj.typeName)
    }

    @Test
    fun parsesSymtabNeededAndSoname() {
        val local = elf.staticSymbols.single { it.name == "local_static" }
        assertEquals(Elf32File.STB_LOCAL, local.bind)
        assertFalse(local.fromDynsym)
        assertEquals(listOf("libGLESv2.so", "libEGL.so", "liblog.so"), elf.needed)
        assertEquals("libgame.so", elf.soname)
    }

    @Test
    fun decodesExidxPrel31() {
        val fns = elf.exidx.map { it.functionAddress }
        assertEquals(
            listOf(Programs.ARM_FN, Programs.ARM_HELPER, Programs.THUMB_FN, Programs.THUMB_ONLY_BLX,
                Programs.HEUR_ARM, Programs.UNKNOWN, Programs.ODD_THUMB),
            fns,
        )
        assertTrue(elf.exidx.all { it.cantUnwind })
        // exidx fica depois do .text: os offsets são negativos
        assertEquals(-4L, Elf32File.prel31(0x7FFFFFFC))
        assertEquals(16L, Elf32File.prel31(0x10))
        assertEquals(-0x40000000L, Elf32File.prel31(0x40000000))
    }

    @Test
    fun exidxThumbBitInPrel31IsReported() {
        val b = Programs.mixed()
        b.exidxFunctions.clear()
        b.exidxFunctions += listOf(Programs.THUMB_ONLY_BLX or 1)
        val e = Programs.parse(b.build())
        assertEquals(Programs.THUMB_ONLY_BLX, e.exidx.single().functionAddress)
        assertTrue(e.exidx.single().thumbHint)
    }

    @Test
    fun parsesWithoutSectionHeadersUsingDtHash() {
        val b = Programs.mixed()
        b.withSections = false
        val e = Programs.parse(b.build())
        assertTrue(e.isValid)
        assertTrue(e.sections.isEmpty())
        val names = e.dynamicSymbols.map { it.name }.toSet()
        assertTrue("arm_fn" in names && "thumb_fn" in names && "eglSwapInterval" in names)
        assertEquals(elf.dynamicSymbols.size, e.dynamicSymbols.size)
        assertEquals("libgame.so", e.soname)
        assertEquals(7, e.exidx.size)
        assertTrue(e.staticSymbols.isEmpty())
    }

    @Test
    fun rejectsNonElfAndWrongClassWithoutThrowing() {
        val junk = Elf32File.parse(ByteBuffer.wrap("not an elf at all, just text".toByteArray()))
        assertFalse(junk.isValid)
        assertTrue(junk.warnings.isNotEmpty())

        val elf64 = bytes.copyOf()
        elf64[4] = 2
        val e = Programs.parse(elf64)
        assertFalse(e.isValid)
        assertTrue(e.warnings.any { it.contains("ELF32") })

        assertFalse(Programs.parse(ByteArray(0)).isValid)
        assertTrue(Elf32File.looksLikeArmElf32(bytes.copyOf(64)))
        assertFalse(Elf32File.looksLikeArmElf32(elf64.copyOf(64)))
    }

    @Test
    fun everyTruncationParsesWithoutException() {
        // Todos os prefixos do arquivo: parse + índice + análise não podem lançar.
        val limits = GameInspector.Limits()
        for (n in 0..bytes.size) {
            val e = Programs.parse(bytes.copyOf(n))
            ElfFunctionIndex.build(e)
            if (n % 97 == 0 || n == bytes.size) LibraryAnalyzer.analyze(e, "x.so", "lib/x.so", "armeabi-v7a", n.toLong(), "", limits)
            if (n in 52 until bytes.size - 64) assertTrue("prefixo $n sem aviso", e.warnings.isNotEmpty() || !e.isValid || n > 0x1500)
        }
    }

    @Test
    fun randomCorruptionNeverThrows() {
        val rnd = java.util.Random(1234)
        val limits = GameInspector.Limits()
        repeat(1500) {
            val c = bytes.copyOf()
            repeat(1 + rnd.nextInt(16)) {
                // concentra as mutações nos cabeçalhos e tabelas, onde há ponteiros
                val pos = if (rnd.nextBoolean()) rnd.nextInt(0x100) else rnd.nextInt(c.size)
                c[pos] = rnd.nextInt(256).toByte()
            }
            val e = Programs.parse(c)
            ElfFunctionIndex.build(e)
            LibraryAnalyzer.analyze(e, "x.so", "lib/x.so", "armeabi-v7a", c.size.toLong(), "", limits)
        }
    }

    @Test
    fun hostileHeaderValuesAreCapped() {
        val c = bytes.copyOf()
        // e_phnum = 0xFFFF, e_shnum = 0xFFFF, e_shoff no fim do arquivo
        c[44] = 0xFF.toByte(); c[45] = 0xFF.toByte()
        c[48] = 0xFF.toByte(); c[49] = 0xFF.toByte()
        val e = Programs.parse(c)
        assertTrue(e.warnings.isNotEmpty())

        // .dynsym gigante: sh_size = 0x7FFFFFF0
        val d = bytes.copyOf()
        val shoff = ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(32)
        val dynsymHdr = shoff + 4 * 40
        ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(dynsymHdr + 20, 0x7FFFFFF0)
        val e2 = Programs.parse(d)
        assertTrue(e2.warnings.any { it.contains("truncado") || it.contains("limitado") })
        assertNotNull(e2.dynamicSymbols)
    }

    @Test
    fun vaddrToOffsetOutsideSegmentsIsMinusOne() {
        assertEquals(0x1000L, elf.vaddrToOffset(0x1000))
        assertEquals(-1L, elf.vaddrToOffset(0x7000_0000))
        assertNull(elf.slice(-1, 4))
        assertEquals(-1, elf.u8(bytes.size.toLong()))
        assertEquals(-1L, elf.u32(bytes.size - 2L))
    }

    @Test
    fun opensMappedFile() {
        val dir = TestDirs.create("elf-open")
        try {
            val f = java.io.File(dir, "lib.so")
            f.writeBytes(bytes)
            val e = Elf32File.open(f)
            assertTrue(e.isValid)
            assertEquals(elf.dynamicSymbols.size, e.dynamicSymbols.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}

/** Pastas temporárias de teste dentro de app/build/tmp (nunca /tmp). */
object TestDirs {
    fun create(tag: String): java.io.File {
        val d = java.io.File("build/tmp/inspector-tests/$tag-${System.nanoTime()}").absoluteFile
        d.mkdirs()
        return d
    }
}
