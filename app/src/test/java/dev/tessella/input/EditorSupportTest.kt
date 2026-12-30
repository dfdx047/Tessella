// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import dev.tessella.input.ProfileEdits.newBinding
import dev.tessella.input.ProfileEdits.newElement
import dev.tessella.input.ProfileEdits.withAxis
import dev.tessella.input.ProfileEdits.withElement
import dev.tessella.input.ProfileEdits.withRemap
import dev.tessella.input.ProfileEdits.withoutBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Peças puras usadas pelo editor e pela fachada: encaixe, edições e navegação por analógico. */
class EditorSupportTest {

    @Test
    fun guestFitMatchesLetterboxOfGuestFrame() {
        // Jogo 800x480 numa tela 1920x1080: fator 2.25, barras laterais de 60 px.
        val fit = GuestFit(1920f, 1080f, 800, 480)
        assertEquals(2.25f, fit.factor, 1e-4f)
        assertEquals(60f, fit.left, 1e-3f)
        assertEquals(0f, fit.top, 1e-3f)
        val g = fit.toGuest(60f + 2.25f * 400f, 2.25f * 240f)
        assertEquals(400f, g.x, 1e-3f)
        assertEquals(240f, g.y, 1e-3f)
        assertFalse(fit.containsHost(30f, 500f)) // na barra
        assertTrue(fit.containsHost(960f, 540f))
        // Retrato: barras em cima e embaixo.
        val p = GuestFit(1080f, 1920f, 800, 480)
        assertEquals(0f, p.left, 1e-3f)
        assertTrue(p.top > 0f)
    }

    @Test
    fun editsCreateUniqueIdsAndSanitize() {
        var s = ControlSetup()
        val (s1, b1) = s.newBinding(BindingSource.Key(GamepadCodes.BUTTON_A), TouchTarget(TargetType.TAP, 2f, -1f))
        val (s2, b2) = s1.newBinding(BindingSource.Key(GamepadCodes.BUTTON_B), TouchTarget(TargetType.TAP, 0.5f, 0.5f))
        assertEquals("b1", b1.id)
        assertEquals("b2", b2.id)
        assertEquals(1f, b1.target.x, 0f)
        assertEquals(0f, b1.target.y, 0f)
        s = s2.withoutBinding("b1")
        val (s3, b3) = s.newBinding(BindingSource.Key(GamepadCodes.BUTTON_X), TouchTarget(TargetType.TAP, 0.5f, 0.5f))
        assertEquals("b1", b3.id) // id livre é reaproveitado
        val (s4, e) = s3.newElement(OverlayKind.BUTTON, 0.5f, 0.5f, "A", OverlayEmit.Key(GamepadCodes.BUTTON_A))
        val s5 = s4.withElement(e.copy(opacity = 3f, scale = 0f))
        val e2 = s5.overlay.elements.single()
        assertEquals(1f, e2.opacity, 0f)
        assertEquals(OverlayElement.SCALE_MIN, e2.scale, 0f)
        // Remapear para a própria tecla (ou null) remove.
        val r = s5.withRemap(96, 97).withRemap(99, 99)
        assertEquals(mapOf(96 to 97), r.remap)
        assertEquals(emptyMap<Int, Int>(), r.withRemap(96, null).remap)
        val a = r.withAxis(AxisSource.L2, AxisSettings(deadzone = 2f))
        assertEquals(AxisSettings.DEADZONE_MAX, a.axis(AxisSource.L2).deadzone, 0f)
    }

    @Test
    fun editorStateNudgesAndBacksOut() {
        val setup = ControlSetup(
            bindings = listOf(TouchBinding("b1", BindingSource.Key(GamepadCodes.BUTTON_A),
                TouchTarget(TargetType.SWIPE, 0.5f, 0.5f, x2 = 0.5f, y2 = 0.2f))),
        )
        val st = EditorState(ControlProfile(setup))
        st.selection = EditorSelection.Binding("b1")
        st.grab = GrabPart.POSITION
        st.nudge(0.1f, 0f)
        assertEquals(0.6f, st.selectedBinding()!!.target.x, 1e-5f)
        st.grab = GrabPart.END_POINT
        st.nudge(0f, -0.5f) // limitado a 0
        assertEquals(0f, st.selectedBinding()!!.target.y2, 0f)
        assertTrue(st.dirty)
        assertTrue(st.back()) // sai do modo mover
        assertTrue(st.back()) // tira a seleção
        assertFalse(st.back()) // nada mais: o editor fecha
    }

    @Test
    fun stickNavigatorEmitsDpadWithRepeatAndRelease() {
        val sch = ManualScheduler()
        val out = mutableListOf<Triple<Int, Boolean, Int>>()
        val nav = StickNavigator(sch) { code, down, repeat -> out += Triple(code, down, repeat) }
        nav.update(Vec2(0.9f, 0.1f))
        assertEquals(listOf(Triple(GamepadCodes.DPAD_RIGHT, true, 0)), out)
        sch.advanceBy(380 + 110)
        assertEquals(Triple(GamepadCodes.DPAD_RIGHT, true, 2), out.last())
        nav.update(Vec2(0.5f, 0f)) // histerese: ainda segura
        assertEquals(3, out.size)
        nav.update(Vec2(0f, -0.8f)) // troca de direção solta a anterior
        assertEquals(Triple(GamepadCodes.DPAD_RIGHT, false, 0), out[3])
        assertEquals(Triple(GamepadCodes.DPAD_UP, true, 0), out[4])
        nav.update(Vec2.ZERO)
        assertEquals(Triple(GamepadCodes.DPAD_UP, false, 0), out.last())
        sch.advanceBy(2000)
        assertEquals(6, out.size)
    }
}
