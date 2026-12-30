// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Raios de canto. Cada estilo tem a sua geometria: o Synthwave é anguloso. */
@Immutable
class TessellaRadii(
    val small: Dp,
    val medium: Dp,
    val large: Dp,
    val extraLarge: Dp,
) {
    val pill: Dp = 999.dp
}

/** Escala de espaçamento em base 4. */
@Immutable
class TessellaSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val s: Dp = 8.dp,
    val m: Dp = 12.dp,
    val l: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val xxxl: Dp = 48.dp,
)

/**
 * Escala tipográfica do Tessella, com a fonte do sistema: títulos leves com
 * tracking negativo (arquitetônicos), rótulos médios e um "overline" espaçado
 * para cabeçalhos de seção.
 */
@Immutable
class TessellaType(
    val display: TextStyle,
    val headline: TextStyle,
    val title: TextStyle,
    val titleSmall: TextStyle,
    val body: TextStyle,
    val bodySmall: TextStyle,
    val label: TextStyle,
    val overline: TextStyle,
    val mono: TextStyle,
) {
    companion object {
        private val trim = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.None,
        )

        private fun style(
            size: Int,
            line: Int,
            weight: FontWeight,
            tracking: TextUnit,
            family: FontFamily = FontFamily.SansSerif,
        ) = TextStyle(
            fontFamily = family,
            fontWeight = weight,
            fontSize = size.sp,
            lineHeight = line.sp,
            letterSpacing = tracking,
            lineHeightStyle = trim,
        )

        val Default = TessellaType(
            display = style(36, 42, FontWeight.Light, (-0.02).em),
            headline = style(26, 32, FontWeight.Normal, (-0.01).em),
            title = style(19, 26, FontWeight.Medium, 0.005.em),
            titleSmall = style(15, 21, FontWeight.Medium, 0.01.em),
            body = style(15, 22, FontWeight.Normal, 0.012.em),
            bodySmall = style(13, 18, FontWeight.Normal, 0.015.em),
            label = style(13, 18, FontWeight.Medium, 0.03.em),
            overline = style(11, 16, FontWeight.SemiBold, 0.16.em),
            mono = style(13, 18, FontWeight.Medium, 0.04.em, FontFamily.Monospace),
        )
    }

    /** A mesma escala nos slots do Material 3, para os componentes do M3 combinarem. */
    fun toMaterial(): Typography = Typography(
        displayLarge = display.copy(fontSize = 48.sp, lineHeight = 54.sp),
        displayMedium = display.copy(fontSize = 40.sp, lineHeight = 46.sp),
        displaySmall = display,
        headlineLarge = headline.copy(fontSize = 30.sp, lineHeight = 36.sp),
        headlineMedium = headline,
        headlineSmall = headline.copy(fontSize = 22.sp, lineHeight = 28.sp),
        titleLarge = title,
        titleMedium = titleSmall,
        titleSmall = label,
        bodyLarge = body,
        bodyMedium = body.copy(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = bodySmall,
        labelLarge = label.copy(fontSize = 14.sp),
        labelMedium = label,
        labelSmall = overline,
    )
}

/**
 * Tokens de desenho do Tessella, providos por [LocalTessella]. As cores de
 * texto já vêm com contraste garantido (WCAG AA) contra a cor efetiva do
 * painel no pior caso; ver [ThemePalette].
 */
@Immutable
class TessellaTokens(
    val settings: ThemeSettings,
    val palette: ThemePalette,
    val accent: Color,
    val secondary: Color,
    val onAccent: Color,
    /** Destaque legível como texto sobre o painel. */
    val accentText: Color,
    val wallTop: Color,
    val wallBottom: Color,
    /** Tinta do painel com desfoque real. */
    val panelFill: Color,
    /** Tinta do painel quando não há desfoque (mais densa). */
    val panelFillFallback: Color,
    val panelBorder: Color,
    val specular: Color,
    val glow: Color,
    val focusRing: Color,
    /** Cor opaca equivalente do painel no pior caso (base do contraste). */
    val effectivePanel: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textDisabled: Color,
    val blurRadius: Dp,
    val backdropSaturation: Float,
    val radii: TessellaRadii,
    val spacing: TessellaSpacing,
    val type: TessellaType,
) {
    val style: VisualStyle get() = settings.style
    val glowIntensity: Float get() = settings.glowIntensity
    val glassOpacity: Float get() = settings.glassOpacity
    val blurEnabled: Boolean get() = settings.blurEnabled

    /** Sombra/linha neutra para separadores sobre o painel. */
    val divider: Color get() = textPrimary.copy(alpha = 0.10f)

    companion object {
        fun from(settings: ThemeSettings): TessellaTokens {
            val s = settings.sanitized()
            val p = ThemePalette.compute(s)
            val radii = when (s.style) {
                VisualStyle.LIQUID_GLASS -> TessellaRadii(14.dp, 20.dp, 28.dp, 36.dp)
                VisualStyle.FROSTED_GLASS -> TessellaRadii(10.dp, 16.dp, 22.dp, 28.dp)
                VisualStyle.SYNTHWAVE -> TessellaRadii(3.dp, 5.dp, 8.dp, 12.dp)
            }
            return TessellaTokens(
                settings = s,
                palette = p,
                accent = Color(p.accent),
                secondary = Color(p.secondary),
                onAccent = Color(p.onAccent),
                accentText = Color(p.accentText),
                wallTop = Color(p.wallTop),
                wallBottom = Color(p.wallBottom),
                panelFill = Color(p.panelTint),
                panelFillFallback = Color(p.panelTintFallback),
                panelBorder = Color(p.panelBorder),
                specular = Color(p.specular),
                glow = Color(p.glow),
                focusRing = Color(p.focusRing),
                effectivePanel = Color(p.effectivePanel),
                textPrimary = Color(p.textPrimary),
                textSecondary = Color(p.textSecondary),
                textDisabled = Color(p.textDisabled),
                blurRadius = p.blurRadiusDp.dp,
                backdropSaturation = p.backdropSaturation,
                radii = radii,
                spacing = TessellaSpacing(),
                type = TessellaType.Default,
            )
        }
    }

    /** Esquema escuro do Material 3 coerente com os tokens. */
    fun colorScheme(): ColorScheme {
        val p = palette
        val surface = Color(ColorMath.lerp(p.wallTop, p.effectivePanel, 0.6f))
        val surfaceHigh = Color(ColorMath.lerp(p.effectivePanel, ColorMath.WHITE, 0.06f))
        val outline = Color(ColorMath.opaque(ColorMath.compositeOver(p.panelBorder, p.effectivePanel)))
        return darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = Color(ColorMath.lerp(p.effectivePanel, p.accent, 0.28f)),
            onPrimaryContainer = textPrimary,
            secondary = secondary,
            onSecondary = Color(ColorMath.ensureContrast(ColorMath.BLACK, p.secondary)),
            secondaryContainer = Color(ColorMath.lerp(p.effectivePanel, p.secondary, 0.24f)),
            onSecondaryContainer = textPrimary,
            tertiary = Color(ColorMath.shift(p.accent, 60f)),
            background = wallTop,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = textSecondary,
            surfaceContainerLowest = wallBottom,
            surfaceContainerLow = surface,
            surfaceContainer = effectivePanel,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = Color(ColorMath.lerp(p.effectivePanel, ColorMath.WHITE, 0.10f)),
            inverseSurface = textPrimary,
            inverseOnSurface = effectivePanel,
            outline = outline,
            outlineVariant = outline.copy(alpha = 0.5f),
            scrim = Color.Black.copy(alpha = 0.6f),
            error = Color(0xFFFF6B7A),
            onError = Color(0xFF1A0408),
        )
    }
}

/** Tokens do tema ativo. Fora de um [TessellaTheme] valem os padrões. */
val LocalTessella = compositionLocalOf { TessellaTokens.from(ThemeSettings.Default) }

/**
 * Tema do Tessella: um [MaterialTheme] escuro derivado do estilo e das cores
 * escolhidas, mais os tokens próprios em [LocalTessella].
 */
@Composable
fun TessellaTheme(
    settings: ThemeSettings = ThemeSettings.Default,
    content: @Composable () -> Unit,
) {
    val tokens = remember(settings) { TessellaTokens.from(settings) }
    val scheme = remember(tokens) { tokens.colorScheme() }
    val typography = remember { TessellaType.Default.toMaterial() }
    val shapes = remember(tokens.radii) {
        Shapes(
            extraSmall = RoundedCornerShape(tokens.radii.small / 2),
            small = RoundedCornerShape(tokens.radii.small),
            medium = RoundedCornerShape(tokens.radii.medium),
            large = RoundedCornerShape(tokens.radii.large),
            extraLarge = RoundedCornerShape(tokens.radii.extraLarge),
        )
    }
    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
        CompositionLocalProvider(
            LocalTessella provides tokens,
            LocalContentColor provides tokens.textPrimary,
            content = content,
        )
    }
}
