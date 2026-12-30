// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ingame

import android.content.SharedPreferences
import dev.tessella.runtime.GuestController
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.engine.EngineSettings
import dev.tessella.engine.ExecutionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for [InGameMenuStore] live updates, restart-required draft tracking,
 * and cross-process override persistence.
 */
class InGameMenuStateTest {

    @Test
    fun liveSettingsApplyImmediatelyWithoutCreatingPendingRestartChanges() {
        val displayPrefs = InMemorySharedPreferences()
        val controllerPrefs = InMemorySharedPreferences()
        val enginePrefs = InMemorySharedPreferences()
        val monitorPrefs = InMemorySharedPreferences()
        val pkg = "com.crescentmoongames.neonshadow"

        val initial = InGameMenuStore.loadSnapshot(displayPrefs, controllerPrefs, enginePrefs, monitorPrefs, pkg)
        assertEquals(0, initial.targetFps)
        assertFalse(initial.fpsUnlocked)
        assertFalse(initial.hasPendingRestartChanges)

        val afterFps = InGameMenuStore.applyLiveTargetFps(initial, displayPrefs, pkg, 30)
        assertEquals(30, afterFps.targetFps)
        assertEquals(30, GuestScreen.targetFps(displayPrefs, pkg))
        assertFalse(afterFps.hasPendingRestartChanges)

        val afterUnlock = InGameMenuStore.applyLiveFpsUnlocked(afterFps, displayPrefs, pkg, true)
        assertTrue(afterUnlock.fpsUnlocked)
        assertTrue(GuestScreen.fpsUnlocked(displayPrefs, pkg))
        assertFalse(afterUnlock.hasPendingRestartChanges)
    }

    @Test
    fun restartDraftTracksPendingChangesAndCommitsOnlyModifiedOverrides() {
        val displayPrefs = InMemorySharedPreferences()
        val controllerPrefs = InMemorySharedPreferences()
        val enginePrefs = InMemorySharedPreferences()
        val monitorPrefs = InMemorySharedPreferences()
        val pkg = "com.gameloft.android.ANMP.GloftM3HM"

        // Set global baseline
        GuestScreen.setResolution(displayPrefs, null, GuestScreen.Resolution.P720)
        GuestScreen.setMsaa(displayPrefs, null, 0)
        GuestController.setGlobalMode(controllerPrefs, GuestController.MODE_NATIVE)
        EngineSettings.setGlobalMode(enginePrefs, ExecutionMode.DYNAMIC_JIT)

        val loaded = InGameMenuStore.loadSnapshot(displayPrefs, controllerPrefs, enginePrefs, monitorPrefs, pkg)
        assertFalse(loaded.hasPendingRestartChanges)

        // Mutate draft resolution + engine + controller
        val dirty = InGameMenuStore.updateDraft(loaded) {
            it.copy(
                resolution = GuestScreen.Resolution.P1080,
                engineMode = ExecutionMode.HYBRID_AUTO,
                controllerMode = GuestController.MODE_XBOX,
            )
        }
        assertTrue(dirty.hasPendingRestartChanges)

        // Reverting draft clears dirty flag cleanly
        val reverted = InGameMenuStore.updateDraft(dirty) { loaded.committed }
        assertFalse(reverted.hasPendingRestartChanges)

        // Commit modified overrides (MSAA untouched -> stays null/inheriting global)
        val committed = InGameMenuStore.commitRestartDraft(dirty, displayPrefs, controllerPrefs, enginePrefs, pkg)
        assertFalse(committed.hasPendingRestartChanges)
        assertEquals(GuestScreen.Resolution.P1080, GuestScreen.resolutionOverride(displayPrefs, pkg))
        assertEquals(ExecutionMode.HYBRID_AUTO, EngineSettings.gameOverride(enginePrefs, pkg))
        assertEquals(GuestController.MODE_XBOX, GuestController.modeOverride(controllerPrefs, pkg))
        assertNull(GuestScreen.msaaOverride(displayPrefs, pkg))
        assertEquals(GuestScreen.Resolution.P720, GuestScreen.resolution(displayPrefs, null))
    }

    @Test
    fun engineOverrideCanResetBackToGlobalAndBulkClearWorks() {
        val displayPrefs = InMemorySharedPreferences()
        val controllerPrefs = InMemorySharedPreferences()
        val enginePrefs = InMemorySharedPreferences()
        val monitorPrefs = InMemorySharedPreferences()
        val imagePrefs = InMemorySharedPreferences()
        val pkgA = "com.example.gamea"
        val pkgB = "com.example.gameb"

        EngineSettings.setGlobalMode(enginePrefs, ExecutionMode.STATIC_RECOMP_FULL)
        EngineSettings.setGameOverride(enginePrefs, pkgA, ExecutionMode.DYNAMIC_JIT)
        EngineSettings.setGameOverride(enginePrefs, pkgB, ExecutionMode.HYBRID_AUTO)
        assertEquals(setOf(pkgA, pkgB), EngineSettings.overriddenPackages(enginePrefs))

        // Reset pkgA back to Global (null) + set imageMode to SHARPEN via InGameMenuStore
        val loaded = InGameMenuStore.loadSnapshot(
            displayPrefs, controllerPrefs, enginePrefs, monitorPrefs, pkgA, imagePrefs,
        )
        assertEquals(ExecutionMode.DYNAMIC_JIT, loaded.committed.engineMode)
        assertEquals(ExecutionMode.STATIC_RECOMP_FULL, loaded.globalEngineMode)

        val edited = InGameMenuStore.updateDraft(loaded) {
            it.copy(engineMode = null, imageMode = GuestImage.MODE_SHARPEN)
        }
        assertTrue(edited.hasPendingRestartChanges)
        val saved = InGameMenuStore.commitRestartDraft(
            edited, displayPrefs, controllerPrefs, enginePrefs, pkgA, imagePrefs,
        )
        assertNull(EngineSettings.gameOverride(enginePrefs, pkgA))
        assertEquals(ExecutionMode.STATIC_RECOMP_FULL, EngineSettings.modeFor(enginePrefs, pkgA))
        assertEquals(GuestImage.MODE_SHARPEN, GuestImage.mode(imagePrefs, pkgA))
        assertEquals(ExecutionMode.STATIC_RECOMP_FULL, saved.effectiveEngineMode)

        // Bulk clear removes remaining override on pkgB
        assertEquals(1, EngineSettings.clearAllGameOverrides(enginePrefs))
        assertTrue(EngineSettings.overriddenPackages(enginePrefs).isEmpty())
    }
}

private class InMemorySharedPreferences : SharedPreferences {
    private val map = linkedMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
    override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (map[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private var wipe = false
        private val writes = linkedMapOf<String, Any?>()
        private val deletes = linkedSetOf<String>()

        override fun putString(key: String?, value: String?) = apply {
            if (key != null) if (value == null) deletes.add(key) else {
                deletes.remove(key)
                writes[key] = value
            }
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
            if (key != null) if (values == null) deletes.add(key) else {
                deletes.remove(key)
                writes[key] = values.toSet()
            }
        }

        override fun putInt(key: String?, value: Int) = apply {
            if (key != null) { deletes.remove(key); writes[key] = value }
        }

        override fun putLong(key: String?, value: Long) = apply {
            if (key != null) { deletes.remove(key); writes[key] = value }
        }

        override fun putFloat(key: String?, value: Float) = apply {
            if (key != null) { deletes.remove(key); writes[key] = value }
        }

        override fun putBoolean(key: String?, value: Boolean) = apply {
            if (key != null) { deletes.remove(key); writes[key] = value }
        }

        override fun remove(key: String?) = apply {
            if (key != null) { writes.remove(key); deletes.add(key) }
        }

        override fun clear() = apply {
            wipe = true; writes.clear(); deletes.clear()
        }

        override fun commit(): Boolean {
            if (wipe) map.clear()
            for (k in deletes) map.remove(k)
            for ((k, v) in writes) map[k] = v
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
