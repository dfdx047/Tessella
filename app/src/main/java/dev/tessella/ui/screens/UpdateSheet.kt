// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.runtime.Updates
import dev.tessella.ui.components.tessellaFocusRing
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.glass.tessellaClickable
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.update.Changelog

/** Nome de um idioma do changelog no próprio idioma (endônimo). */
@Composable
fun changelogLanguageName(tag: String): String = stringResource(
    when (tag) {
        Changelog.PT -> R.string.ui_lang_pt
        Changelog.ES -> R.string.ui_lang_es
        else -> R.string.ui_lang_en
    },
)

/**
 * Abas do changelog na ordem de leitura: o idioma ativo primeiro, depois o
 * inglês (o fallback), depois o resto. Lista vazia = corpo sem marcação.
 */
fun changelogTabs(notes: String, activeTag: String): List<Pair<String, String>> {
    val sections = Changelog.sections(notes)
    if (sections.isEmpty()) return emptyList()
    val active = Changelog.normalize(activeTag) ?: Changelog.EN
    val order = (listOf(active, Changelog.EN) + Changelog.LANGUAGES + sections.keys).distinct()
    return order.mapNotNull { tag -> sections[tag]?.let { tag to it } }
}

/**
 * A oferta de uma versão nova: versão, changelog em abas por idioma (L1/R1
 * trocam), progresso do download ao vivo, instalar e "depois". O download só
 * começa quando pedido: um nightly tem dezenas de megabytes.
 */
@Composable
fun UpdateSheet(
    update: Updates.Update,
    download: Int,
    onInstall: () -> Unit,
    onLater: () -> Unit,
) {
    val tokens = LocalTessella.current
    val busy = download >= 0
    val activeTag = LocalConfiguration.current.locales[0].toLanguageTag()
    val tabs = remember(update.notes, activeTag) { changelogTabs(update.notes, activeTag) }
    var tab by remember(tabs) { mutableIntStateOf(0) }
    val installFocus = remember { FocusRequester() }
    val maxHeight = windowHeight() * 0.42f

    TessellaDialog(
        onDismiss = { if (!busy) onLater() },
        maxWidth = 620.dp,
        modifier = Modifier.onShoulderButtons(
            onPrevious = { if (tabs.isNotEmpty()) tab = (tab - 1 + tabs.size) % tabs.size },
            onNext = { if (tabs.isNotEmpty()) tab = (tab + 1) % tabs.size },
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(tokens.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.Update, size = 22.dp, color = tokens.accentText) }
            Spacer(Modifier.width(tokens.spacing.m))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.update_title), style = tokens.type.title)
                Text(
                    stringResource(R.string.ui_update_version, update.version),
                    style = tokens.type.mono,
                    color = tokens.accentText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (tabs.size > 1) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(tokens.spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
            ) {
                tabs.forEachIndexed { index, (tag, _) ->
                    TabChip(changelogLanguageName(tag), selected = index == tab, onClick = { tab = index })
                }
            }
        }

        val text = when {
            tabs.isNotEmpty() -> tabs[tab.coerceIn(0, tabs.size - 1)].second
            else -> update.notes.trim()
        }
        if (text.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .clip(RoundedCornerShape(tokens.radii.small))
                    .background(tokens.textPrimary.copy(alpha = 0.05f))
                    .verticalScroll(rememberScrollState())
                    .padding(tokens.spacing.m),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            ) {
                ChangelogBlocks(text)
            }
        } else {
            Text(stringResource(R.string.update_detail, update.version), style = tokens.type.body, color = tokens.textSecondary)
        }

        if (busy) {
            Meter(download / 100f)
            Text(stringResource(R.string.update_downloading, download), style = tokens.type.bodySmall, color = tokens.textSecondary)
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tabs.size > 1) {
                KeyHint(stringResource(R.string.ui_button_lr), stringResource(R.string.ui_hint_language), Modifier.weight(1f))
            }
            GlyphButton(stringResource(R.string.ui_update_later), null, onLater, enabled = !busy)
            GlyphButton(stringResource(R.string.ui_update_now), Glyph.Update, onInstall, primary = true, enabled = !busy, focusRequester = installFocus)
        }
    }
    InitialFocus(installFocus, Unit)
}

/** O markdown simples do changelog: títulos, itens e parágrafos. */
@Composable
fun ChangelogBlocks(markdown: String) {
    val tokens = LocalTessella.current
    val blocks = remember(markdown) { Changelog.blocks(markdown) }
    for (block in blocks) {
        when (block) {
            is Changelog.Block.Heading -> Text(
                block.text,
                style = if (block.level <= 2) tokens.type.titleSmall else tokens.type.label,
                color = tokens.accentText,
                modifier = Modifier.padding(top = tokens.spacing.xs),
            )
            is Changelog.Block.Bullet -> Row {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(tokens.accent),
                )
                Spacer(Modifier.width(tokens.spacing.s))
                Text(block.text, style = tokens.type.bodySmall, color = tokens.textPrimary)
            }
            is Changelog.Block.Paragraph -> Text(block.text, style = tokens.type.bodySmall, color = tokens.textSecondary)
        }
    }
}

/** Aba em pílula: focável, selecionada com o destaque. */
@Composable
fun TabChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.pill)
    Row(
        modifier
            .tessellaFocusRing(focused, shape)
            .clip(shape)
            .background(
                when {
                    selected -> tokens.accent
                    focused -> tokens.textPrimary.copy(alpha = 0.14f)
                    else -> tokens.textPrimary.copy(alpha = 0.06f)
                },
            )
            .border(1.dp, if (selected) tokens.accent else tokens.panelBorder, shape)
            .tessellaClickable(source, role = Role.Tab, onClick = onClick)
            .padding(horizontal = tokens.spacing.l, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
    ) {
        if (glyph != null) GlyphIcon(glyph, size = 16.dp, color = if (selected) tokens.onAccent else tokens.textPrimary)
        Text(text, style = tokens.type.label, color = if (selected) tokens.onAccent else tokens.textPrimary, maxLines = 1)
    }
}

/** Cartão discreto na biblioteca quando há atualização; dispensável. */
@Composable
fun UpdateBanner(
    version: String,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    GlassPanel(
        modifier.fillMaxWidth(),
        selected = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = tokens.spacing.l,
            vertical = tokens.spacing.s,
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
            GlyphIcon(Glyph.Update, size = 22.dp, color = tokens.accentText)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.update_title), style = tokens.type.titleSmall, maxLines = 1)
                Text(
                    stringResource(R.string.ui_update_version, version),
                    style = tokens.type.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            GlyphButton(stringResource(R.string.ui_update_view), null, onOpen, primary = true)
            GlassIconButton(Glyph.Close, stringResource(R.string.ui_dismiss), onDismiss, size = 38.dp)
        }
    }
}
