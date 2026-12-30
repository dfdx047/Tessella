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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.engine.LastRunReport
import dev.tessella.ui.theme.LocalTessella
import java.util.Locale

/**
 * Reusable "Last run" summary card with View / Copy / Export JSON actions,
 * shared by [GamePageScreen] and [GameSettingsScreen].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LastRunReportSection(
    report: LastRunReport?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val context = LocalContext.current
    var jsonOpen by remember(report) { mutableStateOf(false) }
    var feedback by remember(report) { mutableStateOf<String?>(null) }

    SectionPanel(stringResource(R.string.last_run_title), modifier = modifier, glyph = Glyph.Stats) {
        if (report == null) {
            Text(
                stringResource(R.string.last_run_empty),
                style = tokens.type.bodySmall,
                color = tokens.textSecondary,
            )
            return@SectionPanel
        }

        val statusText = when (report.exitReason) {
            LastRunReport.EXIT_SIGNAL -> stringResource(
                R.string.last_run_exit_signal,
                report.signalName.ifBlank { "SIG#${report.signalNumber}" },
            )
            LastRunReport.EXIT_JAVA_EXCEPTION -> stringResource(R.string.last_run_exit_java)
            else -> stringResource(R.string.last_run_exit_clean)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            Pill(statusText, warning = report.isFault, glyph = if (report.isFault) Glyph.Info else Glyph.Check)
            Pill(report.executionMode)
        }

        val faultDetail = report.faultDetailLabel()
        if (faultDetail.isNotBlank()) {
            ReportMetricLine(stringResource(R.string.last_run_fault_label), faultDetail)
        }
        val location = report.faultLocationLabel()
        if (location != "-") {
            ReportMetricLine(stringResource(R.string.last_run_pc_label), location)
        }
        ReportMetricLine(
            stringResource(R.string.last_run_duration_label),
            formatDurationMs(report.durationMs),
        )
        ReportMetricLine(
            stringResource(R.string.last_run_swaps_fps_label),
            String.format(Locale.US, "%d · %.1f FPS", report.swapCount, report.avgFps),
        )
        ReportMetricLine(
            stringResource(R.string.last_run_gles_errors_label),
            report.glesErrors.toString(),
        )
        val formatsLabel = if (report.swDecodedFormats.isEmpty()) {
            stringResource(R.string.last_run_sw_formats_none)
        } else {
            "${report.swDecodedFormats.joinToString(", ")} (${report.swDecodedUploads})"
        }
        ReportMetricLine(stringResource(R.string.last_run_sw_formats_label), formatsLabel)

        val effectNotices = remember(report) {
            if (report.packageName.isBlank()) {
                emptyList()
            } else {
                dev.tessella.engine.EnhancementDiagnostics.load(
                    dev.tessella.engine.TessellaSession.cacheDir(report.packageName),
                )
            }
        }
        if (effectNotices.isNotEmpty()) {
            val warnColor = androidx.compose.ui.graphics.Color(0xFFFFB74D)
            val warnBg = warnColor.copy(alpha = 0.14f.coerceIn(0f, 1f))
            val warnBorder = warnColor.copy(alpha = 0.42f.coerceIn(0f, 1f))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(tokens.radii.small))
                    .background(warnBg)
                    .border(1.dp, warnBorder, RoundedCornerShape(tokens.radii.small))
                    .padding(tokens.spacing.s),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xxs),
            ) {
                Text(
                    stringResource(R.string.notices_panel_title),
                    style = tokens.type.label,
                    color = warnColor,
                )
                for (notice in effectNotices) {
                    Text(
                        "• ${dev.tessella.engine.EnhancementDiagnostics.format(context, notice)}",
                        style = tokens.type.bodySmall,
                        color = tokens.textPrimary,
                    )
                }
            }
        }

        if (report.threads.isNotEmpty()) {
            val threadCardBg = tokens.textPrimary.copy(alpha = 0.04f.coerceIn(0f, 1f))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(tokens.radii.small))
                    .background(threadCardBg)
                    .padding(tokens.spacing.s),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xxs),
            ) {
                Text(
                    stringResource(R.string.last_run_threads_label, report.threads.size),
                    style = tokens.type.label,
                    color = tokens.textPrimary,
                )
                for (t in report.threads.take(6)) {
                    val label = buildString {
                        append("#").append(t.tid)
                        if (t.name.isNotBlank()) append(" ").append(t.name)
                        if (t.hleCall.isNotBlank()) {
                            append(" · ").append(t.hleCall)
                            if (t.hleMillis > 0) append(" (").append(t.hleMillis).append("ms)")
                        } else if (t.syscall > 0) {
                            append(" · svc=").append(t.syscall)
                        }
                        if (t.location.isNotBlank() && t.location != "0x0") {
                            append(" @ ").append(t.location)
                        }
                    }
                    Text(
                        label,
                        style = tokens.type.mono,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        feedback?.let { note ->
            Text(note, style = tokens.type.bodySmall, color = tokens.accentText)
        }

        val pretty = remember(report) { LastRunReport.prettyJson(report) }
        val copiedMsg = stringResource(R.string.last_run_copied)
        val exportFailedMsg = stringResource(R.string.last_run_export_failed)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            GlyphButton(
                text = stringResource(R.string.last_run_view_json),
                glyph = Glyph.Info,
                onClick = { jsonOpen = true },
            )
            GlyphButton(
                text = stringResource(R.string.last_run_copy_json),
                glyph = null,
                onClick = {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("tessella_last_run_report", pretty))
                    feedback = copiedMsg
                },
            )
            GlyphButton(
                text = stringResource(R.string.last_run_export_json),
                glyph = Glyph.Data,
                onClick = {
                    val file = LastRunReport.exportToShared(report)
                    feedback = if (file != null) {
                        context.getString(R.string.last_run_exported, file.absolutePath)
                    } else {
                        exportFailedMsg
                    }
                },
            )
        }
    }

    if (jsonOpen && report != null) {
        val pretty = remember(report) { LastRunReport.prettyJson(report) }
        val copiedMsg = stringResource(R.string.last_run_copied)
        val exportFailedMsg = stringResource(R.string.last_run_export_failed)
        val jsonSurface = tokens.textPrimary.copy(alpha = 0.06f.coerceIn(0f, 1f))
        TessellaDialog(onDismiss = { jsonOpen = false }, maxWidth = 680.dp) {
            Text(
                stringResource(R.string.last_run_title),
                style = tokens.type.title,
                color = tokens.textPrimary,
            )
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
                    Text(pretty, style = tokens.type.mono, color = tokens.textPrimary)
                }
            }
            feedback?.let { note ->
                Text(note, style = tokens.type.bodySmall, color = tokens.accentText)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s, Alignment.End),
            ) {
                GlyphButton(
                    text = stringResource(R.string.last_run_copy_json),
                    glyph = null,
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("tessella_last_run_report", pretty))
                        feedback = copiedMsg
                    },
                )
                GlyphButton(
                    text = stringResource(R.string.last_run_export_json),
                    glyph = Glyph.Data,
                    onClick = {
                        val file = LastRunReport.exportToShared(report)
                        feedback = if (file != null) {
                            context.getString(R.string.last_run_exported, file.absolutePath)
                        } else {
                            exportFailedMsg
                        }
                    },
                )
                GlyphButton(
                    text = stringResource(R.string.ok),
                    glyph = null,
                    onClick = { jsonOpen = false },
                    primary = true,
                )
            }
        }
    }
}

@Composable
private fun ReportMetricLine(label: String, value: String) {
    val tokens = LocalTessella.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = tokens.type.bodySmall,
            color = tokens.textSecondary,
            modifier = Modifier.padding(end = tokens.spacing.s),
        )
        Text(
            value,
            style = tokens.type.mono,
            color = tokens.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatDurationMs(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins > 0L) "${mins}m ${secs}s" else "${secs}s"
}
