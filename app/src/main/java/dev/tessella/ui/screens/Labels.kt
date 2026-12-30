// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.tessella.runtime.TessellaLog
import dev.tessella.runtime.GuestController
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.runtime.R
import dev.tessella.runtime.Updates
import dev.tessella.monitor.MonitorOrientation
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Idiomas oferecidos, na ordem do seletor ("" = o do sistema). */
val LANGUAGE_TAGS = listOf("", "en", "pt-BR", "es")

@Composable
fun languageName(tag: String): String = when (tag) {
    "" -> stringResource(R.string.language_system)
    "en" -> stringResource(R.string.ui_lang_en)
    "pt-BR" -> stringResource(R.string.ui_lang_pt_br)
    "es" -> stringResource(R.string.ui_lang_es)
    else -> tag
}

/** O texto de um nível de log; o próprio log grava o nome em inglês. */
@StringRes
fun logLevelLabel(level: Int): Int = when (level) {
    TessellaLog.OFF -> R.string.log_level_off
    TessellaLog.ERROR -> R.string.log_level_error
    TessellaLog.WARN -> R.string.log_level_warn
    TessellaLog.DEBUG -> R.string.log_level_debug
    TessellaLog.TRACE -> R.string.log_level_trace
    else -> R.string.log_level_info
}

/** Do mais silencioso ao mais verboso. */
val LOG_LEVELS = listOf(TessellaLog.OFF, TessellaLog.ERROR, TessellaLog.WARN, TessellaLog.INFO, TessellaLog.DEBUG, TessellaLog.TRACE)

@Composable
fun channelName(channel: String): String = stringResource(
    if (channel == Updates.NIGHTLY) R.string.update_channel_nightly else R.string.update_channel_release,
)

/** O estado da última verificação, como a linha "verificar agora" mostra. */
@Composable
fun updateSummary(channel: String, status: Updates.Status): String {
    val name = channelName(channel)
    return when (status) {
        Updates.Status.Idle -> stringResource(R.string.update_check, name)
        Updates.Status.Checking -> stringResource(R.string.update_checking)
        Updates.Status.UpToDate -> stringResource(R.string.update_up_to_date, name)
        is Updates.Status.Available -> stringResource(R.string.update_available, status.update.version)
        is Updates.Status.Failed -> stringResource(R.string.update_failed)
    }
}

/** O tamanho de tela de uma escolha; o nativo nomeia os pixels do painel. */
@Composable
fun resolutionLabel(resolution: GuestScreen.Resolution): String = when (resolution) {
    GuestScreen.Resolution.AUTO -> stringResource(R.string.resolution_auto)
    GuestScreen.Resolution.P720 -> stringResource(R.string.ui_resolution_size, 1280, 720)
    GuestScreen.Resolution.P1080 -> stringResource(R.string.ui_resolution_size, 1920, 1080)
    GuestScreen.Resolution.P1440 -> stringResource(R.string.ui_resolution_size, 2560, 1440)
    GuestScreen.Resolution.P2160 -> stringResource(R.string.ui_resolution_size, 3840, 2160)
    GuestScreen.Resolution.NATIVE -> {
        val (short, long) = GuestScreen.panelSize(LocalContext.current)
        stringResource(R.string.resolution_native, long, short)
    }
}

@Composable
fun refreshLabel(hz: Int): String =
    if (hz == GuestScreen.AUTO_RATE) stringResource(R.string.refresh_auto) else stringResource(R.string.ui_refresh_hz, hz)

@Composable
fun imageModeLabel(mode: Int): String = when (mode) {
    GuestImage.MODE_SHARPEN -> stringResource(R.string.image_effect_sharpen)
    GuestImage.MODE_SMAA -> stringResource(R.string.image_effect_smaa)
    else -> stringResource(R.string.image_effect_off)
}

@Composable
fun aspectLabel(aspect: GuestScreen.Aspect): String = when (aspect) {
    GuestScreen.Aspect.ERA -> stringResource(R.string.aspect_era)
    GuestScreen.Aspect.PANEL -> stringResource(R.string.aspect_panel)
    GuestScreen.Aspect.WIDE_21_9 -> stringResource(R.string.aspect_21_9)
    GuestScreen.Aspect.SUPER_32_9 -> stringResource(R.string.aspect_32_9)
}

@Composable
fun targetFpsLabel(fps: Int): String =
    if (fps <= 0) stringResource(R.string.target_fps_off) else stringResource(R.string.target_fps_value, fps)

/** "Do jogo" para zero, senão o número no formato dado (4x, 16x). */
@Composable
fun samplesLabel(value: Int, format: Int): String =
    if (value <= 0) stringResource(R.string.graphics_game_default) else stringResource(format, value)

/** Nome do modo de encaminhamento do controle físico. */
@Composable
fun controllerModeLabel(mode: String): String = stringResource(
    when (GuestController.normalizeMode(mode)) {
        GuestController.MODE_XBOX -> R.string.controller_mode_xbox
        GuestController.MODE_OFF -> R.string.controller_mode_off
        else -> R.string.controller_mode_native
    },
)

@Composable
fun monitorOrientationLabel(orientation: MonitorOrientation): String = stringResource(
    if (orientation == MonitorOrientation.VERTICAL) R.string.hw_monitor_vertical else R.string.hw_monitor_horizontal,
)

@Composable
fun boolLabel(enabled: Boolean): String =
    stringResource(if (enabled) R.string.setting_enabled else R.string.setting_disabled)

@Composable
fun inheritLabel(globalText: String): String =
    stringResource(R.string.display_inherit, globalText)

/** A API GL do arquivo ([GuestImage.detect]). */
@Composable
fun glApiLabel(detection: GuestImage.Detection): String {
    val label = stringResource(
        when (detection.api) {
            GuestImage.Api.UNKNOWN -> R.string.gl_api_unknown
            GuestImage.Api.ES1 -> R.string.gl_api_es1
            GuestImage.Api.ES2 -> R.string.gl_api_es2
            GuestImage.Api.ES3 -> R.string.gl_api_es3
            GuestImage.Api.MIXED -> R.string.gl_api_mixed
        },
    )
    return if (detection.fromArchive) stringResource(R.string.gl_api_archive, label) else label
}

@Composable
fun sizeLabel(bytes: Long): String {
    val megabytes = bytes / 1048576.0
    return if (megabytes >= 1.0) {
        String.format(Locale.getDefault(), "%.1f %s", megabytes, stringResource(R.string.unit_mb))
    } else {
        String.format(Locale.getDefault(), "%.0f %s", bytes / 1024.0, stringResource(R.string.unit_kb))
    }
}

@Composable
fun dateLabel(milliseconds: Long): String = remember(milliseconds) {
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(milliseconds))
}

/** Número com separador de milhar do idioma atual. */
fun countLabel(value: Long): String = String.format(Locale.getDefault(), "%,d", value)
