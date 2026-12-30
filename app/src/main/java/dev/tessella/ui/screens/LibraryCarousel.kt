// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.tessella.engine.ExecutionMode
import dev.tessella.engine.InspectorAnalyzer
import dev.tessella.engine.LastRunReport
import dev.tessella.engine.TessellaSession
import dev.tessella.mods.ModManager
import dev.tessella.runtime.ApkInfo
import dev.tessella.runtime.R
import dev.tessella.ui.components.IconUpscaler
import dev.tessella.ui.components.rememberUpscaledApkIcon
import dev.tessella.ui.components.tessellaFocusRing
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.glass.onGamepadA
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.ui.theme.VisualStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Cached lightweight per-game metadata shown in the carousel info panel. */
internal data class CarouselGameMeta(
    val engine: String? = null,
    val activeMods: Int = 0,
    val lastReport: LastRunReport? = null,
)

/**
 * Infinite depth icon carousel view for the Tessella library.
 *
 * - **Landscape:** Left panel shows rich metadata + action bar (Play, Game Settings,
 *   Controls, Mods, Map/Details); right stage showcases the large upscaled icon
 *   with blurred neighbors receding behind it in an infinite circular loop.
 * - **Portrait:** Upper showcase stage with large upscaled icon + blurred neighbors,
 *   above a compact info + action glass panel.
 * - Supports drag/swipe, tapping blurred neighbors, tapping the center icon, and
 *   full D-pad/analog/gamepad navigation (Left/Right infinite loop, A/X/Y/Menu).
 */
@Composable
fun LibraryCarousel(
    apps: List<ApkInfo>,
    modes: Map<String, ExecutionMode>,
    overriddenModes: Set<String>,
    running: String?,
    landscape: Boolean,
    initialFocusPath: String?,
    onSelectedChanged: (ApkInfo) -> Unit,
    onLaunch: (ApkInfo) -> Unit,
    onGameSettings: (ApkInfo) -> Unit,
    onControls: (ApkInfo) -> Unit,
    onMods: (ApkInfo) -> Unit,
    onOpenGame: (ApkInfo) -> Unit,
    onMenu: (ApkInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (apps.isEmpty()) return

    val tokens = LocalTessella.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val count = apps.size

    val initialIdx = remember(apps.size, initialFocusPath) {
        apps.indexOfFirst { it.path == initialFocusPath }.coerceAtLeast(0)
    }
    val scrollPos = remember(apps.size) { Animatable(initialIdx.toFloat()) }

    // Keep position valid when the filtered list changes.
    LaunchedEffect(initialFocusPath, apps.size) {
        val target = apps.indexOfFirst { it.path == initialFocusPath }
        if (target >= 0 && CarouselMath.nearestIndex(scrollPos.value, count) != target) {
            scrollPos.snapTo(target.toFloat())
        }
    }

    val activeIndex = CarouselMath.nearestIndex(scrollPos.value, count)
    val selectedApp = apps[activeIndex]

    LaunchedEffect(selectedApp.path) {
        onSelectedChanged(selectedApp)
    }

    // Background-loaded per-package metadata cache (engine, active mods, last run).
    val metaCache = remember { mutableStateMapOf<String, CarouselGameMeta>() }
    LaunchedEffect(selectedApp.packageName) {
        val pkg = selectedApp.packageName
        if (pkg !in metaCache) {
            val loaded = withContext(Dispatchers.IO) {
                val engine = runCatching {
                    InspectorAnalyzer.loadStructuredSummary(pkg)?.engine
                        ?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                }.getOrNull()
                val activeMods = runCatching {
                    ModManager.list(context, pkg).count { it.enabled }
                }.getOrDefault(0)
                val lastReport = runCatching {
                    LastRunReport.load(TessellaSession.cacheDir(pkg))
                }.getOrNull()
                CarouselGameMeta(engine = engine, activeMods = activeMods, lastReport = lastReport)
            }
            metaCache[pkg] = loaded
        }
    }

    // Pre-warm neighbor upscaled icons in background for 0-jank 120 FPS swiping.
    LaunchedEffect(activeIndex, apps) {
        val offsets = CarouselMath.visibleSlotOffsets(count)
        withContext(Dispatchers.Default) {
            for (slot in offsets) {
                val idx = CarouselMath.wrapIndex(activeIndex + slot, count)
                IconUpscaler.loadOrUpscale(apps[idx].iconPath)
            }
        }
    }

    val stageFocus = remember { FocusRequester() }
    InitialFocus(stageFocus, apps.size, landscape)

    fun animateBySteps(steps: Int) {
        if (count <= 1 || steps == 0) return
        scope.launch {
            val base = floor(scrollPos.value + 0.5f)
            scrollPos.animateTo(
                targetValue = base + steps.toFloat(),
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
            // Keep scrollPos bounded near [0, count) once settled to prevent float drift.
            val normalized = CarouselMath.wrapPosition(scrollPos.value, count)
            if (abs(normalized - scrollPos.value) > 0.001f) {
                scrollPos.snapTo(normalized)
            }
        }
    }

    val meta = metaCache[selectedApp.packageName]
    val mode = modes[selectedApp.packageName] ?: ExecutionMode.DYNAMIC_JIT
    val overridden = selectedApp.packageName in overriddenModes
    val launching = running == selectedApp.path

    if (landscape) {
        Row(
            modifier = modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CarouselInfoPanel(
                app = selectedApp,
                mode = mode,
                overridden = overridden,
                meta = meta,
                launching = launching,
                compact = false,
                onLaunch = { onLaunch(selectedApp) },
                onGameSettings = { onGameSettings(selectedApp) },
                onControls = { onControls(selectedApp) },
                onMods = { onMods(selectedApp) },
                onOpenGame = { onOpenGame(selectedApp) },
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight()
                    .padding(vertical = tokens.spacing.xs),
            )
            CarouselDepthStage(
                apps = apps,
                scrollPos = scrollPos,
                activeIndex = activeIndex,
                landscape = true,
                launching = launching,
                focusRequester = stageFocus,
                onStep = ::animateBySteps,
                onLaunch = { onLaunch(selectedApp) },
                onOpenGame = { onOpenGame(selectedApp) },
                onMenu = { onMenu(selectedApp) },
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight(),
            )
        }
    } else {
        Column(
            modifier = modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
        ) {
            CarouselDepthStage(
                apps = apps,
                scrollPos = scrollPos,
                activeIndex = activeIndex,
                landscape = false,
                launching = launching,
                focusRequester = stageFocus,
                onStep = ::animateBySteps,
                onLaunch = { onLaunch(selectedApp) },
                onOpenGame = { onOpenGame(selectedApp) },
                onMenu = { onMenu(selectedApp) },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            CarouselInfoPanel(
                app = selectedApp,
                mode = mode,
                overridden = overridden,
                meta = meta,
                launching = launching,
                compact = true,
                onLaunch = { onLaunch(selectedApp) },
                onGameSettings = { onGameSettings(selectedApp) },
                onControls = { onControls(selectedApp) },
                onMods = { onMods(selectedApp) },
                onOpenGame = { onOpenGame(selectedApp) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CarouselDepthStage(
    apps: List<ApkInfo>,
    scrollPos: Animatable<Float, *>,
    activeIndex: Int,
    landscape: Boolean,
    launching: Boolean,
    focusRequester: FocusRequester,
    onStep: (Int) -> Unit,
    onLaunch: () -> Unit,
    onOpenGame: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val count = apps.size
    val source = remember { MutableInteractionSource() }
    val stageFocused by source.collectIsFocusedAsState()

    BoxWithConstraints(
        modifier = modifier
            .focusRequester(focusRequester)
            .focusable(interactionSource = source)
            .onGamepadA(action = onLaunch)
            .onKeyEvent { event ->
                when (event.key) {
                    Key.DirectionLeft -> {
                        if (event.type == KeyEventType.KeyDown && count > 1) {
                            onStep(-1)
                            return@onKeyEvent true
                        }
                        count > 1
                    }
                    Key.DirectionRight -> {
                        if (event.type == KeyEventType.KeyDown && count > 1) {
                            onStep(1)
                            return@onKeyEvent true
                        }
                        count > 1
                    }
                    Key.ButtonX -> {
                        if (event.type == KeyEventType.KeyUp) onOpenGame()
                        true
                    }
                    Key.ButtonY, Key.Menu -> {
                        if (event.type == KeyEventType.KeyUp) onMenu()
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(count) {
                if (count <= 1) return@pointerInput
                val velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val stepPx = (size.width * 0.42f).coerceAtLeast(160f)
                        scope.launch {
                            scrollPos.snapTo(scrollPos.value - dragAmount / stepPx)
                        }
                    },
                    onDragEnd = {
                        val vx = velocityTracker.calculateVelocity().x
                        scope.launch {
                            val current = scrollPos.value
                            val target = when {
                                vx < -420f -> floor(current) + 1f
                                vx > 420f -> floor(current)
                                else -> floor(current + 0.5f)
                            }
                            scrollPos.animateTo(
                                targetValue = target,
                                animationSpec = spring(
                                    dampingRatio = 0.82f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                            val normalized = CarouselMath.wrapPosition(scrollPos.value, count)
                            if (abs(normalized - scrollPos.value) > 0.001f) {
                                scrollPos.snapTo(normalized)
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            val target = floor(scrollPos.value + 0.5f)
                            scrollPos.animateTo(
                                targetValue = target,
                                animationSpec = spring(
                                    dampingRatio = 0.84f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val stageW = maxWidth
        val stageH = maxHeight
        val mainIconSize: Dp = if (landscape) {
            minOf(stageW * 0.48f, stageH * 0.62f).coerceIn(156.dp, 232.dp)
        } else {
            minOf(stageW * 0.54f, stageH * 0.66f).coerceIn(148.dp, 212.dp)
        }
        val mainIconPx = with(density) { mainIconSize.toPx() }
        val stageWPx = with(density) { stageW.toPx() }
        val stepOffsetPx = (stageWPx * 0.34f).coerceAtLeast(mainIconPx * 0.72f)

        // Subtle ambient radial glow matching the active theme behind the foreground icon.
        val accentGlow = tokens.accent
        val secondaryGlow = tokens.secondary
        val isSynthwave = tokens.style == VisualStyle.SYNTHWAVE
        Box(
            Modifier
                .size(mainIconSize * 1.48f)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentGlow.copy(alpha = if (isSynthwave) 0.34f else 0.24f),
                                secondaryGlow.copy(alpha = if (isSynthwave) 0.16f else 0.08f),
                                Color.Transparent,
                            ),
                        ),
                    )
                },
        )

        // Compute visible items ordered strictly back-to-front without duplicates.
        val pos = scrollPos.value
        val baseIndex = floor(pos + 0.5f).toInt()
        val slots = CarouselMath.visibleSlotOffsets(count)
        val renderedItems = slots.map { slot ->
            val wrappedIdx = CarouselMath.wrapIndex(baseIndex + slot, count)
            val continuousDelta = if (count == 2 && slot == 1) {
                // For 2 items, keep the single neighbor cleanly offset behind/to the right
                // so the same game is never cloned on both left and right.
                val raw = CarouselMath.shortestDelta(pos, wrappedIdx, count)
                if (abs(raw) >= 0.99f) 1f else raw
            } else {
                CarouselMath.shortestDelta(pos, wrappedIdx, count)
            }
            Triple(wrappedIdx, slot, continuousDelta)
        }.sortedByDescending { abs(it.third) }

        for ((idx, slot, delta) in renderedItems) {
            val app = apps[idx]
            val dist = abs(delta).coerceIn(0f, 2.5f)
            val isForeground = idx == activeIndex && dist < 0.35f

            val scale = when {
                dist <= 1f -> 1f - 0.34f * dist
                else -> (0.66f - 0.22f * (dist - 1f)).coerceAtLeast(0.38f)
            }
            val alpha = when {
                dist <= 1f -> 1f - 0.42f * dist
                else -> (0.58f - 0.30f * (dist - 1f)).coerceAtLeast(0.20f)
            }
            val blurRadius = if (dist < 0.08f) 0.dp else (dist * 5.5f).coerceAtMost(11f).dp
            val xShiftPx = if (count == 2 && !isForeground) {
                stepOffsetPx * 0.78f * (if (delta >= 0f) 1f else -1f)
            } else {
                val compressed = if (abs(delta) <= 1f) {
                    delta * stepOffsetPx
                } else {
                    val sign = if (delta >= 0f) 1f else -1f
                    sign * (stepOffsetPx + (abs(delta) - 1f) * stepOffsetPx * 0.58f)
                }
                compressed
            }
            val yShiftPx = with(density) { (-dist * 6f).dp.toPx() }

            CarouselIconTile(
                app = app,
                size = mainIconSize,
                isForeground = isForeground,
                focused = isForeground && stageFocused,
                launching = isForeground && launching,
                blurRadius = blurRadius,
                onClick = {
                    if (isForeground) {
                        onLaunch()
                    } else if (slot != 0) {
                        onStep(slot)
                    } else {
                        val stepDir = if (delta >= 0f) 1 else -1
                        onStep(stepDir)
                    }
                },
                modifier = Modifier
                    .zIndex(10f - dist * 3f)
                    .offset { IntOffset(xShiftPx.roundToInt(), yShiftPx.roundToInt()) }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = if (isForeground && launching) 0.65f else alpha
                    },
            )
        }

        // Bottom counter + subtle prev/next touch buttons for discoverability when count > 1.
        if (count > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = tokens.spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m),
            ) {
                CarouselNavChevron(
                    glyph = Glyph.Back,
                    description = stringResource(R.string.ui_carousel_prev),
                    onClick = { onStep(-1) },
                )
                Pill(
                    text = stringResource(R.string.ui_carousel_counter, activeIndex + 1, count),
                    emphasized = stageFocused,
                )
                CarouselNavChevron(
                    glyph = Glyph.Chevron,
                    description = stringResource(R.string.ui_carousel_next),
                    onClick = { onStep(1) },
                )
            }
        }
    }
}

@Composable
private fun CarouselIconTile(
    app: ApkInfo,
    size: Dp,
    isForeground: Boolean,
    focused: Boolean,
    launching: Boolean,
    blurRadius: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val upscaled = rememberUpscaledApkIcon(app.iconPath, targetPx = IconUpscaler.DEFAULT_TARGET_PX)
    val outerRadius = (tokens.radii.large + 8.dp)
    val outerShape = RoundedCornerShape(outerRadius)
    val innerShape = RoundedCornerShape(tokens.radii.large)
    val isSynthwave = tokens.style == VisualStyle.SYNTHWAVE

    val frameBrush = when {
        isForeground && isSynthwave -> Brush.linearGradient(
            listOf(tokens.accent, tokens.secondary, tokens.accent),
        )
        isForeground -> Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.42f),
                tokens.accent.copy(alpha = 0.45f),
                tokens.panelBorder,
            ),
        )
        else -> Brush.linearGradient(
            listOf(
                tokens.panelBorder.copy(alpha = 0.5f),
                tokens.panelBorder.copy(alpha = 0.25f),
            ),
        )
    }

    val containerBg = when {
        isSynthwave -> Color(0xFF100A1F).copy(alpha = if (isForeground) 0.86f else 0.68f)
        else -> tokens.panelFill.copy(alpha = if (isForeground) 0.52f else 0.34f)
    }

    val blurModifier = if (blurRadius > 0.dp) {
        Modifier.blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .then(blurModifier)
            .then(if (isForeground) Modifier.tessellaFocusRing(focused, outerShape) else Modifier)
            .clip(outerShape)
            .background(containerBg)
            .border(
                width = if (isForeground) 2.dp else 1.dp,
                brush = frameBrush,
                shape = outerShape,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(if (isForeground) 12.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(innerShape)
                .background(tokens.textPrimary.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            if (upscaled != null) {
                Image(
                    bitmap = upscaled,
                    contentDescription = app.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = app.label.take(1).uppercase(Locale.getDefault()),
                    style = tokens.type.display.copy(fontSize = 56.sp, fontWeight = FontWeight.Bold),
                    color = tokens.accentText,
                )
            }
            // Subtle specular glass highlight along the top edge of the foreground icon.
            if (isForeground) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(size * 0.34f)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isSynthwave) 0.14f else 0.22f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
            if (launching) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Pill(stringResource(R.string.ui_launching), emphasized = true)
                }
            }
        }
    }
}

@Composable
private fun CarouselNavChevron(
    glyph: Glyph,
    description: String,
    onClick: () -> Unit,
) {
    val tokens = LocalTessella.current
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(tokens.textPrimary.copy(alpha = 0.09f))
            .border(1.dp, tokens.panelBorder, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = description,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, size = 16.dp, color = tokens.textPrimary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CarouselInfoPanel(
    app: ApkInfo,
    mode: ExecutionMode,
    overridden: Boolean,
    meta: CarouselGameMeta?,
    launching: Boolean,
    compact: Boolean,
    onLaunch: () -> Unit,
    onGameSettings: () -> Unit,
    onControls: () -> Unit,
    onMods: () -> Unit,
    onOpenGame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val activeMods = meta?.activeMods ?: 0
    val engine = meta?.engine
    val lastReport = meta?.lastReport

    GlassPanel(
        modifier = modifier,
        contentPadding = PaddingValues(if (compact) tokens.spacing.m else tokens.spacing.m),
    ) {
        Column(
            modifier = if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
        ) {
            // Scrollable metadata section in landscape; concise header in portrait.
            Column(
                modifier = if (compact) {
                    Modifier.fillMaxWidth()
                } else {
                    Modifier.weight(1f).verticalScroll(rememberScrollState())
                },
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            ) {
                Text(
                    text = app.label,
                    style = tokens.type.title,
                    color = tokens.textPrimary,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildString {
                    if (app.version.isNotBlank()) {
                        append("v")
                        append(app.version)
                        append(" · ")
                    }
                    append(app.packageName)
                }
                Text(
                    text = subtitle,
                    style = tokens.type.mono,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                ) {
                    if (app.only64Bit) {
                        Pill(stringResource(R.string.ui_only_64bit), warning = true, glyph = Glyph.Info)
                    } else {
                        ModeBadge(mode, overridden = overridden)
                    }
                    abiLabels(app).forEach { Pill(it) }
                    if (!engine.isNullOrBlank()) {
                        Pill(engine, glyph = Glyph.Engine)
                    }
                    Pill(
                        text = if (activeMods == 0) {
                            stringResource(R.string.ui_carousel_mods_none)
                        } else {
                            pluralStringResource(R.plurals.ui_carousel_mods_active, activeMods, activeMods)
                        },
                        emphasized = activeMods > 0,
                        glyph = Glyph.Layers,
                    )
                    if (lastReport != null) {
                        val sessionText = formatLastSessionPill(lastReport)
                        Pill(
                            text = sessionText,
                            warning = lastReport.isFault,
                            glyph = Glyph.Stats,
                        )
                    } else if (!compact) {
                        Pill(
                            text = stringResource(R.string.ui_carousel_no_session),
                            glyph = Glyph.Stats,
                        )
                    }
                }
                if (launching) {
                    Spacer(Modifier.height(tokens.spacing.xs))
                    Meter(null)
                    Text(
                        stringResource(R.string.ui_launching),
                        style = tokens.type.bodySmall,
                        color = tokens.accentText,
                    )
                }
            }

            // Action bar: primary Play button in theme accent color + compact 4-action bar
            // so metadata & all actions fit cleanly without clipping in both portrait and phone landscape.
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            ) {
                GlyphButton(
                    text = stringResource(if (launching) R.string.ui_launching else R.string.ui_play),
                    glyph = Glyph.Play,
                    onClick = onLaunch,
                    primary = true,
                    large = false,
                    enabled = !launching,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                ) {
                    CarouselCompactAction(
                        glyph = Glyph.Sliders,
                        label = stringResource(R.string.ui_carousel_action_settings),
                        onClick = onGameSettings,
                        modifier = Modifier.weight(1f),
                    )
                    CarouselCompactAction(
                        glyph = Glyph.Controller,
                        label = stringResource(R.string.ui_controls),
                        onClick = onControls,
                        modifier = Modifier.weight(1f),
                    )
                    CarouselCompactAction(
                        glyph = Glyph.Layers,
                        label = stringResource(R.string.ui_section_mods),
                        onClick = onMods,
                        modifier = Modifier.weight(1f),
                    )
                    CarouselCompactAction(
                        glyph = Glyph.Map,
                        label = stringResource(R.string.ui_carousel_action_details),
                        onClick = onOpenGame,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CarouselCompactAction(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.medium)
    Column(
        modifier = modifier
            .heightIn(min = 50.dp)
            .tessellaFocusRing(focused, shape)
            .clip(shape)
            .background(tokens.textPrimary.copy(alpha = if (focused) 0.16f else 0.07f))
            .border(1.dp, tokens.panelBorder, shape)
            .clickable(
                interactionSource = source,
                indication = null,
                onClickLabel = label,
                onClick = onClick,
            )
            .onGamepadA(action = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        GlyphIcon(glyph, size = 18.dp, color = tokens.textPrimary)
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = tokens.type.bodySmall.copy(fontSize = 11.sp),
            color = tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun formatLastSessionPill(report: LastRunReport): String {
    val seconds = (report.durationMs / 1000L).coerceAtLeast(0L)
    val duration = when {
        seconds >= 3600L -> "${seconds / 3600L}h ${(seconds % 3600L) / 60L}m"
        seconds >= 60L -> "${seconds / 60L}m ${seconds % 60L}s"
        else -> "${seconds}s"
    }
    return when {
        report.isFault -> stringResource(R.string.ui_carousel_last_fault, duration)
        report.avgFps >= 1.0 -> stringResource(
            R.string.ui_carousel_last_fps,
            duration,
            report.avgFps.roundToInt(),
        )
        else -> stringResource(R.string.ui_carousel_last_clean, duration)
    }
}
