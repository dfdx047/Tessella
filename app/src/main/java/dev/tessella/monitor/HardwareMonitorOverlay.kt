// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.monitor

import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tessella.runtime.R
import dev.tessella.engine.ExecutionMode
import kotlin.math.roundToInt

/**
 * Clamps HUD pixel offsets within the container's safe-drawing bounds (screen edges + cutouts).
 */
fun clampOverlayOffsetPx(
    xPx: Float,
    yPx: Float,
    containerW: Int,
    containerH: Int,
    overlayW: Int,
    overlayH: Int,
    insetLeft: Int,
    insetTop: Int,
    insetRight: Int,
    insetBottom: Int,
): Pair<Float, Float> {
    val minX = insetLeft.toFloat().coerceAtMost(containerW.toFloat().coerceAtLeast(0f))
    val minY = insetTop.toFloat().coerceAtMost(containerH.toFloat().coerceAtLeast(0f))
    val maxX = (containerW - insetRight - overlayW).toFloat().coerceAtLeast(minX)
    val maxY = (containerH - insetBottom - overlayH).toFloat().coerceAtLeast(minY)
    val safeX = if (xPx.isFinite()) xPx else minX
    val safeY = if (yPx.isFinite()) yPx else minY
    return safeX.coerceIn(minX, maxX) to safeY.coerceIn(minY, maxY)
}

/** Converts persisted normalized `[0f, 1f]` fractions into safe-clamped pixel coordinates. */
fun fractionsToOffset(
    xFrac: Float,
    yFrac: Float,
    containerW: Int,
    containerH: Int,
    overlayW: Int,
    overlayH: Int,
    insetLeft: Int,
    insetTop: Int,
    insetRight: Int,
    insetBottom: Int,
): Pair<Float, Float> {
    val minX = insetLeft.toFloat().coerceAtMost(containerW.toFloat().coerceAtLeast(0f))
    val minY = insetTop.toFloat().coerceAtMost(containerH.toFloat().coerceAtLeast(0f))
    val maxX = (containerW - insetRight - overlayW).toFloat().coerceAtLeast(minX)
    val maxY = (containerH - insetBottom - overlayH).toFloat().coerceAtLeast(minY)
    val fx = if (xFrac.isFinite()) xFrac.coerceIn(0f, 1f) else HardwareMonitorConfig.DEFAULT_X_FRAC
    val fy = if (yFrac.isFinite()) yFrac.coerceIn(0f, 1f) else HardwareMonitorConfig.DEFAULT_Y_FRAC
    return (minX + fx * (maxX - minX)) to (minY + fy * (maxY - minY))
}

/** Converts pixel offsets back into normalized `[0f, 1f]` fractions relative to usable safe span. */
fun offsetToFractions(
    xPx: Float,
    yPx: Float,
    containerW: Int,
    containerH: Int,
    overlayW: Int,
    overlayH: Int,
    insetLeft: Int,
    insetTop: Int,
    insetRight: Int,
    insetBottom: Int,
): Pair<Float, Float> {
    val minX = insetLeft.toFloat().coerceAtMost(containerW.toFloat().coerceAtLeast(0f))
    val minY = insetTop.toFloat().coerceAtMost(containerH.toFloat().coerceAtLeast(0f))
    val maxX = (containerW - insetRight - overlayW).toFloat().coerceAtLeast(minX)
    val maxY = (containerH - insetBottom - overlayH).toFloat().coerceAtLeast(minY)
    val (clampedX, clampedY) = clampOverlayOffsetPx(
        xPx,
        yPx,
        containerW,
        containerH,
        overlayW,
        overlayH,
        insetLeft,
        insetTop,
        insetRight,
        insetBottom,
    )
    val spanX = maxX - minX
    val spanY = maxY - minY
    val fx = if (spanX > 0.5f) ((clampedX - minX) / spanX).coerceIn(0f, 1f) else 0f
    val fy = if (spanY > 0.5f) ((clampedY - minY) / spanY).coerceIn(0f, 1f) else 0f
    return fx to fy
}

/**
 * Draggable rootless hardware telemetry overlay rendered on top of the guest stage.
 * Reports its root-relative bounds via [onBoundsChanged] so touch pass-through only captures
 * drags inside the HUD pill itself.
 */
@Composable
fun HardwareMonitorHud(
    config: HardwareMonitorConfig,
    metrics: HardwareMetrics,
    onPersistPosition: (xFrac: Float, yFrac: Float) -> Unit,
    onBoundsChanged: (Rect) -> Unit,
    modifier: Modifier = Modifier,
    engineMode: ExecutionMode? = null,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeInsets = WindowInsets.safeDrawing
    val insetLeft = safeInsets.getLeft(density, layoutDirection)
    val insetTop = safeInsets.getTop(density)
    val insetRight = safeInsets.getRight(density, layoutDirection)
    val insetBottom = safeInsets.getBottom(density)

    val latestConfig by rememberUpdatedState(config)
    val latestPersist by rememberUpdatedState(onPersistPosition)

    val shape = remember { RoundedCornerShape(10.dp) }
    val bgColor = remember { Color.Black.copy(alpha = 0.72f.coerceIn(0f, 1f)) }
    val borderColor = remember { Color.White.copy(alpha = 0.16f.coerceIn(0f, 1f)) }
    val metricStyle = remember {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontFeatureSettings = "tnum",
        )
    }
    val fpsStyle = remember(metricStyle) { metricStyle.copy(fontWeight = FontWeight.Bold) }
    val dividerColor = remember { Color.White.copy(alpha = 0.25f.coerceIn(0f, 1f)) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val containerW = with(density) { maxWidth.roundToPx() }
        val containerH = with(density) { maxHeight.roundToPx() }
        var overlaySize by remember { mutableStateOf(IntSize.Zero) }
        var dragging by remember { mutableStateOf(false) }
        var offsetX by remember { mutableFloatStateOf(insetLeft.toFloat()) }
        var offsetY by remember { mutableFloatStateOf(insetTop.toFloat()) }

        LaunchedEffect(
            config.xFrac,
            config.yFrac,
            config.orientation,
            containerW,
            containerH,
            overlaySize,
            insetLeft,
            insetTop,
            insetRight,
            insetBottom,
        ) {
            if (!dragging) {
                val (nx, ny) = fractionsToOffset(
                    xFrac = config.xFrac,
                    yFrac = config.yFrac,
                    containerW = containerW,
                    containerH = containerH,
                    overlayW = overlaySize.width,
                    overlayH = overlaySize.height,
                    insetLeft = insetLeft,
                    insetTop = insetTop,
                    insetRight = insetRight,
                    insetBottom = insetBottom,
                )
                offsetX = nx
                offsetY = ny
            }
        }

        val fpsColor = when {
            metrics.fps >= 55f -> HUD_COLOR_GOOD
            metrics.fps >= 28f -> HUD_COLOR_WARN
            else -> HUD_COLOR_HOT
        }
        val thermalColor = when (metrics.thermalStatus) {
            PowerManager.THERMAL_STATUS_NONE, PowerManager.THERMAL_STATUS_LIGHT -> HUD_COLOR_MUTED
            PowerManager.THERMAL_STATUS_MODERATE -> HUD_COLOR_WARN
            else -> HUD_COLOR_HOT
        }
        val thermalLabel = stringResource(
            when (metrics.thermalStatus) {
                PowerManager.THERMAL_STATUS_LIGHT -> R.string.hw_therm_light
                PowerManager.THERMAL_STATUS_MODERATE -> R.string.hw_therm_mod
                PowerManager.THERMAL_STATUS_SEVERE -> R.string.hw_therm_severe
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN,
                -> R.string.hw_therm_crit
                else -> R.string.hw_therm_none
            },
        )

        val hudModifier = Modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .onSizeChanged { overlaySize = it }
            .onGloballyPositioned { coords -> onBoundsChanged(coords.boundsInRoot()) }
            .background(bgColor, shape)
            .border(1.dp, borderColor, shape)
            .pointerInput(
                containerW,
                containerH,
                overlaySize,
                insetLeft,
                insetTop,
                insetRight,
                insetBottom,
            ) {
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDragCancel = { dragging = false },
                    onDragEnd = {
                        dragging = false
                        val (fx, fy) = offsetToFractions(
                            xPx = offsetX,
                            yPx = offsetY,
                            containerW = containerW,
                            containerH = containerH,
                            overlayW = overlaySize.width,
                            overlayH = overlaySize.height,
                            insetLeft = insetLeft,
                            insetTop = insetTop,
                            insetRight = insetRight,
                            insetBottom = insetBottom,
                        )
                        if (fx != latestConfig.xFrac || fy != latestConfig.yFrac) {
                            latestPersist(fx, fy)
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val (nx, ny) = clampOverlayOffsetPx(
                            xPx = offsetX + dragAmount.x,
                            yPx = offsetY + dragAmount.y,
                            containerW = containerW,
                            containerH = containerH,
                            overlayW = overlaySize.width,
                            overlayH = overlaySize.height,
                            insetLeft = insetLeft,
                            insetTop = insetTop,
                            insetRight = insetRight,
                            insetBottom = insetBottom,
                        )
                        offsetX = nx
                        offsetY = ny
                    },
                )
            }
            .padding(horizontal = 10.dp, vertical = 6.dp)

        val engineLabel = engineMode?.let { mode ->
            stringResource(
                when (mode) {
                    ExecutionMode.DYNAMIC_JIT -> R.string.ui_mode_short_jit
                    ExecutionMode.HYBRID_AUTO -> R.string.ui_mode_short_hybrid
                    ExecutionMode.STATIC_RECOMP_FULL -> R.string.ui_mode_short_static
                },
            )
        }

        Box(hudModifier) {
            if (config.orientation == MonitorOrientation.HORIZONTAL) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (engineLabel != null) {
                        Text(
                            text = engineLabel,
                            style = fpsStyle,
                            color = HUD_COLOR_ENGINE,
                        )
                        HudDot(dividerColor)
                    }
                    if (config.showFps) {
                        Text(
                            text = stringResource(R.string.hw_metric_fps, metrics.fps.roundToInt()),
                            style = fpsStyle,
                            color = fpsColor,
                        )
                    }
                    if (config.showFrametime) {
                        Text(
                            text = stringResource(R.string.hw_metric_ms, metrics.frametimeMs),
                            style = metricStyle,
                            color = HUD_COLOR_TEXT,
                        )
                    }
                    if (config.showCpu && metrics.cpuPercent != null) {
                        HudDot(dividerColor)
                        Text(
                            text = stringResource(R.string.hw_metric_cpu, metrics.cpuPercent.roundToInt()),
                            style = metricStyle,
                            color = HUD_COLOR_TEXT,
                        )
                    }
                    if (config.showGpu && (metrics.gpuPercent != null || metrics.gpuClockMhz != null)) {
                        val gpuText = when {
                            metrics.gpuPercent != null && metrics.gpuClockMhz != null ->
                                "${stringResource(R.string.hw_metric_gpu, metrics.gpuPercent)} ${stringResource(R.string.hw_metric_gpu_mhz, metrics.gpuClockMhz)}"
                            metrics.gpuPercent != null ->
                                stringResource(R.string.hw_metric_gpu, metrics.gpuPercent)
                            else ->
                                "GPU ${stringResource(R.string.hw_metric_gpu_mhz, metrics.gpuClockMhz!!)}"
                        }
                        Text(
                            text = gpuText,
                            style = metricStyle,
                            color = HUD_COLOR_TEXT,
                        )
                    }
                    if (metrics.ramUsedMb != null) {
                        Text(
                            text = stringResource(R.string.hw_metric_ram, metrics.ramUsedMb),
                            style = metricStyle,
                            color = HUD_COLOR_MUTED,
                        )
                    }
                    if (config.showBattery && (metrics.batteryPercent != null || metrics.powerWatts != null)) {
                        HudDot(dividerColor)
                        if (metrics.batteryPercent != null) {
                            Text(
                                text = stringResource(R.string.hw_metric_bat, metrics.batteryPercent),
                                style = metricStyle,
                                color = HUD_COLOR_MUTED,
                            )
                        }
                        if (metrics.powerWatts != null) {
                            Text(
                                text = stringResource(R.string.hw_metric_watts, metrics.powerWatts),
                                style = metricStyle,
                                color = HUD_COLOR_MUTED,
                            )
                        }
                        if (metrics.batteryTempC != null) {
                            Text(
                                text = stringResource(R.string.hw_metric_bat_temp, metrics.batteryTempC),
                                style = metricStyle,
                                color = HUD_COLOR_MUTED,
                            )
                        }
                    }
                    if (config.showThermal) {
                        HudDot(dividerColor)
                        Text(
                            text = stringResource(R.string.hw_metric_therm, thermalLabel),
                            style = metricStyle,
                            color = thermalColor,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (engineLabel != null) {
                        Text(
                            text = engineLabel,
                            style = fpsStyle,
                            color = HUD_COLOR_ENGINE,
                        )
                    }
                    if (config.showFps) {
                        Text(
                            text = stringResource(R.string.hw_metric_fps, metrics.fps.roundToInt()),
                            style = fpsStyle,
                            color = fpsColor,
                        )
                    }
                    if (config.showFrametime) {
                        Text(
                            text = stringResource(R.string.hw_metric_ms, metrics.frametimeMs),
                            style = metricStyle,
                            color = HUD_COLOR_TEXT,
                        )
                    }
                    if (config.showCpu && metrics.cpuPercent != null) {
                        Text(
                            text = stringResource(R.string.hw_metric_cpu, metrics.cpuPercent.roundToInt()),
                            style = metricStyle,
                            color = HUD_COLOR_TEXT,
                        )
                    }
                    if (config.showGpu && (metrics.gpuPercent != null || metrics.gpuClockMhz != null)) {
                        val gpuText = when {
                            metrics.gpuPercent != null && metrics.gpuClockMhz != null ->
                                "${stringResource(R.string.hw_metric_gpu, metrics.gpuPercent)} ${stringResource(R.string.hw_metric_gpu_mhz, metrics.gpuClockMhz)}"
                            metrics.gpuPercent != null ->
                                stringResource(R.string.hw_metric_gpu, metrics.gpuPercent)
                            else ->
                                "GPU ${stringResource(R.string.hw_metric_gpu_mhz, metrics.gpuClockMhz!!)}"
                        }
                        Text(
                            text = gpuText,
                            style = metricStyle,
                            color = HUD_COLOR_TEXT,
                        )
                    }
                    if (metrics.ramUsedMb != null) {
                        Text(
                            text = stringResource(R.string.hw_metric_ram, metrics.ramUsedMb),
                            style = metricStyle,
                            color = HUD_COLOR_MUTED,
                        )
                    }
                    if (config.showBattery && metrics.batteryPercent != null) {
                        val batSummary = buildString {
                            append(stringResource(R.string.hw_metric_bat, metrics.batteryPercent))
                            if (metrics.powerWatts != null) {
                                append(" ")
                                append(stringResource(R.string.hw_metric_watts, metrics.powerWatts))
                            }
                            if (metrics.batteryTempC != null) {
                                append(" ")
                                append(stringResource(R.string.hw_metric_bat_temp, metrics.batteryTempC))
                            }
                        }
                        Text(text = batSummary, style = metricStyle, color = HUD_COLOR_MUTED)
                    }
                    if (config.showThermal) {
                        Text(
                            text = stringResource(R.string.hw_metric_therm, thermalLabel),
                            style = metricStyle,
                            color = thermalColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HudDot(color: Color) {
    Text(
        text = "•",
        color = color,
        fontSize = 10.sp,
    )
}

private val HUD_COLOR_TEXT = Color(0xFFF3F5F8)
private val HUD_COLOR_MUTED = Color(0xFFB8C0CE)
private val HUD_COLOR_ENGINE = Color(0xFF7BE8D6)
private val HUD_COLOR_GOOD = Color(0xFF6BE89B)
private val HUD_COLOR_WARN = Color(0xFFFFCA58)
private val HUD_COLOR_HOT = Color(0xFFFF6B6B)
