// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.app.ActionBar
import android.app.Activity
import android.view.Window

/**
 * Target of the rewritten `getActionBar()` calls in guest code (see
 * GuestDex.actionBar).
 *
 * The platform builds an activity's action bar on the first getActionBar(),
 * and only for an activity that is not a child. Every hosted guest activity is
 * one: its mParent is the container's activity, which is how finish() and
 * startActivityForResult() stay inside the guest. So the guest always got
 * null, and an app that lays its UI out on the bar -- Freedoom's launcher puts
 * its tabs there -- died in onCreate. The parent is cleared for that one call,
 * the framework builds the real bar from the window's decor, and the parent is
 * put back; later calls find the bar already made.
 */
object GuestActionBar {

    @JvmStatic
    fun get(target: Any?): ActionBar? {
        if (target !is Activity) {
            // Some other class with a getActionBar() of the same shape.
            return target?.javaClass?.getMethod("getActionBar")?.invoke(target) as ActionBar?
        }
        target.actionBar?.let { return it }
        val parent = target.parent ?: return null
        val window = target.window ?: return null
        if (!window.hasFeature(Window.FEATURE_ACTION_BAR)) {
            return null
        }
        if (!GuestNatives.setActivityParent(target, null)) {
            return null
        }
        return try {
            target.actionBar
        } finally {
            GuestNatives.setActivityParent(target, parent)
        }
    }
}
