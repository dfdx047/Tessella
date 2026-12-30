// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.io.File

/**
 * What SoLoader's own classes see of the application (see GuestDex.soLoader).
 *
 * SoLoader -- React Native, Hermes, Fresco, the Facebook SDK -- does not ask
 * the class loader for a library: it looks for the file in
 * ApplicationInfo.nativeLibraryDir, follows its dependencies and the merged
 * library map of React Native, and loads the path it found. The container
 * presents nativeLibraryDir as a device lays it out (GuestPackageManager), a
 * path only the guest's native side can open, and an archive that keeps its
 * libraries compressed leaves SoLoader nothing else: the launch ended with
 * "couldn't find DSO to load". Inside SoLoader alone the field names the
 * directory the archive's libraries were unpacked into; the path it then loads
 * goes through the guest's System.load (GuestNatives.load), which maps the
 * already-loaded image and runs its JNI_OnLoad once.
 */
object GuestSoLoader {

    /** The directory the archive's libraries were unpacked into; set at launch. */
    @Volatile
    @JvmStatic
    var libraryDir: File? = null

    /** Context.getApplicationInfo() as SoLoader sees it. */
    @JvmStatic
    fun applicationInfo(context: Any): ApplicationInfo? =
        unpacked((context as Context).applicationInfo)

    /** PackageManager.getApplicationInfo(String, int) as SoLoader sees it. */
    @JvmStatic
    fun applicationInfo(manager: Any, packageName: String, flags: Int): ApplicationInfo? =
        unpacked((manager as PackageManager).getApplicationInfo(packageName, flags))

    private fun unpacked(info: ApplicationInfo?): ApplicationInfo? {
        val dir = libraryDir ?: return info
        if (info == null || !dir.isDirectory) {
            return info
        }
        return ApplicationInfo(info).also { it.nativeLibraryDir = dir.absolutePath }
    }
}
