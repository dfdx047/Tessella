// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameInspectorTest {
    private val dir = TestDirs.create("inspector")

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun buildApk(): File {
        val so = Programs.mixed().build()
        val apk = File(dir, "game.apk")
        ZipOutputStream(apk.outputStream()).use { z ->
            fun put(path: String, data: ByteArray, stored: Boolean = false) {
                val e = ZipEntry(path)
                if (stored) {
                    e.method = ZipEntry.STORED
                    e.size = data.size.toLong()
                    e.compressedSize = data.size.toLong()
                    e.crc = java.util.zip.CRC32().also { it.update(data) }.value
                }
                z.putNextEntry(e)
                z.write(data)
                z.closeEntry()
            }
            put("AndroidManifest.xml", ByteArray(10))
            put("classes.dex", ByteArray(20))
            put("res/drawable/icon.png", ByteArray(5))
            put("lib/armeabi-v7a/libgame.so", so, stored = true)
            put("lib/armeabi/libgame.so", so)                     // duplicata: ignorada
            put("lib/armeabi/libold.so", "not an elf".toByteArray()) // lixo: aviso
            put("lib/arm64-v8a/libgame.so", ByteArray(64))        // 64 bits: fora da análise
            put("assets/plugins/x86/libhelper.so", ByteArray(64)) // outra ABI em assets: ignorada
            put("assets/textures/a.png", ByteArray(100))
            put("assets/shaders/b.frag", ByteArray(10))
            put("assets/audio/c.ogg", ByteArray(30))
            put("assets/video/d.mp4", ByteArray(40))
            put("assets/fonts/e.ttf", ByteArray(50))
            put("assets/scripts/f.lua", ByteArray(60))
            put("assets/data/g.json", ByteArray(70))
        }
        return apk
    }

    @Test
    fun inspectsSyntheticApkEndToEnd() {
        val apk = buildApk()
        val obb = File(dir, "main.7.com.example.game.obb")
        ZipOutputStream(obb.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("Paks/game.pak")); z.write(ByteArray(11)); z.closeEntry()
        }
        val rawObb = File(dir, "patch.7.com.example.game.obb").also { it.writeBytes(ByteArray(9)) }
        val cache = File(dir, "cache").also { it.mkdirs() }
        val out = File(dir, "out/${GameInspector.FILE_NAME}")

        val inspector = GameInspector(cache) { Instant.parse("2026-12-10T12:34:56.789Z") }
        val r = inspector.inspect(apk, listOf(obb, rawObb), "com.example.game", "1.2.3", 7, "aot", out)

        assertTrue(out.isFile)
        assertEquals(out, r.output)
        assertEquals(1, r.libraryCount)
        assertEquals("cocos2d", r.engine) // via classe JNI org.cocos2dx
        val entries = r.codeEntries.getValue("libgame.so")
        val direct = ElfFunctionIndex.entries(Programs.parse(Programs.mixed().build()))
        assertArrayEquals(direct, entries)
        assertTrue(entries.contains(0x1201))
        assertArrayEquals(intArrayOf(Programs.UNKNOWN.toInt()), r.unknownModeEntries.getValue("libgame.so"))
        assertTrue(r.warnings.any { it.contains("libold.so") })
        assertTrue(r.timingsMs.containsKey("total"))
        assertTrue(r.timingsMs.containsKey("lib:lib/armeabi-v7a/libgame.so"))

        // nada de temporário sobrando
        assertEquals(emptyList<String>(), cache.list()!!.toList())
        assertEquals(listOf(GameInspector.FILE_NAME), out.parentFile.list()!!.toList())

        @Suppress("UNCHECKED_CAST")
        val m = MiniJson(out.readText()).parse() as Map<String, Any?>
        assertEquals("tessella-map/1", m["schema"])
        assertEquals("2026-12-10T12:34:56Z", m["generatedAt"])
        assertEquals("com.example.game", m["package"])
        assertEquals("1.2.3", m["versionName"])
        assertEquals(7L, m["versionCode"])
        assertEquals("aot", m["executionMode"])
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(apk.readBytes())
            .joinToString("") { "%02x".format(it) }
        assertEquals(sha, m["apkSha256"])

        @Suppress("UNCHECKED_CAST")
        val assets = m["assets"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val cats = ((assets["apk"] as Map<String, Any?>)["categories"]) as Map<String, Map<String, Any?>>
        for (c in listOf("textures", "shaders", "audio", "video", "fonts", "scripts", "data")) {
            assertEquals("categoria $c", 1L, cats.getValue(c)["count"])
        }
        assertEquals(5L, cats.getValue("nativeLibs")["count"])
        @Suppress("UNCHECKED_CAST")
        val obbs = assets["obbs"] as List<Map<String, Any?>>
        assertEquals(listOf(true, false), obbs.map { it["isZip"] })
        @Suppress("UNCHECKED_CAST")
        val nl = assets["nativeLibs"] as Map<String, Any?>
        assertTrue(nl.keys.containsAll(listOf("armeabi-v7a", "armeabi", "arm64-v8a", "x86")))

        @Suppress("UNCHECKED_CAST")
        val lib = (m["libraries"] as List<Map<String, Any?>>).single()
        assertEquals("libgame.so", lib["name"])
        assertEquals("armeabi-v7a", lib["abi"])
        assertEquals(Programs.mixed().build().size.toLong(), lib["size"])
        assertEquals("libgame.so", lib["soname"])
        assertEquals("3.x", lib["glesVersion"])
        @Suppress("UNCHECKED_CAST")
        val ci = lib["codeIndex"] as Map<String, Any?>
        assertEquals(entries.size.toLong(), ci["entries"])
        assertEquals(1L, ci["unknown"])
        assertEquals(false, ci["capped"])
        @Suppress("UNCHECKED_CAST")
        val graphics = lib["graphics"] as Map<String, Any?>
        assertEquals(true, graphics["resolutionOverridePoint"])
    }

    @Test
    fun rewritingReplacesFileAtomicallyAndDefaultCacheIsCleaned() {
        val apk = buildApk()
        val out = File(dir, "o/${GameInspector.FILE_NAME}")
        out.parentFile.mkdirs()
        out.writeText("old")
        val r = GameInspector().inspect(apk, emptyList(), "p", "v", 1, "interp", out,
            GameInspector.Limits(includeBranchTargets = false))
        assertTrue(out.readText().startsWith("{"))
        assertFalse(File(out.parentFile, ".tessella-inspect").exists())
        assertEquals(listOf(GameInspector.FILE_NAME), out.parentFile.list()!!.toList())
        assertEquals(5, r.codeEntries.getValue("libgame.so").size)
    }

    @Test
    fun brokenApkStillWritesValidJson() {
        val apk = File(dir, "broken.apk").also { it.writeText("garbage") }
        val out = File(dir, "b/${GameInspector.FILE_NAME}")
        val r = GameInspector(File(dir, "c")).inspect(apk, emptyList(), "p", "v", 1, "interp", out)
        assertEquals(0, r.libraryCount)
        assertTrue(r.warnings.isNotEmpty())
        @Suppress("UNCHECKED_CAST")
        val m = MiniJson(out.readText()).parse() as Map<String, Any?>
        assertTrue((m["warnings"] as List<*>).isNotEmpty())
        assertEquals(emptyList<Any>(), m["libraries"])
    }
}
