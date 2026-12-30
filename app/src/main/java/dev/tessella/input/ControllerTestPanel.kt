// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tessella.runtime.R

/** Um controle conectado, como o painel mostra. */
internal data class ControllerInfo(
    val id: Int,
    val name: String,
    val vendorId: Int,
    val productId: Int,
    val sources: Int,
    val external: Boolean,
)

internal fun listControllers(context: Context): List<ControllerInfo> {
    val im = context.getSystemService(InputManager::class.java) ?: return emptyList()
    return im.inputDeviceIds.toList().mapNotNull { id: Int ->
        val d = im.getInputDevice(id) ?: return@mapNotNull null
        val s = d.sources
        val controller = (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
            (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!controller || d.isVirtual) return@mapNotNull null
        ControllerInfo(d.id, d.name, d.vendorId, d.productId, s, d.isExternal)
    }
}

/** Estado vivo do painel de teste, alimentado por eventos de tecla/eixo. */
internal class ControllerLiveState {
    val pressed: SnapshotStateList<Int> = mutableStateListOf()
    var axes by mutableStateOf(AxisState())
    var lastDevice by mutableIntStateOf(-1)
    var lastInput by mutableStateOf<String?>(null)

    fun onKey(e: KeyEvent, label: String) {
        lastDevice = e.deviceId
        when (e.action) {
            KeyEvent.ACTION_DOWN -> if (e.keyCode !in pressed) pressed += e.keyCode
            KeyEvent.ACTION_UP -> pressed -= e.keyCode
        }
        if (e.action == KeyEvent.ACTION_DOWN) lastInput = label
    }

    fun onMotion(e: MotionEvent) {
        lastDevice = e.deviceId
        axes = e.toAxisState()
    }
}

/**
 * Painel "Testar controle": lista controles conectados (nome, vendor/product,
 * fontes) e acende botões, analógicos e gatilhos ao vivo.
 *
 * Com [consumeInput], os botões do controle ficam no painel (B não volta a
 * tela), exceto D-pad e A, que continuam navegando e ativando.
 */
@Composable
fun ControllerTestPanel(
    modifier: Modifier = Modifier,
    accent: Color = ControlsDefaultAccent,
    consumeInput: Boolean = true,
) {
    GlassTheme(accent) {
        val context = LocalContext.current
        val live = remember { ControllerLiveState() }
        var devices by remember { mutableStateOf(listControllers(context)) }

        DisposableEffect(context) {
            val im = context.getSystemService(InputManager::class.java)
            val listener = object : InputManager.InputDeviceListener {
                override fun onInputDeviceAdded(deviceId: Int) { devices = listControllers(context) }
                override fun onInputDeviceRemoved(deviceId: Int) { devices = listControllers(context) }
                override fun onInputDeviceChanged(deviceId: Int) { devices = listControllers(context) }
            }
            im?.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
            onDispose { im?.unregisterInputDeviceListener(listener) }
        }

        GamepadEventEffect { event ->
            when (event) {
                is KeyEvent -> {
                    if (!event.isFromController() || event.isSystem) return@GamepadEventEffect false
                    live.onKey(event, KeyLabels.key(context, event.keyCode))
                    consumeInput && !GamepadCodes.isDpad(event.keyCode) &&
                        event.keyCode != KeyEvent.KEYCODE_BUTTON_A && event.keyCode != KeyEvent.KEYCODE_DPAD_CENTER
                }
                is MotionEvent -> {
                    if (!event.isJoystickMove()) return@GamepadEventEffect false
                    live.onMotion(event)
                    consumeInput
                }
                else -> false
            }
        }

        ControllerTestContent(devices, live, modifier)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ControllerTestContent(devices: List<ControllerInfo>, live: ControllerLiveState, modifier: Modifier = Modifier) {
    val c = LocalGlass.current
    Column(modifier.glassPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(stringResource(R.string.controls_section_test))
        if (devices.isEmpty()) {
            HintText(stringResource(R.string.controls_test_no_devices))
        }
        for (d in devices) {
            val active = d.id == live.lastDevice
            Column(
                Modifier
                    .fillMaxWidth()
                    .border(1.dp, if (active) c.accent else c.line, ControlShape)
                    .background(if (active) c.accent.copy(alpha = 0.08f) else Color.Transparent, ControlShape)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(
                        stringResource(if (d.external) R.string.controls_test_external else R.string.controls_test_built_in),
                        color = c.textDim, fontSize = 12.sp,
                    )
                }
                Text(
                    stringResource(R.string.controls_test_ids, "0x%04X".format(d.vendorId), "0x%04X".format(d.productId)),
                    color = c.textDim, fontSize = 12.sp,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (label in sourceLabels(d.sources)) {
                        Text(
                            stringResource(label), fontSize = 11.sp, color = c.accent,
                            modifier = Modifier
                                .border(1.dp, c.accent.copy(alpha = 0.4f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        ControllerDiagram(live)

        Text(
            live.lastInput?.let { stringResource(R.string.controls_test_last, it) } ?: stringResource(R.string.controls_test_waiting),
            color = if (live.lastInput != null) c.accent else c.textDim,
            fontSize = 13.sp,
        )
    }
}

private fun sourceLabels(sources: Int): List<Int> {
    fun has(s: Int) = (sources and s) == s
    return buildList {
        if (has(InputDevice.SOURCE_GAMEPAD)) add(R.string.controls_source_gamepad)
        if (has(InputDevice.SOURCE_JOYSTICK)) add(R.string.controls_source_joystick)
        if (has(InputDevice.SOURCE_DPAD)) add(R.string.controls_source_dpad)
        if (has(InputDevice.SOURCE_KEYBOARD)) add(R.string.controls_source_keyboard)
        if (has(InputDevice.SOURCE_TOUCHSCREEN)) add(R.string.controls_source_touch)
        if (has(InputDevice.SOURCE_MOUSE)) add(R.string.controls_source_mouse)
    }
}

/** Desenho do controle: gatilhos, ombros, analógicos, D-pad, ABXY e Select/Start. */
@Composable
private fun ControllerDiagram(live: ControllerLiveState) {
    val ax = live.axes
    val p = live.pressed
    val hat = InputMapper.dpadKeysFor(Vec2(ax.hatX, ax.hatY), 0.5f)
    fun on(code: Int) = code in p || code in hat

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 420.dp
        val stick: Dp = if (compact) 84.dp else 104.dp
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TriggerBar("L2", maxOf(ax.l2, if (on(GamepadCodes.BUTTON_L2)) 1f else 0f))
                    Pill("L1", on(GamepadCodes.BUTTON_L1))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(keyLabel(GamepadCodes.BUTTON_SELECT), on(GamepadCodes.BUTTON_SELECT))
                    Pill(keyLabel(GamepadCodes.BUTTON_MODE), on(GamepadCodes.BUTTON_MODE))
                    Pill(keyLabel(GamepadCodes.BUTTON_START), on(GamepadCodes.BUTTON_START))
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
                    TriggerBar("R2", maxOf(ax.r2, if (on(GamepadCodes.BUTTON_R2)) 1f else 0f))
                    Pill("R1", on(GamepadCodes.BUTTON_R1))
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StickGauge("L3", Vec2(ax.leftX, ax.leftY), on(GamepadCodes.BUTTON_THUMBL), stick)
                Cross(
                    stick,
                    up = on(GamepadCodes.DPAD_UP), down = on(GamepadCodes.DPAD_DOWN),
                    left = on(GamepadCodes.DPAD_LEFT), right = on(GamepadCodes.DPAD_RIGHT),
                    labels = null,
                )
                Cross(
                    stick,
                    up = on(GamepadCodes.BUTTON_Y), down = on(GamepadCodes.BUTTON_A),
                    left = on(GamepadCodes.BUTTON_X), right = on(GamepadCodes.BUTTON_B),
                    labels = listOf("Y", "A", "X", "B"),
                )
                StickGauge("R3", Vec2(ax.rightX, ax.rightY), on(GamepadCodes.BUTTON_THUMBR), stick)
            }
        }
    }
}

@Composable
private fun Pill(label: String, on: Boolean) {
    val c = LocalGlass.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .background(if (on) c.accent.copy(alpha = 0.35f) else Color(0x14FFFFFF), shape)
            .border(1.dp, if (on) c.accent else c.line, shape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Text(label, fontSize = 12.sp, color = if (on) Color.White else LocalGlass.current.textDim, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TriggerBar(label: String, value: Float) {
    val c = LocalGlass.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 11.sp, color = c.textDim)
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(width = 72.dp, height = 8.dp)
                .background(Color(0x22FFFFFF), RoundedCornerShape(4.dp)),
        ) {
            Box(
                Modifier
                    .height(8.dp)
                    .fillMaxWidth(value.coerceIn(0f, 1f))
                    .background(c.accent, RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
private fun StickGauge(label: String, v: Vec2, clicked: Boolean, size: Dp) {
    val c = LocalGlass.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2f
            val center = Offset(r, r)
            drawCircle(if (clicked) c.accent.copy(alpha = 0.25f) else Color(0x22FFFFFF), r)
            drawCircle(c.accent.copy(alpha = 0.5f), r - 1f, style = Stroke(1.dp.toPx()))
            drawLine(c.line, Offset(0f, r), Offset(2 * r, r), 1f)
            drawLine(c.line, Offset(r, 0f), Offset(r, 2 * r), 1f)
            val len = v.length
            val k = if (len > 1f) 1f / len else 1f
            val dot = Offset(center.x + v.x * k * (r - 8.dp.toPx()), center.y + v.y * k * (r - 8.dp.toPx()))
            drawCircle(c.accent.copy(alpha = 0.3f), 10.dp.toPx(), dot)
            drawCircle(c.accent, 5.dp.toPx(), dot)
        }
        Text(label, fontSize = 11.sp, color = if (clicked) c.accent else c.textDim)
    }
}

/** Quatro botões em cruz (D-pad ou ABXY); [labels] em ordem cima, baixo, esquerda, direita. */
@Composable
private fun Cross(size: Dp, up: Boolean, down: Boolean, left: Boolean, right: Boolean, labels: List<String>?) {
    val c = LocalGlass.current
    val cell = size / 3
    Box(Modifier.size(size)) {
        val spots = listOf(
            Triple(cell, 0.dp, up),
            Triple(cell, cell * 2, down),
            Triple(0.dp, cell, left),
            Triple(cell * 2, cell, right),
        )
        spots.forEachIndexed { i, (x, y, on) ->
            Box(
                Modifier
                    .padding(start = x, top = y)
                    .size(cell)
                    .padding(2.dp)
                    .background(if (on) c.accent.copy(alpha = 0.45f) else Color(0x1AFFFFFF), if (labels != null) RoundedCornerShape(50) else RoundedCornerShape(6.dp))
                    .border(1.dp, if (on) c.accent else c.line, if (labels != null) RoundedCornerShape(50) else RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (labels != null) Text(labels[i], fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.White else c.textDim)
            }
        }
    }
}
