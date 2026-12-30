// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for pre-Lollipop implicit Service intent resolution and static
 * manifest BroadcastReceiver routing in [GuestServices].
 */
class GuestServiceResolutionTest {

    private val guestPkg = "com.example.retrogame"

    private val services = listOf(
        GuestServices.ComponentCandidate(
            packageName = guestPkg,
            className = "com.example.retrogame.DownloadService",
            actions = setOf("com.example.retrogame.ACTION_DOWNLOAD"),
            categories = setOf("android.intent.category.DEFAULT"),
            priority = 0,
            enabled = true,
        ),
        GuestServices.ComponentCandidate(
            packageName = guestPkg,
            className = "com.example.retrogame.HighPriorityBilling",
            actions = setOf("com.example.retrogame.ACTION_BILLING"),
            categories = emptySet(),
            priority = 100,
            enabled = true,
        ),
        GuestServices.ComponentCandidate(
            packageName = guestPkg,
            className = "com.example.retrogame.LowPriorityBilling",
            actions = setOf("com.example.retrogame.ACTION_BILLING"),
            categories = emptySet(),
            priority = 10,
            enabled = true,
        ),
        GuestServices.ComponentCandidate(
            packageName = guestPkg,
            className = "com.example.retrogame.DisabledService",
            actions = setOf("com.example.retrogame.ACTION_DISABLED"),
            enabled = false,
        ),
    )

    @Test
    fun implicitPreLollipopServiceIntentResolvesToExplicitGuestComponent() {
        val target = GuestServices.resolveServiceTarget(
            guestPackage = guestPkg,
            explicitPackage = null,
            explicitClass = null,
            intentPackage = null,
            action = "com.example.retrogame.ACTION_DOWNLOAD",
            categories = emptySet(),
            declaredServices = services,
        )
        assertEquals(
            GuestServices.ResolvedTarget(
                packageName = guestPkg,
                className = "com.example.retrogame.DownloadService",
                wasImplicit = true,
            ),
            target,
        )
        assertTrue(target!!.wasImplicit)
    }

    @Test
    fun explicitGuestServiceIntentPassesThroughWithoutManifestLookup() {
        val target = GuestServices.resolveServiceTarget(
            guestPackage = guestPkg,
            explicitPackage = guestPkg,
            explicitClass = "com.example.retrogame.UnlistedRepackedService",
            intentPackage = null,
            action = null,
            categories = emptySet(),
            declaredServices = emptyList(),
        )
        assertEquals(
            GuestServices.ResolvedTarget(
                packageName = guestPkg,
                className = "com.example.retrogame.UnlistedRepackedService",
                wasImplicit = false,
            ),
            target,
        )
        assertFalse(target!!.wasImplicit)
    }

    @Test
    fun implicitServiceResolutionHonorsPriorityAndSkipsDisabledComponents() {
        val billing = GuestServices.resolveServiceTarget(
            guestPackage = guestPkg,
            explicitPackage = null,
            explicitClass = null,
            intentPackage = guestPkg,
            action = "com.example.retrogame.ACTION_BILLING",
            categories = emptySet(),
            declaredServices = services,
        )
        assertEquals("com.example.retrogame.HighPriorityBilling", billing?.className)

        val disabled = GuestServices.resolveServiceTarget(
            guestPackage = guestPkg,
            explicitPackage = null,
            explicitClass = null,
            intentPackage = null,
            action = "com.example.retrogame.ACTION_DISABLED",
            categories = emptySet(),
            declaredServices = services,
        )
        assertNull(disabled)
    }

    @Test
    fun foreignOrUnmatchedImplicitServiceIntentReturnsNullSafely() {
        // Pre-Lollipop push registration without package must return null, never throw.
        assertNull(
            GuestServices.resolveServiceTarget(
                guestPackage = guestPkg,
                explicitPackage = null,
                explicitClass = null,
                intentPackage = null,
                action = "com.google.android.c2dm.intent.REGISTER",
                categories = emptySet(),
                declaredServices = services,
            ),
        )
        assertNull(
            GuestServices.resolveServiceTarget(
                guestPackage = guestPkg,
                explicitPackage = "com.other.pkg",
                explicitClass = "com.other.pkg.OtherService",
                intentPackage = null,
                action = "com.example.retrogame.ACTION_DOWNLOAD",
                categories = emptySet(),
                declaredServices = services,
            ),
        )
        assertNull(
            GuestServices.resolveServiceTarget(
                guestPackage = guestPkg,
                explicitPackage = null,
                explicitClass = null,
                intentPackage = "com.other.pkg",
                action = "com.example.retrogame.ACTION_DOWNLOAD",
                categories = emptySet(),
                declaredServices = services,
            ),
        )
        assertNull(
            GuestServices.resolveServiceTarget(
                guestPackage = guestPkg,
                explicitPackage = null,
                explicitClass = null,
                intentPackage = null,
                action = null,
                categories = emptySet(),
                declaredServices = services,
            ),
        )
    }

    @Test
    fun staticBroadcastReceiversResolveInPriorityOrderAndDeduplicate() {
        val receivers = listOf(
            GuestServices.ComponentCandidate(
                packageName = guestPkg,
                className = "com.example.retrogame.ReceiverLow",
                actions = setOf("com.example.retrogame.ACTION_UNPACK_DONE"),
                priority = 5,
            ),
            GuestServices.ComponentCandidate(
                packageName = guestPkg,
                className = "com.example.retrogame.ReceiverHigh",
                actions = setOf("com.example.retrogame.ACTION_UNPACK_DONE"),
                priority = 50,
            ),
            GuestServices.ComponentCandidate(
                packageName = guestPkg,
                className = "com.example.retrogame.ReceiverHigh",
                actions = setOf("com.example.retrogame.ACTION_UNPACK_DONE"),
                priority = 20,
            ),
            GuestServices.ComponentCandidate(
                packageName = guestPkg,
                className = "com.example.retrogame.ReceiverDisabled",
                actions = setOf("com.example.retrogame.ACTION_UNPACK_DONE"),
                priority = 999,
                enabled = false,
            ),
        )
        assertEquals(
            listOf("com.example.retrogame.ReceiverHigh", "com.example.retrogame.ReceiverLow"),
            GuestServices.resolveBroadcastReceivers(
                guestPackage = guestPkg,
                explicitPackage = null,
                explicitClass = null,
                intentPackage = null,
                action = "com.example.retrogame.ACTION_UNPACK_DONE",
                declaredReceivers = receivers,
            ),
        )
        assertEquals(
            emptyList<String>(),
            GuestServices.resolveBroadcastReceivers(
                guestPackage = guestPkg,
                explicitPackage = "com.other.pkg",
                explicitClass = "com.other.pkg.Recv",
                intentPackage = null,
                action = "com.example.retrogame.ACTION_UNPACK_DONE",
                declaredReceivers = receivers,
            ),
        )
    }
}
