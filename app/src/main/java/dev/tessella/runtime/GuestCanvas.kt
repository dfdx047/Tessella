// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.os.Build

/**
 * Compatibility wrapper for legacy `Canvas.clipRect(..., Region.Op)` and
 * `Canvas.clipPath(..., Region.Op)` calls removed in Android 9 (API 28).
 *
 * Pre-Pie games (e.g., Gameloft's `ASprite.drawRegion` in Gangstar West Coast
 * Hustle) call `Canvas.clipRect(l, t, r, b, Region.Op.REPLACE)`, which throws
 * `IllegalArgumentException: Invalid Region.Op - only INTERSECT and DIFFERENCE
 * are allowed` on modern Android. Redirected here by [GuestDex].
 */
object GuestCanvas {

    @JvmStatic
    fun clipRect(canvas: Canvas, rect: Rect, op: Region.Op): Boolean =
        when (op) {
            Region.Op.DIFFERENCE ->
                if (Build.VERSION.SDK_INT >= 26) canvas.clipOutRect(rect) else canvas.clipRect(rect)
            else -> canvas.clipRect(rect)
        }

    @JvmStatic
    fun clipRect(canvas: Canvas, rect: RectF, op: Region.Op): Boolean =
        when (op) {
            Region.Op.DIFFERENCE ->
                if (Build.VERSION.SDK_INT >= 26) canvas.clipOutRect(rect) else canvas.clipRect(rect)
            else -> canvas.clipRect(rect)
        }

    @JvmStatic
    fun clipRect(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        op: Region.Op,
    ): Boolean =
        when (op) {
            Region.Op.DIFFERENCE ->
                if (Build.VERSION.SDK_INT >= 26) {
                    canvas.clipOutRect(left, top, right, bottom)
                } else {
                    canvas.clipRect(left, top, right, bottom)
                }
            else -> canvas.clipRect(left, top, right, bottom)
        }

    @JvmStatic
    fun clipPath(canvas: Canvas, path: Path, op: Region.Op): Boolean =
        when (op) {
            Region.Op.DIFFERENCE ->
                if (Build.VERSION.SDK_INT >= 26) canvas.clipOutPath(path) else canvas.clipPath(path)
            else -> canvas.clipPath(path)
        }
}
