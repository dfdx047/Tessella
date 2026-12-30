// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import dev.tessella.runtime.GuestImage
import dev.tessella.runtime.GuestScreen
import dev.tessella.engine.EnhancementDiagnostics.DiagnosticInput
import dev.tessella.engine.EnhancementDiagnostics.EffectNotice
import dev.tessella.engine.EnhancementDiagnostics.NoticeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EnhancementDiagnosticsTest {

    @Test
    fun unlockedFpsRunningAbove60ProducesNoFpsNotice() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 300,
                measuredFps = 118.4,
                swapIntervalApplied = 0,
                fpsUnlockedRequested = true,
                panelMaxHz = 120,
            ),
        )
        assertTrue("Expected no notices when unlocked FPS actually hits 118 FPS, got $notices", notices.isEmpty())
    }

    @Test
    fun unlockedFpsStuckAt30ReportsInternal30Cap() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 150,
                measuredFps = 30.1,
                swapIntervalApplied = 0,
                fpsUnlockedRequested = true,
                panelMaxHz = 120,
            ),
        )
        assertEquals(listOf(EffectNotice(NoticeId.FPS_UNLOCK_GAME_CAP_30, 30)), notices)
    }

    @Test
    fun unlockedFpsStuckAt60On120HzPanelReportsInternal60Cap() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 180,
                measuredFps = 60.0,
                swapIntervalApplied = 0,
                fpsUnlockedRequested = true,
                panelMaxHz = 120,
            ),
        )
        assertEquals(listOf(EffectNotice(NoticeId.FPS_UNLOCK_GAME_CAP_60, 60)), notices)
    }

    @Test
    fun unlockedFpsAt60On60HzPanelDoesNotWarnFalsePositive() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 180,
                measuredFps = 60.0,
                swapIntervalApplied = 0,
                fpsUnlockedRequested = true,
                panelMaxHz = 60,
            ),
        )
        assertTrue(notices.isEmpty())
    }

    @Test
    fun swapIntervalZeroRejectedWarnsImmediately() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 10,
                swapIntervalZeroRejected = true,
                fpsUnlockedRequested = true,
                panelMaxHz = 120,
            ),
        )
        assertEquals(listOf(EffectNotice(NoticeId.FPS_UNLOCK_ZERO_REJECTED)), notices)
    }

    @Test
    fun targetFpsAbove60WithoutUnlockOrRefreshRateWarns() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 120,
                measuredFps = 59.9,
                fpsUnlockedRequested = false,
                targetFpsRequested = 120,
                refreshRateRequested = GuestScreen.AUTO_RATE,
                panelMaxHz = 120,
            ),
        )
        assertEquals(listOf(EffectNotice(NoticeId.TARGET_FPS_ABOVE_60_LOCKED, 120)), notices)
    }

    @Test
    fun msaaAnisoImageAndAotNoEffectCasesAreReported() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 100,
                msaaRequested = 4,
                msaaApplied = false,
                msaaFallback = true,
                anisotropyRequested = 16,
                anisotropyAppliedCount = 0,
                anisotropyRejected = false,
                imageModeRequested = GuestImage.MODE_SMAA,
                imageApplied = false,
                imageEs1Blocked = true,
                executionMode = ExecutionMode.STATIC_RECOMP_FULL,
                precompiledBlocks = 0L,
                fallbackJitBlocks = 200L,
            ),
        )
        assertEquals(
            listOf(
                EffectNotice(NoticeId.AOT_STATIC_ZERO_BLOCKS),
                EffectNotice(NoticeId.MSAA_FALLBACK, 4),
                EffectNotice(NoticeId.ANISO_NO_EFFECT, 16),
                EffectNotice(NoticeId.IMAGE_ES1_BLOCKED),
            ),
            notices,
        )
    }

    @Test
    fun native64BitGameReportsEngineNoEffect() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 60,
                executionMode = ExecutionMode.HYBRID_AUTO,
                nativeHost = true,
            ),
        )
        assertEquals(listOf(EffectNotice(NoticeId.ENGINE_NATIVE_64BIT)), notices)
    }

    @Test
    fun hybridFirstRunReportsWarmupNotice() {
        val notices = EnhancementDiagnostics.evaluate(
            DiagnosticInput(
                swapCount = 60,
                executionMode = ExecutionMode.HYBRID_AUTO,
                precompiledBlocks = 0L,
                fallbackJitBlocks = 55L,
            ),
        )
        assertEquals(listOf(EffectNotice(NoticeId.AOT_HYBRID_WARMING_UP)), notices)
    }

    @Test
    fun jsonPersistenceRoundTripsCleanly() {
        val dir = java.nio.file.Files.createTempDirectory("tessella-diag-test").toFile()
        try {
            val expected = listOf(
                EffectNotice(NoticeId.FPS_UNLOCK_GAME_CAP_30, 30),
                EffectNotice(NoticeId.ANISO_REJECTED, 8),
                EffectNotice(NoticeId.AOT_STATIC_ZERO_BLOCKS, 0),
            )
            EnhancementDiagnostics.save(dir, expected)
            val loaded = EnhancementDiagnostics.load(dir)
            assertEquals(expected, loaded)
        } finally {
            dir.deleteRecursively()
        }
    }
}
