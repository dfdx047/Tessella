// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.theme

import dev.tessella.ui.wallpaper.WallpaperId

/** Os três estilos visuais do Tessella. O nome é o que vai para as preferências. */
enum class VisualStyle {
    /** Vidro muito translúcido, com desfoque real do fundo e brilho especular. */
    LIQUID_GLASS,

    /** Vidro fosco denso, com granulação fina: mais legível sobre fundos ricos. */
    FROSTED_GLASS,

    /** Painel escuro com borda neon nas duas cores do usuário. */
    SYNTHWAVE,
    ;

    /** Os estilos de vidro usam a cor de destaque; o Synthwave usa o par de cores. */
    val usesAccent: Boolean get() = this != SYNTHWAVE

    companion object {
        val Default: VisualStyle = LIQUID_GLASS

        fun fromName(name: String?): VisualStyle =
            entries.firstOrNull { it.name == name } ?: Default
    }
}

/**
 * Tudo o que o usuário escolhe na aparência. Cores em ARGB (0xAARRGGBB) num
 * [Long], frações em 0..1. Use [sanitized] antes de confiar num valor vindo de
 * fora (preferências, entrada do usuário).
 */
data class ThemeSettings(
    val style: VisualStyle = VisualStyle.Default,
    /** Destaque dos estilos de vidro. */
    val accent: Long = DEFAULT_ACCENT,
    /** Cor principal do Synthwave. */
    val synthPrimary: Long = DEFAULT_SYNTH_PRIMARY,
    /** Cor secundária do Synthwave. */
    val synthSecondary: Long = DEFAULT_SYNTH_SECONDARY,
    /** 0 = vidro quase invisível, 1 = vidro quase opaco. */
    val glassOpacity: Float = DEFAULT_GLASS_OPACITY,
    /** Intensidade dos brilhos (bordas, foco, linhas luminosas). */
    val glowIntensity: Float = DEFAULT_GLOW,
    val wallpaper: WallpaperId = WallpaperId.Default,
    val animateWallpaper: Boolean = true,
    /** Desfoque real do fundo atrás dos painéis (pode ser desligado por desempenho). */
    val blurEnabled: Boolean = true,
) {
    /** Cópia com todos os campos dentro do intervalo válido e cores opacas. */
    fun sanitized(): ThemeSettings = copy(
        accent = sanitizeColor(accent, DEFAULT_ACCENT),
        synthPrimary = sanitizeColor(synthPrimary, DEFAULT_SYNTH_PRIMARY),
        synthSecondary = sanitizeColor(synthSecondary, DEFAULT_SYNTH_SECONDARY),
        glassOpacity = sanitizeFraction(glassOpacity, DEFAULT_GLASS_OPACITY),
        glowIntensity = sanitizeFraction(glowIntensity, DEFAULT_GLOW),
    )

    /** As duas cores principais do estilo ativo, em ARGB [Int]. */
    val primaryColor: Int
        get() = ColorMath.fromLong(if (style.usesAccent) accent else synthPrimary)

    companion object {
        const val DEFAULT_ACCENT: Long = 0xFF3EE6D6
        const val DEFAULT_SYNTH_PRIMARY: Long = 0xFFFF2E97
        const val DEFAULT_SYNTH_SECONDARY: Long = 0xFF22D3FF
        const val DEFAULT_GLASS_OPACITY: Float = 0.35f
        const val DEFAULT_GLOW: Float = 0.6f

        val Default: ThemeSettings = ThemeSettings()

        internal fun sanitizeFraction(value: Float, fallback: Float): Float =
            if (value.isNaN() || value.isInfinite()) fallback else value.coerceIn(0f, 1f)

        /** Mantém só os 32 bits ARGB e força alfa total (destaque nunca é translúcido). */
        internal fun sanitizeColor(value: Long, fallback: Long): Long {
            if (value < 0L || value > 0xFFFFFFFFL) return fallback
            return (value and 0x00FFFFFFL) or 0xFF000000L
        }
    }
}

/**
 * Serialização das [ThemeSettings] para pares chave/valor, independente do
 * Android: o [ThemeStore] grava o mapa num SharedPreferences, e os testes da
 * JVM exercitam a mesma lógica. A leitura nunca lança exceção: tipo errado,
 * valor fora do intervalo, NaN ou nome desconhecido viram o padrão.
 */
object ThemeCodec {
    const val VERSION: Int = 1

    const val KEY_VERSION = "version"
    const val KEY_STYLE = "style"
    const val KEY_ACCENT = "accent"
    const val KEY_SYNTH_PRIMARY = "synth_primary"
    const val KEY_SYNTH_SECONDARY = "synth_secondary"
    const val KEY_GLASS_OPACITY = "glass_opacity"
    const val KEY_GLOW = "glow_intensity"
    const val KEY_WALLPAPER = "wallpaper"
    const val KEY_ANIMATE = "animate_wallpaper"
    const val KEY_BLUR = "blur_enabled"

    /** Valores só dos tipos que o SharedPreferences aceita: Int, Long, Float, Boolean, String. */
    fun encode(settings: ThemeSettings): Map<String, Any> {
        val s = settings.sanitized()
        return linkedMapOf(
            KEY_VERSION to VERSION,
            KEY_STYLE to s.style.name,
            KEY_ACCENT to s.accent,
            KEY_SYNTH_PRIMARY to s.synthPrimary,
            KEY_SYNTH_SECONDARY to s.synthSecondary,
            KEY_GLASS_OPACITY to s.glassOpacity,
            KEY_GLOW to s.glowIntensity,
            KEY_WALLPAPER to s.wallpaper.name,
            KEY_ANIMATE to s.animateWallpaper,
            KEY_BLUR to s.blurEnabled,
        )
    }

    /** Lê com [read] (que devolve o valor cru da chave, ou `null`). */
    fun decode(read: (String) -> Any?): ThemeSettings {
        val d = ThemeSettings.Default
        fun safeRead(key: String): Any? = try {
            read(key)
        } catch (_: Exception) {
            null
        }
        return ThemeSettings(
            style = VisualStyle.fromName(safeRead(KEY_STYLE) as? String),
            accent = color(safeRead(KEY_ACCENT), d.accent),
            synthPrimary = color(safeRead(KEY_SYNTH_PRIMARY), d.synthPrimary),
            synthSecondary = color(safeRead(KEY_SYNTH_SECONDARY), d.synthSecondary),
            glassOpacity = fraction(safeRead(KEY_GLASS_OPACITY), d.glassOpacity),
            glowIntensity = fraction(safeRead(KEY_GLOW), d.glowIntensity),
            wallpaper = WallpaperId.fromName(safeRead(KEY_WALLPAPER) as? String),
            animateWallpaper = bool(safeRead(KEY_ANIMATE), d.animateWallpaper),
            blurEnabled = bool(safeRead(KEY_BLUR), d.blurEnabled),
        ).sanitized()
    }

    fun decode(map: Map<String, *>): ThemeSettings = decode { map[it] }

    private fun color(raw: Any?, fallback: Long): Long {
        val value: Long = when (raw) {
            is Long -> raw
            // Um Int com sinal (0xFF...... negativo) é o mesmo ARGB de 32 bits.
            is Int -> raw.toLong() and 0xFFFFFFFFL
            is String -> ColorMath.parseHex(raw)?.let { ColorMath.toLong(it) } ?: return fallback
            else -> return fallback
        }
        return ThemeSettings.sanitizeColor(value, fallback)
    }

    private fun fraction(raw: Any?, fallback: Float): Float {
        val value: Float = when (raw) {
            is Float -> raw
            is Double -> raw.toFloat()
            is Int -> raw.toFloat()
            is Long -> raw.toFloat()
            is String -> raw.toFloatOrNull() ?: return fallback
            else -> return fallback
        }
        return ThemeSettings.sanitizeFraction(value, fallback)
    }

    private fun bool(raw: Any?, fallback: Boolean): Boolean = when (raw) {
        is Boolean -> raw
        is String -> raw.toBooleanStrictOrNull() ?: fallback
        else -> fallback
    }
}
