// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle

/*
 * Kit visual dos controles: painéis de vidro escuro translúcido, linhas finas
 * luminosas na cor de destaque e um anel de foco visível para o D-pad.
 * Todo elemento interativo é focável e responde a toque, D-pad/Enter e ao
 * botão A do gamepad.
 */

/** Ciano padrão de destaque. */
val ControlsDefaultAccent = Color(0xFF38E1FF)

@Immutable
internal data class GlassColors(
    val accent: Color,
    val panelTop: Color = Color(0xE6121A24),
    val panelBottom: Color = Color(0xE6080C12),
    val scrim: Color = Color(0x99020407),
    val text: Color = Color(0xFFE9F4F8),
    val textDim: Color = Color(0xFF8DA2AD),
    val line: Color = Color(0x33FFFFFF),
    val danger: Color = Color(0xFFFF6B81),
)

internal val LocalGlass = staticCompositionLocalOf { GlassColors(ControlsDefaultAccent) }

@Composable
internal fun GlassTheme(accent: Color, content: @Composable () -> Unit) {
    val colors = remember(accent) { GlassColors(accent) }
    CompositionLocalProvider(
        LocalGlass provides colors,
        LocalContentColor provides colors.text,
        LocalTextStyle provides TextStyle(color = colors.text, fontSize = 14.sp),
        content = content,
    )
}

internal val PanelShape = RoundedCornerShape(20.dp)
internal val ControlShape = RoundedCornerShape(12.dp)

/** Fundo de vidro com borda luminosa em degradê. */
internal fun Modifier.glassPanel(shape: Shape = PanelShape): Modifier = composed {
    val c = LocalGlass.current
    this
        .clip(shape)
        .background(Brush.verticalGradient(listOf(c.panelTop, c.panelBottom)), shape)
        .border(
            1.dp,
            Brush.linearGradient(listOf(c.accent.copy(alpha = 0.55f), c.accent.copy(alpha = 0.08f), c.accent.copy(alpha = 0.3f))),
            shape,
        )
}

/** Anel de foco: borda brilhante e leve preenchimento quando o elemento (ou um filho) tem foco. */
internal fun Modifier.focusRing(shape: Shape = ControlShape, width: Dp = 2.dp): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val c = LocalGlass.current
    this
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) {
                Modifier
                    .border(width + 4.dp, c.accent.copy(alpha = 0.18f), shape)
                    .border(width, c.accent, shape)
                    .background(c.accent.copy(alpha = 0.10f), shape)
            } else {
                Modifier
            },
        )
}

/**
 * Clique acessível por toque, D-pad (centro/Enter) e botão A. Um único nó de
 * foco, sempre focável (mesmo em modo toque), para a navegação 2D funcionar.
 */
internal fun Modifier.glassClickable(
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    onPressChange: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val click by rememberUpdatedState(onClick)
    val press by rememberUpdatedState(onPressChange)
    var keyDown by remember { mutableStateOf(false) }
    this
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .onKeyEvent { e ->
            if (!enabled) return@onKeyEvent false
            val activates = e.key == Key.DirectionCenter || e.key == Key.Enter ||
                e.key == Key.NumPadEnter || e.key == Key.ButtonA
            if (!activates) return@onKeyEvent false
            when (e.type) {
                KeyEventType.KeyDown -> { keyDown = true; press?.invoke(true) }
                KeyEventType.KeyUp -> if (keyDown) {
                    keyDown = false
                    press?.invoke(false)
                    click()
                }
            }
            true
        }
        .focusable(enabled)
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    press?.invoke(true)
                    tryAwaitRelease()
                    press?.invoke(false)
                },
                onTap = { click() },
            )
        }
}

@Composable
internal fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    compact: Boolean = false,
) {
    val c = LocalGlass.current
    var pressed by remember { mutableStateOf(false) }
    val tint = when {
        danger -> c.danger
        else -> c.accent
    }
    val bg = when {
        !enabled -> Color(0x14FFFFFF)
        pressed -> tint.copy(alpha = 0.35f)
        primary -> tint.copy(alpha = 0.22f)
        else -> Color(0x1AFFFFFF)
    }
    Box(
        modifier
            .focusRing(ControlShape)
            .clip(ControlShape)
            .background(bg, ControlShape)
            .border(1.dp, if (primary || danger) tint.copy(alpha = 0.7f) else c.line, ControlShape)
            .glassClickable(enabled, focusRequester, { pressed = it }, onClick)
            .padding(horizontal = if (compact) 10.dp else 16.dp, vertical = if (compact) 6.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (!enabled) c.textDim else if (primary || danger) tint else c.text,
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val c = LocalGlass.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .focusRing(shape)
            .clip(shape)
            .background(if (selected) c.accent.copy(alpha = 0.22f) else Color(0x14FFFFFF), shape)
            .border(1.dp, if (selected) c.accent else c.line, shape)
            .glassClickable(focusRequester = focusRequester, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) c.accent else c.text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
internal fun GlassToggle(text: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalGlass.current
    Row(
        modifier
            .focusRing(ControlShape)
            .clip(ControlShape)
            .glassClickable { onChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 38.dp, height = 22.dp)
                .clip(RoundedCornerShape(50))
                .background(if (checked) c.accent.copy(alpha = 0.35f) else Color(0x22FFFFFF))
                .border(1.dp, if (checked) c.accent else c.line, RoundedCornerShape(50))
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(if (checked) c.accent else c.textDim))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 14.sp)
    }
}

/**
 * Slider próprio: arrasto/toque, e ←/→ do D-pad em passos de [step] quando
 * focado (↑/↓ continuam navegando).
 */
@Composable
internal fun GlassSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    valueText: String,
    modifier: Modifier = Modifier,
) {
    val c = LocalGlass.current
    val change by rememberUpdatedState(onValueChange)
    val currentValue by rememberUpdatedState(value)
    var widthPx by remember { mutableIntStateOf(1) }
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val frac = ((value - range.start) / span).coerceIn(0f, 1f)
    fun set(v: Float) = change(v.coerceIn(range.start, range.endInclusive))
    fun fromX(x: Float) = range.start + (x / widthPx).coerceIn(0f, 1f) * span

    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = c.textDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .focusRing(RoundedCornerShape(15.dp))
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft -> { set(currentValue - step); true }
                        Key.DirectionRight -> { set(currentValue + step); true }
                        else -> false
                    }
                }
                .focusable()
                .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                .pointerInput(range) { detectTapGestures { set(fromX(it.x)) } }
                .pointerInput(range) {
                    detectHorizontalDragGestures { ch, _ ->
                        ch.consume()
                        set(fromX(ch.position.x))
                    }
                }
                .drawBehind {
                    val y = size.height / 2f
                    val pad = 12.dp.toPx()
                    val w = size.width - pad * 2
                    drawLine(Color(0x33FFFFFF), Offset(pad, y), Offset(pad + w, y), 3.dp.toPx(), StrokeCap.Round)
                    drawLine(c.accent, Offset(pad, y), Offset(pad + w * frac, y), 3.dp.toPx(), StrokeCap.Round)
                    val tx = pad + w * frac
                    drawCircle(c.accent.copy(alpha = 0.22f), 11.dp.toPx(), Offset(tx, y))
                    drawCircle(c.accent, 6.dp.toPx(), Offset(tx, y))
                },
        )
    }
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val c = LocalGlass.current
    Row(modifier.padding(top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 3.dp, height = 14.dp).background(c.accent, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(8.dp))
        Text(text.uppercase(), color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
    }
}

@Composable
internal fun HintText(text: String, modifier: Modifier = Modifier, center: Boolean = false) {
    Text(
        text,
        color = LocalGlass.current.textDim,
        fontSize = 12.sp,
        modifier = modifier,
        textAlign = if (center) TextAlign.Center else TextAlign.Start,
    )
}

@Composable
internal fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    maxLength: Int = 40,
) {
    val c = LocalGlass.current
    Box(
        modifier
            .focusRing(ControlShape)
            .clip(ControlShape)
            .background(Color(0x14FFFFFF), ControlShape)
            .border(1.dp, c.line, ControlShape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .widthIn(min = 120.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, color = c.textDim, fontSize = 14.sp)
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(maxLength)) },
            singleLine = true,
            textStyle = TextStyle(color = c.text, fontSize = 14.sp),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Fundo de tela cheia das telas de ajustes (vidro escuro com brilho do destaque). */
internal fun Modifier.glassBackdrop(): Modifier = composed {
    val c = LocalGlass.current
    this
        .background(Color(0xFF05080C))
        .drawBehind {
            drawCircle(
                Brush.radialGradient(
                    listOf(c.accent.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.85f, 0f),
                    radius = size.maxDimension * 0.6f,
                ),
                radius = size.maxDimension * 0.6f,
                center = Offset(size.width * 0.85f, 0f),
            )
        }
}
