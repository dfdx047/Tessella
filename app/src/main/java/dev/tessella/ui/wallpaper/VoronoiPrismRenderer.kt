// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import dev.tessella.ui.theme.ColorMath
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * 3. Voronoi Prism: células de Voronoi como placas de vidro prismático,
 * separadas por frestas luminosas. Um feixe de luz largo varre a parede bem
 * devagar; as células que ele cruza acendem e as suas arestas se dispersam
 * nas duas cores (aberração cromática), como luz atravessando um prisma.
 *
 * Os sítios e os polígonos são calculados uma vez; por quadro só mudam alfas
 * e transformações do Canvas.
 */
internal class VoronoiPrismRenderer : WallpaperRenderer() {
    private var paths: Array<Path> = emptyArray()
    private var shaders: Array<Shader> = emptyArray()
    private var centerX = FloatArray(0)
    private var centerY = FloatArray(0)
    private var phase = FloatArray(0)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var edge = Paint()
    private var dispersion = Paint()
    private val beam = Paint()
    private var beamWidth = 1f
    private var diagonal = 1f

    override fun onPrepare() {
        val random = Random(1729)
        diagonal = hypot(w, h)
        val cell = max(w, h) / 7.2f
        val left = -w * 0.08f
        val top = -h * 0.08f
        val right = w * 1.08f
        val bottom = h * 1.08f
        val gx = ceil((right - left) / cell).toInt()
        val gy = ceil((bottom - top) / cell).toInt()
        val cw = (right - left) / gx
        val ch = (bottom - top) / gy
        val n = gx * gy
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (j in 0 until gy) for (i in 0 until gx) {
            val k = j * gx + i
            xs[k] = left + (i + 0.5f + (random.nextFloat() - 0.5f) * 0.85f) * cw
            ys[k] = top + (j + 0.5f + (random.nextFloat() - 0.5f) * 0.85f) * ch
        }
        val cells = GeometryMath.voronoiCells(xs, ys, left, top, right, bottom)

        val c = colors
        val mid = ColorMath.lerp(c.primary, c.secondary, 0.5f)
        centerX = FloatArray(n)
        centerY = FloatArray(n)
        phase = FloatArray(n) { random.nextFloat() * (2f * PI.toFloat()) }
        paths = Array(n) { Path() }
        shaders = Array(n) { k ->
            val poly = cells[k]
            val count = poly.size / 2
            var mx = 0f
            var my = 0f
            for (v in 0 until count) {
                mx += poly[v * 2]
                my += poly[v * 2 + 1]
            }
            if (count > 0) {
                mx /= count
                my /= count
            }
            centerX[k] = mx
            centerY[k] = my
            // Encolhe a célula em direção ao centro: a fresta entre as placas.
            val inset = 0.955f
            val path = paths[k]
            for (v in 0 until count) {
                val x = mx + (poly[v * 2] - mx) * inset
                val y = my + (poly[v * 2 + 1] - my) * inset
                if (v == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            val angle = random.nextFloat() * 2f * PI.toFloat()
            val r = cell * 0.7f
            LinearGradient(
                mx - cos(angle) * r, my - sin(angle) * r,
                mx + cos(angle) * r, my + sin(angle) * r,
                intArrayOf(argbAlpha(c.primary, 0.55f), argbAlpha(mid, 0.22f), argbAlpha(c.secondary, 0.12f)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        edge = linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.35f), 0.5f, 1.8f)
        dispersion = linePaint(c.secondary, 0.4f, 1.4f)

        beamWidth = diagonal * 0.17f
        beam.shader = LinearGradient(
            0f, -beamWidth, 0f, beamWidth,
            intArrayOf(
                0,
                argbAlpha(ColorMath.WHITE, 0.05f * gain),
                argbAlpha(c.primary, 0.16f * gain),
                argbAlpha(ColorMath.WHITE, 0.05f * gain),
                0,
            ),
            floatArrayOf(0f, 0.35f, 0.5f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas, t: Float) {
        val angle = 0.55f + 0.05f * sin(0.05f * t)
        val nx = cos(angle)
        val ny = sin(angle)
        // Fase escolhida para o quadro parado (t = 14 s) ter o feixe perto do centro.
        val position = sin(0.11f * (t - 14f) + 0.35f) * diagonal * 0.42f
        val width2 = beamWidth * beamWidth
        val g = gain
        val disp = 2.2f * unit + 1f

        canvas.save()
        canvas.translate(sin(0.031f * t) * w * 0.03f, cos(0.026f * t) * h * 0.03f)
        for (k in paths.indices) {
            val d = (centerX[k] - w * 0.5f) * nx + (centerY[k] - h * 0.5f) * ny - position
            val light = exp(-(d * d) / width2)
            val shimmer = 0.5f + 0.5f * sin(0.35f * t + phase[k])
            fill.shader = shaders[k]
            fill.alpha = (255f * (0.05f + 0.55f * light + 0.07f * shimmer) * g).toInt().coerceIn(0, 255)
            canvas.drawPath(paths[k], fill)
            edge.alpha = (255f * (0.26f + 0.66f * light) * g).toInt().coerceIn(0, 255)
            canvas.drawPath(paths[k], edge)
            if (light > 0.35f) {
                dispersion.alpha = (255f * 0.55f * light * g).toInt().coerceIn(0, 255)
                canvas.translate(disp, disp * 0.5f)
                canvas.drawPath(paths[k], dispersion)
                canvas.translate(-disp, -disp * 0.5f)
            }
        }
        canvas.restore()

        // O feixe: um gradiente fixo, posicionado só pela matriz do Canvas.
        canvas.save()
        canvas.translate(w * 0.5f + nx * position, h * 0.5f + ny * position)
        canvas.rotate(Math.toDegrees(atan2(-nx, ny).toDouble()).toFloat())
        canvas.drawRect(-diagonal, -beamWidth, diagonal, beamWidth, beam)
        canvas.restore()
    }
}
