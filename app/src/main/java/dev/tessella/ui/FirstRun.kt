// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui

import android.content.Context
import androidx.core.content.edit

/**
 * O assistente de primeira execução já foi concluído (ou pulado)?
 * SharedPreferences "tessella_ui", chave [KEY_DONE]. Reabrir o assistente pelas
 * Configurações não apaga a marca.
 */
object FirstRun {
    const val PREFS = "tessella_ui"
    const val KEY_DONE = "onboarding_done"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isDone(context: Context): Boolean = prefs(context).getBoolean(KEY_DONE, false)

    fun markDone(context: Context) {
        prefs(context).edit(commit = true) { putBoolean(KEY_DONE, true) }
    }
}
