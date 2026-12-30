// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GameMapJsonTest {

    @Test
    fun escapesPerRfc8259() {
        assertEquals("\"plain\"", JsonWriter.quote("plain"))
        assertEquals("\"a\\\"b\\\\c\"", JsonWriter.quote("a\"b\\c"))
        assertEquals("\"\\n\\r\\t\\b\\f\"", JsonWriter.quote("\n\r\t\b\u000C"))
        assertEquals("\"\\u0001\\u001f\\u007f\"", JsonWriter.quote("\u0001\u001F\u007F"))
        assertEquals("\"\\u2028\\u2029\"", JsonWriter.quote("\u2028\u2029"))
        assertEquals("\"/ é ü\"", JsonWriter.quote("/ é ü"))
        assertEquals("\"\\ud83d\\ude00\"", JsonWriter.quote("\uD83D\uDE00"))
        assertEquals("\"\\ud800x\"", JsonWriter.quote("\uD800x")) // surrogate isolado
    }

    @Test
    fun nastyStringsSurviveStrictParser() {
        val nasty = listOf("\"", "\\", "\u0000", "line\nbreak", "\u001b[31m", "tab\t", "\uD800", "ok")
        val sb = StringBuilder()
        val w = JsonWriter(sb)
        w.beginObject().stringArray("v", nasty).name("empty").beginArray().endArray()
            .name("obj").beginObject().endObject().field("n", -5L).field("b", false).name("z").nullValue().endObject()
        @Suppress("UNCHECKED_CAST")
        val m = MiniJson(sb.toString()).parse() as Map<String, Any?>
        assertEquals(nasty, m["v"])
        assertEquals(emptyList<Any>(), m["empty"])
        assertEquals(emptyMap<String, Any>(), m["obj"])
        assertEquals(-5L, m["n"])
        assertEquals(false, m["b"])
        assertTrue(m.containsKey("z") && m["z"] == null)
    }

    @Test(expected = IllegalStateException::class)
    fun writerRejectsValueWithoutNameInObject() {
        JsonWriter(StringBuilder()).beginObject().value("x")
    }

    @Test
    fun gameMapHasSchemaAndAllTopLevelKeys() {
        val elf = Programs.parse(Programs.mixed().build())
        val lib = LibraryAnalyzer.analyze(elf, "libgame.so", "lib/armeabi-v7a/libgame.so", "armeabi-v7a", 10, "00", GameInspector.Limits()).report
        val map = GameMap(
            generatedAt = "2026-12-10T00:00:00Z",
            packageName = "com.ex\"ample",
            versionName = "1.0\n",
            versionCode = 42,
            apkSha256 = "ff",
            executionMode = "aot",
            engine = EngineInfo("unknown", emptyList()),
            assets = AssetReport(AssetContainer("a.apk", 1, true, 0, 0, emptyMap()), emptyList(), emptyMap()),
            libraries = listOf(lib),
            warnings = listOf("w1"),
        )
        @Suppress("UNCHECKED_CAST")
        val m = MiniJson(GameMapJson.toString(map)).parse() as Map<String, Any?>
        assertEquals(
            listOf("schema", "generatedAt", "package", "versionName", "versionCode", "apkSha256", "executionMode",
                "engine", "assets", "libraries", "warnings"),
            m.keys.toList(),
        )
        assertEquals("tessella-map/1", m["schema"])
        assertEquals("com.ex\"ample", m["package"])
        assertEquals("1.0\n", m["versionName"])
        assertEquals(42L, m["versionCode"])
        @Suppress("UNCHECKED_CAST")
        val l = (m["libraries"] as List<Map<String, Any?>>).single()
        for (k in listOf("name", "abi", "size", "sha256", "soname", "needed", "glesVersion", "graphics", "input",
            "assets", "audio", "jni", "functions", "strings", "codeIndex")) {
            assertTrue("faltou $k", l.containsKey(k))
        }
        @Suppress("UNCHECKED_CAST")
        val ci = l["codeIndex"] as Map<String, Any?>
        for (k in listOf("entries", "thumb", "arm", "unknown", "capped")) assertTrue(ci.containsKey(k))
        @Suppress("UNCHECKED_CAST")
        val fn = (l["functions"] as List<Map<String, Any?>>).first { it["name"] == "thumb_fn" }
        assertEquals("0x1201", fn["vaddr"])
        assertEquals("thumb", fn["mode"])
    }
}
