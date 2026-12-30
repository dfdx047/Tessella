// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.ui.theme.LocalTessella

/**
 * GANCHO DE CONTROLES — tela provisória.
 *
 * O mapeamento de controles vem do pacote `dev.tessella.input`
 * (`ControlsSettingsScreen(packageName, profileFile, onBack)`), que ainda não
 * está nesta árvore. Até lá, a entrada "Controles" da página do jogo e das
 * Configurações chega aqui: explica o que vem e oferece o teste de controle
 * ([controllerTest]). Para integrar, troque a chamada desta tela no `Shell()`
 * (ramo `Screen.Controls` do MainActivity) pela tela do pacote de entrada.
 */
@Composable
fun ControlsHookScreen(
    gameLabel: String?,
    onBack: () -> Unit,
    controllerTest: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val backFocus = remember { FocusRequester() }
    InitialFocus(backFocus, Unit)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
        val pad = if (landscape) tokens.spacing.xl else tokens.spacing.l
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = tokens.spacing.s)) {
            TopBar(stringResource(R.string.ui_controls), onBack, subtitle = gameLabel ?: stringResource(R.string.ui_controls_all_games), backFocus = backFocus)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(tokens.spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
                ) {
                    SectionPanel(stringResource(R.string.ui_controls_mapping), glyph = Glyph.Controller) {
                        Text(stringResource(R.string.ui_controls_pending), style = tokens.type.body, color = tokens.textSecondary)
                    }
                    SectionPanel(stringResource(R.string.ui_ctest_title), glyph = Glyph.Sliders) {
                        controllerTest()
                    }
                }
            }
        }
    }
}
