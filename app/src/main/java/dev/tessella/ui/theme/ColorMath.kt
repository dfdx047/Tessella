// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.theme

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Matemática de cor pura (sem tipos do Android), testável na JVM.
 *
 * Todas as cores são ARGB empacotado em [Int] (0xAARRGGBB), o mesmo formato de
 * `android.graphics.Color`. Os cálculos de contraste seguem a WCAG 2.x:
 * luminância relativa sobre sRGB linearizado e razão (L1 + 0,05) / (L2 + 0,05).
 */
object ColorMath {

    const val WHITE: Int = -0x1 // 0xFFFFFFFF
    const val BLACK: Int = -0x1000000 // 0xFF000000

    /** Contraste mínimo da WCAG AA para texto de corpo. */
    const val AA_BODY: Double = 4.5

    /** Contraste mínimo da WCAG AA para texto grande e elementos gráficos. */
    const val AA_LARGE: Double = 3.0

    fun alpha(color: Int): Int = (color ushr 24) and 0xFF
    fun red(color: Int): Int = (color shr 16) and 0xFF
    fun green(color: Int): Int = (color shr 8) and 0xFF
    fun blue(color: Int): Int = color and 0xFF

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Converte o ARGB guardado em [Long] (formato das preferências) para [Int]. */
    fun fromLong(value: Long): Int = (value and 0xFFFFFFFFL).toInt()

    /** Converte para [Long] sem sinal, como é guardado nas preferências. */
    fun toLong(color: Int): Long = color.toLong() and 0xFFFFFFFFL

    /** Força alfa total, preservando o RGB. */
    fun opaque(color: Int): Int = color or BLACK

    /** Troca o alfa por [alpha] (0..1), sempre limitado ao intervalo válido. */
    fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    /** Fração de alfa (0..1) da cor. */
    fun alphaFraction(color: Int): Float = (alpha(color) / 255f).coerceIn(0f, 1f)

    /** Interpolação linear componente a componente em sRGB (inclui o alfa). */
    fun lerp(from: Int, to: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        fun mix(a: Int, b: Int) = (a + (b - a) * t).roundToInt()
        return argb(
            mix(alpha(from), alpha(to)),
            mix(red(from), red(to)),
            mix(green(from), green(to)),
            mix(blue(from), blue(to)),
        )
    }

    /**
     * Composição "source over": [foreground] (com seu alfa) sobre [background].
     * O resultado é opaco quando o fundo é opaco.
     */
    fun compositeOver(foreground: Int, background: Int): Int {
        val fa = alphaFraction(foreground)
        val ba = alphaFraction(background)
        val outA = (fa + ba * (1f - fa)).coerceIn(0f, 1f)
        if (outA <= 0f) return 0
        fun channel(f: Int, b: Int): Int =
            ((f * fa + b * ba * (1f - fa)) / outA).roundToInt()
        return argb(
            (outA * 255f).roundToInt(),
            channel(red(foreground), red(background)),
            channel(green(foreground), green(background)),
            channel(blue(foreground), blue(background)),
        )
    }

    // ---------------------------------------------------------------- HSV

    /**
     * HSV → ARGB. [hue] em graus (qualquer valor; é normalizado para 0..360),
     * [saturation] e [value] em 0..1, [alpha] em 0..1.
     */
    fun hsvToArgb(hue: Float, saturation: Float, value: Float, alpha: Float = 1f): Int {
        val h = normalizeHue(hue)
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val hp = h / 60f
        val x = c * (1f - abs(hp % 2f - 1f))
        val m = v - c
        val r: Float
        val g: Float
        val b: Float
        when (floor(hp).toInt().coerceIn(0, 5)) {
            0 -> { r = c; g = x; b = 0f }
            1 -> { r = x; g = c; b = 0f }
            2 -> { r = 0f; g = c; b = x }
            3 -> { r = 0f; g = x; b = c }
            4 -> { r = x; g = 0f; b = c }
            else -> { r = c; g = 0f; b = x }
        }
        return argb(
            (alpha.coerceIn(0f, 1f) * 255f).roundToInt(),
            ((r + m) * 255f).roundToInt(),
            ((g + m) * 255f).roundToInt(),
            ((b + m) * 255f).roundToInt(),
        )
    }

    /**
     * ARGB → HSV. Escreve em [out] (matiz em graus 0..360, saturação e valor
     * em 0..1) e devolve o próprio [out], para quem quiser evitar alocações.
     */
    fun argbToHsv(color: Int, out: FloatArray = FloatArray(3)): FloatArray {
        val r = red(color) / 255f
        val g = green(color) / 255f
        val b = blue(color) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val hue = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        out[0] = normalizeHue(hue)
        out[1] = if (maxC == 0f) 0f else (delta / maxC).coerceIn(0f, 1f)
        out[2] = maxC.coerceIn(0f, 1f)
        return out
    }

    fun normalizeHue(hue: Float): Float {
        if (hue.isNaN()) return 0f
        val h = hue % 360f
        return if (h < 0f) h + 360f else h
    }

    /** Gira a matiz em [degrees] e multiplica saturação/valor pelos fatores dados. */
    fun shift(color: Int, degrees: Float, saturationScale: Float = 1f, valueScale: Float = 1f): Int {
        val hsv = argbToHsv(color)
        return hsvToArgb(
            hsv[0] + degrees,
            (hsv[1] * saturationScale).coerceIn(0f, 1f),
            (hsv[2] * valueScale).coerceIn(0f, 1f),
            alphaFraction(color),
        )
    }

    // ----------------------------------------------------------- contraste

    /** Canal sRGB (0..1) para linear. */
    fun srgbToLinear(channel: Double): Double =
        if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

    /** Luminância relativa WCAG (0..1). O alfa é ignorado. */
    fun relativeLuminance(color: Int): Double {
        val r = srgbToLinear(red(color) / 255.0)
        val g = srgbToLinear(green(color) / 255.0)
        val b = srgbToLinear(blue(color) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** Razão de contraste WCAG (1..21) entre duas cores, ignorando alfa. */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val hi = max(la, lb)
        val lo = min(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    /**
     * Devolve uma versão opaca de [foreground] com contraste de pelo menos
     * [minRatio] contra [background] (tratado como opaco), mudando o mínimo
     * possível: mistura a cor em direção ao branco ou ao preto, o que estiver
     * do lado certo do fundo. Para [minRatio] ≤ 4,58 sempre há solução (branco
     * ou preto contra qualquer fundo atinge pelo menos √21 ≈ 4,58); acima disso
     * devolve o extremo de maior contraste.
     */
    fun ensureContrast(foreground: Int, background: Int, minRatio: Double = AA_BODY): Int {
        val fg = opaque(foreground)
        val bg = opaque(background)
        if (contrastRatio(fg, bg) >= minRatio) return fg

        val lumBg = relativeLuminance(bg)
        val preferLighter = relativeLuminance(fg) >= lumBg
        val first = if (preferLighter) WHITE else BLACK
        val second = if (preferLighter) BLACK else WHITE
        val target = when {
            contrastRatio(first, bg) >= minRatio -> first
            contrastRatio(second, bg) >= minRatio -> second
            else -> return if (contrastRatio(WHITE, bg) >= contrastRatio(BLACK, bg)) WHITE else BLACK
        }
        val towardWhite = target == WHITE

        // O predicado "está do lado certo do fundo e já tem contraste" é
        // monótono em t, então a busca binária acha o menor t que o satisfaz.
        fun ok(color: Int): Boolean {
            val l = relativeLuminance(color)
            val sideOk = if (towardWhite) l >= lumBg else l <= lumBg
            return sideOk && contrastRatio(color, bg) >= minRatio
        }

        var lo = 0f
        var hi = 1f
        repeat(20) {
            val mid = (lo + hi) * 0.5f
            if (ok(lerp(fg, target, mid))) hi = mid else lo = mid
        }
        // O arredondamento para 8 bits pode tirar o resultado do limite; sobe
        // um pouco até passar, e em último caso usa o próprio extremo.
        var t = hi
        while (t < 1f) {
            val candidate = lerp(fg, target, t)
            if (ok(candidate)) return candidate
            t = (t + 0.01f).coerceAtMost(1f)
        }
        return target
    }

    // ---------------------------------------------------------------- hex

    /** "#RRGGBB" (ou "#AARRGGBB" com [withAlpha]), em maiúsculas. */
    fun toHex(color: Int, withAlpha: Boolean = false): String {
        val digits = if (withAlpha) 8 else 6
        val value = if (withAlpha) toLong(color) else (color and 0xFFFFFF).toLong()
        return "#" + value.toString(16).uppercase().padStart(digits, '0')
    }

    /**
     * Lê "#RGB", "#RRGGBB" ou "#AARRGGBB" (o "#" é opcional). Devolve `null`
     * para qualquer entrada inválida; nunca lança exceção.
     */
    fun parseHex(text: String): Int? {
        val s = text.trim().removePrefix("#")
        if (s.isEmpty() || s.any { Character.digit(it, 16) < 0 }) return null
        return when (s.length) {
            3 -> {
                val r = Character.digit(s[0], 16)
                val g = Character.digit(s[1], 16)
                val b = Character.digit(s[2], 16)
                argb(255, r * 17, g * 17, b * 17)
            }
            6 -> (s.toLong(16) or 0xFF000000L).toInt()
            8 -> s.toLong(16).toInt()
            else -> null
        }
    }
}
