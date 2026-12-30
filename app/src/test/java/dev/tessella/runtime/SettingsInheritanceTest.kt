// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.SharedPreferences
import dev.tessella.engine.EngineSettings
import dev.tessella.engine.ExecutionMode
import dev.tessella.monitor.HardwareMonitorConfig
import dev.tessella.monitor.HardwareMonitorSettings
import dev.tessella.monitor.MonitorOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for global settings inheritance, per-package overrides,
 * isolation across packages, and reset-to-global semantics across all
 * Phase 3 settings stores.
 */
class SettingsInheritanceTest {

    @Test
    fun guestScreenGraphicsAndDisplayInheritGlobalAndResetCleanly() {
        val prefs = FakeSharedPreferences()
        val pkgA = "com.example.gamea"
        val pkgB = "com.example.gameb"

        // Default globals
        assertEquals(GuestScreen.Aspect.ERA, GuestScreen.aspect(prefs, null))
        assertEquals(0, GuestScreen.targetFps(prefs, null))
        assertFalse(GuestScreen.fpsUnlocked(prefs, null))
        assertEquals(0, GuestScreen.msaa(prefs, null))
        assertEquals(0, GuestScreen.anisotropy(prefs, null))

        // Game inherits global changes when override is null
        GuestScreen.setAspect(prefs, null, GuestScreen.Aspect.WIDE_21_9)
        GuestScreen.setTargetFps(prefs, null, 60)
        GuestScreen.setFpsUnlocked(prefs, null, true)
        GuestScreen.setMsaa(prefs, null, 4)
        GuestScreen.setAnisotropy(prefs, null, 8)

        assertNull(GuestScreen.aspectOverride(prefs, pkgA))
        assertEquals(GuestScreen.Aspect.WIDE_21_9, GuestScreen.aspect(prefs, pkgA))
        assertEquals(60, GuestScreen.targetFps(prefs, pkgA))
        assertTrue(GuestScreen.fpsUnlocked(prefs, pkgA))
        assertEquals(4, GuestScreen.msaa(prefs, pkgA))
        assertEquals(8, GuestScreen.anisotropy(prefs, pkgA))

        // Per-game override on pkgA does not affect global or pkgB
        GuestScreen.setAspect(prefs, pkgA, GuestScreen.Aspect.PANEL)
        GuestScreen.setTargetFps(prefs, pkgA, 30)
        GuestScreen.setFpsUnlocked(prefs, pkgA, false)
        GuestScreen.setMsaa(prefs, pkgA, 2)
        GuestScreen.setAnisotropy(prefs, pkgA, 16)

        assertEquals(GuestScreen.Aspect.PANEL, GuestScreen.aspectOverride(prefs, pkgA))
        assertEquals(30, GuestScreen.targetFpsOverride(prefs, pkgA))
        assertEquals(false, GuestScreen.fpsUnlockedOverride(prefs, pkgA))
        assertEquals(2, GuestScreen.msaaOverride(prefs, pkgA))
        assertEquals(16, GuestScreen.anisotropyOverride(prefs, pkgA))

        assertEquals(GuestScreen.Aspect.WIDE_21_9, GuestScreen.aspect(prefs, pkgB))
        assertEquals(60, GuestScreen.targetFps(prefs, pkgB))
        assertTrue(GuestScreen.fpsUnlocked(prefs, pkgB))
        assertEquals(4, GuestScreen.msaa(prefs, pkgB))
        assertEquals(8, GuestScreen.anisotropy(prefs, pkgB))

        // Resetting pkgA overrides to null restores inheritance from global
        GuestScreen.setAspect(prefs, pkgA, null)
        GuestScreen.setTargetFps(prefs, pkgA, null)
        GuestScreen.setFpsUnlocked(prefs, pkgA, null)
        GuestScreen.setMsaa(prefs, pkgA, null)
        GuestScreen.setAnisotropy(prefs, pkgA, null)

        assertNull(GuestScreen.aspectOverride(prefs, pkgA))
        assertNull(GuestScreen.targetFpsOverride(prefs, pkgA))
        assertNull(GuestScreen.fpsUnlockedOverride(prefs, pkgA))
        assertNull(GuestScreen.msaaOverride(prefs, pkgA))
        assertNull(GuestScreen.anisotropyOverride(prefs, pkgA))

        assertEquals(GuestScreen.Aspect.WIDE_21_9, GuestScreen.aspect(prefs, pkgA))
        assertEquals(60, GuestScreen.targetFps(prefs, pkgA))
        assertTrue(GuestScreen.fpsUnlocked(prefs, pkgA))
        assertEquals(4, GuestScreen.msaa(prefs, pkgA))
        assertEquals(8, GuestScreen.anisotropy(prefs, pkgA))
    }

    @Test
    fun controllerNetworkLicenseAndImageInheritGlobalAndResetToGlobal() {
        val prefs = FakeSharedPreferences()
        val pkgA = "com.example.alpha"
        val pkgB = "com.example.beta"

        // Defaults: NATIVE controller, network ON, offline license OFF, image OFF
        assertEquals(GuestController.MODE_NATIVE, GuestController.globalMode(prefs))
        assertTrue(GuestNetwork.globalEnabled(prefs))
        assertFalse(GuestLicense.globalEnabled(prefs))
        assertEquals(GuestImage.MODE_OFF, GuestImage.mode(prefs, null))

        // Update globals
        GuestController.setGlobalMode(prefs, GuestController.MODE_XBOX)
        GuestNetwork.setGlobalEnabled(prefs, false)
        GuestLicense.setGlobalEnabled(prefs, true)
        GuestImage.setMode(prefs, null, GuestImage.MODE_SHARPEN)

        assertEquals(GuestController.MODE_XBOX, GuestController.modeOf(prefs, pkgA))
        assertFalse(GuestNetwork.enabled(prefs, pkgA))
        assertTrue(GuestLicense.enabled(prefs, pkgA))
        assertEquals(GuestImage.MODE_SHARPEN, GuestImage.mode(prefs, pkgA))

        // Override pkgA only
        GuestController.setMode(prefs, pkgA, GuestController.MODE_OFF)
        GuestNetwork.setEnabled(prefs, pkgA, true)
        GuestLicense.setEnabled(prefs, pkgA, false)
        GuestImage.setMode(prefs, pkgA, GuestImage.MODE_SMAA)

        assertEquals(GuestController.MODE_OFF, GuestController.modeOf(prefs, pkgA))
        assertTrue(GuestNetwork.enabled(prefs, pkgA))
        assertFalse(GuestLicense.enabled(prefs, pkgA))
        assertEquals(GuestImage.MODE_SMAA, GuestImage.mode(prefs, pkgA))

        // pkgB still follows globals
        assertEquals(GuestController.MODE_XBOX, GuestController.modeOf(prefs, pkgB))
        assertFalse(GuestNetwork.enabled(prefs, pkgB))
        assertTrue(GuestLicense.enabled(prefs, pkgB))
        assertEquals(GuestImage.MODE_SHARPEN, GuestImage.mode(prefs, pkgB))

        // Reset pkgA overrides -> falls back to globals
        GuestController.setMode(prefs, pkgA, null)
        GuestNetwork.setEnabled(prefs, pkgA, null)
        GuestLicense.setEnabled(prefs, pkgA, null)
        GuestImage.setMode(prefs, pkgA, null)

        assertNull(GuestController.modeOverride(prefs, pkgA))
        assertNull(GuestNetwork.enabledOverride(prefs, pkgA))
        assertNull(GuestLicense.enabledOverride(prefs, pkgA))
        assertNull(GuestImage.modeOverride(prefs, pkgA))

        assertEquals(GuestController.MODE_XBOX, GuestController.modeOf(prefs, pkgA))
        assertFalse(GuestNetwork.enabled(prefs, pkgA))
        assertTrue(GuestLicense.enabled(prefs, pkgA))
        assertEquals(GuestImage.MODE_SHARPEN, GuestImage.mode(prefs, pkgA))
    }

    @Test
    fun hardwareMonitorSettingsInheritPositionAndClampFractions() {
        val prefs = FakeSharedPreferences()
        val pkgA = "com.example.hud"
        val pkgB = "com.example.other"

        val initialGlobal = HardwareMonitorSettings.global(prefs)
        assertFalse(initialGlobal.enabled)
        assertEquals(MonitorOrientation.HORIZONTAL, initialGlobal.orientation)

        HardwareMonitorSettings.setGlobalEnabled(prefs, true)
        HardwareMonitorSettings.setGlobalOrientation(prefs, MonitorOrientation.VERTICAL)
        HardwareMonitorSettings.savePosition(prefs, null, 1.5f, -0.4f)

        val effB = HardwareMonitorSettings.effective(prefs, pkgB)
        assertTrue(effB.enabled)
        assertEquals(MonitorOrientation.VERTICAL, effB.orientation)
        assertEquals(1f, effB.xFrac, 0.0001f)
        assertEquals(0f, effB.yFrac, 0.0001f)

        // Override pkgA only (independent per-field overrides!)
        HardwareMonitorSettings.setOverrideEnabled(prefs, pkgA, false)
        HardwareMonitorSettings.setOverrideOrientation(prefs, pkgA, MonitorOrientation.HORIZONTAL)
        HardwareMonitorSettings.savePosition(prefs, pkgA, 0.42f, 0.77f)

        val effA = HardwareMonitorSettings.effective(prefs, pkgA)
        assertFalse(effA.enabled)
        assertEquals(MonitorOrientation.HORIZONTAL, effA.orientation)
        assertEquals(0.42f, effA.xFrac, 0.0001f)
        assertEquals(0.77f, effA.yFrac, 0.0001f)
        assertEquals(false, HardwareMonitorSettings.enabledOverride(prefs, pkgA))
        assertEquals(MonitorOrientation.HORIZONTAL, HardwareMonitorSettings.orientationOverride(prefs, pkgA))

        // Reset pkgA overrides -> inherits globals
        HardwareMonitorSettings.setOverrideEnabled(prefs, pkgA, null)
        HardwareMonitorSettings.setOverrideOrientation(prefs, pkgA, null)
        HardwareMonitorSettings.resetPosition(prefs, pkgA)
        assertNull(HardwareMonitorSettings.enabledOverride(prefs, pkgA))
        assertNull(HardwareMonitorSettings.orientationOverride(prefs, pkgA))
        HardwareMonitorSettings.setOverrideEnabled(prefs, pkgA, null)
        HardwareMonitorSettings.setOverrideOrientation(prefs, pkgA, null)
        HardwareMonitorSettings.resetPosition(prefs, pkgA)

        val resetA = HardwareMonitorSettings.effective(prefs, pkgA)
        assertTrue(resetA.enabled)
        assertEquals(MonitorOrientation.VERTICAL, resetA.orientation)
        assertEquals(1f, resetA.xFrac, 0.0001f)
        assertEquals(0f, resetA.yFrac, 0.0001f)

        // Reset global position too
        HardwareMonitorSettings.resetPosition(prefs, null)
        val resetGlobal = HardwareMonitorSettings.global(prefs)
        assertEquals(HardwareMonitorConfig.DEFAULT_X_FRAC, resetGlobal.xFrac, 0.0001f)
        assertEquals(HardwareMonitorConfig.DEFAULT_Y_FRAC, resetGlobal.yFrac, 0.0001f)
    }

    @Test
    fun engineSettingsPersistGlobalAndPerPackageOverrides() {
        val prefs = FakeSharedPreferences()
        val pkg = "com.example.engine"

        assertEquals(ExecutionMode.DYNAMIC_JIT, EngineSettings.globalMode(prefs))
        assertEquals(ExecutionMode.DYNAMIC_JIT, EngineSettings.modeFor(prefs, pkg))

        EngineSettings.setGlobalMode(prefs, ExecutionMode.HYBRID_AUTO)
        assertEquals(ExecutionMode.HYBRID_AUTO, EngineSettings.modeFor(prefs, pkg))

        EngineSettings.setGameOverride(prefs, pkg, ExecutionMode.STATIC_RECOMP_FULL)
        assertEquals(ExecutionMode.STATIC_RECOMP_FULL, EngineSettings.gameOverride(prefs, pkg))
        assertEquals(ExecutionMode.STATIC_RECOMP_FULL, EngineSettings.modeFor(prefs, pkg))

        EngineSettings.setGameOverride(prefs, pkg, null)
        assertNull(EngineSettings.gameOverride(prefs, pkg))
        assertEquals(ExecutionMode.HYBRID_AUTO, EngineSettings.modeFor(prefs, pkg))
    }
}

private class FakeSharedPreferences : SharedPreferences {
    private val store = linkedMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(store)

    override fun getString(key: String?, defValue: String?): String? =
        (store[key] as? String) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (store[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String?, defValue: Int): Int =
        (store[key] as? Int) ?: defValue

    override fun getLong(key: String?, defValue: Long): Long =
        (store[key] as? Long) ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float =
        (store[key] as? Float) ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (store[key] as? Boolean) ?: defValue

    override fun contains(key: String?): Boolean = store.containsKey(key)

    override fun edit(): SharedPreferences.Editor = EditorImpl()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    private inner class EditorImpl : SharedPreferences.Editor {
        private var clearRequested = false
        private val pending = linkedMapOf<String, Any?>()
        private val removals = linkedSetOf<String>()

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                if (value == null) removals.add(key) else {
                    removals.remove(key)
                    pending[key] = value
                }
            }
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (key != null) {
                if (values == null) removals.add(key) else {
                    removals.remove(key)
                    pending[key] = values.toSet()
                }
            }
        }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }

        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                pending.remove(key)
                removals.add(key)
            }
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clearRequested = true
            pending.clear()
            removals.clear()
        }

        override fun commit(): Boolean {
            if (clearRequested) store.clear()
            for (k in removals) store.remove(k)
            for ((k, v) in pending) store[k] = v
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
