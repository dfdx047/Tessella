// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.tessella.ui.theme.ColorMath
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 1. Tessella Lattice: um manto de triângulos equiláteros que se estende até
 * o horizonte e respira em ondas lentas, sob um teto de vigas em perspectiva.
 * A câmera avança devagar; o deslocamento dá a volta a cada duas fileiras,
 * o período da própria malha, então não há salto visível.
 */
internal class TessellaLatticeRenderer : WallpaperRenderer() {
    private val bands = 5
    private var cols = 0
    private var rows = 0
    private var focal = 1f
    private var horizon = 0f
    private var zNear = 1f
    private var zFar = 16f
    private var dz = 0.5f
    private var dx = 0.5f
    private var x0 = 0f

    private var sx = FloatArray(0)
    private var sy = FloatArray(0)
    private var cyl = FloatArray(0)
    private var depth = FloatArray(0)
    private var nodes = FloatArray(0)

    private var floorBatches: Array<LineBatch> = emptyArray()
    private var ceilingBatch = LineBatch(0)
    private var floorPaints: Array<Paint> = emptyArray()
    private var ceilingPaint = Paint()
    private var nodePaint = Paint()
    private val horizonGlow = Paint()

    override fun onPrepare() {
        focal = max(w, h) * 0.62f
        horizon = h * if (w >= h) 0.40f else 0.46f
        zFar = 10f
        // A primeira fileira fica logo abaixo da borda inferior da tela, e o
        // passo garante que ela nunca chegue perto do plano da câmera.
        val zBottom = focal / (h - horizon)
        zNear = max(0.6f, zBottom * 0.95f)
        dz = min(0.26f, (zNear - 0.15f) / 2f).coerceAtLeast(0.12f)
        dx = dz / 0.8660254f
        rows = ceil((zFar - zNear) / dz).toInt() + 1
        val xEdge = (w * 0.5f / focal) * zFar * 1.05f
        cols = ceil(2f * xEdge / dx).toInt() + 3
        x0 = -cols * dx * 0.5f

        val n = cols * rows
        sx = FloatArray(n)
        sy = FloatArray(n)
        cyl = FloatArray(n)
        depth = FloatArray(n)
        nodes = FloatArray(n * 2)
        floorBatches = Array(bands) { LineBatch(n * 3) }
        ceilingBatch = LineBatch(n * 2)

        val c = colors
        floorPaints = Array(bands) { k ->
            val near = 1f - k / (bands - 1f)
            val color = ColorMath.lerp(c.secondary, c.primary, near)
            linePaint(color, (0.10f + 0.58f * near.pow(1.3f)) * gain, 0.8f + 1.1f * near)
        }
        ceilingPaint = linePaint(ColorMath.lerp(c.secondary, c.primary, 0.3f), 0.24f * gain, 0.9f)
        nodePaint = pointPaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.45f), 0.9f * gain, 5.5f)

        horizonGlow.shader = RadialGradient(
            w * 0.5f, horizon, w * 0.6f,
            intArrayOf(
                argbAlpha(c.primary, 0.30f * gain),
                argbAlpha(c.secondary, 0.10f * gain),
                0,
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        ).apply {
            setLocalMatrix(Matrix().apply { setScale(1f, 0.32f, w * 0.5f, horizon) })
        }
    }

    override fun onDraw(canvas: Canvas, t: Float) {
        canvas.drawRect(0f, 0f, w, h, horizonGlow)

        val travel = t * 0.32f
        val shift = travel % (2f * dz)
        val amp = 0.32f
        val cxs = w * 0.5f
        var nodeCount = 0
        val crestLimit = zNear + (zFar - zNear) * 0.5f

        for (j in 0 until rows) {
            val z = zNear + j * dz - shift
            val wz = z + travel
            val odd = (j and 1) == 1
            for (i in 0 until cols) {
                val x = x0 + (i + if (odd) 0.5f else 0f) * dx
                val hgt = amp * (
                    sin(0.45f * x + 0.7f * t) * cos(0.38f * wz - 0.45f * t) +
                        0.55f * sin(0.29f * (x - 0.6f * wz) + 0.9f * t + 1.3f)
                    )
                val idx = j * cols + i
                val zz = max(z, 0.05f)
                sx[idx] = cxs + focal * x / zz
                sy[idx] = horizon + focal * (1f - hgt) / zz
                cyl[idx] = horizon - focal * 1.5f / zz
                depth[idx] = z
                val isCrest = hgt > amp * 0.62f && z < crestLimit
                if (isCrest && nodeCount + 2 <= nodes.size) {
                    nodes[nodeCount] = sx[idx]
                    nodes[nodeCount + 1] = sy[idx]
                    nodeCount += 2
                }
            }
        }

        val span = zFar - zNear
        for (j in 0 until rows) {
            val odd = (j and 1) == 1
            for (i in 0 until cols) {
                val a = j * cols + i
                val band = (((depth[a] - zNear) / span) * bands).toInt().coerceIn(0, bands - 1)
                val batch = floorBatches[band]
                if (i + 1 < cols) {
                    val b = a + 1
                    batch.add(sx[a], sy[a], sx[b], sy[b])
                    // Teto: só as vigas transversais, uma fileira sim, outra não.
                    if ((j % 2) == 0) ceilingBatch.add(sx[a], cyl[a], sx[b], cyl[b])
                }
                if (j + 1 < rows) {
                    // Vizinhos na fileira seguinte (deslocada meia célula).
                    val left = if (odd) i else i - 1
                    val right = left + 1
                    if (left in 0 until cols) {
                        val b = (j + 1) * cols + left
                        batch.add(sx[a], sy[a], sx[b], sy[b])
                    }
                    if (right in 0 until cols) {
                        val b = (j + 1) * cols + right
                        batch.add(sx[a], sy[a], sx[b], sy[b])
                    }
                }
            }
        }
        ceilingBatch.flush(canvas, ceilingPaint)
        for (k in bands - 1 downTo 0) floorBatches[k].flush(canvas, floorPaints[k])
        if (nodeCount > 0) canvas.drawPoints(nodes, 0, nodeCount, nodePaint)
    }
}

/**
 * 2. Hyperbolic Grid: uma casca em paraboloide hiperbólico (a "hypar" de
 * Félix Candela), desenhada pelas suas duas famílias de retas geratrizes,
 * girando devagar sobre uma grelha de piso arquitetônica. Como a superfície
 * é duplamente regrada, cada geratriz é um segmento reto: dois pontos
 * projetados por linha, nada de curvas por quadro.
 */
internal class HyperbolicGridRenderer : WallpaperRenderer() {
    private val camera = Camera3()
    private val lines = 17
    private val floorLines = 15
    private val bands = 3

    private var famA: Array<LineBatch> = emptyArray()
    private var famB: Array<LineBatch> = emptyArray()
    private var floorNear = LineBatch(0)
    private var floorFar = LineBatch(0)
    private var frame = LineBatch(0)
    private var paintsA: Array<Paint> = emptyArray()
    private var paintsB: Array<Paint> = emptyArray()
    private var floorNearPaint = Paint()
    private var floorFarPaint = Paint()
    private var framePaint = Paint()
    private var nodePaint = Paint()
    private val nodes = FloatArray(16)
    private val glow = Paint()

    override fun onPrepare() {
        camera.cx = w * 0.5f
        camera.cy = h * if (w >= h) 0.50f else 0.46f
        camera.focal = min(w, h) * 1.05f
        camera.distance = 5.4f
        famA = Array(bands) { LineBatch(lines) }
        famB = Array(bands) { LineBatch(lines) }
        floorNear = LineBatch(floorLines * 2)
        floorFar = LineBatch(floorLines * 2)
        frame = LineBatch(8)
        val c = colors
        paintsA = Array(bands) { k ->
            val near = 1f - k / (bands - 1f)
            linePaint(c.primary, (0.22f + 0.5f * near) * gain, 1.2f + 1.2f * near)
        }
        paintsB = Array(bands) { k ->
            val near = 1f - k / (bands - 1f)
            linePaint(c.secondary, (0.18f + 0.45f * near) * gain, 1.1f + 1.1f * near)
        }
        floorNearPaint = linePaint(ColorMath.lerp(c.primary, c.secondary, 0.5f), 0.24f * gain, 1f)
        floorFarPaint = linePaint(ColorMath.lerp(c.primary, c.secondary, 0.5f), 0.11f * gain, 0.8f)
        framePaint = linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.45f), 0.75f * gain, 2.6f)
        nodePaint = pointPaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.6f), 0.95f * gain, 7f)
        glow.shader = RadialGradient(
            camera.cx, camera.cy + min(w, h) * 0.18f, max(w, h) * 0.5f,
            intArrayOf(argbAlpha(c.primary, 0.20f * gain), argbAlpha(c.secondary, 0.06f), 0),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private fun band(depth: Float): Int {
        val near = camera.distance - 2.6f
        val far = camera.distance + 2.6f
        return (((depth - near) / (far - near)) * bands).toInt().coerceIn(0, bands - 1)
    }

    /** Adiciona o segmento do mundo (a → b) ao lote, se os dois pontos estiverem à frente. */
    private fun segment(
        batch: LineBatch,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
    ): Float {
        if (!camera.project(ax, ay, az)) return -1f
        val x0 = camera.sx
        val y0 = camera.sy
        val d0 = camera.depth
        if (!camera.project(bx, by, bz)) return -1f
        batch.add(x0, y0, camera.sx, camera.sy)
        return (d0 + camera.depth) * 0.5f
    }

    override fun onDraw(canvas: Canvas, t: Float) {
        canvas.drawRect(0f, 0f, w, h, glow)
        camera.setAngles(0.6f + 0.085f * t, 0.40f)
        val s = 1.75f
        val k = 0.85f + 0.12f * sin(0.27f * t)
        val lift = 0.35f
        val floorY = -1.7f

        // Grelha do piso, que gira junto com a casca.
        val extent = 4.2f
        for (i in 0 until floorLines) {
            val u = -extent + 2f * extent * i / (floorLines - 1f)
            val batch = if (kotlin.math.abs(u) < extent * 0.5f) floorNear else floorFar
            segment(batch, u, floorY, -extent, u, floorY, extent)
            segment(batch, -extent, floorY, u, extent, floorY, u)
        }
        floorFar.flush(canvas, floorFarPaint)
        floorNear.flush(canvas, floorNearPaint)

        // Geratrizes: u = const e v = const são retas em y = k·u·v.
        for (i in 0 until lines) {
            val u = -1f + 2f * i / (lines - 1f)
            if (camera.project(u * s, lift - k * u * s, -s)) {
                val ax = camera.sx; val ay = camera.sy; val ad = camera.depth
                if (camera.project(u * s, lift + k * u * s, s)) {
                    famA[band((ad + camera.depth) * 0.5f)].add(ax, ay, camera.sx, camera.sy)
                }
            }
            if (camera.project(-s, lift - k * u * s, u * s)) {
                val ax = camera.sx; val ay = camera.sy; val ad = camera.depth
                if (camera.project(s, lift + k * u * s, u * s)) {
                    famB[band((ad + camera.depth) * 0.5f)].add(ax, ay, camera.sx, camera.sy)
                }
            }
        }
        for (b in bands - 1 downTo 0) {
            famB[b].flush(canvas, paintsB[b])
            famA[b].flush(canvas, paintsA[b])
        }

        // Moldura da casca e os dois pilares nos cantos baixos.
        segment(frame, -s, lift + k * s, -s, s, lift - k * s, -s)
        segment(frame, s, lift - k * s, -s, s, lift + k * s, s)
        segment(frame, s, lift + k * s, s, -s, lift - k * s, s)
        segment(frame, -s, lift - k * s, s, -s, lift + k * s, -s)
        segment(frame, s, lift - k * s, -s, s, floorY, -s)
        segment(frame, -s, lift - k * s, s, -s, floorY, s)
        frame.flush(canvas, framePaint)

        var n = 0
        if (camera.project(s, lift - k * s, -s)) { nodes[n++] = camera.sx; nodes[n++] = camera.sy }
        if (camera.project(-s, lift - k * s, s)) { nodes[n++] = camera.sx; nodes[n++] = camera.sy }
        if (camera.project(-s, lift + k * s, -s)) { nodes[n++] = camera.sx; nodes[n++] = camera.sy }
        if (camera.project(s, lift + k * s, s)) { nodes[n++] = camera.sx; nodes[n++] = camera.sy }
        if (n > 0) canvas.drawPoints(nodes, 0, n, nodePaint)
    }
}
