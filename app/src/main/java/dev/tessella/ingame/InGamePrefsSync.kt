// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ingame

import android.content.Context
import dev.tessella.runtime.GuestController
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.engine.EngineSettings
import dev.tessella.engine.ExecutionMode
import dev.tessella.monitor.HardwareMonitorSettings
import dev.tessella.monitor.MonitorOrientation
import org.json.JSONObject
import java.io.File

/**
 * Bridges settings written inside the isolated `:guest` process (from the in-game quick menu
 * or HUD drag) back into the main launcher process's in-memory [android.content.SharedPreferences]
 * cache without relying on deprecated `MODE_MULTI_PROCESS`.
 */
object InGamePrefsSync {
    private const val FILE_NAME = "ingame_prefs_sync.json"
    private const val ENGINE_GLOBAL_SENTINEL = "__global__"

    private fun syncFile(context: Context): File =
        File((context.applicationContext ?: context).filesDir, FILE_NAME)

    @Synchronized
    fun record(
        context: Context,
        packageName: String,
        targetFps: Int? = null,
        fpsUnlocked: Boolean? = null,
        hwEnabled: Boolean? = null,
        hwOrientation: MonitorOrientation? = null,
        hwPosReset: Boolean = false,
        hwPosX: Float? = null,
        hwPosY: Float? = null,
        resolution: GuestScreen.Resolution? = null,
        aspect: GuestScreen.Aspect? = null,
        msaa: Int? = null,
        anisotropy: Int? = null,
        imageMode: Int? = null,
        engineModeSet: Boolean = false,
        engineModeOverride: ExecutionMode? = null,
        controllerMode: String? = null,
    ) {
        recordToFile(
            file = syncFile(context),
            packageName = packageName,
            targetFps = targetFps,
            fpsUnlocked = fpsUnlocked,
            hwEnabled = hwEnabled,
            hwOrientation = hwOrientation,
            hwPosReset = hwPosReset,
            hwPosX = hwPosX,
            hwPosY = hwPosY,
            resolution = resolution,
            aspect = aspect,
            msaa = msaa,
            anisotropy = anisotropy,
            imageMode = imageMode,
            engineModeSet = engineModeSet,
            engineModeOverride = engineModeOverride,
            controllerMode = controllerMode,
        )
    }

    internal fun recordToFile(
        file: File,
        packageName: String,
        targetFps: Int? = null,
        fpsUnlocked: Boolean? = null,
        hwEnabled: Boolean? = null,
        hwOrientation: MonitorOrientation? = null,
        hwPosReset: Boolean = false,
        hwPosX: Float? = null,
        hwPosY: Float? = null,
        resolution: GuestScreen.Resolution? = null,
        aspect: GuestScreen.Aspect? = null,
        msaa: Int? = null,
        anisotropy: Int? = null,
        imageMode: Int? = null,
        engineModeSet: Boolean = false,
        engineModeOverride: ExecutionMode? = null,
        controllerMode: String? = null,
    ) {
        runCatching {
            val root = if (file.isFile) {
                runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
            } else {
                JSONObject()
            }
            val entry = root.optJSONObject(packageName) ?: JSONObject()
            if (targetFps != null) entry.put("targetFps", targetFps)
            if (fpsUnlocked != null) entry.put("fpsUnlocked", fpsUnlocked)
            if (hwEnabled != null) entry.put("hwEnabled", hwEnabled)
            if (hwOrientation != null) entry.put("hwOrientation", hwOrientation.key)
            if (hwPosReset) {
                entry.put("hwPosReset", true)
                entry.remove("hwPosX")
                entry.remove("hwPosY")
            } else if (hwPosX != null && hwPosY != null) {
                entry.put("hwPosX", hwPosX.toDouble())
                entry.put("hwPosY", hwPosY.toDouble())
                entry.remove("hwPosReset")
            }
            if (resolution != null) entry.put("resolution", resolution.stored)
            if (aspect != null) entry.put("aspect", aspect.stored)
            if (msaa != null) entry.put("msaa", msaa)
            if (anisotropy != null) entry.put("anisotropy", anisotropy)
            if (imageMode != null) entry.put("imageMode", imageMode)
            if (engineModeSet) {
                entry.put("engineMode", engineModeOverride?.key ?: ENGINE_GLOBAL_SENTINEL)
            }
            if (controllerMode != null) entry.put("controllerMode", controllerMode)
            root.put(packageName, entry)
            file.parentFile?.mkdirs()
            val payload = root.toString().toByteArray(Charsets.UTF_8)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            java.io.FileOutputStream(tmp).use { fos ->
                fos.write(payload)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (!tmp.renameTo(file)) {
                java.io.FileOutputStream(file).use { fos ->
                    fos.write(payload)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                tmp.delete()
            }
        }
    }

    /**
     * Applies any pending `:guest` writes into this process's [android.content.SharedPreferences]
     * and deletes the handoff file. Returns `true` when at least one package entry was synced.
     */
    @Synchronized
    fun consume(context: Context): Boolean {
        val file = syncFile(context)
        if (!file.isFile) return false
        val root = runCatching { JSONObject(file.readText()) }.getOrNull()
        file.delete()
        if (root == null || root.length() == 0) return false
        var applied = false
        val keys = root.keys()
        while (keys.hasNext()) {
            val pkg = keys.next()
            val entry = root.optJSONObject(pkg) ?: continue
            if (entry.has("targetFps")) {
                GuestScreen.setTargetFps(context, pkg, entry.optInt("targetFps", 0))
            }
            if (entry.has("fpsUnlocked")) {
                GuestScreen.setFpsUnlocked(context, pkg, entry.optBoolean("fpsUnlocked", false))
            }
            if (entry.has("hwEnabled")) {
                HardwareMonitorSettings.setOverrideEnabled(context, pkg, entry.optBoolean("hwEnabled", false))
            }
            if (entry.has("hwOrientation")) {
                MonitorOrientation.of(entry.optString("hwOrientation"))?.let {
                    HardwareMonitorSettings.setOverrideOrientation(context, pkg, it)
                }
            }
            if (entry.optBoolean("hwPosReset", false)) {
                HardwareMonitorSettings.resetPosition(context, pkg)
            } else if (entry.has("hwPosX") && entry.has("hwPosY")) {
                HardwareMonitorSettings.savePosition(
                    context,
                    pkg,
                    entry.optDouble("hwPosX", 0.0).toFloat(),
                    entry.optDouble("hwPosY", 0.0).toFloat(),
                )
            }
            if (entry.has("resolution")) {
                GuestScreen.Resolution.of(entry.optString("resolution"))?.let {
                    GuestScreen.setResolution(context, pkg, it)
                }
            }
            if (entry.has("aspect")) {
                GuestScreen.Aspect.of(entry.optString("aspect"))?.let {
                    GuestScreen.setAspect(context, pkg, it)
                }
            }
            if (entry.has("msaa")) {
                GuestScreen.setMsaa(context, pkg, entry.optInt("msaa", 0))
            }
            if (entry.has("anisotropy")) {
                GuestScreen.setAnisotropy(context, pkg, entry.optInt("anisotropy", 0))
            }
            if (entry.has("imageMode")) {
                GuestImage.setMode(context, pkg, entry.optInt("imageMode", GuestImage.MODE_OFF))
            }
            if (entry.has("engineMode")) {
                val raw = entry.optString("engineMode")
                if (raw == ENGINE_GLOBAL_SENTINEL) {
                    EngineSettings.setGameOverride(context, pkg, null)
                } else {
                    ExecutionMode.fromKey(raw)?.let { EngineSettings.setGameOverride(context, pkg, it) }
                }
            }
            if (entry.has("controllerMode")) {
                GuestController.setMode(
                    context,
                    pkg,
                    GuestController.normalizeMode(entry.optString("controllerMode")),
                )
            }
            applied = true
        }
        return applied
    }
}
