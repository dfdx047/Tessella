// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import dev.tessella.runtime.R

/** Nomes curtos de teclas e fontes para a interface. */
internal object KeyLabels {

    fun key(context: Context, code: Int): String = when (code) {
        GamepadCodes.BUTTON_A -> "A"
        GamepadCodes.BUTTON_B -> "B"
        GamepadCodes.BUTTON_C -> "C"
        GamepadCodes.BUTTON_X -> "X"
        GamepadCodes.BUTTON_Y -> "Y"
        GamepadCodes.BUTTON_Z -> "Z"
        GamepadCodes.BUTTON_L1 -> "L1"
        GamepadCodes.BUTTON_R1 -> "R1"
        GamepadCodes.BUTTON_L2 -> "L2"
        GamepadCodes.BUTTON_R2 -> "R2"
        GamepadCodes.BUTTON_THUMBL -> "L3"
        GamepadCodes.BUTTON_THUMBR -> "R3"
        GamepadCodes.BUTTON_START -> context.getString(R.string.controls_key_start)
        GamepadCodes.BUTTON_SELECT -> context.getString(R.string.controls_key_select)
        GamepadCodes.BUTTON_MODE -> context.getString(R.string.controls_key_mode)
        GamepadCodes.DPAD_UP -> context.getString(R.string.controls_key_dpad_up)
        GamepadCodes.DPAD_DOWN -> context.getString(R.string.controls_key_dpad_down)
        GamepadCodes.DPAD_LEFT -> context.getString(R.string.controls_key_dpad_left)
        GamepadCodes.DPAD_RIGHT -> context.getString(R.string.controls_key_dpad_right)
        GamepadCodes.DPAD_CENTER -> context.getString(R.string.controls_key_dpad_center)
        GamepadCodes.BACK -> context.getString(R.string.controls_key_back)
        else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ')
    }

    fun axis(context: Context, src: AxisSource): String = context.getString(
        when (src) {
            AxisSource.LEFT_STICK -> R.string.controls_axis_left_stick
            AxisSource.RIGHT_STICK -> R.string.controls_axis_right_stick
            AxisSource.DPAD -> R.string.controls_axis_dpad
            AxisSource.L2 -> R.string.controls_axis_l2
            AxisSource.R2 -> R.string.controls_axis_r2
        },
    )

    fun source(context: Context, src: BindingSource?): String = when (src) {
        null -> context.getString(R.string.controls_unbound)
        is BindingSource.Key -> key(context, src.keyCode)
        is BindingSource.Axis -> axis(context, src.axis)
    }

    fun target(type: TargetType): Int = when (type) {
        TargetType.TAP -> R.string.controls_target_tap
        TargetType.HOLD -> R.string.controls_target_hold
        TargetType.SWIPE -> R.string.controls_target_swipe
        TargetType.VIRTUAL_STICK -> R.string.controls_target_stick
        TargetType.CAMERA_DRAG -> R.string.controls_target_camera
        TargetType.TOGGLE -> R.string.controls_target_toggle
    }

    fun mode(mode: ControlMode): Int = when (mode) {
        ControlMode.PASSTHROUGH -> R.string.controls_mode_passthrough
        ControlMode.TOUCH_MAPPING -> R.string.controls_mode_touch
        ControlMode.BOTH -> R.string.controls_mode_both
    }

    fun modeHint(mode: ControlMode): Int = when (mode) {
        ControlMode.PASSTHROUGH -> R.string.controls_mode_passthrough_hint
        ControlMode.TOUCH_MAPPING -> R.string.controls_mode_touch_hint
        ControlMode.BOTH -> R.string.controls_mode_both_hint
    }

    fun curve(type: CurveType): Int = when (type) {
        CurveType.LINEAR -> R.string.controls_curve_linear
        CurveType.QUADRATIC -> R.string.controls_curve_quadratic
        CurveType.CUBIC -> R.string.controls_curve_cubic
        CurveType.CUSTOM -> R.string.controls_curve_custom
    }
}

@Composable
internal fun keyLabel(code: Int): String = KeyLabels.key(LocalContext.current, code)

@Composable
internal fun sourceLabel(src: BindingSource?): String = KeyLabels.source(LocalContext.current, src)

@Composable
internal fun axisLabel(src: AxisSource): String = KeyLabels.axis(LocalContext.current, src)
