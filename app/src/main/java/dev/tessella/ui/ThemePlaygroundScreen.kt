// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.ui.components.ThemeCustomizer
import dev.tessella.ui.glass.BackdropHost
import dev.tessella.ui.glass.GlassCard
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.ui.theme.TessellaTheme
import dev.tessella.ui.theme.ThemeSettings
import dev.tessella.ui.theme.ThemeStore
import dev.tessella.ui.wallpaper.Wallpaper

/**
 * Tela de demonstração do sistema visual: papel de parede ativo, vários
 * painéis de vidro focáveis e o [ThemeCustomizer], tudo ligado ao
 * [ThemeStore]. Para integrar: `setContent { ThemePlaygroundScreen() }`.
 */
@Composable
fun ThemePlaygroundScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(context) { ThemeStore.init(context.applicationContext) }
    val settings by ThemeStore.settings.collectAsState()
    ThemePlaygroundScreen(settings, onChange = { next -> ThemeStore.update { next } }, modifier = modifier)
}

/** Variante sem estado, para quem guarda as configurações em outro lugar. */
@Composable
fun ThemePlaygroundScreen(
    settings: ThemeSettings,
    onChange: (ThemeSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    TessellaTheme(settings) {
        val tokens = LocalTessella.current
        BackdropHost(
            modifier.fillMaxSize(),
            backdrop = { Wallpaper(settings.wallpaper, settings, Modifier.fillMaxSize()) },
        ) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .displayCutoutPadding()
                    .padding(tokens.spacing.l),
            ) {
                val landscape = maxWidth > maxHeight
                if (landscape) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.l)) {
                        Column(
                            Modifier
                                .weight(0.32f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
                        ) {
                            PlaygroundHeader()
                            PlaygroundCards(vertical = true)
                        }
                        GlassPanel(Modifier.weight(0.68f).fillMaxHeight()) {
                            ThemeCustomizer(settings, onChange, Modifier.fillMaxSize(), showPreview = false)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
                        PlaygroundHeader()
                        PlaygroundCards(vertical = false)
                        GlassPanel(Modifier.fillMaxWidth().weight(1f)) {
                            ThemeCustomizer(settings, onChange, Modifier.fillMaxSize(), showPreview = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaygroundHeader() {
    val tokens = LocalTessella.current
    GlassPanel(Modifier.fillMaxWidth()) {
        Column {
            Text(stringResource(R.string.theme_playground_subtitle).uppercase(), style = tokens.type.overline, color = tokens.accentText)
            Text(stringResource(R.string.theme_playground_title), style = tokens.type.headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ColumnScope.PlaygroundCards(vertical: Boolean) {
    val tokens = LocalTessella.current
    val items = listOf(
        R.string.theme_playground_library to R.string.theme_playground_library_body,
        R.string.theme_playground_controller to R.string.theme_playground_controller_body,
        R.string.theme_playground_performance to R.string.theme_playground_performance_body,
    )
    val card = @Composable { title: Int, body: Int, mod: Modifier ->
        GlassCard(
            onClick = {},
            modifier = mod,
            contentPadding = PaddingValues(tokens.spacing.m),
        ) {
            Column {
                Text(stringResource(title), style = tokens.type.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(body),
                    style = tokens.type.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (vertical) {
        items.forEach { (t, b) -> card(t, b, Modifier.fillMaxWidth()) }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s)) {
            items.forEach { (t, b) -> card(t, b, Modifier.weight(1f).padding(vertical = 2.dp)) }
        }
    }
}
