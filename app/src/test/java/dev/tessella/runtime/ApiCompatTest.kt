// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiCompatTest {

    @Test
    fun storageAvailabilityUsesLegacyPermissionsOnApi29() {
        assertTrue(GuestStorage.requiresLegacyRuntimePermission(29))
        assertFalse(GuestStorage.requiresLegacyRuntimePermission(30))
        assertFalse(GuestStorage.requiresLegacyRuntimePermission(36))
        assertFalse(GuestStorage.requiresLegacyRuntimePermission(37))

        var managerQueried = false
        assertTrue(
            GuestStorage.isAvailableForSdk(
                sdkInt = 29,
                isExternalStorageManager = {
                    managerQueried = true
                    false
                },
                hasLegacyRead = { true },
                hasLegacyWrite = { true },
            ),
        )
        assertFalse("API 29 must never call Environment.isExternalStorageManager", managerQueried)

        assertFalse(
            GuestStorage.isAvailableForSdk(
                sdkInt = 29,
                isExternalStorageManager = { true },
                hasLegacyRead = { true },
                hasLegacyWrite = { false },
            ),
        )
        assertFalse(
            GuestStorage.isAvailableForSdk(
                sdkInt = 29,
                isExternalStorageManager = { true },
                hasLegacyRead = { false },
                hasLegacyWrite = { true },
            ),
        )
    }

    @Test
    fun storageAvailabilityUsesAllFilesAccessFromApi30ThroughApi37() {
        for (api in listOf(30, 31, 33, 34, 35, 36, 37)) {
            assertTrue(
                "API $api should be available when isExternalStorageManager is true",
                GuestStorage.isAvailableForSdk(
                    sdkInt = api,
                    isExternalStorageManager = { true },
                    hasLegacyRead = { false },
                    hasLegacyWrite = { false },
                ),
            )
            assertFalse(
                "API $api should be unavailable when isExternalStorageManager is false",
                GuestStorage.isAvailableForSdk(
                    sdkInt = api,
                    isExternalStorageManager = { false },
                    hasLegacyRead = { true },
                    hasLegacyWrite = { true },
                ),
            )
        }
    }

    @Test
    fun guestPresentResetSessionClearsResidualStaticState() {
        GuestPresent.msaaSamples = 4
        GuestPresent.fpsUnlocked = true
        GuestPresent.resetSession()
        assertEquals(0, GuestPresent.msaaSamples)
        assertFalse(GuestPresent.fpsUnlocked)
    }
}
