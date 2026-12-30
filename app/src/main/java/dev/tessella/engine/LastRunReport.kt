// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import dev.tessella.runtime.TessellaLog
import dev.tessella.runtime.GuestStorage
import dev.tessella.mods.MiniJson
import java.io.File
import java.io.StringWriter
import java.io.PrintWriter
import java.util.Locale

/**
 * Clean-room Last Run Report model, parser, safe JSON formatter, and persistence
 * helper for `:guest` sessions (`last_run_report.json` under the game cache dir).
 */
data class LastRunReport(
    val schemaVersion: Int = 1,
    val timestampMs: Long = 0L,
    val packageName: String = "",
    val exitReason: String = EXIT_CLEAN,
    val signalName: String = "",
    val signalNumber: Int = 0,
    val signalCode: Int = 0,
    val faultAddress: String = "0x0",
    val javaException: String = "",
    val lastPc: String = "0x0",
    val lastModule: String = "",
    val lastModuleOffset: String = "0x0",
    val executionMode: String = ExecutionMode.DYNAMIC_JIT.key,
    val durationMs: Long = 0L,
    val swapCount: Long = 0L,
    val avgFps: Double = 0.0,
    val glesErrors: Long = 0L,
    val swDecodedFormats: List<String> = emptyList(),
    val swDecodedUploads: Long = 0L,
    val threads: List<ThreadSnapshot> = emptyList(),
    val rawJson: String = "",
) {
    data class ThreadSnapshot(
        val tid: Int,
        val name: String,
        val pc: String,
        val location: String,
        val hleCall: String,
        val hleMillis: Long,
        val syscall: Int,
        val blocked: Boolean,
        val busy: Boolean,
    )

    val isFault: Boolean
        get() = exitReason == EXIT_SIGNAL || exitReason == EXIT_JAVA_EXCEPTION

    /** Formats `libfoo.so+0x1234 (0x...)` or bare PC if no module was mapped. */
    fun faultLocationLabel(): String {
        val hasMod = lastModule.isNotBlank()
        val hasPc = lastPc.isNotBlank() && lastPc != "0x0"
        return when {
            hasMod && hasPc -> "$lastModule+$lastModuleOffset ($lastPc)"
            hasMod -> "$lastModule+$lastModuleOffset"
            hasPc -> lastPc
            else -> "-"
        }
    }

    /** Formats a safe single-line fault summary suitable for UI & logs. */
    fun faultDetailLabel(): String = when (exitReason) {
        EXIT_SIGNAL -> buildString {
            append(signalName.ifBlank { "SIG#$signalNumber" })
            if (signalCode != 0) append(" (code=$signalCode)")
            if (faultAddress.isNotBlank() && faultAddress != "0x0") {
                append(" @ ").append(faultAddress)
            }
        }
        EXIT_JAVA_EXCEPTION -> javaException.lineSequence().firstOrNull()?.take(200).orEmpty()
        else -> ""
    }

    companion object {
        const val FILE_NAME = "last_run_report.json"
        const val EXIT_CLEAN = "clean_exit"
        const val EXIT_SIGNAL = "signal"
        const val EXIT_JAVA_EXCEPTION = "java_exception"

        private const val TAG = "TessellaReport"

        @Volatile
        private var uncaughtInstalled = false

        @Volatile
        private var activeCacheDir: File? = null

        @Volatile
        private var activePackage: String = ""

        @Volatile
        private var activeMode: String = ExecutionMode.DYNAMIC_JIT.key

        @Volatile
        private var sessionStartMs: Long = 0L

        fun fileFor(cacheDir: File): File = File(cacheDir, FILE_NAME)

        fun exportDir(): File = File(GuestStorage.root(), "reports")

        /**
         * Installs an uncaught-exception reporter in the `:guest` process so a
         * fatal Java exception persists `last_run_report.json` before chaining
         * to the platform's default handler.
         */
        fun beginSession(packageName: String, mode: ExecutionMode, cacheDir: File) {
            cacheDir.mkdirs()
            activePackage = packageName
            activeMode = mode.key
            activeCacheDir = cacheDir
            sessionStartMs = System.currentTimeMillis()
            runCatching {
                TessellaNative.beginSessionReport(packageName, mode.key, cacheDir.absolutePath)
            }.onFailure { TessellaLog.w(TAG, "beginSessionReport failed: $it") }

            if (!uncaughtInstalled) {
                synchronized(this) {
                    if (!uncaughtInstalled) {
                        val previous = Thread.getDefaultUncaughtExceptionHandler()
                        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                            runCatching { recordUncaughtException(thread, throwable) }
                            previous?.uncaughtException(thread, throwable)
                        }
                        uncaughtInstalled = true
                    }
                }
            }
        }

        private fun recordUncaughtException(thread: Thread, throwable: Throwable) {
            val cache = activeCacheDir ?: return
            val summary = formatThrowableSafe(thread.name, throwable)
            val nativeWritten = runCatching {
                TessellaNative.writeSessionReport(EXIT_JAVA_EXCEPTION, summary)
            }.getOrNull()
            if (nativeWritten.isNullOrBlank()) {
                val now = System.currentTimeMillis()
                val report = LastRunReport(
                    timestampMs = now,
                    packageName = activePackage,
                    exitReason = EXIT_JAVA_EXCEPTION,
                    javaException = summary,
                    executionMode = activeMode,
                    durationMs = (now - sessionStartMs).coerceAtLeast(0L),
                )
                save(cache, report)
            }
        }

        fun formatThrowableSafe(threadName: String, throwable: Throwable, maxChars: Int = 1500): String {
            val sw = StringWriter()
            PrintWriter(sw).use { pw ->
                pw.print("[")
                pw.print(threadName)
                pw.print("] ")
                throwable.printStackTrace(pw)
            }
            val text = sw.toString().trim()
            return if (text.length <= maxChars) text else text.substring(0, maxChars) + "..."
        }

        /** Exports the raw JSON report into `/sdcard/Tessella/reports/<pkg>-last-run.json`. */
        fun exportToShared(report: LastRunReport): File? = runCatching {
            val dir = exportDir().apply { mkdirs() }
            val safePkg = report.packageName.ifBlank { "session" }
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            val out = File(dir, "$safePkg-last-run.json")
            out.writeText(prettyJson(report))
            out
        }.getOrNull()

        fun load(cacheDir: File): LastRunReport? {
            val file = fileFor(cacheDir)
            if (!file.isFile) return null
            val raw = runCatching { file.readText() }.getOrNull()?.trim() ?: return null
            if (raw.isEmpty()) return null
            return parse(raw)
        }

        fun save(cacheDir: File, report: LastRunReport): Boolean = runCatching {
            cacheDir.mkdirs()
            val target = fileFor(cacheDir)
            val tmp = File(cacheDir, "$FILE_NAME.tmp")
            tmp.writeText(toJson(report))
            if (!tmp.renameTo(target)) {
                target.writeText(toJson(report))
                tmp.delete()
            }
            true
        }.getOrDefault(false)

        fun parse(raw: String): LastRunReport? = runCatching {
            val root = MiniJson.parse(raw) as? Map<*, *> ?: return null
            if (!root.containsKey("exitReason") && !root.containsKey("schemaVersion")) return null
            val formats = (root["swDecodedFormats"] as? List<*>)
                .orEmpty()
                .mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            val threads = (root["threads"] as? List<*>)
                .orEmpty()
                .mapNotNull { it as? Map<*, *> }
                .map { t ->
                    ThreadSnapshot(
                        tid = asLong(t["tid"]).toInt(),
                        name = asString(t["name"]),
                        pc = asString(t["pc"], "0x0"),
                        location = asString(t["location"]),
                        hleCall = asString(t["hleCall"]),
                        hleMillis = asLong(t["hleMillis"]),
                        syscall = asLong(t["syscall"]).toInt(),
                        blocked = t["blocked"] == true,
                        busy = t["busy"] == true,
                    )
                }
            val fps = asDouble(root["avgFps"]).takeIf { !it.isNaN() && !it.isInfinite() } ?: 0.0
            LastRunReport(
                schemaVersion = asLong(root["schemaVersion"], 1L).toInt(),
                timestampMs = asLong(root["timestampMs"]),
                packageName = asString(root["packageName"]),
                exitReason = asString(root["exitReason"], EXIT_CLEAN),
                signalName = asString(root["signalName"]),
                signalNumber = asLong(root["signalNumber"]).toInt(),
                signalCode = asLong(root["signalCode"]).toInt(),
                faultAddress = asString(root["faultAddress"], "0x0"),
                javaException = asString(root["javaException"]),
                lastPc = asString(root["lastPc"], "0x0"),
                lastModule = asString(root["lastModule"]),
                lastModuleOffset = asString(root["lastModuleOffset"], "0x0"),
                executionMode = asString(root["executionMode"], ExecutionMode.DYNAMIC_JIT.key),
                durationMs = asLong(root["durationMs"]),
                swapCount = asLong(root["swapCount"]),
                avgFps = fps,
                glesErrors = asLong(root["glesErrors"]),
                swDecodedFormats = formats,
                swDecodedUploads = asLong(root["swDecodedUploads"]),
                threads = threads,
                rawJson = raw,
            )
        }.getOrNull()

        fun toJson(report: LastRunReport): String = formatJson(report, pretty = false)

        fun prettyJson(report: LastRunReport): String = formatJson(report, pretty = true)

        private fun formatJson(report: LastRunReport, pretty: Boolean): String {
            val nl = if (pretty) "\n" else ""
            val ind = if (pretty) "  " else ""
            val ind2 = if (pretty) "    " else ""
            val ind3 = if (pretty) "      " else ""
            val sp = if (pretty) " " else ""
            val sb = StringBuilder(512)
            sb.append('{').append(nl)
            fun field(name: String, rawValue: String, last: Boolean = false) {
                sb.append(ind).append('"').append(name).append("\":").append(sp).append(rawValue)
                if (!last) sb.append(',')
                sb.append(nl)
            }
            field("schemaVersion", report.schemaVersion.toString())
            field("timestampMs", report.timestampMs.toString())
            field("packageName", quote(report.packageName))
            field("exitReason", quote(report.exitReason))
            field("signalName", quote(report.signalName))
            field("signalNumber", report.signalNumber.toString())
            field("signalCode", report.signalCode.toString())
            field("faultAddress", quote(report.faultAddress))
            field("javaException", quote(report.javaException))
            field("lastPc", quote(report.lastPc))
            field("lastModule", quote(report.lastModule))
            field("lastModuleOffset", quote(report.lastModuleOffset))
            field("executionMode", quote(report.executionMode))
            field("durationMs", report.durationMs.toString())
            field("swapCount", report.swapCount.toString())
            field("avgFps", String.format(Locale.US, "%.1f", report.avgFps))
            field("glesErrors", report.glesErrors.toString())
            field(
                "swDecodedFormats",
                report.swDecodedFormats.joinToString(prefix = "[", postfix = "]", separator = ",$sp") { quote(it) },
            )
            field("swDecodedUploads", report.swDecodedUploads.toString())
            val threadsJson = if (report.threads.isEmpty()) {
                "[]"
            } else {
                buildString {
                    append('[').append(nl)
                    report.threads.forEachIndexed { idx, t ->
                        append(ind2).append('{').append(nl)
                        append(ind3).append("\"tid\":").append(sp).append(t.tid).append(',').append(nl)
                        append(ind3).append("\"name\":").append(sp).append(quote(t.name)).append(',').append(nl)
                        append(ind3).append("\"pc\":").append(sp).append(quote(t.pc)).append(',').append(nl)
                        append(ind3).append("\"location\":").append(sp).append(quote(t.location)).append(',').append(nl)
                        append(ind3).append("\"hleCall\":").append(sp).append(quote(t.hleCall)).append(',').append(nl)
                        append(ind3).append("\"hleMillis\":").append(sp).append(t.hleMillis).append(',').append(nl)
                        append(ind3).append("\"syscall\":").append(sp).append(t.syscall).append(',').append(nl)
                        append(ind3).append("\"blocked\":").append(sp).append(t.blocked).append(',').append(nl)
                        append(ind3).append("\"busy\":").append(sp).append(t.busy).append(nl)
                        append(ind2).append('}')
                        if (idx < report.threads.lastIndex) append(',')
                        append(nl)
                    }
                    append(ind).append(']')
                }
            }
            field("threads", threadsJson, last = true)
            sb.append('}')
            return sb.toString()
        }

        private fun quote(value: String): String = buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append(' ') else append(ch)
                }
            }
            append('"')
        }

        private fun asString(v: Any?, default: String = ""): String = (v as? String) ?: default
        private fun asLong(v: Any?, default: Long = 0L): Long = when (v) {
            is Long -> v
            is Int -> v.toLong()
            is Double -> v.toLong()
            is String -> v.toLongOrNull() ?: default
            else -> default
        }
        private fun asDouble(v: Any?, default: Double = 0.0): Double = when (v) {
            is Double -> v
            is Long -> v.toDouble()
            is Int -> v.toDouble()
            is String -> v.toDoubleOrNull() ?: default
            else -> default
        }
    }
}
