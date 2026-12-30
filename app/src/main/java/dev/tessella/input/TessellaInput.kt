// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.io.File
import java.util.concurrent.Executors

/**
 * Fachada de controles de um jogo em execução.
 *
 * Contrato com o integrador (tudo na thread principal):
 * - [attach] com o contêiner que tem os MESMOS limites do GuestFrame e que é
 *   PAI dele (não o próprio GuestFrame, cujo dispatchTouchEvent não repassa a
 *   filhos). O overlay entra por cima, em tela cheia.
 * - [onKeyEvent] primeiro no dispatchKeyEvent da Activity; true = consumido.
 * - [onGenericMotionEvent] primeiro no dispatchGenericMotionEvent; true = consumido.
 * - Opcional, recomendado: [onGuestTouch] no GuestFrame.dispatchTouchEvent com
 *   o evento já em pixels do jogo; se devolver true, não entregue o evento você
 *   mesmo — ele sai, junto com os dedos sintéticos, por injectTouch num fluxo
 *   multitoque único.
 * - Os MotionEvents entregues a injectTouch são reciclados quando a chamada
 *   volta; copie com MotionEvent.obtain se precisar guardar.
 *
 * Acorde do editor: SELECT+START segurados juntos por 1 s.
 */
class TessellaInput(
    context: Context,
    val packageName: String,
    private val profileFile: File,
) {
    /** Cor de destaque do overlay e do editor. */
    var accent: Color = ControlsDefaultAccent
    var onOpenInGameMenu: (() -> Unit)? = null
    var onPanelVisibilityChanged: ((Boolean) -> Unit)? = null

    private val appContext = context.applicationContext ?: context
    private val main = Handler(Looper.getMainLooper())
    private val scheduler = HandlerScheduler(main)
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tessella-controls-io").apply { isDaemon = true }
    }

    private var profile: ControlProfile = ProfileJson.load(profileFile)
    internal val ui = OverlayUiState(profile.setup)

    private var touchSink: ((MotionEvent) -> Boolean)? = null
    private var keySink: ((KeyEvent) -> Boolean)? = null
    private var host: OverlayHost? = null

    private var keyDeviceId = KeyCharacterMap.VIRTUAL_KEYBOARD
    private var keySource = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD
    private val keyDownTimes = HashMap<Int, Long>()

    /** Teclas que seguiram para o jogo sem consumo e ainda estão pressionadas. */
    private val passedDown = HashSet<Int>()

    private val mapper = InputMapper(
        profile.setup, scheduler,
        object : MapperOutput {
            override fun key(keyCode: Int, down: Boolean, repeat: Int) {
                val sink = keySink ?: return
                val now = SystemClock.uptimeMillis()
                val downTime = if (down && repeat == 0) {
                    keyDownTimes[keyCode] = now
                    now
                } else {
                    keyDownTimes[keyCode] ?: now
                }
                if (!down) keyDownTimes.remove(keyCode)
                sink(keyEventOf(downTime, keyCode, down, repeat, keyDeviceId, keySource))
            }

            override fun touch(event: SyntheticTouch) {
                val sink = touchSink ?: return
                val me = event.toMotionEvent()
                try {
                    sink(me)
                } finally {
                    me.recycle()
                }
            }
        },
    )

    private val chord = ChordDetector(scheduler) { openEditor() }
    private val cheatsChord = ChordDetector(
        scheduler,
        keys = setOf(GamepadCodes.BUTTON_SELECT, GamepadCodes.BUTTON_R1),
        holdMs = 1000L,
    ) { openCheats() }
    private val menuChord = ChordDetector(
        scheduler,
        keys = setOf(GamepadCodes.BUTTON_SELECT, GamepadCodes.BUTTON_L1),
        holdMs = 600L,
    ) { onOpenInGameMenu?.invoke() }
    private val nav = StickNavigator(scheduler) { code, down, repeat ->
        val now = SystemClock.uptimeMillis()
        editorKey(
            KeyEvent(now, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, repeat, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD),
        )
    }

    val editorOpen: Boolean get() = ui.editor != null

    /** Painel de cheats aberto (acorde SELECT+R1, 1 s). */
    val cheatsOpen: Boolean get() = ui.cheats != null

    /** Algum painel do Tessella cobre o jogo e recebe as teclas. */
    val panelOpen: Boolean get() = editorOpen || cheatsOpen

    // ------------------------------------------------------------------ ciclo de vida

    /**
     * Liga o overlay a [container] e guarda os destinos de entrega. Chamar de
     * novo com o mesmo contêiner só atualiza tamanho e destinos (use após o
     * jogo mudar de resolução, por exemplo numa rotação).
     */
    fun attach(
        container: ViewGroup,
        guestWidth: Int,
        guestHeight: Int,
        injectTouch: (MotionEvent) -> Boolean,
        injectKey: (KeyEvent) -> Boolean,
    ) {
        touchSink = injectTouch
        keySink = injectKey
        setGuestSize(guestWidth, guestHeight)
        val existing = host
        if (existing != null && existing.parent === container) return
        existing?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val h = OverlayHost(container.context, this)
        container.addView(h, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        host = h
    }

    fun detach() {
        if (editorOpen) closeEditor(null)
        if (cheatsOpen) closeCheats()
        mapper.releaseAll()
        mapper.realCancel()
        chord.reset()
        cheatsChord.reset()
        menuChord.reset()
        nav.reset()
        passedDown.clear()
        host?.let { (it.parent as? ViewGroup)?.removeView(it) }
        host = null
        touchSink = null
        keySink = null
    }

    /** Nova resolução virtual do jogo (rotação). Solta tudo o que estava pressionado. */
    fun setGuestSize(width: Int, height: Int) {
        mapper.setGuestSize(width, height)
        ui.guestW = width.coerceAtLeast(1)
        ui.guestH = height.coerceAtLeast(1)
    }

    fun setOverlayVisible(visible: Boolean) {
        ui.runtimeVisible = visible
    }

    /** true enquanto há dedos sintéticos pousados no jogo. */
    fun syntheticPointersActive(): Boolean = mapper.syntheticPointersActive()

    // ------------------------------------------------------------------ teclas

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (host == null) return false
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        if (panelOpen) return editorKey(event)
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (event.isSystem) return false
        if (event.repeatCount == 0) {
            chord.onKey(code, down)
            cheatsChord.onKey(code, down)
            menuChord.onKey(code, down)
        }
        keyDeviceId = event.deviceId
        keySource = event.source
        val consumed = mapper.onButton(code, down, event.repeatCount)
        if (!consumed) {
            if (down) passedDown += code else passedDown -= code
        }
        return consumed
    }

    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (host == null || !event.isJoystickMove()) return false
        val state = event.toAxisState()
        if (panelOpen) {
            editorAxes(state)
            return true
        }
        return mapper.onAxes(state)
    }

    // ------------------------------------------------------------------ toque real

    /**
     * Toque real da tela, em pixels do jogo, para sair junto com os dedos
     * sintéticos. Devolve true se assumiu a entrega (via injectTouch).
     */
    fun onGuestTouch(event: MotionEvent): Boolean {
        if (touchSink == null) return false
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                moveAllExcept(event, index)
                mapper.realDown(event.getPointerId(index), event.getX(index), event.getY(index))
            }
            MotionEvent.ACTION_MOVE -> {
                moveAllExcept(event, -1)
                mapper.flush()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                moveAllExcept(event, -1)
                mapper.realUp(event.getPointerId(index))
            }
            MotionEvent.ACTION_CANCEL -> mapper.realCancel()
            else -> return false
        }
        return true
    }

    private fun moveAllExcept(event: MotionEvent, skip: Int) {
        for (i in 0 until event.pointerCount) {
            if (i != skip) mapper.realMove(event.getPointerId(i), event.getX(i), event.getY(i))
        }
    }

    /** Dedos que pousaram no overlay fora de um controle: seguem para o jogo. */
    internal fun forwardRealDown(hostId: Int, x: Float, y: Float, viewW: Int, viewH: Int): Boolean {
        val fit = GuestFit(viewW.toFloat(), viewH.toFloat(), ui.guestW, ui.guestH)
        if (!fit.containsHost(x, y)) return false
        val g = fit.toGuest(x, y)
        mapper.realDown(hostId, g.x, g.y)
        return true
    }

    internal fun forwardRealMove(hostId: Int, x: Float, y: Float, viewW: Int, viewH: Int) {
        val g = GuestFit(viewW.toFloat(), viewH.toFloat(), ui.guestW, ui.guestH).toGuest(x, y)
        mapper.realMove(hostId, g.x, g.y)
    }

    internal fun forwardFlush() = mapper.flush()
    internal fun forwardRealUp(hostId: Int) = mapper.realUp(hostId)
    internal fun forwardRealCancel() = mapper.realCancel()

    // ------------------------------------------------------------------ overlay

    internal fun overlayButton(element: OverlayElement, down: Boolean) {
        keyDeviceId = KeyCharacterMap.VIRTUAL_KEYBOARD
        keySource = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD
        mapper.overlayButton(element, down)
    }

    internal fun overlayStick(element: OverlayElement, v: Vec2) {
        keyDeviceId = KeyCharacterMap.VIRTUAL_KEYBOARD
        keySource = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD
        mapper.overlayStick(element, v)
    }

    // ------------------------------------------------------------------ editor

    fun isPanelOpen(): Boolean = panelOpen

    fun onBackPressed(): Boolean {
        val state = ui.editor
        if (state != null) {
            if (state.grab != null) state.grab = null else editorBack(state)
            return true
        }
        if (cheatsOpen) {
            closeCheats()
            return true
        }
        return false
    }

    /** Abre o editor visual sobre o jogo (também pelo acorde SELECT+START, 1 s). */
    /** Abre o painel de cheats sobre o jogo (também pelo acorde SELECT+R1, 1 s). */
    fun openCheats() {
        val h = host ?: return
        if (panelOpen) return
        chord.reset()
        cheatsChord.reset()
        menuChord.reset()
        mapper.releaseAll()
        ui.cheats = CheatsState(packageName)
        h.setEditing(true)
        onPanelVisibilityChanged?.invoke(true)
    }

    internal fun closeCheats() {
        nav.reset()
        ui.cheats = null
        host?.setEditing(false)
        onPanelVisibilityChanged?.invoke(panelOpen)
    }

    fun openEditor() {
        val h = host ?: return
        if (panelOpen) return
        chord.reset()
        cheatsChord.reset()
        menuChord.reset()
        mapper.releaseAll()
        ui.editor = EditorState(profile)
        h.setEditing(true)
        onPanelVisibilityChanged?.invoke(true)
    }

    internal fun closeEditor(save: ControlProfile?) {
        if (save != null) applyProfile(save)
        nav.reset()
        ui.editor = null
        host?.setEditing(false)
        onPanelVisibilityChanged?.invoke(panelOpen)
    }

    private fun applyProfile(p: ControlProfile) {
        profile = p
        mapper.updateSetup(p.setup)
        ui.setup = p.setup
        val file = profileFile
        io.execute {
            try {
                ProfileJson.save(file, p)
            } catch (e: Exception) {
                Log.w(TAG, "falha ao gravar ${file.path}", e)
            }
        }
    }

    /** Teclas com o editor aberto: captura, modo mover, voltar e foco do Compose. */
    private fun editorKey(event: KeyEvent): Boolean {
        val state = ui.editor ?: return cheatsKey(event)
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        // A soltura de uma tecla que o jogo viu descer volta para o jogo.
        if (!down && passedDown.remove(code)) return false
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_VOLUME_MUTE || code == KeyEvent.KEYCODE_POWER
        ) {
            return false
        }
        val capture = state.capture
        if (capture != null) {
            if (down && event.repeatCount == 0) {
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                    state.capture = null
                } else if (capture.acceptKeys) {
                    state.capture = null
                    capture.onKey(code)
                }
            }
            return true
        }
        if (state.grab != null) {
            if (down) {
                val step = GRAB_STEP * (1f + minOf(event.repeatCount, 12) * 0.5f)
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> state.nudge(-step, 0f)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> state.nudge(step, 0f)
                    KeyEvent.KEYCODE_DPAD_UP -> state.nudge(0f, -step)
                    KeyEvent.KEYCODE_DPAD_DOWN -> state.nudge(0f, step)
                }
            } else if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_B ||
                code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
                code == KeyEvent.KEYCODE_BACK
            ) {
                state.grab = null
            }
            return true
        }
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (!down) editorBack(state)
            return true
        }
        host?.dispatchToCompose(event)
        return true
    }

    /** Teclas com o painel de cheats aberto: B/voltar fecha, o resto navega no Compose. */
    private fun cheatsKey(event: KeyEvent): Boolean {
        if (!cheatsOpen) return false
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (!down && passedDown.remove(code)) return false
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_VOLUME_MUTE || code == KeyEvent.KEYCODE_POWER
        ) {
            return false
        }
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (!down) closeCheats()
            return true
        }
        host?.dispatchToCompose(event)
        return true
    }

    private fun editorBack(state: EditorState) {
        if (state.back()) return
        if (state.dirty) state.dialog = EditorDialog.CONFIRM_EXIT else closeEditor(null)
    }

    private fun editorAxes(s: AxisState) {
        val state = ui.editor
        if (state == null) {
            if (cheatsOpen) {
                nav.update(if (s.hatX != 0f || s.hatY != 0f) Vec2(s.hatX, s.hatY) else Vec2(s.leftX, s.leftY))
            }
            return
        }
        val capture = state.capture
        if (capture != null) {
            if (capture.acceptAxes) {
                val axis = when {
                    Vec2(s.leftX, s.leftY).length > CAPTURE_AXIS -> AxisSource.LEFT_STICK
                    Vec2(s.rightX, s.rightY).length > CAPTURE_AXIS -> AxisSource.RIGHT_STICK
                    s.l2 > CAPTURE_AXIS -> AxisSource.L2
                    s.r2 > CAPTURE_AXIS -> AxisSource.R2
                    else -> null
                }
                if (axis != null) {
                    state.capture = null
                    capture.onAxis(axis)
                    return
                }
            }
            // HAT como tecla: o D-pad de alguns controles chega só como eixo.
            if (capture.acceptKeys) {
                val keys = InputMapper.dpadKeysFor(Vec2(s.hatX, s.hatY), 0.5f)
                keys.firstOrNull()?.let {
                    state.capture = null
                    capture.onKey(it)
                }
            }
            return
        }
        val v = if (s.hatX != 0f || s.hatY != 0f) Vec2(s.hatX, s.hatY) else Vec2(s.leftX, s.leftY)
        nav.update(v)
    }

    companion object {
        private const val TAG = "TessellaInput"
        private const val GRAB_STEP = 0.005f
        private const val CAPTURE_AXIS = 0.6f
    }
}

/** Estado observável do overlay (Compose). */
internal class OverlayUiState(setup: ControlSetup) {
    var setup by mutableStateOf(setup)
    var runtimeVisible by mutableStateOf(true)
    var guestW by mutableIntStateOf(1)
    var guestH by mutableIntStateOf(1)
    var editor by mutableStateOf<EditorState?>(null)
    var cheats by mutableStateOf<CheatsState?>(null)
}

/**
 * Converte analógico/HAT em setas do D-pad com repetição, para navegar no
 * editor sem D-pad físico.
 */
internal class StickNavigator(
    private val scheduler: TaskScheduler,
    private val emit: (code: Int, down: Boolean, repeat: Int) -> Unit,
) {
    private var current: Int? = null
    private var repeat = 0
    private var timer: Cancellable? = null

    fun update(v: Vec2) {
        val dir = when {
            v.length < 0.6f -> null
            kotlin.math.abs(v.x) >= kotlin.math.abs(v.y) -> if (v.x > 0) GamepadCodes.DPAD_RIGHT else GamepadCodes.DPAD_LEFT
            else -> if (v.y > 0) GamepadCodes.DPAD_DOWN else GamepadCodes.DPAD_UP
        }
        // Histerese: só solta abaixo de 0.4.
        if (dir == null && current != null && v.length > 0.4f) return
        if (dir == current) return
        stop()
        current = dir
        if (dir != null) {
            repeat = 0
            emit(dir, true, 0)
            timer = scheduler.schedule(380) { tick() }
        }
    }

    private fun tick() {
        val dir = current ?: return
        repeat++
        emit(dir, true, repeat)
        timer = scheduler.schedule(110) { tick() }
    }

    private fun stop() {
        timer?.cancel()
        timer = null
        current?.let { emit(it, false, 0) }
        current = null
    }

    fun reset() {
        timer?.cancel()
        timer = null
        current = null
    }
}

/**
 * View do overlay: deixa passar ao jogo os toques que não caem num controle e
 * encaminha (pelo fluxo único) os dedos que pousam fora dos controles enquanto
 * um controle já está pressionado — situação em que o ViewGroup pai entrega
 * todos os dedos novos a este alvo.
 */
@SuppressLint("ViewConstructor")
internal class OverlayHost(context: Context, private val input: TessellaInput) : FrameLayout(context) {
    private val compose = ComposeView(context)
    private val controlRects = HashMap<String, Rect>()
    private val foreign = HashSet<Int>()
    private var ownOwner: StandaloneOwner? = null
    private var previousFocus: View? = null

    init {
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        isFocusable = false
        isClickable = false
        compose.setContent {
            OverlayRoot(input, input.ui, input.accent, onBounds = { id, rect ->
                if (rect == null) controlRects.remove(id) else controlRects[id] = rect
            })
        }
        addView(compose, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        if (findViewTreeLifecycleOwner() == null || findViewTreeSavedStateRegistryOwner() == null) {
            // Janela sem donos de ciclo de vida (Activity que não é Component):
            // o overlay traz os seus.
            val owner = StandaloneOwner()
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            ownOwner = owner
        }
        super.onAttachedToWindow()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        ownOwner?.destroy()
        ownOwner = null
    }

    private fun hitsControl(x: Float, y: Float): Boolean {
        if (!input.ui.runtimeVisible || !input.ui.setup.overlay.visible) return false
        val p = Offset(x, y)
        return controlRects.values.any { it.contains(p) }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (input.panelOpen) {
            super.dispatchTouchEvent(ev)
            return true
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                foreign.clear()
                if (!hitsControl(ev.x, ev.y)) return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                if (!hitsControl(ev.getX(i), ev.getY(i))) {
                    val id = ev.getPointerId(i)
                    if (input.forwardRealDown(id, ev.getX(i), ev.getY(i), width, height)) foreign += id
                }
            }
            MotionEvent.ACTION_MOVE -> if (foreign.isNotEmpty()) {
                for (i in 0 until ev.pointerCount) {
                    val id = ev.getPointerId(i)
                    if (id in foreign) input.forwardRealMove(id, ev.getX(i), ev.getY(i), width, height)
                }
                input.forwardFlush()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val id = ev.getPointerId(ev.actionIndex)
                if (foreign.remove(id)) input.forwardRealUp(id)
            }
            MotionEvent.ACTION_UP -> {
                for (id in foreign) input.forwardRealUp(id)
                foreign.clear()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (foreign.isNotEmpty()) input.forwardRealCancel()
                foreign.clear()
            }
        }
        super.dispatchTouchEvent(ev)
        return true
    }

    /** Entra/sai do modo editor: o foco Android vem para o Compose e depois volta. */
    fun setEditing(editing: Boolean) {
        if (editing) {
            previousFocus = rootView?.findFocus()
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
            // Em modo toque uma View só aceita foco se for focável nesse modo;
            // o Compose pede o foco Android ao focar o primeiro item.
            compose.getChildAt(0)?.isFocusableInTouchMode = true
            post {
                val inner = compose.getChildAt(0)
                inner?.isFocusableInTouchMode = true
                if (inner != null && !inner.hasFocus() && !inner.requestFocus()) compose.requestFocus()
            }
        } else {
            compose.clearFocus()
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            previousFocus?.takeIf { it.isAttachedToWindow }?.requestFocus()
            previousFocus = null
        }
    }

    fun dispatchToCompose(event: KeyEvent) {
        val inner = compose.getChildAt(0)
        if (inner != null && !inner.isFocused && !inner.hasFocus()) {
            inner.isFocusableInTouchMode = true
            inner.requestFocus()
        }
        compose.dispatchKeyEvent(event)
    }
}

/** Donos de ciclo de vida próprios, para janelas sem ViewTree owners. */
private class StandaloneOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

    init {
        controller.performAttach()
        controller.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

/** Conteúdo do overlay: controles durante o jogo ou o editor por cima dele. */
@Composable
internal fun OverlayRoot(input: TessellaInput, ui: OverlayUiState, accent: Color, onBounds: (String, Rect?) -> Unit) {
    GlassTheme(accent) {
        val editor = ui.editor
        val cheats = ui.cheats
        if (cheats != null) {
            CheatsPanel(cheats, onClose = { input.closeCheats() })
        } else if (editor != null) {
            ControlEditor(
                editor, ui.guestW, ui.guestH,
                onSave = { input.closeEditor(it) },
                onCancel = { input.closeEditor(null) },
            )
        } else if (ui.runtimeVisible && ui.setup.overlay.visible) {
            OverlayControlsLayer(ui.setup.overlay.elements, input::overlayButton, input::overlayStick, onBounds)
        }
    }
}
