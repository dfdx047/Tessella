// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkScannerTest {
    private val dir = TestDirs.create("scanner")

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun classifiesByExtensionAndPath() {
        val c = AssetCategories
        assertEquals(c.TEXTURES, c.classify("assets/tex/hero.PNG"))
        assertEquals(c.TEXTURES, c.classify("assets/a.astc"))
        assertEquals(c.TEXTURES, c.classify("assets/a.ktx2"))
        assertEquals(c.TEXTURES, c.classify("assets/a.etc1"))
        assertEquals(c.SHADERS, c.classify("assets/sh/basic.fsh"))
        assertEquals(c.SHADERS, c.classify("assets/sh/x.spv"))
        assertEquals(c.AUDIO, c.classify("assets/snd/m.ogg"))
        assertEquals(c.AUDIO, c.classify("assets/snd/m.fsb"))
        assertEquals(c.VIDEO, c.classify("assets/v/intro.usm"))
        assertEquals(c.FONTS, c.classify("assets/f/a.otf"))
        assertEquals(c.SCRIPTS, c.classify("assets/src/main.lua"))
        assertEquals(c.DATA, c.classify("assets/bin/Data/data.unity3d"))
        assertEquals(c.DATA, c.classify("assets/bin/Data/level0"))
        assertEquals(c.DATA, c.classify("assets/bin/Data/sharedassets0.assets.resS"))
        assertEquals(c.NATIVE_LIBS, c.classify("lib/armeabi-v7a/libunity.so"))
        assertEquals(c.DEX, c.classify("classes2.dex"))
        assertEquals(c.ANDROID_RES, c.classify("res/drawable/icon.png"))
        assertEquals(c.ANDROID_RES, c.classify("AndroidManifest.xml"))
        assertEquals(c.OTHER, c.classify("META-INF/CERT.RSA"))
        assertEquals(c.OTHER, c.classify("assets/README"))
        assertEquals("", c.extensionOf("assets/.hidden"))
        assertEquals("gz", c.extensionOf("a/b.tar.gz"))
    }

    @Test
    fun abiFromPath() {
        assertEquals("armeabi-v7a", ApkScanner.abiOf("lib/armeabi-v7a/libx.so"))
        assertEquals("armeabi", ApkScanner.abiOf("assets/libs/armeabi/liby.so"))
        assertEquals("unknown", ApkScanner.abiOf("assets/plugins/libz.so"))
    }

    @Test
    fun scansApkCountsBytesAndBoundsPaths() {
        val apk = zip(
            "unity.apk",
            "lib/armeabi-v7a/libunity.so" to 10,
            "lib/armeabi-v7a/libil2cpp.so" to 20,
            "lib/armeabi-v7a/libmain.so" to 5,
            "lib/arm64-v8a/libunity.so" to 7,
            "assets/bin/Data/Managed/Metadata/global-metadata.dat" to 3,
            "assets/bin/Data/data.unity3d" to 100,
            "assets/a.png" to 1, "assets/b.png" to 2, "assets/c.png" to 3,
            "assets/x.ogg" to 4,
            "classes.dex" to 9,
        )
        val r = ApkScanner(maxPathsPerCategory = 2).scan(apk, emptyList())
        val cats = r.apk.categories
        assertEquals(3, cats.getValue("textures").count)
        assertEquals(6L, cats.getValue("textures").bytes)
        assertEquals(2, cats.getValue("textures").paths.size)
        assertTrue(cats.getValue("textures").pathsTruncated)
        assertEquals(1, cats.getValue("audio").count)
        assertEquals(4, cats.getValue("nativeLibs").count)
        assertEquals(11, r.apk.entryCount)
        assertEquals(setOf("armeabi-v7a", "arm64-v8a"), r.nativeLibs.keys)
        assertEquals(3, r.nativeLibs.getValue("armeabi-v7a").size)
        val engine = r.engine.result()
        assertEquals("unity", engine.primary)
        assertEquals("il2cpp", engine.details["unity.scriptingBackend"])
    }

    @Test
    fun detectsOtherEngines() {
        fun primary(vararg names: String): String {
            val apk = zip("e${System.nanoTime()}.apk", *names.map { it to 1 }.toTypedArray())
            return ApkScanner().scan(apk, emptyList()).engine.result().primary
        }
        assertEquals("unreal", primary("lib/armeabi-v7a/libUE4.so"))
        assertEquals("cocos2d", primary("lib/armeabi/libcocos2dcpp.so", "assets/ui/main.csb"))
        assertEquals("libgdx", primary("lib/armeabi-v7a/libgdx.so"))
        assertEquals("godot", primary("lib/armeabi-v7a/libgodot_android.so"))
        assertEquals("marmalade", primary("lib/armeabi/libs3e_android.so", "assets/app.icf"))
        assertEquals("unknown", primary("lib/armeabi-v7a/libfoo.so"))
        val d = EngineDetector()
        d.fromJniClass("com.epicgames.ue4.GameActivity")
        assertEquals("unreal", d.result().primary)
    }

    @Test
    fun scansObbZipAndNonZip() {
        val obbZip = zip("main.1.com.example.obb", "assets/bin/Data/level1" to 50, "Paks/x.pak" to 70)
        val raw = File(dir, "patch.1.com.example.obb").also { it.writeBytes(ByteArray(33) { 7 }) }
        val apk = zip("a.apk", "assets/a.json" to 1)
        val r = ApkScanner().scan(apk, listOf(obbZip, raw))
        assertEquals(2, r.obbs.size)
        assertTrue(r.obbs[0].isZip)
        assertEquals(2, r.obbs[0].entryCount)
        assertEquals(120L, r.obbs[0].categories.getValue("data").bytes)
        assertFalse(r.obbs[1].isZip)
        assertEquals(33L, r.obbs[1].size)
        assertTrue(r.nativeLibs.isEmpty())
    }

    @Test
    fun unreadableApkGivesWarningNotException() {
        val bad = File(dir, "bad.apk").also { it.writeText("nope") }
        val r = ApkScanner().scan(bad, emptyList())
        assertFalse(r.apk.isZip)
        assertTrue(r.warnings.isNotEmpty())
    }

    private fun zip(name: String, vararg entries: Pair<String, Int>): File {
        val f = File(dir, name)
        ZipOutputStream(f.outputStream()).use { z ->
            for ((p, n) in entries) {
                z.putNextEntry(ZipEntry(p))
                z.write(ByteArray(n))
                z.closeEntry()
            }
        }
        return f
    }
}
