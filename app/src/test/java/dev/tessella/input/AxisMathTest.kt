// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AxisMathTest {
    private val eps = 1e-4f

    @Test
    fun scaledDeadzoneRemovesJumpAndKeepsSign() {
        assertEquals(0f, AxisMath.deadzone(0.1f, 0.2f), eps)
        assertEquals(0f, AxisMath.deadzone(-0.2f, 0.2f), eps)
        assertEquals(0.5f, AxisMath.deadzone(0.6f, 0.2f), eps)
        assertEquals(-0.5f, AxisMath.deadzone(-0.6f, 0.2f), eps)
        assertEquals(1f, AxisMath.deadzone(1f, 0.2f), eps)
        // Acima de 1 é saturado; zona morta fora do intervalo é limitada a 0.5.
        assertEquals(1f, AxisMath.deadzone(1.7f, 0.2f), eps)
        assertEquals(0f, AxisMath.deadzone(0.49f, 0.9f), eps)
        assertEquals(0.3f, AxisMath.deadzone(0.3f, 0f), eps)
    }

    @Test
    fun radialDeadzoneKeepsDirectionAndClampsToUnitCircle() {
        assertEquals(Vec2.ZERO, AxisMath.radialDeadzone(Vec2(0.1f, 0.1f), 0.2f))
        val diag = AxisMath.radialDeadzone(Vec2(1f, 1f), 0.2f)
        assertEquals(1f, diag.length, eps)
        assertEquals(diag.x, diag.y, eps)
        val half = AxisMath.radialDeadzone(Vec2(0f, -0.6f), 0.2f)
        assertEquals(0f, half.x, eps)
        assertEquals(-0.5f, half.y, eps)
        assertEquals(Vec2.ZERO, AxisMath.radialDeadzone(Vec2(Float.NaN, 0f), 0.1f))
    }

    @Test
    fun curvesFollowExponent() {
        assertEquals(0.5f, AxisMath.curve(0.5f, 1f), eps)
        assertEquals(0.25f, AxisMath.curve(0.5f, 2f), eps)
        assertEquals(0.125f, AxisMath.curve(0.5f, 3f), eps)
        assertEquals(-0.25f, AxisMath.curve(-0.5f, 2f), eps)
        assertEquals(1f, AxisMath.curve(1f, 3f), eps)
        assertEquals(0f, AxisMath.curve(0f, 0.5f), eps)
        // Expoente custom abaixo de 1 deixa o centro mais sensível.
        assertTrue(AxisMath.curve(0.25f, 0.5f) > 0.25f)
    }

    @Test
    fun effectiveExponentPerCurveType() {
        assertEquals(1f, AxisSettings(curve = CurveType.LINEAR, exponent = 4f).effectiveExponent, eps)
        assertEquals(2f, AxisSettings(curve = CurveType.QUADRATIC).effectiveExponent, eps)
        assertEquals(3f, AxisSettings(curve = CurveType.CUBIC).effectiveExponent, eps)
        assertEquals(1.7f, AxisSettings(curve = CurveType.CUSTOM, exponent = 1.7f).effectiveExponent, eps)
        assertEquals(AxisSettings.EXPONENT_MAX, AxisSettings(curve = CurveType.CUSTOM, exponent = 99f).effectiveExponent, eps)
    }

    @Test
    fun processStickAppliesWholePipeline() {
        val s = AxisSettings(deadzone = 0.2f, curve = CurveType.QUADRATIC, invertY = true)
        val v = AxisMath.processStick(Vec2(0.6f, 0f), s)
        assertEquals(0.25f, v.x, eps) // (0.6-0.2)/0.8 = 0.5 → 0.5² = 0.25
        assertEquals(0f, v.y, eps)
        val up = AxisMath.processStick(Vec2(0f, -1f), s)
        assertEquals(1f, up.y, eps) // invertido
        val fast = AxisMath.processStick(Vec2(0.6f, 0f), AxisSettings(deadzone = 0.2f, sensitivity = 3f))
        assertEquals(1f, fast.x, eps) // sensibilidade satura em 1
        val inv = AxisMath.processStick(Vec2(0.6f, 0f), AxisSettings(deadzone = 0.2f, invertX = true))
        assertEquals(-0.5f, inv.x, eps)
        assertEquals(Vec2.ZERO, AxisMath.processStick(Vec2(0.05f, 0.05f), AxisSettings()))
    }

    @Test
    fun processTriggerIsZeroToOne() {
        val s = AxisSettings(deadzone = 0.1f)
        assertEquals(0f, AxisMath.processTrigger(0.05f, s), eps)
        assertEquals(1f, AxisMath.processTrigger(1f, s), eps)
        assertEquals(0f, AxisMath.processTrigger(-1f, s), eps)
        assertEquals(0.5f, AxisMath.processTrigger(0.55f, s), eps)
    }

    @Test
    fun responseSamplesStartAtZeroAndAreMonotonic() {
        val samples = AxisMath.responseSamples(AxisSettings(deadzone = 0.2f, curve = CurveType.CUBIC), 32)
        assertEquals(33, samples.size)
        assertEquals(0f, samples.first().y, eps)
        assertEquals(1f, samples.last().y, eps)
        for (i in 1 until samples.size) assertTrue(samples[i].y >= samples[i - 1].y)
    }

    @Test
    fun sanitizeClampsAxisSettings() {
        val s = AxisSettings(deadzone = 0.9f, exponent = Float.NaN, sensitivity = -2f).sanitized()
        assertEquals(0.5f, s.deadzone, eps)
        assertEquals(1.5f, s.exponent, eps)
        assertEquals(AxisSettings.SENSITIVITY_MIN, s.sensitivity, eps)
    }

    @Test
    fun virtualStickPositionUsesShorterSideForRadius() {
        val t = TouchTarget(TargetType.VIRTUAL_STICK, x = 0.2f, y = 0.7f, radius = 0.1f)
        // 1280x720: raio = 72 px; centro = (256, 504).
        val center = AxisMath.stickPointer(t, Vec2.ZERO, 1280, 720)
        assertEquals(256f, center.x, eps)
        assertEquals(504f, center.y, eps)
        val right = AxisMath.stickPointer(t, Vec2(1f, 0f), 1280, 720)
        assertEquals(328f, right.x, eps)
        val upLeft = AxisMath.stickPointer(t, Vec2(-0.5f, -0.5f), 1280, 720)
        assertEquals(220f, upLeft.x, eps)
        assertEquals(468f, upLeft.y, eps)
        // Deflexão acima do círculo unitário é normalizada.
        val diag = AxisMath.stickPointer(t, Vec2(1f, 1f), 1280, 720)
        assertEquals(72f, Vec2(diag.x - 256f, diag.y - 504f).length, 1e-3f)
        // Em retrato o lado menor é a largura.
        val portrait = AxisMath.stickPointer(t, Vec2(0f, 1f), 720, 1280)
        assertEquals(0.7f * 1280 + 72f, portrait.y, eps)
    }

    @Test
    fun cameraStepMovesBySpeedAndFlagsRecentre() {
        val t = TouchTarget(TargetType.CAMERA_DRAG, 0.5f, 0.5f, radius = 0.1f, speed = 1f)
        val anchor = Vec2(500f, 500f)
        // 1000x1000, velocidade 1 lado/s, 16 ms, deflexão total → 16 px.
        val (p, out) = AxisMath.cameraStep(anchor, anchor, Vec2(1f, 0f), t, 16, 1000, 1000)
        assertEquals(516f, p.x, eps)
        assertFalse(out)
        val (_, beyond) = AxisMath.cameraStep(Vec2(595f, 500f), anchor, Vec2(1f, 0f), t, 16, 1000, 1000)
        assertTrue(beyond) // 611 > raio de 100 px
    }

    @Test
    fun asymmetricSensitivityAndNonlinearCameraCurve() {
        val camSettings = AxisSettings(
            deadzone = 0.1f,
            curve = CurveType.CUSTOM,
            exponent = 2f,
            sensitivity = 1f,
            sensitivityX = 2f,
            sensitivityY = 0.5f,
        )
        // Small deflection: (0.55 - 0.1)/0.9 = 0.5 -> 0.5^2 = 0.25; X gets *2, Y gets *0.5.
        val smallX = AxisMath.processCameraStick(Vec2(0.55f, 0f), camSettings)
        val smallY = AxisMath.processCameraStick(Vec2(0f, 0.55f), camSettings)
        assertEquals(0.50f, smallX.x, eps)
        assertEquals(0.125f, smallY.y, eps)

        // Full deflection preserves asymmetric gain ratio in CAMERA_DRAG (>1f allowed).
        val fullX = AxisMath.processCameraStick(Vec2(1f, 0f), camSettings)
        val fullY = AxisMath.processCameraStick(Vec2(0f, 1f), camSettings)
        assertEquals(2.0f, fullX.x, eps)
        assertEquals(0.5f, fullY.y, eps)

        // VIRTUAL_STICK keeps asymmetric ratio when within unit circle and clamps diagonal length to 1.
        val stickDiag = AxisMath.processStick(Vec2(1f, 1f), camSettings)
        assertEquals(1f, stickDiag.length, eps)
    }

    @Test
    fun cameraStepCapsHitchDtAndClampsWithoutRecenter() {
        val t = TouchTarget(TargetType.CAMERA_DRAG, 0.5f, 0.5f, radius = 0.2f, speed = 1f, recenter = false)
        val anchor = Vec2(500f, 500f)
        // 500 ms spike must be capped to MAX_CAMERA_DT_MS (64 ms): 1000 * 0.064 = 64 px max jump.
        val (hitchNext, outside) = AxisMath.cameraStep(anchor, anchor, Vec2(1f, 0f), t, 500L, 1000, 1000)
        assertEquals(500f + AxisMath.MAX_CAMERA_DT_MS.toFloat(), hitchNext.x, eps)
        assertFalse(outside)

        val clamped = AxisMath.clampCameraPoint(Vec2(900f, 500f), anchor, t, 1000, 1000)
        assertEquals(700f, clamped.x, eps) // 500 + 0.2 * 1000
        assertEquals(500f, clamped.y, eps)
    }
}
