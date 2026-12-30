// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.monitor

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import dev.tessella.runtime.GuestNatives
import java.io.File
import kotlin.math.abs

data class HardwareMetrics(
    val fps: Float = 0f,
    val frametimeMs: Float = 0f,
    val cpuPercent: Float? = null,
    val gpuPercent: Int? = null,
    val gpuClockMhz: Int? = null,
    val ramUsedMb: Int? = null,
    val batteryPercent: Int? = null,
    val batteryTempC: Float? = null,
    val powerWatts: Float? = null,
    val thermalStatus: Int = PowerManager.THERMAL_STATUS_NONE,
    val thermalHeadroom: Float? = null,
)

/** Computes FPS and average frametime (ms) from swap deltas over wall-clock milliseconds. */
fun computeFpsAndFrametime(deltaSwaps: Long, deltaMs: Long): Pair<Float, Float> {
    if (deltaSwaps <= 0L || deltaMs <= 0L) return 0f to 0f
    val fps = ((deltaSwaps.toDouble() * 1000.0) / deltaMs.toDouble()).toFloat()
    val frametimeMs = (deltaMs.toDouble() / deltaSwaps.toDouble()).toFloat()
    return fps to frametimeMs
}

/**
 * Extracts `utime + stime` clock ticks (fields 14 and 15) from `/proc/self/stat`.
 * Finds the last `')'` to stay immune to process names containing spaces or parentheses.
 */
fun parseProcSelfStatTicks(statLine: String): Long? {
    val rparen = statLine.lastIndexOf(')')
    if (rparen < 0 || rparen + 1 >= statLine.length) return null
    val tokens = statLine.substring(rparen + 1).trim().split(WHITESPACE_REGEX)
    // Field 3 ('state') is index 0 after ')'; fields 14 ('utime') and 15 ('stime') are 11 and 12.
    if (tokens.size <= 12) return null
    val utime = tokens[11].toLongOrNull() ?: return null
    val stime = tokens[12].toLongOrNull() ?: return null
    return utime + stime
}

/** Computes normalized process CPU utilization in `[0f, 100f]` across all online cores. */
fun computeProcessCpuPercent(
    deltaTicks: Long,
    deltaWallMs: Long,
    ticksPerSec: Long,
    cpuCores: Int,
): Float? {
    if (deltaTicks < 0L || deltaWallMs <= 0L || ticksPerSec <= 0L || cpuCores <= 0) return null
    val cpuSeconds = deltaTicks.toDouble() / ticksPerSec.toDouble()
    val capacitySeconds = (deltaWallMs.toDouble() / 1000.0) * cpuCores.toDouble()
    if (capacitySeconds <= 0.0) return null
    return ((cpuSeconds / capacitySeconds) * 100.0).toFloat().coerceIn(0f, 100f)
}

/** Parses Adreno `/sys/class/kgsl/kgsl-3d0/gpubusy` formatted as `"<busy> <total>"`. */
fun parseKgslGpuBusy(line: String): Int? {
    val parts = line.trim().split(WHITESPACE_REGEX)
    if (parts.size < 2) return null
    val busy = parts[0].toLongOrNull() ?: return null
    val total = parts[1].toLongOrNull() ?: return null
    if (busy < 0L || total <= 0L) return null
    return ((busy * 100L) / total).toInt().coerceIn(0, 100)
}

/** Parses a single integer percentage (e.g., Mali `utilisation` or KGSL `"42 %"`), clamped to `0..100`. */
fun parseSingleIntPercent(line: String): Int? =
    line.trim().removeSuffix("%").trim().toIntOrNull()?.coerceIn(0, 100)

/** Parses `/proc/self/statm` RSS pages (field index 1) into MiB. */
fun parseProcSelfStatmRssMb(statmLine: String, pageSizeBytes: Long = 4096L): Int? {
    if (pageSizeBytes <= 0L) return null
    val parts = statmLine.trim().split(WHITESPACE_REGEX)
    if (parts.size < 2) return null
    val rssPages = parts[1].toLongOrNull() ?: return null
    if (rssPages < 0L) return null
    return ((rssPages * pageSizeBytes) / (1024L * 1024L)).toInt()
}

private val WHITESPACE_REGEX = Regex("\\s+")

/**
 * Rootless hardware telemetry sampler designed for 500 ms polling on a background thread.
 * Probes GPU sysfs nodes once at startup and silently disables GPU reads if SELinux denies access.
 */
class HardwareTelemetrySampler(
    private val context: Context,
    private val swapCounter: () -> Long = { runCatching { GuestNatives.swapCount() }.getOrDefault(0L) },
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val statReader: () -> String? = { readFileOrNull("/proc/self/stat") },
    private val statmReader: () -> String? = { readFileOrNull("/proc/self/statm") },
    private val sysfsReader: (String) -> String? = ::readFileOrNull,
    private val kgslPath: String = "/sys/class/kgsl/kgsl-3d0/gpubusy",
    private val kgslPercentPath: String = "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
    private val kgslClockPath: String = "/sys/class/kgsl/kgsl-3d0/clock_mhz",
    private val maliPaths: List<String> = DEFAULT_MALI_PATHS,
) {
    private val ticksPerSec: Long = runCatching { Os.sysconf(OsConstants._SC_CLK_TCK) }
        .getOrDefault(100L)
        .takeIf { it > 0L } ?: 100L
    private val pageSizeBytes: Long = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }
        .getOrDefault(4096L)
        .takeIf { it > 0L } ?: 4096L
    private val cpuCores: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    private val batteryManager: BatteryManager? =
        runCatching { context.getSystemService(BatteryManager::class.java) }.getOrNull()
    private val powerManager: PowerManager? =
        runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()

    private var lastWallMs: Long = clockMs()
    private var lastSwaps: Long = swapCounter()
    private var lastCpuTicks: Long? = statReader()?.let(::parseProcSelfStatTicks)

    private var gpuProbed: Boolean = false
    private var gpuReader: (() -> Int?)? = null
    private var gpuClockProbed: Boolean = false
    private var gpuClockReadable: Boolean = false

    fun resetBaseline() {
        lastWallMs = clockMs()
        lastSwaps = swapCounter()
        lastCpuTicks = statReader()?.let(::parseProcSelfStatTicks)
    }

    fun sample(): HardwareMetrics {
        val nowMs = clockMs()
        val nowSwaps = swapCounter()
        val deltaMs = nowMs - lastWallMs
        val deltaSwaps = (nowSwaps - lastSwaps).coerceAtLeast(0L)
        val (fps, frametimeMs) = computeFpsAndFrametime(deltaSwaps, deltaMs)
        lastWallMs = nowMs
        lastSwaps = nowSwaps

        val nowTicks = statReader()?.let(::parseProcSelfStatTicks)
        val cpuPercent = if (nowTicks != null && lastCpuTicks != null) {
            computeProcessCpuPercent(nowTicks - lastCpuTicks!!, deltaMs, ticksPerSec, cpuCores)
        } else {
            null
        }
        if (nowTicks != null) {
            lastCpuTicks = nowTicks
        }

        val gpuPercent = readGpuPercentOpportunistic()
        val gpuClockMhz = readGpuClockMhzOpportunistic()
        val ramUsedMb = statmReader()?.let { parseProcSelfStatmRssMb(it, pageSizeBytes) }
        val (batteryPercent, batteryTempC, powerWatts) = readBatterySnapshot()
        val (thermalStatus, thermalHeadroom) = readThermalSnapshot()

        return HardwareMetrics(
            fps = fps,
            frametimeMs = frametimeMs,
            cpuPercent = cpuPercent,
            gpuPercent = gpuPercent,
            gpuClockMhz = gpuClockMhz,
            ramUsedMb = ramUsedMb,
            batteryPercent = batteryPercent,
            batteryTempC = batteryTempC,
            powerWatts = powerWatts,
            thermalStatus = thermalStatus,
            thermalHeadroom = thermalHeadroom,
        )
    }

    private fun readGpuPercentOpportunistic(): Int? {
        if (!gpuProbed) {
            gpuProbed = true
            val kgslSample = sysfsReader(kgslPath)
            if (kgslSample != null) {
                gpuReader = {
                    sysfsReader(kgslPath)?.let(::parseKgslGpuBusy)
                        ?: sysfsReader(kgslPercentPath)?.let(::parseSingleIntPercent)
                }
                return parseKgslGpuBusy(kgslSample)
            }
            val kgslPctSample = sysfsReader(kgslPercentPath)
            if (kgslPctSample != null) {
                gpuReader = { sysfsReader(kgslPercentPath)?.let(::parseSingleIntPercent) }
                return parseSingleIntPercent(kgslPctSample)
            }
            for (path in maliPaths) {
                val maliSample = sysfsReader(path)
                if (maliSample != null) {
                    gpuReader = { sysfsReader(path)?.let(::parseSingleIntPercent) }
                    return parseSingleIntPercent(maliSample)
                }
            }
            gpuReader = null
            return null
        }
        return gpuReader?.invoke()
    }

    private fun readGpuClockMhzOpportunistic(): Int? {
        if (!gpuClockProbed) {
            gpuClockProbed = true
            val first = sysfsReader(kgslClockPath)?.trim()?.toIntOrNull()?.takeIf { it > 0 }
            gpuClockReadable = first != null
            return first
        }
        if (!gpuClockReadable) return null
        return sysfsReader(kgslClockPath)?.trim()?.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun readBatterySnapshot(): Triple<Int?, Float?, Float?> {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else null

        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (tempTenths != Int.MIN_VALUE && tempTenths > -500 && tempTenths < 1500) {
            tempTenths / 10f
        } else {
            null
        }

        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val currentRaw = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull() ?: Int.MIN_VALUE
        val watts = if (voltageMv > 0 && currentRaw != Int.MIN_VALUE && currentRaw != 0) {
            val volts = voltageMv / 1000f
            // Standard Android BATTERY_PROPERTY_CURRENT_NOW is in microamperes; guard rare mA HALs.
            val amps = if (abs(currentRaw) >= 10_000) abs(currentRaw) / 1_000_000f else abs(currentRaw) / 1_000f
            (volts * amps).coerceIn(0f, 120f)
        } else {
            null
        }
        return Triple(percent, tempC, watts)
    }

    private fun readThermalSnapshot(): Pair<Int, Float?> {
        val pm = powerManager ?: return PowerManager.THERMAL_STATUS_NONE to null
        val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { pm.currentThermalStatus }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }
        val headroom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { pm.getThermalHeadroom(10) }
                .getOrNull()
                ?.takeIf { it.isFinite() && it >= 0f }
        } else {
            null
        }
        return status to headroom
    }

    companion object {
        val DEFAULT_MALI_PATHS = listOf(
            "/sys/class/misc/mali0/device/utilisation",
            "/sys/devices/platform/mali0/utilisation",
        )

        private fun readFileOrNull(path: String): String? = runCatching {
            File(path).bufferedReader().use { it.readLine() }
        }.getOrNull()
    }
}
