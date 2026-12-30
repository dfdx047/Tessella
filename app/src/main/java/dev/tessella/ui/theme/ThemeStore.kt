// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A aparência escolhida pelo usuário, persistida em SharedPreferences
 * ("tessella_theme") e publicada como [StateFlow].
 *
 * Guarda só o `applicationContext` (nunca uma Activity), então pode viver o
 * processo inteiro. Antes de [init] o fluxo expõe os padrões e [update] muda
 * só a memória. Toda a leitura passa por [ThemeCodec.decode], que transforma
 * qualquer valor corrompido no padrão; a escrita é assíncrona (`apply`).
 */
object ThemeStore {
    const val PREFS_NAME: String = "tessella_theme"

    private val lock = Any()

    @Volatile
    private var prefs: SharedPreferences? = null

    private val state = MutableStateFlow(ThemeSettings.Default)

    /** O estado atual; emite a cada [update]. */
    val settings: StateFlow<ThemeSettings> = state.asStateFlow()

    /** Valor atual, sem precisar coletar o fluxo. */
    val current: ThemeSettings get() = state.value

    /**
     * Carrega as preferências. Idempotente e seguro de qualquer thread; chame
     * cedo (Application.onCreate ou a primeira Activity).
     */
    fun init(context: Context) {
        if (prefs != null) return
        synchronized(lock) {
            if (prefs != null) return
            val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val loaded = try {
                val all = p.all
                ThemeCodec.decode { key -> all[key] }
            } catch (_: Exception) {
                // Arquivo ilegível: segue com os padrões, que serão gravados no próximo update.
                ThemeSettings.Default
            }
            prefs = p
            state.value = loaded
        }
    }

    /** Aplica [transform] ao valor atual, sanitiza, publica e grava. */
    fun update(transform: (ThemeSettings) -> ThemeSettings) {
        synchronized(lock) {
            val next = try {
                transform(state.value).sanitized()
            } catch (_: Exception) {
                return
            }
            if (next == state.value) return
            state.value = next
            persist(next)
        }
    }

    /** Substitui tudo pelos padrões. */
    fun reset() = update { ThemeSettings.Default }

    private fun persist(settings: ThemeSettings) {
        val p = prefs ?: return
        try {
            val editor = p.edit()
            for ((key, value) in ThemeCodec.encode(settings)) {
                when (value) {
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                }
            }
            editor.commit()
        } catch (_: Exception) {
            // Sem disco não há o que fazer: o estado em memória continua válido.
        }
    }
}
