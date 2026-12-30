// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.view.MotionEvent

/**
 * Legacy Android 2.x games (such as Modern Combat Sandstorm HD) occasionally
 * pass a pointer ID or stale out-of-range pointer index into
 * [MotionEvent.getX], [MotionEvent.getY], and [MotionEvent.getPointerId].
 * Modern Android frameworks validate `0 <= pointerIndex < pointerCount` and
 * throw `IllegalArgumentException: pointerIndex out of range`.
 *
 * [GuestDex] redirects those calls here so pointer indices are resolved via
 * `findPointerIndex(index)` when the argument is actually a pointer ID, and
 * clamped into `[0, pointerCount - 1]` before calling the framework.
 */
object GuestMotionEvent {

    internal inline fun resolvePointerIndex(
        count: Int,
        index: Int,
        idLookup: (Int) -> Int,
    ): Int {
        if (count <= 0) return -1
        if (index in 0 until count) return index
        val byId = idLookup(index)
        if (byId in 0 until count) return byId
        return index.coerceIn(0, count - 1)
    }

    @JvmStatic
    fun getX(event: MotionEvent, index: Int): Float {
        val resolved = resolvePointerIndex(event.pointerCount, index) { event.findPointerIndex(it) }
        return if (resolved < 0) 0f else event.getX(resolved)
    }

    @JvmStatic
    fun getY(event: MotionEvent, index: Int): Float {
        val resolved = resolvePointerIndex(event.pointerCount, index) { event.findPointerIndex(it) }
        return if (resolved < 0) 0f else event.getY(resolved)
    }

    @JvmStatic
    fun getPointerId(event: MotionEvent, index: Int): Int {
        val resolved = resolvePointerIndex(event.pointerCount, index) { event.findPointerIndex(it) }
        return if (resolved < 0) 0 else event.getPointerId(resolved)
    }
}
