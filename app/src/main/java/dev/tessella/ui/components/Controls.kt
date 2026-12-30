// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tessella.ui.glass.onGamepadA
import dev.tessella.ui.glass.tessellaClickable
import dev.tessella.ui.theme.ColorMath
import dev.tessella.ui.theme.LocalTessella

/**
 * Anel de foco do Tessella: traço na cor de foco e halo suave na cor de
 * brilho, por fora do formato, com fade. Usado por todo controle focável que
 * não é um [dev.tessella.ui.glass.GlassPanel].
 */
@Composable
fun Modifier.tessellaFocusRing(focused: Boolean, shape: Shape, gap: Dp = 3.dp): Modifier {
    val tokens = LocalTessella.current
    val amount = animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "focusRing")
    return drawWithCache {
        val gapPx = gap.toPx()
        val outline = shape.createOutline(Size(size.width + gapPx * 2, size.height + gapPx * 2), layoutDirection, this)
        val ring = Path().apply {
            addOutline(outline)
            translate(Offset(-gapPx, -gapPx))
        }
        val thin = Stroke(width = 2.dp.toPx())
        val wide = Stroke(width = 8.dp.toPx())
        onDrawWithContent {
            drawContent()
            val a = amount.value.coerceIn(0f, 1f)
            if (a > 0.01f) {
                drawPath(ring, tokens.glow.copy(alpha = (tokens.glow.alpha * 0.4f * a).coerceIn(0f, 1f)), style = wide)
                drawPath(ring, tokens.focusRing.copy(alpha = a), style = thin)
            }
        }
    }
}

/** Cabeçalho de seção: rótulo espaçado em caixa-alta na cor de destaque. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    val locale = LocalConfiguration.current.locales[0]
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(locale), style = tokens.type.overline, color = tokens.accentText)
        Spacer(Modifier.width(tokens.spacing.m))
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(listOf(tokens.accentText.copy(alpha = 0.35f), Color.Transparent)),
                ),
        )
    }
}

/**
 * Controle deslizante 0..1 para toque e controle: com foco, ESQUERDA/DIREITA
 * ajustam (acelerando quando a tecla fica pressionada) e CIMA/BAIXO movem o
 * foco normalmente. [trackBrush] substitui o trilho padrão (por exemplo, o
 * arco-íris da matiz).
 */
@Composable
fun TessellaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    valueText: String? = null,
    trackBrush: Brush? = null,
    thumbColor: Color? = null,
    step: Float = 0.02f,
    focusRequester: FocusRequester? = null,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val shape = RoundedCornerShape(tokens.radii.medium)
    val v = value.coerceIn(0f, 1f)

    Column(
        modifier
            .tessellaFocusRing(focused, shape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val direction = when (event.key) {
                    Key.DirectionLeft -> -1f
                    Key.DirectionRight -> 1f
                    else -> return@onKeyEvent false
                }
                val repeat = event.nativeKeyEvent.repeatCount.coerceIn(0, 30)
                val accel = 1f + repeat / 6f
                latestOnChange((latestValue + direction * step * accel).coerceIn(0f, 1f))
                true
            }
            .focusable(interactionSource = source)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(v, 0f..1f)
                setProgress { target ->
                    latestOnChange(target.coerceIn(0f, 1f))
                    true
                }
            }
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
    ) {
        if (label != null || valueText != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (label != null) {
                    Text(label, style = tokens.type.label, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                if (valueText != null) {
                    Text(valueText, style = tokens.type.mono, color = tokens.accentText)
                }
            }
        }
        val thumbFill = thumbColor ?: tokens.accent
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(Unit) {
                    val r = 11.dp.toPx()
                    detectTapGestures { pos ->
                        latestOnChange(((pos.x - r) / (size.width - 2 * r).coerceAtLeast(1f)).coerceIn(0f, 1f))
                    }
                }
                .pointerInput(Unit) {
                    val r = 11.dp.toPx()
                    fun at(x: Float) = ((x - r) / (size.width - 2 * r).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    detectHorizontalDragGestures(onDragStart = { latestOnChange(at(it.x)) }) { change, _ ->
                        change.consume()
                        latestOnChange(at(change.position.x))
                    }
                }
                .drawWithCache {
                    val r = 11.dp.toPx()
                    val trackH = 6.dp.toPx()
                    val top = (size.height - trackH) / 2f
                    val width = size.width - 2 * r
                    val corner = CornerRadius(trackH / 2f)
                    val base = tokens.textPrimary.copy(alpha = 0.14f)
                    val ring = Stroke(width = 2.dp.toPx())
                    val halo = Stroke(width = 6.dp.toPx())
                    onDrawBehind {
                        val x = r + width * v
                        if (trackBrush != null) {
                            drawRoundRect(trackBrush, Offset(r, top), Size(width, trackH), corner)
                        } else {
                            drawRoundRect(base, Offset(r, top), Size(width, trackH), corner)
                            drawRoundRect(
                                Brush.horizontalGradient(listOf(tokens.secondary, tokens.accent), startX = r, endX = x.coerceAtLeast(r + 1f)),
                                Offset(r, top), Size((x - r).coerceAtLeast(0f), trackH), corner,
                            )
                        }
                        val center = Offset(x, size.height / 2f)
                        if (focused) drawCircle(tokens.glow, radius = r + 3.dp.toPx(), center = center, style = halo)
                        drawCircle(thumbFill, radius = r - 2.dp.toPx(), center = center)
                        drawCircle(Color.White.copy(alpha = 0.9f), radius = r - 2.dp.toPx(), center = center, style = ring)
                    }
                },
        )
    }
}

/** Linha com título, descrição opcional e um interruptor; alterna com toque, centro do D-pad ou A. */
@Composable
fun TessellaSwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.medium)
    val knob by animateFloatAsState(if (checked) 1f else 0f, tween(180), label = "switch")
    Row(
        modifier
            .fillMaxWidth()
            .tessellaFocusRing(focused, shape)
            .onGamepadA { onCheckedChange(!checked) }
            .toggleable(
                value = checked,
                interactionSource = source,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = tokens.type.titleSmall, color = tokens.textPrimary)
            if (description != null) {
                Text(description, style = tokens.type.bodySmall, color = tokens.textSecondary)
            }
        }
        Spacer(Modifier.width(tokens.spacing.m))
        Canvas(Modifier.size(width = 46.dp, height = 26.dp)) {
            val h = size.height
            val track = ColorMath.lerp(
                ColorMath.withAlpha(tokens.palette.textPrimary, 0.16f),
                tokens.palette.accent,
                knob,
            )
            drawRoundRect(Color(track), cornerRadius = CornerRadius(h / 2f))
            val pad = 3.dp.toPx()
            val r = h / 2f - pad
            val cx = pad + r + (size.width - 2 * (pad + r)) * knob
            drawCircle(
                Color(ColorMath.lerp(tokens.palette.textPrimary, tokens.palette.onAccent, knob)),
                radius = r,
                center = Offset(cx, h / 2f),
            )
        }
    }
}

/** Botão do Tessella: vidro (secundário) ou preenchido com o destaque ([primary]). */
@Composable
fun TessellaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale = animateFloatAsState(if (focused) 1.03f else 1f, tween(160), label = "buttonScale")
    val shape = RoundedCornerShape(tokens.radii.medium)
    val fill = if (primary) tokens.accent else tokens.textPrimary.copy(alpha = 0.08f)
    val border = if (primary) tokens.accent else tokens.panelBorder
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = if (enabled) 1f else 0.45f
            }
            .tessellaFocusRing(focused, shape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .tessellaClickable(source, enabled, onClick = onClick)
            .padding(horizontal = tokens.spacing.l + tokens.spacing.xs, vertical = tokens.spacing.s + tokens.spacing.xxs),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = tokens.type.label, color = if (primary) tokens.onAccent else tokens.textPrimary, maxLines = 1)
    }
}

/**
 * Amostra de cor circular, focável e clicável. [secondColor] divide o círculo
 * na diagonal (pares do Synthwave); [rainbow] desenha o anel de cor
 * personalizada.
 */
@Composable
fun ColorSwatch(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    secondColor: Color? = null,
    rainbow: Boolean = false,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale = animateFloatAsState(if (focused) 1.12f else 1f, tween(160), label = "swatchScale")
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .tessellaFocusRing(focused, CircleShape, gap = 4.dp)
            .semantics {
                this.contentDescription = contentDescription
                this.selected = selected
            }
            .tessellaClickable(source, onClick = onClick)
            .drawWithCache {
                val r = this.size.minDimension / 2f
                val c = Offset(this.size.width / 2f, this.size.height / 2f)
                val hairline = Stroke(width = 1.dp.toPx())
                val selectedRing = Stroke(width = 2.dp.toPx())
                val rainbowBrush = Brush.sweepGradient(
                    listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
                    center = c,
                )
                val check = Path().apply {
                    moveTo(c.x - r * 0.36f, c.y + r * 0.02f)
                    lineTo(c.x - r * 0.08f, c.y + r * 0.3f)
                    lineTo(c.x + r * 0.4f, c.y - r * 0.28f)
                }
                val checkColor = Color(ColorMath.ensureContrast(ColorMath.WHITE, ColorMath.opaque(color.toArgb()), 3.0))
                val checkStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                onDrawBehind {
                    if (rainbow) {
                        drawCircle(rainbowBrush, radius = r - 3.dp.toPx(), center = c, style = Stroke(width = 5.dp.toPx()))
                        drawCircle(color, radius = r * 0.42f, center = c)
                    } else if (secondColor != null) {
                        drawArc(color, 135f, 180f, useCenter = true, topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r))
                        drawArc(secondColor, -45f, 180f, useCenter = true, topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r))
                    } else {
                        drawCircle(color, radius = r, center = c)
                    }
                    drawCircle(Color.White.copy(alpha = 0.28f), radius = r - 0.5.dp.toPx(), center = c, style = hairline)
                    if (selected) {
                        drawCircle(tokens.focusRing, radius = r + 2.5.dp.toPx(), center = c, style = selectedRing)
                        if (!rainbow) drawPath(check, checkColor, style = checkStroke)
                    }
                }
            },
    )
}

/** Selo pequeno "Dinâmico"/"Estático" com um glifo próprio. */
@Composable
fun MotionBadge(text: String, dynamic: Boolean, modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    Row(
        modifier
            .clip(RoundedCornerShape(tokens.radii.pill))
            .background(tokens.textPrimary.copy(alpha = 0.08f))
            .padding(horizontal = tokens.spacing.s, vertical = tokens.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        Canvas(Modifier.size(12.dp)) {
            val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
            if (dynamic) {
                val p = Path()
                val steps = 16
                for (i in 0..steps) {
                    val x = size.width * i / steps
                    val y = size.height / 2f - kotlin.math.sin(i / steps.toFloat() * 2f * Math.PI.toFloat()) * size.height * 0.32f
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                drawPath(p, tokens.accentText, style = stroke)
            } else {
                val inset = size.width * 0.18f
                drawRect(
                    tokens.textSecondary,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    style = stroke,
                )
            }
        }
        Text(text, style = tokens.type.overline, color = tokens.textSecondary)
    }
}
