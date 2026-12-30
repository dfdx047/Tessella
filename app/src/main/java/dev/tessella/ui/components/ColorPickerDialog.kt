// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.tessella.runtime.R
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.glass.LocalBackdrop
import dev.tessella.ui.theme.ColorMath
import dev.tessella.ui.theme.LocalTessella
import kotlin.math.roundToInt

/** Paletas curadas para os seletores. */
object ColorPresets {
    /** Destaques dos estilos de vidro. */
    val accents: List<Int> = listOf(
        0xFF3EE6D6, 0xFF5AB8FF, 0xFF9B8CFF, 0xFFFF6FA5,
        0xFFFFB547, 0xFFA6F05A, 0xFFE8ECF2, 0xFFFF7A5C,
    ).map { it.toInt() }

    /** Pares (principal, secundária) do Synthwave. */
    val synthPairs: List<Pair<Int, Int>> = listOf(
        0xFFFF2E97 to 0xFF22D3FF,
        0xFFFF8A3D to 0xFF9D4DFF,
        0xFFF72585 to 0xFF4361EE,
        0xFFB8FF3C to 0xFF00D1B2,
        0xFFFFD319 to 0xFFFF2975,
    ).map { (a, b) -> a.toInt() to b.toInt() }

    /** Tudo junto, para o seletor livre. */
    val all: List<Int> = (accents + synthPairs.flatMap { listOf(it.first, it.second) }).distinct()
}

/**
 * Seletor de cor livre: campo de saturação×brilho, barra de matiz, controles
 * de saturação e brilho, campo hex, predefinições e prévia antes/depois.
 *
 * Controle: CIMA/BAIXO percorrem os controles; ESQUERDA/DIREITA ajustam o
 * controle deslizante focado; no campo S×V, A entra no modo de ajuste (as
 * quatro direções movem o cursor) e A ou B saem; fora dele, B cancela.
 * Tudo também funciona por toque.
 */
@Composable
fun ColorPickerDialog(
    initialColor: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    title: String = stringResource(R.string.theme_picker_title),
    presets: List<Int> = ColorPresets.all,
) {
    val start = remember { ColorMath.argbToHsv(ColorMath.opaque(initialColor)) }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var sat by remember { mutableFloatStateOf(start[1]) }
    var value by remember { mutableFloatStateOf(start[2]) }
    var hex by remember { mutableStateOf(ColorMath.toHex(initialColor)) }
    var hexValid by remember { mutableStateOf(true) }
    val color = ColorMath.hsvToArgb(hue, sat, value)
    val latestDismiss by rememberUpdatedState(onDismiss)

    fun set(h: Float, s: Float, v: Float, updateHex: Boolean = true) {
        hue = ColorMath.normalizeHue(h)
        sat = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        if (updateHex) {
            hex = ColorMath.toHex(ColorMath.hsvToArgb(hue, sat, value))
            hexValid = true
        }
    }

    fun setColor(argb: Int, updateHex: Boolean = true) {
        val hsv = ColorMath.argbToHsv(argb)
        // Cinzas não têm matiz: mantém a atual para a barra não pular.
        set(if (hsv[1] == 0f) hue else hsv[0], hsv[1], hsv[2], updateHex)
    }

    val hueFocus = remember { FocusRequester() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Outra janela: o fundo da Activity não está disponível para desfoque.
        CompositionLocalProvider(LocalBackdrop provides null) {
            val tokens = LocalTessella.current
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .onKeyEvent { event ->
                        if (event.key != Key.ButtonB) return@onKeyEvent false
                        if (event.type == KeyEventType.KeyUp) latestDismiss()
                        true
                    }
                    .padding(tokens.spacing.l),
                contentAlignment = Alignment.Center,
            ) {
                val wide = maxWidth > maxHeight && maxWidth >= 560.dp
                val maxPanelHeight = maxHeight
                GlassPanel(
                    Modifier
                        .widthIn(max = if (wide) 880.dp else 520.dp)
                        .heightIn(max = maxPanelHeight)
                        .fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(tokens.spacing.l),
                ) {
                    val field = @Composable { mod: Modifier ->
                        SaturationValueField(hue, sat, value, { s, v -> set(hue, s, v) }, mod)
                    }
                    val hueSlider = @Composable {
                        TessellaSlider(
                            value = hue / 360f,
                            onValueChange = { set(it * 360f, sat, value) },
                            label = stringResource(R.string.theme_picker_hue),
                            valueText = "${hue.roundToInt()}°",
                            trackBrush = Brush.horizontalGradient(
                                listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color(ColorMath.hsvToArgb(it, 1f, 1f)) },
                            ),
                            thumbColor = Color(ColorMath.hsvToArgb(hue, 1f, 1f)),
                            step = 1f / 120f,
                            focusRequester = hueFocus,
                        )
                    }
                    val rest = @Composable {
                        TessellaSlider(
                            value = sat,
                            onValueChange = { set(hue, it, value) },
                            label = stringResource(R.string.theme_picker_saturation),
                            valueText = stringResource(R.string.theme_percent, (sat * 100).roundToInt()),
                            trackBrush = Brush.horizontalGradient(
                                listOf(Color(ColorMath.hsvToArgb(hue, 0f, value)), Color(ColorMath.hsvToArgb(hue, 1f, value))),
                            ),
                            thumbColor = Color(color),
                        )
                        TessellaSlider(
                            value = value,
                            onValueChange = { set(hue, sat, it) },
                            label = stringResource(R.string.theme_picker_brightness),
                            valueText = stringResource(R.string.theme_percent, (value * 100).roundToInt()),
                            trackBrush = Brush.horizontalGradient(listOf(Color.Black, Color(ColorMath.hsvToArgb(hue, sat, 1f)))),
                            thumbColor = Color(color),
                        )
                        HexField(
                            text = hex,
                            valid = hexValid,
                            onTextChange = { text ->
                                val cleaned = text.filter { it == '#' || Character.digit(it, 16) >= 0 }.take(7)
                                hex = cleaned
                                val digits = cleaned.removePrefix("#")
                                val parsed = if (digits.length == 6 || digits.length == 3) ColorMath.parseHex(digits) else null
                                hexValid = parsed != null || digits.length < 6
                                if (parsed != null) setColor(parsed, updateHex = false)
                            },
                        )
                        Text(
                            stringResource(R.string.theme_picker_presets),
                            style = tokens.type.label,
                            color = tokens.textSecondary,
                            modifier = Modifier.padding(start = tokens.spacing.m, top = tokens.spacing.s),
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
                            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m),
                        ) {
                            presets.forEach { preset ->
                                ColorSwatch(
                                    color = Color(preset),
                                    selected = ColorMath.opaque(preset) == color,
                                    onClick = { setColor(preset) },
                                    contentDescription = ColorMath.toHex(preset),
                                    size = 32.dp,
                                )
                            }
                        }
                        BeforeAfter(initialColor, color)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = tokens.spacing.m),
                            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m, Alignment.End),
                        ) {
                            TessellaButton(stringResource(R.string.theme_picker_cancel), onClick = onDismiss)
                            TessellaButton(stringResource(R.string.theme_picker_apply), onClick = { onConfirm(color) }, primary = true)
                        }
                    }

                    Column {
                        Text(title, style = tokens.type.title, color = tokens.textPrimary)
                        Spacer(Modifier.height(tokens.spacing.m))
                        if (wide) {
                            Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.l)) {
                                Column(Modifier.weight(1f)) {
                                    field(Modifier.fillMaxWidth().height(170.dp))
                                    hueSlider()
                                }
                                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                    rest()
                                }
                            }
                        } else {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                field(Modifier.fillMaxWidth().height(180.dp))
                                hueSlider()
                                rest()
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            hueFocus.requestFocus()
        } catch (_: IllegalStateException) {
            // O diálogo ainda não está anexado: o foco fica com o sistema.
        }
    }
}

@Composable
private fun SaturationValueField(
    hue: Float,
    sat: Float,
    value: Float,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var editing by remember { mutableStateOf(false) }
    val latestOnChange by rememberUpdatedState(onChange)
    val latestSat by rememberUpdatedState(sat)
    val latestValue by rememberUpdatedState(value)
    val shape = RoundedCornerShape(tokens.radii.medium)
    val description = stringResource(R.string.theme_picker_field)
    val hint = stringResource(if (editing) R.string.theme_picker_field_editing else R.string.theme_picker_field_hint)

    Column(Modifier.padding(tokens.spacing.xs)) {
        Box(
            modifier
                .tessellaFocusRing(focused || editing, shape)
                .onFocusChanged { if (!it.isFocused) editing = false }
                .onKeyEvent { event ->
                    when (event.key) {
                        Key.ButtonA, Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (event.type == KeyEventType.KeyUp) editing = !editing
                            true
                        }
                        Key.ButtonB -> {
                            if (!editing) return@onKeyEvent false
                            if (event.type == KeyEventType.KeyUp) editing = false
                            true
                        }
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                            if (!editing) return@onKeyEvent false
                            if (event.type == KeyEventType.KeyDown) {
                                val accel = 1f + event.nativeKeyEvent.repeatCount.coerceIn(0, 30) / 6f
                                val d = 0.02f * accel
                                when (event.key) {
                                    Key.DirectionLeft -> latestOnChange(latestSat - d, latestValue)
                                    Key.DirectionRight -> latestOnChange(latestSat + d, latestValue)
                                    Key.DirectionUp -> latestOnChange(latestSat, latestValue + d)
                                    else -> latestOnChange(latestSat, latestValue - d)
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable(interactionSource = source)
                .semantics {
                    contentDescription = description
                    stateDescription = hint
                }
                .clip(shape)
                .pointerInput(Unit) {
                    detectTapGestures { p ->
                        latestOnChange(p.x / size.width, 1f - p.y / size.height)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        latestOnChange(
                            (change.position.x / size.width).coerceIn(0f, 1f),
                            (1f - change.position.y / size.height).coerceIn(0f, 1f),
                        )
                    }
                }
                .drawWithCache {
                    val pure = Color(ColorMath.hsvToArgb(hue, 1f, 1f))
                    val horizontal = Brush.horizontalGradient(listOf(Color.White, pure))
                    val vertical = Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
                    val ring = Stroke(width = 2.5.dp.toPx())
                    val outer = Stroke(width = 1.dp.toPx())
                    val r = 9.dp.toPx()
                    val current = Color(ColorMath.hsvToArgb(hue, sat, value))
                    onDrawBehind {
                        drawRect(horizontal)
                        drawRect(vertical)
                        val c = Offset(sat * size.width, (1f - value) * size.height)
                        if (editing) {
                            drawLine(tokens.focusRing.copy(alpha = 0.6f), Offset(0f, c.y), Offset(size.width, c.y), 1.dp.toPx())
                            drawLine(tokens.focusRing.copy(alpha = 0.6f), Offset(c.x, 0f), Offset(c.x, size.height), 1.dp.toPx())
                        }
                        drawCircle(current, radius = r, center = c)
                        drawCircle(Color.White, radius = r, center = c, style = ring)
                        drawCircle(Color.Black.copy(alpha = 0.4f), radius = r + 1.5.dp.toPx(), center = c, style = outer)
                    }
                },
        )
        Text(
            hint,
            style = tokens.type.bodySmall,
            color = if (editing) tokens.accentText else tokens.textSecondary,
            modifier = Modifier.padding(top = tokens.spacing.xs, start = tokens.spacing.xs),
        )
    }
}

@Composable
private fun HexField(text: String, valid: Boolean, onTextChange: (String) -> Unit) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.small)
    Column(Modifier.padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s)) {
        Text(stringResource(R.string.theme_picker_hex), style = tokens.type.label, color = tokens.textSecondary)
        Spacer(Modifier.height(tokens.spacing.xs))
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            singleLine = true,
            interactionSource = source,
            textStyle = tokens.type.mono.copy(color = tokens.textPrimary, fontSize = tokens.type.titleSmall.fontSize),
            cursorBrush = SolidColor(tokens.accent),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .tessellaFocusRing(focused, shape)
                .clip(shape)
                .background(tokens.textPrimary.copy(alpha = 0.06f))
                .border(1.dp, if (valid) tokens.panelBorder else Color(0xFFFF6B7A), shape)
                .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        )
        if (!valid) {
            Text(
                stringResource(R.string.theme_picker_hex_invalid),
                style = tokens.type.bodySmall,
                color = Color(ColorMath.ensureContrast(0xFFFF6B7A.toInt(), tokens.palette.effectivePanel)),
                modifier = Modifier.padding(top = tokens.spacing.xs),
            )
        }
    }
}

@Composable
private fun BeforeAfter(before: Int, after: Int) {
    val tokens = LocalTessella.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s),
    ) {
        for ((label, argb) in listOf(
            stringResource(R.string.theme_picker_current) to ColorMath.opaque(before),
            stringResource(R.string.theme_picker_new) to ColorMath.opaque(after),
        )) {
            val ink = if (ColorMath.contrastRatio(ColorMath.WHITE, argb) >= ColorMath.contrastRatio(0xFF0A0E12.toInt(), argb)) {
                ColorMath.WHITE
            } else {
                0xFF0A0E12.toInt()
            }
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(tokens.radii.small))
                    .background(Color(argb))
                    .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = tokens.type.label, color = Color(ink), modifier = Modifier.weight(1f))
                Text(stringResource(R.string.theme_picker_sample), style = tokens.type.title, color = Color(ink))
            }
        }
    }
}
