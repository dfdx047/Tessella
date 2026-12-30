// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import dev.tessella.mods.MiniJson
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.StringWriter
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class AotJniSummary(
    val jniOnLoad: Boolean = false,
    val nativeActivityOnCreate: Boolean = false,
    val likelyRegisterNatives: Boolean = false,
    val exportCount: Int = 0,
    val sampleExports: List<String> = emptyList(),
)

data class AotRenderSummary(
    val glesVersion: String = "unknown",
    val eglSwapBuffers: Boolean = false,
    val drawCalls: List<String> = emptyList(),
    val eglCalls: List<String> = emptyList(),
    val resolutionOverridePoint: Boolean = false,
    val swapInterval: Boolean = false,
)

data class AotInputSystemSummary(
    val inputQueueCalls: List<String> = emptyList(),
    val motionEventCalls: List<String> = emptyList(),
    val keyEventCalls: List<String> = emptyList(),
    val gamepadAware: Boolean = false,
    val timerCalls: List<String> = emptyList(),
)

data class AotLibrarySummary(
    val name: String,
    val abi: String = "unknown",
    val sizeBytes: Long = 0L,
    val functionCount: Int = 0,
    val codeBlockCount: Int = 0,
    val thumbBlocks: Int = 0,
    val armBlocks: Int = 0,
    val jni: AotJniSummary = AotJniSummary(),
    val render: AotRenderSummary = AotRenderSummary(),
    val inputSystem: AotInputSystemSummary = AotInputSystemSummary(),
)

data class AotMapSummary(
    val schema: String = AotMapReader.SCHEMA,
    val generatedAt: String = "",
    val packageName: String = "",
    val executionMode: String = "",
    val engine: String = "unknown",
    val totalLibraries: Int = 0,
    val totalFunctions: Int = 0,
    val totalCodeBlocks: Int = 0,
    val warningsCount: Int = 0,
    val libraries: List<AotLibrarySummary> = emptyList(),
) {
    fun toCompactJson(): String = AotMapReader.toCompactJson(this)

    companion object {
        private const val MAX_SAMPLE_EXPORTS = 12
        private const val MAX_SAMPLE_CALLS = 16

        fun fromGameMap(map: GameMap): AotMapSummary {
            val libs = map.libraries.map { lib ->
                val egl = lib.graphics.egl
                val gles = lib.graphics.gles
                val drawCalls = gles.filter { it.startsWith("glDraw") }.distinct().take(MAX_SAMPLE_CALLS)
                val eglCalls = egl.distinct().take(MAX_SAMPLE_CALLS)
                val timers = (
                    lib.graphics.framePacing.clocks +
                        lib.graphics.framePacing.sleeps +
                        lib.graphics.framePacing.choreographer
                    ).distinct().take(MAX_SAMPLE_CALLS)

                AotLibrarySummary(
                    name = lib.name,
                    abi = lib.abi,
                    sizeBytes = lib.size,
                    functionCount = lib.functionCount,
                    codeBlockCount = lib.codeIndex.entries,
                    thumbBlocks = lib.codeIndex.thumb,
                    armBlocks = lib.codeIndex.arm,
                    jni = AotJniSummary(
                        jniOnLoad = lib.jni.jniOnLoad,
                        nativeActivityOnCreate = lib.jni.nativeActivityOnCreate,
                        likelyRegisterNatives = lib.jni.likelyRegisterNatives,
                        exportCount = lib.jni.exportCount,
                        sampleExports = lib.jni.exports
                            .take(MAX_SAMPLE_EXPORTS)
                            .map { "${it.className}.${it.method}" },
                    ),
                    render = AotRenderSummary(
                        glesVersion = lib.glesVersion,
                        eglSwapBuffers = egl.any { it.contains("eglSwapBuffers") },
                        drawCalls = drawCalls,
                        eglCalls = eglCalls,
                        resolutionOverridePoint = lib.graphics.resolutionOverridePoint,
                        swapInterval = lib.graphics.framePacing.swapInterval,
                    ),
                    inputSystem = AotInputSystemSummary(
                        inputQueueCalls = lib.input.inputQueue.distinct().take(MAX_SAMPLE_CALLS),
                        motionEventCalls = lib.input.motionEvent.distinct().take(MAX_SAMPLE_CALLS),
                        keyEventCalls = lib.input.keyEvent.distinct().take(MAX_SAMPLE_CALLS),
                        gamepadAware = lib.input.gamepadAware,
                        timerCalls = timers,
                    ),
                )
            }
            return AotMapSummary(
                schema = AotMapReader.SCHEMA,
                generatedAt = map.generatedAt,
                packageName = map.packageName,
                executionMode = map.executionMode,
                engine = map.engine.primary,
                totalLibraries = libs.size,
                totalFunctions = libs.sumOf { it.functionCount },
                totalCodeBlocks = libs.sumOf { it.codeBlockCount },
                warningsCount = map.warnings.size,
                libraries = libs,
            )
        }
    }
}

/**
 * Lightweight reader, classifier, and atomic serializer for [AotMapSummary] (`tessella_map_summary.json`).
 * Also falls back cleanly to raw `tessella_map.json` when an older cache lacks the summary file.
 */
object AotMapReader {
    const val SCHEMA = "tessella-aot-summary/1"
    const val SUMMARY_FILE_NAME = "tessella_map_summary.json"

    fun toCompactJson(summary: AotMapSummary): String {
        val sw = StringWriter()
        val w = JsonWriter(sw, indent = true)
        w.beginObject()
        w.field("schema", summary.schema)
        w.field("generatedAt", summary.generatedAt)
        w.field("package", summary.packageName)
        w.field("executionMode", summary.executionMode)
        w.field("engine", summary.engine)
        w.field("totalLibraries", summary.totalLibraries)
        w.field("totalFunctions", summary.totalFunctions)
        w.field("totalCodeBlocks", summary.totalCodeBlocks)
        w.field("warningsCount", summary.warningsCount)
        w.name("libraries").beginArray()
        for (lib in summary.libraries) {
            w.beginObject()
            w.field("name", lib.name)
            w.field("abi", lib.abi)
            w.field("sizeBytes", lib.sizeBytes)
            w.field("functionCount", lib.functionCount)
            w.field("codeBlockCount", lib.codeBlockCount)
            w.field("thumbBlocks", lib.thumbBlocks)
            w.field("armBlocks", lib.armBlocks)

            w.name("jni").beginObject()
            w.field("jniOnLoad", lib.jni.jniOnLoad)
            w.field("nativeActivityOnCreate", lib.jni.nativeActivityOnCreate)
            w.field("likelyRegisterNatives", lib.jni.likelyRegisterNatives)
            w.field("exportCount", lib.jni.exportCount)
            w.stringArray("sampleExports", lib.jni.sampleExports)
            w.endObject()

            w.name("render").beginObject()
            w.field("glesVersion", lib.render.glesVersion)
            w.field("eglSwapBuffers", lib.render.eglSwapBuffers)
            w.stringArray("drawCalls", lib.render.drawCalls)
            w.stringArray("eglCalls", lib.render.eglCalls)
            w.field("resolutionOverridePoint", lib.render.resolutionOverridePoint)
            w.field("swapInterval", lib.render.swapInterval)
            w.endObject()

            w.name("inputSystem").beginObject()
            w.stringArray("inputQueueCalls", lib.inputSystem.inputQueueCalls)
            w.stringArray("motionEventCalls", lib.inputSystem.motionEventCalls)
            w.stringArray("keyEventCalls", lib.inputSystem.keyEventCalls)
            w.field("gamepadAware", lib.inputSystem.gamepadAware)
            w.stringArray("timerCalls", lib.inputSystem.timerCalls)
            w.endObject()

            w.endObject()
        }
        w.endArray()
        w.endObject()
        sw.write("\n")
        return sw.toString()
    }

    fun writeAtomically(summary: AotMapSummary, out: File) {
        val dir = out.absoluteFile.parentFile ?: File(".")
        dir.mkdirs()
        val tmp = File(dir, ".${out.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                val writer = OutputStreamWriter(BufferedOutputStream(fos, 16 * 1024), Charsets.UTF_8)
                writer.write(toCompactJson(summary))
                writer.flush()
                fos.fd.sync()
            }
            try {
                Files.move(
                    tmp.toPath(),
                    out.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun loadFromCacheDir(cacheDir: File): AotMapSummary? {
        val summaryFile = File(cacheDir, SUMMARY_FILE_NAME)
        if (summaryFile.isFile) {
            runCatching { parseSummaryJson(summaryFile.readText()) }.getOrNull()?.let { return it }
        }
        val fullFile = File(cacheDir, GameInspector.FILE_NAME)
        if (fullFile.isFile) {
            return runCatching { parseFullMapJson(fullFile.readText()) }.getOrNull()
        }
        return null
    }

    fun parseSummaryJson(text: String): AotMapSummary? {
        val root = runCatching { MiniJson.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        val schema = str(root["schema"])
        if (schema != null && schema != SCHEMA && schema == GameMap.SCHEMA) {
            return parseFullMapRoot(root)
        }
        val libs = (root["libraries"] as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val name = str(m["name"])?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val jniMap = m["jni"] as? Map<*, *>
            val renderMap = m["render"] as? Map<*, *>
            val inputMap = m["inputSystem"] as? Map<*, *>
            AotLibrarySummary(
                name = name,
                abi = str(m["abi"]) ?: "unknown",
                sizeBytes = longVal(m["sizeBytes"]),
                functionCount = intVal(m["functionCount"]),
                codeBlockCount = intVal(m["codeBlockCount"]),
                thumbBlocks = intVal(m["thumbBlocks"]),
                armBlocks = intVal(m["armBlocks"]),
                jni = AotJniSummary(
                    jniOnLoad = boolVal(jniMap?.get("jniOnLoad")),
                    nativeActivityOnCreate = boolVal(jniMap?.get("nativeActivityOnCreate")),
                    likelyRegisterNatives = boolVal(jniMap?.get("likelyRegisterNatives")),
                    exportCount = intVal(jniMap?.get("exportCount")),
                    sampleExports = strList(jniMap?.get("sampleExports")),
                ),
                render = AotRenderSummary(
                    glesVersion = str(renderMap?.get("glesVersion")) ?: "unknown",
                    eglSwapBuffers = boolVal(renderMap?.get("eglSwapBuffers")),
                    drawCalls = strList(renderMap?.get("drawCalls")),
                    eglCalls = strList(renderMap?.get("eglCalls")),
                    resolutionOverridePoint = boolVal(renderMap?.get("resolutionOverridePoint")),
                    swapInterval = boolVal(renderMap?.get("swapInterval")),
                ),
                inputSystem = AotInputSystemSummary(
                    inputQueueCalls = strList(inputMap?.get("inputQueueCalls")),
                    motionEventCalls = strList(inputMap?.get("motionEventCalls")),
                    keyEventCalls = strList(inputMap?.get("keyEventCalls")),
                    gamepadAware = boolVal(inputMap?.get("gamepadAware")),
                    timerCalls = strList(inputMap?.get("timerCalls")),
                ),
            )
        }
        return AotMapSummary(
            schema = schema ?: SCHEMA,
            generatedAt = str(root["generatedAt"]).orEmpty(),
            packageName = str(root["package"]).orEmpty(),
            executionMode = str(root["executionMode"]).orEmpty(),
            engine = str(root["engine"]) ?: "unknown",
            totalLibraries = intVal(root["totalLibraries"], fallback = libs.size),
            totalFunctions = intVal(root["totalFunctions"], fallback = libs.sumOf { it.functionCount }),
            totalCodeBlocks = intVal(root["totalCodeBlocks"], fallback = libs.sumOf { it.codeBlockCount }),
            warningsCount = intVal(root["warningsCount"]),
            libraries = libs,
        )
    }

    fun parseFullMapJson(text: String): AotMapSummary? {
        val root = runCatching { MiniJson.parse(text) }.getOrNull() as? Map<*, *> ?: return null
        return parseFullMapRoot(root)
    }

    private fun parseFullMapRoot(root: Map<*, *>): AotMapSummary? {
        val pkg = str(root["package"]).orEmpty()
        val libsRaw = root["libraries"] as? List<*> ?: return null
        val engineMap = root["engine"] as? Map<*, *>
        val libs = libsRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val name = str(m["name"])?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val graphicsMap = m["graphics"] as? Map<*, *>
            val framePacingMap = graphicsMap?.get("framePacing") as? Map<*, *>
            val inputMap = m["input"] as? Map<*, *>
            val jniMap = m["jni"] as? Map<*, *>
            val codeMap = m["codeIndex"] as? Map<*, *>

            val eglList = strList(graphicsMap?.get("egl"))
            val glesList = strList(graphicsMap?.get("gles"))
            val exportsList = (jniMap?.get("exports") as? List<*>).orEmpty().mapNotNull { exp ->
                val em = exp as? Map<*, *> ?: return@mapNotNull null
                val cls = str(em["class"]) ?: return@mapNotNull null
                val method = str(em["method"]) ?: return@mapNotNull null
                "$cls.$method"
            }.take(12)
            val timers = (
                strList(framePacingMap?.get("clocks")) +
                    strList(framePacingMap?.get("sleeps")) +
                    strList(framePacingMap?.get("choreographer"))
                ).distinct().take(16)

            AotLibrarySummary(
                name = name,
                abi = str(m["abi"]) ?: "unknown",
                sizeBytes = longVal(m["size"]),
                functionCount = intVal(m["functionCount"]),
                codeBlockCount = intVal(codeMap?.get("entries")),
                thumbBlocks = intVal(codeMap?.get("thumb")),
                armBlocks = intVal(codeMap?.get("arm")),
                jni = AotJniSummary(
                    jniOnLoad = boolVal(jniMap?.get("jniOnLoad")),
                    nativeActivityOnCreate = boolVal(jniMap?.get("nativeActivityOnCreate")),
                    likelyRegisterNatives = boolVal(jniMap?.get("likelyRegisterNatives")),
                    exportCount = intVal(jniMap?.get("exportCount")),
                    sampleExports = exportsList,
                ),
                render = AotRenderSummary(
                    glesVersion = str(m["glesVersion"]) ?: "unknown",
                    eglSwapBuffers = eglList.any { it.contains("eglSwapBuffers") },
                    drawCalls = glesList.filter { it.startsWith("glDraw") }.distinct().take(16),
                    eglCalls = eglList.distinct().take(16),
                    resolutionOverridePoint = boolVal(graphicsMap?.get("resolutionOverridePoint")),
                    swapInterval = boolVal(framePacingMap?.get("swapInterval")),
                ),
                inputSystem = AotInputSystemSummary(
                    inputQueueCalls = strList(inputMap?.get("inputQueue")).distinct().take(16),
                    motionEventCalls = strList(inputMap?.get("motionEvent")).distinct().take(16),
                    keyEventCalls = strList(inputMap?.get("keyEvent")).distinct().take(16),
                    gamepadAware = boolVal(inputMap?.get("gamepadAware")),
                    timerCalls = timers,
                ),
            )
        }
        return AotMapSummary(
            schema = SCHEMA,
            generatedAt = str(root["generatedAt"]).orEmpty(),
            packageName = pkg,
            executionMode = str(root["executionMode"]).orEmpty(),
            engine = str(engineMap?.get("primary")) ?: "unknown",
            totalLibraries = libs.size,
            totalFunctions = libs.sumOf { it.functionCount },
            totalCodeBlocks = libs.sumOf { it.codeBlockCount },
            warningsCount = (root["warnings"] as? List<*>)?.size ?: 0,
            libraries = libs,
        )
    }

    private fun str(v: Any?): String? = v as? String
    private fun boolVal(v: Any?, fallback: Boolean = false): Boolean = (v as? Boolean) ?: fallback
    private fun intVal(v: Any?, fallback: Int = 0): Int = (v as? Number)?.toInt() ?: fallback
    private fun longVal(v: Any?, fallback: Long = 0L): Long = (v as? Number)?.toLong() ?: fallback
    private fun strList(v: Any?): List<String> =
        (v as? List<*>).orEmpty().mapNotNull { it as? String }
}
