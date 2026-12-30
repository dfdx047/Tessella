// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.BroadcastReceiver
import android.os.Bundle

/**
 * Null-safe wrappers for [BroadcastReceiver.PendingResult] methods invoked by
 * guest code.
 *
 * When a container dispatches a guest's static manifest `BroadcastReceiver`
 * in-process (e.g. Firebase/GCM/WorkManager receivers calling `goAsync()`),
 * platform hidden-API restrictions or changed `PendingResult` constructors on
 * newer Android versions can cause `goAsync()` to return `null`. Guarding calls
 * on `PendingResult` keeps background worker threads from crashing the guest
 * with a `NullPointerException` on any Android version.
 */
object GuestBroadcast {
    @JvmStatic
    fun finish(pending: BroadcastReceiver.PendingResult?) {
        if (pending == null) return
        runCatching { pending.finish() }
    }

    @JvmStatic
    fun abortBroadcast(pending: BroadcastReceiver.PendingResult?) {
        if (pending == null) return
        runCatching { pending.abortBroadcast() }
    }

    @JvmStatic
    fun clearAbortBroadcast(pending: BroadcastReceiver.PendingResult?) {
        if (pending == null) return
        runCatching { pending.clearAbortBroadcast() }
    }

    @JvmStatic
    fun setResultCode(pending: BroadcastReceiver.PendingResult?, code: Int) {
        if (pending == null) return
        runCatching { pending.resultCode = code }
    }

    @JvmStatic
    fun setResultData(pending: BroadcastReceiver.PendingResult?, data: String?) {
        if (pending == null) return
        runCatching { pending.resultData = data }
    }

    @JvmStatic
    fun setResultExtras(pending: BroadcastReceiver.PendingResult?, extras: Bundle?) {
        if (pending == null) return
        runCatching { pending.setResultExtras(extras) }
    }
}
