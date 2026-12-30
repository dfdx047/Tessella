// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.os.Looper

/**
 * Prevents legacy guest activities from triggering an ANR by sleeping for
 * seconds on the Android main UI thread.
 *
 * Many Android 2.x/4.x titles call `Thread.sleep(5000)` synchronously inside
 * `SplashActivity.onCreate()`. Modern Android releases enforce a strict 5-second
 * main-thread ANR watchdog, causing the system "App isn't responding" dialog to
 * interrupt startup. Background threads are passed straight through untouched;
 * only long sleeps on the main Looper thread are capped.
 */
object GuestSleep {
    private const val TAG = "Tessella"

    /** Maximum single sleep duration allowed on the Android main UI thread. */
    internal const val MAX_MAIN_THREAD_SLEEP_MS = 250L

    /** Threshold above which a main-thread sleep is clamped to avoid ANR. */
    internal const val CLAMP_THRESHOLD_MS = 400L

    @Volatile
    private var loggedClamp = false

    internal fun clampDuration(millis: Long, isMainThread: Boolean): Long {
        if (!isMainThread || millis <= CLAMP_THRESHOLD_MS) return millis
        return MAX_MAIN_THREAD_SLEEP_MS
    }

    private fun isMainThread(): Boolean {
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull() ?: return false
        return Thread.currentThread() === mainLooper.thread
    }

    @JvmStatic
    @Throws(InterruptedException::class)
    fun sleep(millis: Long) {
        val main = isMainThread()
        val effective = clampDuration(millis, main)
        if (effective != millis && !loggedClamp) {
            loggedClamp = true
            TessellaLog.i(TAG, "sleep: clamped main-thread Thread.sleep(${millis}ms) -> ${effective}ms")
        }
        Thread.sleep(effective)
    }

    @JvmStatic
    @Throws(InterruptedException::class)
    fun sleep(millis: Long, nanos: Int) {
        val main = isMainThread()
        val effective = clampDuration(millis, main)
        if (effective != millis) {
            if (!loggedClamp) {
                loggedClamp = true
                TessellaLog.i(TAG, "sleep: clamped main-thread Thread.sleep(${millis}ms) -> ${effective}ms")
            }
            Thread.sleep(effective, 0)
            return
        }
        Thread.sleep(millis, nanos)
    }
}
