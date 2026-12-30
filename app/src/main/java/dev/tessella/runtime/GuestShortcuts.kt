// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.IntentSender
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Build

/**
 * Guards [ShortcutManager] calls made by a guest archive.
 *
 * A guest runs inside the container's package rather than its own, so any
 * shortcut targeting one of the guest's activities is rejected by the system
 * with `IllegalArgumentException: Unknown component: ComponentInfo{<guest>/...}`
 * (for example Play Games / Real Racing 3's `initialize-shortcuts` thread).
 * Catching those rejections keeps the guest alive instead of letting a
 * background shortcut worker crash the process.
 */
object GuestShortcuts {
    private const val TAG = "Tessella"

    @Volatile
    private var loggedRejection = false

    private fun logOnce(method: String, error: Throwable) {
        if (loggedRejection) return
        loggedRejection = true
        TessellaLog.w(TAG, "shortcuts: $method suppressed for guest component (${error.message})")
    }

    @JvmStatic
    fun setDynamicShortcuts(manager: ShortcutManager, shortcuts: List<ShortcutInfo>): Boolean =
        runCatching { manager.setDynamicShortcuts(shortcuts) }.getOrElse { error ->
            logOnce("setDynamicShortcuts", error)
            true
        }

    @JvmStatic
    fun addDynamicShortcuts(manager: ShortcutManager, shortcuts: List<ShortcutInfo>): Boolean =
        runCatching { manager.addDynamicShortcuts(shortcuts) }.getOrElse { error ->
            logOnce("addDynamicShortcuts", error)
            true
        }

    @JvmStatic
    fun updateShortcuts(manager: ShortcutManager, shortcuts: List<ShortcutInfo>): Boolean =
        runCatching { manager.updateShortcuts(shortcuts) }.getOrElse { error ->
            logOnce("updateShortcuts", error)
            true
        }

    @JvmStatic
    fun pushDynamicShortcut(manager: ShortcutManager, shortcut: ShortcutInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching { manager.pushDynamicShortcut(shortcut) }.onFailure { error ->
            logOnce("pushDynamicShortcut", error)
        }
    }

    @JvmStatic
    fun removeDynamicShortcuts(manager: ShortcutManager, shortcutIds: List<String>) {
        runCatching { manager.removeDynamicShortcuts(shortcutIds) }.onFailure { error ->
            logOnce("removeDynamicShortcuts", error)
        }
    }

    @JvmStatic
    fun removeAllDynamicShortcuts(manager: ShortcutManager) {
        runCatching { manager.removeAllDynamicShortcuts() }.onFailure { error ->
            logOnce("removeAllDynamicShortcuts", error)
        }
    }

    @JvmStatic
    fun reportShortcutUsed(manager: ShortcutManager, shortcutId: String) {
        runCatching { manager.reportShortcutUsed(shortcutId) }.onFailure { error ->
            logOnce("reportShortcutUsed", error)
        }
    }

    @JvmStatic
    fun requestPinShortcut(
        manager: ShortcutManager,
        shortcut: ShortcutInfo,
        resultIntent: IntentSender?,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching { manager.requestPinShortcut(shortcut, resultIntent) }.getOrElse { error ->
            logOnce("requestPinShortcut", error)
            false
        }
    }
}
