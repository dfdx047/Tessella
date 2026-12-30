// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for Block 3 Last Run Report serialization, parsing, fault
 * formatting, and disk persistence.
 */
class LastRunReportTest {

    @Test
    fun roundTripsCompleteSessionReportWithThreadsAndCounters() {
        val original = LastRunReport(
            schemaVersion = 1,
            timestampMs = 1797450000000L,
            packageName = "com.crescentmoongames.neonshadow",
            exitReason = LastRunReport.EXIT_CLEAN,
            lastPc = "0x40123450",
            lastModule = "libunity.so",
            lastModuleOffset = "0x123450",
            executionMode = "hybrid_auto",
            durationMs = 62_500L,
            swapCount = 3750L,
            avgFps = 60.0,
            glesErrors = 2L,
            swDecodedFormats = listOf("ETC1", "PVRTC1"),
            swDecodedUploads = 184L,
            threads = listOf(
                LastRunReport.ThreadSnapshot(
                    tid = 1042,
                    name = "UnityMain",
                    pc = "0x40123450",
                    location = "libunity.so+0x123450",
                    hleCall = "eglSwapBuffers",
                    hleMillis = 4L,
                    syscall = 240,
                    blocked = false,
                    busy = true,
                ),
                LastRunReport.ThreadSnapshot(
                    tid = 1043,
                    name = "__MONO__",
                    pc = "0x42001000",
                    location = "libmono.so+0x1000",
                    hleCall = "futex",
                    hleMillis = 120L,
                    syscall = 240,
                    blocked = true,
                    busy = false,
                ),
            ),
        )

        val dir = Files.createTempDirectory(File("build").apply { mkdirs() }.toPath(), "lastrun").toFile()
        try {
            assertTrue(LastRunReport.save(dir, original))
            val loaded = LastRunReport.load(dir)
            assertNotNull(loaded)
            loaded!!
            assertFalse(loaded.isFault)
            assertEquals("com.crescentmoongames.neonshadow", loaded.packageName)
            assertEquals("hybrid_auto", loaded.executionMode)
            assertEquals(3750L, loaded.swapCount)
            assertEquals(60.0, loaded.avgFps, 0.05)
            assertEquals(2L, loaded.glesErrors)
            assertEquals(listOf("ETC1", "PVRTC1"), loaded.swDecodedFormats)
            assertEquals(184L, loaded.swDecodedUploads)
            assertEquals(2, loaded.threads.size)
            assertEquals("UnityMain", loaded.threads[0].name)
            assertEquals("eglSwapBuffers", loaded.threads[0].hleCall)
            assertTrue(loaded.threads[1].blocked)
            assertEquals("libunity.so+0x123450 (0x40123450)", loaded.faultLocationLabel())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun parsesSignalHandlerMinimalJsonAndFormatsFaultSafely() {
        val signalJson = """
            {"schemaVersion":1,"timestampMs":1797450100000,"packageName":"com.ea.deadspace",
             "exitReason":"signal","signalName":"SIGSEGV","signalNumber":11,"signalCode":1,
             "faultAddress":"0xdead0010","lastPc":"0x41234568","lastModule":"libdeadspace.so",
             "lastModuleOffset":"0x34568","executionMode":"dynamic_jit","durationMs":15000,
             "swapCount":450,"avgFps":30.0,"glesErrors":0,"swDecodedFormats":["S3TC"],
             "swDecodedUploads":48,"threads":[]}
        """.trimIndent()
        val parsed = LastRunReport.parse(signalJson)
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.isFault)
        assertEquals("SIGSEGV (code=1) @ 0xdead0010", parsed.faultDetailLabel())
        assertEquals("libdeadspace.so+0x34568 (0x41234568)", parsed.faultLocationLabel())
        assertEquals(listOf("S3TC"), parsed.swDecodedFormats)
    }

    @Test
    fun escapesControlCharactersInJavaExceptionAndRejectsMalformedJson() {
        val ex = RuntimeException("bad \"quote\"\nline2\\slash\t\u0007bell")
        val formatted = LastRunReport.formatThrowableSafe("main", ex, maxChars = 400)
        val report = LastRunReport(
            packageName = "com.example.crash",
            exitReason = LastRunReport.EXIT_JAVA_EXCEPTION,
            javaException = formatted,
        )
        val json = LastRunReport.prettyJson(report)
        val reparsed = LastRunReport.parse(json)
        assertNotNull(reparsed)
        assertTrue(reparsed!!.isFault)
        assertTrue(reparsed.javaException.contains("[main]"))
        assertTrue(reparsed.faultDetailLabel().contains("RuntimeException"))

        assertNull(LastRunReport.parse(""))
        assertNull(LastRunReport.parse("{broken"))
        assertNull(LastRunReport.parse("[]"))
    }
}
