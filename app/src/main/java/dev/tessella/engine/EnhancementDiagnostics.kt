// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import android.content.Context
import dev.tessella.runtime.TessellaLog
import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestNatives
import dev.tessella.runtime.GuestScreen
import dev.tessella.runtime.R
import dev.tessella.mods.MiniJson
import java.io.File

/**
 * Clean-room diagnostic evaluator that detects when an active enhancement or
 * JIT/AOT execution mode did not take effect on the running game, so the UI can
 * surface clear feedback in both the In-Game Drawer and Last Run Report.
 */
object EnhancementDiagnostics {
    const val FILE_NAME = "effect_notices.json"
    private const val TAG = "TessellaDiag"

    enum class NoticeId(val key: String) {
        FPS_UNLOCK_ZERO_REJECTED("fps_unlock_zero_rejected"),
        FPS_UNLOCK_GAME_CAP_30("fps_unlock_game_cap_30"),
        FPS_UNLOCK_GAME_CAP_60("fps_unlock_game_cap_60"),
        TARGET_FPS_ABOVE_60_LOCKED("target_fps_above_60_locked"),
        MSAA_FALLBACK("msaa_fallback"),
        MSAA_BYPASSED("msaa_bypassed"),
        MSAA_OVERWRITTEN_BY_POST("msaa_overwritten_by_post"),
        ANISO_REJECTED("aniso_rejected"),
        ANISO_NO_EFFECT("aniso_no_effect"),
        IMAGE_ES1_BLOCKED("image_es1_blocked"),
        IMAGE_FAILED("image_failed"),
        IMAGE_NO_EFFECT("image_no_effect"),
        ENGINE_NATIVE_64BIT("engine_native_64bit"),
        AOT_STATIC_ZERO_BLOCKS("aot_static_zero_blocks"),
        AOT_HYBRID_WARMING_UP("aot_hybrid_warming_up"),
        ;

        companion object {
            fun fromKey(key: String?): NoticeId? = entries.firstOrNull { it.key == key }
        }
    }

    data class EffectNotice(
        val id: NoticeId,
        val intArg: Int = 0,
    )

    data class DiagnosticInput(
        val swapCount: Int = 0,
        val measuredFps: Double = 0.0,
        val swapIntervalApplied: Int = -1,
        val swapIntervalZeroRejected: Boolean = false,
        val msaaRequested: Int = 0,
        val msaaApplied: Boolean = false,
        val msaaFallback: Boolean = false,
        val anisotropyRequested: Int = 0,
        val anisotropyAppliedCount: Int = 0,
        val anisotropyRejected: Boolean = false,
        val imageModeRequested: Int = GuestImage.MODE_OFF,
        val imageApplied: Boolean = false,
        val imageEs1Blocked: Boolean = false,
        val imageFailed: Boolean = false,
        val fpsUnlockedRequested: Boolean = false,
        val targetFpsRequested: Int = 0,
        val refreshRateRequested: Int = GuestScreen.AUTO_RATE,
        val panelMaxHz: Int = 60,
        val executionMode: ExecutionMode = ExecutionMode.DYNAMIC_JIT,
        val nativeHost: Boolean = false,
        val precompiledBlocks: Long = 0L,
        val fallbackJitBlocks: Long = 0L,
    )

    /** Pure rule evaluation over collected native + engine telemetry. */
    fun evaluate(input: DiagnosticInput): List<EffectNotice> {
        val notices = ArrayList<EffectNotice>(4)

        // 1. Execution engine (JIT / Hybrid AOT / Full Static AOT)
        if (input.nativeHost) {
            notices += EffectNotice(NoticeId.ENGINE_NATIVE_64BIT)
        } else if (input.swapCount >= 30) {
            when (input.executionMode) {
                ExecutionMode.STATIC_RECOMP_FULL -> {
                    if (input.precompiledBlocks <= 0L) {
                        notices += EffectNotice(NoticeId.AOT_STATIC_ZERO_BLOCKS)
                    }
                }
                ExecutionMode.HYBRID_AUTO -> {
                    if (input.precompiledBlocks <= 0L && input.fallbackJitBlocks > 0L) {
                        notices += EffectNotice(NoticeId.AOT_HYBRID_WARMING_UP)
                    }
                }
                ExecutionMode.DYNAMIC_JIT -> Unit
            }
        }

        // 2. FPS Unlock & Target FPS
        if (input.fpsUnlockedRequested && input.targetFpsRequested <= 0) {
            if (input.swapIntervalZeroRejected) {
                notices += EffectNotice(NoticeId.FPS_UNLOCK_ZERO_REJECTED)
            } else if (input.swapCount >= 90 && input.measuredFps > 1.0) {
                val effectiveCapHz = if (input.refreshRateRequested > GuestScreen.AUTO_RATE) {
                    input.refreshRateRequested
                } else {
                    input.panelMaxHz
                }
                when {
                    input.measuredFps <= 32.5 -> {
                        notices += EffectNotice(NoticeId.FPS_UNLOCK_GAME_CAP_30, input.measuredFps.toInt())
                    }
                    input.measuredFps <= 62.5 && effectiveCapHz >= 75 -> {
                        notices += EffectNotice(NoticeId.FPS_UNLOCK_GAME_CAP_60, input.measuredFps.toInt())
                    }
                }
            }
        }
        if (input.targetFpsRequested > 60 && !input.fpsUnlockedRequested &&
            input.refreshRateRequested == GuestScreen.AUTO_RATE &&
            input.swapCount >= 90 && input.measuredFps in 1.0..62.5
        ) {
            notices += EffectNotice(NoticeId.TARGET_FPS_ABOVE_60_LOCKED, input.targetFpsRequested)
        }

        // 3. MSAA
        if (input.msaaRequested > 1 && input.swapCount >= 30) {
            when {
                input.msaaFallback && !input.msaaApplied -> {
                    notices += EffectNotice(NoticeId.MSAA_FALLBACK, input.msaaRequested)
                }
                !input.msaaApplied -> {
                    notices += EffectNotice(NoticeId.MSAA_BYPASSED, input.msaaRequested)
                }
                input.imageModeRequested != GuestImage.MODE_OFF && input.imageApplied -> {
                    notices += EffectNotice(NoticeId.MSAA_OVERWRITTEN_BY_POST, input.msaaRequested)
                }
            }
        }

        // 4. Anisotropic filtering
        if (input.anisotropyRequested > 1 && input.swapCount >= 60) {
            when {
                input.anisotropyRejected && input.anisotropyAppliedCount <= 0 -> {
                    notices += EffectNotice(NoticeId.ANISO_REJECTED, input.anisotropyRequested)
                }
                input.anisotropyAppliedCount <= 0 -> {
                    notices += EffectNotice(NoticeId.ANISO_NO_EFFECT, input.anisotropyRequested)
                }
            }
        }

        // 5. Post-processing (CAS Sharpen / SMAA)
        if (input.imageModeRequested != GuestImage.MODE_OFF && input.swapCount >= 30 && !input.imageApplied) {
            when {
                input.imageEs1Blocked -> notices += EffectNotice(NoticeId.IMAGE_ES1_BLOCKED)
                input.imageFailed -> notices += EffectNotice(NoticeId.IMAGE_FAILED)
                else -> notices += EffectNotice(NoticeId.IMAGE_NO_EFFECT)
            }
        }

        return notices
    }

    /** Collects live native + engine telemetry from the running `:guest` process. */
    fun collectLive(
        context: Context,
        packageName: String,
        nativeHost: Boolean,
    ): List<EffectNotice> {
        val raw = runCatching { GuestNatives.enhancementDiagnostics() }.getOrNull()
        val stats = runCatching {
            SessionStats.parseStats(TessellaNative.statsJson())
        }.getOrNull()
        val diag = DiagnosticInput(
            swapCount = raw?.getOrNull(0) ?: 0,
            measuredFps = (raw?.getOrNull(1) ?: 0) / 10.0,
            swapIntervalApplied = raw?.getOrNull(3) ?: -1,
            swapIntervalZeroRejected = (raw?.getOrNull(4) ?: 0) != 0,
            msaaRequested = GuestScreen.msaa(context, packageName),
            msaaApplied = (raw?.getOrNull(5) ?: 0) != 0,
            msaaFallback = (raw?.getOrNull(6) ?: 0) != 0,
            anisotropyRequested = GuestScreen.anisotropy(context, packageName),
            anisotropyAppliedCount = raw?.getOrNull(7) ?: 0,
            anisotropyRejected = (raw?.getOrNull(8) ?: 0) != 0,
            imageModeRequested = GuestImage.mode(context, packageName),
            imageApplied = (raw?.getOrNull(9) ?: 0) != 0,
            imageEs1Blocked = (raw?.getOrNull(10) ?: 0) != 0,
            imageFailed = (raw?.getOrNull(11) ?: 0) != 0,
            fpsUnlockedRequested = GuestScreen.fpsUnlocked(context, packageName),
            targetFpsRequested = GuestScreen.targetFps(context, packageName),
            refreshRateRequested = GuestScreen.refreshRate(context, packageName),
            panelMaxHz = GuestScreen.maxPanelRefreshRate(context),
            executionMode = TessellaSession.lastMode,
            nativeHost = nativeHost,
            precompiledBlocks = stats?.precompiledBlocks ?: 0L,
            fallbackJitBlocks = stats?.fallbackJitBlocks ?: 0L,
        )
        return evaluate(diag)
    }

    fun format(context: Context, notice: EffectNotice): String = when (notice.id) {
        NoticeId.FPS_UNLOCK_ZERO_REJECTED -> context.getString(R.string.notice_fps_unlock_zero_rejected)
        NoticeId.FPS_UNLOCK_GAME_CAP_30 -> context.getString(R.string.notice_fps_unlock_cap_30, notice.intArg.coerceAtLeast(1))
        NoticeId.FPS_UNLOCK_GAME_CAP_60 -> context.getString(R.string.notice_fps_unlock_cap_60, notice.intArg.coerceAtLeast(1))
        NoticeId.TARGET_FPS_ABOVE_60_LOCKED -> context.getString(R.string.notice_target_fps_locked, notice.intArg)
        NoticeId.MSAA_FALLBACK -> context.getString(R.string.notice_msaa_fallback, notice.intArg)
        NoticeId.MSAA_BYPASSED -> context.getString(R.string.notice_msaa_bypassed, notice.intArg)
        NoticeId.MSAA_OVERWRITTEN_BY_POST -> context.getString(R.string.notice_msaa_overwritten_by_post, notice.intArg)
        NoticeId.ANISO_REJECTED -> context.getString(R.string.notice_aniso_rejected, notice.intArg)
        NoticeId.ANISO_NO_EFFECT -> context.getString(R.string.notice_aniso_no_effect, notice.intArg)
        NoticeId.IMAGE_ES1_BLOCKED -> context.getString(R.string.notice_image_es1_blocked)
        NoticeId.IMAGE_FAILED -> context.getString(R.string.notice_image_failed)
        NoticeId.IMAGE_NO_EFFECT -> context.getString(R.string.notice_image_no_effect)
        NoticeId.ENGINE_NATIVE_64BIT -> context.getString(R.string.notice_engine_native_64bit)
        NoticeId.AOT_STATIC_ZERO_BLOCKS -> context.getString(R.string.notice_aot_static_zero_blocks)
        NoticeId.AOT_HYBRID_WARMING_UP -> context.getString(R.string.notice_aot_hybrid_warming_up)
    }

    fun toJson(notices: List<EffectNotice>): String = buildString {
        append("{\"schema\":\"tessella-effect-notices/1\",\"notices\":[")
        notices.forEachIndexed { idx, item ->
            if (idx > 0) append(',')
            append("{\"id\":\"").append(item.id.key).append("\",\"arg\":").append(item.intArg).append('}')
        }
        append("]}")
    }

    fun parseJson(json: String): List<EffectNotice> {
        val root = MiniJson.parse(json) as? Map<*, *> ?: return emptyList()
        val list = root["notices"] as? List<*> ?: return emptyList()
        val out = ArrayList<EffectNotice>(list.size)
        for (item in list) {
            val map = item as? Map<*, *> ?: continue
            val id = NoticeId.fromKey(map["id"] as? String) ?: continue
            val arg = when (val v = map["arg"]) {
                is Long -> v.toInt()
                is Double -> v.toInt()
                is Int -> v
                else -> 0
            }
            out += EffectNotice(id, arg)
        }
        return out
    }

    fun save(cacheDir: File, notices: List<EffectNotice>) {
        runCatching {
            cacheDir.mkdirs()
            val file = File(cacheDir, FILE_NAME)
            val tmp = File(cacheDir, "$FILE_NAME.tmp")
            tmp.writeText(toJson(notices))
            if (!tmp.renameTo(file)) {
                file.writeText(toJson(notices))
                tmp.delete()
            }
        }.onFailure { TessellaLog.w(TAG, "save effect notices failed: $it") }
    }

    fun load(cacheDir: File): List<EffectNotice> {
        val file = File(cacheDir, FILE_NAME)
        if (!file.isFile) return emptyList()
        return runCatching { parseJson(file.readText()) }.getOrDefault(emptyList())
    }
}
