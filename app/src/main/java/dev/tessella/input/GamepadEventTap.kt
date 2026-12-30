// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/**
 * Escuta teclas e eixos de controle de uma janela sem depender da Activity:
 * embrulha o Window.Callback enquanto houver ouvintes. Usado pela tela de
 * ajustes (captura de botão, teste de controle), que roda no app biblioteca
 * sem fiação extra do integrador.
 */
internal object GamepadEventTap {

    fun interface Listener {
        /** true consome o evento (a Activity não o recebe). */
        fun onEvent(event: InputEvent): Boolean
    }

    private class TapCallback(val delegate: Window.Callback) : Window.Callback by delegate {
        val listeners = ArrayList<Listener>()

        private fun offer(event: InputEvent): Boolean {
            // O mais recente primeiro: uma captura aberta por cima de um painel
            // de teste vê o evento antes dele.
            for (i in listeners.indices.reversed()) {
                if (listeners[i].onEvent(event)) return true
            }
            return false
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            offer(event) || delegate.dispatchKeyEvent(event)

        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
            offer(event) || delegate.dispatchGenericMotionEvent(event)
    }

    fun add(window: Window, listener: Listener): () -> Unit {
        val tap = window.callback as? TapCallback ?: TapCallback(window.callback).also { window.callback = it }
        tap.listeners += listener
        return {
            tap.listeners -= listener
            if (tap.listeners.isEmpty() && window.callback === tap) window.callback = tap.delegate
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Recebe os eventos de controle da janela enquanto [enabled]. */
@Composable
internal fun GamepadEventEffect(enabled: Boolean = true, onEvent: (InputEvent) -> Boolean) {
    val activity = LocalContext.current.findActivity()
    val current = rememberUpdatedState(onEvent)
    DisposableEffect(activity, enabled) {
        val window = activity?.window
        if (!enabled || window == null) {
            onDispose { }
        } else {
            val remove = GamepadEventTap.add(window) { current.value(it) }
            onDispose { remove() }
        }
    }
}
