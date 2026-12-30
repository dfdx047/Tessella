// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for rootless hardware telemetry parsing, single-probe GPU sysfs fallback,
 * FPS/frametime math, and safe overlay drag coordinate clamping.
 */
class HardwareTelemetryTest {

    @Test
    fun fpsAndFrametimeMathHandlesValidAndEdgeDeltas() {
        val (fps60, ms60) = computeFpsAndFrametime(deltaSwaps = 30L, deltaMs = 500L)
        assertEquals(60f, fps60, 0.01f)
        assertEquals(16.6667f, ms60, 0.01f)

        val (fpsZero, msZero) = computeFpsAndFrametime(deltaSwaps = 0L, deltaMs = 500L)
        assertEquals(0f, fpsZero, 0.0001f)
        assertEquals(0f, msZero, 0.0001f)

        val (fpsNeg, msNeg) = computeFpsAndFrametime(deltaSwaps = 10L, deltaMs = 0L)
        assertEquals(0f, fpsNeg, 0.0001f)
        assertEquals(0f, msNeg, 0.0001f)
    }

    @Test
    fun procSelfStatParsesUtimePlusStimeEvenWithSpacesAndParensInComm() {
        // pid (comm with ) spaces) state ppid pgrp session tty_nr tpgid flags minflt cminflt majflt cmajflt utime stime ...
        val line = "4210 (dev.tessella.runtime: (guest 1)) R 100 4210 4210 0 -1 4194304 123 0 5 0 250 75 0 0 20 0 4"
        assertEquals(325L, parseProcSelfStatTicks(line))
        assertNull(parseProcSelfStatTicks("malformed without rparen"))
        assertNull(parseProcSelfStatTicks("4210 (short) R 1 2 3"))
    }

    @Test
    fun processCpuPercentNormalizesAndClamps() {
        // 100 ticks at 100 Hz = 1.0 CPU-second over 500 ms on 4 cores = 1.0 / (0.5 * 4) = 50%
        assertEquals(50f, computeProcessCpuPercent(100L, 500L, 100L, 4)!!, 0.01f)
        // Clamped to 100% if kernel counters jump
        assertEquals(100f, computeProcessCpuPercent(1000L, 500L, 100L, 4)!!, 0.01f)
        assertNull(computeProcessCpuPercent(-1L, 500L, 100L, 4))
        assertNull(computeProcessCpuPercent(10L, 0L, 100L, 4))
    }

    @Test
    fun sysfsGpuParsersHandleAdrenoMaliAndInvalidLines() {
        assertEquals(30, parseKgslGpuBusy("300 1000"))
        assertEquals(100, parseKgslGpuBusy("1500 1000"))
        assertNull(parseKgslGpuBusy("0 0"))
        assertNull(parseKgslGpuBusy("invalid"))

        assertEquals(64, parseSingleIntPercent(" 64\n"))
        assertEquals(42, parseSingleIntPercent("42 %"))
        assertEquals(100, parseSingleIntPercent("130"))
        assertEquals(0, parseSingleIntPercent("-5"))
        assertNull(parseSingleIntPercent("N/A"))

        assertEquals(128, parseProcSelfStatmRssMb("100000 32768 1000 10 0 5000 0", 4096L))
        assertNull(parseProcSelfStatmRssMb("malformed"))
    }

    @Test
    fun samplerProbesGpuSysfsOnceAndSilentlyDisablesWhenUnavailable() {
        var nowMs = 1000L
        var swaps = 100L
        var statTicks = 1000L
        var sysfsCalls = 0
        val sampler = HardwareTelemetrySampler(
            context = StubContext(),
            swapCounter = { swaps },
            clockMs = { nowMs },
            statReader = { "1 (guest) R 1 1 1 0 -1 0 0 0 0 0 $statTicks 0" },
            sysfsReader = {
                sysfsCalls++
                null // Simulate missing/SELinux-denied sysfs nodes
            },
        )

        // First sample probes KGSL + Mali paths once and records null GPU
        nowMs = 1500L
        swaps = 130L
        statTicks = 1040L
        val first = sampler.sample()
        assertEquals(60f, first.fps, 0.01f)
        assertEquals(16.67f, first.frametimeMs, 0.05f)
        assertNull(first.gpuPercent)
        assertNull(first.gpuClockMhz)
        val probeCallCount = sysfsCalls
        assertEquals(3 + HardwareTelemetrySampler.DEFAULT_MALI_PATHS.size, probeCallCount)

        // Subsequent samples must not retry missing/blocked sysfs files (0 additional reads)
        nowMs = 2000L
        swaps = 145L
        val second = sampler.sample()
        assertEquals(30f, second.fps, 0.01f)
        assertNull(second.gpuPercent)
        assertNull(second.gpuClockMhz)
        assertEquals(probeCallCount, sysfsCalls)
    }

    @Test
    fun samplerReadsKgslAndMaliWhenSysfsIsReadable() {
        var nowMs = 1000L
        var swaps = 0L
        val adrenoSampler = HardwareTelemetrySampler(
            context = StubContext(),
            swapCounter = { swaps },
            clockMs = { nowMs },
            statReader = { null },
            statmReader = { "200000 65536 1000 10 0 5000 0" },
            sysfsReader = { path ->
                when {
                    path.endsWith("gpubusy") -> "420 1000"
                    path.endsWith("clock_mhz") -> "1050\n"
                    else -> null
                }
            },
        )
        nowMs = 1500L
        swaps = 30L
        val adrenoSample = adrenoSampler.sample()
        assertEquals(42, adrenoSample.gpuPercent)
        assertEquals(1050, adrenoSample.gpuClockMhz)
        assertEquals(256, adrenoSample.ramUsedMb)

        val maliSampler = HardwareTelemetrySampler(
            context = StubContext(),
            swapCounter = { swaps },
            clockMs = { nowMs },
            statReader = { null },
            sysfsReader = { path -> if (path.contains("mali0")) "78\n" else null },
        )
        nowMs = 2000L
        swaps = 60L
        assertEquals(78, maliSampler.sample().gpuPercent)
    }

    @Test
    fun overlayClampingRespectsCutoutInsetsAndRoundTripsFractions() {
        val cw = 1920
        val ch = 1080
        val ow = 320
        val oh = 48
        val (inL, inT, inR, inB) = listOf(80, 32, 40, 24)

        val (minX, minY) = clampOverlayOffsetPx(-100f, -50f, cw, ch, ow, oh, inL, inT, inR, inB)
        assertEquals(80f, minX, 0.01f)
        assertEquals(32f, minY, 0.01f)

        val (maxX, maxY) = clampOverlayOffsetPx(3000f, 3000f, cw, ch, ow, oh, inL, inT, inR, inB)
        assertEquals((cw - inR - ow).toFloat(), maxX, 0.01f)
        assertEquals((ch - inB - oh).toFloat(), maxY, 0.01f)

        val (fx, fy) = offsetToFractions(600f, 400f, cw, ch, ow, oh, inL, inT, inR, inB)
        val (rx, ry) = fractionsToOffset(fx, fy, cw, ch, ow, oh, inL, inT, inR, inB)
        assertEquals(600f, rx, 0.1f)
        assertEquals(400f, ry, 0.1f)
    }
}

private class StubContext : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this
    override fun getSystemService(name: String): Any? = null
    override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? = null
}
