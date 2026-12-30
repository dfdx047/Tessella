// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

/**
 * Ponte JNI do motor híbrido e da camada de mods (runtime/src/jni/tessella_jni.cpp).
 *
 * A biblioteca é a mesma do container (tessella_jni); carregá-la de novo é no-op.
 */
object TessellaNative {
    init {
        System.loadLibrary("tessella_jni")
    }

    /** [mode]: 0 = JIT dinâmico, 1 = recompilação estática completa, 2 = híbrido. */
    external fun configure(mode: Int, cacheDir: String)

    /**
     * Entradas de código (vaddr relativo ao ELF, bit 0 = Thumb) de uma biblioteca do jogo;
     * [size] distingue bibliotecas homônimas (ex.: stub em lib/ e real em assets/libs/).
     */
    external fun setStaticEntries(file: String, size: Long, entries: IntArray)

    external fun setFileOverlay(originals: Array<String>, replacements: Array<String>)

    external fun setPatches(
        mods: Array<String>,
        libraries: Array<String>,
        fileOffsets: BooleanArray,
        addresses: IntArray,
        finds: Array<ByteArray?>,
        replaces: Array<ByteArray>,
    )

    /** Grava o perfil quente e recomp_stats.json no cache do jogo. */
    external fun flush()

    external fun statsJson(): String

    external fun modsReportJson(): String

    /** Carrega plugins nativos ARM64 (cópias privadas) e chama tessella_plugin_init. */
    external fun loadPlugins(paths: Array<String>, packageName: String)

    external fun hooksReportJson(): String

    /** Inicia o registrador leve da sessão (persiste last_run_report.json até em falha fatal). */
    external fun beginSessionReport(packageName: String, executionMode: String, cacheDir: String)

    /** Grava o relatório completo da sessão (saída limpa ou exceção Java) e devolve o JSON. */
    external fun writeSessionReport(exitReason: String, javaException: String?): String
}
