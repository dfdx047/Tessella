// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageInstallerTest {

    private fun buildSyntheticApkBytes(
        abiDirs: List<String> = emptyList(),
        withDex: Boolean = true,
        paddingSize: Int = 0,
        extraEntries: Map<String, ByteArray> = emptyMap(),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(byteArrayOf(0x03, 0x00, 0x08, 0x00))
            zip.closeEntry()
            if (withDex) {
                zip.putNextEntry(ZipEntry("classes.dex"))
                val dex = ByteArray(maxOf(16, paddingSize))
                if (paddingSize > 16) {
                    java.util.Random(42).nextBytes(dex)
                }
                dex[0] = 'd'.code.toByte()
                zip.write(dex)
                zip.closeEntry()
            } else if (paddingSize > 0) {
                zip.putNextEntry(ZipEntry("resources.arsc"))
                val res = ByteArray(paddingSize)
                java.util.Random(99).nextBytes(res)
                zip.write(res)
                zip.closeEntry()
            }
            for (abi in abiDirs) {
                zip.putNextEntry(ZipEntry("lib/$abi/libgame.so"))
                zip.write(byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()))
                zip.closeEntry()
            }
            for ((name, bytes) in extraEntries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun writeZip(file: File, entries: Map<String, ByteArray>): File {
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun detectsStandaloneApkEvenWithAssets() {
        val dir = Files.createTempDirectory("pkg_standalone").toFile()
        try {
            val apk = File(dir, "standalone.apk")
            apk.writeBytes(
                buildSyntheticApkBytes(
                    abiDirs = listOf("armeabi-v7a"),
                    extraEntries = mapOf("assets/level1.pak" to ByteArray(40 * 1024)),
                ),
            )
            val result = PackageInstaller.inspectZip(apk)
            assertEquals(PackageInstaller.PackageKind.STANDALONE_APK, result.kind)
            assertNull(result.primaryApk)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun detectsAndExtractsLiteApksWrapperInstallerWithTwoObbs() {
        val dir = Files.createTempDirectory("pkg_wrapper").toFile()
        try {
            val inner32 = buildSyntheticApkBytes(
                abiDirs = listOf("armeabi-v7a"),
                paddingSize = 40 * 1024,
            )
            val infoJson = """
                [
                  {"name": "main.12032.com.gameloft.android.ANMP.GloftASHM.obb", "size": 5},
                  {"name": "patch.12723.com.gameloft.android.ANMP.GloftASHM.obb", "size": 7}
                ]
            """.trimIndent().toByteArray()

            val outer = writeZip(
                File(dir, "tasm2_installer.apk"),
                mapOf(
                    "AndroidManifest.xml" to byteArrayOf(0x03, 0x00, 0x08, 0x00),
                    "classes.dex" to byteArrayOf(1, 2, 3, 4),
                    "assets/app.png" to inner32,
                    "assets/website_icon.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
                    "assets/obb/info.json" to infoJson,
                    "assets/obb/parts/1" to byteArrayOf(10, 20, 30, 40, 50),
                    "assets/obb/parts/2" to byteArrayOf(1, 2, 3, 4, 5, 6, 7),
                ),
            )

            val result = PackageInstaller.inspectZip(outer)
            assertEquals(PackageInstaller.PackageKind.WRAPPER_INSTALLER, result.kind)
            val primary = result.primaryApk
            assertNotNull(primary)
            assertEquals("assets/app.png", primary!!.entryName)
            assertTrue(primary.hasArmV7)
            assertEquals(2, result.obbSpecs.size)
            assertEquals("assets/obb/parts/1", result.obbSpecs[0].entryName)
            assertEquals("main.12032.com.gameloft.android.ANMP.GloftASHM.obb", result.obbSpecs[0].outputFileName)
            assertEquals("assets/obb/parts/2", result.obbSpecs[1].entryName)
            assertEquals("patch.12723.com.gameloft.android.ANMP.GloftASHM.obb", result.obbSpecs[1].outputFileName)

            val storageRoot = File(dir, "Tessella")
            val (obbs, dataFiles) = PackageInstaller.extractExtras(outer, result, storageRoot)
            assertEquals(2, obbs)
            assertEquals(0, dataFiles)
            val mainObb = File(storageRoot, "android/obb/com.gameloft.android.ANMP.GloftASHM/main.12032.com.gameloft.android.ANMP.GloftASHM.obb")
            val patchObb = File(storageRoot, "android/obb/com.gameloft.android.ANMP.GloftASHM/patch.12723.com.gameloft.android.ANMP.GloftASHM.obb")
            assertEquals(5, mainObb.readBytes().size)
            assertEquals(7, patchObb.readBytes().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun detectsXapkManifestAndExtractsObbAndData() {
        val dir = Files.createTempDirectory("pkg_xapk").toFile()
        try {
            val apkBytes = buildSyntheticApkBytes(abiDirs = listOf("armeabi-v7a"))
            val manifestJson = """
                {
                  "xapk_version": 2,
                  "package_name": "com.example.xapkgame",
                  "expansions": [
                    {
                      "file": "Android/obb/com.example.xapkgame/main.10.com.example.xapkgame.obb",
                      "install_path": "Android/obb/com.example.xapkgame/main.10.com.example.xapkgame.obb"
                    }
                  ]
                }
            """.trimIndent().toByteArray()

            val xapk = writeZip(
                File(dir, "game.xapk"),
                mapOf(
                    "manifest.json" to manifestJson,
                    "com.example.xapkgame.apk" to apkBytes,
                    "Android/obb/com.example.xapkgame/main.10.com.example.xapkgame.obb" to byteArrayOf(9, 8, 7),
                    "Android/data/com.example.xapkgame/files/cfg.ini" to "ok".toByteArray(),
                ),
            )

            val result = PackageInstaller.inspectZip(xapk)
            assertEquals(PackageInstaller.PackageKind.XAPK, result.kind)
            assertEquals("com.example.xapkgame.apk", result.primaryApk?.entryName)
            assertEquals(1, result.obbSpecs.size)
            assertEquals(1, result.dataEntries.size)

            val storageRoot = File(dir, "Tessella")
            val (obbs, dataFiles) = PackageInstaller.extractExtras(xapk, result, storageRoot)
            assertEquals(1, obbs)
            assertEquals(1, dataFiles)
            assertTrue(File(storageRoot, "android/obb/com.example.xapkgame/main.10.com.example.xapkgame.obb").isFile)
            assertTrue(File(storageRoot, "android/data/com.example.xapkgame/files/cfg.ini").isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mergesSplitBundlePreferring32BitAbiAndDroppingSignatures() {
        val dir = Files.createTempDirectory("pkg_splits").toFile()
        try {
            val baseBytes = buildSyntheticApkBytes(
                abiDirs = emptyList(),
                extraEntries = mapOf(
                    "META-INF/CERT.RSA" to byteArrayOf(1, 2, 3),
                    "META-INF/CERT.SF" to byteArrayOf(4, 5, 6),
                    "META-INF/MANIFEST.MF" to byteArrayOf(7, 8, 9),
                ),
            )
            val arm32Split = buildSyntheticApkBytes(abiDirs = listOf("armeabi-v7a"), withDex = false)
            val arm64Split = buildSyntheticApkBytes(abiDirs = listOf("arm64-v8a"), withDex = false)
            val dpiSplit = buildSyntheticApkBytes(
                abiDirs = emptyList(),
                withDex = false,
                extraEntries = mapOf("res/drawable-xhdpi/icon.png" to byteArrayOf(11, 12)),
            )

            val apksFile = writeZip(
                File(dir, "game.apks"),
                mapOf(
                    "splits/base.apk" to baseBytes,
                    "splits/split_config.arm64_v8a.apk" to arm64Split,
                    "splits/split_config.armeabi_v7a.apk" to arm32Split,
                    "splits/split_config.xhdpi.apk" to dpiSplit,
                ),
            )

            val result = PackageInstaller.inspectZip(apksFile)
            assertEquals(PackageInstaller.PackageKind.SPLIT_BUNDLE, result.kind)
            assertEquals("splits/base.apk", result.primaryApk?.entryName)
            assertEquals(2, result.splitApks.size)
            assertTrue(result.splitApks.any { it.entryName == "splits/split_config.armeabi_v7a.apk" })
            assertFalse(result.splitApks.any { it.entryName == "splits/split_config.arm64_v8a.apk" })

            val baseOut = File(dir, "base.apk").apply { writeBytes(baseBytes) }
            val splitOut1 = File(dir, "split_arm32.apk").apply { writeBytes(arm32Split) }
            val splitOut2 = File(dir, "split_dpi.apk").apply { writeBytes(dpiSplit) }
            val merged = File(dir, "merged.apk")
            assertTrue(PackageInstaller.mergeSplits(baseOut, listOf(splitOut1, splitOut2), merged))

            ZipFile(merged).use { z ->
                assertNotNull(z.getEntry("AndroidManifest.xml"))
                assertNotNull(z.getEntry("classes.dex"))
                assertNotNull(z.getEntry("lib/armeabi-v7a/libgame.so"))
                assertNotNull(z.getEntry("res/drawable-xhdpi/icon.png"))
                assertNull(z.getEntry("lib/arm64-v8a/libgame.so"))
                assertNull(z.getEntry("META-INF/CERT.SF"))
                assertNull(z.getEntry("META-INF/MANIFEST.MF"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun zipBundlePrefers32BitApkOver64BitApkAndHandlesGameloftCache() {
        val dir = Files.createTempDirectory("pkg_zipbundle").toFile()
        try {
            val apk32 = buildSyntheticApkBytes(abiDirs = listOf("armeabi-v7a"))
            val apk64 = buildSyntheticApkBytes(abiDirs = listOf("arm64-v8a"), paddingSize = 50_000)

            val bundle = writeZip(
                File(dir, "bundle.zip"),
                mapOf(
                    "MyGame/game-arm64.apk" to apk64,
                    "MyGame/game-armv7.apk" to apk32,
                    "MyGame/Gameloft/Games/GloftBPHP/data/font.bin" to byteArrayOf(1, 2, 3),
                ),
            )

            val result = PackageInstaller.inspectZip(bundle)
            assertEquals(PackageInstaller.PackageKind.ZIP_BUNDLE, result.kind)
            assertEquals("MyGame/game-armv7.apk", result.primaryApk?.entryName)
            assertTrue(result.splitApks.isEmpty())
            assertEquals(1, result.dataEntries.size)

            val storageRoot = File(dir, "Tessella")
            val (obbs, dataFiles) = PackageInstaller.extractExtras(bundle, result, storageRoot)
            assertEquals(0, obbs)
            assertEquals(1, dataFiles)
            assertTrue(File(storageRoot, "gameloft/games/GloftBPHP/data/font.bin").isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun distinguishesAutoLayoutVsManualDataZipAndRejectsTraversal() {
        val dir = Files.createTempDirectory("pkg_data").toFile()
        try {
            val autoZip = writeZip(
                File(dir, "auto.zip"),
                mapOf("Wrapper/Android/data/com.example/files/save.bin" to byteArrayOf(1)),
            )
            val autoResult = PackageInstaller.inspectZip(autoZip)
            assertEquals(PackageInstaller.PackageKind.DATA_ONLY_ZIP, autoResult.kind)
            assertTrue(autoResult.hasAutoDataLayout)

            val manualZip = writeZip(
                File(dir, "manual.zip"),
                mapOf("save.bin" to byteArrayOf(1)),
            )
            val manualResult = PackageInstaller.inspectZip(manualZip)
            assertEquals(PackageInstaller.PackageKind.DATA_ONLY_ZIP, manualResult.kind)
            assertFalse(manualResult.hasAutoDataLayout)

            val evilWrapper = writeZip(
                File(dir, "evil_installer.apk"),
                mapOf(
                    "AndroidManifest.xml" to byteArrayOf(0x03, 0x00, 0x08, 0x00),
                    "assets/app.png" to buildSyntheticApkBytes(abiDirs = listOf("armeabi-v7a"), paddingSize = 40 * 1024),
                    "assets/obb/info.json" to """[{"name":"../../escape.obb","size":4}]""".toByteArray(),
                    "assets/obb/parts/1" to byteArrayOf(1, 2, 3, 4),
                ),
            )
            val evilResult = PackageInstaller.inspectZip(evilWrapper)
            assertTrue(evilResult.obbSpecs.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun preservesResourceSplitsAndSkipsAbiOnlySplits() {
        val dir = Files.createTempDirectory("pkg_res_splits").toFile()
        try {
            val baseInstalled = File(dir, "com.example.game-1.0.apk")
            baseInstalled.writeBytes(buildSyntheticApkBytes(withDex = true))

            val abiSplit = File(dir, "config.armeabi_v7a.apk").apply {
                writeBytes(buildSyntheticApkBytes(abiDirs = listOf("armeabi-v7a"), withDex = false))
            }
            val densitySplit = File(dir, "config.xxhdpi.apk").apply {
                writeBytes(
                    buildSyntheticApkBytes(
                        withDex = false,
                        paddingSize = 256,
                        extraEntries = mapOf("res/mipmap-xxhdpi/ic_launcher.png" to byteArrayOf(1, 2, 3, 4)),
                    ),
                )
            }
            val langSplit = File(dir, "config.pt.apk").apply {
                writeBytes(buildSyntheticApkBytes(withDex = false, paddingSize = 128))
            }

            assertFalse(PackageInstaller.hasResourceTable(abiSplit))
            assertTrue(PackageInstaller.hasResourceTable(densitySplit))
            assertTrue(PackageInstaller.hasResourceTable(langSplit))

            val preserved = PackageInstaller.preserveResourceSplits(
                listOf(abiSplit, densitySplit, langSplit),
                baseInstalled.absolutePath,
            )
            assertEquals(2, preserved)

            val resolved = ApkResources.splitResourcePaths(baseInstalled.absolutePath)
            assertEquals(2, resolved.size)
            assertTrue(resolved.any { it.endsWith("config.xxhdpi.apk") })
            assertTrue(resolved.any { it.endsWith("config.pt.apk") })
            assertTrue(resolved.none { it.contains("armeabi_v7a") })
        } finally {
            dir.deleteRecursively()
        }
    }
}
