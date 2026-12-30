// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui

import dev.tessella.ui.theme.ColorMath
import dev.tessella.ui.theme.ThemeCodec
import dev.tessella.ui.theme.ThemePalette
import dev.tessella.ui.theme.ThemeSettings
import dev.tessella.ui.theme.VisualStyle
import dev.tessella.ui.wallpaper.WallpaperId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ThemeSettingsTest {

    @Test
    fun defaultsAreTheBrandLook() {
        val d = ThemeSettings.Default
        assertEquals(VisualStyle.LIQUID_GLASS, d.style)
        assertEquals(WallpaperId.TESSELLA_LATTICE, d.wallpaper)
        assertTrue(d.animateWallpaper)
        assertTrue(d.blurEnabled)
        assertEquals(0xFF000000L, d.accent and 0xFF000000L)
        assertEquals(10, WallpaperId.entries.size)
        assertEquals(5, WallpaperId.entries.count { it.animated })
    }

    @Test
    fun emptyStorageDecodesToDefaults() {
        assertEquals(ThemeSettings.Default, ThemeCodec.decode(emptyMap<String, Any>()))
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val custom = ThemeSettings(
            style = VisualStyle.SYNTHWAVE,
            accent = 0xFF9B8CFF,
            synthPrimary = 0xFFFF8A3D,
            synthSecondary = 0xFF9D4DFF,
            glassOpacity = 0.8f,
            glowIntensity = 0.1f,
            wallpaper = WallpaperId.CATENARY_ARCH,
            animateWallpaper = false,
            blurEnabled = false,
        )
        val encoded = ThemeCodec.encode(custom)
        // Só tipos que o SharedPreferences aceita.
        encoded.values.forEach {
            assertTrue(it is Int || it is Long || it is Float || it is Boolean || it is String)
        }
        assertEquals(custom, ThemeCodec.decode(encoded))
    }

    @Test
    fun corruptValuesFallBackToDefaults() {
        val d = ThemeSettings.Default
        val corrupt = mapOf(
            ThemeCodec.KEY_STYLE to "NOT_A_STYLE",
            ThemeCodec.KEY_ACCENT to listOf(1, 2, 3),
            ThemeCodec.KEY_SYNTH_PRIMARY to "#zzzzzz",
            ThemeCodec.KEY_SYNTH_SECONDARY to -5L,
            ThemeCodec.KEY_GLASS_OPACITY to Float.NaN,
            ThemeCodec.KEY_GLOW to "abc",
            ThemeCodec.KEY_WALLPAPER to 42,
            ThemeCodec.KEY_ANIMATE to "maybe",
            ThemeCodec.KEY_BLUR to 3.5,
        )
        assertEquals(d, ThemeCodec.decode(corrupt))
    }

    @Test
    fun readerThatThrowsNeverPropagates() {
        val decoded = ThemeCodec.decode { throw ClassCastException("boom") }
        assertEquals(ThemeSettings.Default, decoded)
    }

    @Test
    fun outOfRangeValuesAreClampedAndColorsMadeOpaque() {
        val decoded = ThemeCodec.decode(
            mapOf(
                ThemeCodec.KEY_GLASS_OPACITY to 7f,
                ThemeCodec.KEY_GLOW to -2.0,
                ThemeCodec.KEY_ACCENT to 0x203EE6D6L,
                // Int com sinal, como um ARGB gravado por engano com putInt.
                ThemeCodec.KEY_SYNTH_PRIMARY to 0xFFFF2E97.toInt(),
                ThemeCodec.KEY_SYNTH_SECONDARY to "#22D3FF",
                ThemeCodec.KEY_ANIMATE to "false",
            ),
        )
        assertEquals(1f, decoded.glassOpacity)
        assertEquals(0f, decoded.glowIntensity)
        assertEquals(0xFF3EE6D6L, decoded.accent)
        assertEquals(0xFFFF2E97L, decoded.synthPrimary)
        assertEquals(0xFF22D3FFL, decoded.synthSecondary)
        assertEquals(false, decoded.animateWallpaper)
    }

    @Test
    fun sanitizedRejectsInfiniteAndOutOfRangeColors() {
        val s = ThemeSettings(
            glassOpacity = Float.POSITIVE_INFINITY,
            glowIntensity = Float.NaN,
            accent = 0x1_FFFF_FFFFL,
        ).sanitized()
        assertEquals(ThemeSettings.DEFAULT_GLASS_OPACITY, s.glassOpacity)
        assertEquals(ThemeSettings.DEFAULT_GLOW, s.glowIntensity)
        assertEquals(ThemeSettings.DEFAULT_ACCENT, s.accent)
    }

    /**
     * O requisito central de legibilidade: para qualquer cor e estilo, o texto
     * de corpo (principal e secundário) tem pelo menos 4,5:1 contra a cor
     * efetiva do painel, com e sem desfoque.
     */
    @Test
    fun bodyTextIsReadableOverPanelForRandomThemes() {
        val random = Random(2026)
        repeat(3000) {
            val settings = ThemeSettings(
                style = VisualStyle.entries[random.nextInt(VisualStyle.entries.size)],
                accent = random.nextLong(0L, 0x1_0000_0000L),
                synthPrimary = random.nextLong(0L, 0x1_0000_0000L),
                synthSecondary = random.nextLong(0L, 0x1_0000_0000L),
                glassOpacity = random.nextFloat(),
                glowIntensity = random.nextFloat(),
            )
            val p = ThemePalette.compute(settings)
            for (panel in intArrayOf(p.effectivePanel, p.effectivePanelFallback)) {
                for (text in intArrayOf(p.textPrimary, p.textSecondary, p.accentText)) {
                    val ratio = ColorMath.contrastRatio(text, panel)
                    assertTrue("$settings ratio=$ratio", ratio >= ColorMath.AA_BODY)
                }
            }
            assertTrue(ColorMath.contrastRatio(p.onAccent, p.accent) >= ColorMath.AA_BODY)
            // Os alfas calculados ficam sempre dentro de 0..1 (e o painel nunca some).
            assertTrue(ColorMath.alpha(p.panelTint) in 1..255)
            assertTrue(ColorMath.alpha(p.panelTintFallback) >= ColorMath.alpha(p.panelTint) - 1)
        }
    }

    @Test
    fun defaultLiquidGlassStaysTranslucent() {
        val p = ThemePalette.compute(ThemeSettings.Default)
        // O padrão não pode virar um painel opaco por causa do piso de legibilidade.
        assertTrue(ColorMath.alphaFraction(p.panelTint) < 0.5f)
    }
}
