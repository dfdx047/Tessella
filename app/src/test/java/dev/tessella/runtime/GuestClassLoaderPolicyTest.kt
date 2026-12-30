// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for `GuestLauncher` legacy Apache HTTP delegation policy so
 * `<uses-library android:name="org.apache.http.legacy"/>` takes precedence
 * over compile-time `Stub!` classes inside guest APKs without breaking
 * guest-first isolation for `androidx.*`.
 */
class GuestClassLoaderPolicyTest {

    private class FakeRealDefaultHttpClient {
        fun ping(): String = "real-apache-http"
    }

    private class FakeStubDefaultHttpClient {
        init {
            throw RuntimeException("Stub!")
        }
    }

    private class FakeGuestHttpMime

    private class FakeGuestAndroidx

    private class FakeHostAndroidx

    @Test
    fun `apache http legacy delegates parent-first ahead of guest Stub`() {
        assertTrue(GuestLauncher.shouldDelegateLegacyApacheFirst("org.apache.http.impl.client.DefaultHttpClient"))
        assertFalse(GuestLauncher.shouldDelegateLegacyApacheFirst("androidx.core.app.ComponentActivity"))

        val targetName = "org.apache.http.impl.client.DefaultHttpClient"
        val resolved = GuestLauncher.loadParentFirstWithGuestFallback(
            name = targetName,
            findLoaded = { null },
            loadParent = { name ->
                assertEquals(targetName, name)
                FakeRealDefaultHttpClient::class.java
            },
            findGuest = { FakeStubDefaultHttpClient::class.java },
        )
        assertSame(FakeRealDefaultHttpClient::class.java, resolved)
        assertNotSame(FakeStubDefaultHttpClient::class.java, resolved)

        val instance = resolved.getDeclaredConstructor().newInstance() as FakeRealDefaultHttpClient
        assertEquals("real-apache-http", instance.ping())
    }

    @Test
    fun `apache http falls back to guest dex when parent does not provide class`() {
        val addOnName = "org.apache.http.entity.mime.MultipartEntity"
        assertTrue(GuestLauncher.shouldDelegateLegacyApacheFirst(addOnName))
        val resolved = GuestLauncher.loadParentFirstWithGuestFallback(
            name = addOnName,
            findLoaded = { null },
            loadParent = { throw ClassNotFoundException(it) },
            findGuest = { FakeGuestHttpMime::class.java },
        )
        assertSame(FakeGuestHttpMime::class.java, resolved)
    }

    @Test
    fun `androidx remains excluded from parent-first apache delegation`() {
        assertFalse(GuestLauncher.shouldDelegateLegacyApacheFirst("androidx.transition.Transition"))
        assertNotSame(FakeHostAndroidx::class.java, FakeGuestAndroidx::class.java)
    }
}
