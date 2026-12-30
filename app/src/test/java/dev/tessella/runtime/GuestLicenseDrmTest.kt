// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.app.Activity
import android.content.Intent
import dev.tessella.runtime.installer.GameInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Behavioral contract tests for [GuestLicense] offline license/DRM resolution
 * and [GuestTask.moveTaskToBack].
 */
class GuestLicenseDrmTest {

    @Before
    fun resetState() {
        GuestLicense.resetForLaunch()
        GameInstaller.sbStarted = false
    }

    @Test
    fun publishedAllowCallbackReceivesPolicyLicensedWithoutErrors() {
        val callback = PublishedCallback()

        GuestLicense.checkAccess(null, callback)

        assertEquals(256, callback.allowCode)
        assertNull(callback.dontAllowCode)
        assertNull(callback.errorCode)
    }

    @Test
    fun obfuscatedNoArgPairPrefersNoArgOverCodedErrorSlot() {
        val callback = OverloadedObfuscatedCallback()

        GuestLicense.checkAccess(null, callback)

        assertTrue(callback.noArgAllowCalled)
        assertNull(callback.codedError)
    }

    @Test
    fun semanticValidCallbackWinsOverInvalidMethod() {
        val callback = SemanticGameloftCallback()

        GuestLicense.a(null, callback)

        assertTrue(callback.validCalled)
        assertFalse(callback.invalidCalled)
    }

    @Test
    fun codedOnlyLicensingCallbackFiresAllowNotError() {
        val callback = CodedOnlyCallback()

        GuestLicense.checkAccess(null, callback)

        assertEquals(256, callback.allowCode)
        assertNull(callback.errorCode)
    }

    @Test
    fun codedOnlyFallbackStaysInsideTheLicensingPackage() {
        val callback = PlainCodedCallback()

        GuestLicense.checkAccess(null, callback)

        assertNull(callback.allowCode)
    }

    @Test
    fun drmNativeStartMarksFiredOnceAndHandsOverToInstaller() {
        // Without a prior callback, drmNativeStart() marks drmStartFired=true
        // and exits safely; a subsequent call stays guarded until resetForLaunch().
        val callback = PublishedCallback()
        val installer = GameInstaller()
        val guardedCallback = InstallerCallback(installer)

        GuestLicense.drmNativeStart()
        GuestLicense.checkAccess(null, guardedCallback)
        GuestLicense.drmNativeStart()
        assertFalse(GameInstaller.sbStarted)
        assertFalse(installer.finished)

        // After resetForLaunch(), the callback's installer is picked up and
        // drmNativeStart() runs exactly once.
        GuestLicense.resetForLaunch()
        GuestLicense.checkAccess(null, callback)
        GuestLicense.checkAccess(null, guardedCallback)
        GuestLicense.drmNativeStart()
        assertTrue(GameInstaller.sbStarted)
        assertTrue(installer.finished)

        installer.finished = false
        GameInstaller.sbStarted = false
        GuestLicense.drmNativeStart()
        assertFalse(installer.finished)
        assertFalse(GameInstaller.sbStarted)
    }

    @Test
    fun skipInstallerPopulatesStaticInstanceRunsLicenseAndRespectsOneShot() {
        FakeInstaller.sbStarted = false
        FakeInstaller.m_sInstance = null
        val installer = FakeInstaller()

        GuestLicense.skipInstaller(FakeScreen(installer))

        assertTrue(installer.licenseRan)
        assertTrue(installer.started)
        assertEquals(installer, FakeInstaller.m_sInstance)

        // Second call in the same launch must not re-run.
        installer.licenseRan = false
        installer.started = false
        GuestLicense.skipInstaller(FakeScreen(installer))
        assertFalse(installer.licenseRan)
        assertFalse(installer.started)

        // After resetForLaunch(), if sbStarted is already true, startGame() is skipped.
        GuestLicense.resetForLaunch()
        FakeInstaller.sbStarted = true
        GuestLicense.skipInstaller(FakeScreen(installer))
        assertFalse(installer.licenseRan)
        assertFalse(installer.started)
    }

    @Test
    fun updateCheckBypassFiresLaunchTransitionOnceAndResetsOnRelaunch() {
        val installer = FakeUpdateCheckInstaller()
        installer.U = 3
        installer.o = false
        installer.u = true
        installer.l = 23

        GuestLicense.skipUpdateCheck(installer)
        installer.l = 99
        GuestLicense.skipUpdateCheck(installer)

        assertEquals(emptyList<Int>(), installer.codes)
        assertEquals(99, installer.l)
        assertEquals(0, installer.U)
        assertEquals(true, installer.o)
        assertEquals(false, installer.u)

        // resetForLaunch() must clear one-shot and log flags for the next launch.
        GuestLicense.drmConstString(null, 0)
        GuestLicense.drmBillingInit(null)
        GuestLicense.resetForLaunch()

        val loggedDrm = GuestLicense::class.java.getDeclaredField("drmStubbedLogged")
        loggedDrm.isAccessible = true
        val loggedBilling = GuestLicense::class.java.getDeclaredField("drmBillingLogged")
        loggedBilling.isAccessible = true
        assertFalse(loggedDrm.getBoolean(GuestLicense))
        assertFalse(loggedBilling.getBoolean(GuestLicense))

        GuestLicense.skipUpdateCheck(installer)
        assertEquals(21, installer.l)
    }

    @Test
    fun installerDialogSuppressionNeverFiresATransition() {
        val installer = FakeUpdateCheckInstaller()

        GuestLicense.skipInstallerDialog(installer, 0x7f03001c)
        GuestLicense.skipInstallerDialog(installer, 0x7f03002b)

        assertEquals(emptyList<Int>(), installer.codes)
    }

    @Test
    fun launchScreenIsForcedEvenWhenGuardFieldsAreMissing() {
        val installer = GuardlessInstaller()

        GuestLicense.skipUpdateCheck(installer)

        assertEquals(21, installer.l)
    }

    @Test
    fun skipUpdateCheckClearsStaticFocusFlagAndXCounterWhenUIsAbsent() {
        StaticFocusUpdateCheckInstaller.u = true
        val installer = StaticFocusUpdateCheckInstaller().apply {
            X = 5
            o = false
            l = 9
        }

        GuestLicense.skipUpdateCheck(installer)

        assertEquals(21, installer.l)
        assertEquals(0, installer.X)
        assertEquals(true, installer.o)
        assertEquals(false, StaticFocusUpdateCheckInstaller.u)
    }

    @Test
    fun skipInstallerRunsPatchedNativeStartOnceBeforeStartGame() {
        FakeNativeStartInstaller.reset()
        GuestLicense.nativeStartPatchedProbe = { false }
        val unpatched = FakeNativeStartInstaller()
        GuestLicense.skipInstaller(FakeNativeStartScreen(unpatched))
        assertEquals(listOf("b", "startGame"), unpatched.events)
        assertEquals(0, FakeNativeStartInstaller.nativeStartCalls)

        GuestLicense.resetForLaunch()
        FakeNativeStartInstaller.reset()
        GuestLicense.nativeStartPatchedProbe = { true }
        val patched = FakeNativeStartInstaller()
        GuestLicense.skipInstaller(FakeNativeStartScreen(patched))
        assertEquals(listOf("b", "nativeStart", "startGame"), patched.events)
        assertEquals(1, FakeNativeStartInstaller.nativeStartCalls)

        // drmNativeStart() in the same launch must not re-run nativeStart().
        GuestLicense.drmNativeStart()
        assertEquals(1, FakeNativeStartInstaller.nativeStartCalls)
    }

    @Test
    fun promoteStalledPromptToLaunchTransitionsTerminalPromptStatesOnly() {
        StaticFocusUpdateCheckInstaller.u = true
        val activeStep = StaticFocusUpdateCheckInstaller().apply {
            X = 2
            o = false
            l = 3
        }
        GuestLicense.promoteStalledPromptToLaunch(activeStep)
        assertEquals(3, activeStep.l)
        assertEquals(2, activeStep.X)
        assertEquals(false, activeStep.o)
        assertEquals(true, StaticFocusUpdateCheckInstaller.u)

        val stalledPrompt = StaticFocusUpdateCheckInstaller().apply {
            X = 4
            o = false
            l = 9
        }
        GuestLicense.promoteStalledPromptToLaunch(stalledPrompt)
        assertEquals(21, stalledPrompt.l)
        assertEquals(0, stalledPrompt.X)
        assertEquals(true, stalledPrompt.o)
        assertEquals(false, StaticFocusUpdateCheckInstaller.u)
    }

    @Test
    fun guestTaskMoveTaskToBackAbsorbsActivityAndDelegatesNonActivity() {
        val fakeNonActivity = FakeNonActivityTaskTarget(result = false)
        assertFalse(GuestTask.moveTaskToBack(fakeNonActivity, true))
        assertEquals(listOf(true), fakeNonActivity.calls)

        val fakeActivity = FakeActivity()
        assertTrue(GuestTask.moveTaskToBack(fakeActivity, true))
        assertTrue(GuestTask.moveTaskToBack(fakeActivity, false))
    }

    @Test
    fun resolveNativeStartTargetPrefersGl2JniActivityAndFallsBackToLauncher() {
        val nova = GuestLicense.resolveNativeStartTarget(
            packageName = "com.gameloft.android.ANMP.GloftN3HM",
            declaredActivities = listOf(
                "com.gameloft.android.ANMP.GloftN3HM.installer.GameInstaller",
                ".GL2JNIActivity",
            ),
            launchActivity = "com.gameloft.android.ANMP.GloftN3HM.installer.GameInstaller",
            installerClassName = "com.gameloft.android.ANMP.GloftN3HM.installer.GameInstaller",
        )
        assertEquals("com.gameloft.android.ANMP.GloftN3HM.GL2JNIActivity", nova)

        val mc3 = GuestLicense.resolveNativeStartTarget(
            packageName = "com.gameloft.android.ANMP.GloftM3HM",
            declaredActivities = listOf(
                "com.gameloft.android.ANMP.GloftM3HM.GloftM3HM",
                "com.gameloft.android.ANMP.GloftM3HM.installer.GameInstaller",
            ),
            launchActivity = ".GloftM3HM",
            installerClassName = "com.gameloft.android.ANMP.GloftM3HM.installer.GameInstaller",
        )
        assertEquals("com.gameloft.android.ANMP.GloftM3HM.GloftM3HM", mc3)

        val selfOnly = GuestLicense.resolveNativeStartTarget(
            packageName = "com.example.game",
            declaredActivities = listOf("com.example.game.installer.GameInstaller"),
            launchActivity = "com.example.game.installer.GameInstaller",
            installerClassName = "com.example.game.installer.GameInstaller",
        )
        assertNull(selfOnly)
    }

    @Test
    fun drmNativeStartLaunchesManifestTargetOrSkipsWhenAlreadyAlive() {
        val installer = GameInstaller().apply {
            packageNameValue = "com.gameloft.android.ANMP.GloftM3HM"
        }
        val expectedFlags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP

        // Case 1: Manifest without GL2JNIActivity, main activity NOT yet on stack -> launches launcher target.
        GuestLicense.bindLaunchContext(
            declaredActivities = listOf(
                "com.gameloft.android.ANMP.GloftM3HM.GloftM3HM",
                "com.gameloft.android.ANMP.GloftM3HM.installer.GameInstaller",
            ),
            launchActivity = "com.gameloft.android.ANMP.GloftM3HM.GloftM3HM",
            isActivityAlive = { false },
        )
        GuestLicense.checkAccess(null, InstallerCallback(installer))
        GuestLicense.drmNativeStart()
        assertTrue(GameInstaller.sbStarted)
        assertTrue(installer.finished)
        assertEquals(1, installer.startActivityCount)
        assertEquals("com.gameloft.android.ANMP.GloftM3HM.GloftM3HM", GuestLicense.lastNativeStartLaunched)
        assertEquals(expectedFlags, GuestLicense.lastNativeStartFlags)

        // Case 2: Same manifest when GloftM3HM is already alive beneath installer -> skips redundant startActivity.
        GuestLicense.resetForLaunch()
        GameInstaller.sbStarted = false
        installer.finished = false
        installer.startActivityCount = 0
        installer.mResultCode = 0
        installer.callOrder.clear()
        GuestLicense.bindLaunchContext(
            declaredActivities = listOf(
                "com.gameloft.android.ANMP.GloftM3HM.GloftM3HM",
                "com.gameloft.android.ANMP.GloftM3HM.installer.GameInstaller",
            ),
            launchActivity = "com.gameloft.android.ANMP.GloftM3HM.GloftM3HM",
            isActivityAlive = { it == "com.gameloft.android.ANMP.GloftM3HM.GloftM3HM" },
        )
        GuestLicense.checkAccess(null, InstallerCallback(installer))
        GuestLicense.drmNativeStart()
        assertTrue(GameInstaller.sbStarted)
        assertTrue(installer.finished)
        assertEquals(0, installer.startActivityCount)
        assertEquals(1, installer.mResultCode)
        assertEquals(listOf("setResult(1)", "finish"), installer.callOrder)
        assertNull(GuestLicense.lastNativeStartLaunched)

        // Case 2b: Preserves an explicit non-zero result already set by the installer.
        GuestLicense.resetForLaunch()
        GameInstaller.sbStarted = false
        installer.finished = false
        installer.mResultCode = 7
        installer.callOrder.clear()
        GuestLicense.bindLaunchContext(
            declaredActivities = listOf(
                "com.gameloft.android.ANMP.GloftSDHM.Game",
                "com.gameloft.android.ANMP.GloftSDHM.installer.GameInstaller",
            ),
            launchActivity = "com.gameloft.android.ANMP.GloftSDHM.Game",
            isActivityAlive = { it == "com.gameloft.android.ANMP.GloftSDHM.Game" },
        )
        GuestLicense.checkAccess(null, InstallerCallback(installer))
        GuestLicense.drmNativeStart()
        assertEquals(7, installer.mResultCode)
        assertEquals(listOf("finish"), installer.callOrder)

        // Case 3: Manifest declaring GL2JNIActivity chooses GL2JNIActivity.
        GuestLicense.resetForLaunch()
        GameInstaller.sbStarted = false
        installer.packageNameValue = "com.gameloft.android.ANMP.Gloft9MHM"
        installer.finished = false
        installer.mResultCode = 0
        installer.callOrder.clear()
        installer.startActivityCount = 0
        GuestLicense.bindLaunchContext(
            declaredActivities = listOf(
                "com.gameloft.android.ANMP.Gloft9MHM.installer.GameInstaller",
                "com.gameloft.android.ANMP.Gloft9MHM.GL2JNIActivity",
            ),
            launchActivity = "com.gameloft.android.ANMP.Gloft9MHM.installer.GameInstaller",
            isActivityAlive = { false },
        )
        GuestLicense.checkAccess(null, InstallerCallback(installer))
        GuestLicense.drmNativeStart()
        assertEquals(1, installer.startActivityCount)
        assertEquals("com.gameloft.android.ANMP.Gloft9MHM.GL2JNIActivity", GuestLicense.lastNativeStartLaunched)
        assertEquals(expectedFlags, GuestLicense.lastNativeStartFlags)
    }

    private class PublishedCallback {
        var allowCode: Int? = null
        var dontAllowCode: Int? = null
        var errorCode: Int? = null

        @Suppress("unused")
        fun allow(reason: Int) {
            allowCode = reason
        }

        @Suppress("unused")
        fun dontAllow(reason: Int) {
            dontAllowCode = reason
        }

        @Suppress("unused")
        fun applicationError(code: Int) {
            errorCode = code
        }
    }

    private class OverloadedObfuscatedCallback {
        var noArgAllowCalled = false
        var codedError: Int? = null

        @Suppress("unused")
        fun a() {
            noArgAllowCalled = true
        }

        @Suppress("unused")
        fun a(reason: Int) {
            codedError = reason
        }
    }

    private class SemanticGameloftCallback {
        var validCalled = false
        var invalidCalled = false

        @Suppress("unused")
        fun onLicenseInvalid() {
            invalidCalled = true
        }

        @Suppress("unused")
        fun onLicenseValid() {
            validCalled = true
        }
    }

    private class InstallerCallback(@Suppress("unused") val owner: GameInstaller) {
        var allowCode: Int? = null

        @Suppress("unused")
        fun allow(reason: Int) {
            allowCode = reason
        }
    }

    private class CodedOnlyCallback :
        com.google.android.vending.licensing.ObfuscatedLicenseCallback {
        var allowCode: Int? = null
        var errorCode: Int? = null

        override fun a(policy: Int) {
            allowCode = policy
        }

        override fun b(error: Int) {
            errorCode = error
        }
    }

    private class PlainCodedCallback {
        var allowCode: Int? = null

        @Suppress("unused")
        fun a(policy: Int) {
            allowCode = policy
        }
    }

    private class FakeInstaller {
        var licenseRan = false
        var started = false

        @Suppress("unused")
        fun b() {
            licenseRan = true
        }

        @Suppress("unused")
        fun startGame() {
            started = true
        }

        companion object {
            @JvmField
            var sbStarted = false

            @JvmField
            var m_sInstance: Any? = null
        }
    }

    private class FakeScreen(@Suppress("unused") val installer: FakeInstaller)

    private class GuardlessInstaller {
        @JvmField
        var l = 0
    }

    private class FakeUpdateCheckInstaller {
        val codes = mutableListOf<Int>()

        @JvmField
        var l = 0

        @JvmField
        var U = 0

        @JvmField
        var o = true

        @JvmField
        var u = true

        @Suppress("unused")
        fun e(code: Int) {
            codes.add(code)
        }
    }

    private class StaticFocusUpdateCheckInstaller {
        @JvmField
        var l = 0

        @JvmField
        var X = 0

        @JvmField
        var o = false

        companion object {
            @JvmField
            var u = true
        }
    }

    private class FakeNativeStartInstaller {
        val events = mutableListOf<String>()

        init {
            current = this
        }

        @Suppress("unused")
        fun b() {
            events.add("b")
            throw IllegalStateException("Key invalid")
        }

        @Suppress("unused")
        fun startGame() {
            events.add("startGame")
        }

        companion object {
            @JvmField
            var sbStarted = false

            @JvmField
            var m_sInstance: Any? = null

            var nativeStartCalls = 0
            private var current: FakeNativeStartInstaller? = null

            @JvmStatic
            @Suppress("unused")
            fun nativeStart() {
                nativeStartCalls++
                current?.events?.add("nativeStart")
            }

            fun reset() {
                sbStarted = false
                m_sInstance = null
                nativeStartCalls = 0
                current = null
            }
        }
    }

    private class FakeNativeStartScreen(@Suppress("unused") val installer: FakeNativeStartInstaller)

    private class FakeNonActivityTaskTarget(private val result: Boolean) {
        val calls = mutableListOf<Boolean>()

        @Suppress("unused")
        fun moveTaskToBack(nonRoot: Boolean): Boolean {
            calls.add(nonRoot)
            return result
        }
    }

    @Test
    fun `promoteStalledPromptToLaunch promotes state 14 and clears Y and s guards`() {
        val installer = ShadowGuardianStyleInstaller().apply {
            l = 14
            Y = 3
            s = false
        }
        GuestLicense.promoteStalledPromptToLaunch(installer)
        assertEquals(21, installer.l)
        assertEquals(0, installer.Y)
        assertTrue(installer.s)
    }

    @Test
    fun `eaInitLicenseServer fires onLicenseResultStart and eaLastCheckPointCheck returns true`() {
        val callback = FakeEaLicenseCallback()
        assertTrue(GuestLicense.eaLastCheckPointCheck(null))
        GuestLicense.eaInitLicenseServer(null, null, callback, null, null, "com.eamobile.sims3_row_qwf", "key", "id")
        GuestLicense.eaDestroyLicenseServer(null)
        assertTrue(callback.started)
    }

    private class ShadowGuardianStyleInstaller {
        @JvmField
        var l = 0

        @JvmField
        var Y = 0

        @JvmField
        var s = false
    }

    private class FakeEaLicenseCallback {
        var started = false

        @Suppress("unused")
        fun onLicenseResultStart() {
            started = true
        }
    }

    private class FakeActivity : Activity()
}
