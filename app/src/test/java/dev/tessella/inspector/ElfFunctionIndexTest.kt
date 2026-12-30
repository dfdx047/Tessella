// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElfFunctionIndexTest {

    private fun entriesOf(b: TestElfBuilder, branches: Boolean = true): Set<Long> =
        ElfFunctionIndex.entries(Programs.parse(b.build()), branches).map { it.toLong() and 0xFFFFFFFFL }.toSet()

    // ---- decodificadores contra codificações conhecidas (objdump)

    @Test
    fun armKnownEncodings() {
        assertEquals(0x2000L, ElfFunctionIndex.decodeArmBranch(0x1000, 0xEB0003FE.toInt()))     // bl 0x2000
        assertEquals(0x1000L, ElfFunctionIndex.decodeArmBranch(0x1000, 0xEAFFFFFE.toInt()))     // b .
        assertEquals(0x1000L, ElfFunctionIndex.decodeArmBranch(0x1000, 0x0AFFFFFE))              // beq .
        assertEquals(0x9L, ElfFunctionIndex.decodeArmBranch(0, 0xFA000000.toInt()))             // blx 8 (Thumb)
        assertEquals(0xBL, ElfFunctionIndex.decodeArmBranch(0, 0xFB000000.toInt()))             // blx 0xa (H=1)
        assertNull(ElfFunctionIndex.decodeArmBranch(0x1000, 0xE12FFF1E.toInt()))                // bx lr
        assertNull(ElfFunctionIndex.decodeArmBranch(0x1000, 0xE92D4010.toInt()))                // push
    }

    @Test
    fun thumbKnownEncodings() {
        assertEquals(0x1001L, ElfFunctionIndex.decodeThumb16Branch(0x1000, 0xE7FE))              // b .
        assertEquals(0x1001L, ElfFunctionIndex.decodeThumb16Branch(0x1000, 0xD0FE))              // beq .
        assertEquals(0x1007L, ElfFunctionIndex.decodeThumb16Branch(0x1000, 0xB108))              // cbz r0, +6
        assertNull(ElfFunctionIndex.decodeThumb16Branch(0x1000, 0xDEFE))                         // udf
        assertNull(ElfFunctionIndex.decodeThumb16Branch(0x1000, 0xDF00))                         // svc
        assertNull(ElfFunctionIndex.decodeThumb16Branch(0x1000, 0x4770))                         // bx lr
        assertEquals(0x1001L, ElfFunctionIndex.decodeThumb32Branch(0x1000, 0xF7FF, 0xBFFE))      // b.w .
        assertEquals(0x1001L, ElfFunctionIndex.decodeThumb32Branch(0x1000, 0xF7FF, 0xFFFE))      // bl .
        assertEquals(0x5L, ElfFunctionIndex.decodeThumb32Branch(0, 0xF000, 0xF800))              // bl 4
        assertEquals(0x4L, ElfFunctionIndex.decodeThumb32Branch(0, 0xF000, 0xE800))              // blx 4 (ARM)
        assertEquals(0x4L, ElfFunctionIndex.decodeThumb32Branch(2, 0xF000, 0xE800))              // Align(6,4)=4
        assertEquals(0x5L, ElfFunctionIndex.decodeThumb32Branch(0, 0xF000, 0x8000))              // beq.w 4
        assertNull(ElfFunctionIndex.decodeThumb32Branch(0, 0xF3BF, 0x8F4F))                      // dsb sy (misc)
        assertNull(ElfFunctionIndex.decodeThumb32Branch(0, 0xF000, 0xE801))                      // blx com H=1: indefinido
        assertTrue(ElfFunctionIndex.isThumb32Call(0xF800))
        assertFalse(ElfFunctionIndex.isThumb32Call(0xB800))
    }

    @Test
    fun assemblerRoundTripsFarTargets() {
        val pcs = longArrayOf(0x1000, 0x10_0002, 0x7F_FFF0)
        val targets = longArrayOf(0x40, 0x1002, 0x20_0000, 0x90_0000)
        for (pc in pcs) for (t in targets) {
            val tt = t and 1L.inv()
            val bw = Asm.tBW(pc, tt)
            assertEquals(tt or 1, ElfFunctionIndex.decodeThumb32Branch(pc, bw[0], bw[1]))
            val bl = Asm.tBL(pc, tt)
            assertEquals(tt or 1, ElfFunctionIndex.decodeThumb32Branch(pc, bl[0], bl[1]))
            val at = tt and 3L.inv()
            val blx = Asm.tBLX(pc, at)
            assertEquals(at, ElfFunctionIndex.decodeThumb32Branch(pc, blx[0], blx[1]))
            val armPc = pc and 3L.inv()
            assertEquals(at, ElfFunctionIndex.decodeArmBranch(armPc, Asm.armB(armPc, at, link = true).toInt()))
            assertEquals(tt or 1, ElfFunctionIndex.decodeArmBranch(armPc, Asm.armBlx(armPc, tt or 1).toInt()))
        }
        // B<cond>.W tem alcance de ±1 MiB
        for (d in longArrayOf(-0x80000, -2, 0, 0x2, 0xFFFFE)) {
            val pc = 0x200000L
            val w = Asm.tBcondW(pc, pc + 4 + d, 0xB)
            assertEquals((pc + 4 + d) or 1, ElfFunctionIndex.decodeThumb32Branch(pc, w[0], w[1]))
        }
    }

    // ---- índice completo

    @Test
    fun collectsSymbolsExidxAndBranchTargetsWithModes() {
        val idx = ElfFunctionIndex.build(Programs.parse(Programs.mixed().build()))
        val e = idx.entries.map { it.toLong() and 0xFFFFFFFFL }.toSet()
        val expected = listOf(
            // ARM
            0x1000L, 0x1018L, Programs.ARM_HELPER, Programs.ARM_HELPER2, Programs.ARM_FROM_BLX, Programs.HEUR_ARM,
            // Thumb (bit 0)
            0x1201L, 0x1231L, 0x1281L, 0x1221L, 0x1225L, 0x1229L, 0x121DL,
            Programs.THUMB_ONLY_BLX or 1, Programs.THUMB_LEAF or 1, Programs.ODD_THUMB or 1,
        )
        for (x in expected) assertTrue("faltou 0x${x.toString(16)} em ${e.map { it.toString(16) }}", x in e)
        assertFalse("literal decodificado como desvio", Programs.LITERAL_FAKE_TARGET in e)
        assertFalse(0x800000L in e)
        assertFalse(Programs.UNKNOWN in e || (Programs.UNKNOWN or 1) in e)
        assertArrayEquals(intArrayOf(Programs.UNKNOWN.toInt()), idx.unknownMode)
        assertEquals(expected.size, e.size)
        assertEquals(2, idx.exidxResolvedByBranch)
        assertEquals(1, idx.exidxResolvedByHeuristic)
        assertEquals(0, idx.modeConflicts)
        assertFalse(idx.capped)
        assertEquals(6, idx.armCount)
        assertEquals(10, idx.thumbCount)
        // ordenado e sem duplicatas
        val raw = idx.entries.map { it.toLong() and 0xFFFFFFFFL }
        assertEquals(raw.sorted().distinct(), raw)
    }

    @Test
    fun withoutBranchTargetsKeepsOnlyKnownStarts() {
        val e = entriesOf(Programs.mixed(), branches = false)
        assertEquals(setOf(0x1000L, 0x1201L, Programs.ARM_FROM_BLX, Programs.HEUR_ARM, Programs.ODD_THUMB or 1), e)
    }

    @Test
    fun mappingSymbolsResolveExidxMode() {
        val b = Programs.mixed()
        b.mapping("\$t", Programs.UNKNOWN)
        b.mapping("\$a.1", Programs.UNKNOWN + 0x10)
        val e = entriesOf(b, branches = false)
        assertTrue((Programs.UNKNOWN or 1) in e)
    }

    @Test
    fun thumbLiteralPoolIsSkipped() {
        fun build(withLdr: Boolean): Set<Long> {
            val b = TestElfBuilder()
            b.thumb(0x1000, if (withLdr) 0x4801 else 0xBF00) // ldr r0, [pc, #4] -> 0x1008
            b.thumb(0x1002, 0x4770, 0xBF00, 0xBF00)
            b.thumb(0x1008, 0xE010, 0xE010)                  // dado que parece "b 0x102c"
            b.func("t", 0x1000, 0x0C, thumb = true)
            return entriesOf(b)
        }
        assertFalse(0x102DL in build(withLdr = true))
        assertTrue(0x102DL in build(withLdr = false))
    }

    @Test
    fun tbbTableIsSkippedAndItsTargetsCollected() {
        val b = TestElfBuilder()
        b.thumb(0x1000, 0x2802)                              // cmp r0, #2
        b.thumb(0x1002, Asm.tBcond16(0x1002, 0x1010, 8))     // bhi 0x1010
        b.thumb(0x1004, 0xE8DF, 0xF000)                      // tbb [pc, r0]
        b.byte(0x1008, 2); b.byte(0x1009, 3); b.byte(0x100A, 4); b.byte(0x100B, 0xE0) // 0xE004 = "b" falso
        b.thumb(0x100C, 0x4770, 0x4770, 0x4770)
        b.func("sw", 0x1000, 0x12, thumb = true)
        val e = entriesOf(b)
        assertTrue(0x100DL in e && 0x100FL in e && 0x1011L in e)
        assertFalse(0x1017L in e)

        // sem CMP antes: a região para no TBB (não decodifica a tabela)
        val c = TestElfBuilder()
        c.thumb(0x1000, 0xBF00, 0xBF00, 0xE8DF, 0xF000)
        c.byte(0x1008, 2); c.byte(0x1009, 3); c.byte(0x100A, 4); c.byte(0x100B, 0xE0)
        c.func("sw", 0x1000, 0x12, thumb = true)
        val idx = ElfFunctionIndex.build(Programs.parse(c.build()))
        assertFalse(idx.entries.any { (it.toLong() and 0xFFFFFFFFL) == 0x1017L })
        assertTrue(idx.warnings.any { it.contains("TBB") })
    }

    @Test
    fun misalignedArmSymbolsAndOutOfRangeTargetsAreDropped() {
        val b = TestElfBuilder()
        b.func("bad", 0x1002, 4, thumb = false)              // ARM desalinhado
        b.func("ok", 0x1010, 8, thumb = false)
        b.arm(0x1010, Asm.armB(0x1010, 0x10_0000, link = true)) // fora do PT_LOAD executável
        b.arm(0x1014, Asm.armB(0x1014, 0x1600, link = true))    // dados (segmento R)
        val idx = ElfFunctionIndex.build(Programs.parse(b.build()))
        val e = idx.entries.map { it.toLong() and 0xFFFFFFFFL }.toSet()
        assertEquals(setOf(0x1010L), e)
        assertTrue(idx.warnings.any { it.contains("desalinhadas") })
    }

    @Test
    fun initArrayPointersKeepThumbBit() {
        val b = TestElfBuilder()
        b.initArray += listOf(0x1101L, 0x1200L, 0L, 0xFFFFFFFFL)
        b.thumb(0x1100, 0x4770)
        b.arm(0x1200, 0xE12FFF1E)
        val e = entriesOf(b)
        assertEquals(setOf(0x1101L, 0x1200L), e)
    }

    @Test
    fun capIsReportedAndSeedsArePrioritized() {
        val idx = ElfFunctionIndex.build(
            Programs.parse(Programs.mixed().build()),
            ElfFunctionIndex.Options(maxEntries = 4),
        )
        assertTrue(idx.capped)
        assertEquals(4, idx.entries.size)
        assertTrue(idx.warnings.any { it.contains("limitado") })
        // as 4 primeiras sementes conhecidas (símbolos) estão lá
        val e = idx.entries.map { it.toLong() and 0xFFFFFFFFL }.toSet()
        assertTrue(0x1000L in e && 0x1201L in e)
    }

    @Test
    fun prologueHeuristic() {
        assertEquals(false, ElfFunctionIndex.prologueMode(0xE92D4010.toInt()))   // push (ARM)
        assertEquals(false, ElfFunctionIndex.prologueMode(0xE24DD008.toInt()))   // sub sp, sp, #8
        assertEquals(true, ElfFunctionIndex.prologueMode(0x4604B510))            // push {r4,lr}; mov r4,r0
        assertEquals(true, ElfFunctionIndex.prologueMode(0x4FF0E92D))            // push.w
        assertEquals(true, ElfFunctionIndex.prologueMode(0x00004770))            // bx lr (Thumb)
        assertNull(ElfFunctionIndex.prologueMode(0))
        assertNull(ElfFunctionIndex.prologueMode(0xE92DB500.toInt()))           // ambíguo
    }

    @Test
    fun noExecutableSegmentGivesEmptyIndex() {
        val idx = ElfFunctionIndex.build(Elf32File.parse(java.nio.ByteBuffer.wrap(ByteArray(100))))
        assertEquals(0, idx.entries.size)
        assertTrue(idx.warnings.isNotEmpty())
    }
}
