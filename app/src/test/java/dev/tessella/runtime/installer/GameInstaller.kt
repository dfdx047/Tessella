// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime.installer

/**
 * Test stand-in whose runtime class name ends with `.installer.GameInstaller`,
 * matching [dev.tessella.runtime.GuestLicense.drmNativeStart]'s installer lookup.
 */
class GameInstaller {
    var packageNameValue = "com.example.game"
    var finished = false
    var startedIntent: android.content.Intent? = null
    var startActivityCount = 0
    @JvmField
    var mResultCode = 0
    val callOrder = mutableListOf<String>()

    @Suppress("unused")
    fun getPackageName(): String = packageNameValue

    @Suppress("unused")
    fun startActivity(intent: android.content.Intent?) {
        startedIntent = intent
        startActivityCount++
        callOrder += "startActivity"
    }

    @Suppress("unused")
    fun setResult(resultCode: Int) {
        mResultCode = resultCode
        callOrder += "setResult($resultCode)"
    }

    @Suppress("unused")
    fun finish() {
        finished = true
        callOrder += "finish"
    }

    companion object {
        @JvmField
        var sbStarted = false
    }
}
