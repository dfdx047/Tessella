// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import kotlin.math.cosh

/**
 * Geometria pura (sem Android) usada na preparação dos papéis de parede.
 * Nada aqui roda por quadro: são cálculos de `prepare`, testáveis na JVM.
 */
object GeometryMath {

    const val PHI: Double = 1.618033988749895

    /**
     * Parâmetro `a` da catenária `y = a·(cosh(x/a) − 1)` cuja flecha em
     * `x = ±halfSpan` é [height]. É a forma de um arco que só trabalha à
     * compressão (a curva da Gateway Arch e dos arcos de Gaudí, invertida).
     * A flecha decresce monotonamente com `a`, então a bisseção converge.
     */
    fun catenaryParameter(halfSpan: Double, height: Double): Double {
        require(halfSpan > 0 && height > 0)
        fun sag(a: Double) = a * (cosh(halfSpan / a) - 1.0)
        var lo = halfSpan / 40.0 // arco altíssimo (flecha enorme)
        var hi = halfSpan * 1e4 // arco quase plano (flecha ~0)
        repeat(200) {
            val mid = (lo + hi) * 0.5
            if (sag(mid) > height) lo = mid else hi = mid
        }
        return (lo + hi) * 0.5
    }

    /** Altura do arco (base em 0, topo em [height]) na abscissa [x]. */
    fun catenaryArchY(x: Double, a: Double, height: Double): Double =
        height - a * (cosh(x / a) - 1.0)

    /**
     * Recorta o polígono convexo ([inX], [inY], [count] vértices) pelo
     * semiplano `nx·x + ny·y ≤ c` (Sutherland–Hodgman). Escreve em [outX] e
     * [outY] e devolve o novo número de vértices.
     */
    fun clipHalfPlane(
        inX: FloatArray, inY: FloatArray, count: Int,
        nx: Float, ny: Float, c: Float,
        outX: FloatArray, outY: FloatArray,
    ): Int {
        if (count == 0) return 0
        var n = 0
        var px = inX[count - 1]
        var py = inY[count - 1]
        var pIn = nx * px + ny * py <= c
        for (i in 0 until count) {
            val qx = inX[i]
            val qy = inY[i]
            val qIn = nx * qx + ny * qy <= c
            if (qIn != pIn) {
                val dp = nx * px + ny * py - c
                val dq = nx * qx + ny * qy - c
                val t = dp / (dp - dq)
                outX[n] = px + (qx - px) * t
                outY[n] = py + (qy - py) * t
                n++
            }
            if (qIn) {
                outX[n] = qx
                outY[n] = qy
                n++
            }
            px = qx
            py = qy
            pIn = qIn
        }
        return n
    }

    /**
     * Células de Voronoi exatas dos [sitesX]/[sitesY] dentro do retângulo,
     * por recorte sucessivo pelos bissetores (O(n²), feito uma vez). Cada
     * célula volta como `[x0, y0, x1, y1, …]`.
     */
    fun voronoiCells(
        sitesX: FloatArray, sitesY: FloatArray,
        left: Float, top: Float, right: Float, bottom: Float,
    ): List<FloatArray> {
        val n = sitesX.size
        val cap = n + 8
        var ax = FloatArray(cap)
        var ay = FloatArray(cap)
        var bx = FloatArray(cap)
        var by = FloatArray(cap)
        val cells = ArrayList<FloatArray>(n)
        for (i in 0 until n) {
            ax[0] = left; ay[0] = top
            ax[1] = right; ay[1] = top
            ax[2] = right; ay[2] = bottom
            ax[3] = left; ay[3] = bottom
            var count = 4
            val sx = sitesX[i]
            val sy = sitesY[i]
            for (j in 0 until n) {
                if (j == i || count == 0) continue
                val ox = sitesX[j]
                val oy = sitesY[j]
                // Pontos mais perto de i que de j: (o − s)·p ≤ (|o|² − |s|²)/2.
                val nx = ox - sx
                val ny = oy - sy
                val c = (ox * ox + oy * oy - sx * sx - sy * sy) * 0.5f
                count = clipHalfPlane(ax, ay, count, nx, ny, c, bx, by)
                val tx = ax; ax = bx; bx = tx
                val ty = ay; ay = by; by = ty
            }
            val cell = FloatArray(count * 2)
            for (k in 0 until count) {
                cell[k * 2] = ax[k]
                cell[k * 2 + 1] = ay[k]
            }
            cells.add(cell)
        }
        return cells
    }

    /** Área (com sinal removido) de um polígono `[x0, y0, …]`. */
    fun polygonArea(poly: FloatArray): Double {
        val n = poly.size / 2
        var sum = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            sum += poly[i * 2].toDouble() * poly[j * 2 + 1] - poly[j * 2].toDouble() * poly[i * 2 + 1]
        }
        return kotlin.math.abs(sum) * 0.5
    }
}
