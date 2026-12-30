// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui

import dev.tessella.ui.theme.ColorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class ColorMathTest {

    @Test
    fun contrastMatchesWcagReferenceValues() {
        assertEquals(21.0, ColorMath.contrastRatio(ColorMath.WHITE, ColorMath.BLACK), 0.01)
        assertEquals(1.0, ColorMath.contrastRatio(0xFF777777.toInt(), 0xFF777777.toInt()), 1e-9)
        // #767676 sobre branco é o cinza clássico que passa raspando no AA (4,54:1).
        assertEquals(4.54, ColorMath.contrastRatio(0xFF767676.toInt(), ColorMath.WHITE), 0.01)
        // A ordem dos argumentos não importa.
        assertEquals(
            ColorMath.contrastRatio(0xFF3EE6D6.toInt(), 0xFF101418.toInt()),
            ColorMath.contrastRatio(0xFF101418.toInt(), 0xFF3EE6D6.toInt()),
            1e-12,
        )
    }

    @Test
    fun luminanceOfPrimaries() {
        assertEquals(0.2126, ColorMath.relativeLuminance(0xFFFF0000.toInt()), 1e-4)
        assertEquals(0.7152, ColorMath.relativeLuminance(0xFF00FF00.toInt()), 1e-4)
        assertEquals(0.0722, ColorMath.relativeLuminance(0xFF0000FF.toInt()), 1e-4)
    }

    @Test
    fun hsvRoundTripIsLosslessWithinRounding() {
        val random = Random(42)
        val hsv = FloatArray(3)
        repeat(5000) {
            val color = ColorMath.opaque(random.nextInt())
            ColorMath.argbToHsv(color, hsv)
            val back = ColorMath.hsvToArgb(hsv[0], hsv[1], hsv[2])
            assertTrue(abs(ColorMath.red(color) - ColorMath.red(back)) <= 1)
            assertTrue(abs(ColorMath.green(color) - ColorMath.green(back)) <= 1)
            assertTrue(abs(ColorMath.blue(color) - ColorMath.blue(back)) <= 1)
            assertEquals(255, ColorMath.alpha(back))
        }
    }

    @Test
    fun hsvKnownValues() {
        assertEquals(0xFFFF0000.toInt(), ColorMath.hsvToArgb(0f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), ColorMath.hsvToArgb(120f, 1f, 1f))
        assertEquals(0xFF0000FF.toInt(), ColorMath.hsvToArgb(240f, 1f, 1f))
        assertEquals(0xFFFF0000.toInt(), ColorMath.hsvToArgb(360f, 1f, 1f))
        assertEquals(0xFFFF0000.toInt(), ColorMath.hsvToArgb(-720f, 1f, 1f))
        // Entradas fora do intervalo são limitadas, não quebram.
        assertEquals(ColorMath.WHITE, ColorMath.hsvToArgb(10f, -1f, 2f))
        assertEquals(0, ColorMath.alpha(ColorMath.hsvToArgb(10f, 1f, 1f, alpha = -3f)))
        val hsv = ColorMath.argbToHsv(0xFF808080.toInt())
        assertEquals(0f, hsv[1], 1e-6f)
    }

    @Test
    fun ensureContrastAlwaysReachesBodyTextMinimum() {
        val random = Random(7)
        repeat(20000) {
            val fg = random.nextInt()
            val bg = ColorMath.opaque(random.nextInt())
            val result = ColorMath.ensureContrast(fg, bg, ColorMath.AA_BODY)
            val ratio = ColorMath.contrastRatio(result, bg)
            assertTrue("fg=${ColorMath.toHex(fg)} bg=${ColorMath.toHex(bg)} ratio=$ratio", ratio >= ColorMath.AA_BODY)
            assertEquals(255, ColorMath.alpha(result))
        }
    }

    @Test
    fun ensureContrastKeepsColorsThatAlreadyPass() {
        val fg = 0xFFEEEEEE.toInt()
        val bg = 0xFF101010.toInt()
        assertEquals(fg, ColorMath.ensureContrast(fg, bg))
    }

    @Test
    fun ensureContrastChangesAsLittleAsNeeded() {
        // Um cinza médio sobre preto só precisa clarear um pouco, não virar branco.
        val result = ColorMath.ensureContrast(0xFF505050.toInt(), ColorMath.BLACK, ColorMath.AA_BODY)
        assertTrue(result != ColorMath.WHITE)
        assertTrue(ColorMath.contrastRatio(result, ColorMath.BLACK) < 5.2)
    }

    @Test
    fun impossibleTargetFallsBackToTheBestExtreme() {
        val bg = 0xFF777777.toInt()
        val result = ColorMath.ensureContrast(bg, bg, 15.0)
        assertTrue(result == ColorMath.WHITE || result == ColorMath.BLACK)
    }

    @Test
    fun compositeAndAlphaAreClamped() {
        assertEquals(0, ColorMath.alpha(ColorMath.withAlpha(ColorMath.WHITE, -1f)))
        assertEquals(255, ColorMath.alpha(ColorMath.withAlpha(ColorMath.WHITE, 7f)))
        assertEquals(ColorMath.BLACK, ColorMath.compositeOver(0x00FFFFFF, ColorMath.BLACK))
        assertEquals(ColorMath.WHITE, ColorMath.compositeOver(ColorMath.WHITE, ColorMath.BLACK))
        val half = ColorMath.compositeOver(ColorMath.withAlpha(ColorMath.WHITE, 0.5f), ColorMath.BLACK)
        assertTrue(abs(ColorMath.red(half) - 128) <= 1)
        assertEquals(255, ColorMath.alpha(half))
    }

    @Test
    fun hexParsingIsStrictAndNeverThrows() {
        assertEquals(0xFF3EE6D6.toInt(), ColorMath.parseHex("#3ee6d6"))
        assertEquals(0xFF3EE6D6.toInt(), ColorMath.parseHex("3EE6D6"))
        assertEquals(0x803EE6D6.toInt(), ColorMath.parseHex("#803EE6D6"))
        assertEquals(0xFFFFAA00.toInt(), ColorMath.parseHex("#fa0"))
        assertNull(ColorMath.parseHex(""))
        assertNull(ColorMath.parseHex("#12345"))
        assertNull(ColorMath.parseHex("#GG0000"))
        assertNull(ColorMath.parseHex("#-12345"))
        assertEquals("#3EE6D6", ColorMath.toHex(0xFF3EE6D6.toInt()))
        assertEquals("#803EE6D6", ColorMath.toHex(0x803EE6D6.toInt(), withAlpha = true))
    }
}
