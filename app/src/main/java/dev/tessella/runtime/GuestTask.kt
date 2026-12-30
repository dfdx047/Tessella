// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.app.Activity

/**
 * Target of rewritten `Activity.moveTaskToBack(boolean)` calls (see
 * [GuestDex.taskToBack]).
 *
 * Every hosted activity in the container shares a single host task. Games that
 * call `moveTaskToBack(true)` to send one activity behind another (such as an
 * intro video or pause wrapper) would otherwise send the whole container task
 * to the background and leave the player on the home screen. Absorbing the
 * call keeps the shared task in foreground.
 */
object GuestTask {

    @JvmStatic
    fun moveTaskToBack(target: Any?, nonRoot: Boolean): Boolean {
        if (target !is Activity) {
            return runCatching {
                target?.javaClass
                    ?.getMethod("moveTaskToBack", Boolean::class.javaPrimitiveType)
                    ?.invoke(target, nonRoot) as? Boolean ?: false
            }.getOrDefault(false)
        }
        TessellaLog.i(
            "Tessella",
            "guest task: moveTaskToBack($nonRoot) absorbed for ${target.javaClass.name}",
        )
        return true
    }
}
