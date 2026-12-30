// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle

/**
 * Whether one archive answers its own license check offline.
 *
 * The Gameloft-era archives verify their license through the Google Play LVL
 * library: the check binds to the `com.android.vending` licensing service,
 * which is absent from most devices that run them, and the game then stalls
 * on the install screen ("Could not bind to service"). The archive's dex is
 * rewritten at launch (see [GuestDex]), and while the switch is on for the
 * package the license entry point is redirected to the static helpers below,
 * which fire the check's success callback themselves -- the same callback the
 * library would fire had it a license server to talk to.
 *
 * The choice belongs to the archive: only one archive runs at a time, so the
 * process holds one value.
 */
object GuestLicense {
    private const val PREFS = "tessella.license"
    private const val KEY = "offline"

    /** `Policy.LICENSED` of the LVL library. */
    private const val POLICY_LICENSED = 256

    /** Result code Gameloft `GameInstaller` hands back to `Game.onActivityResult`. */
    private const val INSTALLER_RESULT_SUCCESS = android.app.Activity.RESULT_FIRST_USER

    /**
     * The switch of the archive this process is hosting.
     *
     * The dex rewrite reads the switch through [enabled]; this only records
     * the answer of the archive the guest process is hosting, for the launch
     * diagnostics (see GuestLauncher).
     */
    @Volatile
    var active: Boolean = false
        private set

    fun globalEnabled(context: Context): Boolean = globalEnabled(prefs(context))

    internal fun globalEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY, false)

    fun setGlobalEnabled(context: Context, enabled: Boolean) {
        setGlobalEnabled(prefs(context), enabled)
    }

    internal fun setGlobalEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY, enabled).commit()
    }

    fun enabledOverride(context: Context, packageName: String): Boolean? =
        enabledOverride(prefs(context), packageName)

    internal fun enabledOverride(prefs: SharedPreferences, packageName: String): Boolean? {
        val key = "$KEY.$packageName"
        return if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    }

    /** True unless this package (and global default) leaves license check online. */
    fun enabled(context: Context, packageName: String): Boolean =
        enabled(prefs(context), packageName)

    internal fun enabled(prefs: SharedPreferences, packageName: String): Boolean {
        enabledOverride(prefs, packageName)?.let { return it }
        if (globalEnabled(prefs)) return true
        // Legacy Gameloft Android titles (GAND/TBFV/ANMP/AMAZ) query dead 2010–2016
        // LVL/CDN servers and fail or delete unpacked game data without offline compat.
        return packageName.startsWith("com.gameloft.android.")
    }

    /** Launch manifest metadata supplied by the container for the active session. */
    @Volatile
    private var manifestActivities: List<String> = emptyList()

    @Volatile
    private var manifestLaunchActivity: String? = null

    @Volatile
    private var activityAliveCheck: ((String) -> Boolean)? = null

    @Volatile
    private var currentActivityProvider: (() -> Any?)? = null

    @Volatile
    internal var lastNativeStartLaunched: String? = null
        private set

    @Volatile
    internal var lastNativeStartFlags: Int = 0
        private set

    private const val NATIVE_START_RELAUNCH_FLAGS =
        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP

    /** Binds manifest activity metadata and a live-stack predicate for [drmNativeStart]. */
    fun bindLaunchContext(
        declaredActivities: List<String>,
        launchActivity: String?,
        isActivityAlive: ((String) -> Boolean)? = null,
        currentActivity: (() -> Any?)? = null,
    ) {
        manifestActivities = declaredActivities
        manifestLaunchActivity = launchActivity
        activityAliveCheck = isActivityAlive
        currentActivityProvider = currentActivity
    }

    /** Clears container launch context when the guest session is destroyed. */
    fun clearLaunchContext() {
        manifestActivities = emptyList()
        manifestLaunchActivity = null
        activityAliveCheck = null
        currentActivityProvider = null
    }

    internal fun normalizeActivityName(packageName: String, name: String): String =
        when {
            name.isBlank() -> name
            name.startsWith('.') -> "$packageName$name"
            '.' !in name -> "$packageName.$name"
            else -> name
        }

    /**
     * Resolves which activity [drmNativeStart] should hand over to from the
     * guest manifest: `<package>.GL2JNIActivity` if declared, otherwise the
     * manifest's `MAIN`/`LAUNCHER` activity when distinct from the installer.
     */
    internal fun resolveNativeStartTarget(
        packageName: String,
        declaredActivities: Collection<String>,
        launchActivity: String?,
        installerClassName: String? = null,
    ): String? {
        if (packageName.isBlank()) {
            return null
        }
        val gl2 = "$packageName.GL2JNIActivity"
        val normalizedDeclared = declaredActivities.map { normalizeActivityName(packageName, it) }
        if (gl2 in normalizedDeclared) {
            return gl2
        }
        val normalizedLaunch = launchActivity?.let { normalizeActivityName(packageName, it) }
        if (!normalizedLaunch.isNullOrBlank() && normalizedLaunch != installerClassName) {
            return normalizedLaunch
        }
        return null
    }

    /** Resets all per-launch state so a relaunch or test starts clean. */
    internal fun resetForLaunch() {
        drmStubbedLogged = false
        drmBillingLogged = false
        drmStartFired = false
        nativeStartRan = false
        nativeStartPatchedProbe = DEFAULT_NATIVE_START_PATCHED_PROBE
        installerBypassFired = false
        updateCheckSkipped = false
        masterFileCheckSkipped = false
        lastLicenseCallback = null
        lastNativeStartLaunched = null
        lastNativeStartFlags = 0
        clearLaunchContext()
    }

    /** Reads the switch for [packageName] and makes it this process's answer. */
    fun bind(context: Context, packageName: String): Boolean {
        val value = enabled(context, packageName)
        active = value
        // A relaunch in the same process starts the hand-over from scratch:
        // the fired flags and the stashed callback belong to the previous
        // archive's activities, and keeping them would both skip the new
        // launch's gates and hold a finished activity alive.
        resetForLaunch()
        return value
    }

    fun setEnabled(context: Context, packageName: String?, enabled: Boolean?) {
        setEnabled(prefs(context), packageName, enabled)
    }

    internal fun setEnabled(prefs: SharedPreferences, packageName: String?, enabled: Boolean?) {
        if (packageName == null) {
            setGlobalEnabled(prefs, enabled == true)
            return
        }
        val key = "$KEY.$packageName"
        prefs.edit().apply {
            if (enabled == null) remove(key) else putBoolean(key, enabled)
        }.commit()
    }

    /**
     * The Google Play LVL entry point, in either shape the builds carry: the
     * library as published (`LicenseChecker.checkAccess(LicenseCheckerCallback)`)
     * or obfuscated (the method renamed, the callback interface a single
     * letter of the same package -- see GuestDex.licenseCompat). The receiver
     * is the checker and becomes the first argument.
     *
     * Static because the dex rewrite turns the check's virtual call into a
     * static one pointing here (see GuestDex.licenseCompat).
     */
    @JvmStatic
    fun checkAccess(checker: Any?, callback: Any?) {
        if (!fireValid(callback, "LVL")) {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: no license callback found on " +
                    callback?.javaClass?.name,
            )
        }
    }

    /**
     * Gameloft's own licensing shim (`licensing.d.a(listener)`), the archives
     * that dropped the Play library for their own carry. The listener is the
     * receiver's argument; no sample of this shape is in the lab yet, so the
     * callback is picked by name first and the generic strategies after.
     *
     * Static because the dex rewrite turns the call's virtual opcode into a
     * static one pointing here (see GuestDex.licenseCompat).
     */
    @JvmStatic
    fun a(checker: Any?, listener: Any?) {
        if (!fireValid(listener, "licensing")) {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: no licensing callback found on " +
                    listener?.javaClass?.name,
            )
        }
    }

    /**
     * EA Mobile licensing SDK (`com.eamobile.licensing.LicenseServerActivity`),
     * used by titles such as The Sims 3. Offline the EA server and Play LVL
     * binding cannot answer, so the helper delivers `onLicenseResultStart()` on
     * the main looper and reports [eaLastCheckPointCheck] as valid.
     */
    @JvmStatic
    fun eaInitLicenseServer(
        receiver: Any?,
        activity: Any?,
        callback: Any?,
        context: Any?,
        salt: Any?,
        packageName: String?,
        marketKey: String?,
        androidId: String?,
    ) {
        if (callback == null) {
            TessellaLog.w("Tessella", "offlineLicenseCompat: EA license callback is null")
            return
        }
        val deliver = Runnable {
            runCatching {
                callback.javaClass.getMethod("onLicenseResultStart").invoke(callback)
                TessellaLog.i(
                    "Tessella",
                    "offlineLicenseCompat: EA license success fired " +
                        "(${callback.javaClass.name}.onLicenseResultStart())",
                )
            }.onFailure { error ->
                TessellaLog.w(
                    "Tessella",
                    "offlineLicenseCompat: EA license callback failed",
                    error,
                )
            }
        }
        val posted = runCatching {
            val looper = android.os.Looper.getMainLooper() ?: return@runCatching false
            android.os.Handler(looper).post(deliver)
        }.getOrDefault(false)
        if (!posted) {
            deliver.run()
        }
    }

    @JvmStatic
    fun eaLastCheckPointCheck(receiver: Any?): Boolean = true

    @JvmStatic
    fun eaDestroyLicenseServer(receiver: Any?) {
        // Offline bypass never opened the license dialog/threads; nothing to tear down.
    }

    /**
     * The offline answers of the Gameloft DRM policy (`<package>/installer/
     * GDRMPolicy`), which the dex rewrite points the policy's natives at (see
     * GuestDex.drmCompat).
     *
     * The policy's native side decodes through a key that only the license
     * server's response ever fills; offline the key stays zero and the natives
     * divide by it -- the deterministic SIGFPE of N.O.V.A. 3 and 9mm HD. The
     * key cannot be filled from Java, so the stubs answer instead: the
     * constructor's preference round-trip reads [DRM_CONST], the stores drop
     * what they are given, and the allow question answers licensed. The real
     * license decision stays with the LVL entry points above.
     */
    private const val DRM_CONST = "gdrm"

    @Volatile
    private var drmStubbedLogged = false

    /** One marker for the whole stub family; the constructor calls it a dozen times. */
    private fun logDrmStubbed() {
        if (!drmStubbedLogged) {
            drmStubbedLogged = true
            TessellaLog.i("Tessella", "offlineLicenseCompat: GDRMPolicy natives stubbed")
        }
    }

    /** The policy's preference file name and keys: one constant stands for all. */
    @JvmStatic
    fun drmConstString(checker: Any?, index: Int): String {
        logDrmStubbed()
        return DRM_CONST
    }

    @JvmStatic
    fun drmPrefFile(checker: Any?): String {
        logDrmStubbed()
        return DRM_CONST
    }

    /** `1` is the policy's own "licensed" answer; see GDRMPolicy.a()Z. */
    @JvmStatic
    fun drmNativeAllow(checker: Any?, at: Long): Int {
        logDrmStubbed()
        return 1
    }

    @JvmStatic
    fun drmSetConst(checker: Any?, index: Int, value: Int) {
        logDrmStubbed()
    }

    @JvmStatic
    fun drmSetLongConst(checker: Any?, index: Int, value: Long) {
        logDrmStubbed()
    }

    @JvmStatic
    fun drmSetTime(checker: Any?, at: Long) {
        logDrmStubbed()
    }

    @JvmStatic
    fun drmProcessServer(checker: Any?, a: Int, b: Int) {
        logDrmStubbed()
    }

    /** The static entry the policy's init() calls; nothing to receive, nothing to do. */
    @JvmStatic
    fun drmInitNativeAP(a: Int, b: Int, c: Int) {
        logDrmStubbed()
    }

    /**
     * The archive's own in-app billing shim (`<package>/iab/InAppBilling`),
     * answered offline (see GuestDex.drmCompat).
     *
     * The shim's natives run against a saved JNI environment that only the
     * billing server's handshake ever fills; offline the first native call
     * takes the process down on the null. There is no purchase to make
     * offline, so the init and the data round-trip drop what they are given
     * and the game's own "is billing active" question answers no.
     */
    @Volatile
    private var drmBillingLogged = false

    private fun logBillingStubbed() {
        if (!drmBillingLogged) {
            drmBillingLogged = true
            TessellaLog.i("Tessella", "offlineLicenseCompat: IAB natives stubbed")
        }
    }

    @JvmStatic
    fun drmBillingInit(context: Context?) {
        logBillingStubbed()
        runCatching { GuestNatives.ensureAndroidOsInitialized() }
    }

    /** The purchase round-trip has no server to talk to: the bundle stays empty. */
    @JvmStatic
    fun drmBillingSendData(data: Bundle?): Bundle? {
        logBillingStubbed()
        return null
    }

    /** `0` is the shim's own "no billing on this device" answer. */
    @JvmStatic
    fun drmBillingActive(game: Any?): Int = 0

    /**
     * The last license callback whose success fired offline. The installer's
     * native start gate runs right after one of those successes, and the
     * callback carries the installer in its fields -- see [drmNativeStart].
     */
    @Volatile
    private var lastLicenseCallback: Any? = null

    @Volatile
    private var drmStartFired = false

    @Volatile
    private var nativeStartRan = false

    private val DEFAULT_NATIVE_START_PATCHED_PROBE: () -> Boolean = {
        runCatching { GuestNatives.licenseNativeStartPatched() }.getOrDefault(false)
    }

    @Volatile
    internal var nativeStartPatchedProbe: () -> Boolean = DEFAULT_NATIVE_START_PATCHED_PROBE

    /**
     * Runs the guest installer's native start gate when the loader patched it
     * in place, so its license-state allocation executes once before the game
     * activity starts.
     */
    private fun runPatchedNativeStart(type: Class<*>) {
        if (nativeStartRan || !nativeStartPatchedProbe()) {
            return
        }
        val method = runCatching {
            type.getDeclaredMethod("nativeStart").apply { isAccessible = true }
        }.getOrNull() ?: return
        nativeStartRan = true
        runCatching {
            method.invoke(null)
            TessellaLog.i(
                "Tessella",
                "offlineLicenseCompat: patched nativeStart ran the allocation",
            )
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: patched nativeStart call failed",
                it,
            )
        }
    }

    /**
     * The offline answer to the installer's native start gate (N.O.V.A. 3).
     *
     * The native `GameInstaller.nativeStart` reads the session state the
     * license server's response would have filled and `exit(0)`s the process
     * when the state is absent -- offline the state never arrives, so the
     * installer takes the whole process down right after the success
     * callback. The redirect starts the game from Java instead, keeping the
     * contract the native side keeps when it finds its state: mark
     * `sbStarted`, relaunch the game activity and finish the installer.
     * Everything goes through reflection because the installer and the
     * framework classes belong to the guest class loader. The installer is
     * found through the license callback whose success fired just before the
     * gate ran (see [fireValid]).
     */
    @JvmStatic
    fun drmNativeStart() {
        if (drmStartFired) {
            return
        }
        drmStartFired = true
        val installer = installerActivity(lastLicenseCallback)
            ?: currentActivityProvider?.invoke()?.takeIf { isInstallerActivity(it.javaClass) }
        if (installer == null) {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: native start gate has no installer to hand over " +
                    "(${lastLicenseCallback?.javaClass?.name})",
            )
            return
        }
        val type = installer.javaClass
        // The loader may have patched the native start gate while mapping the
        // archive's libraries (see the runtime's PatchNativeStartGate): the
        // patched native falls through to the success path, allocates the
        // array the game's GL init dereferences and returns. Run the real
        // method here so that allocation happens, and keep the Java hand-over
        // below -- the native's own Java callback is skipped by the patch.
        // Without the patch the native would exit the process on the absent
        // server state, so the reflection call stays behind the query.
        runPatchedNativeStart(type)
        runCatching {
            type.getDeclaredField("sbStarted").apply { isAccessible = true }
                .setBoolean(null, true)
            TessellaLog.i("Tessella", "offlineLicenseCompat: native start gate bypassed offline")
        }.onFailure {
            TessellaLog.w("Tessella", "offlineLicenseCompat: native start could not mark sbStarted", it)
        }
        runCatching {
            val pkg = type.getMethod("getPackageName").invoke(installer) as String
            val declared = manifestActivities.ifEmpty {
                runCatching {
                    val pm = type.getMethod("getPackageManager").invoke(installer) as? PackageManager
                    @Suppress("DEPRECATION")
                    pm?.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
                        ?.activities
                        ?.mapNotNull { it.name }
                        .orEmpty()
                }.getOrDefault(emptyList())
            }
            val target = resolveNativeStartTarget(
                packageName = pkg,
                declaredActivities = declared,
                launchActivity = manifestLaunchActivity,
                installerClassName = type.name,
            )
            if (target == null) {
                TessellaLog.w(
                    "Tessella",
                    "offlineLicenseCompat: native start could not resolve target activity for $pkg",
                )
            } else if (activityAliveCheck?.invoke(target) == true) {
                setInstallerSuccessResultIfUnset(installer)
                TessellaLog.i(
                    "Tessella",
                    "offlineLicenseCompat: native start target $target already alive on stack; finishing installer",
                )
            } else {
                val intents = Class.forName("android.content.Intent", false, type.classLoader)
                val intent = intents.getConstructor().newInstance()
                intents.getMethod(
                    "setClassName",
                    String::class.java,
                    String::class.java,
                ).invoke(intent, pkg, target)
                intents.getMethod("addFlags", Int::class.javaPrimitiveType)
                    .invoke(intent, NATIVE_START_RELAUNCH_FLAGS)
                lastNativeStartLaunched = target
                lastNativeStartFlags = NATIVE_START_RELAUNCH_FLAGS
                type.getMethod("startActivity", intents).invoke(installer, intent)
                TessellaLog.i(
                    "Tessella",
                    "offlineLicenseCompat: native start launched $target",
                )
            }
        }.onFailure {
            TessellaLog.w("Tessella", "offlineLicenseCompat: native start relaunch failed", it)
        }
        runCatching { type.getMethod("finish").invoke(installer) }
    }

    /** The installer activity behind a license callback: the receiver or one of its fields. */
    private fun installerActivity(callback: Any?): Any? {
        if (callback == null) {
            return null
        }
        if (isInstallerActivity(callback.javaClass)) {
            return callback
        }
        return callback.javaClass.declaredFields.firstNotNullOfOrNull { field ->
            val value = runCatching {
                field.isAccessible = true
                field.get(callback)
            }.getOrNull()
            value?.takeIf { isInstallerActivity(it.javaClass) }
        }
    }

    private fun isInstallerActivity(type: Class<*>): Boolean =
        type.name.endsWith(".installer.GameInstaller")

    /**
     * The install-screen bypass of the ANMP-family installers (9mm HD so far).
     *
     * The installer's screen class builds its download screen out of the dead
     * server's answers and never calls its own `startGame()` offline, so an
     * archive whose data is already complete still stalls there. The dex
     * rewrite empties the screen's `run()` and points it here (see
     * GuestDex): the helper finds the installer through the screen's fields,
     * runs the license check -- whose entry point is answered offline above --
     * and starts the game. The game's own `sbStarted` flag keeps a second
     * screen pass from starting it twice.
     */
    @Volatile
    private var installerBypassFired = false

    @JvmStatic
    fun skipInstaller(screen: Any?) {
        if (installerBypassFired) {
            return
        }
        val installer = findInstaller(screen)
        if (installer == null) {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: install screen has no installer to start " +
                    "(${screen?.javaClass?.name})",
            )
            return
        }
        installerBypassFired = true
        val type = installer.javaClass
        val started = runCatching {
            type.getDeclaredField("sbStarted").apply { isAccessible = true }.getBoolean(null)
        }.getOrDefault(false)
        if (started) {
            TessellaLog.i(
                "Tessella",
                "offlineLicenseCompat: install screen skipped, game already started",
            )
            return
        }
        // startGame() drives itself off the static instance; make sure it is
        // set when the screen runs before the installer finished creating itself.
        runCatching {
            val instance = type.getDeclaredField("m_sInstance").apply { isAccessible = true }
            if (instance.get(null) == null) {
                instance.set(null, installer)
            }
        }
        runCatching {
            type.getDeclaredMethod("b").apply { isAccessible = true }.invoke(installer)
            TessellaLog.i(
                "Tessella",
                "offlineLicenseCompat: install bypass ran the license check",
            )
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: install bypass license check failed",
                it,
            )
        }
        // The installer's status screen is a ProgressDialog of its own: on the
        // offline path nothing dismisses it -- the bypass skips the step that
        // would -- and its window outlives the installer screen and steals the
        // focus the next screen needs (the host reads the stolen focus as the
        // guest losing it, which stops the video the next screen is about to
        // play before its error listener can move the flow on). Drop it before
        // starting the game; Dialog.dismiss posts itself to the looper that
        // created it, so calling it from this thread is safe.
        runCatching {
            val field = type.getDeclaredField("v").apply { isAccessible = true }
            val current = field.get(installer) as? android.app.Dialog
            current?.dismiss()
            // The installer's own threads re-show that dialog when their
            // license check fails against the dead server, and a re-shown
            // window steals the focus the game's next screen needs -- the
            // stolen focus stops the intro video before its completion or
            // error listener can move the flow on. The show path skips
            // constructing a dialog while the field is held, so swap it for
            // a stand-in whose show() does nothing: the re-show lands on it
            // and stays invisible instead.
            val context = installer as? android.content.Context
            if (context != null) {
                field.set(installer, InertProgressDialog(context))
            }
            TessellaLog.i(
                "Tessella",
                "offlineLicenseCompat: install bypass dismissed the status dialog",
            )
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: install bypass dialog dismiss failed",
                it,
            )
        }
        runPatchedNativeStart(type)
        runCatching {
            type.getDeclaredMethod("startGame").apply { isAccessible = true }.invoke(installer)
            TessellaLog.i(
                "Tessella",
                "offlineLicenseCompat: install bypass fired startGame()",
            )
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: install bypass startGame failed",
                it,
            )
        }
    }

    /** The screen code that hands over to the game activity. */
    private const val LAUNCH_SCREEN = 21

    @Volatile
    private var updateCheckSkipped = false

    /**
     * The Avatar HD update-check bypass.
     *
     * The installer's update-check state (`k()`) GETs the dead confirmation
     * server and stalls ~25 s. The screen dispatcher (`run()`) re-invokes it
     * for the "additional data" question screens (`.l` in 23..30), so
     * against the dead server the machine spins there forever. A real
     * device's answer is to proceed to the launch screen: `e(21)` sends
     * `run()`'s pre-check (`.l == 21`) into the launch path (onLaunchGame +
     * startActivity to the game activity). The launch path refuses when
     * `.U != 0` or `.o == false` and waits while `.u` (lost window focus,
     * set by onWindowFocusChanged and never given back here) holds, so the
     * helper clears all three first. The state fields are logged
     * first: a later stall in the machine is then attributable from the log
     * alone.
     */
    @JvmStatic
    fun skipUpdateCheck(installer: Any?) {
        if (installer == null || updateCheckSkipped) {
            return
        }
        if (installer is android.app.Activity &&
            (installer.isFinishing || installer.isDestroyed)
        ) {
            return
        }
        updateCheckSkipped = true
        val type = installer.javaClass
        for (name in listOf("l", "i")) {
            val value = runCatching {
                type.getDeclaredField(name).apply { isAccessible = true }.getInt(installer)
            }.getOrNull()
            TessellaLog.i(
                "Tessella",
                "offlineLicenseCompat: update check skipped, field $name=$value",
            )
        }
        for (stepName in listOf("U", "X", "Y")) {
            runCatching {
                val step = type.getDeclaredField(stepName)
                if (step.type == Integer.TYPE) {
                    step.isAccessible = true
                    val receiver =
                        if (java.lang.reflect.Modifier.isStatic(step.modifiers)) null else installer
                    step.setInt(receiver, 0)
                }
            }
        }
        for (onlineName in listOf("o", "s")) {
            runCatching {
                val online = type.getDeclaredField(onlineName)
                if (online.type == java.lang.Boolean.TYPE) {
                    online.isAccessible = true
                    val receiver =
                        if (java.lang.reflect.Modifier.isStatic(online.modifiers)) null else installer
                    online.setBoolean(receiver, true)
                }
            }.onFailure {
                if (onlineName == "o") {
                    TessellaLog.w(
                        "Tessella",
                        "offlineLicenseCompat: update check bypass guard o missing",
                        it,
                    )
                }
            }
        }
        runCatching {
            val focus = type.getDeclaredField("u")
            focus.isAccessible = true
            val receiver =
                if (java.lang.reflect.Modifier.isStatic(focus.modifiers)) null else installer
            focus.setBoolean(receiver, false)
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: update check bypass guard u missing",
                it,
            )
        }
        var transitionedByStateMachine = false
        runCatching {
            // e(21) is a trap: case 21 re-switches to 23 unless .bl/.o say
            // otherwise (and .o true -- needed by the launch path -- is
            // exactly what triggers the redirect), so the screen code goes
            // in directly; run()'s pre-check reads .l before anything else.
            val screen = type.getDeclaredField("l")
            if (screen.type == Integer.TYPE) {
                screen.isAccessible = true
                screen.setInt(installer, LAUNCH_SCREEN)
                transitionedByStateMachine = true
                TessellaLog.i(
                    "Tessella",
                    "offlineLicenseCompat: update check bypass set launch screen l=$LAUNCH_SCREEN",
                )
            }
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: update check bypass transition failed",
                it,
            )
        }
        if (!transitionedByStateMachine) {
            // This Gameloft GameInstaller build does not use Avatar's integer state
            // field `l` (e.g. BIA2 where `l` is WifiManager). Launch the game activity directly.
            skipMasterFileCheck(installer)
            return
        }
        // The launch path waits while .u (lost window focus) holds, and the
        // emulated window can drop focus again after the clear above: keep
        // the flag down while the handoff settles without retaining a strong
        // reference to a destroyed Activity.
        runCatching {
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val installerRef = java.lang.ref.WeakReference(installer)
            repeat(6) { tick ->
                handler.postDelayed({
                    val current = installerRef.get() ?: return@postDelayed
                    if (current is android.app.Activity &&
                        (current.isFinishing || current.isDestroyed)
                    ) {
                        return@postDelayed
                    }
                    runCatching {
                        val focus = type.getDeclaredField("u")
                        focus.isAccessible = true
                        val receiver =
                            if (java.lang.reflect.Modifier.isStatic(focus.modifiers)) null else current
                        focus.setBoolean(receiver, false)
                    }
                }, 500L * (tick + 1))
            }
            handler.postDelayed({
                val current = installerRef.get() ?: return@postDelayed
                if (current is android.app.Activity &&
                    (current.isFinishing || current.isDestroyed)
                ) {
                    return@postDelayed
                }
                val parts = mutableListOf<String>()
                for (name in listOf("l", "i", "U", "X", "o", "u", "W", "be", "n")) {
                    val value = runCatching {
                        val field = type.getDeclaredField(name)
                        field.isAccessible = true
                        val receiver =
                            if (java.lang.reflect.Modifier.isStatic(field.modifiers)) null else current
                        if (field.type == Integer.TYPE) {
                            field.getInt(receiver).toString()
                        } else {
                            field.get(receiver)?.toString()
                        }
                    }.getOrNull()
                    parts.add("$name=$value")
                }
                runCatching {
                    val done = type.getDeclaredField("a")
                    done.isAccessible = true
                    parts.add("a=${done.getBoolean(null)}")
                }
                runCatching {
                    val wifi = type.getDeclaredField("m")
                    wifi.isAccessible = true
                    parts.add("m=" + if (wifi.get(current) == null) "null" else "set")
                }
                TessellaLog.i(
                    "Tessella",
                    "offlineLicenseCompat: launch state ${parts.joinToString(" ")}",
                )
                // If the installer is still alive after 3s (e.g. N.O.V.A. 1 HD where
                // l=21 does not match its launch case), hand over directly to the game activity.
                skipMasterFileCheck(current)
            }, 3000)
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: update check bypass has no looper",
                it,
            )
        }
    }

    /**
     * The installer window spawner of the Avatar HD bypass.
     *
     * `b(int)` posts the screen the dead server would drive -- the
     * "additional data" question included -- and the machine then waits for
     * an answer no one can give. The helper drops the window; the transition
     * belongs to the update-check helper (firing it here would re-enter the
     * dispatcher on a screen that shares the question's case). The id is
     * logged on every suppression: which window the server would have shown
     * is then readable from the log alone.
     */
    /**
     * Promotes an installer that landed in a terminal download/error prompt
     * state (such as MC2's `l = 9` after its suppressed dialog) directly to
     * [LAUNCH_SCREEN].
     */
    internal fun promoteStalledPromptToLaunch(installer: Any?) {
        if (installer == null || updateCheckSkipped) {
            return
        }
        val screenField = runCatching { installer.javaClass.getDeclaredField("l") }.getOrNull()
        if (screenField == null || screenField.type != Integer.TYPE) {
            // Legacy Gameloft installer without integer screen state `l` (e.g. Gangstar Miami).
            // Avoid stalling forever after suppressing its dead-server download dialog.
            if (installer is android.app.Activity) {
                skipMasterFileCheck(installer)
            }
            return
        }
        val screenState = runCatching {
            screenField.apply { isAccessible = true }.getInt(installer)
        }.getOrNull() ?: return
        if (screenState in STALLED_PROMPT_STATES || screenState in 23..30) {
            skipUpdateCheck(installer)
        }
    }

    private val STALLED_PROMPT_STATES = setOf(8, 9, 10, 11, 13, 14, 19, 20)

    @JvmStatic
    fun skipInstallerDialog(installer: Any?, screen: Int) {
        TessellaLog.i(
            "Tessella",
            "offlineLicenseCompat: installer dialog suppressed (id=$screen)",
        )
        if (installer != null && !updateCheckSkipped) {
            val ref = java.lang.ref.WeakReference(installer)
            runCatching {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    { promoteStalledPromptToLaunch(ref.get()) },
                    400L,
                )
            }
        }
    }

    @Volatile
    private var masterFileCheckSkipped = false

    /**
     * Bypasses legacy Gameloft HD `GameInstaller` master-file / CDN checks
     * (e.g. Shadow Guardian HD, N.O.V.A. 1 HD, Brothers in Arms 2, Gangstar WCH)
     * when the dead Gameloft CDN would otherwise fail or delete local game packs.
     * Marks the installer's static completion flags (`a` / `sbStarted`), launches
     * the archive's real game activity on the UI thread, and finishes the installer.
     */
    @JvmStatic
    fun skipMasterFileCheck(installer: Any?) {
        if (installer == null || masterFileCheckSkipped) {
            return
        }
        masterFileCheckSkipped = true
        val type = installer.javaClass
        // If this Gameloft installer carries a patched native start gate
        // (e.g. Wild Blood UE3), invoke it now so native global state is
        // allocated before handing over to the game activity.
        runPatchedNativeStart(type)
        // Mark installer-completed static booleans checked by Game.onCreate()
        // (ShadowGuardian checks GameInstaller.a; ANMP/TBFV check sbStarted).
        for (flagName in listOf("a", "sbStarted")) {
            runCatching {
                val f = type.getDeclaredField(flagName)
                if (f.type == java.lang.Boolean.TYPE &&
                    java.lang.reflect.Modifier.isStatic(f.modifiers)
                ) {
                    f.isAccessible = true
                    f.setBoolean(null, true)
                }
            }
        }
        val launchRunnable = Runnable {
            var finishedSafely = false
            runCatching {
                val pkg = type.getMethod("getPackageName").invoke(installer) as String
                val declared = manifestActivities.ifEmpty {
                    runCatching {
                        val pm = type.getMethod("getPackageManager").invoke(installer) as? PackageManager
                        @Suppress("DEPRECATION")
                        pm?.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
                            ?.activities
                            ?.mapNotNull { it.name }
                            .orEmpty()
                    }.getOrDefault(emptyList())
                }
                val target = resolveMasterFileTarget(
                    packageName = pkg,
                    declaredActivities = declared,
                    installerClassName = type.name,
                )
                if (target != null) {
                    if (activityAliveCheck?.invoke(target) == true) {
                        setInstallerSuccessResultIfUnset(installer)
                        finishedSafely = true
                    } else {
                        val intents = Class.forName("android.content.Intent", false, type.classLoader)
                        val intent = intents.getConstructor().newInstance()
                        intents.getMethod("setClassName", String::class.java, String::class.java)
                            .invoke(intent, pkg, target)
                        intents.getMethod("addFlags", Int::class.javaPrimitiveType)
                            .invoke(intent, NATIVE_START_RELAUNCH_FLAGS)
                        type.getMethod("startActivity", intents).invoke(installer, intent)
                    }
                    TessellaLog.i("Tessella", "offlineLicenseCompat: master-file check skipped -> $target")
                } else {
                    TessellaLog.w("Tessella", "offlineLicenseCompat: master-file check had no target for $pkg")
                }
            }.onFailure {
                TessellaLog.w("Tessella", "offlineLicenseCompat: master-file check bypass failed", it)
            }
            // Only finish the installer when the game activity is already alive below it:
            // legacy Gameloft GameInstaller.onDestroy() calls Process.killProcess(myPid()),
            // which would kill the newly launched game activity immediately.
            if (finishedSafely) {
                runCatching { type.getMethod("finish").invoke(installer) }
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post(launchRunnable)
    }

    /**
     * Resolves the real game activity behind a legacy Gameloft `GameInstaller`,
     * excluding splash, installer, video, GLive, IGP, webview, and temp helper activities.
     */
    internal fun resolveMasterFileTarget(
        packageName: String,
        declaredActivities: List<String>,
        installerClassName: String,
    ): String? {
        val ignoredTokens = listOf(
            "gameinstaller", "installer", "splash", "videoview", "video",
            "glive", "igp", "webview", "tempactivity", "inject", "billing", "dialog",
        )
        return declaredActivities
            .map { normalizeActivityName(packageName, it) }
            .firstOrNull { candidate ->
                candidate.isNotBlank() &&
                    candidate != installerClassName &&
                    ignoredTokens.none { tok -> candidate.substringAfterLast('.').lowercase().contains(tok) }
            }
    }

    /** The installer behind a screen: the receiver itself or one of its fields. */
    private fun findInstaller(screen: Any?): Any? {
        if (screen == null || startsGame(screen.javaClass)) {
            return screen
        }
        return screen.javaClass.declaredFields.firstNotNullOfOrNull { field ->
            val value = runCatching {
                field.isAccessible = true
                field.get(screen)
            }.getOrNull()
            value?.takeIf { startsGame(it.javaClass) }
        }
    }

    private fun startsGame(type: Class<*>): Boolean =
        type.declaredMethods.any { it.name == "startGame" && it.parameterCount == 0 }

    /**
     * A progress dialog that never puts a window on screen.
     *
     * The installer keeps its status dialog in a field and re-shows it from
     * its own threads when the license check fails; the install bypass hands
     * that field one of these instead (see skipInstaller), so a re-show after
     * the bypass is invisible. The rest of the dialog's surface stays real:
     * the installer's calls to set the message, the key listener and the style
     * land on an ordinary dialog that is simply never shown.
     */
    @Suppress("DEPRECATION")
    private class InertProgressDialog(context: android.content.Context) :
        android.app.ProgressDialog(context) {
        override fun show() {
            // The offline archive must not put a window on screen.
        }
    }

    /**
     * Fires the success callback of [target], whichever shape the build has.
     *
     * The published library names the method `allow` and hands it the policy
     * code ([POLICY_LICENSED] for a licensed archive). An obfuscated build
     * keeps the library's call pattern instead -- the builds examined fire
     * the no-argument method on success and the coded method on failure, and
     * the two share one name (the no-argument `a()` next to `a(int)`) -- so
     * the no-argument method that shares its name with a coded one is the
     * valid answer. A name that says so wins over both, because Gameloft's
     * own shim keeps readable callback names.
     */
    private fun fireValid(target: Any?, origin: String): Boolean {
        if (target == null) {
            return false
        }
        val methods = target.javaClass.methods
            .filter { it.declaringClass != Any::class.java && !it.isSynthetic }
        val noArgVoid = methods.filter {
            it.parameterCount == 0 && it.returnType == Void.TYPE
        }
        val codedVoid = methods.filter {
            it.parameterCount == 1 && it.returnType == Void.TYPE
        }
        val chosen = methods.firstOrNull { it.name == "allow" && it.returnType == Void.TYPE }
            ?: noArgVoid.firstOrNull {
                val name = it.name.lowercase()
                name.contains("valid") && !name.contains("inval")
            }
            ?: noArgVoid.firstOrNull { candidate ->
                codedVoid.any { it.name == candidate.name }
            }
            ?: noArgVoid.minByOrNull { it.name }
            ?: codedAllowSlot(target, codedVoid)
        if (chosen == null) {
            return false
        }
        // The coded slots take the policy code the way the published
        // `allow(int)` does; a no-arg slot takes nothing.
        val argument = if (
            chosen.parameterCount == 1 &&
            chosen.parameterTypes.firstOrNull() == Integer.TYPE
        ) {
            POLICY_LICENSED
        } else {
            null
        }
        // The installer's native start gate may run inside this very callback
        // (see [drmNativeStart]); keep it reachable for that hand-over.
        lastLicenseCallback = target
        return try {
            if (argument != null) {
                chosen.invoke(target, argument)
            } else {
                chosen.invoke(target)
            }
            TessellaLog.i(
                "Tessella",
                "offlineLicenseCompat: $origin success fired " +
                    "(${target.javaClass.name}.${chosen.name}())",
            )
            true
        } catch (error: Exception) {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: $origin callback refused " +
                    "${chosen.name}()",
                error,
            )
            false
        }
    }

    /**
     * The coded-only callback shape: a build whose obfuscated LVL interface
     * keeps no no-arg method at all (GT Racing 2's `installer.ao` carries
     * `a(I)`, `b(I)` and `c(I)` and nothing else). Its bytecode says which
     * slot is the allow one: `a` walks the installer's download queue and
     * drops the main/patch components the device already holds, while `b`
     * switches over error codes and raises the error screen. So the allow
     * slot is the coded int method named `a` of a target that implements an
     * interface of the licensing package, and the error slot is never fired
     * blind.
     */
    private fun codedAllowSlot(
        target: Any,
        codedVoid: List<java.lang.reflect.Method>,
    ): java.lang.reflect.Method? {
        val obfuscated = target.javaClass.interfaces.any {
            it.name.startsWith("com.google.android.vending.licensing.")
        }
        if (!obfuscated) {
            return null
        }
        return codedVoid.firstOrNull {
            it.name == "a" && it.parameterTypes.firstOrNull() == Integer.TYPE
        }
    }

    /**
     * Seeds `setResult(Activity.RESULT_FIRST_USER)` on [installer] before finishing
     * when its `mResultCode` is still unset (`0` / `RESULT_CANCELED`). Gameloft titles
     * such as BackStab HD and Spider-Man HD launch `GameInstaller` via
     * `startActivityForResult(..., 100)` and terminate in `Game.onActivityResult` if the
     * delivered result is not `1`.
     */
    internal fun setInstallerSuccessResultIfUnset(installer: Any) {
        val currentResult = readInstallerResultCode(installer)
        if (currentResult != null && currentResult != android.app.Activity.RESULT_CANCELED) {
            return
        }
        runCatching {
            installer.javaClass
                .getMethod("setResult", Int::class.javaPrimitiveType)
                .invoke(installer, INSTALLER_RESULT_SUCCESS)
        }.onFailure {
            TessellaLog.w(
                "Tessella",
                "offlineLicenseCompat: could not seed setResult(1) on ${installer.javaClass.name}",
                it,
            )
        }
    }

    private fun readInstallerResultCode(installer: Any): Int? {
        if (installer is android.app.Activity) {
            val field = runCatching {
                android.app.Activity::class.java.getDeclaredField("mResultCode")
            }.getOrNull() ?: runCatching {
                GuestNatives.platformField(android.app.Activity::class.java, "mResultCode", "I")
            }.getOrNull()
            return runCatching {
                field?.apply { isAccessible = true }?.getInt(installer)
            }.getOrNull()
        }
        return runCatching {
            installer.javaClass.getDeclaredField("mResultCode")
                .apply { isAccessible = true }
                .getInt(installer)
        }.getOrNull()
    }

    private fun prefs(context: Context) =
        (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
