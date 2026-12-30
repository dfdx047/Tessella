// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui

import dev.tessella.ui.components.IconUpscaler
import dev.tessella.ui.screens.CarouselMath
import dev.tessella.ui.screens.LibraryViewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CarouselAndUpscalerTest {

    @Test
    fun wrapIndexHandlesNegativeAndOverflow() {
        assertEquals(0, CarouselMath.wrapIndex(0, 0))
        assertEquals(0, CarouselMath.wrapIndex(5, 1))
        assertEquals(0, CarouselMath.wrapIndex(-1, 1))
        assertEquals(4, CarouselMath.wrapIndex(-1, 5))
        assertEquals(3, CarouselMath.wrapIndex(-7, 5))
        assertEquals(0, CarouselMath.wrapIndex(5, 5))
        assertEquals(2, CarouselMath.wrapIndex(12, 5))
    }

    @Test
    fun visibleSlotOffsetsAvoidDuplicatesForSmallCounts() {
        assertEquals(emptyList<Int>(), CarouselMath.visibleSlotOffsets(0))
        assertEquals(listOf(0), CarouselMath.visibleSlotOffsets(1))
        assertEquals(listOf(1, 0), CarouselMath.visibleSlotOffsets(2))
        assertEquals(listOf(-1, 1, 0), CarouselMath.visibleSlotOffsets(3))
        assertEquals(listOf(-1, 1, 0), CarouselMath.visibleSlotOffsets(4))
        assertEquals(listOf(-2, 2, -1, 1, 0), CarouselMath.visibleSlotOffsets(5))

        // Verify distinct wrapped indices for every count >= 1
        for (count in 1..7) {
            val slots = CarouselMath.visibleSlotOffsets(count)
            val wrapped = slots.map { CarouselMath.wrapIndex(it, count) }
            assertEquals("No duplicate games for count=$count", wrapped.size, wrapped.toSet().size)
        }
    }

    @Test
    fun shortestDeltaWrapsAcrossSeam() {
        // On a 5-item ring, index 0 is +1 step from index 4 and index 4 is -1 step from 0
        assertEquals(1f, CarouselMath.shortestDelta(4f, 0, 5), 0.001f)
        assertEquals(-1f, CarouselMath.shortestDelta(0f, 4, 5), 0.001f)
        assertEquals(0f, CarouselMath.shortestDelta(2f, 2, 5), 0.001f)
        assertEquals(0f, CarouselMath.shortestDelta(0f, 0, 1), 0.001f)
    }

    @Test
    fun viewModeTogglesAndParsesSafely() {
        assertEquals(LibraryViewMode.CAROUSEL, LibraryViewMode.GRID.toggled())
        assertEquals(LibraryViewMode.GRID, LibraryViewMode.CAROUSEL.toggled())
        assertEquals(LibraryViewMode.CAROUSEL, LibraryViewMode.fromKey("carousel"))
        assertEquals(LibraryViewMode.GRID, LibraryViewMode.fromKey("unknown"))
        assertEquals(LibraryViewMode.GRID, LibraryViewMode.fromKey(null))
    }

    @Test
    fun iconUpscalerPreservesSolidColorAndTransparentBorder() {
        // 48x48 icon: transparent outer border (4px), solid cyan inner square
        val srcW = 48
        val srcH = 48
        val src = IntArray(srcW * srcH)
        val cyan = 0xFF22D3EE.toInt()
        for (y in 4 until srcH - 4) {
            for (x in 4 until srcW - 4) {
                src[y * srcW + x] = cyan
            }
        }

        val (dstW, dstH) = IconUpscaler.computeTargetSize(srcW, srcH, 192)
        assertEquals(192, dstW)
        assertEquals(192, dstH)

        val dst = IconUpscaler.upscaleArgbPixels(src, srcW, srcH, dstW, dstH)
        assertEquals(dstW * dstH, dst.size)

        // Corner remains completely transparent (no halo bleed)
        assertEquals(0, (dst[0] ushr 24) and 0xFF)
        assertEquals(0, (dst[dstW - 1] ushr 24) and 0xFF)

        // Center pixel stays exact solid cyan
        val center = dst[(dstH / 2) * dstW + (dstW / 2)]
        assertEquals(0xFF, (center ushr 24) and 0xFF)
        assertTrue(abs(((center ushr 16) and 0xFF) - 0x22) <= 2)
        assertTrue(abs(((center ushr 8) and 0xFF) - 0xD3) <= 2)
        assertTrue(abs((center and 0xFF) - 0xEE) <= 2)
    }

    @Test
    fun lanczosKernelBoundaryProperties() {
        assertEquals(1.0, IconUpscaler.lanczos3(0.0), 1e-6)
        assertEquals(0.0, IconUpscaler.lanczos3(3.0), 1e-6)
        assertEquals(0.0, IconUpscaler.lanczos3(-4.5), 1e-6)
        assertEquals(IconUpscaler.lanczos3(1.25), IconUpscaler.lanczos3(-1.25), 1e-6)
    }
}
