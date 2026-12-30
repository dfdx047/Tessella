// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package com.google.android.vending.licensing

/**
 * Test stand-in for the obfuscated LVL callback interface: the shape a build
 * keeps when no no-arg method survives the rename (GT Racing 2's
 * `installer.ao` carries `a(I)`, `b(I)` and `c(I)` only). The container keys
 * its coded-only fallback on this package, so the test has to live under it.
 */
interface ObfuscatedLicenseCallback {
    /** The allow slot: the policy code of the licensed answer. */
    fun a(policy: Int)

    /** The error slot: the code of the failure to answer. */
    fun b(error: Int)
}