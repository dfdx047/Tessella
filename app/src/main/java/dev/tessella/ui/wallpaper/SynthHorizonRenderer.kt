// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.tessella.ui.theme.ColorMath
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 5. Synth Horizon: um horizonte geométrico nas duas cores. Um sol fatiado
 * por faixas que descem, cordilheiras feitas de ondas matemáticas (produto
 * de senoides) que se abrem no centro para revelar o sol, e um piso em
 * perspectiva cuja grade avança na direção de quem olha.
 */
internal class SynthHorizonRenderer : WallpaperRenderer() {
    private val layers = 5
    private val samples = 96

    private var horizon = 0f
    private var focal = 1f
    private var sunX = 0f
    private var sunY = 0f
    private var sunR = 1f

    private val sky = Paint()
    private val floor = Paint()
    private val sun = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sunGlow = Paint()
    private val ridgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var ridgeStroke: Array<Paint> = emptyArray()
    private val ridgeFillPath = Path()
    private val ridgeLinePath = Path()
    private var longitudinal = FloatArray(0)
    private var longitudinalPaint = Paint()
    private var transverse: Array<LineBatch> = emptyArray()
    private var transversePaint: Array<Paint> = emptyArray()
    private var horizonPaint = Paint()
    private var horizonGlow = Paint()

    override fun onPrepare() {
        val c = colors
        horizon = h * if (w >= h) 0.60f else 0.56f
        focal = h * 0.9f
        sunR = min(w, h) * 0.21f
        sunX = w * 0.5f
        sunY = horizon - sunR * 0.62f

        val skyMid = ColorMath.lerp(c.top, c.secondary, 0.22f)
        val skyLow = ColorMath.lerp(ColorMath.lerp(c.secondary, c.primary, 0.55f), c.top, 0.45f)
        sky.shader = LinearGradient(
            0f, 0f, 0f, horizon,
            intArrayOf(c.bottom, c.top, skyMid, skyLow),
            floatArrayOf(0f, 0.35f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
        floor.shader = LinearGradient(
            0f, horizon, 0f, h,
            intArrayOf(ColorMath.lerp(c.bottom, c.primary, 0.14f), c.bottom),
            null,
            Shader.TileMode.CLAMP,
        )
        sun.shader = LinearGradient(
            0f, sunY - sunR, 0f, sunY + sunR,
            intArrayOf(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.45f), c.primary, c.secondary),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        sun.alpha = (255 * (0.55f + 0.35f * gain)).toInt().coerceIn(0, 255)
        sunGlow.shader = RadialGradient(
            sunX, sunY, sunR * 2.6f,
            intArrayOf(argbAlpha(c.primary, 0.32f * gain), argbAlpha(c.secondary, 0.08f * gain), 0),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        ridgeFill.color = ColorMath.lerp(c.bottom, c.top, 0.5f)
        ridgeStroke = Array(layers) { l ->
            val near = l / (layers - 1f)
            linePaint(ColorMath.WHITE, (0.25f + 0.55f * near) * gain, 1.2f + 1.4f * near).apply {
                shader = LinearGradient(
                    0f, 0f, w, 0f,
                    intArrayOf(c.secondary, c.primary, c.secondary),
                    null,
                    Shader.TileMode.CLAMP,
                )
                color = ColorMath.withAlpha(ColorMath.WHITE, (0.25f + 0.55f * near) * gain)
            }
        }

        // Linhas que fogem para o ponto de fuga: geometria fixa, feita uma vez.
        val count = 31
        longitudinal = FloatArray(count * 4)
        val zFar = 40f
        val zNear = 0.35f
        for (i in 0 until count) {
            val x = (i - (count - 1) / 2f) * 1.1f
            longitudinal[i * 4] = w * 0.5f + focal * x / zFar
            longitudinal[i * 4 + 1] = horizon + focal / zFar
            longitudinal[i * 4 + 2] = w * 0.5f + focal * x / zNear
            longitudinal[i * 4 + 3] = horizon + focal / zNear
        }
        longitudinalPaint = linePaint(c.primary, 0.30f * gain, 1.3f)
        transverse = Array(3) { LineBatch(48) }
        transversePaint = Array(3) { b ->
            val near = 1f - b / 2f
            linePaint(ColorMath.lerp(c.secondary, c.primary, near), (0.12f + 0.45f * near) * gain, 1f + 1.2f * near)
        }
        horizonPaint = linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.4f), 0.9f * gain, 2.2f)
        horizonGlow.shader = LinearGradient(
            0f, horizon - h * 0.03f, 0f, horizon + h * 0.03f,
            intArrayOf(0, argbAlpha(c.primary, 0.35f * gain), 0),
            null,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas, t: Float) {
        canvas.drawRect(0f, 0f, w, horizon, sky)
        canvas.drawRect(0f, 0f, w, horizon, sunGlow)
        canvas.drawCircle(sunX, sunY, sunR, sun)

        // Faixas do sol: recortes com o próprio gradiente do céu, descendo devagar.
        val spacing = sunR * 0.17f
        val offset = (t * sunR * 0.035f) % spacing
        var y = sunY - sunR * 0.22f + offset
        var i = 0
        while (y < sunY + sunR) {
            val thick = sunR * 0.014f * (1f + i * 1.1f)
            canvas.drawRect(sunX - sunR - 2f, y, sunX + sunR + 2f, y + thick, sky)
            y += spacing
            i++
        }

        // Cordilheiras de ondas: do fundo para a frente, cada uma tapa a anterior.
        for (l in 0 until layers) {
            val near = l / (layers - 1f)
            val base = horizon + 1f
            val amp = h * (0.05f + 0.06f * near)
            val f1 = 0.011f / (unit * (1f + near * 0.8f))
            val f2 = 0.0047f / (unit * (1f + near * 0.5f))
            val p = l * 1.7f
            ridgeFillPath.rewind()
            ridgeLinePath.rewind()
            ridgeFillPath.moveTo(0f, base)
            for (k in 0..samples) {
                val x = w * k / samples
                val xn = abs(x / w - 0.5f)
                var e = ((xn - 0.08f - 0.06f * near) / 0.3f).coerceIn(0f, 1f)
                e = e * e * (3f - 2f * e)
                val wave = (0.5f + 0.5f * sin(f1 * x + p + 0.12f * t)) * (0.55f + 0.45f * cos(f2 * x - p - 0.07f * t))
                val yy = base - amp * e * wave
                ridgeFillPath.lineTo(x, yy)
                if (k == 0) ridgeLinePath.moveTo(x, yy) else ridgeLinePath.lineTo(x, yy)
            }
            ridgeFillPath.lineTo(w, base)
            ridgeFillPath.close()
            canvas.drawPath(ridgeFillPath, ridgeFill)
            canvas.drawPath(ridgeLinePath, ridgeStroke[l])
        }

        // Piso: gradiente, linhas de fuga fixas e linhas transversais que avançam.
        canvas.drawRect(0f, horizon, w, h, floor)
        canvas.save()
        canvas.clipRect(0f, horizon, w, h)
        canvas.drawLines(longitudinal, longitudinalPaint)
        val frac = (t * 0.9f) % 1f
        for (k in 0 until 48) {
            val z = k + 1f - frac
            if (z <= 0.2f) continue
            val yy = horizon + focal / z
            if (yy > h + 4f) continue
            if (z > 36f) break
            val band = if (z < 4f) 0 else if (z < 12f) 1 else 2
            transverse[band].add(0f, yy, w, yy)
        }
        for (b in 2 downTo 0) transverse[b].flush(canvas, transversePaint[b])
        canvas.restore()

        canvas.drawRect(0f, horizon - h * 0.03f, w, horizon + h * 0.03f, horizonGlow)
        canvas.drawLine(0f, horizon, w, horizon, horizonPaint)
    }
}
