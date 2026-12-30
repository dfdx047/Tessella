// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.view.InputDevice

/**
 * DEX-rewritten entry points for `android.view.InputDevice` identity queries.
 *
 * Rewriting method calls instead of shadowing `android.view.InputDevice` in
 * `GuestClassLoader` keeps a single boot-classloader `InputDevice` type across
 * the entire guest process, preventing ART `VerifyError` classloader-split
 * mismatches whenever a game calls `InputEvent.getDevice()`,
 * `MotionEvent.getDevice()`, or `KeyEvent.getDevice()` while Xbox controller
 * spoofing is enabled.
 */
object GuestInputDevice {
    internal fun isGamepadSources(sources: Int): Boolean =
        (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK

    private fun shouldSpoof(device: InputDevice): Boolean =
        GuestController.spoofing && isGamepadSources(device.sources)

    @JvmStatic
    fun getName(device: InputDevice): String =
        if (shouldSpoof(device)) GuestController.XBOX_NAME else device.name

    @JvmStatic
    fun getVendorId(device: InputDevice): Int =
        if (shouldSpoof(device)) GuestController.XBOX_VENDOR_ID else device.vendorId

    @JvmStatic
    fun getProductId(device: InputDevice): Int =
        if (shouldSpoof(device)) GuestController.XBOX_PRODUCT_ID else device.productId

    @JvmStatic
    fun getSources(device: InputDevice): Int =
        if (shouldSpoof(device)) GuestController.XBOX_SOURCES else device.sources

    @JvmStatic
    fun supportsSource(device: InputDevice, source: Int): Boolean =
        if (shouldSpoof(device)) {
            (GuestController.XBOX_SOURCES and source) == source
        } else {
            device.supportsSource(source)
        }
}
