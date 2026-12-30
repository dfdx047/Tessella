// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream

/**
 * Behavioral contract tests for [GuestLauncher.resolveGuestCacheDir] and
 * [GuestLauncher.resolveGuestCodeCacheDir] across native-host and 32-bit modes.
 */
class GuestCacheDirTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    @Test
    fun nativeHostCacheAndCodeCacheUseIsolatedHostPrivateDirs() {
        val hostCache = temp.newFolder("host-cache")
        val hostCodeCache = temp.newFolder("host-code-cache")
        val guestData = temp.newFolder("shared-guest-data")
        val externalCache = temp.newFolder("shared-external-cache")

        val dsCache = GuestLauncher.resolveGuestCacheDir(
            hostCacheDir = hostCache,
            guestDataDir = guestData,
            guestPackage = "com.eamobile.deadspace_full_azn",
            nativeHost = true,
        )
        val dsCodeCache = GuestLauncher.resolveGuestCodeCacheDir(
            hostCodeCacheDir = hostCodeCache,
            guestPackage = "com.eamobile.deadspace_full_azn",
            nativeHost = true,
        )
        val otherCache = GuestLauncher.resolveGuestCacheDir(
            hostCacheDir = hostCache,
            guestDataDir = guestData,
            guestPackage = "com.example.other64",
            nativeHost = true,
        )

        assertEquals(File(hostCache, "guest/com.eamobile.deadspace_full_azn"), dsCache)
        assertEquals(File(hostCodeCache, "guest/com.eamobile.deadspace_full_azn"), dsCodeCache)
        assertTrue(dsCache.isDirectory)
        assertTrue(dsCodeCache.isDirectory)
        assertNotEquals(dsCache, otherCache)
        assertFalse(dsCache.absolutePath.startsWith(guestData.absolutePath))
        assertFalse(dsCache.absolutePath.startsWith(externalCache.absolutePath))
        assertFalse(File(guestData, "cache").exists())
    }

    @Test
    fun emulated32BitModePreservesGuestStorageCacheAndHostCodeCache() {
        val hostCache = temp.newFolder("host-cache")
        val hostCodeCache = temp.newFolder("host-code-cache")
        val guestData = temp.newFolder("shared-guest-data")

        val resolvedCache = GuestLauncher.resolveGuestCacheDir(
            hostCacheDir = hostCache,
            guestDataDir = guestData,
            guestPackage = "com.gameloft.android.ANMP.GloftM3HM",
            nativeHost = false,
        )
        val resolvedCodeCache = GuestLauncher.resolveGuestCodeCacheDir(
            hostCodeCacheDir = hostCodeCache,
            guestPackage = "com.gameloft.android.ANMP.GloftM3HM",
            nativeHost = false,
        )

        assertEquals(File(guestData, "cache"), resolvedCache)
        assertTrue(resolvedCache.isDirectory)
        assertEquals(hostCodeCache, resolvedCodeCache)
        assertFalse(File(hostCache, "guest").exists())
    }

    @Test
    fun nativeHostCacheDirSupportsUnlinkedOpenTempFile() {
        val hostCache = temp.newFolder("host-cache")
        val guestData = temp.newFolder("shared-guest-data")

        val cacheDir = GuestLauncher.resolveGuestCacheDir(
            hostCacheDir = hostCache,
            guestDataDir = guestData,
            guestPackage = "com.eamobile.deadspace_full_azn",
            nativeHost = true,
        )
        val payload = "CPU architecture\t: 7\nFeatures\t: neon vfpd32\n".toByteArray()
        val tempFile = File.createTempFile("arm32-cpuinfo-", ".tmp", cacheDir)
        tempFile.writeBytes(payload)

        FileInputStream(tempFile).use { stream ->
            assertTrue(tempFile.delete())
            assertFalse(tempFile.exists())
            assertArrayEquals(payload, stream.readBytes())
        }
    }
}
