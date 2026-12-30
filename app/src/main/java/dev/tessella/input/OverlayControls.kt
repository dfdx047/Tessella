// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Tamanho base (escala 1) dos controles da tela. */
internal val OverlayButtonBase = 64.dp
internal val OverlayStickBase = 132.dp

internal fun OverlayElement.baseSize(): Dp =
    (if (kind == OverlayKind.STICK) OverlayStickBase else OverlayButtonBase) * scale

/** Botão redondo de vidro com rótulo; acende quando pressionado ou selecionado. */
@Composable
internal fun OverlayButtonVisual(label: String, pressed: Boolean, size: Dp, highlight: Boolean = false) {
    val c = LocalGlass.current
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            drawCircle(
                Brush.radialGradient(
                    listOf(
                        if (pressed) c.accent.copy(alpha = 0.45f) else Color(0xB0141C26),
                        if (pressed) c.accent.copy(alpha = 0.20f) else Color(0xB0070A0F),
                    ),
                    radius = r,
                ),
                r,
            )
            drawCircle(
                c.accent.copy(alpha = if (pressed || highlight) 1f else 0.55f),
                r - 1.dp.toPx(),
                style = Stroke(if (highlight) 2.5.dp.toPx() else 1.5.dp.toPx()),
            )
        }
        Text(
            label,
            color = if (pressed) Color.White else c.text,
            fontSize = (14 * (size.value / OverlayButtonBase.value)).coerceIn(10f, 28f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** Analógico de vidro: base, anel e manche deslocado por [knob] (círculo unitário). */
@Composable
internal fun OverlayStickVisual(label: String, knob: Vec2, size: Dp, highlight: Boolean = false) {
    val c = LocalGlass.current
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            drawCircle(Color(0x90070A0F), r)
            drawCircle(c.accent.copy(alpha = if (highlight) 1f else 0.45f), r - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
            drawCircle(c.accent.copy(alpha = 0.15f), r * 0.62f, style = Stroke(1.dp.toPx()))
            val travel = r * 0.55f
            val k = Offset(center.x + knob.x * travel, center.y + knob.y * travel)
            val active = knob.length > 0f
            drawCircle(
                Brush.radialGradient(
                    listOf(
                        if (active) c.accent.copy(alpha = 0.7f) else Color(0xE0233140),
                        if (active) c.accent.copy(alpha = 0.3f) else Color(0xE0101820),
                    ),
                    center = k,
                    radius = r * 0.36f,
                ),
                r * 0.36f,
                k,
            )
            drawCircle(c.accent.copy(alpha = 0.8f), r * 0.36f, k, style = Stroke(1.dp.toPx()))
        }
        if (label.isNotEmpty()) Text(label, color = c.text.copy(alpha = 0.8f), fontSize = 12.sp)
    }
}

/**
 * Camada dos controles durante o jogo. Cada controle trata os próprios dedos
 * (multitoque independente) e informa seus limites para o host decidir quais
 * toques são dele e quais seguem para o jogo.
 */
@Composable
internal fun OverlayControlsLayer(
    elements: List<OverlayElement>,
    onButton: (OverlayElement, Boolean) -> Unit,
    onStick: (OverlayElement, Vec2) -> Unit,
    onBounds: (String, Rect?) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val density = LocalDensity.current
        for (e in elements) {
            key(e.id) {
                val sizeDp = e.baseSize()
                val sizePx = with(density) { sizeDp.toPx() }
                val currentE by rememberUpdatedState(e)
                var pressed by remember { mutableStateOf(false) }
                var knob by remember { mutableStateOf(Vec2.ZERO) }
                DisposableEffect(e.id) { onDispose { onBounds(e.id, null) } }
                Box(
                    Modifier
                        .offset { IntOffset((e.x * w - sizePx / 2f).roundToInt(), (e.y * h - sizePx / 2f).roundToInt()) }
                        .size(sizeDp)
                        .alpha(e.opacity.coerceIn(0f, 1f))
                        .onGloballyPositioned { onBounds(e.id, it.boundsInRoot()) }
                        .pointerInput(e.id, e.kind) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                val radius = size.width / 2f
                                fun vec(p: Offset): Vec2 {
                                    val v = Vec2((p.x - radius) / (radius * 0.8f), (p.y - radius) / (radius * 0.8f))
                                    val len = v.length
                                    return if (len > 1f) Vec2(v.x / len, v.y / len) else v
                                }
                                val stick = currentE.kind == OverlayKind.STICK
                                try {
                                    if (stick) {
                                        knob = vec(down.position)
                                        onStick(currentE, knob)
                                    } else {
                                        pressed = true
                                        onButton(currentE, true)
                                    }
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!ch.pressed) {
                                            ch.consume()
                                            break
                                        }
                                        ch.consume()
                                        if (stick) {
                                            knob = vec(ch.position)
                                            onStick(currentE, knob)
                                        }
                                    }
                                } finally {
                                    if (stick) {
                                        knob = Vec2.ZERO
                                        onStick(currentE, Vec2.ZERO)
                                    } else {
                                        pressed = false
                                        onButton(currentE, false)
                                    }
                                }
                            }
                        },
                ) {
                    if (e.kind == OverlayKind.STICK) {
                        OverlayStickVisual(e.label, knob, sizeDp)
                    } else {
                        OverlayButtonVisual(e.label, pressed, sizeDp)
                    }
                }
            }
        }
    }
}
