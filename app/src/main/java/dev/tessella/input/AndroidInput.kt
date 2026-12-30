// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import android.os.Handler
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/*
 * Adaptador fino entre os tipos Android e o núcleo puro. Tudo aqui roda na
 * thread principal.
 */

/** Agendador real: Handler da thread principal, relógio uptimeMillis (o mesmo dos eventos). */
internal class HandlerScheduler(private val handler: Handler) : TaskScheduler {
    override fun now(): Long = SystemClock.uptimeMillis()

    override fun schedule(delayMs: Long, task: () -> Unit): Cancellable {
        val r = Runnable { task() }
        handler.postDelayed(r, delayMs.coerceAtLeast(0))
        return Cancellable { handler.removeCallbacks(r) }
    }
}

/**
 * Converte um [SyntheticTouch] num MotionEvent de touchscreen (ferramenta dedo,
 * coordenadas em pixels do jogo). Quem recebe deve dar recycle().
 */
internal fun SyntheticTouch.toMotionEvent(deviceId: Int = 0): MotionEvent {
    val count = pointers.size
    val props = Array(count) { i ->
        MotionEvent.PointerProperties().apply {
            id = pointers[i].id
            toolType = MotionEvent.TOOL_TYPE_FINGER
        }
    }
    val coords = Array(count) { i ->
        MotionEvent.PointerCoords().apply {
            x = pointers[i].x
            y = pointers[i].y
            pressure = 1f
            size = 0.05f
            touchMajor = 8f
            touchMinor = 8f
        }
    }
    val actionCode = when (action) {
        TouchAction.POINTER_DOWN, TouchAction.POINTER_UP ->
            action.androidAction or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        else -> action.androidAction
    }
    return MotionEvent.obtain(
        downTime, eventTime, actionCode, count, props, coords,
        0, 0, 1f, 1f, deviceId, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
    )
}

/** Leitura dos eixos de um evento de joystick (amostra atual, sem histórico). */
internal fun MotionEvent.toAxisState(): AxisState {
    val device = device
    // Controles com analógico direito em RX/RY em vez de Z/RZ.
    val useRx = device != null && device.getMotionRange(MotionEvent.AXIS_Z, source) == null &&
        device.getMotionRange(MotionEvent.AXIS_RX, source) != null
    fun axis(a: Int): Float = getAxisValue(a)
    fun centered(a: Int): Float {
        val v = axis(a)
        val flat = device?.getMotionRange(a, source)?.flat ?: 0f
        return if (abs(v) <= flat) 0f else v
    }
    return AxisState(
        leftX = centered(MotionEvent.AXIS_X),
        leftY = centered(MotionEvent.AXIS_Y),
        rightX = centered(if (useRx) MotionEvent.AXIS_RX else MotionEvent.AXIS_Z),
        rightY = centered(if (useRx) MotionEvent.AXIS_RY else MotionEvent.AXIS_RZ),
        l2 = maxOf(axis(MotionEvent.AXIS_LTRIGGER), axis(MotionEvent.AXIS_BRAKE)).coerceIn(0f, 1f),
        r2 = maxOf(axis(MotionEvent.AXIS_RTRIGGER), axis(MotionEvent.AXIS_GAS)).coerceIn(0f, 1f),
        hatX = axis(MotionEvent.AXIS_HAT_X),
        hatY = axis(MotionEvent.AXIS_HAT_Y),
    )
}

internal fun MotionEvent.isJoystickMove(): Boolean =
    actionMasked == MotionEvent.ACTION_MOVE &&
        (isFromSource(InputDevice.SOURCE_JOYSTICK) || isFromSource(InputDevice.SOURCE_GAMEPAD))

internal fun KeyEvent.isFromController(): Boolean =
    KeyEvent.isGamepadButton(keyCode) ||
        isFromSource(InputDevice.SOURCE_GAMEPAD) || isFromSource(InputDevice.SOURCE_JOYSTICK) ||
        (isFromSource(InputDevice.SOURCE_DPAD) && GamepadCodes.isDpad(keyCode))

internal fun keyEventOf(
    downTime: Long,
    code: Int,
    down: Boolean,
    repeat: Int,
    deviceId: Int,
    source: Int,
): KeyEvent = KeyEvent(
    downTime, SystemClock.uptimeMillis(),
    if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
    code, repeat, 0, deviceId, 0, 0, source,
)
