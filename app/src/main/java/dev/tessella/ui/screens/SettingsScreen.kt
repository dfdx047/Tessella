// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.BuildConfig
import dev.tessella.runtime.GuestController
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.runtime.R
import dev.tessella.runtime.Updates
import dev.tessella.engine.ExecutionMode
import dev.tessella.monitor.HardwareMonitorConfig
import dev.tessella.monitor.MonitorOrientation
import dev.tessella.ui.components.SectionHeader
import dev.tessella.ui.components.TessellaSwitchRow
import dev.tessella.ui.components.ThemeCustomizer
import dev.tessella.ui.components.tessellaFocusRing
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.glass.tessellaClickable
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.ui.theme.ThemeSettings

/** As seções das Configurações, na ordem do trilho/das abas. */
enum class SettingsSection(val glyph: Glyph) {
    APPEARANCE(Glyph.Palette),
    ENGINE(Glyph.Engine),
    LANGUAGE(Glyph.Language),
    DISPLAY(Glyph.Display),
    CONTROLS(Glyph.Controller),
    UPDATES(Glyph.Update),
    ADVANCED(Glyph.Sliders),
    ABOUT(Glyph.Info),
}

@Composable
private fun sectionTitle(section: SettingsSection): String = stringResource(
    when (section) {
        SettingsSection.APPEARANCE -> R.string.ui_settings_appearance
        SettingsSection.ENGINE -> R.string.ui_settings_engine
        SettingsSection.LANGUAGE -> R.string.language
        SettingsSection.DISPLAY -> R.string.ui_settings_display
        SettingsSection.CONTROLS -> R.string.ui_controls
        SettingsSection.UPDATES -> R.string.updates
        SettingsSection.ADVANCED -> R.string.ui_settings_advanced
        SettingsSection.ABOUT -> R.string.about
    },
)

/** Links oficiais do Tessella (em "Sobre"). */
const val TESSELLA_REPO_URL = "https://github.com/dfdx047/Tessella"
const val TESSELLA_YOUTUBE_URL = "https://www.youtube.com/@DFDX47"
const val TESSELLA_DISCORD_URL = "https://discord.gg/nXSANX9V6k"
const val TESSELLA_KOFI_URL = "https://ko-fi.com/dfdx047"

private enum class SettingsDialog {
    RESOLUTION,
    REFRESH,
    ASPECT,
    TARGET_FPS,
    MSAA,
    ANISOTROPY,
    IMAGE,
    CONTROLLER,
    HW_ORIENTATION,
    CHANNEL,
    LOG,
}

/**
 * Configurações em seções: um trilho à esquerda em paisagem, abas no topo em
 * retrato. L1/R1 trocam de seção. Tudo o que muda vem por parâmetro e volta
 * por lambda; só o diálogo aberto é estado local.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    section: SettingsSection,
    onSection: (SettingsSection) -> Unit,
    theme: ThemeSettings,
    onTheme: (ThemeSettings) -> Unit,
    globalMode: ExecutionMode,
    onGlobalMode: (ExecutionMode) -> Unit,
    engineOverrideCount: Int = 0,
    onClearEngineOverrides: () -> Unit = {},
    localeTag: String,
    onLocale: (String) -> Unit,
    widescreen: Boolean,
    onWidescreen: (Boolean) -> Unit,
    standalone: Boolean,
    onStandalone: (Boolean) -> Unit,
    resolution: GuestScreen.Resolution,
    onResolution: (GuestScreen.Resolution) -> Unit,
    refreshRate: Int,
    refreshChoices: List<Int>,
    onRefreshRate: (Int) -> Unit,
    aspect: GuestScreen.Aspect,
    onAspect: (GuestScreen.Aspect) -> Unit,
    targetFps: Int,
    onTargetFps: (Int) -> Unit,
    fpsUnlocked: Boolean,
    onFpsUnlocked: (Boolean) -> Unit,
    msaa: Int,
    onMsaa: (Int) -> Unit,
    anisotropy: Int,
    onAnisotropy: (Int) -> Unit,
    imageMode: Int,
    onImageMode: (Int) -> Unit,
    hwMonitor: HardwareMonitorConfig,
    onHwMonitorEnabled: (Boolean) -> Unit,
    onHwMonitorOrientation: (MonitorOrientation) -> Unit,
    onHwMonitorResetPos: () -> Unit,
    controllerMode: String,
    onControllerMode: (String) -> Unit,
    networkEnabled: Boolean,
    onNetwork: (Boolean) -> Unit,
    offlineLicense: Boolean,
    onOfflineLicense: (Boolean) -> Unit,
    updatesEnabled: Boolean,
    channel: String,
    onChannel: (String) -> Unit,
    updateStatus: Updates.Status,
    onCheckUpdates: () -> Unit,
    onOpenUpdate: () -> Unit,
    logLevel: Int,
    onLogLevel: (Int) -> Unit,
    version: String,
    appCount: Int,
    onOpenControls: () -> Unit,
    controllerTest: @Composable () -> Unit,
    onRunSetup: () -> Unit,
    onOpenLink: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val sections = remember(updatesEnabled) {
        SettingsSection.entries.filter { it != SettingsSection.UPDATES || updatesEnabled }
    }
    val current = if (section in sections) section else sections.first()
    val railFocus = remember { FocusRequester() }
    var dialog by remember { mutableStateOf<SettingsDialog?>(null) }
    fun step(delta: Int) {
        val index = sections.indexOf(current)
        onSection(sections[(index + delta + sections.size) % sections.size])
    }
    InitialFocus(railFocus, Unit)

    val body: @Composable ColumnScope.() -> Unit = {
        when (current) {
            SettingsSection.APPEARANCE -> ThemeCustomizer(theme, onTheme, Modifier.fillMaxSize())

            SettingsSection.ENGINE -> {
                Lead(stringResource(R.string.ui_engine_lead))
                ExecutionModeSelector(selected = globalMode, onSelect = { it?.let(onGlobalMode) })
                if (engineOverrideCount > 0) {
                    Spacer(Modifier.height(tokens.spacing.s))
                    NavRow(
                        title = stringResource(R.string.ui_engine_overrides_title),
                        onClick = onClearEngineOverrides,
                        summary = pluralStringResource(
                            R.plurals.ui_engine_overrides_desc,
                            engineOverrideCount,
                            engineOverrideCount,
                        ),
                        glyph = Glyph.Refresh,
                        showChevron = false,
                    )
                }
                Note(stringResource(R.string.ui_engine_note))
            }

            SettingsSection.LANGUAGE -> {
                for (tag in LANGUAGE_TAGS) {
                    SelectRow(languageName(tag), selected = tag == localeTag, onClick = { onLocale(tag) })
                }
                Note(stringResource(R.string.ui_language_note))
            }

            SettingsSection.DISPLAY -> {
                TessellaSwitchRow(
                    checked = widescreen,
                    onCheckedChange = onWidescreen,
                    title = stringResource(R.string.widescreen),
                    description = stringResource(if (widescreen) R.string.widescreen_on else R.string.widescreen_off),
                )
                TessellaSwitchRow(
                    checked = standalone,
                    onCheckedChange = onStandalone,
                    title = stringResource(R.string.own_window),
                    description = stringResource(if (standalone) R.string.own_window_on else R.string.own_window_off),
                )
                NavRow(stringResource(R.string.screen_size), { dialog = SettingsDialog.RESOLUTION }, summary = resolutionLabel(resolution))
                NavRow(stringResource(R.string.refresh_rate), { dialog = SettingsDialog.REFRESH }, summary = refreshLabel(refreshRate))
                NavRow(stringResource(R.string.aspect_title), { dialog = SettingsDialog.ASPECT }, summary = aspectLabel(aspect))
                NavRow(stringResource(R.string.target_fps_title), { dialog = SettingsDialog.TARGET_FPS }, summary = targetFpsLabel(targetFps))
                TessellaSwitchRow(
                    checked = fpsUnlocked,
                    onCheckedChange = onFpsUnlocked,
                    title = stringResource(R.string.fps_unlock),
                    description = stringResource(R.string.fps_unlock_desc),
                )
                NavRow(stringResource(R.string.msaa_title), { dialog = SettingsDialog.MSAA }, summary = samplesLabel(msaa, R.string.msaa_value))
                NavRow(stringResource(R.string.aniso_title), { dialog = SettingsDialog.ANISOTROPY }, summary = samplesLabel(anisotropy, R.string.aniso_value))
                NavRow(stringResource(R.string.image_effect), { dialog = SettingsDialog.IMAGE }, summary = imageModeLabel(imageMode))
                if (msaa > 0 && imageMode != GuestImage.MODE_OFF) {
                    ErrorNote(stringResource(R.string.msaa_postprocess_conflict))
                }
                TessellaSwitchRow(
                    checked = hwMonitor.enabled,
                    onCheckedChange = onHwMonitorEnabled,
                    title = stringResource(R.string.hw_monitor_title),
                    description = stringResource(if (hwMonitor.enabled) R.string.hw_monitor_on else R.string.hw_monitor_off),
                )
                NavRow(
                    stringResource(R.string.hw_monitor_orientation),
                    { dialog = SettingsDialog.HW_ORIENTATION },
                    summary = monitorOrientationLabel(hwMonitor.orientation),
                )
                NavRow(
                    stringResource(R.string.hw_monitor_reset_pos),
                    onHwMonitorResetPos,
                    summary = stringResource(R.string.hw_monitor_reset_desc),
                    showChevron = false,
                )
                Note(stringResource(R.string.ui_display_note))
            }

            SettingsSection.CONTROLS -> {
                Lead(stringResource(R.string.ui_controls_desc))
                NavRow(
                    stringResource(R.string.controller_mode_title),
                    { dialog = SettingsDialog.CONTROLLER },
                    summary = controllerModeLabel(controllerMode),
                    glyph = Glyph.Controller,
                )
                NavRow(
                    stringResource(R.string.ui_controls_configure),
                    onOpenControls,
                    summary = stringResource(R.string.ui_controls_global_desc),
                    glyph = Glyph.Controller,
                )
                Spacer(Modifier.height(tokens.spacing.s))
                SectionHeader(stringResource(R.string.ui_ctest_title))
                controllerTest()
                Note(stringResource(R.string.global_controller_note))
            }

            SettingsSection.UPDATES -> {
                NavRow(stringResource(R.string.update_channel), { dialog = SettingsDialog.CHANNEL }, summary = channelName(channel), glyph = Glyph.Layers)
                NavRow(
                    stringResource(R.string.update_check_now),
                    onCheckUpdates,
                    summary = updateSummary(channel, updateStatus),
                    glyph = Glyph.Refresh,
                    showChevron = false,
                )
                if (updateStatus is Updates.Status.Checking) Meter(null)
                if (updateStatus is Updates.Status.Available) {
                    GlyphButton(stringResource(R.string.ui_update_view), Glyph.Update, onOpenUpdate, primary = true)
                }
            }

            SettingsSection.ADVANCED -> {
                TessellaSwitchRow(
                    checked = networkEnabled,
                    onCheckedChange = onNetwork,
                    title = stringResource(R.string.network),
                    description = stringResource(if (networkEnabled) R.string.network_on else R.string.network_off),
                )
                TessellaSwitchRow(
                    checked = offlineLicense,
                    onCheckedChange = onOfflineLicense,
                    title = stringResource(R.string.license_compat),
                    description = stringResource(if (offlineLicense) R.string.license_compat_on else R.string.license_compat_off),
                )
                NavRow(stringResource(R.string.log_level), { dialog = SettingsDialog.LOG }, summary = stringResource(logLevelLabel(logLevel)), glyph = Glyph.Stats)
                NavRow(
                    stringResource(R.string.ui_setup_again),
                    onRunSetup,
                    summary = stringResource(R.string.ui_setup_again_desc),
                    glyph = Glyph.Sparkle,
                )
                Note(stringResource(R.string.global_advanced_defaults_note))
            }

            SettingsSection.ABOUT -> AboutBody(version, appCount, onOpenLink)
        }
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onShoulderButtons(onPrevious = { step(-1) }, onNext = { step(1) }),
    ) {
        val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
        val pad = if (landscape) tokens.spacing.xl else tokens.spacing.l
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = tokens.spacing.s)) {
            TopBar(stringResource(R.string.settings), onBack) {
                if (landscape) KeyHint(stringResource(R.string.ui_button_lr), stringResource(R.string.ui_hint_section))
            }
            if (landscape) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.l)) {
                    GlassPanel(Modifier.width(232.dp).fillMaxHeight(), contentPadding = PaddingValues(tokens.spacing.s)) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .focusRestorer(railFocus)
                                .verticalScroll(rememberScrollState())
                                .padding(tokens.spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xxs),
                        ) {
                            for (item in sections) {
                                RailItem(
                                    title = sectionTitle(item),
                                    glyph = item.glyph,
                                    selected = item == current,
                                    onClick = { onSection(item) },
                                    modifier = if (item == current) Modifier.focusRequester(railFocus) else Modifier,
                                )
                            }
                        }
                    }
                    SectionContent(current, Modifier.weight(1f).fillMaxHeight(), body)
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .focusRestorer(railFocus)
                        .horizontalScroll(rememberScrollState())
                        .padding(tokens.spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
                ) {
                    for (item in sections) {
                        TabChip(
                            sectionTitle(item),
                            selected = item == current,
                            onClick = { onSection(item) },
                            glyph = item.glyph,
                            modifier = if (item == current) Modifier.focusRequester(railFocus) else Modifier,
                        )
                    }
                }
                Spacer(Modifier.height(tokens.spacing.s))
                SectionContent(current, Modifier.fillMaxWidth().weight(1f), body)
            }
        }
    }

    when (dialog) {
        SettingsDialog.RESOLUTION -> ChoiceDialog(
            title = stringResource(R.string.screen_size),
            options = GuestScreen.Resolution.entries.map { it to resolutionLabel(it) },
            selected = resolution,
            onPick = {
                dialog = null
                onResolution(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.REFRESH -> ChoiceDialog(
            title = stringResource(R.string.refresh_rate),
            options = refreshChoices.map { it to refreshLabel(it) },
            selected = refreshRate,
            onPick = {
                dialog = null
                onRefreshRate(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.ASPECT -> ChoiceDialog(
            title = stringResource(R.string.aspect_title),
            options = GuestScreen.Aspect.entries.map { it to aspectLabel(it) },
            selected = aspect,
            onPick = {
                dialog = null
                onAspect(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.TARGET_FPS -> ChoiceDialog(
            title = stringResource(R.string.target_fps_title),
            options = GuestScreen.TARGET_FPS_CHOICES.map { it to targetFpsLabel(it) },
            selected = targetFps,
            onPick = {
                dialog = null
                onTargetFps(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.MSAA -> ChoiceDialog(
            title = stringResource(R.string.msaa_title),
            options = GuestScreen.MSAA_CHOICES.map { it to samplesLabel(it, R.string.msaa_value) },
            selected = msaa,
            onPick = {
                dialog = null
                onMsaa(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.ANISOTROPY -> ChoiceDialog(
            title = stringResource(R.string.aniso_title),
            options = GuestScreen.ANISOTROPY_CHOICES.map { it to samplesLabel(it, R.string.aniso_value) },
            selected = anisotropy,
            onPick = {
                dialog = null
                onAnisotropy(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.IMAGE -> ChoiceDialog(
            title = stringResource(R.string.image_effect),
            options = listOf(GuestImage.MODE_OFF, GuestImage.MODE_SHARPEN, GuestImage.MODE_SMAA).map { it to imageModeLabel(it) },
            selected = imageMode,
            onPick = {
                dialog = null
                onImageMode(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.CONTROLLER -> ChoiceDialog(
            title = stringResource(R.string.controller_mode_title),
            options = listOf(
                GuestController.MODE_NATIVE to stringResource(R.string.controller_mode_native),
                GuestController.MODE_XBOX to stringResource(R.string.controller_mode_xbox),
                GuestController.MODE_OFF to stringResource(R.string.controller_mode_off),
            ),
            selected = GuestController.normalizeMode(controllerMode),
            onPick = {
                dialog = null
                onControllerMode(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.HW_ORIENTATION -> ChoiceDialog(
            title = stringResource(R.string.hw_monitor_orientation),
            options = MonitorOrientation.entries.map { it to monitorOrientationLabel(it) },
            selected = hwMonitor.orientation,
            onPick = {
                dialog = null
                onHwMonitorOrientation(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.CHANNEL -> ChoiceDialog(
            title = stringResource(R.string.update_channel),
            options = listOf(Updates.RELEASE, Updates.NIGHTLY).map { it to channelName(it) },
            selected = channel,
            onPick = {
                dialog = null
                onChannel(it)
            },
            onDismiss = { dialog = null },
        )
        SettingsDialog.LOG -> ChoiceDialog(
            title = stringResource(R.string.log_level),
            options = LOG_LEVELS.map { it to stringResource(logLevelLabel(it)) },
            selected = logLevel,
            onPick = {
                dialog = null
                onLogLevel(it)
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun Lead(text: String) {
    val tokens = LocalTessella.current
    Text(text, style = tokens.type.body, color = tokens.textSecondary, modifier = Modifier.padding(bottom = tokens.spacing.xs))
}

@Composable
private fun Note(text: String) {
    val tokens = LocalTessella.current
    Text(text, style = tokens.type.bodySmall, color = tokens.textDisabled, modifier = Modifier.padding(top = tokens.spacing.xs))
}

/** Item do trilho de seções: glifo e título; a seção ativa fica acesa. */
@Composable
private fun RailItem(
    title: String,
    glyph: Glyph,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.medium)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .tessellaFocusRing(focused, shape)
            .clip(shape)
            .background(
                when {
                    selected -> tokens.accent.copy(alpha = 0.18f)
                    focused -> tokens.textPrimary.copy(alpha = 0.08f)
                    else -> tokens.textPrimary.copy(alpha = 0f)
                },
            )
            .tessellaClickable(source, role = Role.Tab, onClick = onClick)
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(glyph, size = 18.dp, color = if (selected) tokens.accentText else tokens.textSecondary)
        Spacer(Modifier.width(tokens.spacing.m))
        Text(
            title,
            style = tokens.type.titleSmall,
            color = if (selected) tokens.textPrimary else tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SectionContent(
    section: SettingsSection,
    modifier: Modifier,
    body: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalTessella.current
    // A aparência tem rolagem e prévia próprias (ThemeCustomizer); as outras
    // seções rolam aqui.
    GlassPanel(modifier, contentPadding = PaddingValues(tokens.spacing.l)) {
        if (section == SettingsSection.APPEARANCE) {
            Column(Modifier.fillMaxSize(), content = body)
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(tokens.spacing.xs),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
                content = body,
            )
        }
    }
}

@Composable
private fun AboutBody(version: String, appCount: Int, onOpenLink: (String) -> Unit) {
    val tokens = LocalTessella.current
    val resolvedVersion = version.ifBlank { BuildConfig.VERSION_NAME }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        TessellaMark(size = 84.dp)
        Wordmark()
        Spacer(Modifier.height(tokens.spacing.xs))
        Text(
            stringResource(R.string.ui_about_version_code, resolvedVersion, BuildConfig.VERSION_CODE),
            style = tokens.type.mono,
            color = tokens.accentText,
        )
        Text(
            stringResource(R.string.ui_about_author),
            style = tokens.type.label,
            color = tokens.textPrimary,
        )
        Text(
            pluralStringResource(R.plurals.ui_game_count, appCount, appCount),
            style = tokens.type.bodySmall,
            color = tokens.textSecondary,
        )
        Spacer(Modifier.height(tokens.spacing.m))
        Text(
            stringResource(R.string.ui_about_description),
            style = tokens.type.body,
            color = tokens.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.height(tokens.spacing.s))
    SectionHeader(stringResource(R.string.ui_about_links))
    NavRow(
        stringResource(R.string.ui_about_youtube_title),
        { onOpenLink(TESSELLA_YOUTUBE_URL) },
        summary = stringResource(R.string.ui_about_youtube_desc),
        glyph = Glyph.YouTube,
    )
    NavRow(
        stringResource(R.string.ui_about_discord_title),
        { onOpenLink(TESSELLA_DISCORD_URL) },
        summary = stringResource(R.string.ui_about_discord_desc),
        glyph = Glyph.Discord,
    )
    NavRow(
        stringResource(R.string.ui_about_kofi_title),
        { onOpenLink(TESSELLA_KOFI_URL) },
        summary = stringResource(R.string.ui_about_kofi_desc),
        glyph = Glyph.Kofi,
    )
    NavRow(
        stringResource(R.string.ui_about_github_title),
        { onOpenLink(TESSELLA_REPO_URL) },
        summary = stringResource(R.string.ui_about_github_desc),
        glyph = Glyph.GitHub,
    )
    Spacer(Modifier.height(tokens.spacing.s))
    SectionHeader(stringResource(R.string.ui_about_credits))
    Text(stringResource(R.string.ui_about_credits_body), style = tokens.type.bodySmall, color = tokens.textSecondary)
    Text(stringResource(R.string.about_license), style = tokens.type.overline, color = tokens.textDisabled)
}

/** Ícone redondo usado pelos passos/estados: um glifo num disco tingido. */
@Composable
fun GlyphDisc(glyph: Glyph, modifier: Modifier = Modifier, active: Boolean = true) {
    val tokens = LocalTessella.current
    androidx.compose.foundation.layout.Box(
        modifier
            .size(40.dp)
            .clip(RoundedCornerShape(tokens.radii.medium))
            .background(if (active) tokens.accent.copy(alpha = 0.18f) else tokens.textPrimary.copy(alpha = 0.06f)),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, size = 20.dp, color = if (active) tokens.accentText else tokens.textSecondary)
    }
}
