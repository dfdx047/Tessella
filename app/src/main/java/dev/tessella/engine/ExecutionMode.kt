// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import android.content.Context
import android.content.SharedPreferences

/**
 * Como o código ARM 32-bit do jogo vira código ARM64.
 *
 * - [DYNAMIC_JIT]: o Dynarmic traduz cada bloco quando ele roda pela primeira vez
 *   (comportamento original do tessella, sem nada a mais).
 * - [STATIC_RECOMP_FULL]: o Game Inspector analisa as bibliotecas do jogo e toda
 *   entrada de código descoberta é traduzida antes da execução; o que a análise não
 *   alcança cai no JIT (fallback).
 * - [HYBRID_AUTO]: só o perfil quente (o que rodou em sessões anteriores) é
 *   traduzido antes; o resto é JIT. Aprende sozinho a cada sessão.
 */
enum class ExecutionMode(val id: Int, val key: String) {
    DYNAMIC_JIT(0, "dynamic_jit"),
    STATIC_RECOMP_FULL(1, "static_recomp_full"),
    HYBRID_AUTO(2, "hybrid_auto");

    companion object {
        /** Aceita a chave (`static_recomp_full`) e o nome que o runtime grava nas estatísticas (`STATIC_RECOMP_FULL`). */
        fun fromKey(key: String?): ExecutionMode? =
            entries.firstOrNull { it.key == key } ?: entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
    }
}

/**
 * Modo global e sobreposições por jogo. SharedPreferences com applicationContext:
 * nenhuma referência de Activity fica presa aqui.
 */
object EngineSettings {
    private const val PREFS = "tessella_engine"
    private const val KEY_GLOBAL = "mode.global"
    private const val PREFIX_GAME = "mode.game."

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun globalMode(context: Context): ExecutionMode = globalMode(prefs(context))

    internal fun globalMode(prefs: SharedPreferences): ExecutionMode =
        ExecutionMode.fromKey(prefs.getString(KEY_GLOBAL, null)) ?: ExecutionMode.DYNAMIC_JIT

    fun setGlobalMode(context: Context, mode: ExecutionMode) {
        setGlobalMode(prefs(context), mode)
    }

    internal fun setGlobalMode(prefs: SharedPreferences, mode: ExecutionMode) {
        prefs.edit().putString(KEY_GLOBAL, mode.key).commit()
    }

    /** null = segue o global. */
    fun gameOverride(context: Context, packageName: String): ExecutionMode? =
        gameOverride(prefs(context), packageName)

    internal fun gameOverride(prefs: SharedPreferences, packageName: String): ExecutionMode? =
        ExecutionMode.fromKey(prefs.getString(PREFIX_GAME + packageName, null))

    fun setGameOverride(context: Context, packageName: String, mode: ExecutionMode?) {
        setGameOverride(prefs(context), packageName, mode)
    }

    internal fun setGameOverride(prefs: SharedPreferences, packageName: String, mode: ExecutionMode?) {
        prefs.edit().apply {
            if (mode == null) remove(PREFIX_GAME + packageName) else putString(PREFIX_GAME + packageName, mode.key)
        }.commit()
    }

    fun modeFor(context: Context, packageName: String): ExecutionMode =
        modeFor(prefs(context), packageName)

    internal fun modeFor(prefs: SharedPreferences, packageName: String): ExecutionMode =
        gameOverride(prefs, packageName) ?: globalMode(prefs)

    /** Pacotes que possuem sobrescrita individual de motor (não seguem o global). */
    fun overriddenPackages(context: Context): Set<String> = overriddenPackages(prefs(context))

    internal fun overriddenPackages(prefs: SharedPreferences): Set<String> =
        prefs.all.keys
            .asSequence()
            .filter { it.startsWith(PREFIX_GAME) && ExecutionMode.fromKey(prefs.getString(it, null)) != null }
            .map { it.removePrefix(PREFIX_GAME) }
            .toSet()

    /** Remove todas as sobrescritas individuais para todos os jogos seguirem o motor global. */
    fun clearAllGameOverrides(context: Context): Int = clearAllGameOverrides(prefs(context))

    internal fun clearAllGameOverrides(prefs: SharedPreferences): Int {
        val keys = prefs.all.keys.filter { it.startsWith(PREFIX_GAME) }
        if (keys.isEmpty()) return 0
        prefs.edit().apply {
            for (key in keys) remove(key)
        }.commit()
        return keys.size
    }
}
