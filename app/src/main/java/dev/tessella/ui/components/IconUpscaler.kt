// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * High-quality cached icon upscaler for legacy 32-bit Android game icons.
 *
 * Old APKs frequently ship 48x48, 72x72, or 96x96 launcher icons that look
 * soft or blocky when scaled up in the showcase carousel. This pipeline applies:
 * 1. Separable Lanczos-3 resampling in premultiplied RGBA space (preventing
 *    dark fringes along transparent icon edges);
 * 2. A halo-clamped unsharp-mask crispness pass scaled gently by the upscale
 *    ratio;
 * 3. Thread-safe LRU caching keyed by `(iconPath, targetPx)` so rendering
 *    frames perform zero allocations and zero bitmap decoding.
 */
object IconUpscaler {

    const val DEFAULT_TARGET_PX = 384
    private const val CACHE_CAPACITY = 48

    private val cache = object : LruCache<String, ImageBitmap>(CACHE_CAPACITY) {}

    private fun cacheKey(iconPath: String, targetPx: Int): String = "$iconPath|$targetPx"

    fun getCached(iconPath: String?, targetPx: Int = DEFAULT_TARGET_PX): ImageBitmap? {
        if (iconPath.isNullOrBlank()) return null
        return cache.get(cacheKey(iconPath, targetPx))
    }

    /**
     * Loads, upscales (when smaller than [targetPx]), sharpens, and caches the
     * icon bitmap. Safe to call from any background thread.
     */
    fun loadOrUpscale(iconPath: String?, targetPx: Int = DEFAULT_TARGET_PX): ImageBitmap? {
        if (iconPath.isNullOrBlank() || targetPx <= 0) return null
        val key = cacheKey(iconPath, targetPx)
        cache.get(key)?.let { return it }

        val decoded = runCatching { BitmapFactory.decodeFile(iconPath) }.getOrNull() ?: return null
        val src = if (decoded.config == Bitmap.Config.ARGB_8888) {
            decoded
        } else {
            val converted = decoded.copy(Bitmap.Config.ARGB_8888, false)
            decoded.recycle()
            converted ?: return null
        }

        val srcW = src.width
        val srcH = src.height
        if (srcW <= 0 || srcH <= 0) {
            src.recycle()
            return null
        }

        val maxDim = max(srcW, srcH)
        val resultBitmap: Bitmap = if (maxDim >= targetPx) {
            src
        } else {
            val (dstW, dstH) = computeTargetSize(srcW, srcH, targetPx)
            val srcPixels = IntArray(srcW * srcH)
            src.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)
            src.recycle()
            val dstPixels = upscaleArgbPixels(srcPixels, srcW, srcH, dstW, dstH)
            Bitmap.createBitmap(dstPixels, dstW, dstH, Bitmap.Config.ARGB_8888)
        }

        val image = resultBitmap.asImageBitmap()
        cache.put(key, image)
        return image
    }

    /** Computes aspect-preserving target dimensions capped at [targetMaxPx]. */
    internal fun computeTargetSize(srcW: Int, srcH: Int, targetMaxPx: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0 || targetMaxPx <= 0) return 1 to 1
        val scale = targetMaxPx.toFloat() / max(srcW, srcH).toFloat()
        val dstW = max(1, (srcW * scale).roundToInt())
        val dstH = max(1, (srcH * scale).roundToInt())
        return dstW to dstH
    }

    /** Lanczos-3 kernel with lobe radius a = 3. */
    internal fun lanczos3(x: Double): Double {
        val ax = abs(x)
        if (ax < 1e-9) return 1.0
        if (ax >= 3.0) return 0.0
        val piX = PI * ax
        return (sin(piX) / piX) * (sin(piX / 3.0) / (piX / 3.0))
    }

    /**
     * Pure-JVM separable Lanczos-3 upscaler + controlled unsharp mask operating
     * in premultiplied RGBA space to avoid transparent-border color bleeding.
     */
    internal fun upscaleArgbPixels(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): IntArray {
        require(srcW > 0 && srcH > 0 && dstW > 0 && dstH > 0)
        if (srcW == dstW && srcH == dstH) return src.copyOf()

        // Premultiply source into float channels [0..255] for clean Lanczos math.
        val srcCount = srcW * srcH
        val sR = FloatArray(srcCount)
        val sG = FloatArray(srcCount)
        val sB = FloatArray(srcCount)
        val sA = FloatArray(srcCount)
        for (i in 0 until srcCount) {
            val px = src[i]
            val a = ((px ushr 24) and 0xFF) / 255f
            sA[i] = a * 255f
            sR[i] = ((px ushr 16) and 0xFF) * a
            sG[i] = ((px ushr 8) and 0xFF) * a
            sB[i] = (px and 0xFF) * a
        }

        // Pass 1: Horizontal Lanczos-3 (srcW -> dstW, height = srcH)
        val tmpCount = dstW * srcH
        val tR = FloatArray(tmpCount)
        val tG = FloatArray(tmpCount)
        val tB = FloatArray(tmpCount)
        val tA = FloatArray(tmpCount)
        val xScale = srcW.toDouble() / dstW.toDouble()
        val xRadius = 3.0 * max(1.0, xScale)
        val xSupport = ceil(xRadius).toInt()
        val xWeights = FloatArray(2 * xSupport + 2)

        for (dx in 0 until dstW) {
            val center = (dx + 0.5) * xScale - 0.5
            val left = max(0, floor(center - xRadius).toInt())
            val right = min(srcW - 1, ceil(center + xRadius).toInt())
            var weightSum = 0.0
            var k = 0
            for (sx in left..right) {
                val w = lanczos3((sx - center) / max(1.0, xScale))
                xWeights[k++] = w.toFloat()
                weightSum += w
            }
            val invSum = if (weightSum != 0.0) (1.0 / weightSum).toFloat() else 1f
            for (i in 0 until k) xWeights[i] *= invSum

            for (y in 0 until srcH) {
                val srcRow = y * srcW
                var r = 0f
                var g = 0f
                var b = 0f
                var a = 0f
                var wi = 0
                for (sx in left..right) {
                    val w = xWeights[wi++]
                    val idx = srcRow + sx
                    r += sR[idx] * w
                    g += sG[idx] * w
                    b += sB[idx] * w
                    a += sA[idx] * w
                }
                val dstIdx = y * dstW + dx
                tR[dstIdx] = r
                tG[dstIdx] = g
                tB[dstIdx] = b
                tA[dstIdx] = a
            }
        }

        // Pass 2: Vertical Lanczos-3 (srcH -> dstH, width = dstW)
        val dstCount = dstW * dstH
        val dR = FloatArray(dstCount)
        val dG = FloatArray(dstCount)
        val dB = FloatArray(dstCount)
        val dA = FloatArray(dstCount)
        val yScale = srcH.toDouble() / dstH.toDouble()
        val yRadius = 3.0 * max(1.0, yScale)
        val ySupport = ceil(yRadius).toInt()
        val yWeights = FloatArray(2 * ySupport + 2)

        for (dy in 0 until dstH) {
            val center = (dy + 0.5) * yScale - 0.5
            val top = max(0, floor(center - yRadius).toInt())
            val bottom = min(srcH - 1, ceil(center + yRadius).toInt())
            var weightSum = 0.0
            var k = 0
            for (sy in top..bottom) {
                val w = lanczos3((sy - center) / max(1.0, yScale))
                yWeights[k++] = w.toFloat()
                weightSum += w
            }
            val invSum = if (weightSum != 0.0) (1.0 / weightSum).toFloat() else 1f
            for (i in 0 until k) yWeights[i] *= invSum

            val dstRow = dy * dstW
            for (dx in 0 until dstW) {
                var r = 0f
                var g = 0f
                var b = 0f
                var a = 0f
                var wi = 0
                for (sy in top..bottom) {
                    val w = yWeights[wi++]
                    val idx = sy * dstW + dx
                    r += tR[idx] * w
                    g += tG[idx] * w
                    b += tB[idx] * w
                    a += tA[idx] * w
                }
                val outIdx = dstRow + dx
                val clampedA = a.coerceIn(0f, 255f)
                dA[outIdx] = clampedA
                if (clampedA > 0.5f) {
                    val unpremul = 255f / clampedA
                    dR[outIdx] = (r * unpremul).coerceIn(0f, 255f)
                    dG[outIdx] = (g * unpremul).coerceIn(0f, 255f)
                    dB[outIdx] = (b * unpremul).coerceIn(0f, 255f)
                }
            }
        }

        // Pass 3: Subtle halo-clamped unsharp mask for crisp edges on low-res icons.
        val upscaleRatio = max(dstW.toFloat() / srcW.toFloat(), dstH.toFloat() / srcH.toFloat())
        val sharpenAmount = when {
            upscaleRatio >= 3.5f -> 0.45f
            upscaleRatio >= 2.0f -> 0.35f
            upscaleRatio > 1.15f -> 0.22f
            else -> 0f
        }

        val out = IntArray(dstCount)
        for (y in 0 until dstH) {
            val row = y * dstW
            val yUp = max(0, y - 1) * dstW
            val yDn = min(dstH - 1, y + 1) * dstW
            for (x in 0 until dstW) {
                val idx = row + x
                val alpha = dA[idx].roundToInt().coerceIn(0, 255)
                if (alpha == 0) {
                    out[idx] = 0
                    continue
                }
                var r = dR[idx]
                var g = dG[idx]
                var b = dB[idx]
                if (sharpenAmount > 0f && alpha > 24) {
                    val xl = max(0, x - 1)
                    val xr = min(dstW - 1, x + 1)
                    // 3x3 Gaussian blur kernel [1 2 1; 2 4 2; 1 2 1] / 16
                    val blurR = (
                        dR[yUp + xl] + 2f * dR[yUp + x] + dR[yUp + xr] +
                            2f * dR[row + xl] + 4f * r + 2f * dR[row + xr] +
                            dR[yDn + xl] + 2f * dR[yDn + x] + dR[yDn + xr]
                        ) * 0.0625f
                    val blurG = (
                        dG[yUp + xl] + 2f * dG[yUp + x] + dG[yUp + xr] +
                            2f * dG[row + xl] + 4f * g + 2f * dG[row + xr] +
                            dG[yDn + xl] + 2f * dG[yDn + x] + dG[yDn + xr]
                        ) * 0.0625f
                    val blurB = (
                        dB[yUp + xl] + 2f * dB[yUp + x] + dB[yUp + xr] +
                            2f * dB[row + xl] + 4f * b + 2f * dB[row + xr] +
                            dB[yDn + xl] + 2f * dB[yDn + x] + dB[yDn + xr]
                        ) * 0.0625f

                    val diffR = (r - blurR).coerceIn(-28f, 28f)
                    val diffG = (g - blurG).coerceIn(-28f, 28f)
                    val diffB = (b - blurB).coerceIn(-28f, 28f)
                    // Threshold prevents amplifying flat noise
                    if (abs(diffR) > 1.5f) r += diffR * sharpenAmount
                    if (abs(diffG) > 1.5f) g += diffG * sharpenAmount
                    if (abs(diffB) > 1.5f) b += diffB * sharpenAmount
                }
                val ri = r.roundToInt().coerceIn(0, 255)
                val gi = g.roundToInt().coerceIn(0, 255)
                val bi = b.roundToInt().coerceIn(0, 255)
                out[idx] = (alpha shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        return out
    }
}

/**
 * Remembers an upscaled, sharpened, LRU-cached [ImageBitmap] for [iconPath].
 * Returns immediately from cache on cache hit (0 allocations during scrolling).
 */
@Composable
fun rememberUpscaledApkIcon(
    iconPath: String?,
    targetPx: Int = IconUpscaler.DEFAULT_TARGET_PX,
): ImageBitmap? {
    val cached = IconUpscaler.getCached(iconPath, targetPx)
    val state by produceState(initialValue = cached, iconPath, targetPx) {
        if (value == null && !iconPath.isNullOrBlank()) {
            value = withContext(Dispatchers.Default) {
                IconUpscaler.loadOrUpscale(iconPath, targetPx)
            }
        }
    }
    return cached ?: state
}
