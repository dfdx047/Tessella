// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tessella.runtime.R
import dev.tessella.input.ProfileEdits.deletePreset
import dev.tessella.input.ProfileEdits.loadPreset
import dev.tessella.input.ProfileEdits.savePreset
import dev.tessella.input.ProfileEdits.withAxis
import dev.tessella.input.ProfileEdits.withRemap
import dev.tessella.input.ProfileEdits.withoutBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * Tela de controles de um jogo, para o app biblioteca: modo, remapeamento de
 * botões (por captura), zona morta/curva/inversão por analógico com prévia ao
 * vivo, vínculos de toque, presets e o painel de teste do controle.
 *
 * Cada mudança é gravada (atômica) em [profileFile]. Os eventos do controle
 * são lidos direto da janela; não precisa de fiação na Activity.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlsSettingsScreen(
    packageName: String,
    profileFile: File,
    onBack: () -> Unit,
    accent: Color = ControlsDefaultAccent,
) {
    GlassTheme(accent) {
        val scope = rememberCoroutineScope()
        val saveLock = remember { Mutex() }
        var profile by remember(profileFile) { mutableStateOf<ControlProfile?>(null) }
        LaunchedEffect(profileFile) {
            profile = withContext(Dispatchers.IO) { ProfileJson.load(profileFile) }
        }
        var capture by remember { mutableStateOf<CaptureRequest?>(null) }
        var liveAxes by remember { mutableStateOf(AxisState()) }

        fun commit(p: ControlProfile) {
            profile = p
            scope.launch(Dispatchers.IO) {
                saveLock.withLock { runCatching { ProfileJson.save(profileFile, p) } }
            }
        }

        GamepadEventEffect { event ->
            val cap = capture
            when (event) {
                is KeyEvent -> {
                    if (cap == null) return@GamepadEventEffect false
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                            capture = null
                        } else if (cap.acceptKeys && !event.isSystem) {
                            capture = null
                            cap.onKey(event.keyCode)
                        }
                    }
                    true
                }
                is MotionEvent -> {
                    if (!event.isJoystickMove()) return@GamepadEventEffect false
                    liveAxes = event.toAxisState()
                    cap != null
                }
                else -> false
            }
        }

        val backFocus = remember { FocusRequester() }
        Box(Modifier.fillMaxSize().glassBackdrop()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 920.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlassButton("‹  " + stringResource(R.string.controls_back), onBack, focusRequester = backFocus, compact = true)
                        Column(Modifier.padding(start = 14.dp).weight(1f)) {
                            Text(stringResource(R.string.controls_settings_title), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                            Text(packageName, color = LocalGlass.current.textDim, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    HintText(stringResource(R.string.controls_chord_hint))

                    val p = profile
                    if (p != null) {
                        ModeSection(p) { commit(it) }
                        RemapSection(p, { commit(it) }) { capture = it }
                        SticksSection(p, liveAxes) { commit(it) }
                        BindingsSection(p) { commit(it) }
                        PresetsSection(p) { commit(it) }
                    }
                    ControllerTestPanel(Modifier.fillMaxWidth(), accent, consumeInput = false)
                    Spacer(Modifier.height(24.dp))
                }
            }
            capture?.let { CaptureCard(it) { capture = null } }
        }
        LaunchedEffect(Unit) { runCatching { backFocus.requestFocus() } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModeSection(p: ControlProfile, commit: (ControlProfile) -> Unit) {
    Column(Modifier.fillMaxWidth().glassPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(stringResource(R.string.controls_section_mode))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (mode in ControlMode.entries) {
                GlassChip(stringResource(KeyLabels.mode(mode)), p.setup.mode == mode, {
                    commit(p.copy(setup = p.setup.copy(mode = mode)))
                })
            }
        }
        HintText(stringResource(KeyLabels.modeHint(p.setup.mode)))
    }
}

@Composable
private fun RemapSection(p: ControlProfile, commit: (ControlProfile) -> Unit, startCapture: (CaptureRequest) -> Unit) {
    val c = LocalGlass.current
    // A captura em duas etapas guarda a tecla física entre uma e outra.
    fun captureTarget(from: Int) {
        startCapture(
            CaptureRequest(R.string.controls_remap_capture_to, onKey = { to ->
                commit(p.copy(setup = p.setup.withRemap(from, to)))
            }),
        )
    }
    Column(Modifier.fillMaxWidth().glassPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.controls_section_remap))
        HintText(stringResource(R.string.controls_remap_only_passthrough))
        if (p.setup.remap.isEmpty()) HintText(stringResource(R.string.controls_remap_empty))
        for ((from, to) in p.setup.remap.entries.sortedBy { it.key }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.controls_binding_row, keyLabel(from), keyLabel(to)),
                    modifier = Modifier.weight(1f),
                    color = c.text,
                )
                GlassButton(stringResource(R.string.controls_bind_press), { captureTarget(from) }, compact = true)
                Spacer(Modifier.size(8.dp))
                GlassButton(stringResource(R.string.controls_delete), {
                    commit(p.copy(setup = p.setup.withRemap(from, null)))
                }, compact = true, danger = true)
            }
        }
        GlassButton(stringResource(R.string.controls_remap_add), {
            startCapture(CaptureRequest(R.string.controls_remap_capture_from, onKey = { from -> captureTarget(from) }))
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SticksSection(p: ControlProfile, live: AxisState, commit: (ControlProfile) -> Unit) {
    var selected by remember { mutableStateOf(AxisSource.LEFT_STICK) }
    val axes = listOf(AxisSource.LEFT_STICK, AxisSource.RIGHT_STICK, AxisSource.L2, AxisSource.R2)
    val s = p.setup.axis(selected)
    fun set(n: AxisSettings) = commit(p.copy(setup = p.setup.withAxis(selected, n)))
    val liveInput = when (selected) {
        AxisSource.LEFT_STICK -> Vec2(live.leftX, live.leftY).length
        AxisSource.RIGHT_STICK -> Vec2(live.rightX, live.rightY).length
        AxisSource.L2 -> live.l2
        AxisSource.R2 -> live.r2
        AxisSource.DPAD -> 0f
    }.coerceIn(0f, 1f)

    Column(Modifier.fillMaxWidth().glassPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(stringResource(R.string.controls_section_sticks))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in axes) GlassChip(axisLabel(a), selected == a, { selected = a })
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth > 560.dp
            val controls: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassSlider(
                        stringResource(R.string.controls_deadzone), s.deadzone, { set(s.copy(deadzone = it)) },
                        0f..AxisSettings.DEADZONE_MAX, 0.01f,
                        stringResource(R.string.controls_value_percent, (s.deadzone * 100).roundToInt()),
                    )
                    Text(stringResource(R.string.controls_curve), color = LocalGlass.current.textDim, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (ct in CurveType.entries) GlassChip(stringResource(KeyLabels.curve(ct)), s.curve == ct, { set(s.copy(curve = ct)) })
                    }
                    if (s.curve == CurveType.CUSTOM) {
                        GlassSlider(
                            stringResource(R.string.controls_exponent), s.exponent, { set(s.copy(exponent = it)) },
                            AxisSettings.EXPONENT_MIN..AxisSettings.EXPONENT_MAX, 0.05f,
                            stringResource(R.string.controls_value_times, s.exponent),
                        )
                    }
                    GlassSlider(
                        stringResource(R.string.controls_sensitivity), s.sensitivity, { set(s.copy(sensitivity = it)) },
                        AxisSettings.SENSITIVITY_MIN..AxisSettings.SENSITIVITY_MAX, 0.05f,
                        stringResource(R.string.controls_value_times, s.sensitivity),
                    )
                    if (selected.isStick) {
                        GlassSlider(
                            stringResource(R.string.controls_sensitivity_x), s.sensitivityX, { set(s.copy(sensitivityX = it)) },
                            AxisSettings.SENSITIVITY_MIN..AxisSettings.SENSITIVITY_MAX, 0.05f,
                            stringResource(R.string.controls_value_times, s.sensitivityX),
                        )
                        GlassSlider(
                            stringResource(R.string.controls_sensitivity_y), s.sensitivityY, { set(s.copy(sensitivityY = it)) },
                            AxisSettings.SENSITIVITY_MIN..AxisSettings.SENSITIVITY_MAX, 0.05f,
                            stringResource(R.string.controls_value_times, s.sensitivityY),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassToggle(stringResource(R.string.controls_invert_x), s.invertX, { set(s.copy(invertX = it)) })
                            GlassToggle(stringResource(R.string.controls_invert_y), s.invertY, { set(s.copy(invertY = it)) })
                        }
                    }
                }
            }
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Box(Modifier.weight(1f)) { controls() }
                    CurvePreview(s, liveInput, Modifier.size(220.dp))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    controls()
                    CurvePreview(s, liveInput, Modifier.fillMaxWidth().height(200.dp))
                }
            }
        }
        HintText(stringResource(R.string.controls_curve_preview_hint))
    }
}

/** Gráfico entrada → saída da curva, com o ponto da entrada ao vivo. */
@Composable
internal fun CurvePreview(settings: AxisSettings, liveInput: Float, modifier: Modifier = Modifier) {
    val c = LocalGlass.current
    val samples = remember(settings) { AxisMath.responseSamples(settings, 64) }
    Canvas(modifier.glassPanel(ControlShape).padding(12.dp)) {
        val w = size.width
        val h = size.height
        for (i in 1 until 4) {
            val gx = w * i / 4f
            val gy = h * i / 4f
            drawLine(c.line, Offset(gx, 0f), Offset(gx, h), 1f)
            drawLine(c.line, Offset(0f, gy), Offset(w, gy), 1f)
        }
        drawLine(
            c.textDim.copy(alpha = 0.5f), Offset(0f, h), Offset(w, 0f), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
        )
        val dz = settings.sanitized().deadzone
        drawRect(c.danger.copy(alpha = 0.10f), size = androidx.compose.ui.geometry.Size(w * dz, h))
        val path = Path()
        samples.forEachIndexed { i, v ->
            val x = v.x * w
            val y = h - v.y * h
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, c.accent.copy(alpha = 0.25f), style = Stroke(6.dp.toPx()))
        drawPath(path, c.accent, style = Stroke(2.dp.toPx()))
        val s = settings.sanitized()
        val out = (AxisMath.curve(AxisMath.deadzone(liveInput, s.deadzone), s.effectiveExponent) * s.sensitivity).coerceIn(0f, 1f)
        val dot = Offset(liveInput * w, h - out * h)
        drawCircle(c.accent.copy(alpha = 0.3f), 10.dp.toPx(), dot)
        drawCircle(Color.White, 4.dp.toPx(), dot)
    }
}

@Composable
private fun BindingsSection(p: ControlProfile, commit: (ControlProfile) -> Unit) {
    Column(Modifier.fillMaxWidth().glassPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.controls_section_bindings))
        if (p.setup.bindings.isEmpty()) HintText(stringResource(R.string.controls_bindings_empty))
        for (b in p.setup.bindings) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.controls_binding_row, sourceLabel(b.source), stringResource(KeyLabels.target(b.target.type))),
                    modifier = Modifier.weight(1f),
                )
                GlassButton(stringResource(R.string.controls_delete), {
                    commit(p.copy(setup = p.setup.withoutBinding(b.id)))
                }, compact = true, danger = true)
            }
        }
    }
}

@Composable
private fun PresetsSection(p: ControlProfile, commit: (ControlProfile) -> Unit) {
    val defaultName = stringResource(R.string.controls_preset_default_name, p.presets.size + 1)
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().glassPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.controls_section_presets))
        if (p.presets.isEmpty()) HintText(stringResource(R.string.controls_presets_empty))
        for (preset in p.presets) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(preset.name, modifier = Modifier.weight(1f), maxLines = 1)
                GlassButton(stringResource(R.string.controls_preset_load), { commit(p.loadPreset(preset.name)) }, compact = true)
                GlassButton(stringResource(R.string.controls_delete), { commit(p.deletePreset(preset.name)) }, compact = true, danger = true)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassTextField(name, { name = it }, defaultName, Modifier.weight(1f), ProfileJson.PRESET_NAME_MAX)
            GlassButton(stringResource(R.string.controls_preset_save), {
                commit(p.savePreset(name.ifBlank { defaultName }))
                name = ""
            }, primary = true)
        }
    }
}
