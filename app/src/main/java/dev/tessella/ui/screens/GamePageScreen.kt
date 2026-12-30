// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import dev.tessella.ui.components.tessellaFocusRing
import androidx.compose.runtime.getValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.focusable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.ApkInfo
import dev.tessella.runtime.R
import dev.tessella.engine.ExecutionMode
import dev.tessella.engine.InspectorAnalyzer
import dev.tessella.engine.LastRunReport
import dev.tessella.engine.SessionStats
import dev.tessella.mods.ModManager
import dev.tessella.ui.components.TessellaSwitchRow
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.theme.LocalTessella
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** Estado do "Mapear jogo" na página do jogo. */
sealed interface MapState {
    /** Nada rodando; [mappedAt] é a data do mapa em cache, se houver. */
    data class Idle(val mappedAt: Long?) : MapState
    data object Running : MapState
    data class Done(val summary: InspectorAnalyzer.MapSummary) : MapState
    data class Failed(val message: String) : MapState
}

/**
 * A página de um jogo: destaque com os dados do arquivo e o botão Jogar,
 * modo de execução, "Mapear jogo", mods, estatísticas da última sessão e
 * atalhos para os ajustes do jogo, controles e apagar.
 */
@Composable
fun GamePageScreen(
    app: ApkInfo,
    launching: Boolean,
    launchError: String,
    glApi: String?,
    globalMode: ExecutionMode,
    modeOverride: ExecutionMode?,
    onModeOverride: (ExecutionMode?) -> Unit,
    mapState: MapState,
    mapPath: String,
    onMapGame: () -> Unit,
    mods: List<ModManager.Entry>?,
    modsPath: String,
    onToggleMod: (ModManager.Entry, Boolean) -> Unit,
    onMoveMod: (ModManager.Entry, Int) -> Unit,
    onRefreshMods: () -> Unit,
    session: SessionStats?,
    onPlay: () -> Unit,
    onBack: () -> Unit,
    onGameSettings: () -> Unit,
    onControls: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAotMap: () -> Unit = onGameSettings,
    obbFiles: List<String> = emptyList(),
    onImportData: () -> Unit = {},
    lastRunReport: LastRunReport? = null,
) {
    val tokens = LocalTessella.current
    val playFocus = remember { FocusRequester() }
    InitialFocus(playFocus, app.path)

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
        val pad = if (landscape) tokens.spacing.xl else tokens.spacing.l
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = tokens.spacing.s)) {
            TopBar(
                title = app.label,
                subtitle = app.packageName,
                onBack = onBack,
            )
            val hero: @Composable ColumnScope.() -> Unit = {
                GameHero(app, globalMode, modeOverride, launching, launchError, onPlay, playFocus)
                SectionPanel(stringResource(R.string.ui_section_game), glyph = Glyph.Sliders) {
                    NavRow(
                        stringResource(R.string.ui_game_settings),
                        onGameSettings,
                        summary = stringResource(R.string.ui_game_settings_desc),
                        glyph = Glyph.Display,
                    )
                    NavRow(
                        stringResource(R.string.ui_controls),
                        onControls,
                        summary = stringResource(R.string.ui_controls_game_desc),
                        glyph = Glyph.Controller,
                    )
                    NavRow(
                        stringResource(R.string.ui_game_data_title),
                        onImportData,
                        summary = if (obbFiles.isEmpty()) {
                            stringResource(R.string.ui_game_data_desc_empty)
                        } else {
                            stringResource(R.string.ui_game_data_desc_obbs, obbFiles.size)
                        },
                        glyph = Glyph.Data,
                    )
                    NavRow(stringResource(R.string.ui_delete), onDelete, glyph = Glyph.Trash, danger = true, showChevron = false)
                }
            }
            val sections: @Composable ColumnScope.() -> Unit = {
                SectionPanel(stringResource(R.string.ui_section_mode), glyph = Glyph.Engine) {
                    ExecutionModeSelector(
                        selected = modeOverride,
                        onSelect = onModeOverride,
                        globalMode = globalMode,
                    )
                }
                MapSection(mapState, mapPath, onMapGame, onOpenAotMap)
                ModsSection(mods, modsPath, onToggleMod, onMoveMod, onRefreshMods)
                LastRunReportSection(lastRunReport)
                if (session != null) SessionSection(session)
                DetailsSection(app, glApi)
            }
            if (landscape) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.l)) {
                    Column(
                        Modifier
                            .weight(0.4f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(tokens.spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
                        content = hero,
                    )
                    Column(
                        Modifier
                            .weight(0.6f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(tokens.spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
                        content = sections,
                    )
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(tokens.spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
                ) {
                    hero()
                    sections()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameHero(
    app: ApkInfo,
    globalMode: ExecutionMode,
    modeOverride: ExecutionMode?,
    launching: Boolean,
    launchError: String,
    onPlay: () -> Unit,
    playFocus: FocusRequester,
) {
    val tokens = LocalTessella.current
    GlassPanel(Modifier.fillMaxWidth(), contentPadding = PaddingValues(tokens.spacing.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GameIcon(app.iconPath, app.label, size = 84.dp)
                Spacer(Modifier.width(tokens.spacing.l))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs)) {
                    Text(app.label, style = tokens.type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                    ) {
                        if (app.only64Bit) Pill(stringResource(R.string.ui_only_64bit), warning = true, glyph = Glyph.Info)
                        ModeBadge(modeOverride ?: globalMode, overridden = modeOverride != null)
                        if (app.version.isNotBlank()) Pill(app.version)
                        Pill(sizeLabel(app.sizeBytes))
                        abiLabels(app).forEach { Pill(it) }
                    }
                }
            }
            if (app.only64Bit) {
                Text(
                    stringResource(R.string.ui_only_64bit_detail),
                    style = tokens.type.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            GlyphButton(
                text = stringResource(if (launching) R.string.ui_launching else R.string.ui_play),
                glyph = Glyph.Play,
                onClick = onPlay,
                primary = true,
                large = true,
                enabled = !launching,
                focusRequester = playFocus,
                modifier = Modifier.fillMaxWidth(),
            )
            if (launching) Meter(null)
            if (launchError.isNotEmpty()) ErrorNote(launchError)
        }
    }
}

/**
 * As opções de modo com uma linha de explicação cada. Com [globalMode] não
 * nulo há também "usar o global" (o valor nulo).
 */
@Composable
fun ExecutionModeSelector(
    selected: ExecutionMode?,
    onSelect: (ExecutionMode?) -> Unit,
    modifier: Modifier = Modifier,
    globalMode: ExecutionMode? = null,
    firstFocus: FocusRequester? = null,
) {
    val tokens = LocalTessella.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs)) {
        if (globalMode != null) {
            SelectRow(
                title = stringResource(R.string.ui_mode_global),
                description = stringResource(R.string.ui_mode_global_desc, modeTitle(globalMode)),
                selected = selected == null,
                onClick = { onSelect(null) },
                focusRequester = firstFocus,
            )
        }
        ExecutionMode.entries.forEachIndexed { index, mode ->
            SelectRow(
                title = modeTitle(mode),
                description = modeDescription(mode),
                selected = selected == mode,
                onClick = { onSelect(mode) },
                focusRequester = if (globalMode == null && index == 0) firstFocus else null,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapSection(state: MapState, path: String, onMap: () -> Unit, onOpenAotMap: () -> Unit) {
    val tokens = LocalTessella.current
    SectionPanel(stringResource(R.string.ui_section_map), glyph = Glyph.Map) {
        Text(stringResource(R.string.ui_map_desc), style = tokens.type.bodySmall, color = tokens.textSecondary)
        when (state) {
            is MapState.Idle -> Text(
                if (state.mappedAt != null) {
                    stringResource(R.string.ui_map_last, dateLabel(state.mappedAt))
                } else {
                    stringResource(R.string.ui_map_never)
                },
                style = tokens.type.bodySmall,
                color = tokens.textPrimary,
            )
            MapState.Running -> {
                Meter(null)
                Text(stringResource(R.string.ui_map_running), style = tokens.type.bodySmall, color = tokens.accentText)
            }
            is MapState.Done -> {
                val s = state.summary
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
                ) {
                    StatTile(stringResource(R.string.ui_map_engine), engineName(s.engine))
                    StatTile(stringResource(R.string.ui_map_libraries), countLabel(s.libraries.toLong()))
                    StatTile(stringResource(R.string.ui_map_functions), countLabel(s.functions.toLong()))
                    StatTile(stringResource(R.string.ui_map_entries), countLabel(s.codeEntries.toLong()))
                    StatTile(stringResource(R.string.ui_map_assets), countLabel(s.assets.toLong()))
                    StatTile(stringResource(R.string.ui_map_time), secondsLabel(s.millis))
                }
                if (s.warnings > 0) {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(R.plurals.ui_map_warnings, s.warnings, s.warnings),
                        style = tokens.type.bodySmall,
                        color = tokens.textSecondary,
                    )
                }
            }
            is MapState.Failed -> ErrorNote(stringResource(R.string.ui_map_failed, state.message))
        }
        Text(path, style = tokens.type.mono, color = tokens.textDisabled, maxLines = 2, overflow = TextOverflow.Ellipsis)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
        ) {
            GlyphButton(
                text = stringResource(
                    when (state) {
                        is MapState.Done -> R.string.ui_map_again
                        is MapState.Idle -> if (state.mappedAt != null) R.string.ui_map_again else R.string.ui_map_action
                        else -> R.string.ui_map_action
                    },
                ),
                glyph = Glyph.Map,
                onClick = onMap,
                enabled = state != MapState.Running,
            )
            GlyphButton(
                text = stringResource(R.string.aot_map_open_inspector),
                glyph = Glyph.Sliders,
                onClick = onOpenAotMap,
                enabled = state != MapState.Running,
            )
        }
    }
}

/** O nome do motor detectado; "unknown" vira "não identificado". */
@Composable
private fun engineName(engine: String): String =
    if (engine.isBlank() || engine == "unknown") {
        stringResource(R.string.ui_map_engine_unknown)
    } else {
        engine.replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }

@Composable
private fun secondsLabel(millis: Long): String =
    stringResource(R.string.ui_seconds, String.format(Locale.getDefault(), "%.1f", millis / 1000.0))

@Composable
private fun ModsSection(
    mods: List<ModManager.Entry>?,
    path: String,
    onToggle: (ModManager.Entry, Boolean) -> Unit,
    onMove: (ModManager.Entry, Int) -> Unit,
    onRefresh: () -> Unit,
) {
    val tokens = LocalTessella.current
    SectionPanel(
        stringResource(R.string.ui_section_mods),
        glyph = Glyph.Layers,
        trailing = {
            GlassIconButton(Glyph.Refresh, stringResource(R.string.ui_refresh), onRefresh, size = 36.dp)
        },
    ) {
        when {
            mods == null -> Meter(null)
            mods.isEmpty() -> Text(stringResource(R.string.ui_mods_empty), style = tokens.type.bodySmall, color = tokens.textSecondary)
            else -> {
                Text(stringResource(R.string.ui_mods_order), style = tokens.type.bodySmall, color = tokens.textSecondary)
                mods.forEachIndexed { index, entry ->
                    ModRow(
                        entry = entry,
                        canUp = index > 0,
                        canDown = index < mods.size - 1,
                        onToggle = { onToggle(entry, it) },
                        onUp = { onMove(entry, -1) },
                        onDown = { onMove(entry, 1) },
                    )
                }
            }
        }
        Text(stringResource(R.string.ui_mods_folder, path), style = tokens.type.mono, color = tokens.textDisabled)
    }
}

@Composable
private fun ModRow(
    entry: ModManager.Entry,
    canUp: Boolean,
    canDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
) {
    val tokens = LocalTessella.current
    val info = entry.info
    val meta = listOf(info.version, info.author).filter { it.isNotBlank() }.joinToString(" · ")
    val description = listOf(meta, info.description).filter { it.isNotBlank() }.joinToString("\n")
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.xxs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TessellaSwitchRow(
                checked = entry.enabled,
                onCheckedChange = onToggle,
                title = info.name,
                description = description.ifBlank { null },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(tokens.spacing.s))
            GlassIconButton(Glyph.Up, stringResource(R.string.ui_move_up), onUp, enabled = canUp, size = 36.dp)
            Spacer(Modifier.width(tokens.spacing.xs))
            GlassIconButton(Glyph.Down, stringResource(R.string.ui_move_down), onDown, enabled = canDown, size = 36.dp)
        }
        info.errors.take(4).forEach { ErrorNote(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionSection(session: SessionStats) {
    val tokens = LocalTessella.current
    // Só leitura, mas focável: sem isso o D-pad para no último mod e a coluna
    // nunca rola até este card.
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.large)
    SectionPanel(
        stringResource(R.string.ui_section_session),
        glyph = Glyph.Stats,
        modifier = Modifier.tessellaFocusRing(focused, shape).focusable(interactionSource = source),
    ) {
        if (session.recordedAt > 0) {
            Text(stringResource(R.string.ui_session_recorded, dateLabel(session.recordedAt)), style = tokens.type.bodySmall, color = tokens.textSecondary)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
        ) {
            if (session.mode != null) {
                val mode = ExecutionMode.fromKey(session.mode)
                StatTile(stringResource(R.string.ui_session_mode), if (mode != null) modeShortLabel(mode) else session.mode)
                StatTile(stringResource(R.string.ui_session_precompiled), countLabel(session.precompiledBlocks))
                StatTile(stringResource(R.string.ui_session_fallback), countLabel(session.fallbackJitBlocks))
                session.coverage?.let {
                    StatTile(stringResource(R.string.ui_session_coverage), stringResource(R.string.theme_percent, (it * 100).roundToInt()))
                }
                StatTile(stringResource(R.string.ui_session_precompile_time), secondsLabel(session.precompileMs.toLong()))
            }
            session.mods?.let { mods ->
                StatTile(stringResource(R.string.ui_session_overlay), countLabel(mods.overlayFiles))
                StatTile(stringResource(R.string.ui_session_redirects), countLabel(mods.overlayRedirects))
                StatTile(stringResource(R.string.ui_session_patches), "${mods.patchesApplied}/${mods.patchesApplied + mods.patchesFailed}")
            }
        }
        session.mods?.failures?.forEach { ErrorNote(it) }
    }
}

@Composable
private fun DetailsSection(app: ApkInfo, glApi: String?) {
    val tokens = LocalTessella.current
    SectionPanel(stringResource(R.string.ui_section_details), glyph = Glyph.Info) {
        InfoLine(stringResource(R.string.ui_file), File(app.path).name, mono = true)
        InfoLine(stringResource(R.string.ui_added), dateLabel(app.modifiedMs))
        InfoLine(stringResource(R.string.ui_sdk), stringResource(R.string.ui_sdk_value, app.minSdk, app.targetSdk))
        InfoLine(stringResource(R.string.ui_gl_api), glApi ?: stringResource(R.string.ui_ellipsis))
        Spacer(Modifier.height(tokens.spacing.xs))
        Text(stringResource(R.string.ui_libraries), style = tokens.type.label, color = tokens.accentText)
        val libraries = buildList {
            app.armV7.forEach { add(it to "v7a") }
            app.armV6.forEach { add(it to "v6") }
            app.arm64.forEach { add(it to "arm64") }
        }
        if (libraries.isEmpty()) {
            Text(stringResource(R.string.ui_none), style = tokens.type.bodySmall, color = tokens.textSecondary)
        } else {
            for ((name, abi) in libraries.take(MAX_LIBRARIES)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(name, style = tokens.type.mono, color = tokens.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(abi, style = tokens.type.bodySmall, color = tokens.textSecondary)
                }
            }
            if (libraries.size > MAX_LIBRARIES) {
                Text(
                    androidx.compose.ui.res.pluralStringResource(
                        R.plurals.ui_more_items,
                        libraries.size - MAX_LIBRARIES,
                        libraries.size - MAX_LIBRARIES,
                    ),
                    style = tokens.type.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val MAX_LIBRARIES = 24
