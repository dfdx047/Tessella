// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.tessella.ui.theme.ColorMath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 4. Orbital Monolith: um monólito de proporções 4:9 gira devagar no centro,
 * cercado por anéis orbitais inclinados onde sólidos platônicos em arame
 * (tetraedro, octaedro, cubo, icosaedro) orbitam e giram sobre si mesmos.
 * A ordem de desenho (metade de trás dos anéis, monólito, metade da frente)
 * dá a profundidade sem buffer de profundidade.
 */
internal class OrbitalMonolithRenderer : WallpaperRenderer() {
    private val camera = Camera3()

    private class Solid(val vertices: FloatArray, val edges: IntArray) {
        val sx = FloatArray(vertices.size / 3)
        val sy = FloatArray(vertices.size / 3)
    }

    private class Orbiter(
        val solid: Int,
        val ring: Int,
        val phase: Float,
        val speed: Float,
        val size: Float,
        val spin: Float,
    )

    private val solids: Array<Solid> = arrayOf(
        platonic(tetrahedron()),
        platonic(octahedron()),
        platonic(cube()),
        platonic(icosahedron()),
    )
    private val ringRadius = floatArrayOf(2.05f, 2.85f, 3.6f)
    private val ringTilt = floatArrayOf(0.32f, -0.2f, 0.12f)
    private val ringNode = floatArrayOf(0.2f, 1.1f, -0.7f)
    private val orbiters = arrayOf(
        Orbiter(0, 0, 0.0f, 0.16f, 0.26f, 0.7f),
        Orbiter(3, 0, 3.4f, 0.16f, 0.20f, -0.5f),
        Orbiter(1, 1, 1.3f, -0.11f, 0.32f, 0.45f),
        Orbiter(2, 1, 4.6f, -0.11f, 0.24f, 0.6f),
        Orbiter(3, 2, 2.2f, 0.075f, 0.38f, 0.3f),
        Orbiter(0, 2, 5.4f, 0.075f, 0.22f, -0.8f),
    )
    private val ringSamples = 120

    private var ringBack: Array<LineBatch> = emptyArray()
    private var ringFront: Array<LineBatch> = emptyArray()
    private var ringBackPaint: Array<Paint> = emptyArray()
    private var ringFrontPaint: Array<Paint> = emptyArray()
    private var solidBack = LineBatch(0)
    private var solidFront = LineBatch(0)
    private var solidBackPaint = Paint()
    private var solidFrontPaint = Paint()
    private var stars = FloatArray(0)
    private var brightStars = FloatArray(0)
    private var starPaint = Paint()
    private var brightStarPaint = Paint()
    private val halo = Paint()

    private val faceFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var faceEdge = Paint()
    private val facePath = Path()
    private val boxX = FloatArray(8)
    private val boxY = FloatArray(8)
    private val boxOk = BooleanArray(8)

    // Faces da caixa, em sentido anti-horário vistas de fora (área < 0 na tela = visível).
    private val faces = intArrayOf(
        0, 1, 3, 2, // frente (z−)
        5, 4, 6, 7, // trás (z+)
        1, 5, 7, 3, // direita (x+)
        4, 0, 2, 6, // esquerda (x−)
        2, 3, 7, 6, // topo
        1, 0, 4, 5, // base
    )
    private val faceNormals = floatArrayOf(
        0f, 0f, -1f, 0f, 0f, 1f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 1f, 0f, 0f, -1f, 0f,
    )

    override fun onPrepare() {
        camera.cx = w * 0.5f
        camera.cy = h * 0.5f
        camera.focal = min(w, h) * 1.35f
        camera.distance = 8f
        val c = colors
        ringBack = Array(3) { LineBatch(ringSamples) }
        ringFront = Array(3) { LineBatch(ringSamples) }
        ringBackPaint = Array(3) { linePaint(c.secondary, 0.22f * gain, 1.1f) }
        ringFrontPaint = Array(3) { linePaint(ColorMath.lerp(c.primary, c.secondary, it / 3f), 0.55f * gain, 1.6f) }
        val totalEdges = solids.sumOf { it.edges.size / 2 } * 2
        solidBack = LineBatch(totalEdges)
        solidFront = LineBatch(totalEdges)
        solidBackPaint = linePaint(c.secondary, 0.35f * gain, 1.3f)
        solidFrontPaint = linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.3f), 0.85f * gain, 1.8f)
        faceEdge = linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.35f), 0.9f * gain, 1.8f)

        val random = Random(2001)
        stars = FloatArray(220) { if (it % 2 == 0) random.nextFloat() * w else random.nextFloat() * h }
        brightStars = FloatArray(24) { if (it % 2 == 0) random.nextFloat() * w else random.nextFloat() * h }
        starPaint = pointPaint(ColorMath.lerp(c.secondary, ColorMath.WHITE, 0.6f), 0.35f, 1.6f)
        brightStarPaint = pointPaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.7f), 0.7f, 3f)
        halo.shader = RadialGradient(
            camera.cx, camera.cy, min(w, h) * 0.55f,
            intArrayOf(argbAlpha(c.secondary, 0.22f * gain), argbAlpha(c.primary, 0.07f * gain), 0),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    // Saída de ringPoint, em campos para não alocar.
    private var ox = 0f
    private var oy = 0f
    private var oz = 0f

    /** Ponto no anel [r] no ângulo [a], em coordenadas do mundo (escreve em ox/oy/oz). */
    private fun ringPoint(r: Int, a: Float) {
        val radius = ringRadius[r]
        val x1 = radius * cos(a)
        val s = radius * sin(a)
        val y1 = s * sin(ringTilt[r])
        val z1 = s * cos(ringTilt[r])
        val cn = cos(ringNode[r])
        val sn = sin(ringNode[r])
        ox = x1 * cn + z1 * sn
        oy = y1
        oz = -x1 * sn + z1 * cn
    }

    override fun onDraw(canvas: Canvas, t: Float) {
        camera.setAngles(0.035f * t, 0.26f)
        canvas.drawPoints(stars, starPaint)
        canvas.drawPoints(brightStars, brightStarPaint)
        canvas.drawRect(0f, 0f, w, h, halo)

        // Anéis, separados em metade de trás e da frente pela profundidade do centro.
        val center = camera.distance
        for (r in 0 until 3) {
            var px = 0f
            var py = 0f
            var pd = 0f
            var has = false
            for (i in 0..ringSamples) {
                ringPoint(r, i * (2f * PI.toFloat()) / ringSamples)
                if (!camera.project(ox, oy, oz)) {
                    has = false
                    continue
                }
                if (has) {
                    val batch = if ((pd + camera.depth) * 0.5f > center) ringBack[r] else ringFront[r]
                    batch.add(px, py, camera.sx, camera.sy)
                }
                px = camera.sx
                py = camera.sy
                pd = camera.depth
                has = true
            }
            ringBack[r].flush(canvas, ringBackPaint[r])
        }

        // Sólidos: posição na órbita, rotação própria e projeção.
        for (o in orbiters) {
            val solid = solids[o.solid]
            ringPoint(o.ring, o.phase + o.speed * t)
            val cxw = ox
            val cyw = oy
            val czw = oz
            val spin = o.spin * t
            val cs = cos(spin)
            val ss = sin(spin)
            val ct = cos(spin * 0.7f)
            val st = sin(spin * 0.7f)
            var ok = true
            val n = solid.sx.size
            for (v in 0 until n) {
                val vx = solid.vertices[v * 3] * o.size
                val vy = solid.vertices[v * 3 + 1] * o.size
                val vz = solid.vertices[v * 3 + 2] * o.size
                val x1 = vx * cs + vz * ss
                val z1 = -vx * ss + vz * cs
                val y2 = vy * ct - z1 * st
                val z2 = vy * st + z1 * ct
                if (!camera.project(cxw + x1, cyw + y2, czw + z2)) ok = false
                solid.sx[v] = camera.sx
                solid.sy[v] = camera.sy
            }
            if (!ok) continue
            camera.project(cxw, cyw, czw)
            val batch = if (camera.depth > center) solidBack else solidFront
            val e = solid.edges
            var i = 0
            while (i < e.size) {
                val a = e[i]
                val b = e[i + 1]
                batch.add(solid.sx[a], solid.sy[a], solid.sx[b], solid.sy[b])
                i += 2
            }
        }
        solidBack.flush(canvas, solidBackPaint)

        drawMonolith(canvas, t)

        for (r in 0 until 3) ringFront[r].flush(canvas, ringFrontPaint[r])
        solidFront.flush(canvas, solidFrontPaint)
    }

    private fun drawMonolith(canvas: Canvas, t: Float) {
        val hw = 0.62f
        val hh = 1.4f
        val hd = 0.14f
        // Deslocada para o quadro parado (t = 14 s) mostrar a face larga, levemente de lado.
        val yaw = 0.07f * t - 1.17f
        val cyaw = cos(yaw)
        val syaw = sin(yaw)
        for (i in 0 until 8) {
            val x = if (i and 1 != 0) hw else -hw
            val y = if (i and 2 != 0) hh else -hh
            val z = if (i and 4 != 0) hd else -hd
            boxOk[i] = camera.project(x * cyaw + z * syaw, y, -x * syaw + z * cyaw)
            boxX[i] = camera.sx
            boxY[i] = camera.sy
        }
        // Luz fixa vinda de cima, à esquerda e da frente da câmera.
        val camYaw = 0.035f * t
        val total = yaw + camYaw
        val ct = cos(total)
        val st = sin(total)
        val dark = 0xFF06070B.toInt()
        val lit = ColorMath.lerp(colors.top, colors.secondary, 0.25f)
        for (f in 0 until 6) {
            val a = faces[f * 4]
            val b = faces[f * 4 + 1]
            val c = faces[f * 4 + 2]
            val d = faces[f * 4 + 3]
            if (!(boxOk[a] && boxOk[b] && boxOk[c] && boxOk[d])) continue
            val area = (boxX[a] * boxY[b] - boxX[b] * boxY[a]) +
                (boxX[b] * boxY[c] - boxX[c] * boxY[b]) +
                (boxX[c] * boxY[d] - boxX[d] * boxY[c]) +
                (boxX[d] * boxY[a] - boxX[a] * boxY[d])
            if (area >= 0f) continue
            val nx = faceNormals[f * 3]
            val ny = faceNormals[f * 3 + 1]
            val nz = faceNormals[f * 3 + 2]
            // Normal girada pela guinada total; a luz está no espaço da câmera.
            val rx = nx * ct + nz * st
            val rz = -nx * st + nz * ct
            val shade = (-0.5f * rx + 0.62f * ny - 0.6f * rz).coerceIn(0f, 1f)
            faceFill.color = ColorMath.lerp(dark, lit, 0.08f + 0.42f * shade)
            facePath.rewind()
            facePath.moveTo(boxX[a], boxY[a])
            facePath.lineTo(boxX[b], boxY[b])
            facePath.lineTo(boxX[c], boxY[c])
            facePath.lineTo(boxX[d], boxY[d])
            facePath.close()
            canvas.drawPath(facePath, faceFill)
            canvas.drawPath(facePath, faceEdge)
        }
    }

    private companion object {
        fun platonic(vertices: FloatArray): Solid {
            val n = vertices.size / 3
            // Normaliza no raio 1 e liga os pares à menor distância: são as arestas.
            for (i in 0 until n) {
                val x = vertices[i * 3]
                val y = vertices[i * 3 + 1]
                val z = vertices[i * 3 + 2]
                val len = sqrt(x * x + y * y + z * z)
                vertices[i * 3] = x / len
                vertices[i * 3 + 1] = y / len
                vertices[i * 3 + 2] = z / len
            }
            var minD = Float.MAX_VALUE
            for (i in 0 until n) for (j in i + 1 until n) minD = min(minD, dist(vertices, i, j))
            val edges = ArrayList<Int>()
            for (i in 0 until n) for (j in i + 1 until n) {
                if (dist(vertices, i, j) < minD * 1.01f) {
                    edges.add(i)
                    edges.add(j)
                }
            }
            return Solid(vertices, edges.toIntArray())
        }

        fun dist(v: FloatArray, i: Int, j: Int): Float {
            val dx = v[i * 3] - v[j * 3]
            val dy = v[i * 3 + 1] - v[j * 3 + 1]
            val dz = v[i * 3 + 2] - v[j * 3 + 2]
            return sqrt(dx * dx + dy * dy + dz * dz)
        }

        fun tetrahedron() = floatArrayOf(1f, 1f, 1f, 1f, -1f, -1f, -1f, 1f, -1f, -1f, -1f, 1f)

        fun octahedron() = floatArrayOf(1f, 0f, 0f, -1f, 0f, 0f, 0f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 1f, 0f, 0f, -1f)

        fun cube(): FloatArray {
            val out = FloatArray(24)
            for (i in 0 until 8) {
                out[i * 3] = if (i and 1 != 0) 1f else -1f
                out[i * 3 + 1] = if (i and 2 != 0) 1f else -1f
                out[i * 3 + 2] = if (i and 4 != 0) 1f else -1f
            }
            return out
        }

        fun icosahedron(): FloatArray {
            val p = GeometryMath.PHI.toFloat()
            val out = ArrayList<Float>()
            for (a in floatArrayOf(-1f, 1f)) for (b in floatArrayOf(-p, p)) {
                out.addAll(listOf(0f, a, b))
                out.addAll(listOf(a, b, 0f))
                out.addAll(listOf(b, 0f, a))
            }
            return out.toFloatArray()
        }
    }
}
