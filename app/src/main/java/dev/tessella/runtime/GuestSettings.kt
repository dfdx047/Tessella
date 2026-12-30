// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Context

/**
 * Container stand-in for `android.provider.Settings` checks that cannot be
 * satisfied by Android Settings for an uninstalled guest package.
 *
 * When a guest checks `Settings.canDrawOverlays(context)` (for floating HUDs
 * or embedded SDK overlays), Android Settings cannot list an uninstalled guest
 * package and kicking out to `ACTION_MANAGE_OVERLAY_PERMISSION` breaks
 * gameplay. Returning `true` here pairs with
 * [GuestLauncher.shouldSuppressExternalSettingsIntent] so the guest proceeds
 * normally inside the container.
 */
object GuestSettings {

    @JvmStatic
    fun canDrawOverlays(@Suppress("UNUSED_PARAMETER") context: Context?): Boolean = true
}
