// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui

import dev.tessella.ui.wallpaper.GeometryMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GeometryMathTest {

    @Test
    fun catenaryArchHasTheRequestedSpanAndHeight() {
        for ((halfSpan, height) in listOf(0.95 to 2.6, 1.0 to 0.3, 2.0 to 5.0, 0.78 to 2.4)) {
            val a = GeometryMath.catenaryParameter(halfSpan, height)
            assertEquals(height, GeometryMath.catenaryArchY(0.0, a, height), 1e-9)
            assertEquals(0.0, GeometryMath.catenaryArchY(halfSpan, a, height), 1e-6)
            assertEquals(0.0, GeometryMath.catenaryArchY(-halfSpan, a, height), 1e-6)
            // Monótona do topo até o pé.
            var last = height
            for (k in 1..20) {
                val y = GeometryMath.catenaryArchY(halfSpan * k / 20.0, a, height)
                assertTrue(y < last)
                last = y
            }
        }
    }

    @Test
    fun voronoiCellsTileTheRectangleAndContainTheirSites() {
        val random = Random(3)
        val n = 40
        val xs = FloatArray(n) { random.nextFloat() * 100f }
        val ys = FloatArray(n) { random.nextFloat() * 60f }
        val cells = GeometryMath.voronoiCells(xs, ys, 0f, 0f, 100f, 60f)
        assertEquals(n, cells.size)
        val total = cells.sumOf { GeometryMath.polygonArea(it) }
        assertEquals(6000.0, total, 0.5)
        for (i in 0 until n) {
            val cell = cells[i]
            assertTrue(cell.size >= 6)
            // O sítio fica do lado de dentro de todas as arestas (polígono convexo).
            var sign = 0
            val m = cell.size / 2
            for (k in 0 until m) {
                val ax = cell[k * 2]; val ay = cell[k * 2 + 1]
                val bx = cell[(k + 1) % m * 2]; val by = cell[(k + 1) % m * 2 + 1]
                val cross = (bx - ax) * (ys[i] - ay) - (by - ay) * (xs[i] - ax)
                if (kotlin.math.abs(cross) < 1e-3f) continue
                val s = if (cross > 0) 1 else -1
                if (sign == 0) sign = s else assertEquals(sign, s)
            }
        }
    }
}
