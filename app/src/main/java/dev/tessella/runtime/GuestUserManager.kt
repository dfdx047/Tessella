// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.os.Bundle
import android.os.UserManager

/**
 * Guards [UserManager] calls that take a package name on Android 11+.
 *
 * Bundled Google Play Services (`com.google.android.gms.common`) queries
 * `UserManager.getApplicationRestrictions(context.getPackageName())`, passing
 * the guest's package name rather than the container's. Android rejects cross-
 * package queries with `SecurityException: Only system may: get application
 * restrictions for other user/app <guest>`, crashing the guest on startup.
 * Catching that rejection and returning an empty [Bundle] lets the guest carry
 * on cleanly across all Android versions and devices.
 */
object GuestUserManager {
    private const val TAG = "Tessella"

    @Volatile
    private var loggedRejection = false

    @JvmStatic
    fun getApplicationRestrictions(manager: UserManager, packageName: String?): Bundle =
        runCatching { manager.getApplicationRestrictions(packageName) }.getOrElse { error ->
            if (!loggedRejection) {
                loggedRejection = true
                TessellaLog.w(
                    TAG,
                    "userManager: getApplicationRestrictions($packageName) suppressed (${error.message})",
                )
            }
            Bundle()
        }
}
