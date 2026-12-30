// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import android.content.Context
import kotlin.math.floor

/**
 * Available display layouts for the Tessella game library.
 */
enum class LibraryViewMode(val key: String) {
    GRID("grid"),
    CAROUSEL("carousel"),
    ;

    fun toggled(): LibraryViewMode = when (this) {
        GRID -> CAROUSEL
        CAROUSEL -> GRID
    }

    companion object {
        fun fromKey(key: String?): LibraryViewMode =
            entries.firstOrNull { it.key == key } ?: GRID
    }
}

/**
 * Persists the user's selected library view mode synchronously so it survives
 * process death and activity recreations.
 */
object LibraryViewPrefs {
    private const val PREFS_NAME = "tessella_ui"
    private const val KEY_VIEW_MODE = "library_view_mode"

    fun load(context: Context): LibraryViewMode {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return LibraryViewMode.fromKey(prefs.getString(KEY_VIEW_MODE, LibraryViewMode.GRID.key))
    }

    fun save(context: Context, mode: LibraryViewMode) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VIEW_MODE, mode.key)
            .commit()
    }
}

/**
 * Pure circular math helpers for the infinite depth icon carousel.
 */
object CarouselMath {

    /**
     * Wraps any signed [index] cleanly into `0 until count` (returns 0 if `count <= 0`).
     */
    fun wrapIndex(index: Int, count: Int): Int {
        if (count <= 0) return 0
        return ((index % count) + count) % count
    }

    /**
     * Wraps a continuous scroll coordinate into `[0f, count)`.
     */
    fun wrapPosition(position: Float, count: Int): Float {
        if (count <= 0) return 0f
        val c = count.toFloat()
        val m = position % c
        return if (m < 0f) m + c else m
    }

    /**
     * Returns the signed shortest circular offset from [anchorPosition] to the
     * item at [itemIndex], in `[-count/2, count/2]`.
     */
    fun shortestDelta(anchorPosition: Float, itemIndex: Int, count: Int): Float {
        if (count <= 1) return 0f
        val c = count.toFloat()
        val wrappedPos = wrapPosition(anchorPosition, count)
        var delta = itemIndex.toFloat() - wrappedPos
        if (delta > c / 2f) delta -= c
        if (delta < -c / 2f) delta += c
        return delta
    }

    /**
     * Returns the integer slot offsets relative to the center item that should be
     * rendered for [count] games, ordered back-to-front without ever duplicating
     * the same game across slots.
     *
     * - `0` games -> empty
     * - `1` game  -> `[0]` (centered only, no background clones)
     * - `2` games -> `[1, 0]` (1 behind, 1 in front, never duplicated)
     * - `3` or `4` games -> `[-1, 1, 0]`
     * - `5+` games -> `[-2, 2, -1, 1, 0]`
     */
    fun visibleSlotOffsets(count: Int): List<Int> = when {
        count <= 0 -> emptyList()
        count == 1 -> listOf(0)
        count == 2 -> listOf(1, 0)
        count <= 4 -> listOf(-1, 1, 0)
        else -> listOf(-2, 2, -1, 1, 0)
    }

    /**
     * Returns the nearest integer index in `0 until count` for a continuous
     * scroll position.
     */
    fun nearestIndex(position: Float, count: Int): Int {
        if (count <= 0) return 0
        val rounded = floor(position + 0.5f).toInt()
        return wrapIndex(rounded, count)
    }
}
