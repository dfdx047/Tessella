// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import dev.tessella.ui.theme.ColorMath
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Papel de parede estático: a cena vetorial é gravada uma vez num [Picture]
 * (nítido em qualquer resolução, porque continua vetorial) quando o tamanho
 * ou as cores mudam. Desenhar é só reproduzir a gravação, e o RenderNode do
 * Compose ainda guarda o resultado entre quadros.
 */
internal abstract class StaticRenderer : WallpaperRenderer() {
    private var picture = Picture()

    final override fun onPrepare() {
        picture = Picture()
        val canvas = picture.beginRecording(ceil(w).toInt(), ceil(h).toInt())
        paint(canvas)
        picture.endRecording()
    }

    final override fun onDraw(canvas: Canvas, t: Float) {
        canvas.drawPicture(picture)
    }

    /** Desenha a cena inteira; roda só na preparação, pode alocar. */
    protected abstract fun paint(canvas: Canvas)

    protected fun glowPaint(color: Int, alpha: Float, widthMilli: Float, blurMilli: Float): Paint =
        linePaint(color, alpha, widthMilli).apply {
            maskFilter = BlurMaskFilter(max(1f, blurMilli * unit), BlurMaskFilter.Blur.NORMAL)
        }
}

/**
 * 6. Golden Ratio Blueprint: prancha técnica com o retângulo áureo
 * subdividido em quadrados, a espiral áurea (arcos de quarto de círculo),
 * diagonais de construção, cotas e a grade do papel milimetrado.
 */
internal class GoldenBlueprintRenderer : StaticRenderer() {
    override fun paint(canvas: Canvas) {
        val c = colors
        val ink = ColorMath.lerp(c.primary, ColorMath.WHITE, 0.35f)
        val g = gain

        // Papel milimetrado: grade fina e grade principal a cada 6.
        val cell = min(w, h) / 36f
        val minor = Path()
        val major = Path()
        var k = 0
        var x = 0f
        while (x <= w) {
            (if (k % 6 == 0) major else minor).apply { moveTo(x, 0f); lineTo(x, h) }
            x += cell
            k++
        }
        k = 0
        var y = 0f
        while (y <= h) {
            (if (k % 6 == 0) major else minor).apply { moveTo(0f, y); lineTo(w, y) }
            y += cell
            k++
        }
        canvas.drawPath(minor, linePaint(c.primary, 0.045f * g, 0.7f))
        canvas.drawPath(major, linePaint(c.primary, 0.09f * g, 0.9f))

        // Retângulo áureo, deitado na paisagem e em pé no retrato.
        val phi = GeometryMath.PHI.toFloat()
        val landscape = w >= h
        val rw: Float
        val rh: Float
        if (landscape) {
            rh = min(h * 0.68f, w * 0.68f / phi)
            rw = rh * phi
        } else {
            rw = min(w * 0.78f, h * 0.68f / phi)
            rh = rw * phi
        }
        var l = (w - rw) * 0.5f
        var t = (h - rh) * 0.5f
        var r = l + rw
        var b = t + rh
        val outerL = l
        val outerT = t
        val outerR = r
        val outerB = b

        val squares = Path()
        val spiral = Path()
        val oval = RectF()
        var step = if (landscape) 0 else 1
        var first = true
        repeat(11) {
            when (step % 4) {
                0 -> { // quadrado à esquerda
                    val s = b - t
                    squares.addRect(l, t, l + s, b, Path.Direction.CW)
                    oval.set(l, b - s, l + 2 * s, b + s)
                    if (first) spiral.moveTo(l, b)
                    spiral.arcTo(oval, 180f, 90f)
                    l += s
                }
                1 -> { // quadrado em cima
                    val s = r - l
                    squares.addRect(l, t, r, t + s, Path.Direction.CW)
                    oval.set(l - s, t, l + s, t + 2 * s)
                    if (first) spiral.moveTo(l, t)
                    spiral.arcTo(oval, 180f + 90f, 90f)
                    t += s
                }
                2 -> { // quadrado à direita
                    val s = b - t
                    squares.addRect(r - s, t, r, b, Path.Direction.CW)
                    oval.set(r - 2 * s, t - s, r, t + s)
                    if (first) spiral.moveTo(r, t)
                    spiral.arcTo(oval, 0f, 90f)
                    r -= s
                }
                else -> { // quadrado embaixo
                    val s = r - l
                    squares.addRect(l, b - s, r, b, Path.Direction.CW)
                    oval.set(r - s, b - 2 * s, r + s, b)
                    if (first) spiral.moveTo(r, b)
                    spiral.arcTo(oval, 90f, 90f)
                    b -= s
                }
            }
            first = false
            step++
        }
        val poleX = (l + r) * 0.5f
        val poleY = (t + b) * 0.5f

        // Construção: diagonais tracejadas que se cruzam no polo da espiral.
        val dash = DashPathEffect(floatArrayOf(stroke(10f), stroke(7f)), 0f)
        val construction = linePaint(ink, 0.22f * g, 0.9f).apply { pathEffect = dash }
        val diagonals = Path().apply {
            if (landscape) {
                val s = outerB - outerT
                moveTo(outerL, outerT); lineTo(outerR, outerB)
                moveTo(outerL + s, outerB); lineTo(outerR, outerT)
            } else {
                val s = outerR - outerL
                moveTo(outerR, outerT); lineTo(outerL, outerB)
                moveTo(outerL, outerT + s); lineTo(outerR, outerB)
            }
        }
        canvas.drawPath(diagonals, construction)
        canvas.drawCircle(poleX, poleY, min(rw, rh) * 0.5f, construction)
        canvas.drawPath(squares, linePaint(ink, 0.30f * g, 1.1f))
        canvas.drawRect(outerL, outerT, outerR, outerB, linePaint(ink, 0.55f * g, 1.6f))

        // Cotas acima e à esquerda, com marcas de extremidade.
        val gap = cell * 1.2f
        val tick = cell * 0.45f
        val dims = Path().apply {
            moveTo(outerL, outerT - gap); lineTo(outerR, outerT - gap)
            moveTo(outerL, outerT - gap - tick); lineTo(outerL, outerT - gap + tick)
            moveTo(outerR, outerT - gap - tick); lineTo(outerR, outerT - gap + tick)
            moveTo(outerL - gap, outerT); lineTo(outerL - gap, outerB)
            moveTo(outerL - gap - tick, outerT); lineTo(outerL - gap + tick, outerT)
            moveTo(outerL - gap - tick, outerB); lineTo(outerL - gap + tick, outerB)
            // Marcas em cruz nos cantos, como numa prancha.
            for ((cx, cy) in listOf(outerL to outerT, outerR to outerT, outerR to outerB, outerL to outerB)) {
                moveTo(cx - tick * 1.6f, cy); lineTo(cx + tick * 1.6f, cy)
                moveTo(cx, cy - tick * 1.6f); lineTo(cx, cy + tick * 1.6f)
            }
        }
        canvas.drawPath(dims, linePaint(ink, 0.45f * g, 1f))

        // A espiral: halo largo e traço nítido por cima.
        canvas.drawPath(spiral, glowPaint(c.primary, 0.45f * g, 7f, 9f))
        canvas.drawPath(spiral, linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.5f), 0.95f * g, 2.2f))
        canvas.drawCircle(poleX, poleY, stroke(5f), fillPaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.7f), 0.95f))
        canvas.drawCircle(poleX, poleY, stroke(16f), linePaint(c.primary, 0.5f * g, 1f))
    }
}

/**
 * 7. Obsidian Facets: uma superfície de obsidiana lapidada em facetas
 * triangulares, com sombreamento plano de alto contraste a partir de uma
 * luz rasante e algumas arestas acesas na cor de destaque.
 */
internal class ObsidianFacetsRenderer : StaticRenderer() {
    override fun paint(canvas: Canvas) {
        val c = colors
        val random = Random(0x0B51D1A)
        val cell = max(w, h) / 9f
        val gx = ceil(w / cell).toInt() + 1
        val gy = ceil(h / cell).toInt() + 1
        val cw = w / (gx - 1)
        val ch = h / (gy - 1)
        val px = FloatArray(gx * gy)
        val py = FloatArray(gx * gy)
        val pz = FloatArray(gx * gy)
        for (j in 0 until gy) for (i in 0 until gx) {
            val k = j * gx + i
            val jx = if (i == 0 || i == gx - 1) 0f else (random.nextFloat() - 0.5f) * 0.7f
            val jy = if (j == 0 || j == gy - 1) 0f else (random.nextFloat() - 0.5f) * 0.7f
            px[k] = (i + jx) * cw
            py[k] = (j + jy) * ch
            pz[k] = random.nextFloat()
        }

        val dark = 0xFF040507.toInt()
        val stone = ColorMath.lerp(0xFF2A303B.toInt(), c.primary, 0.16f)
        val fill = fillPaint(dark)
        val edge = linePaint(ColorMath.lerp(ColorMath.WHITE, c.primary, 0.5f), 0.1f, 0.9f)
        val tri = Path()
        // Luz vinda de cima e da esquerda (y da tela cresce para baixo).
        val lx = -0.45f
        val ly = -0.62f
        val lz = 0.64f
        val bright = ArrayList<FloatArray>()

        fun facet(a: Int, b: Int, d: Int) {
            val ux = (px[b] - px[a]) / cell
            val uy = (py[b] - py[a]) / cell
            val uz = (pz[b] - pz[a]) * 1.4f
            val vx = (px[d] - px[a]) / cell
            val vy = (py[d] - py[a]) / cell
            val vz = (pz[d] - pz[a]) * 1.4f
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            nx /= len; ny /= len; nz /= len
            if (nz < 0) { nx = -nx; ny = -ny; nz = -nz }
            val shade = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f).pow(3.2f)
            var color = ColorMath.lerp(dark, stone, shade)
            if (shade > 0.82f) color = ColorMath.lerp(color, c.primary, 0.35f * gain)
            fill.color = color
            tri.rewind()
            tri.moveTo(px[a], py[a]); tri.lineTo(px[b], py[b]); tri.lineTo(px[d], py[d]); tri.close()
            canvas.drawPath(tri, fill)
            edge.alpha = (255 * (0.04f + 0.22f * shade)).toInt().coerceIn(0, 255)
            canvas.drawPath(tri, edge)
            if (shade > 0.55f) bright.add(floatArrayOf(px[a], py[a], px[b], py[b], shade))
        }

        for (j in 0 until gy - 1) for (i in 0 until gx - 1) {
            val a = j * gx + i
            val b = a + 1
            val d = a + gx
            val e = d + 1
            if (random.nextBoolean()) {
                facet(a, b, e); facet(a, e, d)
            } else {
                facet(a, b, d); facet(b, e, d)
            }
        }

        // Arestas que pegam a luz: halo e fio.
        val rim = glowPaint(c.primary, 0.55f * gain, 2.5f, 6f)
        val core = linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.55f), 0.85f * gain, 1.3f)
        bright.sortByDescending { it[4] }
        for (s in bright.take(9)) {
            canvas.drawLine(s[0], s[1], s[2], s[3], rim)
            canvas.drawLine(s[0], s[1], s[2], s[3], core)
        }

        val sheen = Paint().apply {
            shader = RadialGradient(
                w * 0.18f, h * 0.12f, max(w, h) * 0.7f,
                intArrayOf(argbAlpha(c.primary, 0.10f * gain), argbAlpha(c.secondary, 0.03f), 0),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, sheen)
    }
}

/**
 * 8. Catenary Arch: uma colunata de arcos em catenária real
 * (`y = a·cosh(x/a)`, a curva de compressão pura) que some em perspectiva
 * até uma luz no fim do corredor, refletida num piso polido.
 */
internal class CatenaryArchRenderer : StaticRenderer() {
    override fun paint(canvas: Canvas) {
        val c = colors
        val horizon = h * if (w >= h) 0.66f else 0.62f
        val cx = w * 0.5f
        val focal = min(w, h) * 0.95f
        val eye = 1.0f
        val height = 2.6f
        val halfSpan = 0.95f
        val thickness = 0.17f
        val aOuter = GeometryMath.catenaryParameter(halfSpan.toDouble(), height.toDouble())
        val aInner = GeometryMath.catenaryParameter((halfSpan - thickness).toDouble(), (height - thickness * 1.15f).toDouble())

        // Luz no ponto de fuga.
        val light = Paint().apply {
            shader = RadialGradient(
                cx, horizon - focal * 0.08f, max(w, h) * 0.55f,
                intArrayOf(argbAlpha(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.3f), 0.38f * gain), argbAlpha(c.secondary, 0.10f * gain), 0),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, light)

        // Piso: linhas de fuga.
        val floorLines = Path()
        for (i in -8..8) {
            val x = i * 0.5f
            floorLines.moveTo(cx + focal * x / 40f, horizon + focal * eye / 40f)
            floorLines.lineTo(cx + focal * x / 0.3f, horizon + focal * eye / 0.3f)
        }
        canvas.save()
        canvas.clipRect(0f, horizon, w, h)
        canvas.drawPath(floorLines, linePaint(c.primary, 0.10f * gain, 0.9f))
        canvas.restore()

        val samples = 48
        val count = 9
        val body = fillPaint(ColorMath.lerp(c.bottom, c.top, 0.55f))
        for (i in count - 1 downTo 0) {
            val z = 1.75f + i * 1.2f
            val near = 1f - i / (count - 1f)
            fun sx(x: Float) = cx + focal * x / z
            fun sy(y: Float, mirror: Boolean) = if (mirror) horizon + focal * (eye + y) / z else horizon + focal * (eye - y) / z

            for (mirror in booleanArrayOf(true, false)) {
                val ribbon = Path()
                for (k in 0..samples) {
                    val x = -halfSpan + 2f * halfSpan * k / samples
                    val y = GeometryMath.catenaryArchY(x.toDouble(), aOuter, height.toDouble()).toFloat()
                    if (k == 0) ribbon.moveTo(sx(x), sy(y, mirror)) else ribbon.lineTo(sx(x), sy(y, mirror))
                }
                val inner = halfSpan - thickness
                val intrados = Path()
                for (k in samples downTo 0) {
                    val x = -inner + 2f * inner * k / samples
                    val y = GeometryMath.catenaryArchY(x.toDouble(), aInner, (height - thickness * 1.15f).toDouble()).toFloat()
                    ribbon.lineTo(sx(x), sy(y, mirror))
                    if (k == samples) intrados.moveTo(sx(x), sy(y, mirror)) else intrados.lineTo(sx(x), sy(y, mirror))
                }
                ribbon.close()
                val fade = if (mirror) 0.22f else 1f
                body.alpha = (255 * (0.85f * fade)).toInt()
                canvas.drawPath(ribbon, body)
                val edgeColor = ColorMath.lerp(c.secondary, c.primary, near)
                canvas.drawPath(ribbon, linePaint(edgeColor, (0.18f + 0.45f * near) * gain * fade, 0.8f + 1.2f * near))
                if (!mirror) {
                    canvas.drawPath(intrados, glowPaint(edgeColor, 0.35f * near * gain, 4f + 4f * near, 8f))
                }
                canvas.drawPath(
                    intrados,
                    linePaint(ColorMath.lerp(edgeColor, ColorMath.WHITE, 0.35f), (0.25f + 0.65f * near) * gain * fade, 1f + 1.4f * near),
                )
            }
        }

        // O reflexo some com a distância do horizonte.
        val floorFade = Paint().apply {
            shader = LinearGradient(
                0f, horizon, 0f, h,
                intArrayOf(0, argbAlpha(c.bottom, 0.85f)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, horizon, w, h, floorFade)
        canvas.drawLine(0f, horizon, w, horizon, linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.3f), 0.35f * gain, 1f))
    }
}

/**
 * 9. Isometric Megastructure: uma megacidade em projeção isométrica, blocos
 * extrudados sobre uma grelha com ruas, faces com andares marcados e
 * algumas janelas acesas; o fundo se dissolve na névoa.
 */
internal class IsometricMegastructureRenderer : StaticRenderer() {
    override fun paint(canvas: Canvas) {
        val c = colors
        val random = Random(0x15011E7)
        val n = 14
        val s = max(1.25f * w / (1.732f * n), 1.1f * h / n)
        val cos30 = 0.8660254f
        val zScale = s * 0.62f
        val ox = w * 0.5f
        val oy = h * 0.56f - n * 0.5f * s

        fun isoX(x: Float, y: Float) = ox + (x - y) * s * cos30
        fun isoY(x: Float, y: Float, z: Float) = oy + (x + y) * s * 0.5f - z * zScale

        // Grelha do chão.
        val ground = Path()
        for (k in 0..n) {
            ground.moveTo(isoX(k.toFloat(), 0f), isoY(k.toFloat(), 0f, 0f))
            ground.lineTo(isoX(k.toFloat(), n.toFloat()), isoY(k.toFloat(), n.toFloat(), 0f))
            ground.moveTo(isoX(0f, k.toFloat()), isoY(0f, k.toFloat(), 0f))
            ground.lineTo(isoX(n.toFloat(), k.toFloat()), isoY(n.toFloat(), k.toFloat(), 0f))
        }
        canvas.drawPath(ground, linePaint(c.primary, 0.08f * gain, 0.8f))

        val heights = Array(n) { IntArray(n) }
        for (i in 0 until n) for (j in 0 until n) {
            val r = random.nextFloat()
            heights[i][j] = when {
                r < 0.16f -> 0
                r > 0.95f -> 11 + random.nextInt(6)
                else -> 1 + (random.nextFloat().pow(2.2f) * 8f).toInt()
            }
        }

        val base = ColorMath.lerp(c.bottom, c.top, 0.85f)
        val face = fillPaint(base)
        val edges = linePaint(c.primary, 0.3f, 1f)
        val floors = linePaint(ColorMath.lerp(c.primary, c.secondary, 0.5f), 0.1f, 0.7f)
        val windows = linePaint(c.primary, 0.6f, 1f).apply { strokeCap = Paint.Cap.BUTT }
        val path = Path()
        val m = 0.14f

        for (sum in 0..(2 * n - 2)) for (i in 0 until n) {
            val j = sum - i
            if (j !in 0 until n) continue
            val z = heights[i][j].toFloat()
            val x0 = i + m
            val x1 = i + 1 - m
            val y0 = j + m
            val y1 = j + 1 - m
            val left = isoX(x0, y1)
            val right = isoX(x1, y0)
            val top = isoY(x0, y0, z)
            val bottom = isoY(x1, y1, 0f)
            if (right < 0f || left > w || bottom < 0f || top > h) continue
            // Névoa: o fundo (soma pequena) se aproxima da cor do céu.
            val fog = (1f - sum / (2f * n - 2f)).coerceIn(0f, 1f) * 0.7f
            val tall = (z / 16f).coerceIn(0f, 1f)
            fun shade(color: Int) = ColorMath.lerp(color, c.top, fog)

            if (z > 0f) {
                // Face x = x1 (direita, mais escura) e face y = y1 (esquerda).
                face.color = shade(ColorMath.lerp(base, 0xFF000000.toInt(), 0.35f))
                path.rewind()
                path.moveTo(isoX(x1, y0), isoY(x1, y0, 0f)); path.lineTo(isoX(x1, y1), isoY(x1, y1, 0f))
                path.lineTo(isoX(x1, y1), isoY(x1, y1, z)); path.lineTo(isoX(x1, y0), isoY(x1, y0, z)); path.close()
                canvas.drawPath(path, face)
                face.color = shade(ColorMath.lerp(base, c.secondary, 0.06f))
                path.rewind()
                path.moveTo(isoX(x0, y1), isoY(x0, y1, 0f)); path.lineTo(isoX(x1, y1), isoY(x1, y1, 0f))
                path.lineTo(isoX(x1, y1), isoY(x1, y1, z)); path.lineTo(isoX(x0, y1), isoY(x0, y1, z)); path.close()
                canvas.drawPath(path, face)

                floors.alpha = (255 * 0.12f * (1f - fog)).toInt()
                windows.strokeWidth = zScale * 0.22f
                for (f in 1 until z.toInt()) {
                    val fz = f.toFloat()
                    canvas.drawLine(isoX(x0, y1), isoY(x0, y1, fz), isoX(x1, y1), isoY(x1, y1, fz), floors)
                    canvas.drawLine(isoX(x1, y1), isoY(x1, y1, fz), isoX(x1, y0), isoY(x1, y0, fz), floors)
                    if (random.nextFloat() < 0.22f) {
                        val a = x0 + random.nextFloat() * (x1 - x0 - 0.2f)
                        windows.color = argbAlpha(if (random.nextBoolean()) c.primary else c.secondary, (0.55f * gain) * (1f - fog))
                        canvas.drawLine(isoX(a, y1), isoY(a, y1, fz + 0.5f), isoX(a + 0.18f, y1), isoY(a + 0.18f, y1, fz + 0.5f), windows)
                    }
                }
            }
            // Topo.
            face.color = shade(ColorMath.lerp(base, c.primary, 0.08f + 0.12f * tall))
            path.rewind()
            path.moveTo(isoX(x0, y0), isoY(x0, y0, z)); path.lineTo(isoX(x1, y0), isoY(x1, y0, z))
            path.lineTo(isoX(x1, y1), isoY(x1, y1, z)); path.lineTo(isoX(x0, y1), isoY(x0, y1, z)); path.close()
            canvas.drawPath(path, face)
            edges.alpha = (255 * (0.18f + 0.4f * tall) * gain * (1f - fog)).toInt().coerceIn(0, 255)
            canvas.drawPath(path, edges)
            if (z > 0f) {
                canvas.drawLine(isoX(x1, y1), isoY(x1, y1, 0f), isoX(x1, y1), isoY(x1, y1, z), edges)
            }
        }

        // Céu luminoso atrás das torres.
        val haze = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.5f,
                intArrayOf(argbAlpha(c.top, 0.65f), 0),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h * 0.5f, haze)
    }
}

/**
 * 10. Euclid Horizon: a primeira proposição dos Elementos sobre um horizonte
 * em gradiente duplo: dois círculos de mesmo raio, cada um pelo centro do
 * outro, a vesica piscis entre eles e o triângulo equilátero que ela gera.
 */
internal class EuclidHorizonRenderer : StaticRenderer() {
    override fun paint(canvas: Canvas) {
        val c = colors
        val horizon = h * if (w >= h) 0.62f else 0.58f
        val cx = w * 0.5f
        val r = min(w, h) * 0.27f
        val apexH = r * sqrt(3f) * 0.5f

        // Gradiente duplo: vertical no céu e uma luz diagonal da segunda cor.
        canvas.drawRect(0f, 0f, w, horizon, Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, horizon,
                intArrayOf(c.bottom, ColorMath.lerp(c.top, c.secondary, 0.18f), ColorMath.lerp(c.top, c.primary, 0.28f)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        })
        canvas.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(argbAlpha(c.secondary, 0.16f * gain), 0, argbAlpha(c.primary, 0.10f * gain)),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        })

        // Chão escuro com leve brilho na linha do horizonte.
        canvas.drawRect(0f, horizon, w, h, Paint().apply {
            shader = LinearGradient(
                0f, horizon, 0f, h,
                intArrayOf(argbAlpha(ColorMath.lerp(c.bottom, c.primary, 0.12f), 0.65f), argbAlpha(c.bottom, 0.9f)),
                null,
                Shader.TileMode.CLAMP,
            )
        })

        val left = Path().apply { addCircle(cx - r * 0.5f, horizon, r, Path.Direction.CW) }
        val right = Path().apply { addCircle(cx + r * 0.5f, horizon, r, Path.Direction.CW) }
        val lens = Path().apply { op(left, right, Path.Op.INTERSECT) }
        canvas.save()
        canvas.clipRect(0f, 0f, w, horizon)
        canvas.drawPath(lens, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, horizon - apexH, 0f, horizon,
                intArrayOf(argbAlpha(c.primary, 0.30f * gain), argbAlpha(c.secondary, 0.08f * gain)),
                null,
                Shader.TileMode.CLAMP,
            )
        })
        canvas.restore()

        val ink = ColorMath.lerp(c.primary, ColorMath.WHITE, 0.4f)
        val bright = linePaint(ink, 0.85f * gain, 1.6f)
        val dim = linePaint(ink, 0.18f * gain, 1.2f)
        val halo = glowPaint(c.primary, 0.4f * gain, 5f, 8f)

        // Metade de cima nítida, metade de baixo como reflexo apagado.
        for (above in booleanArrayOf(true, false)) {
            canvas.save()
            if (above) canvas.clipRect(0f, 0f, w, horizon) else canvas.clipRect(0f, horizon, w, h)
            val p = if (above) bright else dim
            canvas.drawCircle(cx - r * 0.5f, horizon, r, p)
            canvas.drawCircle(cx + r * 0.5f, horizon, r, p)
            canvas.drawCircle(cx, horizon, apexH, linePaint(ink, (if (above) 0.22f else 0.08f) * gain, 1f))
            canvas.restore()
        }

        val triangle = Path().apply {
            moveTo(cx - r * 0.5f, horizon)
            lineTo(cx + r * 0.5f, horizon)
            lineTo(cx, horizon - apexH)
            close()
        }
        canvas.drawPath(triangle, halo)
        canvas.drawPath(triangle, linePaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.6f), 0.95f * gain, 2f))

        // Eixo vertical e horizonte que brilha no centro e some nas bordas.
        canvas.drawLine(cx, horizon - apexH * 1.9f, cx, horizon + apexH * 0.6f, linePaint(ink, 0.16f * gain, 0.9f))
        canvas.drawRect(0f, horizon - stroke(1.2f), w, horizon + stroke(1.2f), Paint().apply {
            shader = LinearGradient(
                0f, 0f, w, 0f,
                intArrayOf(0, argbAlpha(ink, 0.9f * gain), 0),
                null,
                Shader.TileMode.CLAMP,
            )
        })
        val ticks = Path()
        for (k in -6..6) {
            val x = cx + k * r * 0.5f
            val len = if (k % 2 == 0) r * 0.06f else r * 0.035f
            ticks.moveTo(x, horizon - len); ticks.lineTo(x, horizon + len)
        }
        canvas.drawPath(ticks, linePaint(ink, 0.35f * gain, 1f))

        // Os pontos da construção.
        val dot = fillPaint(ColorMath.lerp(c.primary, ColorMath.WHITE, 0.75f))
        val dotHalo = glowPaint(c.primary, 0.6f * gain, 10f, 10f).apply { style = Paint.Style.FILL }
        for ((x, y) in listOf(
            cx - r * 0.5f to horizon, cx + r * 0.5f to horizon, cx to horizon - apexH,
        )) {
            canvas.drawCircle(x, y, stroke(9f), dotHalo)
            canvas.drawCircle(x, y, stroke(4f), dot)
        }
    }
}
