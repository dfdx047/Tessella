// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Os ícones do Tessella: traço fino, geometria simples numa grade de 24
 * unidades, desenhados em Canvas (sem depender de fontes de ícones). Cada
 * glifo segue a cor de conteúdo atual, então combina com qualquer estilo.
 */
enum class Glyph {
    Add, Data, Settings, Search, Back, Chevron, Close, Up, Down, Play, Refresh, Map,
    Controller, Trash, Info, Check, Link, Folder, Language, Palette, Engine, Display,
    Update, Sliders, Storage, Home, Layers, Stats, Sparkle, Grid, Carousel,
    YouTube, Discord, Kofi, GitHub,
}

@Composable
fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    color: Color = LocalContentColor.current,
) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val g = GlyphPen(this, u, color, stroke)
        g.draw(glyph)
    }
}

/** Utilitário de desenho em unidades da grade de 24. */
private class GlyphPen(val scope: DrawScope, val u: Float, val color: Color, val stroke: Stroke) {
    fun p(x: Float, y: Float) = Offset(x * u, y * u)

    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        scope.drawLine(color, p(x1, y1), p(x2, y2), stroke.width, StrokeCap.Round)

    fun poly(vararg xy: Float, close: Boolean = false, fill: Boolean = false) {
        val path = Path()
        path.moveTo(xy[0] * u, xy[1] * u)
        var i = 2
        while (i < xy.size) {
            path.lineTo(xy[i] * u, xy[i + 1] * u)
            i += 2
        }
        if (close || fill) path.close()
        if (fill) scope.drawPath(path, color) else scope.drawPath(path, color, style = stroke)
    }

    fun circle(cx: Float, cy: Float, r: Float, fill: Boolean = false) {
        if (fill) scope.drawCircle(color, r * u, p(cx, cy)) else scope.drawCircle(color, r * u, p(cx, cy), style = stroke)
    }

    fun rect(x: Float, y: Float, w: Float, h: Float, radius: Float = 0f) =
        scope.drawRoundRect(color, p(x, y), Size(w * u, h * u), CornerRadius(radius * u), style = stroke)

    /** Hexágono de ponta para cima, centrado em (cx, cy). */
    fun hexPoints(cx: Float, cy: Float, r: Float): FloatArray {
        val out = FloatArray(12)
        for (k in 0 until 6) {
            val a = Math.toRadians(-90.0 + 60.0 * k)
            out[k * 2] = cx + r * cos(a).toFloat()
            out[k * 2 + 1] = cy + r * sin(a).toFloat()
        }
        return out
    }

    fun draw(glyph: Glyph) {
        when (glyph) {
            Glyph.Add -> {
                line(12f, 5f, 12f, 19f)
                line(5f, 12f, 19f, 12f)
            }
            Glyph.Data -> {
                poly(4f, 14f, 4f, 19f, 20f, 19f, 20f, 14f)
                line(12f, 4f, 12f, 14.5f)
                poly(8f, 10.5f, 12f, 14.5f, 16f, 10.5f)
            }
            Glyph.Settings -> {
                poly(*hexPoints(12f, 12f, 8.5f), close = true)
                circle(12f, 12f, 3f)
            }
            Glyph.Search -> {
                circle(10.5f, 10.5f, 6f)
                line(15f, 15f, 20f, 20f)
            }
            Glyph.Back -> poly(15f, 5f, 8f, 12f, 15f, 19f)
            Glyph.Chevron -> poly(9f, 5f, 16f, 12f, 9f, 19f)
            Glyph.Close -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            Glyph.Up -> poly(6f, 15f, 12f, 9f, 18f, 15f)
            Glyph.Down -> poly(6f, 9f, 12f, 15f, 18f, 9f)
            Glyph.Play -> poly(8f, 5f, 19f, 12f, 8f, 19f, fill = true)
            Glyph.Refresh -> {
                scope.drawArc(
                    color, -60f, 300f, false,
                    topLeft = p(5f, 5f), size = Size(14f * u, 14f * u), style = stroke,
                )
                poly(15.5f, 3.5f, 15.5f, 6.4f, 18.4f, 6.4f)
            }
            Glyph.Map -> {
                val h = hexPoints(12f, 12f, 9f)
                poly(*h, close = true)
                // A tessela: um cubo isométrico visto de cima.
                line(12f, 12f, h[2], h[3])
                line(12f, 12f, h[10], h[11])
                line(12f, 12f, h[6], h[7])
            }
            Glyph.Controller -> {
                rect(2.5f, 7f, 19f, 11f, 5f)
                line(6.5f, 12.5f, 10f, 12.5f)
                line(8.25f, 10.75f, 8.25f, 14.25f)
                circle(15.5f, 11.3f, 1.1f, fill = true)
                circle(17.8f, 13.6f, 1.1f, fill = true)
            }
            Glyph.Trash -> {
                line(4.5f, 7f, 19.5f, 7f)
                poly(9.5f, 7f, 9.5f, 4.5f, 14.5f, 4.5f, 14.5f, 7f)
                poly(6.5f, 7f, 7.5f, 19.5f, 16.5f, 19.5f, 17.5f, 7f)
            }
            Glyph.Info -> {
                circle(12f, 12f, 9f)
                line(12f, 11f, 12f, 16.5f)
                circle(12f, 7.8f, 1.1f, fill = true)
            }
            Glyph.Check -> poly(5f, 12.5f, 10f, 17.5f, 19f, 7f)
            Glyph.Link -> {
                poly(12f, 5f, 5f, 5f, 5f, 19f, 19f, 19f, 19f, 12f)
                line(11f, 13f, 19.5f, 4.5f)
                poly(14f, 4.5f, 19.5f, 4.5f, 19.5f, 10f)
            }
            Glyph.Folder -> poly(3f, 6.5f, 9.5f, 6.5f, 11.5f, 9f, 21f, 9f, 21f, 18.5f, 3f, 18.5f, close = true)
            Glyph.Language -> {
                circle(12f, 12f, 9f)
                scope.drawOval(color, p(8f, 3f), Size(8f * u, 18f * u), style = stroke)
                line(3.5f, 9f, 20.5f, 9f)
                line(3.5f, 15f, 20.5f, 15f)
            }
            Glyph.Palette -> {
                poly(*hexPoints(12f, 12f, 9f), close = true)
                poly(*hexPoints(12f, 12f, 4f), fill = true)
            }
            Glyph.Engine -> {
                rect(7f, 7f, 10f, 10f, 1.5f)
                for (k in listOf(10f, 14f)) {
                    line(k, 3.5f, k, 7f)
                    line(k, 17f, k, 20.5f)
                    line(3.5f, k, 7f, k)
                    line(17f, k, 20.5f, k)
                }
            }
            Glyph.Display -> {
                rect(3f, 4.5f, 18f, 12f, 2f)
                line(12f, 16.5f, 12f, 19.5f)
                line(8.5f, 19.5f, 15.5f, 19.5f)
            }
            Glyph.Update -> {
                circle(12f, 12f, 9f)
                line(12f, 7f, 12f, 16f)
                poly(8.5f, 12.5f, 12f, 16f, 15.5f, 12.5f)
            }
            Glyph.Sliders -> {
                line(4f, 7f, 20f, 7f)
                line(4f, 12f, 20f, 12f)
                line(4f, 17f, 20f, 17f)
                circle(9f, 7f, 2f, fill = true)
                circle(15f, 12f, 2f, fill = true)
                circle(7f, 17f, 2f, fill = true)
            }
            Glyph.Storage -> {
                rect(3.5f, 6f, 17f, 12f, 2.5f)
                line(7f, 14.5f, 12f, 14.5f)
                circle(16.5f, 14.5f, 1.1f, fill = true)
            }
            Glyph.Home -> {
                poly(4f, 11f, 12f, 4f, 20f, 11f)
                poly(6.5f, 9.5f, 6.5f, 19.5f, 17.5f, 19.5f, 17.5f, 9.5f)
            }
            Glyph.Layers -> {
                poly(12f, 4f, 20f, 8f, 12f, 12f, 4f, 8f, close = true)
                poly(4f, 12f, 12f, 16f, 20f, 12f)
                poly(4f, 16f, 12f, 20f, 20f, 16f)
            }
            Glyph.Stats -> {
                line(4f, 20f, 20f, 20f)
                line(7f, 17f, 7f, 12f)
                line(12f, 17f, 12f, 7f)
                line(17f, 17f, 17f, 10f)
            }
            Glyph.Sparkle -> poly(
                12f, 3f, 14f, 10f, 21f, 12f, 14f, 14f, 12f, 21f, 10f, 14f, 3f, 12f, 10f, 10f,
                close = true,
            )
            Glyph.Grid -> {
                rect(4f, 4f, 7f, 7f, 1.5f)
                rect(13f, 4f, 7f, 7f, 1.5f)
                rect(4f, 13f, 7f, 7f, 1.5f)
                rect(13f, 13f, 7f, 7f, 1.5f)
            }
            Glyph.Carousel -> {
                rect(7.5f, 5f, 9f, 14f, 2f)
                poly(5f, 7.5f, 3f, 7.5f, 3f, 16.5f, 5f, 16.5f)
                poly(19f, 7.5f, 21f, 7.5f, 21f, 16.5f, 19f, 16.5f)
            }
            Glyph.YouTube -> {
                rect(2.5f, 5.5f, 19f, 13f, 3.5f)
                poly(10f, 9f, 16f, 12f, 10f, 15f, fill = true)
            }
            Glyph.Discord -> {
                poly(
                    5.5f, 7.5f, 9f, 6.2f, 10f, 7.8f, 14f, 7.8f, 15f, 6.2f, 18.5f, 7.5f,
                    20.5f, 16.2f, 16.8f, 18f, 15.2f, 16f, 8.8f, 16f, 7.2f, 18f, 3.5f, 16.2f,
                    close = true,
                )
                circle(9.2f, 12.2f, 1.25f, fill = true)
                circle(14.8f, 12.2f, 1.25f, fill = true)
            }
            Glyph.Kofi -> {
                poly(4f, 8f, 16f, 8f, 16f, 14.5f, 14f, 17.5f, 6f, 17.5f, 4f, 14.5f, close = true)
                poly(16f, 9.5f, 19f, 9.5f, 20f, 11f, 19f, 13.5f, 16f, 13.5f)
                line(5.5f, 20f, 14.5f, 20f)
                poly(10f, 11.2f, 11.4f, 10.2f, 12.5f, 11.4f, 10f, 14.2f, 7.5f, 11.4f, 8.6f, 10.2f, fill = true)
            }
            Glyph.GitHub -> {
                circle(7.5f, 6.5f, 2f)
                circle(16.5f, 6.5f, 2f)
                circle(7.5f, 17.5f, 2f)
                line(7.5f, 8.5f, 7.5f, 15.5f)
                poly(16.5f, 8.5f, 16.5f, 11.5f, 12f, 13f, 7.5f, 14.5f)
            }
        }
    }
}
