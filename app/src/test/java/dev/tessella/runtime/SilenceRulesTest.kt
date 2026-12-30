// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for Block 5 declarative per-package JSON SDK silencer
 * (`Silence`), covering parsing, schema validation, precedence, and safe failure.
 */
class SilenceRulesTest {

    @Test
    fun parsesDeclarativeJsonRulesAndDeduplicatesEntries() {
        val json = """
            {
              "schema": "tessella-silence/1",
              "enabled": true,
              "libraries": ["libadsdk.so", "libtelemetry", "libadsdk.so", "  "],
              "methods": ["Java_com_ads_Sdk_init"],
              "classes": ["com.ads.BannerLoader"],
              "flags": [
                {"class": "com.example.Guard", "field": "verified", "value": "true"},
                "com.example.Other#ready=1",
                {"class": "", "field": "bad", "value": "true"}
              ]
            }
        """.trimIndent()

        val validation = Silence.validate(json)
        assertTrue(validation.valid)
        assertTrue(validation.isJson)
        assertEquals(6, validation.ruleCount)

        val plan = Silence.parse(json)
        assertNotNull(plan)
        plan!!
        assertEquals(
            listOf("libadsdk.so", "libtelemetry", "Java_com_ads_Sdk_init", "com.ads.BannerLoader"),
            plan.silenced.lines(),
        )
        assertEquals(
            listOf("com.example.Guard#verified=true", "com.example.Other#ready=1"),
            plan.holds,
        )
        assertEquals(listOf("com.ads.BannerLoader"), plan.classes)
    }

    @Test
    fun jsonPrecedenceOverridesLegacyFileAndShippedDefaults() {
        val root = Files.createTempDirectory(File("build").apply { mkdirs() }.toPath(), "silence").toFile()
        val pkg = "com.crisisfire.cmge.classichug" // has a shipped default
        try {
            // 1. Default applies when no user file exists
            assertEquals(Silence.State.DEFAULT, Silence.state(pkg, root))
            assertNotNull(Silence.plan(pkg, root))

            // 2. Legacy text file overrides shipped default
            Silence.save(pkg, "liblegacy.so\n", root)
            assertEquals(Silence.State.EDITED, Silence.state(pkg, root))
            assertEquals("liblegacy.so", Silence.plan(pkg, root)?.silenced)

            // 3. JSON file takes precedence over legacy file and shipped default
            val jsonDoc = Silence.toJson(
                Silence.RulesDocument(
                    enabled = true,
                    libraries = listOf("libjson_only.so"),
                    methods = listOf("Java_com_sdk_Check_run"),
                ),
            )
            Silence.save(pkg, jsonDoc, root)
            assertTrue(Silence.jsonFile(pkg, root).isFile)
            assertFalse(Silence.file(pkg, root).isFile)
            assertEquals(Silence.State.EDITED, Silence.state(pkg, root))
            assertEquals(
                listOf("libjson_only.so", "Java_com_sdk_Check_run"),
                Silence.plan(pkg, root)?.silenced?.lines(),
            )

            // 4. JSON with enabled=false explicitly disables silencing even for a default package
            Silence.save(pkg, """{"schema":"tessella-silence/1","enabled":false,"libraries":["libstub"]}""", root)
            assertEquals(Silence.State.OFF, Silence.state(pkg, root))
            assertNull(Silence.plan(pkg, root))

            // 5. Reset removes overrides and restores shipped default
            Silence.reset(pkg, root)
            assertEquals(Silence.State.DEFAULT, Silence.state(pkg, root))
            assertNotNull(Silence.plan(pkg, root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsMalformedOrForeignSchemaJsonSafely() {
        val badSyntax = """{"schema":"tessella-silence/1", "libraries": ["""
        assertFalse(Silence.validate(badSyntax).valid)
        assertNull(Silence.parse(badSyntax))

        val wrongSchema = """{"schema":"other-tool/9","libraries":["libfoo.so"]}"""
        assertFalse(Silence.validate(wrongSchema).valid)
        assertNull(Silence.parse(wrongSchema))

        val template = Silence.templateJson()
        assertTrue(Silence.validate(template).valid)
        assertNotNull(Silence.parse(template))
    }
}
