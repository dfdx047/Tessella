// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime;

/**
 * The CPU the guest's Java side is told it runs on (see GuestDex.buildAbi).
 *
 * The guest is 32-bit ARM code, and its native half already reads
 * ro.product.cpu.abi* as armeabi-v7a (guest_properties.cpp). Its Java half ran
 * in this 64-bit process and read the host's Build fields: arm64-v8a first,
 * and Process.is64Bit() true. Code that picks its libraries or its data by ABI
 * then looked in the wrong place -- SoLoader (React Native, Fresco, the
 * Facebook SDK) searched the APK's lib/arm64-v8a for libraries the container
 * can only run from lib/armeabi-v7a, and found nothing loadable. Both halves
 * now describe the same device: an ARMv7 phone without a 64-bit ABI.
 */
public final class GuestBuild {
    public static final String CPU_ABI = "armeabi-v7a";
    public static final String CPU_ABI2 = "armeabi";
    public static final String[] SUPPORTED_ABIS = {"armeabi-v7a", "armeabi"};
    public static final String[] SUPPORTED_32_BIT_ABIS = {"armeabi-v7a", "armeabi"};
    public static final String[] SUPPORTED_64_BIT_ABIS = {};

    private GuestBuild() {
    }

    /** android.os.Process.is64Bit(), as the guest's device answers it. */
    public static boolean is64Bit() {
        return false;
    }
}
