// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import java.io.File
import java.util.Locale

/**
 * Guards destructive [File.delete] calls on a guest's expansion files (`.obb`).
 *
 * Some Gameloft titles (for example Six-Guns' `FixBug5875642`) sweep their OBB
 * directory at startup and delete any expansion file whose version code does not
 * match the APK's hardcoded string — wiping the user's sole preserved `main.*`
 * or `patch.*` OBB before the runtime's version fallback can open it. Deleting
 * an obsolete OBB is still allowed whenever another OBB of the same kind
 * (`main.` or `patch.`) is present in the directory.
 */
object GuestFiles {
    private const val TAG = "Tessella"

    @JvmStatic
    fun delete(file: File): Boolean {
        if (shouldPreserveSoleObb(file)) {
            TessellaLog.i(TAG, "obb: preserved sole expansion file ${file.name} from guest delete()")
            return false
        }
        return file.delete()
    }

    internal fun shouldPreserveSoleObb(file: File): Boolean {
        val name = file.name
        val lower = name.lowercase(Locale.ROOT)
        if (!lower.endsWith(".obb")) {
            return false
        }
        val kind = when {
            lower.startsWith("main.") -> "main."
            lower.startsWith("patch.") -> "patch."
            else -> return false
        }
        val parent = file.parentFile ?: return false
        val pathLower = parent.path.replace('\\', '/').lowercase(Locale.ROOT)
        if (!pathLower.contains("/android/obb/")) {
            return false
        }
        val siblings = parent.listFiles() ?: return false
        val sameKindCount = siblings.count { entry ->
            entry.isFile &&
                entry.name.lowercase(Locale.ROOT).let { it.startsWith(kind) && it.endsWith(".obb") }
        }
        return sameKindCount <= 1
    }
}
