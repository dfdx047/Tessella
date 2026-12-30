// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import dev.tessella.mods.MiniJson
import java.io.File

/**
 * O que a última sessão de um jogo deixou no cache: as estatísticas da
 * recompilação (`recomp_stats.json`, schema `tessella-aot-stats/2`) e o
 * relatório dos mods (`mods_report.json`). Só leitura, para a página do jogo.
 */
data class SessionStats(
    /** Chave do modo gravada pelo motor (ex.: "static_recomp_full"); nula sem estatísticas. */
    val mode: String?,
    val precompiledBlocks: Long,
    val fallbackJitBlocks: Long,
    val precompileMs: Double,
    val libraries: Int,
    /** Quando o arquivo mais recente foi gravado (ms da época). */
    val recordedAt: Long,
    val mods: ModsReport?,
) {
    /** Fração dos blocos executados que já vieram traduzidos, ou nula sem blocos. */
    val coverage: Float?
        get() {
            val total = precompiledBlocks + fallbackJitBlocks
            return if (mode == null || total <= 0L) null else precompiledBlocks.toFloat() / total
        }

    data class ModsReport(
        val overlayFiles: Long,
        val overlayRedirects: Long,
        val patchesApplied: Int,
        val patchesFailed: Int,
        /** "mod: status" dos patches que não foram aplicados (no máximo alguns). */
        val failures: List<String>,
    )

    companion object {
        const val STATS_FILE = "recomp_stats.json"
        const val MODS_FILE = "mods_report.json"
        private const val APPLIED = "aplicado"

        /** Lê os dois arquivos de [cacheDir]; nulo quando nenhum existe ou nenhum é legível. */
        fun load(cacheDir: File): SessionStats? {
            val statsFile = File(cacheDir, STATS_FILE)
            val modsFile = File(cacheDir, MODS_FILE)
            val stats = statsFile.takeIf { it.isFile }?.let { runCatching { parseStats(it.readText()) }.getOrNull() }
            val mods = modsFile.takeIf { it.isFile }?.let { runCatching { parseMods(it.readText()) }.getOrNull() }
            if (stats == null && mods == null) return null
            val time = maxOf(
                if (stats != null) statsFile.lastModified() else 0L,
                if (mods != null) modsFile.lastModified() else 0L,
            )
            return (stats ?: SessionStats(null, 0, 0, 0.0, 0, 0L, null)).copy(recordedAt = time, mods = mods)
        }

        /** Estatísticas da recompilação; nulo se o texto não for o schema esperado. */
        fun parseStats(json: String): SessionStats? {
            val root = MiniJson.parse(json) as? Map<*, *> ?: return null
            val schema = root["schema"] as? String ?: return null
            if (!schema.startsWith("tessella-aot-stats/")) return null
            return SessionStats(
                mode = root["mode"] as? String,
                precompiledBlocks = number(root["precompiledBlocks"]).toLong(),
                fallbackJitBlocks = number(root["fallbackJitBlocks"]).toLong(),
                precompileMs = number(root["precompileMs"]),
                libraries = (root["libraries"] as? List<*>)?.size ?: 0,
                recordedAt = 0L,
                mods = null,
            )
        }

        /** Relatório dos mods; nulo se o texto não for o schema esperado. */
        fun parseMods(json: String): ModsReport? {
            val root = MiniJson.parse(json) as? Map<*, *> ?: return null
            val schema = root["schema"] as? String ?: return null
            if (!schema.startsWith("tessella-mods-report/")) return null
            val patches = (root["patches"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
            val failed = patches.filter { (it["status"] as? String) != APPLIED }
            return ModsReport(
                overlayFiles = number(root["overlayFiles"]).toLong(),
                overlayRedirects = number(root["overlayRedirects"]).toLong(),
                patchesApplied = patches.size - failed.size,
                patchesFailed = failed.size,
                failures = failed.take(5).map { "${it["mod"] ?: "?"}: ${it["status"] ?: "?"}" },
            )
        }

        private fun number(value: Any?): Double = when (value) {
            is Long -> value.toDouble()
            is Double -> value
            is Int -> value.toDouble()
            is String -> value.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
    }
}
