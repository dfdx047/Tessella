// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Intent
import android.content.pm.ActivityInfo
import dev.tessella.runtime.GuestLauncher.ActivityReuse
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Contract tests for Android `launchMode` and task flag reuse resolution in
 * [GuestLauncher.resolveActivityReuse].
 */
class GuestActivityLaunchModeTest {

    @Test
    fun singleTopReusesExistingActivityOnlyWhenAtTopOfStack() {
        assertEquals(
            ActivityReuse.REUSE_TOP to 0,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.gameloft.android.ANMP.GloftM3HM.GloftM3HM"),
                targetName = "com.gameloft.android.ANMP.GloftM3HM.GloftM3HM",
                launchMode = ActivityInfo.LAUNCH_SINGLE_TOP,
                intentFlags = Intent.FLAG_ACTIVITY_NO_ANIMATION,
            ),
        )

        assertEquals(
            ActivityReuse.CREATE to -1,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.example.Main", "com.example.Other"),
                targetName = "com.example.Main",
                launchMode = ActivityInfo.LAUNCH_SINGLE_TOP,
                intentFlags = 0,
            ),
        )

        assertEquals(
            ActivityReuse.REUSE_TOP to 1,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.example.Other", "com.example.Main"),
                targetName = "com.example.Main",
                launchMode = ActivityInfo.LAUNCH_MULTIPLE,
                intentFlags = Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
        )
    }

    @Test
    fun singleTaskAndSingleInstanceClearActivitiesAboveExistingInstance() {
        assertEquals(
            ActivityReuse.CLEAR_TO_EXISTING to 0,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.example.Main", "video.MyVideoView"),
                targetName = "com.example.Main",
                launchMode = ActivityInfo.LAUNCH_SINGLE_TASK,
                intentFlags = 0,
            ),
        )

        assertEquals(
            ActivityReuse.CLEAR_TO_EXISTING to 1,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.example.Splash", "com.example.Main", "com.example.Dialog"),
                targetName = "com.example.Main",
                launchMode = ActivityInfo.LAUNCH_SINGLE_INSTANCE,
                intentFlags = 0,
            ),
        )
    }

    @Test
    fun reorderToFrontAndClearTopSingleTopFlagsReuseWithoutDuplication() {
        assertEquals(
            ActivityReuse.REORDER_TO_FRONT to 0,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.example.Main", "com.example.Other"),
                targetName = "com.example.Main",
                launchMode = ActivityInfo.LAUNCH_MULTIPLE,
                intentFlags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
            ),
        )

        assertEquals(
            ActivityReuse.CLEAR_TO_EXISTING to 0,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.example.Main", "com.example.Other"),
                targetName = "com.example.Main",
                launchMode = ActivityInfo.LAUNCH_MULTIPLE,
                intentFlags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
        )

        assertEquals(
            ActivityReuse.CREATE to -1,
            GuestLauncher.resolveActivityReuse(
                stackNames = listOf("com.example.Main"),
                targetName = "com.example.Main",
                launchMode = ActivityInfo.LAUNCH_MULTIPLE,
                intentFlags = 0,
            ),
        )
    }
}
