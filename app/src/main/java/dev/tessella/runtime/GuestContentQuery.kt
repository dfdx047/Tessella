// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.app.Activity
import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri

/**
 * Target of rewritten `Activity.managedQuery(...)` and `ContentResolver.query(...)`
 * calls (see [GuestDex.contentQuery]).
 *
 * Legacy Android 2.x–4.x titles (such as Modern Combat 2: Black Pegasus HD) pass
 * `new String[]{"*"}` as the SQL projection when querying `MediaStore`. Android
 * 11+ content providers reject `"*"` with `IllegalArgumentException: Invalid
 * column *` and expect `null` to select all columns.
 */
object GuestContentQuery {

    internal fun sanitizeProjection(projection: Array<String>?): Array<String>? =
        if (projection != null && projection.size == 1 && projection[0] == "*") {
            null
        } else {
            projection
        }

    @JvmStatic
    fun managedQuery(
        receiver: Any?,
        uri: Uri?,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? {
        val sanitized = sanitizeProjection(projection)
        if (receiver is Activity) {
            @Suppress("DEPRECATION")
            return receiver.managedQuery(uri, sanitized, selection, selectionArgs, sortOrder)
        }
        return runCatching {
            receiver?.javaClass
                ?.getMethod(
                    "managedQuery",
                    Uri::class.java,
                    Array<String>::class.java,
                    String::class.java,
                    Array<String>::class.java,
                    String::class.java,
                )
                ?.invoke(receiver, uri, sanitized, selection, selectionArgs, sortOrder) as? Cursor
        }.getOrNull()
    }

    @JvmStatic
    fun query(
        resolver: ContentResolver?,
        uri: Uri?,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? {
        if (resolver == null || uri == null) {
            return null
        }
        return resolver.query(uri, sanitizeProjection(projection), selection, selectionArgs, sortOrder)
    }
}
