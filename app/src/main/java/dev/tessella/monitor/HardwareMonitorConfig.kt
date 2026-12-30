// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.monitor

import android.content.Context
import android.content.SharedPreferences

enum class MonitorOrientation(val key: String) {
    HORIZONTAL("horizontal"),
    VERTICAL("vertical"),
    ;

    companion object {
        fun of(key: String?): MonitorOrientation? = entries.firstOrNull { it.key == key }
    }
}

data class HardwareMonitorConfig(
    val enabled: Boolean = false,
    val orientation: MonitorOrientation = MonitorOrientation.HORIZONTAL,
    val xFrac: Float = DEFAULT_FRAC,
    val yFrac: Float = DEFAULT_FRAC,
    val showFps: Boolean = true,
    val showFrametime: Boolean = true,
    val showCpu: Boolean = true,
    val showGpu: Boolean = true,
    val showBattery: Boolean = true,
    val showThermal: Boolean = true,
) {
    companion object {
        const val DEFAULT_FRAC = 0.02f
        const val DEFAULT_X_FRAC = DEFAULT_FRAC
        const val DEFAULT_Y_FRAC = DEFAULT_FRAC
    }
}

/** Clamps normalized overlay coordinates to `[0f, 1f]`, guarding non-finite values. */
fun clampMonitorFractions(xFrac: Float, yFrac: Float): Pair<Float, Float> {
    val cx = if (xFrac.isFinite()) xFrac.coerceIn(0f, 1f) else HardwareMonitorConfig.DEFAULT_FRAC
    val cy = if (yFrac.isFinite()) yFrac.coerceIn(0f, 1f) else HardwareMonitorConfig.DEFAULT_FRAC
    return cx to cy
}

/**
 * Global defaults and per-package overrides for the draggable hardware monitor.
 * Uses synchronous [SharedPreferences.Editor.commit] so `:guest` sees changes immediately.
 */
object HardwareMonitorSettings {
    private const val PREFS = "tessella.hw_monitor"
    private const val GLOBAL_PREFIX = "monitor.global."
    private const val PKG_PREFIX = "monitor.pkg."

    fun global(context: Context): HardwareMonitorConfig = global(prefs(context))

    internal fun global(prefs: SharedPreferences): HardwareMonitorConfig =
        readWithPrefix(prefs, GLOBAL_PREFIX, HardwareMonitorConfig())

    fun setGlobal(context: Context, config: HardwareMonitorConfig) {
        setGlobal(prefs(context), config)
    }

    internal fun setGlobal(prefs: SharedPreferences, config: HardwareMonitorConfig) {
        prefs.edit().apply { writeWithPrefix(this, GLOBAL_PREFIX, config) }.commit()
    }

    fun setGlobalEnabled(context: Context, enabled: Boolean) {
        setGlobalEnabled(prefs(context), enabled)
    }

    internal fun setGlobalEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean("${GLOBAL_PREFIX}enabled", enabled).commit()
    }

    fun setGlobalOrientation(context: Context, orientation: MonitorOrientation) {
        setGlobalOrientation(prefs(context), orientation)
    }

    internal fun setGlobalOrientation(prefs: SharedPreferences, orientation: MonitorOrientation) {
        prefs.edit().putString("${GLOBAL_PREFIX}orientation", orientation.key).commit()
    }

    fun setGlobalPosition(context: Context, xFrac: Float, yFrac: Float) {
        savePosition(context, null, xFrac, yFrac)
    }

    fun resetGlobalPosition(context: Context) {
        resetPosition(context, null)
    }

    fun enabledOverride(context: Context, packageName: String): Boolean? =
        enabledOverride(prefs(context), packageName)

    internal fun enabledOverride(prefs: SharedPreferences, packageName: String): Boolean? {
        val key = "${PKG_PREFIX}${packageName}.enabled"
        return if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    }

    fun setOverrideEnabled(context: Context, packageName: String, enabled: Boolean?) {
        setOverrideEnabled(prefs(context), packageName, enabled)
    }

    internal fun setOverrideEnabled(prefs: SharedPreferences, packageName: String, enabled: Boolean?) {
        val key = "${PKG_PREFIX}${packageName}.enabled"
        prefs.edit().apply {
            if (enabled == null) remove(key) else putBoolean(key, enabled)
        }.commit()
    }

    fun orientationOverride(context: Context, packageName: String): MonitorOrientation? =
        orientationOverride(prefs(context), packageName)

    internal fun orientationOverride(prefs: SharedPreferences, packageName: String): MonitorOrientation? =
        MonitorOrientation.of(prefs.getString("${PKG_PREFIX}${packageName}.orientation", null))

    fun setOverrideOrientation(context: Context, packageName: String, orientation: MonitorOrientation?) {
        setOverrideOrientation(prefs(context), packageName, orientation)
    }

    internal fun setOverrideOrientation(
        prefs: SharedPreferences,
        packageName: String,
        orientation: MonitorOrientation?,
    ) {
        val key = "${PKG_PREFIX}${packageName}.orientation"
        prefs.edit().apply {
            if (orientation == null) remove(key) else putString(key, orientation.key)
        }.commit()
    }

    fun override(context: Context, packageName: String): HardwareMonitorConfig? =
        override(prefs(context), packageName)

    internal fun override(prefs: SharedPreferences, packageName: String): HardwareMonitorConfig? {
        val prefix = "$PKG_PREFIX$packageName."
        val hasAny = prefs.getBoolean("${prefix}set", false) ||
            prefs.contains("${prefix}enabled") ||
            prefs.contains("${prefix}orientation") ||
            prefs.contains("${prefix}x") ||
            prefs.contains("${prefix}y")
        if (!hasAny) return null
        return readWithPrefix(prefs, prefix, global(prefs))
    }

    fun setOverride(context: Context, packageName: String, config: HardwareMonitorConfig?) {
        setOverride(prefs(context), packageName, config)
    }

    internal fun setOverride(
        prefs: SharedPreferences,
        packageName: String,
        config: HardwareMonitorConfig?,
    ) {
        val prefix = "$PKG_PREFIX$packageName."
        prefs.edit().apply {
            if (config == null) {
                remove("${prefix}set")
                removeWithPrefix(this, prefix)
            } else {
                putBoolean("${prefix}set", true)
                writeWithPrefix(this, prefix, config)
            }
        }.commit()
    }

    fun effective(context: Context, packageName: String?): HardwareMonitorConfig =
        effective(prefs(context), packageName)

    internal fun effective(prefs: SharedPreferences, packageName: String?): HardwareMonitorConfig {
        val base = global(prefs)
        if (packageName.isNullOrBlank()) return base
        val prefix = "$PKG_PREFIX$packageName."
        val hasMetricFlags = prefs.getBoolean("${prefix}set", false)
        val rawX = if (prefs.contains("${prefix}x")) prefs.getFloat("${prefix}x", base.xFrac) else base.xFrac
        val rawY = if (prefs.contains("${prefix}y")) prefs.getFloat("${prefix}y", base.yFrac) else base.yFrac
        val (cx, cy) = clampMonitorFractions(rawX, rawY)
        return base.copy(
            enabled = enabledOverride(prefs, packageName) ?: base.enabled,
            orientation = orientationOverride(prefs, packageName) ?: base.orientation,
            xFrac = cx,
            yFrac = cy,
            showFps = if (hasMetricFlags) prefs.getBoolean("${prefix}fps", base.showFps) else base.showFps,
            showFrametime = if (hasMetricFlags) prefs.getBoolean("${prefix}frametime", base.showFrametime) else base.showFrametime,
            showCpu = if (hasMetricFlags) prefs.getBoolean("${prefix}cpu", base.showCpu) else base.showCpu,
            showGpu = if (hasMetricFlags) prefs.getBoolean("${prefix}gpu", base.showGpu) else base.showGpu,
            showBattery = if (hasMetricFlags) prefs.getBoolean("${prefix}battery", base.showBattery) else base.showBattery,
            showThermal = if (hasMetricFlags) prefs.getBoolean("${prefix}thermal", base.showThermal) else base.showThermal,
        )
    }

    /** Persists dragged position on the package prefix when given, else on global defaults. */
    fun savePosition(context: Context, packageName: String?, xFrac: Float, yFrac: Float) {
        savePosition(prefs(context), packageName, xFrac, yFrac)
    }

    internal fun savePosition(prefs: SharedPreferences, packageName: String?, xFrac: Float, yFrac: Float) {
        val (cx, cy) = clampMonitorFractions(xFrac, yFrac)
        val prefix = if (packageName.isNullOrBlank()) GLOBAL_PREFIX else "$PKG_PREFIX$packageName."
        prefs.edit().putFloat("${prefix}x", cx).putFloat("${prefix}y", cy).commit()
    }

    /** Resets overlay position override for [packageName], or resets global defaults when null. */
    fun resetPosition(context: Context, packageName: String?): HardwareMonitorConfig =
        resetPosition(prefs(context), packageName)

    internal fun resetPosition(prefs: SharedPreferences, packageName: String?): HardwareMonitorConfig {
        if (packageName.isNullOrBlank()) {
            prefs.edit()
                .putFloat("${GLOBAL_PREFIX}x", HardwareMonitorConfig.DEFAULT_X_FRAC)
                .putFloat("${GLOBAL_PREFIX}y", HardwareMonitorConfig.DEFAULT_Y_FRAC)
                .commit()
        } else {
            val prefix = "$PKG_PREFIX$packageName."
            prefs.edit().remove("${prefix}x").remove("${prefix}y").commit()
        }
        return effective(prefs, packageName)
    }

    private fun readWithPrefix(
        prefs: SharedPreferences,
        prefix: String,
        fallback: HardwareMonitorConfig,
    ): HardwareMonitorConfig {
        val (cx, cy) = clampMonitorFractions(
            prefs.getFloat("${prefix}x", fallback.xFrac),
            prefs.getFloat("${prefix}y", fallback.yFrac),
        )
        return HardwareMonitorConfig(
            enabled = prefs.getBoolean("${prefix}enabled", fallback.enabled),
            orientation = MonitorOrientation.of(prefs.getString("${prefix}orientation", null))
                ?: fallback.orientation,
            xFrac = cx,
            yFrac = cy,
            showFps = prefs.getBoolean("${prefix}fps", fallback.showFps),
            showFrametime = prefs.getBoolean("${prefix}frametime", fallback.showFrametime),
            showCpu = prefs.getBoolean("${prefix}cpu", fallback.showCpu),
            showGpu = prefs.getBoolean("${prefix}gpu", fallback.showGpu),
            showBattery = prefs.getBoolean("${prefix}battery", fallback.showBattery),
            showThermal = prefs.getBoolean("${prefix}thermal", fallback.showThermal),
        )
    }

    private fun writeWithPrefix(
        editor: SharedPreferences.Editor,
        prefix: String,
        config: HardwareMonitorConfig,
    ) {
        val (cx, cy) = clampMonitorFractions(config.xFrac, config.yFrac)
        editor.putBoolean("${prefix}enabled", config.enabled)
        editor.putString("${prefix}orientation", config.orientation.key)
        editor.putFloat("${prefix}x", cx)
        editor.putFloat("${prefix}y", cy)
        editor.putBoolean("${prefix}fps", config.showFps)
        editor.putBoolean("${prefix}frametime", config.showFrametime)
        editor.putBoolean("${prefix}cpu", config.showCpu)
        editor.putBoolean("${prefix}gpu", config.showGpu)
        editor.putBoolean("${prefix}battery", config.showBattery)
        editor.putBoolean("${prefix}thermal", config.showThermal)
    }

    private fun removeWithPrefix(editor: SharedPreferences.Editor, prefix: String) {
        editor.remove("${prefix}enabled")
        editor.remove("${prefix}orientation")
        editor.remove("${prefix}x")
        editor.remove("${prefix}y")
        editor.remove("${prefix}fps")
        editor.remove("${prefix}frametime")
        editor.remove("${prefix}cpu")
        editor.remove("${prefix}gpu")
        editor.remove("${prefix}battery")
        editor.remove("${prefix}thermal")
    }

    private fun prefs(context: Context): SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
