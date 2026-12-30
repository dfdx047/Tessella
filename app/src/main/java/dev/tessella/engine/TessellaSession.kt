// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import android.content.Context
import dev.tessella.runtime.TessellaLog
import dev.tessella.runtime.GuestStorage
import dev.tessella.mods.ModManager
import java.io.File

/**
 * Preparação de uma sessão de jogo do lado Tessella. Roda na thread de preparo do
 * launcher, antes de o linker guest mapear as bibliotecas do jogo:
 *
 * 1. escolhe o modo de execução (global ou do jogo) e configura o motor nativo;
 * 2. nos modos estático/híbrido, identifica cada biblioteca 32-bit por hash (chave do
 *    cache persistente) e, no modo estático, roda o Game Inspector para obter as
 *    entradas de código e gravar o tessella_map.json;
 * 3. monta o overlay de arquivos e os patches binários dos mods ligados.
 */
object TessellaSession {
    private const val TAG = "Tessella"

    /** Entradas de código de uma biblioteca 32-bit do APK (vaddr relativo | bit Thumb). */
    class LibraryEntries(val fileName: String, val fileSize: Long, val entries: IntArray)

    /** Análise estática do APK (Game Inspector), que também grava o tessella_map.json. */
    fun interface StaticAnalyzer {
        fun analyze(context: Context, apk: File, packageName: String, mode: ExecutionMode, cacheDir: File): List<LibraryEntries>
    }

    /** Preenchido pelo Game Inspector; nulo = sem análise estática (só perfil quente). */
    @Volatile
    var analyzer: StaticAnalyzer? = InspectorAnalyzer

    @Volatile
    var lastMode: ExecutionMode = ExecutionMode.DYNAMIC_JIT
        private set

    @Volatile
    var lastNativeHost: Boolean = false

    @Volatile
    private var appContext: Context? = null

    fun cacheDir(packageName: String): File = File(GuestStorage.root(), "cache/$packageName")

    fun prepare(context: Context, apkPath: String, packageName: String) {
        val started = System.nanoTime()
        appContext = context.applicationContext ?: context
        val mode = EngineSettings.modeFor(context, packageName)
        lastMode = mode
        lastNativeHost = false
        val cache = cacheDir(packageName).apply { mkdirs() }
        LastRunReport.beginSession(packageName, mode, cache)
        TessellaNative.configure(mode.id, cache.absolutePath)
        TessellaLog.i(TAG, "sessão: $packageName modo=${mode.key}")

        if (mode == ExecutionMode.STATIC_RECOMP_FULL) {
            val analysis = runCatching { analyzer?.analyze(context, File(apkPath), packageName, mode, cache) }
                .onFailure { TessellaLog.e(TAG, "inspector falhou", it) }
                .getOrNull().orEmpty()
            for (library in analysis) {
                TessellaNative.setStaticEntries(library.fileName, library.fileSize, library.entries)
            }
        }

        val overlay = ModManager.fileOverlay(context, packageName)
        TessellaNative.setFileOverlay(overlay.keys.toTypedArray(), overlay.values.toTypedArray())
        val (patches, problems) = ModManager.patches(context, packageName)
        problems.forEach { TessellaLog.w(TAG, "mods: $it") }
        TessellaNative.setPatches(
            patches.map { it.mod }.toTypedArray(),
            patches.map { it.library }.toTypedArray(),
            patches.map { it.fileOffset }.toBooleanArray(),
            patches.map { it.address.toInt() }.toIntArray(),
            patches.map { it.find }.toTypedArray(),
            patches.map { it.replace }.toTypedArray(),
        )
        // Plugins nativos: uma vez por processo (o init registra hooks globais).
        val plugins = if (pluginsLoaded) emptyList() else ModManager.plugins(context, packageName)
        if (plugins.isNotEmpty()) {
            pluginsLoaded = true
            TessellaNative.loadPlugins(plugins.map { it.absolutePath }.toTypedArray(), packageName)
        }
        TessellaLog.i(
            TAG,
            "sessão pronta em ${(System.nanoTime() - started) / 1_000_000} ms " +
                "(overlay=${overlay.size} patches=${patches.size} plugins=${plugins.size})",
        )
    }

    @Volatile
    private var pluginsLoaded = false

    /** Grava perfil quente, estatísticas do motor e relatório de mods no cache do jogo. */
    fun flush(packageName: String?) {
        runCatching {
            TessellaNative.flush()
            TessellaNative.writeSessionReport(LastRunReport.EXIT_CLEAN, null)
            if (!packageName.isNullOrEmpty()) {
                val dir = cacheDir(packageName)
                File(dir, "mods_report.json").writeText(TessellaNative.modsReportJson())
                File(dir, "hooks_report.json").writeText(TessellaNative.hooksReportJson())
                appContext?.let { ctx ->
                    val notices = EnhancementDiagnostics.collectLive(ctx, packageName, lastNativeHost)
                    EnhancementDiagnostics.save(dir, notices)
                }
            }
        }.onFailure { TessellaLog.w(TAG, "flush falhou: $it") }
    }
}
