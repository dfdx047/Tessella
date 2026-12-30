// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ingame

import android.content.Context
import android.content.SharedPreferences
import dev.tessella.runtime.GuestController
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.engine.EngineSettings
import dev.tessella.engine.ExecutionMode
import dev.tessella.monitor.HardwareMonitorConfig
import dev.tessella.monitor.HardwareMonitorSettings
import dev.tessella.monitor.MonitorOrientation

data class RestartOverridesDraft(
    val resolution: GuestScreen.Resolution,
    val aspect: GuestScreen.Aspect,
    val msaa: Int,
    val anisotropy: Int,
    val engineMode: ExecutionMode?,
    val controllerMode: String,
    val imageMode: Int = GuestImage.MODE_OFF,
)

data class InGameMenuSnapshot(
    val menuOpen: Boolean = false,
    val targetFps: Int = 0,
    val fpsUnlocked: Boolean = false,
    val hwMonitor: HardwareMonitorConfig = HardwareMonitorConfig(),
    val globalEngineMode: ExecutionMode = ExecutionMode.DYNAMIC_JIT,
    val committed: RestartOverridesDraft,
    val draft: RestartOverridesDraft = committed,
) {
    val hasPendingRestartChanges: Boolean
        get() = draft != committed

    val effectiveEngineMode: ExecutionMode
        get() = committed.engineMode ?: globalEngineMode
}

/** Pure state machine + cross-process persistence helpers for the in-game quick menu. */
object InGameMenuStore {

    fun loadSnapshot(context: Context, packageName: String): InGameMenuSnapshot {
        val committed = RestartOverridesDraft(
            resolution = GuestScreen.resolution(context, packageName),
            aspect = GuestScreen.aspect(context, packageName),
            msaa = GuestScreen.msaa(context, packageName),
            anisotropy = GuestScreen.anisotropy(context, packageName),
            engineMode = EngineSettings.gameOverride(context, packageName),
            controllerMode = GuestController.normalizeMode(GuestController.modeOf(context, packageName)),
            imageMode = GuestImage.mode(context, packageName),
        )
        return InGameMenuSnapshot(
            menuOpen = false,
            targetFps = GuestScreen.targetFps(context, packageName),
            fpsUnlocked = GuestScreen.fpsUnlocked(context, packageName),
            hwMonitor = HardwareMonitorSettings.effective(context, packageName),
            globalEngineMode = EngineSettings.globalMode(context),
            committed = committed,
            draft = committed,
        )
    }

    internal fun loadSnapshot(
        displayPrefs: SharedPreferences,
        controllerPrefs: SharedPreferences,
        enginePrefs: SharedPreferences,
        monitorPrefs: SharedPreferences,
        packageName: String,
        imagePrefs: SharedPreferences? = null,
    ): InGameMenuSnapshot {
        val committed = RestartOverridesDraft(
            resolution = GuestScreen.resolution(displayPrefs, packageName),
            aspect = GuestScreen.aspect(displayPrefs, packageName),
            msaa = GuestScreen.msaa(displayPrefs, packageName),
            anisotropy = GuestScreen.anisotropy(displayPrefs, packageName),
            engineMode = EngineSettings.gameOverride(enginePrefs, packageName),
            controllerMode = GuestController.normalizeMode(GuestController.modeOf(controllerPrefs, packageName)),
            imageMode = imagePrefs?.let { GuestImage.mode(it, packageName) } ?: GuestImage.MODE_OFF,
        )
        return InGameMenuSnapshot(
            menuOpen = false,
            targetFps = GuestScreen.targetFps(displayPrefs, packageName),
            fpsUnlocked = GuestScreen.fpsUnlocked(displayPrefs, packageName),
            hwMonitor = HardwareMonitorSettings.effective(monitorPrefs, packageName),
            globalEngineMode = EngineSettings.globalMode(enginePrefs),
            committed = committed,
            draft = committed,
        )
    }

    fun applyLiveTargetFps(
        snapshot: InGameMenuSnapshot,
        context: Context,
        packageName: String,
        fps: Int,
    ): InGameMenuSnapshot {
        val clean = if (fps > 0) fps else 0
        GuestScreen.setTargetFps(context, packageName, clean)
        InGamePrefsSync.record(context, packageName, targetFps = clean)
        return snapshot.copy(targetFps = clean)
    }

    internal fun applyLiveTargetFps(
        snapshot: InGameMenuSnapshot,
        displayPrefs: SharedPreferences,
        packageName: String,
        fps: Int,
    ): InGameMenuSnapshot {
        val clean = if (fps > 0) fps else 0
        GuestScreen.setTargetFps(displayPrefs, packageName, clean)
        return snapshot.copy(targetFps = clean)
    }

    fun applyLiveFpsUnlocked(
        snapshot: InGameMenuSnapshot,
        context: Context,
        packageName: String,
        unlocked: Boolean,
    ): InGameMenuSnapshot {
        GuestScreen.setFpsUnlocked(context, packageName, unlocked)
        InGamePrefsSync.record(context, packageName, fpsUnlocked = unlocked)
        return snapshot.copy(fpsUnlocked = unlocked)
    }

    internal fun applyLiveFpsUnlocked(
        snapshot: InGameMenuSnapshot,
        displayPrefs: SharedPreferences,
        packageName: String,
        unlocked: Boolean,
    ): InGameMenuSnapshot {
        GuestScreen.setFpsUnlocked(displayPrefs, packageName, unlocked)
        return snapshot.copy(fpsUnlocked = unlocked)
    }

    fun applyLiveMonitorEnabled(
        snapshot: InGameMenuSnapshot,
        context: Context,
        packageName: String,
        enabled: Boolean,
    ): InGameMenuSnapshot {
        HardwareMonitorSettings.setOverrideEnabled(context, packageName, enabled)
        InGamePrefsSync.record(context, packageName, hwEnabled = enabled)
        return snapshot.copy(hwMonitor = HardwareMonitorSettings.effective(context, packageName))
    }

    fun applyLiveMonitorOrientation(
        snapshot: InGameMenuSnapshot,
        context: Context,
        packageName: String,
        orientation: MonitorOrientation,
    ): InGameMenuSnapshot {
        HardwareMonitorSettings.setOverrideOrientation(context, packageName, orientation)
        InGamePrefsSync.record(context, packageName, hwOrientation = orientation)
        return snapshot.copy(hwMonitor = HardwareMonitorSettings.effective(context, packageName))
    }

    fun resetMonitorPosition(
        snapshot: InGameMenuSnapshot,
        context: Context,
        packageName: String,
    ): InGameMenuSnapshot {
        val updated = HardwareMonitorSettings.resetPosition(context, packageName)
        InGamePrefsSync.record(context, packageName, hwPosReset = true)
        return snapshot.copy(hwMonitor = updated)
    }

    fun updateDraft(
        snapshot: InGameMenuSnapshot,
        transform: (RestartOverridesDraft) -> RestartOverridesDraft,
    ): InGameMenuSnapshot = snapshot.copy(draft = transform(snapshot.draft))

    fun commitRestartDraft(
        snapshot: InGameMenuSnapshot,
        context: Context,
        packageName: String,
    ): InGameMenuSnapshot {
        val draft = snapshot.draft
        val committed = snapshot.committed
        val resChanged = draft.resolution != committed.resolution
        val aspectChanged = draft.aspect != committed.aspect
        val msaaChanged = draft.msaa != committed.msaa
        val anisoChanged = draft.anisotropy != committed.anisotropy
        val imageChanged = draft.imageMode != committed.imageMode
        val engineChanged = draft.engineMode != committed.engineMode
        val ctrlChanged = draft.controllerMode != committed.controllerMode
        if (resChanged) GuestScreen.setResolution(context, packageName, draft.resolution)
        if (aspectChanged) GuestScreen.setAspect(context, packageName, draft.aspect)
        if (msaaChanged) GuestScreen.setMsaa(context, packageName, draft.msaa)
        if (anisoChanged) GuestScreen.setAnisotropy(context, packageName, draft.anisotropy)
        if (imageChanged) GuestImage.setMode(context, packageName, draft.imageMode)
        if (engineChanged) EngineSettings.setGameOverride(context, packageName, draft.engineMode)
        if (ctrlChanged) {
            GuestController.setMode(context, packageName, GuestController.normalizeMode(draft.controllerMode))
        }
        if (resChanged || aspectChanged || msaaChanged || anisoChanged || imageChanged || engineChanged || ctrlChanged) {
            InGamePrefsSync.record(
                context = context,
                packageName = packageName,
                resolution = if (resChanged) draft.resolution else null,
                aspect = if (aspectChanged) draft.aspect else null,
                msaa = if (msaaChanged) draft.msaa else null,
                anisotropy = if (anisoChanged) draft.anisotropy else null,
                imageMode = if (imageChanged) draft.imageMode else null,
                engineModeSet = engineChanged,
                engineModeOverride = draft.engineMode,
                controllerMode = if (ctrlChanged) GuestController.normalizeMode(draft.controllerMode) else null,
            )
        }
        return snapshot.copy(committed = draft, draft = draft)
    }

    internal fun commitRestartDraft(
        snapshot: InGameMenuSnapshot,
        displayPrefs: SharedPreferences,
        controllerPrefs: SharedPreferences,
        enginePrefs: SharedPreferences,
        packageName: String,
        imagePrefs: SharedPreferences? = null,
    ): InGameMenuSnapshot {
        val draft = snapshot.draft
        val committed = snapshot.committed
        if (draft.resolution != committed.resolution) {
            GuestScreen.setResolution(displayPrefs, packageName, draft.resolution)
        }
        if (draft.aspect != committed.aspect) {
            GuestScreen.setAspect(displayPrefs, packageName, draft.aspect)
        }
        if (draft.msaa != committed.msaa) {
            GuestScreen.setMsaa(displayPrefs, packageName, draft.msaa)
        }
        if (draft.anisotropy != committed.anisotropy) {
            GuestScreen.setAnisotropy(displayPrefs, packageName, draft.anisotropy)
        }
        if (imagePrefs != null && draft.imageMode != committed.imageMode) {
            GuestImage.setMode(imagePrefs, packageName, draft.imageMode)
        }
        if (draft.engineMode != committed.engineMode) {
            EngineSettings.setGameOverride(enginePrefs, packageName, draft.engineMode)
        }
        if (draft.controllerMode != committed.controllerMode) {
            GuestController.setMode(controllerPrefs, packageName, GuestController.normalizeMode(draft.controllerMode))
        }
        return snapshot.copy(committed = draft, draft = draft)
    }
}
