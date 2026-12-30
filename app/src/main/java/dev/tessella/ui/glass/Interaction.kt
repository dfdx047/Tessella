// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.glass

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role

/**
 * Executa [action] ao soltar o botão A do controle. Consome também o
 * KeyDown, para o sistema não gerar o DPAD_CENTER de fallback (que dispararia
 * um segundo clique). Deve vir antes do modificador focável na cadeia.
 */
fun Modifier.onGamepadA(enabled: Boolean = true, action: () -> Unit): Modifier =
    onKeyEvent { event ->
        if (!enabled || event.key != Key.ButtonA) return@onKeyEvent false
        if (event.type == KeyEventType.KeyUp) action()
        true
    }

/**
 * Clique que funciona igual com toque, D-pad (centro/Enter) e botão A do
 * controle. Sem ripple: o estado visual é responsabilidade de quem desenha
 * (anel de foco, seleção), como no [GlassPanel].
 */
fun Modifier.tessellaClickable(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier = this
    .onGamepadA(enabled, onClick)
    .clickable(
        interactionSource = interactionSource,
        indication = null,
        enabled = enabled,
        role = role,
        onClick = onClick,
    )
