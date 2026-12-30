// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

/** Leitura bruta dos eixos de um controle (analógicos -1..1, gatilhos 0..1). */
data class AxisState(
    val leftX: Float = 0f,
    val leftY: Float = 0f,
    val rightX: Float = 0f,
    val rightY: Float = 0f,
    val l2: Float = 0f,
    val r2: Float = 0f,
    val hatX: Float = 0f,
    val hatY: Float = 0f,
)

/** Saída do motor: teclas para o jogo e eventos de toque compostos. */
interface MapperOutput {
    fun key(keyCode: Int, down: Boolean, repeat: Int)
    fun touch(event: SyntheticTouch)
}

/**
 * Núcleo do mapeamento: recebe botões e eixos (sem tipos Android) e produz
 * teclas remapeadas e um fluxo multitoque sintético em pixels do jogo.
 *
 * Uma thread só (a principal): eventos, tarefas do [scheduler] e mudanças de
 * perfil não podem vir de threads diferentes.
 */
class InputMapper(
    setup: ControlSetup,
    private val scheduler: TaskScheduler,
    private val output: MapperOutput,
    width: Int = 1,
    height: Int = 1,
) {
    var setup: ControlSetup = setup.sanitized()
        private set

    var guestWidth: Int = width.coerceAtLeast(1)
        private set
    var guestHeight: Int = height.coerceAtLeast(1)
        private set

    private val composer = TouchComposer(scheduler::now) { output.touch(it) }

    private class Runtime {
        var pointer: Int? = null
        var downAt = 0L
        var pendingUp: Cancellable? = null
        var swipe: Cancellable? = null
        var axisOn = false
        var deflection = Vec2.ZERO
        var camPos = Vec2.ZERO
        var lastTick = 0L
    }

    private val runtimes = HashMap<String, Runtime>()
    private val heldRemaps = HashMap<Int, Int>()
    private val heldEmitted = HashMap<String, Int>()
    private val heldOverlayDpad = HashMap<String, Set<Int>>()
    private val dpadKeysDown = HashSet<Int>()
    private var hatKeys: Set<Int> = emptySet()
    private var raw = AxisState()
    private var cameraTicker: Cancellable? = null

    /** Troca a configuração: tudo o que estava pressionado é solto antes. */
    fun updateSetup(newSetup: ControlSetup) {
        releaseAll()
        setup = newSetup.sanitized()
    }

    fun setGuestSize(width: Int, height: Int) {
        if (width == guestWidth && height == guestHeight) return
        releaseAll()
        guestWidth = width.coerceAtLeast(1)
        guestHeight = height.coerceAtLeast(1)
    }

    fun syntheticPointersActive(): Boolean = composer.syntheticCount > 0

    // ------------------------------------------------------------------ botões

    /**
     * Um botão físico. Devolve true se o evento foi consumido (o chamador não
     * deve entregá-lo ao jogo como está).
     */
    fun onButton(keyCode: Int, down: Boolean, repeat: Int = 0): Boolean {
        val dpad = GamepadCodes.isDpad(keyCode)
        if (dpad) {
            if (down) dpadKeysDown += keyCode else dpadKeysDown -= keyCode
        }
        if (!down) {
            heldRemaps.remove(keyCode)?.let {
                output.key(it, false, 0)
                runKeyBindings(keyCode, false, repeat)
                return true
            }
        }
        val mode = setup.mode
        var consumed = false
        if (mode != ControlMode.PASSTHROUGH) {
            if (runKeyBindings(keyCode, down, repeat) && mode == ControlMode.TOUCH_MAPPING) consumed = true
            if (dpad && hasAxisBinding(AxisSource.DPAD)) {
                driveAxisSource(AxisSource.DPAD)
                if (mode == ControlMode.TOUCH_MAPPING) consumed = true
            }
            composer.flush()
        }
        if (!consumed && mode != ControlMode.TOUCH_MAPPING && down) {
            val target = heldRemaps[keyCode] ?: setup.remap[keyCode]
            if (target != null) {
                heldRemaps[keyCode] = target
                output.key(target, true, repeat)
                consumed = true
            }
        }
        return consumed
    }

    private fun runKeyBindings(keyCode: Int, down: Boolean, repeat: Int): Boolean {
        if (setup.mode == ControlMode.PASSTHROUGH) return false
        var any = false
        for (b in setup.bindings) {
            val src = b.source as? BindingSource.Key ?: continue
            if (src.keyCode != keyCode) continue
            any = true
            if (repeat == 0) press(b, down)
        }
        return any
    }

    // ------------------------------------------------------------------ eixos

    /** Um evento de eixos. Devolve true se consumido (só em TOUCH_MAPPING com vínculos de eixo). */
    fun onAxes(state: AxisState): Boolean {
        raw = state
        val mode = setup.mode
        val newHat = dpadKeysFor(Vec2(state.hatX, state.hatY), HAT_THRESHOLD)
        if (mode != ControlMode.PASSTHROUGH && newHat != hatKeys) {
            for (code in hatKeys - newHat) runKeyBindings(code, false, 0)
            for (code in newHat - hatKeys) runKeyBindings(code, true, 0)
        }
        hatKeys = newHat
        if (mode == ControlMode.PASSTHROUGH) return false
        for (src in AxisSource.entries) {
            if (hasAxisBinding(src)) driveAxisSource(src)
        }
        composer.flush()
        return mode == ControlMode.TOUCH_MAPPING && setup.bindings.any {
            it.source is BindingSource.Axis ||
                (it.source is BindingSource.Key && GamepadCodes.isDpad(it.source.keyCode))
        }
    }

    private fun hasAxisBinding(src: AxisSource) =
        setup.bindings.any { (it.source as? BindingSource.Axis)?.axis == src }

    /** Valor processado (zona morta, curva, sensibilidade, inversão) de uma fonte. */
    fun processed(src: AxisSource): Vec2 {
        val s = setup.axis(src)
        return when (src) {
            AxisSource.LEFT_STICK -> AxisMath.processStick(Vec2(raw.leftX, raw.leftY), s)
            AxisSource.RIGHT_STICK -> AxisMath.processStick(Vec2(raw.rightX, raw.rightY), s)
            AxisSource.DPAD -> AxisMath.processStick(dpadVector(), s)
            AxisSource.L2 -> Vec2(AxisMath.processTrigger(raw.l2, s), 0f)
            AxisSource.R2 -> Vec2(AxisMath.processTrigger(raw.r2, s), 0f)
        }
    }

    /** Valor processado de câmera (sensibilidade X/Y independente para [TargetType.CAMERA_DRAG]). */
    fun processedCamera(src: AxisSource): Vec2 {
        val s = setup.axis(src)
        return when (src) {
            AxisSource.LEFT_STICK -> AxisMath.processCameraStick(Vec2(raw.leftX, raw.leftY), s)
            AxisSource.RIGHT_STICK -> AxisMath.processCameraStick(Vec2(raw.rightX, raw.rightY), s)
            AxisSource.DPAD -> AxisMath.processCameraStick(dpadVector(), s)
            AxisSource.L2 -> Vec2(AxisMath.processTrigger(raw.l2, s), 0f)
            AxisSource.R2 -> Vec2(AxisMath.processTrigger(raw.r2, s), 0f)
        }
    }

    private fun dpadVector(): Vec2 {
        val keysX = (if (GamepadCodes.DPAD_RIGHT in dpadKeysDown) 1f else 0f) -
            (if (GamepadCodes.DPAD_LEFT in dpadKeysDown) 1f else 0f)
        val keysY = (if (GamepadCodes.DPAD_DOWN in dpadKeysDown) 1f else 0f) -
            (if (GamepadCodes.DPAD_UP in dpadKeysDown) 1f else 0f)
        return Vec2(if (raw.hatX != 0f) raw.hatX else keysX, if (raw.hatY != 0f) raw.hatY else keysY)
    }

    private fun driveAxisSource(src: AxisSource) {
        var stickVec: Vec2? = null
        var cameraVec: Vec2? = null
        for (b in setup.bindings) {
            if ((b.source as? BindingSource.Axis)?.axis != src) continue
            val v = if (b.target.type == TargetType.CAMERA_DRAG) {
                cameraVec ?: processedCamera(src).also { cameraVec = it }
            } else {
                stickVec ?: processed(src).also { stickVec = it }
            }
            driveAnalog(b, v)
        }
    }

    private fun driveAnalog(b: TouchBinding, v: Vec2) {
        val rt = runtime(b.id)
        when (b.target.type) {
            TargetType.VIRTUAL_STICK -> driveStick(b, rt, v)
            TargetType.CAMERA_DRAG -> driveCamera(b, rt, v)
            else -> {
                val mag = v.length
                val on = if (rt.axisOn) mag > AXIS_RELEASE else mag > AXIS_PRESS
                if (on != rt.axisOn) {
                    rt.axisOn = on
                    press(b, on)
                }
            }
        }
    }

    private fun driveStick(b: TouchBinding, rt: Runtime, v: Vec2) {
        if (v.length == 0f) {
            liftNow(rt)
            return
        }
        if (rt.pointer == null) {
            // O dedo pousa no centro e só depois arrasta: joysticks "flutuantes"
            // se ancoram onde o dedo encosta.
            rt.pointer = composer.syntheticDown(b.target.x * guestWidth, b.target.y * guestHeight) ?: return
            rt.downAt = scheduler.now()
        }
        val p = AxisMath.stickPointer(b.target, v, guestWidth, guestHeight)
        composer.syntheticMove(rt.pointer!!, p.x, p.y)
    }

    private fun driveCamera(b: TouchBinding, rt: Runtime, v: Vec2) {
        rt.deflection = v
        if (v.length == 0f) {
            liftNow(rt)
            return
        }
        if (rt.pointer == null) {
            val a = anchorPx(b.target)
            rt.pointer = composer.syntheticDown(a.x, a.y) ?: return
            rt.camPos = a
            rt.lastTick = scheduler.now()
            rt.downAt = rt.lastTick
        }
        ensureCameraTicker()
    }

    private fun anchorPx(t: TouchTarget) = Vec2(t.x * guestWidth, t.y * guestHeight)

    private fun ensureCameraTicker() {
        if (cameraTicker == null) cameraTicker = scheduler.schedule(FRAME_MS) { cameraTick() }
    }

    private fun cameraTick() {
        cameraTicker = null
        val now = scheduler.now()
        var active = false
        for (b in setup.bindings) {
            if (b.target.type != TargetType.CAMERA_DRAG) continue
            val rt = runtimes[b.id] ?: continue
            val id = rt.pointer ?: continue
            if (rt.deflection.length == 0f) continue
            active = true
            val dt = now - rt.lastTick
            rt.lastTick = now
            val anchor = anchorPx(b.target)
            val (next, outside) = AxisMath.cameraStep(
                rt.camPos, anchor, rt.deflection, b.target, dt, guestWidth, guestHeight,
            )
            if (outside) {
                if (b.target.recenter) {
                    // Passou do raio: levanta e pousa de novo na âncora, como um
                    // polegar que recomeça o arrasto.
                    composer.syntheticUp(id)
                    rt.pointer = composer.syntheticDown(anchor.x, anchor.y)
                    rt.camPos = anchor
                } else {
                    val clamped = AxisMath.clampCameraPoint(next, anchor, b.target, guestWidth, guestHeight)
                    rt.camPos = clamped
                    composer.syntheticMove(id, clamped.x, clamped.y)
                }
            } else {
                rt.camPos = next
                composer.syntheticMove(id, next.x, next.y)
            }
        }
        composer.flush()
        if (active) ensureCameraTicker()
    }

    // ------------------------------------------------------------- vínculos

    private fun runtime(id: String) = runtimes.getOrPut(id) { Runtime() }

    /** Aperta ou solta um vínculo de toque (botão físico, gatilho digital ou overlay). */
    private fun press(b: TouchBinding, down: Boolean) {
        val rt = runtime(b.id)
        val t = b.target
        when (t.type) {
            TargetType.TAP -> if (down) touchDown(rt, t) else touchUp(rt, TouchTarget.TAP_MIN_MS)
            TargetType.HOLD -> if (down) touchDown(rt, t) else touchUp(rt, t.holdMs.toLong())
            TargetType.VIRTUAL_STICK, TargetType.CAMERA_DRAG ->
                if (down) touchDown(rt, t) else touchUp(rt, TouchTarget.TAP_MIN_MS)
            TargetType.TOGGLE -> if (down) {
                if (rt.pointer != null) liftNow(rt) else touchDown(rt, t)
            }
            TargetType.SWIPE -> if (down && rt.swipe == null && rt.pointer == null) startSwipe(b, rt)
        }
    }

    private fun touchDown(rt: Runtime, t: TouchTarget) {
        rt.pendingUp?.cancel()
        rt.pendingUp = null
        if (rt.pointer != null) return
        rt.pointer = composer.syntheticDown(t.x * guestWidth, t.y * guestHeight) ?: return
        rt.downAt = scheduler.now()
    }

    /** Solta respeitando um contato mínimo (jogos que leem o toque uma vez por quadro). */
    private fun touchUp(rt: Runtime, minMs: Long) {
        if (rt.pointer == null) return
        val elapsed = scheduler.now() - rt.downAt
        if (elapsed >= minMs) {
            liftNow(rt)
        } else {
            rt.pendingUp?.cancel()
            rt.pendingUp = scheduler.schedule(minMs - elapsed) {
                rt.pendingUp = null
                liftNow(rt)
            }
        }
    }

    private fun liftNow(rt: Runtime) {
        rt.pendingUp?.cancel()
        rt.pendingUp = null
        rt.pointer?.let { composer.syntheticUp(it) }
        rt.pointer = null
    }

    private fun startSwipe(b: TouchBinding, rt: Runtime) {
        val t = b.target
        rt.pointer = composer.syntheticDown(t.x * guestWidth, t.y * guestHeight) ?: return
        rt.downAt = scheduler.now()
        rt.swipe = scheduler.schedule(FRAME_MS) { swipeStep(b, rt) }
    }

    private fun swipeStep(b: TouchBinding, rt: Runtime) {
        val id = rt.pointer ?: run { rt.swipe = null; return }
        val t = b.target
        val f = (scheduler.now() - rt.downAt) / t.durationMs.toFloat()
        val x = AxisMath.lerp(t.x, t.x2, f) * guestWidth
        val y = AxisMath.lerp(t.y, t.y2, f) * guestHeight
        composer.syntheticMove(id, x, y)
        composer.flush()
        if (f >= 1f) {
            rt.swipe = null
            liftNow(rt)
        } else {
            rt.swipe = scheduler.schedule(FRAME_MS) { swipeStep(b, rt) }
        }
    }

    // ------------------------------------------------------------- overlay

    /** Botão (ou analógico usado como botão) da tela pressionado/solto. */
    fun overlayButton(element: OverlayElement, down: Boolean) {
        when (val e = element.emit) {
            is OverlayEmit.Key -> emitKey(element.id, e.keyCode, down)
            is OverlayEmit.Binding -> setup.binding(e.bindingId)?.let { press(it, down) }
            OverlayEmit.Dpad -> if (!down) overlayStick(element, Vec2.ZERO)
        }
        composer.flush()
    }

    /** Analógico da tela com deflexão [v] (círculo unitário, y para baixo). */
    fun overlayStick(element: OverlayElement, v: Vec2) {
        when (val e = element.emit) {
            OverlayEmit.Dpad -> {
                val now = dpadKeysFor(v, OVERLAY_DPAD_THRESHOLD)
                val before = heldOverlayDpad[element.id].orEmpty()
                for (code in before - now) output.key(code, false, 0)
                for (code in now - before) output.key(code, true, 0)
                if (now.isEmpty()) heldOverlayDpad.remove(element.id) else heldOverlayDpad[element.id] = now
            }
            is OverlayEmit.Key -> {
                val on = element.id in heldEmitted
                val want = if (on) v.length > AXIS_RELEASE else v.length > AXIS_PRESS
                if (want != on) emitKey(element.id, e.keyCode, want)
            }
            is OverlayEmit.Binding -> setup.binding(e.bindingId)?.let { driveAnalog(it, v) }
        }
        composer.flush()
    }

    private fun emitKey(elementId: String, code: Int, down: Boolean) {
        if (down) {
            if (heldEmitted.put(elementId, code) == null) output.key(code, true, 0)
        } else {
            heldEmitted.remove(elementId)?.let { output.key(it, false, 0) }
        }
    }

    // ------------------------------------------------------------ toque real

    /** Dedos reais da tela (já em pixels do jogo), para sair num fluxo só com os sintéticos. */
    fun realDown(hostId: Int, x: Float, y: Float) = composer.realDown(hostId, x, y)
    fun realMove(hostId: Int, x: Float, y: Float) = composer.realMove(hostId, x, y)
    fun realUp(hostId: Int) = composer.realUp(hostId)
    fun realCancel() = composer.realCancel()
    fun flush() = composer.flush()

    // --------------------------------------------------------------- reset

    /** Solta tudo: dedos sintéticos, teclas remapeadas e teclas do overlay. */
    fun releaseAll() {
        cameraTicker?.cancel()
        cameraTicker = null
        for (rt in runtimes.values) {
            rt.pendingUp?.cancel()
            rt.swipe?.cancel()
        }
        runtimes.clear()
        composer.cancelSynthetic()
        for ((_, target) in heldRemaps) output.key(target, false, 0)
        heldRemaps.clear()
        for ((_, code) in heldEmitted) output.key(code, false, 0)
        heldEmitted.clear()
        for ((_, codes) in heldOverlayDpad) for (c in codes) output.key(c, false, 0)
        heldOverlayDpad.clear()
        hatKeys = emptySet()
        raw = AxisState()
    }

    companion object {
        const val FRAME_MS = 16L
        const val AXIS_PRESS = 0.5f
        const val AXIS_RELEASE = 0.35f
        const val HAT_THRESHOLD = 0.5f
        const val OVERLAY_DPAD_THRESHOLD = 0.4f

        /** Setas do D-pad para uma deflexão (8 direções). */
        fun dpadKeysFor(v: Vec2, threshold: Float): Set<Int> {
            val out = HashSet<Int>(2)
            if (v.x > threshold) out += GamepadCodes.DPAD_RIGHT
            if (v.x < -threshold) out += GamepadCodes.DPAD_LEFT
            if (v.y > threshold) out += GamepadCodes.DPAD_DOWN
            if (v.y < -threshold) out += GamepadCodes.DPAD_UP
            return out
        }
    }
}

/**
 * Acorde do gamepad que abre o editor: todas as [keys] seguradas juntas por
 * [holdMs]. Padrão SELECT+START por 1 s.
 */
class ChordDetector(
    private val scheduler: TaskScheduler,
    private val keys: Set<Int> = setOf(GamepadCodes.BUTTON_SELECT, GamepadCodes.BUTTON_START),
    private val holdMs: Long = 1000L,
    private val onFire: () -> Unit,
) {
    private val down = HashSet<Int>()
    private var timer: Cancellable? = null

    /** true enquanto o acorde inteiro está pressionado (esperando ou já disparado). */
    val engaged: Boolean get() = down.size == keys.size

    fun onKey(code: Int, pressed: Boolean) {
        if (code !in keys) return
        if (pressed) down += code else down -= code
        if (engaged) {
            if (timer == null) {
                timer = scheduler.schedule(holdMs) {
                    timer = null
                    if (engaged) onFire()
                }
            }
        } else {
            timer?.cancel()
            timer = null
        }
    }

    fun reset() {
        down.clear()
        timer?.cancel()
        timer = null
    }
}
