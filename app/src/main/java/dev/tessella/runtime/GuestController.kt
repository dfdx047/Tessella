// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Context
import android.content.SharedPreferences
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * How the host's physical controller reaches the archive.
 *
 * A handheld's built-in controls, or a Bluetooth/USB pad paired to it, reach
 * an archive under the identity the host's input system gives them -- which
 * on many devices is not the identity the games of the console era check
 * for: the Thor's own controls, for instance, arrive with no vendor and
 * product id at all. The archive's own view of a controller is also empty by
 * default: its native input queue only ever saw touches, so a game that
 * reads the analog axes of a gamepad found none.
 *
 * Three modes, one per archive (the process hosts a single archive at a
 * time, like [GuestLicense]):
 * - `native`: forwarded as-is, without changing the `InputDevice` identity
 *   (default, avoids classloader split conflicts with `InputEvent.getDevice()`).
 * - `xbox`: the gamepad is forwarded to the archive's input queue -- keys as
 *   [android.view.KeyEvent], axes as motion events the AInputEvent family
 *   answers -- and the archive's `InputDevice` identity queries are redirected
 *   through [GuestInputDevice] (via DEX rewriting, keeping a single
 *   boot-classloader `InputDevice` type so `InputEvent.getDevice()` never hits
 *   ART `VerifyError`), presenting the host's gamepad as a standard Xbox
 *   Wireless Controller ([XBOX_VENDOR_ID]/[XBOX_PRODUCT_ID],
 *   GAMEPAD | JOYSTICK | DPAD sources).
 * - `off`: no forwarding; only the Tessella remapping applies (the previous
 *   behaviour).
 *
 * The forwarding itself lives in GuestLauncher.onInputKey/onInputMotion and
 * the native input queue; this object holds the switch, the mode of the
 * archive this process is hosting, and the device snapshot the stand-in
 * answers from.
 */
object GuestController {
    private const val PREFS = "tessella.controller"
    private const val KEY = "xbox"

    /** The host's gamepad appears as a standard Xbox Wireless Controller. */
    const val MODE_XBOX = "xbox"

    /** Forwarded as-is, without changing the identity. */
    const val MODE_NATIVE = "native"

    /** No forwarding: only the Tessella remapping (previous behaviour). */
    const val MODE_OFF = "off"

    /** Safe default that forwards physical input without classloader-split risk. */
    const val DEFAULT_MODE = MODE_NATIVE

    /** The identity a standard Xbox Wireless Controller carries. */
    const val XBOX_VENDOR_ID = 0x045E
    const val XBOX_PRODUCT_ID = 0x02FD

    /** The name the stand-in answers with. */
    const val XBOX_NAME = "Xbox Wireless Controller"

    /** The sources the stand-in answers with. */
    val XBOX_SOURCES =
        InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_DPAD

    /** The mode of the archive this process is hosting. */
    @Volatile
    var mode: String = DEFAULT_MODE
        private set

    /** True while keys and axes are forwarded to the archive (xbox|native). */
    @Volatile
    var forwards: Boolean = false
        private set

    /** True while the InputDevice identity is spoofed (xbox). */
    @Volatile
    var spoofing: Boolean = false
        private set

    /** The device list the stand-in answers from, captured at [bind] and on hotplug. */
    @Volatile
    private var snapshot: String = ""

    private val snapshotGeneration = AtomicLong(0L)
    private val listenerRegistered = AtomicBoolean(false)

    fun normalizeMode(value: String?): String = when (value) {
        MODE_OFF, MODE_NATIVE, MODE_XBOX -> value
        else -> DEFAULT_MODE
    }

    fun globalMode(context: Context): String = globalMode(prefs(context))

    internal fun globalMode(prefs: SharedPreferences): String =
        normalizeMode(prefs.getString(KEY, DEFAULT_MODE))

    fun setGlobalMode(context: Context, mode: String) {
        setGlobalMode(prefs(context), mode)
    }

    internal fun setGlobalMode(prefs: SharedPreferences, mode: String) {
        prefs.edit().putString(KEY, normalizeMode(mode)).commit()
    }

    fun modeOverride(context: Context, packageName: String): String? =
        modeOverride(prefs(context), packageName)

    internal fun modeOverride(prefs: SharedPreferences, packageName: String): String? {
        val key = "$KEY.$packageName"
        if (!prefs.contains(key)) return null
        return normalizeMode(prefs.getString(key, DEFAULT_MODE))
    }

    /** True when Xbox InputDevice spoofing is selected for this package. */
    fun enabled(context: Context, packageName: String): Boolean =
        modeOf(context, packageName) == MODE_XBOX

    fun modeOf(context: Context, packageName: String): String =
        modeOf(prefs(context), packageName)

    internal fun modeOf(prefs: SharedPreferences, packageName: String): String =
        modeOverride(prefs, packageName) ?: globalMode(prefs)

    fun setMode(context: Context, packageName: String?, mode: String?) {
        setMode(prefs(context), packageName, mode)
    }

    internal fun setMode(prefs: SharedPreferences, packageName: String?, mode: String?) {
        if (packageName == null) {
            setGlobalMode(prefs, mode ?: DEFAULT_MODE)
            return
        }
        val key = "$KEY.$packageName"
        prefs.edit().apply {
            if (mode == null) remove(key) else putString(key, normalizeMode(mode))
        }.commit()
    }

    /** Reads the mode for [packageName] and makes it this process's answer. */
    fun bind(context: Context, packageName: String) {
        val value = modeOf(context, packageName)
        mode = value
        forwards = value != MODE_OFF
        spoofing = value == MODE_XBOX
        snapshot = if (forwards) capture() else ""
        snapshotGeneration.incrementAndGet()
        registerHotplugListener(context)
        TessellaLog.i("Tessella", "controllerCompat: $value for $packageName")
    }

    /** Monotonic counter bumped whenever [snapshot] is refreshed. */
    @JvmStatic
    fun getSnapshotGeneration(): Long = snapshotGeneration.get()

    /**
     * The captured device list, as JSON.
     *
     * Static because the stand-in reaches it by reflection -- this dex is
     * built on its own and only meets the container at runtime, the same way
     * the NativeActivity stand-in reaches GuestNatives.
     */
    @JvmStatic
    fun getSnapshotJson(): String = snapshot

    private fun registerHotplugListener(context: Context) {
        if (!listenerRegistered.compareAndSet(false, true)) {
            return
        }
        val appContext = context.applicationContext ?: context
        val inputManager = runCatching {
            appContext.getSystemService(InputManager::class.java)
        }.getOrNull()
        if (inputManager == null) {
            listenerRegistered.set(false)
            return
        }
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = refreshSnapshot("added", deviceId)
            override fun onInputDeviceRemoved(deviceId: Int) = refreshSnapshot("removed", deviceId)
            override fun onInputDeviceChanged(deviceId: Int) = refreshSnapshot("changed", deviceId)
        }
        runCatching {
            inputManager.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        }.onFailure {
            listenerRegistered.set(false)
            TessellaLog.w("Tessella", "controllerCompat: failed to register InputDeviceListener", it)
        }
    }

    private fun refreshSnapshot(reason: String, deviceId: Int) {
        if (!forwards) {
            return
        }
        snapshot = capture()
        val generation = snapshotGeneration.incrementAndGet()
        TessellaLog.i(
            "Tessella",
            "controllerCompat: hotplug $reason device=$deviceId gen=$generation",
        )
    }

    /**
     * The host's devices, as the stand-in sees them: every device the host
     * lists, with the gamepad ones wearing the Xbox identity while the mode
     * is `xbox`. The motion ranges stay the physical device's own -- they
     * describe the hardware the axes really carry.
     */
    private fun capture(): String {
        val ids = runCatching { InputDevice.getDeviceIds() }.getOrDefault(IntArray(0))
        val devices = ArrayList<InputDevice>(ids.size)
        for (id in ids) {
            runCatching { InputDevice.getDevice(id) }.getOrNull()?.let { devices.add(it) }
        }
        val array = JSONArray()
        var gamepads = 0
        for (device in devices) {
            // The full constants compared as a mask: the device bits of a
            // gamepad and a joystick, class bits included -- a plain keyboard
            // shares the CLASS_BUTTON bit with both, and a partial mask
            // calls every button device of the host a gamepad.
            val isGamepad =
                (device.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (device.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            val spoofed = isGamepad && mode == MODE_XBOX
            if (isGamepad) {
                gamepads += 1
                TessellaLog.i(
                    "Tessella",
                    "controllerCompat: gamepad '${device.name}' " +
                        "vid=${device.vendorId.toString(16)} pid=${device.productId.toString(16)}" +
                        if (spoofed) {
                            " -> $XBOX_NAME vid=${XBOX_VENDOR_ID.toString(16)} " +
                                "pid=${XBOX_PRODUCT_ID.toString(16)}"
                        } else {
                            ""
                        },
                )
            }
            val entry = JSONObject()
            entry.put("id", device.id)
            entry.put("name", if (spoofed) XBOX_NAME else device.name)
            entry.put("vid", if (spoofed) XBOX_VENDOR_ID else device.vendorId)
            entry.put("pid", if (spoofed) XBOX_PRODUCT_ID else device.productId)
            entry.put("sources", if (spoofed) XBOX_SOURCES else device.sources)
            entry.put("virtual", device.isVirtual)
            entry.put("external", device.isExternal)
            val ranges = JSONArray()
            for (range in device.motionRanges) {
                val axis = JSONObject()
                axis.put("axis", range.axis)
                axis.put("source", range.source)
                axis.put("min", range.min.toDouble())
                axis.put("max", range.max.toDouble())
                axis.put("flat", range.flat.toDouble())
                axis.put("fuzz", range.fuzz.toDouble())
                axis.put("resolution", range.resolution.toDouble())
                ranges.put(axis)
            }
            entry.put("ranges", ranges)
            array.put(entry)
        }
        TessellaLog.i("Tessella", "controllerCompat: $gamepads gamepad(s) of ${devices.size} device(s)")
        return array.toString()
    }

    private fun prefs(context: Context) =
        (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
