// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputMapperTest {
    private val scheduler = ManualScheduler(1_000)
    private val touches = mutableListOf<SyntheticTouch>()
    private val keys = mutableListOf<Triple<Int, Boolean, Int>>()
    private val output = object : MapperOutput {
        override fun key(keyCode: Int, down: Boolean, repeat: Int) {
            keys += Triple(keyCode, down, repeat)
        }

        override fun touch(event: SyntheticTouch) {
            touches += event
        }
    }

    private fun mapper(setup: ControlSetup) = InputMapper(setup, scheduler, output, 1000, 500)

    private fun actions() = touches.map { it.action }

    private val A = GamepadCodes.BUTTON_A
    private val B = GamepadCodes.BUTTON_B

    @Test
    fun passthroughRemapsAndLetsOthersThrough() {
        val m = mapper(ControlSetup(remap = mapOf(A to B)))
        assertTrue(m.onButton(A, true))
        assertTrue(m.onButton(A, true, repeat = 1))
        assertTrue(m.onButton(A, false))
        assertFalse(m.onButton(GamepadCodes.BUTTON_X, true))
        assertEquals(listOf(Triple(B, true, 0), Triple(B, true, 1), Triple(B, false, 0)), keys)
        assertTrue(touches.isEmpty())
    }

    @Test
    fun remapReleaseGoesToOriginalTargetEvenAfterProfileChange() {
        val m = mapper(ControlSetup(remap = mapOf(A to B)))
        m.onButton(A, true)
        m.updateSetup(ControlSetup(remap = mapOf(A to GamepadCodes.BUTTON_Y)))
        // A troca de perfil já soltou B.
        assertEquals(listOf(Triple(B, true, 0), Triple(B, false, 0)), keys)
    }

    @Test
    fun tapBindingProducesDownUpInGuestPixelsAndIsConsumed() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(TouchBinding("b1", BindingSource.Key(A), TouchTarget(TargetType.TAP, 0.5f, 0.2f))),
        )
        val m = mapper(setup)
        assertTrue(m.onButton(A, true))
        assertTrue(m.syntheticPointersActive())
        scheduler.advanceBy(100)
        assertTrue(m.onButton(A, false))
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
        assertEquals(PointerSample(0, 500f, 100f), touches[0].pointers.single())
        assertFalse(m.syntheticPointersActive())
        // Botão sem vínculo segue para o jogo.
        assertFalse(m.onButton(B, true))
    }

    @Test
    fun quickTapIsHeldForMinimumContact() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(TouchBinding("b1", BindingSource.Key(A), TouchTarget(TargetType.TAP, 0.5f, 0.5f))),
        )
        val m = mapper(setup)
        m.onButton(A, true)
        scheduler.advanceBy(5)
        m.onButton(A, false)
        assertEquals(listOf(TouchAction.DOWN), actions())
        scheduler.advanceBy(TouchTarget.TAP_MIN_MS - 6)
        assertEquals(listOf(TouchAction.DOWN), actions())
        scheduler.advanceBy(1)
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
        assertEquals(1_000 + TouchTarget.TAP_MIN_MS, touches.last().eventTime)
    }

    @Test
    fun holdKeepsFingerForHoldMs() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(TouchBinding("h", BindingSource.Key(A), TouchTarget(TargetType.HOLD, 0.5f, 0.5f, holdMs = 600))),
        )
        val m = mapper(setup)
        m.onButton(A, true)
        m.onButton(A, false)
        scheduler.advanceBy(599)
        assertEquals(1, touches.size)
        scheduler.advanceBy(1)
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
    }

    @Test
    fun twoButtonsMakeAMultiTouchSequence() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(
                TouchBinding("b1", BindingSource.Key(A), TouchTarget(TargetType.TAP, 0.1f, 0.1f)),
                TouchBinding("b2", BindingSource.Key(B), TouchTarget(TargetType.TAP, 0.9f, 0.9f)),
            ),
        )
        val m = mapper(setup)
        m.onButton(A, true)
        m.onButton(B, true)
        scheduler.advanceBy(50)
        m.onButton(A, false)
        m.onButton(B, false)
        assertEquals(listOf(TouchAction.DOWN, TouchAction.POINTER_DOWN, TouchAction.POINTER_UP, TouchAction.UP), actions())
        assertEquals(listOf(0, 1), touches[1].pointers.map { it.id })
        assertEquals(1, touches[1].actionIndex)
        assertEquals(0, touches[2].actionIndex)
    }

    @Test
    fun toggleAlternatesOnPress() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(TouchBinding("t", BindingSource.Key(A), TouchTarget(TargetType.TOGGLE, 0.5f, 0.5f))),
        )
        val m = mapper(setup)
        m.onButton(A, true); m.onButton(A, false)
        assertEquals(listOf(TouchAction.DOWN), actions())
        m.onButton(A, true); m.onButton(A, false)
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
    }

    @Test
    fun swipeIsAnimatedByTheScheduler() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(
                TouchBinding("s", BindingSource.Key(A),
                    TouchTarget(TargetType.SWIPE, 0.1f, 0.5f, x2 = 0.9f, y2 = 0.5f, durationMs = 160)),
            ),
        )
        val m = mapper(setup)
        m.onButton(A, true)
        m.onButton(A, false) // soltar não interrompe o swipe
        assertEquals(listOf(TouchAction.DOWN), actions())
        assertEquals(100f, touches[0].pointers.single().x, 0.01f)
        scheduler.advanceBy(80)
        // Cinco passos de 16 ms: metade do caminho.
        assertEquals(500f, touches.last().pointers.single().x, 0.01f)
        assertEquals(TouchAction.MOVE, touches.last().action)
        // Pressionar de novo no meio do swipe não abre outro dedo.
        m.onButton(A, true)
        assertEquals(1, touches.count { it.action == TouchAction.DOWN || it.action == TouchAction.POINTER_DOWN })
        scheduler.advanceBy(200)
        val last = touches.last()
        assertEquals(TouchAction.UP, last.action)
        assertEquals(900f, last.pointers.single().x, 0.01f)
        assertEquals(1_160L, last.eventTime)
        val xs = touches.filter { it.action == TouchAction.MOVE }.map { it.pointers.single().x }
        assertEquals(xs.sorted(), xs)
        assertEquals(0, scheduler.pending)
    }

    @Test
    fun virtualStickDownAtCenterThenFollowsDeflection() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            axes = mapOf(AxisSource.LEFT_STICK to AxisSettings(deadzone = 0f)),
            bindings = listOf(
                TouchBinding("v", BindingSource.Axis(AxisSource.LEFT_STICK),
                    TouchTarget(TargetType.VIRTUAL_STICK, 0.2f, 0.6f, radius = 0.2f)),
            ),
        )
        val m = mapper(setup)
        assertTrue(m.onAxes(AxisState(leftX = 1f)))
        assertEquals(listOf(TouchAction.DOWN, TouchAction.MOVE), actions())
        assertEquals(PointerSample(0, 200f, 300f), touches[0].pointers.single())
        // raio = 0.2 · 500 (lado menor) = 100 px.
        assertEquals(PointerSample(0, 300f, 300f), touches[1].pointers.single())
        m.onAxes(AxisState(leftY = -0.5f))
        assertEquals(PointerSample(0, 200f, 250f), touches.last().pointers.single())
        m.onAxes(AxisState())
        assertEquals(TouchAction.UP, touches.last().action)
    }

    @Test
    fun deadzoneKeepsStickIdle() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            axes = mapOf(AxisSource.LEFT_STICK to AxisSettings(deadzone = 0.3f)),
            bindings = listOf(
                TouchBinding("v", BindingSource.Axis(AxisSource.LEFT_STICK),
                    TouchTarget(TargetType.VIRTUAL_STICK, 0.2f, 0.6f)),
            ),
        )
        val m = mapper(setup)
        m.onAxes(AxisState(leftX = 0.2f, leftY = 0.1f))
        assertTrue(touches.isEmpty())
    }

    @Test
    fun triggerActsAsDigitalWithHysteresis() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            axes = mapOf(AxisSource.R2 to AxisSettings(deadzone = 0f)),
            bindings = listOf(TouchBinding("r", BindingSource.Axis(AxisSource.R2), TouchTarget(TargetType.TAP, 0.9f, 0.9f))),
        )
        val m = mapper(setup)
        m.onAxes(AxisState(r2 = 0.4f))
        assertTrue(touches.isEmpty())
        m.onAxes(AxisState(r2 = 0.6f))
        assertEquals(listOf(TouchAction.DOWN), actions())
        scheduler.advanceBy(100)
        m.onAxes(AxisState(r2 = 0.4f)) // ainda acima do limiar de soltura
        assertEquals(1, touches.size)
        m.onAxes(AxisState(r2 = 0.2f))
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
    }

    @Test
    fun cameraDragMovesAndRecentres() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            axes = mapOf(AxisSource.RIGHT_STICK to AxisSettings(deadzone = 0f)),
            bindings = listOf(
                TouchBinding("c", BindingSource.Axis(AxisSource.RIGHT_STICK),
                    TouchTarget(TargetType.CAMERA_DRAG, 0.5f, 0.5f, radius = 0.1f, speed = 1f)),
            ),
        )
        val m = mapper(setup)
        m.onAxes(AxisState(rightX = 1f))
        assertEquals(listOf(TouchAction.DOWN), actions())
        scheduler.advanceBy(16)
        // 1 lado menor (500 px) por segundo · 16 ms = 8 px.
        assertEquals(508f, touches.last().pointers.single().x, 0.01f)
        // Raio de 50 px: passa dele em ~7 quadros e o dedo volta à âncora.
        scheduler.advanceBy(16 * 7)
        assertTrue(actions().contains(TouchAction.UP))
        val afterUp = touches.indexOfLast { it.action == TouchAction.UP }
        assertEquals(TouchAction.DOWN, touches[afterUp + 1].action)
        assertEquals(500f, touches[afterUp + 1].pointers.single().x, 0.01f)
        m.onAxes(AxisState())
        assertEquals(TouchAction.UP, touches.last().action)
        scheduler.advanceBy(100)
        assertEquals(0, scheduler.pending)
    }

    @Test
    fun bothModeSendsTouchAndKey() {
        val setup = ControlSetup(
            mode = ControlMode.BOTH,
            remap = mapOf(A to B),
            bindings = listOf(TouchBinding("b1", BindingSource.Key(A), TouchTarget(TargetType.TAP, 0.5f, 0.5f))),
        )
        val m = mapper(setup)
        assertTrue(m.onButton(A, true))
        assertEquals(listOf(TouchAction.DOWN), actions())
        assertEquals(listOf(Triple(B, true, 0)), keys)
        scheduler.advanceBy(50)
        assertTrue(m.onButton(A, false))
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
        assertEquals(Triple(B, false, 0), keys.last())
    }

    @Test
    fun hatDrivesDpadKeyBindings() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(
                TouchBinding("u", BindingSource.Key(GamepadCodes.DPAD_UP), TouchTarget(TargetType.TAP, 0.5f, 0.1f)),
            ),
        )
        val m = mapper(setup)
        assertTrue(m.onAxes(AxisState(hatY = -1f)))
        assertEquals(listOf(TouchAction.DOWN), actions())
        scheduler.advanceBy(50)
        m.onAxes(AxisState())
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
    }

    @Test
    fun overlayEmitsKeysDpadAndBindings() {
        val setup = ControlSetup(
            bindings = listOf(TouchBinding("b1", BindingSource.Key(A), TouchTarget(TargetType.TAP, 0.5f, 0.5f))),
        )
        val m = mapper(setup)
        val btn = OverlayElement("o1", OverlayKind.BUTTON, 0.5f, 0.5f, emit = OverlayEmit.Key(GamepadCodes.BUTTON_X))
        m.overlayButton(btn, true)
        m.overlayButton(btn, false)
        assertEquals(listOf(Triple(GamepadCodes.BUTTON_X, true, 0), Triple(GamepadCodes.BUTTON_X, false, 0)), keys)
        keys.clear()

        val pad = OverlayElement("o2", OverlayKind.STICK, 0.5f, 0.5f, emit = OverlayEmit.Dpad)
        m.overlayStick(pad, Vec2(1f, -1f))
        assertEquals(setOf(GamepadCodes.DPAD_RIGHT, GamepadCodes.DPAD_UP), keys.filter { it.second }.map { it.first }.toSet())
        m.overlayButton(pad, false)
        assertEquals(2, keys.count { !it.second })
        keys.clear()

        // Botão do overlay ligado a um vínculo funciona mesmo em PASSTHROUGH.
        val tap = OverlayElement("o3", OverlayKind.BUTTON, 0.5f, 0.5f, emit = OverlayEmit.Binding("b1"))
        m.overlayButton(tap, true)
        assertEquals(listOf(TouchAction.DOWN), actions())
        m.releaseAll()
        assertEquals(listOf(TouchAction.DOWN, TouchAction.UP), actions())
    }

    @Test
    fun releaseAllCancelsTimersAndPointers() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            bindings = listOf(
                TouchBinding("s", BindingSource.Key(A), TouchTarget(TargetType.SWIPE, 0f, 0f, x2 = 1f, y2 = 1f, durationMs = 1000)),
                TouchBinding("t", BindingSource.Key(B), TouchTarget(TargetType.TOGGLE, 0.5f, 0.5f)),
            ),
        )
        val m = mapper(setup)
        m.onButton(A, true)
        m.onButton(B, true)
        m.releaseAll()
        assertFalse(m.syntheticPointersActive())
        val count = touches.size
        scheduler.advanceBy(2000)
        assertEquals(count, touches.size)
        assertEquals(TouchAction.UP, touches.last().action)
    }

    @Test
    fun chordFiresAfterHoldAndNotIfReleasedEarly() {
        var fired = 0
        val chord = ChordDetector(scheduler) { fired++ }
        chord.onKey(GamepadCodes.BUTTON_SELECT, true)
        chord.onKey(GamepadCodes.BUTTON_START, true)
        scheduler.advanceBy(500)
        chord.onKey(GamepadCodes.BUTTON_START, false)
        scheduler.advanceBy(1000)
        assertEquals(0, fired)
        chord.onKey(GamepadCodes.BUTTON_START, true)
        scheduler.advanceBy(999)
        assertEquals(0, fired)
        scheduler.advanceBy(1)
        assertEquals(1, fired)
    }

    @Test
    fun cameraDragWithoutRecenterClampsAtRadiusWithoutLifting() {
        val setup = ControlSetup(
            mode = ControlMode.TOUCH_MAPPING,
            axes = mapOf(AxisSource.RIGHT_STICK to AxisSettings(deadzone = 0f)),
            bindings = listOf(
                TouchBinding(
                    "c",
                    BindingSource.Axis(AxisSource.RIGHT_STICK),
                    TouchTarget(TargetType.CAMERA_DRAG, 0.5f, 0.5f, radius = 0.1f, speed = 1f, recenter = false),
                ),
            ),
        )
        val m = mapper(setup)
        m.onAxes(AxisState(rightX = 1f))
        assertEquals(listOf(TouchAction.DOWN), actions())
        repeat(12) { scheduler.advanceBy(16) }
        // Exceeded 50 px radius without lifting finger (still only initial DOWN, followed by MOVEs).
        assertFalse(actions().contains(TouchAction.UP))
        assertEquals(550f, touches.last().pointers.single().x, 0.05f)

        m.onAxes(AxisState())
        assertEquals(TouchAction.UP, touches.last().action)
    }

    @Test
    fun cameraDragAppliesAsymmetricSensitivityAndFpsPresetWorksLive() {
        val fpsSetup = ProfileEdits.fpsDualStickSetup()
        val m = mapper(fpsSetup)

        val camBinding = fpsSetup.bindings.first { it.target.type == TargetType.CAMERA_DRAG }
        assertEquals(BindingSource.Axis(AxisSource.RIGHT_STICK), camBinding.source)
        val rightCfg = fpsSetup.axis(AxisSource.RIGHT_STICK)
        assertTrue(rightCfg.sensitivityX > rightCfg.sensitivityY)

        // Move both sticks simultaneously -> emits left VIRTUAL_STICK and right CAMERA_DRAG
        assertTrue(m.onAxes(AxisState(leftX = 0.8f, rightX = 1f, rightY = 1f)))
        scheduler.advanceBy(16)
        assertTrue(touches.any { it.action == TouchAction.MOVE })
        val camMoves = touches.filter { it.action == TouchAction.MOVE && it.pointers.any { p -> p.x > 600f } }
        assertTrue(camMoves.isNotEmpty())
        val anchor = Vec2(0.68f * 1000f, 0.48f * 500f)
        val moved = camMoves.last().pointers.last()
        val dx = kotlin.math.abs(moved.x - anchor.x)
        val dy = kotlin.math.abs(moved.y - anchor.y)
        assertEquals(rightCfg.sensitivityX / rightCfg.sensitivityY, dx / dy, 0.05f)
    }
}
