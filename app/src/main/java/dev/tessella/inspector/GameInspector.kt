// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.zip.ZipFile

/**
 * Fachada do Game Inspector: varre APK + OBBs, analisa cada `.so` ARM de 32 bits e grava o
 * `tessella_map.json` de forma atômica (arquivo temporário + rename).
 *
 * Pode (e deve) rodar fora da thread principal. Não carrega o APK em memória: cada `.so` é
 * extraída para um arquivo temporário em [cacheDir] (padrão: pasta do arquivo de saída),
 * mapeada só-leitura e apagada logo depois. A interrupção da thread é verificada entre libs
 * (lança [InterruptedException]).
 */
class GameInspector(
    private val cacheDir: File? = null,
    private val now: () -> Instant = { Instant.now() },
) {
    data class Limits(
        val maxPathsPerCategory: Int = 500,
        val maxFunctionsPerLib: Int = 20_000,
        val maxStringsPerLib: Int = 5_000,
        val maxCategoryStrings: Int = 1_000,
        val maxStringsScanned: Int = 1_000_000,
        val maxStringScanBytes: Long = 256L shl 20,
        val maxStringLength: Int = 1024,
        val minStringLength: Int = 6,
        val maxFeatureList: Int = 1_000,
        val maxJniExports: Int = 5_000,
        val maxCodeEntries: Int = ElfFunctionIndex.DEFAULT_MAX_ENTRIES,
        val includeBranchTargets: Boolean = true,
        val maxLibraries: Int = 128,
        val maxLibraryBytes: Long = 1L shl 30,
        val maxZipEntries: Int = 1_000_000,
        /** Analisar também `lib/armeabi/x.so` quando já existe `lib/armeabi-v7a/x.so`. */
        val analyzeArmeabiDuplicates: Boolean = false,
    )

    data class LibrarySummary(
        val name: String,
        val path: String,
        val abi: String,
        val size: Long,
        val entries: Int,
        val unknownMode: Int,
        val functions: Int,
        val millis: Long,
    )

    class Result(
        val output: File,
        val engine: String,
        val assetEntries: Int,
        val libraries: List<LibrarySummary>,
        /** Nome do arquivo da lib → entradas de código (bit 0 = Thumb, ordem sem sinal). */
        val codeEntries: Map<String, IntArray>,
        /** Nome do arquivo da lib → inícios de função de modo desconhecido (bit 0 = 0). */
        val unknownModeEntries: Map<String, IntArray>,
        val timingsMs: Map<String, Long>,
        val warnings: List<String>,
        val structuredSummary: AotMapSummary,
    ) {
        val libraryCount get() = libraries.size
        val totalCodeEntries get() = codeEntries.values.sumOf { it.size }
    }

    fun inspect(
        apk: File,
        obbs: List<File>,
        packageName: String,
        versionName: String,
        versionCode: Long,
        executionMode: String,
        out: File,
        limits: Limits = Limits(),
    ): Result {
        val tStart = System.nanoTime()
        val timings = LinkedHashMap<String, Long>()
        val warnings = ArrayList<String>()
        fun lap(key: String, t0: Long) {
            timings[key] = (System.nanoTime() - t0) / 1_000_000
        }

        val outDir = out.absoluteFile.parentFile ?: File(".")
        outDir.mkdirs()
        val work = (cacheDir ?: File(outDir, ".tessella-inspect")).also { it.mkdirs() }

        var t = System.nanoTime()
        val apkSha = try {
            apk.inputStream().use { sha256(it, null) }
        } catch (e: Exception) {
            warnings.add("hash do APK falhou: ${e.message}")
            ""
        }
        lap("hashApk", t)

        val scanner = ApkScanner(limits.maxPathsPerCategory, limits.maxZipEntries)
        val engine = EngineDetector()
        val libsByAbi = LinkedHashMap<String, MutableList<NativeLibEntry>>()
        val reports = ArrayList<LibraryReport>()
        val summaries = ArrayList<LibrarySummary>()
        val entries = LinkedHashMap<String, IntArray>()
        val unknown = LinkedHashMap<String, IntArray>()
        var apkContainer: AssetContainer

        var zip: ZipFile? = null
        try {
            zip = try {
                ZipFile(apk)
            } catch (e: Exception) {
                warnings.add("APK ilegível: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
            t = System.nanoTime()
            apkContainer = if (zip != null) {
                scanner.scanZip(zip, apk.name, apk.length(), engine, libsByAbi, warnings)
            } else {
                AssetContainer(apk.name, apk.length(), false, 0, 0, emptyMap())
            }
            lap("scanApk", t)
            t = System.nanoTime()
            val obbContainers = scanner.scanObbs(obbs, engine, warnings)
            lap("scanObbs", t)

            t = System.nanoTime()
            if (zip != null) {
                for (lib in selectLibraries(libsByAbi, limits, warnings)) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("inspeção cancelada")
                    val tl = System.nanoTime()
                    val outp = analyzeLibrary(zip, lib, work, limits, warnings) ?: continue
                    val ms = (System.nanoTime() - tl) / 1_000_000
                    val key = if (entries.containsKey(lib.name)) lib.path else lib.name
                    entries[key] = outp.index.entries
                    unknown[key] = outp.index.unknownMode
                    reports.add(outp.report)
                    summaries.add(
                        LibrarySummary(lib.name, lib.path, lib.abi, lib.size, outp.index.entries.size,
                            outp.index.unknownMode.size, outp.report.functionCount, ms),
                    )
                    timings["lib:${lib.path}"] = ms
                    outp.report.jni.exports.forEach { engine.fromJniClass(it.className) }
                }
            }
            lap("libraries", t)

            val map = GameMap(
                generatedAt = DateTimeFormatter.ISO_INSTANT.format(now().truncatedTo(ChronoUnit.SECONDS)),
                packageName = packageName,
                versionName = versionName,
                versionCode = versionCode,
                apkSha256 = apkSha,
                executionMode = executionMode,
                engine = engine.result(),
                assets = AssetReport(apkContainer, obbContainers, libsByAbi),
                libraries = reports,
                warnings = warnings.toList(),
            )
            t = System.nanoTime()
            writeAtomically(map, out)
            val structuredSummary = AotMapSummary.fromGameMap(map)
            lap("writeJson", t)
            lap("total", tStart)
            return Result(
                output = out,
                engine = map.engine.primary,
                assetEntries = apkContainer.entryCount + obbContainers.sumOf { it.entryCount },
                libraries = summaries,
                codeEntries = entries,
                unknownModeEntries = unknown,
                timingsMs = timings,
                warnings = warnings,
                structuredSummary = structuredSummary,
            )
        } finally {
            try {
                zip?.close()
            } catch (_: Exception) {
            }
            if (cacheDir == null) work.delete() // só some se ficou vazia
        }
    }

    /** armeabi-v7a primeiro; armeabi só para nomes ausentes no v7a; `.so` fora de lib/ se não forem de outra ABI. */
    private fun selectLibraries(
        libs: Map<String, List<NativeLibEntry>>,
        limits: Limits,
        warnings: MutableList<String>,
    ): List<NativeLibEntry> {
        val v7a = libs["armeabi-v7a"].orEmpty().filter { it.path.startsWith("lib/") }
        val v7Names = v7a.map { it.name }.toSet()
        val v5 = libs["armeabi"].orEmpty().filter {
            it.path.startsWith("lib/") && (limits.analyzeArmeabiDuplicates || it.name !in v7Names)
        }
        val extra = libs.values.flatten().filter {
            !it.path.startsWith("lib/") && (it.abi in ApkScanner.ABIS_32BIT_ARM || it.abi == "unknown")
        }
        val all = v7a + v5 + extra
        if (all.size > limits.maxLibraries) {
            warnings.add("${all.size} libs de 32 bits; analisadas só ${limits.maxLibraries}")
            return all.take(limits.maxLibraries)
        }
        return all
    }

    private fun analyzeLibrary(
        zip: ZipFile,
        lib: NativeLibEntry,
        work: File,
        limits: Limits,
        warnings: MutableList<String>,
    ): LibraryAnalyzer.Output? {
        val entry = zip.getEntry(lib.path) ?: return null
        if (entry.size > limits.maxLibraryBytes) {
            warnings.add("${lib.path}: ${entry.size} bytes, acima do teto; ignorada")
            return null
        }
        val tmp = File.createTempFile("lib-", ".so", work)
        try {
            var header = ByteArray(0)
            val sha = zip.getInputStream(entry).use { input ->
                FileOutputStream(tmp).use { fos -> sha256(input, fos) { first -> header = first } }
            }
            if (!Elf32File.looksLikeArmElf32(header)) {
                // .so de outra arquitetura (comum em assets/) não é erro: só não interessa.
                if (lib.path.startsWith("lib/")) warnings.add("${lib.path}: não é ELF32 ARM; ignorada")
                return null
            }
            val elf = Elf32File.open(tmp)
            return LibraryAnalyzer.analyze(elf, lib.name, lib.path, lib.abi, tmp.length(), sha, limits)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            warnings.add("${lib.path}: análise falhou: ${e.javaClass.simpleName}: ${e.message}")
            return null
        } finally {
            tmp.delete()
        }
    }

    private fun writeAtomically(map: GameMap, out: File) {
        val dir = out.absoluteFile.parentFile
        val tmp = File(dir, ".${out.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                val w = OutputStreamWriter(BufferedOutputStream(fos, 1 shl 16), Charsets.UTF_8)
                GameMapJson.write(map, w)
                w.flush()
                fos.fd.sync()
            }
            try {
                Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    companion object {
        const val FILE_NAME = "tessella_map.json"

        /** SHA-256 em streaming; copia para [copyTo] se dado e entrega os primeiros bytes a [head]. */
        internal fun sha256(input: InputStream, copyTo: java.io.OutputStream?, head: ((ByteArray) -> Unit)? = null): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(1 shl 16)
            val headBuf = ByteArray(64)
            var headLen = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                md.update(buf, 0, n)
                copyTo?.write(buf, 0, n)
                if (headLen < headBuf.size) {
                    val k = minOf(n, headBuf.size - headLen)
                    System.arraycopy(buf, 0, headBuf, headLen, k)
                    headLen += k
                }
            }
            head?.invoke(headBuf.copyOf(headLen))
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
