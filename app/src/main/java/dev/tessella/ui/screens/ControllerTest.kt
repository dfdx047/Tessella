// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.ui.components.tessellaFocusRing
import dev.tessella.ui.theme.LocalTessella
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Ponto de escuta da entrada do controle para os testes de controle.
 *
 * A Activity repassa aqui cada KeyEvent e cada MotionEvent de joystick antes
 * de tratá-los ([dispatchKey], [dispatchMotion]); quem escuta só observa.
 * Com [capturing] ligado (o painel de teste focado), a Activity deixa o B
 * chegar à interface em vez de tratá-lo como "voltar".
 */
object GamepadProbe {
    private val keyListeners = CopyOnWriteArrayList<(KeyEvent) -> Unit>()
    private val motionListeners = CopyOnWriteArrayList<(MotionEvent) -> Unit>()

    @Volatile
    var capturing: Boolean = false

    fun dispatchKey(event: KeyEvent) {
        if (keyListeners.isEmpty()) return
        keyListeners.forEach { it(event) }
    }

    fun dispatchMotion(event: MotionEvent) {
        if (motionListeners.isEmpty()) return
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) && !event.isFromSource(InputDevice.SOURCE_GAMEPAD)) return
        motionListeners.forEach { it(event) }
    }

    fun addKeyListener(listener: (KeyEvent) -> Unit) = keyListeners.add(listener)
    fun removeKeyListener(listener: (KeyEvent) -> Unit) = keyListeners.remove(listener)
    fun addMotionListener(listener: (MotionEvent) -> Unit) = motionListeners.add(listener)
    fun removeMotionListener(listener: (MotionEvent) -> Unit) = motionListeners.remove(listener)
}

/** Os botões que o teste mostra, na ordem do painel. */
private val TEST_BUTTONS = listOf(
    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
    KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
    KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_BUTTON_SELECT,
    KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
)

/** Nome curto de uma tecla, derivado da constante da plataforma (BUTTON_A → A). */
fun keyShortName(code: Int): String = when (code) {
    // Símbolos dos botões (iguais em todo idioma); keyCodeToString pode
    // devolver só o número em alguns aparelhos.
    KeyEvent.KEYCODE_BUTTON_A -> "A"
    KeyEvent.KEYCODE_BUTTON_B -> "B"
    KeyEvent.KEYCODE_BUTTON_X -> "X"
    KeyEvent.KEYCODE_BUTTON_Y -> "Y"
    KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
    KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
    KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
    KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
    KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
    KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
    KeyEvent.KEYCODE_BUTTON_START -> "START"
    KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
    KeyEvent.KEYCODE_BUTTON_MODE -> "MODE"
    KeyEvent.KEYCODE_DPAD_UP -> "↑"
    KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
    KeyEvent.KEYCODE_DPAD_LEFT -> "←"
    KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
    else -> KeyEvent.keyCodeToString(code)
        .removePrefix("KEYCODE_")
        .removePrefix("BUTTON_")
        .removePrefix("DPAD_")
        .replace("THUMBL", "L3")
        .replace("THUMBR", "R3")
}

/**
 * Teste de controle embutido: botões acendem ao pressionar, os dois
 * analógicos e os gatilhos mostram a posição ao vivo, e a última tecla e o
 * aparelho aparecem por nome. Com o painel focado, toda tecla fica com ele
 * (inclusive B e o D-pad); START devolve o foco para a navegação.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuiltInControllerTest(modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    val pressed = remember { mutableStateMapOf<Int, Boolean>() }
    val seen = remember { mutableStateMapOf<Int, Boolean>() }
    var lastKey by remember { mutableStateOf<String?>(null) }
    var device by remember { mutableStateOf<String?>(null) }
    val lx = remember { mutableFloatStateOf(0f) }
    val ly = remember { mutableFloatStateOf(0f) }
    val rx = remember { mutableFloatStateOf(0f) }
    val ry = remember { mutableFloatStateOf(0f) }
    val lt = remember { mutableFloatStateOf(0f) }
    val rt = remember { mutableFloatStateOf(0f) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current

    DisposableEffect(Unit) {
        val keys: (KeyEvent) -> Unit = { event ->
            if (event.repeatCount == 0) {
                val down = event.action == KeyEvent.ACTION_DOWN
                pressed[event.keyCode] = down
                if (down) {
                    seen[event.keyCode] = true
                    lastKey = keyShortName(event.keyCode)
                }
                event.device?.name?.let { device = it }
            }
        }
        val motion: (MotionEvent) -> Unit = { event ->
            lx.floatValue = event.getAxisValue(MotionEvent.AXIS_X)
            ly.floatValue = event.getAxisValue(MotionEvent.AXIS_Y)
            rx.floatValue = event.getAxisValue(MotionEvent.AXIS_Z)
            ry.floatValue = event.getAxisValue(MotionEvent.AXIS_RZ)
            lt.floatValue = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
            rt.floatValue = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
            event.device?.name?.let { device = it }
        }
        GamepadProbe.addKeyListener(keys)
        GamepadProbe.addMotionListener(motion)
        onDispose {
            GamepadProbe.removeKeyListener(keys)
            GamepadProbe.removeMotionListener(motion)
            GamepadProbe.capturing = false
        }
    }

    val shape = RoundedCornerShape(tokens.radii.medium)
    Column(
        modifier
            .fillMaxWidth()
            .tessellaFocusRing(focused, shape)
            .onFocusChanged { GamepadProbe.capturing = it.isFocused }
            .onPreviewKeyEvent { event ->
                // START sai do teste; o resto é só registrado.
                if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BUTTON_START &&
                    event.nativeKeyEvent.action == KeyEvent.ACTION_UP
                ) {
                    if (!focusManager.moveFocus(FocusDirection.Down)) focusManager.moveFocus(FocusDirection.Next)
                }
                val code = event.nativeKeyEvent.keyCode
                KeyEvent.isGamepadButton(code) || code in DPAD_KEYS
            }
            .focusable(interactionSource = source)
            .clip(shape)
            .background(tokens.textPrimary.copy(alpha = if (focused) 0.08f else 0.04f))
            .padding(tokens.spacing.m),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
    ) {
        Text(
            stringResource(if (focused) R.string.ui_ctest_active else R.string.ui_ctest_focus),
            style = tokens.type.bodySmall,
            color = if (focused) tokens.accentText else tokens.textSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.l), verticalAlignment = Alignment.CenterVertically) {
            StickView(stringResource(R.string.ui_ctest_left_stick), lx.floatValue, ly.floatValue)
            StickView(stringResource(R.string.ui_ctest_right_stick), rx.floatValue, ry.floatValue)
            Column(Modifier.widthIn(min = 90.dp), verticalArrangement = Arrangement.spacedBy(tokens.spacing.s)) {
                TriggerBar(stringResource(R.string.ui_ctest_left_trigger), lt.floatValue)
                TriggerBar(stringResource(R.string.ui_ctest_right_trigger), rt.floatValue)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            for (code in TEST_BUTTONS) {
                ButtonLamp(keyShortName(code), on = pressed[code] == true, seen = seen[code] == true)
            }
        }
        Text(
            stringResource(R.string.ui_ctest_last, lastKey ?: stringResource(R.string.ui_ellipsis)),
            style = tokens.type.mono,
            color = tokens.textPrimary,
        )
        Text(
            stringResource(R.string.ui_ctest_device, device ?: stringResource(R.string.ui_ctest_no_device)),
            style = tokens.type.bodySmall,
            color = tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val DPAD_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER,
)

@Composable
private fun ButtonLamp(label: String, on: Boolean, seen: Boolean) {
    val tokens = LocalTessella.current
    val shape = RoundedCornerShape(tokens.radii.small)
    Box(
        Modifier
            .widthIn(min = 44.dp)
            .height(30.dp)
            .clip(shape)
            .background(
                when {
                    on -> tokens.accent
                    seen -> tokens.accent.copy(alpha = 0.16f)
                    else -> tokens.textPrimary.copy(alpha = 0.06f)
                },
            )
            .border(1.dp, if (on || seen) tokens.accent else tokens.panelBorder, shape)
            .padding(horizontal = tokens.spacing.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = tokens.type.label, color = if (on) tokens.onAccent else tokens.textPrimary, maxLines = 1)
    }
}

@Composable
private fun StickView(label: String, x: Float, y: Float) {
    val tokens = LocalTessella.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(76.dp)) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(tokens.textPrimary.copy(alpha = 0.08f), r, c)
            drawCircle(tokens.panelBorder, r - 1.dp.toPx(), c, style = Stroke(1.dp.toPx()))
            drawLine(tokens.textPrimary.copy(alpha = 0.12f), Offset(c.x - r, c.y), Offset(c.x + r, c.y))
            drawLine(tokens.textPrimary.copy(alpha = 0.12f), Offset(c.x, c.y - r), Offset(c.x, c.y + r))
            val dot = Offset(c.x + x.coerceIn(-1f, 1f) * (r - 9.dp.toPx()), c.y + y.coerceIn(-1f, 1f) * (r - 9.dp.toPx()))
            drawCircle(tokens.glow, 9.dp.toPx(), dot)
            drawCircle(tokens.accent, 6.dp.toPx(), dot)
        }
        Text(label, style = tokens.type.bodySmall, color = tokens.textSecondary)
    }
}

@Composable
private fun TriggerBar(label: String, value: Float) {
    val tokens = LocalTessella.current
    Column(Modifier.width(110.dp)) {
        Text(label, style = tokens.type.bodySmall, color = tokens.textSecondary)
        Meter(value.coerceIn(0f, 1f), height = 8.dp)
    }
}
