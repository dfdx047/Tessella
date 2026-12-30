// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.ApkInfo
import dev.tessella.runtime.GuestController
import dev.tessella.runtime.GuestDevice
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.runtime.R
import dev.tessella.runtime.Silence
import dev.tessella.engine.LastRunReport
import dev.tessella.inspector.AotLibrarySummary
import dev.tessella.inspector.AotMapSummary
import dev.tessella.monitor.MonitorOrientation
import dev.tessella.ui.components.TessellaSwitchRow
import dev.tessella.ui.theme.LocalTessella

/**
 * Os ajustes que pertencem a um jogo e não ao container inteiro: tela
 * (resolução e taxa; nulo = segue o global), rede, framework de serviços e
 * as entradas de silêncio do SDK de proteção do jogo.
 */
@Composable
fun GameSettingsScreen(
    app: ApkInfo,
    resolution: GuestScreen.Resolution?,
    globalResolution: GuestScreen.Resolution,
    onResolution: (GuestScreen.Resolution?) -> Unit,
    refreshRate: Int?,
    globalRefreshRate: Int,
    refreshChoices: List<Int>,
    onRefreshRate: (Int?) -> Unit,
    aspect: GuestScreen.Aspect?,
    globalAspect: GuestScreen.Aspect,
    onAspect: (GuestScreen.Aspect?) -> Unit,
    targetFps: Int?,
    globalTargetFps: Int,
    onTargetFps: (Int?) -> Unit,
    fpsUnlocked: Boolean?,
    globalFpsUnlocked: Boolean,
    onFpsUnlocked: (Boolean?) -> Unit,
    msaa: Int?,
    globalMsaa: Int,
    onMsaa: (Int?) -> Unit,
    anisotropy: Int?,
    globalAnisotropy: Int,
    onAnisotropy: (Int?) -> Unit,
    imageMode: Int?,
    globalImageMode: Int,
    onImageMode: (Int?) -> Unit,
    hwMonitorEnabled: Boolean?,
    globalHwMonitorEnabled: Boolean,
    onHwMonitorEnabled: (Boolean?) -> Unit,
    hwMonitorOrientation: MonitorOrientation?,
    globalHwMonitorOrientation: MonitorOrientation,
    onHwMonitorOrientation: (MonitorOrientation?) -> Unit,
    onResetHwMonitorPos: () -> Unit,
    device: GuestDevice.Profile?,
    onDevice: (GuestDevice.Profile?) -> Unit,
    networkEnabled: Boolean?,
    globalNetworkEnabled: Boolean,
    onNetwork: (Boolean?) -> Unit,
    offlineLicense: Boolean?,
    globalOfflineLicense: Boolean,
    onOfflineLicense: (Boolean?) -> Unit,
    controllerMode: String?,
    globalControllerMode: String,
    onControllerMode: (String?) -> Unit,
    frameworkShown: Boolean,
    onFramework: (Boolean) -> Unit,
    silenceState: Silence.State,
    onSilence: () -> Unit,
    onControls: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    aotMapSummary: AotMapSummary? = null,
    aotMapBusy: Boolean = false,
    aotMapError: String? = null,
    onAnalyzeAotMap: () -> Unit = {},
    onExportAotJson: (AotMapSummary) -> String? = { null },
    lastRunReport: LastRunReport? = null,
) {
    val tokens = LocalTessella.current
    val context = LocalContext.current
    var resolutionOpen by remember { mutableStateOf(false) }
    var refreshOpen by remember { mutableStateOf(false) }
    var aspectOpen by remember { mutableStateOf(false) }
    var targetFpsOpen by remember { mutableStateOf(false) }
    var fpsUnlockedOpen by remember { mutableStateOf(false) }
    var msaaOpen by remember { mutableStateOf(false) }
    var anisoOpen by remember { mutableStateOf(false) }
    var imageOpen by remember { mutableStateOf(false) }
    var hwEnabledOpen by remember { mutableStateOf(false) }
    var hwOrientationOpen by remember { mutableStateOf(false) }
    var deviceOpen by remember { mutableStateOf(false) }
    var networkOpen by remember { mutableStateOf(false) }
    var licenseOpen by remember { mutableStateOf(false) }
    var controllerOpen by remember { mutableStateOf(false) }
    var aotJsonOpen by remember { mutableStateOf(false) }
    var aotJsonFeedback by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }
    InitialFocus(firstFocus, app.path)

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
        val pad = if (landscape) tokens.spacing.xl else tokens.spacing.l
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = tokens.spacing.s)) {
            TopBar(stringResource(R.string.ui_game_settings), onBack, subtitle = app.label)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(tokens.spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
                ) {
                    SectionPanel(stringResource(R.string.ui_settings_display), glyph = Glyph.Display) {
                        NavRow(
                            title = stringResource(R.string.screen_size),
                            summary = resolution?.let { resolutionLabel(it) }
                                ?: stringResource(R.string.display_inherit, resolutionLabel(globalResolution)),
                            onClick = { resolutionOpen = true },
                            focusRequester = firstFocus,
                        )
                        NavRow(
                            title = stringResource(R.string.refresh_rate),
                            summary = refreshRate?.let { refreshLabel(it) }
                                ?: stringResource(R.string.display_inherit, refreshLabel(globalRefreshRate)),
                            onClick = { refreshOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.aspect_title),
                            summary = aspect?.let { aspectLabel(it) }
                                ?: inheritLabel(aspectLabel(globalAspect)),
                            onClick = { aspectOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.target_fps_title),
                            summary = targetFps?.let { targetFpsLabel(it) }
                                ?: inheritLabel(targetFpsLabel(globalTargetFps)),
                            onClick = { targetFpsOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.fps_unlock),
                            summary = fpsUnlocked?.let { boolLabel(it) }
                                ?: inheritLabel(boolLabel(globalFpsUnlocked)),
                            onClick = { fpsUnlockedOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.msaa_title),
                            summary = msaa?.let { samplesLabel(it, R.string.msaa_value) }
                                ?: inheritLabel(samplesLabel(globalMsaa, R.string.msaa_value)),
                            onClick = { msaaOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.aniso_title),
                            summary = anisotropy?.let { samplesLabel(it, R.string.aniso_value) }
                                ?: inheritLabel(samplesLabel(globalAnisotropy, R.string.aniso_value)),
                            onClick = { anisoOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.image_effect),
                            summary = imageMode?.let { imageModeLabel(it) }
                                ?: inheritLabel(imageModeLabel(globalImageMode)),
                            onClick = { imageOpen = true },
                        )
                        val effectiveMsaa = msaa ?: globalMsaa
                        val effectiveImage = imageMode ?: globalImageMode
                        if (effectiveMsaa > 0 && effectiveImage != GuestImage.MODE_OFF) {
                            ErrorNote(stringResource(R.string.msaa_postprocess_conflict))
                        }
                        NavRow(
                            title = stringResource(R.string.hw_monitor_title),
                            summary = hwMonitorEnabled?.let { boolLabel(it) }
                                ?: inheritLabel(boolLabel(globalHwMonitorEnabled)),
                            onClick = { hwEnabledOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.hw_monitor_orientation),
                            summary = hwMonitorOrientation?.let { monitorOrientationLabel(it) }
                                ?: inheritLabel(monitorOrientationLabel(globalHwMonitorOrientation)),
                            onClick = { hwOrientationOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.hw_monitor_reset_pos),
                            summary = stringResource(R.string.hw_monitor_reset_desc),
                            showChevron = false,
                            onClick = onResetHwMonitorPos,
                        )
                        Text(stringResource(R.string.graphics_next_launch), style = tokens.type.bodySmall, color = tokens.textSecondary)
                    }
                    SectionPanel(stringResource(R.string.ui_section_app), glyph = Glyph.Sliders) {
                        NavRow(
                            title = stringResource(R.string.network),
                            summary = networkEnabled?.let {
                                stringResource(if (it) R.string.network_on else R.string.network_off)
                            } ?: inheritLabel(
                                stringResource(if (globalNetworkEnabled) R.string.network_on else R.string.network_off),
                            ),
                            onClick = { networkOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.license_compat),
                            summary = offlineLicense?.let {
                                stringResource(if (it) R.string.license_compat_on else R.string.license_compat_off)
                            } ?: inheritLabel(
                                stringResource(if (globalOfflineLicense) R.string.license_compat_on else R.string.license_compat_off),
                            ),
                            onClick = { licenseOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.controller_mode_title),
                            summary = controllerMode?.let { controllerModeLabel(it) }
                                ?: inheritLabel(controllerModeLabel(globalControllerMode)),
                            onClick = { controllerOpen = true },
                        )
                        TessellaSwitchRow(
                            checked = frameworkShown,
                            onCheckedChange = onFramework,
                            title = stringResource(R.string.services_framework),
                            description = stringResource(
                                if (frameworkShown) R.string.services_framework_shown else R.string.services_framework_hidden,
                            ),
                        )
                        NavRow(
                            title = stringResource(R.string.device_title),
                            summary = deviceLabel(device ?: GuestDevice.Profile.REAL),
                            onClick = { deviceOpen = true },
                        )
                        NavRow(
                            title = stringResource(R.string.silence),
                            summary = stringResource(
                                when (silenceState) {
                                    Silence.State.DEFAULT -> R.string.silence_state_default
                                    Silence.State.EDITED -> R.string.silence_state_edited
                                    Silence.State.OFF -> R.string.silence_state_off
                                },
                            ),
                            onClick = onSilence,
                        )
                        NavRow(
                            title = stringResource(R.string.ui_controls),
                            summary = stringResource(R.string.ui_controls_game_desc),
                            glyph = Glyph.Controller,
                            onClick = onControls,
                        )
                    }
                    AotMapSection(
                        summary = aotMapSummary,
                        busy = aotMapBusy,
                        error = aotMapError,
                        onAnalyze = onAnalyzeAotMap,
                        onOpenJson = {
                            aotJsonFeedback = null
                            aotJsonOpen = true
                        },
                    )
                    LastRunReportSection(lastRunReport)
                }
            }
        }
    }

    if (resolutionOpen) {
        val options = listOf<Pair<GuestScreen.Resolution?, String>>(
            null to stringResource(R.string.display_inherit, resolutionLabel(globalResolution)),
        ) + GuestScreen.Resolution.entries.map { it to resolutionLabel(it) }
        ChoiceDialog(
            title = stringResource(R.string.screen_size),
            options = options,
            selected = resolution,
            onPick = {
                resolutionOpen = false
                onResolution(it)
            },
            onDismiss = { resolutionOpen = false },
        )
    }
    if (deviceOpen) {
        ChoiceDialog(
            title = stringResource(R.string.device_title),
            options = GuestDevice.Profile.entries.map<GuestDevice.Profile, Pair<GuestDevice.Profile?, String>> { it to deviceLabel(it) },
            selected = device ?: GuestDevice.Profile.REAL,
            onPick = {
                deviceOpen = false
                onDevice(it?.takeIf { p -> p != GuestDevice.Profile.REAL })
            },
            onDismiss = { deviceOpen = false },
        )
    }
    if (targetFpsOpen) {
        val options = listOf<Pair<Int?, String>>(
            null to inheritLabel(targetFpsLabel(globalTargetFps)),
        ) + GuestScreen.TARGET_FPS_CHOICES.map { it to targetFpsLabel(it) }
        ChoiceDialog(
            title = stringResource(R.string.target_fps_title),
            options = options,
            selected = targetFps,
            onPick = {
                targetFpsOpen = false
                onTargetFps(it)
            },
            onDismiss = { targetFpsOpen = false },
        )
    }
    if (fpsUnlockedOpen) {
        val options = listOf<Pair<Boolean?, String>>(
            null to inheritLabel(boolLabel(globalFpsUnlocked)),
            true to boolLabel(true),
            false to boolLabel(false),
        )
        ChoiceDialog(
            title = stringResource(R.string.fps_unlock),
            options = options,
            selected = fpsUnlocked,
            onPick = {
                fpsUnlockedOpen = false
                onFpsUnlocked(it)
            },
            onDismiss = { fpsUnlockedOpen = false },
        )
    }
    if (msaaOpen) {
        val options = listOf<Pair<Int?, String>>(
            null to inheritLabel(samplesLabel(globalMsaa, R.string.msaa_value)),
        ) + GuestScreen.MSAA_CHOICES.map { it to samplesLabel(it, R.string.msaa_value) }
        ChoiceDialog(
            title = stringResource(R.string.msaa_title),
            options = options,
            selected = msaa,
            onPick = {
                msaaOpen = false
                onMsaa(it)
            },
            onDismiss = { msaaOpen = false },
        )
    }
    if (anisoOpen) {
        val options = listOf<Pair<Int?, String>>(
            null to inheritLabel(samplesLabel(globalAnisotropy, R.string.aniso_value)),
        ) + GuestScreen.ANISOTROPY_CHOICES.map { it to samplesLabel(it, R.string.aniso_value) }
        ChoiceDialog(
            title = stringResource(R.string.aniso_title),
            options = options,
            selected = anisotropy,
            onPick = {
                anisoOpen = false
                onAnisotropy(it)
            },
            onDismiss = { anisoOpen = false },
        )
    }
    if (imageOpen) {
        val options = listOf<Pair<Int?, String>>(
            null to inheritLabel(imageModeLabel(globalImageMode)),
        ) + listOf(GuestImage.MODE_OFF, GuestImage.MODE_SHARPEN, GuestImage.MODE_SMAA).map { it to imageModeLabel(it) }
        ChoiceDialog(
            title = stringResource(R.string.image_effect),
            options = options,
            selected = imageMode,
            onPick = {
                imageOpen = false
                onImageMode(it)
            },
            onDismiss = { imageOpen = false },
        )
    }
    if (hwEnabledOpen) {
        val options = listOf<Pair<Boolean?, String>>(
            null to inheritLabel(boolLabel(globalHwMonitorEnabled)),
            true to boolLabel(true),
            false to boolLabel(false),
        )
        ChoiceDialog(
            title = stringResource(R.string.hw_monitor_title),
            options = options,
            selected = hwMonitorEnabled,
            onPick = {
                hwEnabledOpen = false
                onHwMonitorEnabled(it)
            },
            onDismiss = { hwEnabledOpen = false },
        )
    }
    if (hwOrientationOpen) {
        val options = listOf<Pair<MonitorOrientation?, String>>(
            null to inheritLabel(monitorOrientationLabel(globalHwMonitorOrientation)),
        ) + MonitorOrientation.entries.map { it to monitorOrientationLabel(it) }
        ChoiceDialog(
            title = stringResource(R.string.hw_monitor_orientation),
            options = options,
            selected = hwMonitorOrientation,
            onPick = {
                hwOrientationOpen = false
                onHwMonitorOrientation(it)
            },
            onDismiss = { hwOrientationOpen = false },
        )
    }
    if (aspectOpen) {
        val options = listOf<Pair<GuestScreen.Aspect?, String>>(
            null to inheritLabel(aspectLabel(globalAspect)),
        ) + GuestScreen.Aspect.entries.map { it to aspectLabel(it) }
        ChoiceDialog(
            title = stringResource(R.string.aspect_title),
            options = options,
            selected = aspect,
            onPick = {
                aspectOpen = false
                onAspect(it)
            },
            onDismiss = { aspectOpen = false },
        )
    }
    if (refreshOpen) {
        val options = listOf<Pair<Int?, String>>(
            null to inheritLabel(refreshLabel(globalRefreshRate)),
        ) + refreshChoices.map { it to refreshLabel(it) }
        ChoiceDialog(
            title = stringResource(R.string.refresh_rate),
            options = options,
            selected = refreshRate,
            onPick = {
                refreshOpen = false
                onRefreshRate(it)
            },
            onDismiss = { refreshOpen = false },
        )
    }
    if (networkOpen) {
        val options = listOf<Pair<Boolean?, String>>(
            null to inheritLabel(stringResource(if (globalNetworkEnabled) R.string.network_on else R.string.network_off)),
            true to stringResource(R.string.network_on),
            false to stringResource(R.string.network_off),
        )
        ChoiceDialog(
            title = stringResource(R.string.network),
            options = options,
            selected = networkEnabled,
            onPick = {
                networkOpen = false
                onNetwork(it)
            },
            onDismiss = { networkOpen = false },
        )
    }
    if (licenseOpen) {
        val options = listOf<Pair<Boolean?, String>>(
            null to inheritLabel(stringResource(if (globalOfflineLicense) R.string.license_compat_on else R.string.license_compat_off)),
            true to stringResource(R.string.license_compat_on),
            false to stringResource(R.string.license_compat_off),
        )
        ChoiceDialog(
            title = stringResource(R.string.license_compat),
            options = options,
            selected = offlineLicense,
            onPick = {
                licenseOpen = false
                onOfflineLicense(it)
            },
            onDismiss = { licenseOpen = false },
        )
    }
    if (controllerOpen) {
        val options = listOf<Pair<String?, String>>(
            null to inheritLabel(controllerModeLabel(globalControllerMode)),
            GuestController.MODE_NATIVE to stringResource(R.string.controller_mode_native),
            GuestController.MODE_XBOX to stringResource(R.string.controller_mode_xbox),
            GuestController.MODE_OFF to stringResource(R.string.controller_mode_off),
        )
        ChoiceDialog(
            title = stringResource(R.string.controller_mode_title),
            options = options,
            selected = controllerMode?.let { GuestController.normalizeMode(it) },
            onPick = {
                controllerOpen = false
                onControllerMode(it)
            },
            onDismiss = { controllerOpen = false },
        )
    }
    val jsonSummary = aotMapSummary
    if (aotJsonOpen && jsonSummary != null) {
        val jsonText = remember(jsonSummary) { jsonSummary.toCompactJson() }
        val copiedMsg = stringResource(R.string.aot_map_copied)
        val jsonSurface = tokens.textPrimary.copy(alpha = 0.06f.coerceIn(0f, 1f))
        TessellaDialog(onDismiss = { aotJsonOpen = false }, maxWidth = 680.dp) {
            Text(stringResource(R.string.aot_map_json_title), style = tokens.type.title, color = tokens.textPrimary)
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = windowHeight() * 0.48f)
                    .clip(RoundedCornerShape(tokens.radii.small))
                    .background(jsonSurface)
                    .border(1.dp, tokens.panelBorder, RoundedCornerShape(tokens.radii.small))
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(tokens.spacing.m),
            ) {
                SelectionContainer {
                    Text(jsonText, style = tokens.type.mono, color = tokens.textPrimary)
                }
            }
            aotJsonFeedback?.let { note ->
                Text(note, style = tokens.type.bodySmall, color = tokens.accentText)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s, Alignment.End),
            ) {
                GlyphButton(
                    text = stringResource(R.string.aot_map_copy_json),
                    glyph = null,
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("tessella_aot_map", jsonText))
                        aotJsonFeedback = copiedMsg
                    },
                )
                GlyphButton(
                    text = stringResource(R.string.aot_map_export_json),
                    glyph = Glyph.Map,
                    onClick = {
                        val path = onExportAotJson(jsonSummary)
                        if (path != null) {
                            aotJsonFeedback = context.getString(R.string.aot_map_exported, path)
                        }
                    },
                )
                GlyphButton(
                    text = stringResource(R.string.ok),
                    glyph = null,
                    onClick = { aotJsonOpen = false },
                    primary = true,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AotMapSection(
    summary: AotMapSummary?,
    busy: Boolean,
    error: String?,
    onAnalyze: () -> Unit,
    onOpenJson: () -> Unit,
) {
    val tokens = LocalTessella.current
    val cardBg = tokens.textPrimary.copy(alpha = 0.04f.coerceIn(0f, 1f))
    val chipBg = tokens.accent.copy(alpha = 0.14f.coerceIn(0f, 1f))
    SectionPanel(stringResource(R.string.aot_map_section_title), glyph = Glyph.Map) {
        when {
            busy -> {
                Meter(null)
                Text(stringResource(R.string.aot_map_analyzing), style = tokens.type.bodySmall, color = tokens.accentText)
            }
            summary != null -> {
                val dateLabelText = summary.generatedAt.ifBlank { "-" }
                Text(
                    stringResource(R.string.aot_map_status_ready, dateLabelText),
                    style = tokens.type.bodySmall,
                    color = tokens.textPrimary,
                )
                Text(
                    stringResource(
                        R.string.aot_map_summary_totals,
                        summary.engine,
                        countLabel(summary.totalLibraries.toLong()),
                        countLabel(summary.totalFunctions.toLong()),
                        countLabel(summary.totalCodeBlocks.toLong()),
                    ),
                    style = tokens.type.bodySmall,
                    color = tokens.textSecondary,
                )
                for (lib in summary.libraries.take(6)) {
                    AotLibraryCard(lib, cardBg, chipBg)
                }
            }
            else -> {
                Text(
                    stringResource(R.string.aot_map_status_missing),
                    style = tokens.type.bodySmall,
                    color = tokens.textSecondary,
                )
            }
        }
        if (!error.isNullOrBlank()) {
            ErrorNote(stringResource(R.string.aot_map_failed, error))
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
        ) {
            GlyphButton(
                text = stringResource(if (summary == null) R.string.aot_map_analyze_btn else R.string.aot_map_refresh_btn),
                glyph = Glyph.Map,
                onClick = onAnalyze,
                enabled = !busy,
                primary = summary == null,
            )
            if (summary != null) {
                GlyphButton(
                    text = stringResource(R.string.aot_map_view_json),
                    glyph = Glyph.Sliders,
                    onClick = onOpenJson,
                    enabled = !busy,
                )
            }
        }
    }
}

@Composable
private fun AotLibraryCard(
    lib: AotLibrarySummary,
    cardBg: androidx.compose.ui.graphics.Color,
    chipBg: androidx.compose.ui.graphics.Color,
) {
    val tokens = LocalTessella.current
    val shape = RoundedCornerShape(tokens.radii.small)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg)
            .border(1.dp, tokens.panelBorder, shape)
            .padding(tokens.spacing.m),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                lib.name,
                style = tokens.type.body,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(
                    R.string.aot_map_lib_meta,
                    lib.abi,
                    lib.render.glesVersion,
                    lib.functionCount,
                    lib.codeBlockCount,
                ),
                style = tokens.type.mono,
                color = tokens.accentText,
                modifier = Modifier
                    .clip(RoundedCornerShape(tokens.radii.small))
                    .background(chipBg)
                    .padding(horizontal = tokens.spacing.s, vertical = tokens.spacing.xxs),
            )
        }
        val jniParts = buildList {
            if (lib.jni.jniOnLoad) add(stringResource(R.string.aot_map_jni_onload))
            if (lib.jni.likelyRegisterNatives) add(stringResource(R.string.aot_map_register_natives))
            if (lib.jni.exportCount > 0) add("Java_* (${lib.jni.exportCount})")
            if (lib.jni.sampleExports.isNotEmpty()) add(lib.jni.sampleExports.take(3).joinToString(", "))
        }
        AotCategoryLine(stringResource(R.string.aot_map_cat_jni), jniParts)

        val renderParts = buildList {
            if (lib.render.eglSwapBuffers) add(stringResource(R.string.aot_map_swap_buffers))
            if (lib.render.resolutionOverridePoint) add(stringResource(R.string.aot_map_res_override))
            if (lib.render.drawCalls.isNotEmpty()) add(lib.render.drawCalls.take(4).joinToString(", "))
        }
        AotCategoryLine(stringResource(R.string.aot_map_cat_render), renderParts)

        val inputParts = buildList {
            if (lib.inputSystem.gamepadAware) add(stringResource(R.string.aot_map_gamepad_aware))
            if (lib.inputSystem.inputQueueCalls.isNotEmpty()) add(lib.inputSystem.inputQueueCalls.take(3).joinToString(", "))
            if (lib.inputSystem.motionEventCalls.isNotEmpty()) add(lib.inputSystem.motionEventCalls.take(3).joinToString(", "))
            if (lib.inputSystem.timerCalls.isNotEmpty()) {
                add("${stringResource(R.string.aot_map_cat_timers)}: ${lib.inputSystem.timerCalls.take(3).joinToString(", ")}")
            }
        }
        AotCategoryLine(stringResource(R.string.aot_map_cat_input), inputParts)
    }
}

@Composable
private fun AotCategoryLine(label: String, parts: List<String>) {
    val tokens = LocalTessella.current
    val summary = if (parts.isEmpty()) stringResource(R.string.aot_map_none) else parts.joinToString(" · ")
    Text(
        "$label: $summary",
        style = tokens.type.bodySmall,
        color = tokens.textSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * As entradas de silêncio de um pacote como texto puro: o formato do arquivo
 * é a interface, então o que se edita é exatamente o que o arquivo guarda.
 */
@Composable
fun SilenceEditorScreen(
    title: String,
    packageName: String,
    initialText: String,
    onSave: (String) -> Unit,
    onReset: () -> String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    var text by remember(packageName) { mutableStateOf(initialText) }
    var editorFocused by remember { mutableStateOf(false) }
    val validation = remember(text) { Silence.validate(text) }
    val saveFocus = remember { FocusRequester() }
    InitialFocus(saveFocus, packageName)
    val shape = RoundedCornerShape(tokens.radii.medium)

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
        val pad = if (landscape) tokens.spacing.xl else tokens.spacing.l
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = tokens.spacing.s)) {
            TopBar(stringResource(R.string.silence), onBack, subtitle = title) {
                GlyphButton(stringResource(R.string.silence_json_template), Glyph.Data, { text = Silence.templateJson() })
                GlyphButton(stringResource(R.string.ui_reset), Glyph.Refresh, { text = onReset() })
                GlyphButton(
                    stringResource(R.string.ui_save),
                    Glyph.Check,
                    { if (validation.valid) onSave(text) },
                    primary = true,
                    enabled = validation.valid,
                    focusRequester = saveFocus,
                )
            }
            SectionPanel(packageName, Modifier.weight(1f), glyph = Glyph.Sliders) {
                Text(stringResource(R.string.silence_hint), style = tokens.type.bodySmall, color = tokens.textSecondary)
                if (validation.isJson) {
                    Text(
                        text = if (validation.valid) {
                            stringResource(R.string.silence_json_valid, validation.ruleCount)
                        } else {
                            stringResource(R.string.silence_json_invalid)
                        },
                        style = tokens.type.bodySmall,
                        color = if (validation.valid) tokens.accentText else tokens.textPrimary,
                    )
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        textStyle = tokens.type.mono.copy(color = tokens.textPrimary),
                        cursorBrush = SolidColor(tokens.accent),
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(shape)
                            .background(tokens.textPrimary.copy(alpha = 0.06f.coerceIn(0f, 1f)))
                            .border(1.dp, if (editorFocused) tokens.accent else tokens.panelBorder, shape)
                            .onFocusChanged { editorFocused = it.isFocused }
                            .padding(tokens.spacing.m),
                    )
                }
            }
        }
    }
}

/** Nome de um perfil de aparelho. */
@Composable
private fun deviceLabel(profile: GuestDevice.Profile): String =
    if (profile == GuestDevice.Profile.REAL) {
        stringResource(R.string.device_real)
    } else {
        stringResource(R.string.device_named, profile.model)
    }
