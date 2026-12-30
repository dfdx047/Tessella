// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

/**
 * Target of the rewritten `android.window.SplashScreen.setSplashScreenTheme`
 * calls in guest code (see GuestDex.splashTheme).
 *
 * The platform's implementation turns the id into a name with the resources of
 * the process's first Application -- the container's -- so an id from the
 * archive's own table ends in `Resources$NotFoundException`. AndroidX
 * core-splashscreen makes that call from installSplashScreen() on API 33+,
 * before the archive's onCreate has drawn anything (cube.run died there). The
 * theme only chooses the splash the system shows on the next cold start of
 * the application, and a hosted guest is never started that way, so the call
 * does nothing here.
 */
object GuestSplash {

    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun setSplashScreenTheme(splashScreen: Any?, themeId: Int) = Unit
}
