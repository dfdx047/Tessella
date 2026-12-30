// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestControllerTest {

    @Test
    fun defaultModeIsNativeToAvoidInputDeviceClassloaderSplit() {
        assertEquals(GuestController.MODE_NATIVE, GuestController.DEFAULT_MODE)
        assertEquals(GuestController.MODE_NATIVE, GuestController.mode)
    }

    @Test
    fun normalizeModeAcceptsValidModesAndFallsBackToNative() {
        assertEquals(GuestController.MODE_OFF, GuestController.normalizeMode(GuestController.MODE_OFF))
        assertEquals(GuestController.MODE_NATIVE, GuestController.normalizeMode(GuestController.MODE_NATIVE))
        assertEquals(GuestController.MODE_XBOX, GuestController.normalizeMode(GuestController.MODE_XBOX))
        assertEquals(GuestController.DEFAULT_MODE, GuestController.normalizeMode(null))
        assertEquals(GuestController.DEFAULT_MODE, GuestController.normalizeMode(""))
        assertEquals(GuestController.DEFAULT_MODE, GuestController.normalizeMode("unknown"))
    }

    @Test
    fun gamepadSourceMaskDistinguishesGamepadsFromPlainKeyboards() {
        assertTrue(GuestInputDevice.isGamepadSources(GuestController.XBOX_SOURCES))
        assertTrue(GuestInputDevice.isGamepadSources(0x00000401)) // SOURCE_GAMEPAD
        assertTrue(GuestInputDevice.isGamepadSources(0x01000010)) // SOURCE_JOYSTICK
        assertFalse(GuestInputDevice.isGamepadSources(0x00000101)) // SOURCE_KEYBOARD
        assertFalse(GuestInputDevice.isGamepadSources(0x00001002)) // SOURCE_TOUCHSCREEN
    }
}
