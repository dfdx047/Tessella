// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.theme

import kotlin.math.min

/**
 * As cores derivadas de um [ThemeSettings], calculadas sem tipos do Android
 * (ARGB em [Int]) para serem testáveis na JVM. O [TessellaTheme] só converte
 * estes valores para `Color` do Compose.
 *
 * A legibilidade é garantida aqui, não no desenho: o painel tem um alfa mínimo
 * que mantém o texto principal com contraste alto mesmo sobre o pior fundo
 * plausível (uma região do papel de parede tomada pelo brilho do destaque), e
 * todos os textos passam por [ColorMath.ensureContrast] contra a cor efetiva
 * do painel.
 */
data class ThemePalette(
    val style: VisualStyle,
    /** Destaque do estilo (vidro: o accent; Synthwave: a cor principal). */
    val accent: Int,
    /** Segunda cor (vidro: derivada do accent; Synthwave: a cor secundária). */
    val secondary: Int,
    /** Texto sobre um preenchimento de [accent]. */
    val onAccent: Int,
    /** O destaque ajustado para ser lido como texto sobre o painel. */
    val accentText: Int,
    /** Gradiente de base dos papéis de parede. */
    val wallTop: Int,
    val wallBottom: Int,
    /** O pior fundo plausível atrás de um painel com desfoque. */
    val worstBackdropBlurred: Int,
    /** O pior fundo plausível atrás de um painel sem desfoque (linhas nítidas). */
    val worstBackdropSharp: Int,
    /** Tinta do painel com desfoque ativo (ARGB com alfa). */
    val panelTint: Int,
    /** Tinta do painel sem desfoque: mais densa. */
    val panelTintFallback: Int,
    /** Cor opaca equivalente do painel no pior caso, com desfoque. */
    val effectivePanel: Int,
    /** Cor opaca equivalente do painel no pior caso, sem desfoque. */
    val effectivePanelFallback: Int,
    val panelBorder: Int,
    val specular: Int,
    val glow: Int,
    val focusRing: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textDisabled: Int,
    /** Raio do desfoque do fundo, em dp. */
    val blurRadiusDp: Float,
    /** Saturação aplicada ao fundo desfocado (1 = neutra). */
    val backdropSaturation: Float,
) {
    companion object {
        /** Contraste-alvo do texto principal ao escolher o alfa mínimo do painel. */
        const val PANEL_TEXT_TARGET: Double = 6.0

        private const val TEXT_BASE: Int = 0xFFF3F6FA.toInt()

        fun compute(settings: ThemeSettings): ThemePalette {
            val s = settings.sanitized()
            val style = s.style
            val glow = s.glowIntensity
            val opacity = s.glassOpacity

            val accent = ColorMath.opaque(ColorMath.fromLong(if (style.usesAccent) s.accent else s.synthPrimary))
            val secondary = if (style.usesAccent) {
                ColorMath.shift(accent, -48f, saturationScale = 0.9f)
            } else {
                ColorMath.opaque(ColorMath.fromLong(s.synthSecondary))
            }

            val hsv = ColorMath.argbToHsv(accent)
            val hue = hsv[0]
            val sat = hsv[1]
            val wallTop: Int
            val wallBottom: Int
            if (style.usesAccent) {
                wallTop = ColorMath.hsvToArgb(hue, min(0.55f, sat * 0.7f), 0.10f)
                wallBottom = ColorMath.hsvToArgb(hue + 18f, min(0.6f, sat * 0.75f), 0.035f)
            } else {
                wallTop = ColorMath.lerp(0xFF1A0838.toInt(), accent, 0.08f)
                wallBottom = 0xFF05020D.toInt()
            }

            // O brilho do destaque desfocado ocupa no máximo ~45% de uma região;
            // sem desfoque, uma linha nítida pode passar inteira atrás do texto.
            val worstBlurred = ColorMath.compositeOver(ColorMath.withAlpha(accent, 0.45f), wallTop)
            val worstSharp = ColorMath.compositeOver(ColorMath.withAlpha(accent, 0.8f), wallTop)

            val tintRgb: Int
            val userAlpha: Float
            val fallbackAlpha: Float
            when (style) {
                VisualStyle.LIQUID_GLASS -> {
                    tintRgb = ColorMath.hsvToArgb(hue, min(0.30f, sat * 0.5f), 0.09f)
                    userAlpha = lerp(0.12f, 0.55f, opacity)
                    fallbackAlpha = lerp(0.58f, 0.84f, opacity)
                }
                VisualStyle.FROSTED_GLASS -> {
                    tintRgb = ColorMath.hsvToArgb(hue, min(0.14f, sat * 0.3f), 0.13f)
                    userAlpha = lerp(0.42f, 0.85f, opacity)
                    fallbackAlpha = lerp(0.74f, 0.93f, opacity)
                }
                VisualStyle.SYNTHWAVE -> {
                    tintRgb = ColorMath.lerp(0xFF0E0620.toInt(), accent, 0.04f)
                    userAlpha = lerp(0.62f, 0.95f, opacity)
                    fallbackAlpha = lerp(0.80f, 0.96f, opacity)
                }
            }
            val tintAlpha = legibleAlpha(tintRgb, userAlpha, worstBlurred)
            val tintFallbackAlpha = legibleAlpha(tintRgb, fallbackAlpha, worstSharp)
            val panelTint = ColorMath.withAlpha(tintRgb, tintAlpha)
            val panelTintFallback = ColorMath.withAlpha(tintRgb, tintFallbackAlpha)
            val effective = ColorMath.opaque(ColorMath.compositeOver(panelTint, worstBlurred))
            val effectiveFallback = ColorMath.opaque(ColorMath.compositeOver(panelTintFallback, worstSharp))

            // Texto claro: o fundo crítico é o mais luminoso dos dois.
            val critical = if (ColorMath.relativeLuminance(effective) >= ColorMath.relativeLuminance(effectiveFallback)) {
                effective
            } else {
                effectiveFallback
            }
            val textBase = ColorMath.lerp(TEXT_BASE, accent, 0.04f)
            val textPrimary = ColorMath.ensureContrast(textBase, critical, ColorMath.AA_BODY)
            val textSecondary = ColorMath.ensureContrast(
                ColorMath.lerp(textPrimary, critical, 0.34f), critical, ColorMath.AA_BODY,
            )
            val textDisabled = ColorMath.ensureContrast(
                ColorMath.lerp(textPrimary, critical, 0.55f), critical, ColorMath.AA_LARGE,
            )
            val accentText = ColorMath.ensureContrast(
                ColorMath.lerp(accent, ColorMath.WHITE, 0.08f), critical, ColorMath.AA_BODY,
            )
            val darkInk = 0xFF071014.toInt()
            val onAccent = ColorMath.ensureContrast(
                if (ColorMath.contrastRatio(darkInk, accent) >= ColorMath.contrastRatio(ColorMath.WHITE, accent)) darkInk else ColorMath.WHITE,
                accent,
                ColorMath.AA_BODY,
            )

            val panelBorder = when (style) {
                VisualStyle.LIQUID_GLASS -> ColorMath.withAlpha(ColorMath.lerp(ColorMath.WHITE, accent, 0.25f), 0.20f)
                VisualStyle.FROSTED_GLASS -> ColorMath.withAlpha(ColorMath.WHITE, 0.12f)
                VisualStyle.SYNTHWAVE -> ColorMath.withAlpha(accent, lerp(0.55f, 0.95f, glow))
            }
            val specular = ColorMath.withAlpha(ColorMath.WHITE, lerp(0.16f, 0.42f, glow))
            val glowColor = ColorMath.withAlpha(accent, lerp(0.22f, 0.75f, glow))
            val focusRing = ColorMath.ensureContrast(ColorMath.lerp(accent, ColorMath.WHITE, 0.15f), wallTop, ColorMath.AA_LARGE)

            return ThemePalette(
                style = style,
                accent = accent,
                secondary = secondary,
                onAccent = onAccent,
                accentText = accentText,
                wallTop = wallTop,
                wallBottom = wallBottom,
                worstBackdropBlurred = worstBlurred,
                worstBackdropSharp = worstSharp,
                panelTint = panelTint,
                panelTintFallback = panelTintFallback,
                effectivePanel = effective,
                effectivePanelFallback = effectiveFallback,
                panelBorder = panelBorder,
                specular = specular,
                glow = glowColor,
                focusRing = focusRing,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                textDisabled = textDisabled,
                blurRadiusDp = when (style) {
                    VisualStyle.LIQUID_GLASS -> 22f
                    VisualStyle.FROSTED_GLASS -> 36f
                    VisualStyle.SYNTHWAVE -> 14f
                },
                backdropSaturation = when (style) {
                    VisualStyle.LIQUID_GLASS -> 1.35f
                    VisualStyle.FROSTED_GLASS -> 0.85f
                    VisualStyle.SYNTHWAVE -> 1.1f
                },
            )
        }

        /**
         * O menor alfa ≥ [requested] com que a tinta [rgb] sobre [backdrop]
         * deixa o texto base com contraste [PANEL_TEXT_TARGET].
         */
        internal fun legibleAlpha(rgb: Int, requested: Float, backdrop: Int): Float {
            var a = requested.coerceIn(0f, 1f)
            while (a < 1f) {
                val panel = ColorMath.compositeOver(ColorMath.withAlpha(rgb, a), backdrop)
                if (ColorMath.contrastRatio(TEXT_BASE, panel) >= PANEL_TEXT_TARGET) return a
                a = (a + 0.01f).coerceIn(0f, 1f)
            }
            return 1f
        }

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
    }
}
