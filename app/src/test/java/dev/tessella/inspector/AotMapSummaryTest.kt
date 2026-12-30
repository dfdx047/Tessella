// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract tests for structured AOT map summarization, JNI/GLES/Input/Timer classification,
 * JSON serialization/parsing, and graceful fallback on missing or partial inputs.
 */
class AotMapSummaryTest {

    @Test
    fun fromGameMapCategorizesJniRenderInputAndTimers() {
        val map = syntheticMap()
        val summary = AotMapSummary.fromGameMap(map)

        assertEquals("com.gameloft.sandstorm", summary.packageName)
        assertEquals("marmalade", summary.engine)
        assertEquals(1, summary.totalLibraries)
        assertEquals(1420, summary.totalFunctions)
        assertEquals(8900, summary.totalCodeBlocks)
        assertEquals(1, summary.warningsCount)

        val lib = summary.libraries.single()
        assertEquals("libSandstorm.so", lib.name)
        assertEquals("armeabi-v7a", lib.abi)
        assertTrue(lib.jni.jniOnLoad)
        assertFalse(lib.jni.likelyRegisterNatives)
        assertEquals(2, lib.jni.exportCount)
        assertEquals(
            listOf("com.gameloft.Sandstorm.nativeInit", "com.gameloft.Sandstorm.nativeRender"),
            lib.jni.sampleExports,
        )

        assertEquals("1.1", lib.render.glesVersion)
        assertTrue(lib.render.eglSwapBuffers)
        assertTrue(lib.render.resolutionOverridePoint)
        assertTrue(lib.render.swapInterval)
        assertEquals(listOf("glDrawArrays", "glDrawElements"), lib.render.drawCalls)

        assertTrue(lib.inputSystem.gamepadAware)
        assertEquals(listOf("AInputQueue_getEvent"), lib.inputSystem.inputQueueCalls)
        assertEquals(listOf("AMotionEvent_getX", "AMotionEvent_getAxisValue"), lib.inputSystem.motionEventCalls)
        assertEquals(listOf("AKeyEvent_getKeyCode"), lib.inputSystem.keyEventCalls)
        assertEquals(
            listOf("clock_gettime", "nanosleep", "AChoreographer_postFrameCallback"),
            lib.inputSystem.timerCalls,
        )
    }

    @Test
    fun compactJsonRoundTripsAndParseFullMapMatchesFromGameMap() {
        val map = syntheticMap()
        val expected = AotMapSummary.fromGameMap(map)

        val compactJson = expected.toCompactJson()
        val parsedCompact = AotMapReader.parseSummaryJson(compactJson)
        assertEquals(expected, parsedCompact)

        val rawFullJson = GameMapJson.toString(map)
        val parsedFull = AotMapReader.parseFullMapJson(rawFullJson)
        assertEquals(expected, parsedFull)
    }

    @Test
    fun loadAndParseFallbackCleanlyWhenMissingCorruptOrPartial() {
        val dir = File("build/tmp/aot-summary-tests").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            assertNull(AotMapReader.loadFromCacheDir(dir))
            assertNull(AotMapReader.parseSummaryJson("{broken json"))
            assertNull(AotMapReader.parseSummaryJson("[]"))
            assertNull(AotMapReader.parseFullMapJson("not json at all"))

            // Partial summary JSON with minimal library entry loads safely with sane defaults
            val partial = """
                {
                  "package": "com.example.partial",
                  "libraries": [
                    { "name": "libMinimal.so" },
                    { "abi": "armeabi-v7a" }
                  ]
                }
            """.trimIndent()
            val parsedPartial = AotMapReader.parseSummaryJson(partial)
            assertNotNull(parsedPartial)
            assertEquals("com.example.partial", parsedPartial!!.packageName)
            assertEquals(1, parsedPartial.libraries.size)
            val onlyLib = parsedPartial.libraries.single()
            assertEquals("libMinimal.so", onlyLib.name)
            assertFalse(onlyLib.jni.jniOnLoad)
            assertFalse(onlyLib.render.eglSwapBuffers)
            assertTrue(onlyLib.render.drawCalls.isEmpty())

            // Corrupt summary file falls back cleanly to raw tessella_map.json if present
            File(dir, AotMapReader.SUMMARY_FILE_NAME).writeText("{corrupt")
            File(dir, GameInspector.FILE_NAME).writeText(GameMapJson.toString(syntheticMap()))
            val recovered = AotMapReader.loadFromCacheDir(dir)
            assertEquals(AotMapSummary.fromGameMap(syntheticMap()), recovered)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun syntheticMap(): GameMap {
        val emptyCat = AssetContainer("game.apk", 1024L, true, 10, 2048L, emptyMap())
        val lib = LibraryReport(
            name = "libSandstorm.so",
            path = "lib/armeabi-v7a/libSandstorm.so",
            abi = "armeabi-v7a",
            size = 4_500_000L,
            sha256 = "abc123",
            soname = "libSandstorm.so",
            needed = listOf("libGLESv1_CM.so", "libEGL.so"),
            glesVersion = "1.1",
            glesEvidence = listOf("glDrawElements"),
            importCount = 120,
            exportCount = 15,
            graphics = GraphicsInfo(
                egl = listOf("eglInitialize", "eglSwapBuffers", "eglSwapInterval"),
                gles = listOf("glBindTexture", "glDrawArrays", "glDrawElements", "glClear"),
                vulkan = emptyList(),
                nativeWindow = listOf("ANativeWindow_setBuffersGeometry"),
                configuration = emptyList(),
                resolutionOverridePoint = true,
                queriesSurfaceSize = true,
                readsPixels = false,
                compressedTextures = true,
                compilesShaders = false,
                dynamicGlLoading = false,
                framePacing = FramePacing(
                    swapInterval = true,
                    sleeps = listOf("nanosleep"),
                    clocks = listOf("clock_gettime"),
                    choreographer = listOf("AChoreographer_postFrameCallback"),
                ),
            ),
            input = InputInfo(
                inputQueue = listOf("AInputQueue_getEvent"),
                inputEvent = listOf("AInputEvent_getType"),
                motionEvent = listOf("AMotionEvent_getX", "AMotionEvent_getAxisValue"),
                keyEvent = listOf("AKeyEvent_getKeyCode"),
                gamepadAware = true,
                jniInputExports = emptyList(),
            ),
            files = FileAccessInfo(emptyList(), emptyList()),
            audio = AudioInfo(listOf("slCreateEngine"), emptyList(), emptyList(), emptyList()),
            jni = JniInfo(
                jniOnLoad = true,
                jniOnUnload = false,
                nativeActivityOnCreate = false,
                androidMain = false,
                exportCount = 2,
                exports = listOf(
                    JniExport("Java_com_gameloft_Sandstorm_nativeInit", "com.gameloft.Sandstorm", "nativeInit", null),
                    JniExport("Java_com_gameloft_Sandstorm_nativeRender", "com.gameloft.Sandstorm", "nativeRender", null),
                ),
                likelyRegisterNatives = false,
            ),
            functionCount = 1420,
            functionsTruncated = false,
            functions = emptyList(),
            strings = StringsInfo(0L, 0, false, "none", emptyList(), emptyList(), emptyList(), emptyList()),
            codeIndex = CodeIndexInfo(
                entries = 8900,
                thumb = 6200,
                arm = 2700,
                unknown = 0,
                capped = false,
                fromSymbols = 1400,
                fromExidx = 3000,
                fromInit = 10,
                branchTargets = 4490,
                exidxResolvedByBranch = 0,
                exidxResolvedByHeuristic = 0,
                modeConflicts = 0,
                regionsDecoded = 1,
                decodedBytes = 1024L,
            ),
            warnings = emptyList(),
        )
        return GameMap(
            generatedAt = "2026-12-13T15:55:00Z",
            packageName = "com.gameloft.sandstorm",
            versionName = "3.4.2",
            versionCode = 342L,
            apkSha256 = "deadbeef",
            executionMode = "STATIC_RECOMP_FULL",
            engine = EngineInfo("marmalade", emptyList()),
            assets = AssetReport(emptyCat, emptyList(), emptyMap()),
            libraries = listOf(lib),
            warnings = listOf("minor warning"),
        )
    }
}
