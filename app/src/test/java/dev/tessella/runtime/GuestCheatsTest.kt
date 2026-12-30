// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuestCheatsTest {
    @Test
    fun savedLineRoundTrips() {
        val cheat = GuestCheats.Saved("Dinheiro", "libgame.so+0x1a2b", GuestCheats.Width.INT, 99999, true)
        assertEquals(cheat, GuestCheats.Saved.parse(cheat.line()))
    }

    @Test
    fun nameCannotBreakTheFormat() {
        val cheat = GuestCheats.Saved("a|b", "0x00100000", GuestCheats.Width.SHORT, -5, false)
        val parsed = GuestCheats.Saved.parse(cheat.line())!!
        assertEquals("a/b", parsed.name)
        assertEquals(-5L, parsed.value)
        assertEquals(GuestCheats.Width.SHORT, parsed.width)
    }

    @Test
    fun commentsAndBrokenLinesAreSkipped() {
        assertNull(GuestCheats.Saved.parse("# nome|lugar|largura|valor|congelado"))
        assertNull(GuestCheats.Saved.parse("x|y|3|1|0"))
        assertNull(GuestCheats.Saved.parse("x|y|4|abc|0"))
        assertNull(GuestCheats.Saved.parse("só texto"))
    }

    @Test
    fun aspectNamesParse() {
        assertEquals(GuestScreen.Aspect.WIDE_21_9, GuestScreen.Aspect.of("21:9"))
        assertEquals(GuestScreen.Aspect.SUPER_32_9, GuestScreen.Aspect.of("32:9"))
        assertNull(GuestScreen.Aspect.of("4:3"))
    }

    @Test
    fun floatEncodeFormatSanitizeAndBumpWorkEndToEnd() {
        val rawDot = GuestCheats.encodeValue(GuestCheats.Width.FLOAT, "100.5")
        val rawComma = GuestCheats.encodeValue(GuestCheats.Width.FLOAT, "100,5")
        val expectedBits = java.lang.Float.floatToRawIntBits(100.5f).toLong() and 0xFFFFFFFFL
        assertEquals(expectedBits, rawDot)
        assertEquals(expectedBits, rawComma)
        assertEquals("100.5", GuestCheats.formatValue(GuestCheats.Width.FLOAT, expectedBits))

        val negBits = GuestCheats.encodeValue(GuestCheats.Width.FLOAT, "-0.25")!!
        assertEquals("-0.25", GuestCheats.formatValue(GuestCheats.Width.FLOAT, negBits))

        assertNull(GuestCheats.encodeValue(GuestCheats.Width.FLOAT, "NaN"))
        assertNull(GuestCheats.encodeValue(GuestCheats.Width.FLOAT, "Infinity"))
        assertNull(GuestCheats.encodeValue(GuestCheats.Width.FLOAT, "abc"))

        assertEquals("-12.34", GuestCheats.sanitizeInput(GuestCheats.Width.FLOAT, "-12,3.4a"))
        assertEquals("-1234", GuestCheats.sanitizeInput(GuestCheats.Width.INT, "-12.34a"))

        assertEquals("11", GuestCheats.bumpText(GuestCheats.Width.FLOAT, "10.5", 0.5))
        assertEquals("9.5", GuestCheats.bumpText(GuestCheats.Width.FLOAT, "10", -0.5))
        assertEquals("15", GuestCheats.bumpText(GuestCheats.Width.INT, "10", 5.0))

        val savedFloat = GuestCheats.Saved("HP", "libgame.so+0x40", GuestCheats.Width.FLOAT, expectedBits, true)
        assertEquals(savedFloat, GuestCheats.Saved.parse(savedFloat.line()))
        val legacyDecimalLine = GuestCheats.Saved.parse("HP|libgame.so+0x40|8|100.5|1")!!
        assertEquals(expectedBits, legacyDecimalLine.value)
    }
}
