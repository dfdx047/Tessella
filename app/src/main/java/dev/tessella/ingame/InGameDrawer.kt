// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ingame

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tessella.runtime.GuestController
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.runtime.R
import dev.tessella.engine.ExecutionMode
import dev.tessella.monitor.MonitorOrientation

/**
 * Right-side slide-over drawer hosted above the running guest stage.
 * Splits controls into live instant tweaks (Section 1) and restart-required overrides (Section 2).
 */
@Composable
fun InGameDrawer(
    visible: Boolean,
    guestTitle: String,
    snapshot: InGameMenuSnapshot,
    accentColor: Color,
    notices: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onSelectTargetFps: (Int) -> Unit,
    onToggleFpsUnlocked: (Boolean) -> Unit,
    onToggleMonitorEnabled: (Boolean) -> Unit,
    onSelectMonitorOrientation: (MonitorOrientation) -> Unit,
    onResetMonitorPosition: () -> Unit,
    onEditControls: () -> Unit,
    onOpenMemory: () -> Unit,
    onExitGame: () -> Unit,
    onUpdateDraft: ((RestartOverridesDraft) -> RestartOverridesDraft) -> Unit,
    onApplyAndRestart: () -> Unit,
) {
    val scrimColor = remember { Color.Black.copy(alpha = 0.55f.coerceIn(0f, 1f)) }
    val drawerBg = remember { Color(0xFF12161F).copy(alpha = 0.96f.coerceIn(0f, 1f)) }
    val cardBg = remember { Color.White.copy(alpha = 0.05f.coerceIn(0f, 1f)) }
    val borderColor = remember { Color.White.copy(alpha = 0.14f.coerceIn(0f, 1f)) }
    val mutedText = remember { Color(0xFFB5BECC) }
    val badgeBg = remember(accentColor) { accentColor.copy(alpha = 0.20f.coerceIn(0f, 1f)) }
    val dangerBg = remember { Color(0xFFE05252).copy(alpha = 0.18f.coerceIn(0f, 1f)) }
    val dangerBorder = remember { Color(0xFFE05252).copy(alpha = 0.45f.coerceIn(0f, 1f)) }
    val firstFocus = remember { FocusRequester() }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.CenterEnd,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInHorizontally(initialOffsetX = { it }),
                exit = slideOutHorizontally(targetOffsetX = { it }),
            ) {
                LaunchedEffect(visible) {
                    if (visible) runCatching { firstFocus.requestFocus() }
                }
                Column(
                    Modifier
                        .fillMaxHeight()
                        .widthIn(min = 300.dp, max = 380.dp)
                        .fillMaxWidth(0.82f)
                        .background(drawerBg)
                        .border(1.dp, borderColor)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(16.dp),
                ) {
                    // Header
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = stringResource(R.string.ingame_menu_title),
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (guestTitle.isNotBlank()) {
                                Text(
                                    text = guestTitle,
                                    color = mutedText,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val activeEngineShort = stringResource(
                                when (snapshot.effectiveEngineMode) {
                                    ExecutionMode.DYNAMIC_JIT -> R.string.ui_mode_short_jit
                                    ExecutionMode.HYBRID_AUTO -> R.string.ui_mode_short_hybrid
                                    ExecutionMode.STATIC_RECOMP_FULL -> R.string.ui_mode_short_static
                                },
                            )
                            Text(
                                text = "${stringResource(R.string.ingame_active_engine, activeEngineShort)} · ${stringResource(R.string.ingame_shortcut_hint)}",
                                color = accentColor.copy(alpha = 0.9f.coerceIn(0f, 1f)),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        DrawerChip(
                            label = stringResource(R.string.ingame_close),
                            selected = false,
                            accentColor = accentColor,
                            modifier = Modifier.focusRequester(firstFocus),
                            onClick = onDismiss,
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (notices.isNotEmpty()) {
                            val warnBg = Color(0xFFFFB74D).copy(alpha = 0.14f.coerceIn(0f, 1f))
                            val warnBorder = Color(0xFFFFB74D).copy(alpha = 0.45f.coerceIn(0f, 1f))
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(warnBg)
                                    .border(1.dp, warnBorder, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.notices_panel_title),
                                    color = Color(0xFFFFD180),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                for (msg in notices) {
                                    Text(
                                        text = "• $msg",
                                        color = Color(0xFFFFE7C2),
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                    )
                                }
                            }
                        }

                        // Section 1: Live (instant)
                        SectionTitle(
                            title = stringResource(R.string.ingame_section_live),
                            badge = null,
                            accentColor = accentColor,
                            badgeBg = badgeBg,
                        )

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(cardBg)
                                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            // Target FPS chips
                            LabeledChipGroup(
                                label = stringResource(R.string.target_fps_title),
                                options = GuestScreen.TARGET_FPS_CHOICES.map { fps ->
                                    val text = if (fps <= 0) {
                                        stringResource(R.string.ingame_ctrl_off)
                                    } else {
                                        fps.toString()
                                    }
                                    fps to text
                                },
                                selected = snapshot.targetFps,
                                accentColor = accentColor,
                                onSelect = onSelectTargetFps,
                            )

                            DrawerSwitchRow(
                                title = stringResource(R.string.fps_unlock),
                                checked = snapshot.fpsUnlocked,
                                accentColor = accentColor,
                                onCheckedChange = onToggleFpsUnlocked,
                            )

                            DrawerSwitchRow(
                                title = stringResource(R.string.hw_monitor_title),
                                checked = snapshot.hwMonitor.enabled,
                                accentColor = accentColor,
                                onCheckedChange = onToggleMonitorEnabled,
                            )

                            LabeledChipGroup(
                                label = stringResource(R.string.hw_monitor_orientation),
                                options = listOf(
                                    MonitorOrientation.HORIZONTAL to stringResource(R.string.hw_monitor_horizontal),
                                    MonitorOrientation.VERTICAL to stringResource(R.string.hw_monitor_vertical),
                                ),
                                selected = snapshot.hwMonitor.orientation,
                                accentColor = accentColor,
                                onSelect = onSelectMonitorOrientation,
                            )

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DrawerActionButton(
                                    label = stringResource(R.string.hw_monitor_reset_pos),
                                    bgColor = cardBg,
                                    borderColor = borderColor,
                                    textColor = Color.White,
                                    modifier = Modifier.weight(1f),
                                    onClick = onResetMonitorPosition,
                                )
                                DrawerActionButton(
                                    label = stringResource(R.string.ingame_edit_controls),
                                    bgColor = badgeBg,
                                    borderColor = accentColor.copy(alpha = 0.5f.coerceIn(0f, 1f)),
                                    textColor = Color.White,
                                    modifier = Modifier.weight(1f),
                                    onClick = onEditControls,
                                )
                            }

                            DrawerActionButton(
                                label = stringResource(R.string.ingame_memory_cheats),
                                bgColor = badgeBg,
                                borderColor = accentColor.copy(alpha = 0.5f.coerceIn(0f, 1f)),
                                textColor = Color.White,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = onOpenMemory,
                            )

                            DrawerActionButton(
                                label = stringResource(R.string.ingame_exit_game),
                                bgColor = dangerBg,
                                borderColor = dangerBorder,
                                textColor = Color(0xFFFFB4B4),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = onExitGame,
                            )
                        }

                        // Section 2: Restart required
                        SectionTitle(
                            title = stringResource(R.string.ingame_section_restart),
                            badge = stringResource(R.string.ingame_badge_restart),
                            accentColor = accentColor,
                            badgeBg = badgeBg,
                        )

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(cardBg)
                                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            val draft = snapshot.draft
                            LabeledChipGroup(
                                label = stringResource(R.string.screen_size),
                                options = listOf(
                                    GuestScreen.Resolution.AUTO to stringResource(R.string.resolution_auto),
                                    GuestScreen.Resolution.P720 to "720p",
                                    GuestScreen.Resolution.P1080 to "1080p",
                                    GuestScreen.Resolution.P1440 to "1440p",
                                    GuestScreen.Resolution.P2160 to "2160p",
                                    GuestScreen.Resolution.NATIVE to stringResource(R.string.ingame_ctrl_native),
                                ),
                                selected = draft.resolution,
                                accentColor = accentColor,
                                onSelect = { picked -> onUpdateDraft { it.copy(resolution = picked) } },
                            )

                            LabeledChipGroup(
                                label = stringResource(R.string.aspect_title),
                                options = listOf(
                                    GuestScreen.Aspect.ERA to "4:3",
                                    GuestScreen.Aspect.PANEL to "16:9",
                                    GuestScreen.Aspect.WIDE_21_9 to "21:9",
                                    GuestScreen.Aspect.SUPER_32_9 to "32:9",
                                ),
                                selected = draft.aspect,
                                accentColor = accentColor,
                                onSelect = { picked -> onUpdateDraft { it.copy(aspect = picked) } },
                            )

                            LabeledChipGroup(
                                label = stringResource(R.string.msaa_title),
                                options = GuestScreen.MSAA_CHOICES.map { m ->
                                    m to if (m <= 0) stringResource(R.string.ingame_ctrl_off) else "${m}x"
                                },
                                selected = draft.msaa,
                                accentColor = accentColor,
                                onSelect = { picked -> onUpdateDraft { it.copy(msaa = picked) } },
                            )

                            LabeledChipGroup(
                                label = stringResource(R.string.aniso_title),
                                options = GuestScreen.ANISOTROPY_CHOICES.map { a ->
                                    a to if (a <= 0) stringResource(R.string.ingame_ctrl_off) else "${a}x"
                                },
                                selected = draft.anisotropy,
                                accentColor = accentColor,
                                onSelect = { picked -> onUpdateDraft { it.copy(anisotropy = picked) } },
                            )

                            LabeledChipGroup(
                                label = stringResource(R.string.image_effect),
                                options = listOf(
                                    GuestImage.MODE_OFF to stringResource(R.string.ingame_ctrl_off),
                                    GuestImage.MODE_SHARPEN to stringResource(R.string.image_effect_sharpen),
                                    GuestImage.MODE_SMAA to stringResource(R.string.image_effect_smaa),
                                ),
                                selected = draft.imageMode,
                                accentColor = accentColor,
                                onSelect = { picked -> onUpdateDraft { it.copy(imageMode = picked) } },
                            )
                            if (draft.msaa > 0 && draft.imageMode != GuestImage.MODE_OFF) {
                                Text(
                                    text = stringResource(R.string.msaa_postprocess_conflict),
                                    color = Color(0xFFFFCA58),
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                )
                            }

                            val globalShort = stringResource(
                                when (snapshot.globalEngineMode) {
                                    ExecutionMode.DYNAMIC_JIT -> R.string.ui_mode_short_jit
                                    ExecutionMode.HYBRID_AUTO -> R.string.ui_mode_short_hybrid
                                    ExecutionMode.STATIC_RECOMP_FULL -> R.string.ui_mode_short_static
                                },
                            )
                            LabeledChipGroup(
                                label = stringResource(R.string.ingame_engine_mode),
                                options = listOf<Pair<ExecutionMode?, String>>(
                                    null to "${stringResource(R.string.ingame_mode_global)} ($globalShort)",
                                    ExecutionMode.DYNAMIC_JIT to stringResource(R.string.ui_mode_short_jit),
                                    ExecutionMode.HYBRID_AUTO to stringResource(R.string.ui_mode_short_hybrid),
                                    ExecutionMode.STATIC_RECOMP_FULL to stringResource(R.string.ui_mode_short_static),
                                ),
                                selected = draft.engineMode,
                                accentColor = accentColor,
                                onSelect = { picked -> onUpdateDraft { it.copy(engineMode = picked) } },
                            )

                            LabeledChipGroup(
                                label = stringResource(R.string.controller_mode_title),
                                options = listOf(
                                    GuestController.MODE_NATIVE to stringResource(R.string.ingame_ctrl_native),
                                    GuestController.MODE_XBOX to stringResource(R.string.ingame_ctrl_xbox),
                                    GuestController.MODE_OFF to stringResource(R.string.ingame_ctrl_off),
                                ),
                                selected = GuestController.normalizeMode(draft.controllerMode),
                                accentColor = accentColor,
                                onSelect = { picked -> onUpdateDraft { it.copy(controllerMode = picked) } },
                            )

                            if (snapshot.hasPendingRestartChanges) {
                                Text(
                                    text = stringResource(R.string.ingame_pending_changes),
                                    color = accentColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }

                            val applyActive = snapshot.hasPendingRestartChanges
                            val applyBg = if (applyActive) accentColor.copy(alpha = 0.85f.coerceIn(0f, 1f)) else cardBg
                            val applyBorder = if (applyActive) accentColor else borderColor
                            val applyText = if (applyActive) Color.White else mutedText
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(applyBg)
                                    .border(1.dp, applyBorder, RoundedCornerShape(10.dp))
                                    .then(if (applyActive) Modifier.clickable(onClick = onApplyAndRestart) else Modifier)
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.ingame_apply_restart),
                                    color = applyText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(
    title: String,
    badge: String?,
    accentColor: Color,
    badgeBg: Color,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = Color(0xFFD6DEEC),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (badge != null) {
            Text(
                text = badge,
                color = accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeBg)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun DrawerSwitchRow(
    title: String,
    checked: Boolean,
    accentColor: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accentColor.copy(alpha = 0.85f.coerceIn(0f, 1f)),
            ),
        )
    }
}

@Composable
private fun <T> LabeledChipGroup(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    accentColor: Color,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color(0xFFB5BECC), fontSize = 12.sp)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((value, text) in options) {
                DrawerChip(
                    label = text,
                    selected = value == selected,
                    accentColor = accentColor,
                    onClick = { onSelect(value) },
                )
            }
        }
    }
}

@Composable
private fun DrawerChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (selected) accentColor.copy(alpha = 0.28f.coerceIn(0f, 1f)) else Color.White.copy(alpha = 0.06f.coerceIn(0f, 1f))
    val border = if (selected) accentColor else Color.White.copy(alpha = 0.14f.coerceIn(0f, 1f))
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else Color(0xFFD0D7E3),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun DrawerActionButton(
    label: String,
    bgColor: Color,
    borderColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
