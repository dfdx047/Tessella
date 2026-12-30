// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tessella.runtime.R
import dev.tessella.input.ProfileEdits.applyFpsDualStickPreset
import dev.tessella.input.ProfileEdits.deletePreset
import dev.tessella.input.ProfileEdits.loadPreset
import dev.tessella.input.ProfileEdits.newBinding
import dev.tessella.input.ProfileEdits.newElement
import dev.tessella.input.ProfileEdits.resetSetup
import dev.tessella.input.ProfileEdits.savePreset
import dev.tessella.input.ProfileEdits.withAxis
import dev.tessella.input.ProfileEdits.withBinding
import dev.tessella.input.ProfileEdits.withElement
import dev.tessella.input.ProfileEdits.withoutBinding
import dev.tessella.input.ProfileEdits.withoutElement
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal sealed interface EditorSelection {
    data class Binding(val id: String) : EditorSelection
    data class Element(val id: String) : EditorSelection
}

/** O que o D-pad move no modo "mover". */
internal enum class GrabPart { POSITION, END_POINT }

/** Pedido de captura: a próxima tecla (ou eixo) do controle vai para cá. */
internal class CaptureRequest(
    val title: Int,
    val acceptKeys: Boolean = true,
    val acceptAxes: Boolean = false,
    val onKey: (Int) -> Unit = {},
    val onAxis: (AxisSource) -> Unit = {},
)

internal enum class EditorDialog { PRESETS, CONFIRM_RESET, CONFIRM_EXIT }

/**
 * Estado do editor sobre o jogo. As mudanças ficam aqui até "Salvar"; o
 * jogo continua com o perfil antigo enquanto se edita.
 */
@Stable
internal class EditorState(val original: ControlProfile) {
    var profile by mutableStateOf(original)
    var selection by mutableStateOf<EditorSelection?>(null)
    var capture by mutableStateOf<CaptureRequest?>(null)
    var grab by mutableStateOf<GrabPart?>(null)
    var dialog by mutableStateOf<EditorDialog?>(null)

    val setup: ControlSetup get() = profile.setup
    val dirty: Boolean get() = profile != original

    fun edit(block: ControlSetup.() -> ControlSetup) {
        profile = profile.copy(setup = setup.block())
    }

    fun selectedBinding(): TouchBinding? =
        (selection as? EditorSelection.Binding)?.let { setup.binding(it.id) }

    fun selectedElement(): OverlayElement? =
        (selection as? EditorSelection.Element)?.let { s -> setup.overlay.elements.firstOrNull { it.id == s.id } }

    /** Move a seleção no modo "mover" (unidades normalizadas). */
    fun nudge(dx: Float, dy: Float) {
        val part = grab ?: return
        selectedBinding()?.let { b ->
            val t = b.target
            val moved = if (part == GrabPart.END_POINT) t.copy(x2 = t.x2 + dx, y2 = t.y2 + dy) else t.copy(x = t.x + dx, y = t.y + dy)
            edit { withBinding(b.copy(target = moved)) }
            return
        }
        selectedElement()?.let { e -> edit { withElement(e.copy(x = e.x + dx, y = e.y + dy)) } }
    }

    /** B / Voltar: desfaz o nível mais interno. false = nada a desfazer (fechar o editor). */
    fun back(): Boolean {
        when {
            capture != null -> capture = null
            grab != null -> grab = null
            dialog != null -> dialog = null
            selection != null -> selection = null
            else -> return false
        }
        return true
    }
}

/**
 * Editor visual desenhado sobre o jogo em execução: arrastar para posicionar
 * alvos de toque (no espaço do jogo) e controles da tela (no espaço do
 * contêiner), inspetor com sliders, captura de botão, presets. Operável por
 * toque e por D-pad/analógico + A/B.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ControlEditor(
    state: EditorState,
    guestWidth: Int,
    guestHeight: Int,
    onSave: (ControlProfile) -> Unit,
    onCancel: () -> Unit,
) {
    val c = LocalGlass.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val landscape = maxWidth > maxHeight
        val fit = GuestFit(w, h, guestWidth, guestHeight)
        val minDim = min(fit.width, fit.height)
        val setup = state.setup

        // Fundo: véu leve (o jogo continua visível), contorno e grade do jogo.
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { state.selection = null; state.grab = null } },
        ) {
            drawRect(Color(0x59000000))
            val gridColor = c.accent.copy(alpha = 0.07f)
            for (i in 1 until 10) {
                val gx = fit.left + fit.width * i / 10f
                val gy = fit.top + fit.height * i / 10f
                drawLine(gridColor, Offset(gx, fit.top), Offset(gx, fit.top + fit.height), 1f)
                drawLine(gridColor, Offset(fit.left, gy), Offset(fit.left + fit.width, gy), 1f)
            }
            drawRect(
                c.accent.copy(alpha = 0.45f),
                topLeft = Offset(fit.left, fit.top),
                size = androidx.compose.ui.geometry.Size(fit.width, fit.height),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
            )
            // Decorações dos vínculos: raio dos analógicos, trajeto dos swipes.
            for (b in setup.bindings) {
                val t = b.target
                val p = Offset(fit.left + t.x * fit.width, fit.top + t.y * fit.height)
                val selected = state.selection == EditorSelection.Binding(b.id)
                val col = c.accent.copy(alpha = if (selected) 0.9f else 0.45f)
                when (t.type) {
                    TargetType.VIRTUAL_STICK -> {
                        drawCircle(c.accent.copy(alpha = 0.08f), t.radius * minDim, p)
                        drawCircle(col, t.radius * minDim, p, style = Stroke(1.5.dp.toPx()))
                    }
                    TargetType.CAMERA_DRAG -> drawCircle(
                        col, t.radius * minDim, p,
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                    )
                    TargetType.SWIPE -> {
                        val e = Offset(fit.left + t.x2 * fit.width, fit.top + t.y2 * fit.height)
                        drawLine(col, p, e, 2.dp.toPx(), StrokeCap.Round)
                        val ang = atan2(e.y - p.y, e.x - p.x)
                        val head = 12.dp.toPx()
                        for (s in floatArrayOf(-0.5f, 0.5f)) {
                            val a = ang + Math.PI.toFloat() + s
                            drawLine(col, e, Offset(e.x + head * cos(a), e.y + head * sin(a)), 2.dp.toPx(), StrokeCap.Round)
                        }
                    }
                    else -> Unit
                }
            }
        }

        // Alças dos vínculos de toque.
        for (b in setup.bindings) {
            key(b.id) { BindingHandles(state, b, fit, minDim) }
        }
        // Controles da tela (espaço do contêiner).
        for (e in setup.overlay.elements) {
            key(e.id) { ElementHandle(state, e, w, h) }
        }

        val saveFocus = remember { FocusRequester() }
        EditorToolbar(state, saveFocus, onSave, onCancel, Modifier.align(Alignment.TopCenter))

        val hasInspector = state.selection != null && (state.selectedBinding() != null || state.selectedElement() != null)
        if (hasInspector) {
            val panelMod = if (landscape) {
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = 84.dp, end = 12.dp, bottom = 12.dp)
                    .width(340.dp)
                    .fillMaxHeight()
            } else {
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * 0.5f)
            }
            Inspector(state, panelMod)
        }

        if (state.grab != null) {
            Banner(stringResource(R.string.controls_grab_hint), Modifier.align(Alignment.BottomStart).padding(16.dp))
        } else if (!hasInspector || landscape) {
            Banner(
                stringResource(R.string.controls_editor_hint),
                Modifier.align(Alignment.BottomStart).padding(16.dp),
                dim = true,
            )
        }

        when (state.dialog) {
            EditorDialog.PRESETS -> PresetsDialog(state)
            EditorDialog.CONFIRM_RESET -> ConfirmDialog(
                text = stringResource(R.string.controls_confirm_reset),
                confirm = stringResource(R.string.controls_reset),
                danger = true,
                onConfirm = {
                    state.profile = state.profile.resetSetup()
                    state.selection = null
                    state.dialog = null
                },
                onDismiss = { state.dialog = null },
            )
            EditorDialog.CONFIRM_EXIT -> ExitDialog(state, onSave, onCancel)
            null -> Unit
        }

        state.capture?.let { CaptureCard(it) { state.capture = null } }

        LaunchedEffect(state.dialog, state.capture) {
            if (state.dialog == null && state.capture == null) runCatching { saveFocus.requestFocus() }
        }
    }
}

@Composable
private fun EditorToolbar(
    state: EditorState,
    saveFocus: FocusRequester,
    onSave: (ControlProfile) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) {
    val c = LocalGlass.current
    val setup = state.setup
    val placeholderLabel = keyLabel(GamepadCodes.BUTTON_A)
    Row(
        modifier
            .padding(12.dp)
            .glassPanel()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.controls_editor_title),
            color = c.accent,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            modifier = Modifier.padding(end = 4.dp),
        )
        for (mode in ControlMode.entries) {
            GlassChip(stringResource(KeyLabels.mode(mode)), setup.mode == mode, { state.edit { copy(mode = mode) } })
        }
        Divider()
        GlassToggle(
            stringResource(R.string.controls_overlay_visible),
            setup.overlay.visible,
            { v -> state.edit { copy(overlay = overlay.copy(visible = v)) } },
        )
        Divider()
        GlassButton(stringResource(R.string.controls_add_target), {
            var created: TouchBinding? = null
            state.edit {
                val (s, b) = newBinding(BindingSource.Key(GamepadCodes.BUTTON_A), TouchTarget(TargetType.TAP, 0.5f, 0.5f))
                created = b
                s
            }
            val b = created ?: return@GlassButton
            state.selection = EditorSelection.Binding(b.id)
            state.capture = CaptureRequest(
                R.string.controls_capture_any, acceptKeys = true, acceptAxes = true,
                onKey = { code -> state.edit { withBinding(b.copy(source = BindingSource.Key(code))) } },
                onAxis = { axis ->
                    val type = if (axis.isStick) TargetType.VIRTUAL_STICK else TargetType.TAP
                    state.edit { withBinding(b.copy(source = BindingSource.Axis(axis), target = b.target.copy(type = type))) }
                },
            )
        }, compact = true)
        GlassButton(stringResource(R.string.controls_add_button), {
            var created: OverlayElement? = null
            state.edit {
                val (s, e) = newElement(OverlayKind.BUTTON, 0.85f, 0.7f, placeholderLabel, OverlayEmit.Key(GamepadCodes.BUTTON_A))
                created = e
                s
            }
            created?.let { state.selection = EditorSelection.Element(it.id) }
        }, compact = true)
        GlassButton(stringResource(R.string.controls_add_stick), {
            var created: OverlayElement? = null
            state.edit {
                val (s, e) = newElement(OverlayKind.STICK, 0.15f, 0.7f, "", OverlayEmit.Dpad)
                created = e
                s
            }
            created?.let { state.selection = EditorSelection.Element(it.id) }
        }, compact = true)
        Divider()
        GlassButton(stringResource(R.string.controls_preset_fps), {
            state.profile = state.profile.applyFpsDualStickPreset()
            val cam = state.setup.bindings.firstOrNull { it.target.type == TargetType.CAMERA_DRAG }
                ?: state.setup.bindings.firstOrNull()
            state.selection = cam?.let { EditorSelection.Binding(it.id) }
            state.grab = null
        }, compact = true)
        GlassButton(stringResource(R.string.controls_presets), { state.dialog = EditorDialog.PRESETS }, compact = true)
        GlassButton(stringResource(R.string.controls_reset), { state.dialog = EditorDialog.CONFIRM_RESET }, compact = true, danger = true)
        Divider()
        GlassButton(stringResource(R.string.controls_cancel), onCancel, compact = true)
        GlassButton(
            stringResource(R.string.controls_save),
            { onSave(state.profile) },
            primary = true,
            compact = true,
            focusRequester = saveFocus,
        )
    }
}

@Composable
private fun Divider() {
    Box(Modifier.size(width = 1.dp, height = 26.dp).background(LocalGlass.current.line))
}

@Composable
private fun Banner(text: String, modifier: Modifier, dim: Boolean = false) {
    val c = LocalGlass.current
    Box(modifier.glassPanel().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, color = if (dim) c.textDim else c.accent, fontSize = 12.sp)
    }
}

/** Alça arrastável e focável centrada em [center] (pixels do contêiner). */
@Composable
private fun DragHandle(
    center: Offset,
    size: Dp,
    focusable: Boolean,
    onSelect: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val half = with(LocalDensity.current) { size.toPx() / 2f }
    val select by rememberUpdatedState(onSelect)
    val start by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    Box(
        Modifier
            .offset { IntOffset((center.x - half).roundToInt(), (center.y - half).roundToInt()) }
            .size(size)
            .pointerInput(Unit) {
                var total = Offset.Zero
                detectDragGestures(onDragStart = { total = Offset.Zero; start() }) { ch, amount ->
                    ch.consume()
                    total += amount
                    drag(total)
                }
            }
            .then(if (focusable) Modifier.focusRing(CircleShape).glassClickable(onClick = select) else Modifier),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun BindingHandles(state: EditorState, b: TouchBinding, fit: GuestFit, minDim: Float) {
    val c = LocalGlass.current
    val current by rememberUpdatedState(b)
    val t = b.target
    val selected = state.selection == EditorSelection.Binding(b.id)
    val p = Offset(fit.left + t.x * fit.width, fit.top + t.y * fit.height)
    var startPos by remember { mutableStateOf(Offset.Zero) }
    val label = sourceLabel(b.source)

    DragHandle(
        center = p,
        size = 46.dp,
        focusable = true,
        onSelect = { state.selection = EditorSelection.Binding(b.id); state.grab = null },
        onDragStart = {
            state.selection = EditorSelection.Binding(b.id)
            startPos = Offset(current.target.x, current.target.y)
        },
        onDrag = { total ->
            val cur = current
            state.edit {
                withBinding(cur.copy(target = cur.target.copy(x = startPos.x + total.x / fit.width, y = startPos.y + total.y / fit.height)))
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(Color(0xC0081018), r * 0.82f)
            drawCircle(c.accent.copy(alpha = if (selected) 1f else 0.7f), r * 0.82f, style = Stroke(if (selected) 2.5.dp.toPx() else 1.5.dp.toPx()))
            when (t.type) {
                TargetType.HOLD -> drawCircle(c.accent.copy(alpha = 0.5f), r * 0.6f, style = Stroke(1.dp.toPx()))
                TargetType.TOGGLE -> drawRect(
                    c.accent.copy(alpha = 0.5f),
                    topLeft = Offset(r * 0.5f, r * 0.5f),
                    size = androidx.compose.ui.geometry.Size(r, r),
                    style = Stroke(1.dp.toPx()),
                )
                else -> Unit
            }
        }
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1)
    }

    if (t.type == TargetType.SWIPE) {
        var startEnd by remember { mutableStateOf(Offset.Zero) }
        DragHandle(
            center = Offset(fit.left + t.x2 * fit.width, fit.top + t.y2 * fit.height),
            size = 26.dp,
            focusable = false,
            onSelect = {},
            onDragStart = {
                state.selection = EditorSelection.Binding(b.id)
                startEnd = Offset(current.target.x2, current.target.y2)
            },
            onDrag = { total ->
                val cur = current
                state.edit {
                    withBinding(cur.copy(target = cur.target.copy(x2 = startEnd.x + total.x / fit.width, y2 = startEnd.y + total.y / fit.height)))
                }
            },
        ) {
            Box(Modifier.size(14.dp).background(c.accent, CircleShape))
        }
    }

    if (selected && (t.type == TargetType.VIRTUAL_STICK || t.type == TargetType.CAMERA_DRAG)) {
        var startRadius by remember { mutableStateOf(0f) }
        DragHandle(
            center = Offset(p.x + t.radius * minDim, p.y),
            size = 28.dp,
            focusable = false,
            onSelect = {},
            onDragStart = { startRadius = current.target.radius },
            onDrag = { total ->
                val cur = current
                state.edit { withBinding(cur.copy(target = cur.target.copy(radius = startRadius + total.x / minDim))) }
            },
        ) {
            Box(Modifier.size(16.dp).background(c.accent.copy(alpha = 0.3f), CircleShape))
            Box(Modifier.size(9.dp).background(c.accent, CircleShape))
        }
    }
}

@Composable
private fun ElementHandle(state: EditorState, e: OverlayElement, w: Float, h: Float) {
    val current by rememberUpdatedState(e)
    var startPos by remember { mutableStateOf(Offset.Zero) }
    val selected = state.selection == EditorSelection.Element(e.id)
    val size = e.baseSize()
    DragHandle(
        center = Offset(e.x * w, e.y * h),
        size = size,
        focusable = true,
        onSelect = { state.selection = EditorSelection.Element(e.id); state.grab = null },
        onDragStart = {
            state.selection = EditorSelection.Element(e.id)
            startPos = Offset(current.x, current.y)
        },
        onDrag = { total ->
            val cur = current
            state.edit { withElement(cur.copy(x = startPos.x + total.x / w, y = startPos.y + total.y / h)) }
        },
    ) {
        // A prévia respeita a opacidade, mas nunca some de todo no editor.
        Box(Modifier.fillMaxSize().alpha(e.opacity.coerceIn(0f, 1f).coerceAtLeast(0.25f)), contentAlignment = Alignment.Center) {
            if (e.kind == OverlayKind.STICK) {
                OverlayStickVisual(e.label, Vec2.ZERO, size, highlight = selected)
            } else {
                OverlayButtonVisual(e.label, false, size, highlight = selected)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Inspector(state: EditorState, modifier: Modifier) {
    Column(
        modifier
            .glassPanel()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val b = state.selectedBinding()
        val e = state.selectedElement()
        if (b != null) BindingInspector(state, b)
        if (e != null) ElementInspector(state, e)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BindingInspector(state: EditorState, b: TouchBinding) {
    val c = LocalGlass.current
    val t = b.target
    fun update(nt: TouchTarget) = state.edit { withBinding(b.copy(target = nt)) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.controls_touch_target), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f))
        GlassButton(stringResource(R.string.controls_delete), {
            state.edit { withoutBinding(b.id) }
            state.selection = null
        }, danger = true, compact = true)
    }

    SectionTitle(stringResource(R.string.controls_source))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(sourceLabel(b.source), color = c.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        GlassButton(stringResource(R.string.controls_bind_press), {
            state.capture = CaptureRequest(
                R.string.controls_capture_any, acceptKeys = true, acceptAxes = true,
                onKey = { code -> state.edit { withBinding(b.copy(source = BindingSource.Key(code))) } },
                onAxis = { axis -> state.edit { withBinding(b.copy(source = BindingSource.Axis(axis))) } },
            )
        }, compact = true)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (axis in AxisSource.entries) {
            GlassChip(axisLabel(axis), b.source == BindingSource.Axis(axis), {
                state.edit { withBinding(b.copy(source = BindingSource.Axis(axis))) }
            })
        }
    }

    SectionTitle(stringResource(R.string.controls_action))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (type in TargetType.entries) {
            GlassChip(stringResource(KeyLabels.target(type)), t.type == type, { update(t.copy(type = type)) })
        }
    }

    GlassButton(stringResource(R.string.controls_move_dpad), { state.grab = GrabPart.POSITION }, modifier = Modifier.fillMaxWidth())
    when (t.type) {
        TargetType.SWIPE -> {
            GlassButton(stringResource(R.string.controls_move_end), { state.grab = GrabPart.END_POINT }, modifier = Modifier.fillMaxWidth())
            GlassSlider(
                stringResource(R.string.controls_duration), t.durationMs.toFloat(),
                { update(t.copy(durationMs = it.roundToInt())) },
                TouchTarget.DURATION_MIN.toFloat()..2000f, 16f,
                stringResource(R.string.controls_value_ms, t.durationMs),
            )
        }
        TargetType.HOLD -> GlassSlider(
            stringResource(R.string.controls_hold_time), t.holdMs.toFloat(),
            { update(t.copy(holdMs = it.roundToInt())) },
            0f..3000f, 50f,
            stringResource(R.string.controls_value_ms, t.holdMs),
        )
        TargetType.VIRTUAL_STICK, TargetType.CAMERA_DRAG -> {
            GlassSlider(
                stringResource(R.string.controls_radius), t.radius,
                { update(t.copy(radius = it)) },
                TouchTarget.RADIUS_MIN..TouchTarget.RADIUS_MAX, 0.01f,
                stringResource(R.string.controls_value_percent, (t.radius * 100).roundToInt()),
            )
            if (t.type == TargetType.CAMERA_DRAG) {
                GlassSlider(
                    stringResource(R.string.controls_speed), t.speed,
                    { update(t.copy(speed = it)) },
                    TouchTarget.SPEED_MIN..3f, 0.05f,
                    stringResource(R.string.controls_value_times, t.speed),
                )
                GlassToggle(
                    stringResource(R.string.controls_camera_recenter),
                    t.recenter,
                    { update(t.copy(recenter = it)) },
                )
            }
        }
        else -> Unit
    }
    val axisSource = (b.source as? BindingSource.Axis)?.axis
    if (axisSource != null) {
        val axisCfg = state.setup.axis(axisSource)
        fun updateAxis(next: AxisSettings) = state.edit { withAxis(axisSource, next) }
        Spacer(Modifier.height(4.dp))
        SectionTitle(stringResource(R.string.controls_axis_tuning))
        GlassSlider(
            stringResource(R.string.controls_deadzone), axisCfg.deadzone,
            { updateAxis(axisCfg.copy(deadzone = it)) },
            0f..AxisSettings.DEADZONE_MAX, 0.01f,
            stringResource(R.string.controls_value_percent, (axisCfg.deadzone * 100).roundToInt()),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (ct in CurveType.entries) {
                GlassChip(stringResource(KeyLabels.curve(ct)), axisCfg.curve == ct, { updateAxis(axisCfg.copy(curve = ct)) })
            }
        }
        if (axisCfg.curve == CurveType.CUSTOM) {
            GlassSlider(
                stringResource(R.string.controls_exponent), axisCfg.exponent,
                { updateAxis(axisCfg.copy(exponent = it)) },
                AxisSettings.EXPONENT_MIN..AxisSettings.EXPONENT_MAX, 0.05f,
                stringResource(R.string.controls_value_times, axisCfg.exponent),
            )
        }
        if (axisSource.isStick) {
            GlassSlider(
                stringResource(R.string.controls_sensitivity_x), axisCfg.sensitivityX,
                { updateAxis(axisCfg.copy(sensitivityX = it)) },
                AxisSettings.SENSITIVITY_MIN..AxisSettings.SENSITIVITY_MAX, 0.05f,
                stringResource(R.string.controls_value_times, axisCfg.sensitivityX),
            )
            GlassSlider(
                stringResource(R.string.controls_sensitivity_y), axisCfg.sensitivityY,
                { updateAxis(axisCfg.copy(sensitivityY = it)) },
                AxisSettings.SENSITIVITY_MIN..AxisSettings.SENSITIVITY_MAX, 0.05f,
                stringResource(R.string.controls_value_times, axisCfg.sensitivityY),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassToggle(stringResource(R.string.controls_invert_x), axisCfg.invertX, { updateAxis(axisCfg.copy(invertX = it)) })
                GlassToggle(stringResource(R.string.controls_invert_y), axisCfg.invertY, { updateAxis(axisCfg.copy(invertY = it)) })
            }
        } else {
            GlassSlider(
                stringResource(R.string.controls_sensitivity), axisCfg.sensitivity,
                { updateAxis(axisCfg.copy(sensitivity = it)) },
                AxisSettings.SENSITIVITY_MIN..AxisSettings.SENSITIVITY_MAX, 0.05f,
                stringResource(R.string.controls_value_times, axisCfg.sensitivity),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ElementInspector(state: EditorState, e: OverlayElement) {
    val c = LocalGlass.current
    val context = LocalContext.current
    fun update(ne: OverlayElement) = state.edit { withElement(ne) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(if (e.kind == OverlayKind.STICK) R.string.controls_overlay_stick else R.string.controls_overlay_button),
            fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.weight(1f),
        )
        GlassButton(stringResource(R.string.controls_delete), {
            state.edit { withoutElement(e.id) }
            state.selection = null
        }, danger = true, compact = true)
    }

    SectionTitle(stringResource(R.string.controls_label))
    GlassTextField(e.label, { update(e.copy(label = it)) }, stringResource(R.string.controls_label_hint), Modifier.fillMaxWidth(), OverlayElement.LABEL_MAX)

    SectionTitle(stringResource(R.string.controls_emits))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GlassChip(stringResource(R.string.controls_emit_key), e.emit is OverlayEmit.Key, {
            if (e.emit !is OverlayEmit.Key) update(e.copy(emit = OverlayEmit.Key(GamepadCodes.BUTTON_A)))
        })
        GlassChip(stringResource(R.string.controls_emit_binding), e.emit is OverlayEmit.Binding, {
            val first = state.setup.bindings.firstOrNull()
            if (e.emit !is OverlayEmit.Binding && first != null) update(e.copy(emit = OverlayEmit.Binding(first.id)))
        })
        if (e.kind == OverlayKind.STICK) {
            GlassChip(stringResource(R.string.controls_emit_dpad), e.emit == OverlayEmit.Dpad, { update(e.copy(emit = OverlayEmit.Dpad)) })
        }
    }
    when (val emit = e.emit) {
        is OverlayEmit.Key -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(keyLabel(emit.keyCode), color = c.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            GlassButton(stringResource(R.string.controls_bind_press), {
                state.capture = CaptureRequest(R.string.controls_capture_key, onKey = { code ->
                    val cur = state.setup.overlay.elements.firstOrNull { it.id == e.id } ?: return@CaptureRequest
                    // O rótulo acompanha a tecla se ainda era o nome da anterior (ou vazio).
                    val oldName = (cur.emit as? OverlayEmit.Key)?.let { KeyLabels.key(context, it.keyCode) }
                    val label = if (cur.label.isEmpty() || cur.label == oldName) KeyLabels.key(context, code) else cur.label
                    state.edit { withElement(cur.copy(emit = OverlayEmit.Key(code), label = label.take(OverlayElement.LABEL_MAX))) }
                })
            }, compact = true)
        }
        is OverlayEmit.Binding -> {
            if (state.setup.bindings.isEmpty()) {
                HintText(stringResource(R.string.controls_no_targets))
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (b in state.setup.bindings) {
                        GlassChip(
                            stringResource(R.string.controls_binding_row, sourceLabel(b.source), stringResource(KeyLabels.target(b.target.type))),
                            emit.bindingId == b.id,
                            { update(e.copy(emit = OverlayEmit.Binding(b.id))) },
                        )
                    }
                }
            }
        }
        OverlayEmit.Dpad -> Unit
    }

    GlassSlider(
        stringResource(R.string.controls_scale), e.scale,
        { update(e.copy(scale = it)) },
        OverlayElement.SCALE_MIN..OverlayElement.SCALE_MAX, 0.05f,
        stringResource(R.string.controls_value_times, e.scale),
    )
    GlassSlider(
        stringResource(R.string.controls_opacity), e.opacity.coerceIn(0f, 1f),
        { update(e.copy(opacity = it.coerceIn(0f, 1f))) },
        0f..1f, 0.05f,
        stringResource(R.string.controls_value_percent, (e.opacity.coerceIn(0f, 1f) * 100).roundToInt()),
    )
    GlassButton(stringResource(R.string.controls_move_dpad), { state.grab = GrabPart.POSITION }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun DialogFrame(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .widthIn(max = 460.dp)
                .glassPanel()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
private fun ConfirmDialog(text: String, confirm: String, danger: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    DialogFrame {
        Text(text, fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
            GlassButton(stringResource(R.string.controls_cancel), onDismiss, focusRequester = first)
            GlassButton(confirm, onConfirm, danger = danger, primary = !danger)
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun ExitDialog(state: EditorState, onSave: (ControlProfile) -> Unit, onCancel: () -> Unit) {
    val first = remember { FocusRequester() }
    DialogFrame {
        Text(stringResource(R.string.controls_confirm_exit), fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(stringResource(R.string.controls_keep_editing), { state.dialog = null })
            GlassButton(stringResource(R.string.controls_discard), onCancel, danger = true)
            GlassButton(stringResource(R.string.controls_save), { onSave(state.profile) }, primary = true, focusRequester = first)
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun PresetsDialog(state: EditorState) {
    val c = LocalGlass.current
    val first = remember { FocusRequester() }
    val defaultName = stringResource(R.string.controls_preset_default_name, state.profile.presets.size + 1)
    var name by remember { mutableStateOf("") }
    DialogFrame {
        Text(stringResource(R.string.controls_presets), color = c.accent, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.controls_preset_fps), fontWeight = FontWeight.Medium)
                HintText(stringResource(R.string.controls_preset_fps_desc))
            }
            GlassButton(stringResource(R.string.controls_preset_load), {
                state.profile = state.profile.applyFpsDualStickPreset()
                val cam = state.setup.bindings.firstOrNull { it.target.type == TargetType.CAMERA_DRAG }
                state.selection = cam?.let { EditorSelection.Binding(it.id) }
                state.dialog = null
            }, compact = true, primary = true)
        }
        if (state.profile.presets.isEmpty()) {
            HintText(stringResource(R.string.controls_presets_empty))
        }
        for (p in state.profile.presets) {
            key(p.name) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.name, modifier = Modifier.weight(1f), maxLines = 1)
                    GlassButton(stringResource(R.string.controls_preset_load), {
                        state.profile = state.profile.loadPreset(p.name)
                        state.selection = null
                        state.dialog = null
                    }, compact = true)
                    GlassButton(stringResource(R.string.controls_delete), {
                        state.profile = state.profile.deletePreset(p.name)
                    }, compact = true, danger = true)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassTextField(name, { name = it }, defaultName, Modifier.weight(1f), ProfileJson.PRESET_NAME_MAX)
            GlassButton(stringResource(R.string.controls_preset_save), {
                state.profile = state.profile.savePreset(name.ifBlank { defaultName })
                name = ""
            }, primary = true)
        }
        GlassButton(stringResource(R.string.controls_close), { state.dialog = null }, focusRequester = first, modifier = Modifier.align(Alignment.End))
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** Cartão de "pressione um botão": a tecla chega pelo TessellaInput, não pelo foco. */
@Composable
internal fun CaptureCard(request: CaptureRequest, onCancel: () -> Unit) {
    val c = LocalGlass.current
    DialogFrame {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(56.dp)) {
                drawCircle(c.accent.copy(alpha = 0.15f), size.minDimension / 2f)
                drawCircle(c.accent, size.minDimension / 2f - 2.dp.toPx(), style = Stroke(2.dp.toPx()))
                drawCircle(c.accent, size.minDimension / 6f)
            }
        }
        Text(stringResource(request.title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.CenterHorizontally))
        HintText(stringResource(R.string.controls_capture_cancel_hint), Modifier.align(Alignment.CenterHorizontally), center = true)
        GlassButton(stringResource(R.string.controls_cancel), onCancel, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}
