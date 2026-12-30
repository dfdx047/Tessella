// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import android.content.Context
import dev.tessella.runtime.TessellaLog
import dev.tessella.runtime.GuestStorage
import dev.tessella.inspector.AotMapReader
import dev.tessella.inspector.AotMapSummary
import dev.tessella.inspector.GameInspector
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Liga o Game Inspector ao motor: no modo estático, gera o tessella_map.json do jogo
 * e devolve as entradas de código de cada biblioteca 32-bit para a tradução antecipada.
 *
 * O resultado fica em cache (static_index.bin) enquanto o APK não mudar (tamanho +
 * data de modificação); o mapa só é refeito quando o APK muda ou sob pedido.
 */
object InspectorAnalyzer : TessellaSession.StaticAnalyzer {
    private const val TAG = "Tessella"
    private const val INDEX = "static_index.bin"
    private const val MAGIC = 0x54534958 // "TSIX"

    override fun analyze(
        context: Context,
        apk: File,
        packageName: String,
        mode: ExecutionMode,
        cacheDir: File,
    ): List<TessellaSession.LibraryEntries> {
        val index = File(cacheDir, INDEX)
        val map = File(cacheDir, GameInspector.FILE_NAME)
        readIndex(index, apk)?.takeIf { map.isFile }?.let {
            TessellaLog.i(TAG, "inspector: índice estático em cache (${it.sumOf { l -> l.entries.size }} entradas)")
            return it
        }
        return inspect(context, apk, packageName, mode, cacheDir)
    }

    /** Resumo de um mapeamento, para a página do jogo. */
    data class MapSummary(
        val engine: String,
        val libraries: Int,
        val functions: Int,
        val codeEntries: Int,
        val assets: Int,
        val millis: Long,
        val warnings: Int,
        val output: File,
    )

    fun loadStructuredSummary(
        packageName: String,
        cacheDir: File = TessellaSession.cacheDir(packageName),
    ): AotMapSummary? = AotMapReader.loadFromCacheDir(cacheDir)

    fun exportSummaryJson(packageName: String, summary: AotMapSummary): File {
        val dir = File(GuestStorage.root(), "maps").apply { mkdirs() }
        val out = File(dir, "$packageName-aot-summary.json")
        AotMapReader.writeAtomically(summary, out)
        return out
    }

    /** Roda o inspector agora (também usado pelo botão "Mapear jogo"). */
    fun inspect(
        context: Context,
        apk: File,
        packageName: String,
        mode: ExecutionMode,
        cacheDir: File = TessellaSession.cacheDir(packageName),
    ): List<TessellaSession.LibraryEntries> = run(context, apk, packageName, mode, cacheDir).second

    /**
     * "Mapear jogo": gera o tessella_map.json (e o índice estático) e devolve o
     * resumo. Lento (segundos): chamar fora da thread principal.
     */
    fun map(
        context: Context,
        apk: File,
        packageName: String,
        mode: ExecutionMode,
        cacheDir: File = TessellaSession.cacheDir(packageName),
    ): MapSummary {
        val start = System.nanoTime()
        val (result, _) = run(context, apk, packageName, mode, cacheDir)
        return MapSummary(
            engine = result.engine,
            libraries = result.libraryCount,
            functions = result.libraries.sumOf { it.functions },
            codeEntries = result.totalCodeEntries,
            assets = result.assetEntries,
            millis = (System.nanoTime() - start) / 1_000_000,
            warnings = result.warnings.size,
            output = result.output,
        )
    }

    private fun run(
        context: Context,
        apk: File,
        packageName: String,
        mode: ExecutionMode,
        cacheDir: File,
    ): Pair<GameInspector.Result, List<TessellaSession.LibraryEntries>> {
        cacheDir.mkdirs()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
        val obbs = GuestStorage.obbDir(packageName).listFiles()?.filter { it.isFile }.orEmpty()
        val work = File(cacheDir, "inspect-tmp")
        val result = GameInspector(cacheDir = work).inspect(
            apk = apk,
            obbs = obbs,
            packageName = packageName,
            versionName = info?.versionName.orEmpty(),
            versionCode = info?.longVersionCode ?: 0L,
            executionMode = mode.name,
            out = File(cacheDir, GameInspector.FILE_NAME),
        )
        work.deleteRecursively()
        val libraries = result.libraries.mapNotNull { summary ->
            val entries = result.codeEntries[summary.path] ?: result.codeEntries[summary.name] ?: return@mapNotNull null
            TessellaSession.LibraryEntries(summary.name, summary.size, entries)
        }
        writeIndex(File(cacheDir, INDEX), apk, libraries)
        runCatching {
            AotMapReader.writeAtomically(
                result.structuredSummary,
                File(cacheDir, AotMapReader.SUMMARY_FILE_NAME),
            )
        }.onFailure { TessellaLog.w(TAG, "inspector: resumo AOT não gravado: $it") }
        TessellaLog.i(
            TAG,
            "inspector: ${result.libraryCount} bibliotecas, ${result.totalCodeEntries} entradas, " +
                "${result.assetEntries} assets, motor=${result.engine}, tempos=${result.timingsMs}",
        )
        result.warnings.take(10).forEach { TessellaLog.w(TAG, "inspector: $it") }
        return result to libraries
    }

    private fun readIndex(file: File, apk: File): List<TessellaSession.LibraryEntries>? = runCatching {
        DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != MAGIC) return null
            if (input.readLong() != apk.length() || input.readLong() != apk.lastModified()) return null
            val count = input.readInt()
            List(count) {
                val name = input.readUTF()
                val size = input.readLong()
                val entries = IntArray(input.readInt()) { input.readInt() }
                TessellaSession.LibraryEntries(name, size, entries)
            }
        }
    }.getOrNull()

    private fun writeIndex(file: File, apk: File, libraries: List<TessellaSession.LibraryEntries>) {
        runCatching {
            val temp = File(file.parentFile, "${file.name}.tmp")
            DataOutputStream(temp.outputStream().buffered()).use { out ->
                out.writeInt(MAGIC)
                out.writeLong(apk.length())
                out.writeLong(apk.lastModified())
                out.writeInt(libraries.size)
                for (library in libraries) {
                    out.writeUTF(library.fileName)
                    out.writeLong(library.fileSize)
                    out.writeInt(library.entries.size)
                    library.entries.forEach { out.writeInt(it) }
                }
            }
            temp.renameTo(file)
        }.onFailure { TessellaLog.w(TAG, "inspector: índice não gravado: $it") }
    }
}
