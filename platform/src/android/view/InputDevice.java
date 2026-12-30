// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package android.view;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The container's android.view.InputDevice.
 *
 * A handheld's built-in controls, or a Bluetooth/USB pad paired to it, reach
 * an archive under the identity the host's input system gives them -- which
 * on many devices is not the identity the games of the console era check
 * for. While the Xbox switch is on for the archive, the container's guest
 * class loader answers the platform name with this class: the host's gamepad
 * appears as a standard Xbox Wireless Controller (Microsoft's vendor and
 * product ids, the GAMEPAD | JOYSTICK | DPAD sources), and the motion
 * ranges the archive reads are the physical device's own.
 *
 * The signatures mirror the platform's exactly -- the archive's dex resolves
 * its calls against these descriptors, so a shape that differs from the
 * platform's is a method the archive never finds.
 *
 * The device list comes from dev.tessella.runtime.GuestController, reached without a
 * compile-time dependency exactly like the NativeActivity stand-in: this dex
 * is built on its own and only meets the container at runtime.
 */
public class InputDevice {
    private static final String TAG = "Tessella";

    // The source constants an archive of that era reads, with the platform's
    // own values.
    public static final int SOURCE_ANY = -256;
    public static final int SOURCE_CLASS_NONE = 0x00000000;
    public static final int SOURCE_CLASS_BUTTON = 0x00000001;
    public static final int SOURCE_CLASS_TRACKBALL = 0x00000004;
    public static final int SOURCE_CLASS_POSITION = 0x00000008;
    public static final int SOURCE_CLASS_POINTER = 0x00000002;
    public static final int SOURCE_CLASS_JOYSTICK = 0x00000010;
    public static final int SOURCE_CLASS_MASK = 0x000000FF;
    public static final int SOURCE_KEYBOARD = 0x00000101;
    public static final int SOURCE_DPAD = 0x00000201;
    public static final int SOURCE_GAMEPAD = 0x00000401;
    public static final int SOURCE_TOUCHSCREEN = 0x00001002;
    public static final int SOURCE_MOUSE = 0x00002002;
    public static final int SOURCE_STYLUS = 0x00004002;
    public static final int SOURCE_BLUETOOTH_STYLUS = 0x00008002;
    public static final int SOURCE_TRACKBALL = 0x00010004;
    public static final int SOURCE_TOUCHPAD = 0x00020008;
    public static final int SOURCE_MOUSE_RELATIVE = 0x00020004;
    public static final int SOURCE_JOYSTICK = 0x01000010;
    public static final int SOURCE_HDMI = 0x04000000;
    public static final int SOURCE_SENSOR = 0x08000000;

    public static final int KEYBOARD_TYPE_NONE = 0;
    public static final int KEYBOARD_TYPE_ALPHABETIC = 1;
    public static final int KEYBOARD_TYPE_NON_ALPHABETIC = 2;

    public static final int MOTION_RANGE_X = 0;
    public static final int MOTION_RANGE_Y = 1;
    public static final int MOTION_RANGE_PRESSURE = 2;
    public static final int MOTION_RANGE_SIZE = 3;
    public static final int MOTION_RANGE_TOUCH_MAJOR = 4;
    public static final int MOTION_RANGE_TOUCH_MINOR = 5;
    public static final int MOTION_RANGE_TOOL_MAJOR = 6;
    public static final int MOTION_RANGE_TOOL_MINOR = 7;
    public static final int MOTION_RANGE_ORIENTATION = 8;

    private final int id;
    private final String name;
    private final int vendorId;
    private final int productId;
    private final int sources;
    private final boolean virtual;
    private final boolean external;
    private final List<MotionRange> ranges;

    private InputDevice(int id, String name, int vendorId, int productId, int sources,
                        boolean virtual, boolean external, List<MotionRange> ranges) {
        this.id = id;
        this.name = name;
        this.vendorId = vendorId;
        this.productId = productId;
        this.sources = sources;
        this.virtual = virtual;
        this.external = external;
        this.ranges = ranges;
    }

    // ------------------------------------------------------------------ lista

    private static volatile long loadedGeneration = -1L;
    private static volatile List<InputDevice> devices;
    private static Object controllerInstance;
    private static java.lang.reflect.Method generationMethod;
    private static java.lang.reflect.Method snapshotMethod;

    private static long currentGeneration() {
        try {
            if (generationMethod == null) {
                Class<?> type = Class.forName("dev.tessella.runtime.GuestController");
                controllerInstance = type.getField("INSTANCE").get(null);
                generationMethod = type.getMethod("getSnapshotGeneration");
                snapshotMethod = type.getMethod("getSnapshotJson");
            }
            Object value = generationMethod.invoke(controllerInstance);
            return value instanceof Long ? (Long) value : 0L;
        } catch (Throwable error) {
            return 0L;
        }
    }

    private static void ensure() {
        long currentGen = currentGeneration();
        if (devices != null && currentGen == loadedGeneration) {
            return;
        }
        synchronized (InputDevice.class) {
            currentGen = currentGeneration();
            if (devices != null && currentGen == loadedGeneration) {
                return;
            }
            List<InputDevice> parsed;
            try {
                if (snapshotMethod == null) {
                    Class<?> type = Class.forName("dev.tessella.runtime.GuestController");
                    controllerInstance = type.getField("INSTANCE").get(null);
                    generationMethod = type.getMethod("getSnapshotGeneration");
                    snapshotMethod = type.getMethod("getSnapshotJson");
                }
                String json = (String) snapshotMethod.invoke(controllerInstance);
                parsed = parse(json);
            } catch (Throwable error) {
                Log.w(TAG, "controllerCompat: no InputDevice snapshot", error);
                parsed = new ArrayList<InputDevice>();
            }
            devices = parsed;
            loadedGeneration = currentGen;
            Log.i(TAG, "controllerCompat: InputDevice stand-in answering " + parsed.size()
                    + " device(s) (gen=" + currentGen + ")");
        }
    }

    private static List<InputDevice> parse(String json) {
        List<InputDevice> out = new ArrayList<InputDevice>();
        if (json == null || json.length() == 0) {
            return out;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject entry = array.getJSONObject(i);
                List<MotionRange> ranges = new ArrayList<MotionRange>();
                JSONArray rangeArray = entry.optJSONArray("ranges");
                if (rangeArray != null) {
                    for (int j = 0; j < rangeArray.length(); j++) {
                        JSONObject range = rangeArray.getJSONObject(j);
                        ranges.add(new MotionRange(
                                range.getInt("axis"),
                                range.getInt("source"),
                                (float) range.getDouble("min"),
                                (float) range.getDouble("max"),
                                (float) range.getDouble("flat"),
                                (float) range.getDouble("fuzz"),
                                (float) range.getDouble("resolution")));
                    }
                }
                out.add(new InputDevice(
                        entry.getInt("id"),
                        entry.optString("name", ""),
                        entry.getInt("vid"),
                        entry.getInt("pid"),
                        entry.getInt("sources"),
                        entry.optBoolean("virtual"),
                        entry.optBoolean("external"),
                        ranges));
            }
        } catch (Throwable error) {
            Log.w(TAG, "controllerCompat: bad InputDevice snapshot", error);
        }
        return out;
    }

    public static InputDevice getDevice(int id) {
        ensure();
        synchronized (InputDevice.class) {
            for (InputDevice device : devices) {
                if (device.id == id) {
                    return device;
                }
            }
        }
        return null;
    }

    public static int[] getDeviceIds() {
        ensure();
        synchronized (InputDevice.class) {
            int[] ids = new int[devices.size()];
            for (int i = 0; i < devices.size(); i++) {
                ids[i] = devices.get(i).id;
            }
            return ids;
        }
    }

    // ------------------------------------------------------------------ instância

    public String getName() {
        return name;
    }

    public int getId() {
        return id;
    }

    public int getVendorId() {
        return vendorId;
    }

    public int getProductId() {
        return productId;
    }

    public int getSources() {
        return sources;
    }

    public boolean isVirtual() {
        return virtual;
    }

    public boolean isExternal() {
        return external;
    }

    public boolean isEnabled() {
        return true;
    }

    public boolean supportsSource(int source) {
        return (sources & source) != 0;
    }

    /** The platform's own shape: a List, not an array. */
    public List<MotionRange> getMotionRanges() {
        return Collections.unmodifiableList(ranges);
    }

    public MotionRange getMotionRange(int axis) {
        return getMotionRange(axis, SOURCE_ANY);
    }

    public MotionRange getMotionRange(int axis, int source) {
        for (MotionRange range : ranges) {
            if (range.axis == axis && (source == SOURCE_ANY || range.source == source)) {
                return range;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return "InputDevice(" + id + ": " + name + ")";
    }

    /**
     * One axis of one device, with the platform's surface. The values are
     * the physical device's own: the stand-in changes the identity, never
     * the range the hardware really carries.
     */
    public static final class MotionRange {
        private final int axis;
        private final int source;
        private final float min;
        private final float max;
        private final float flat;
        private final float fuzz;
        private final float resolution;

        private MotionRange(int axis, int source, float min, float max,
                            float flat, float fuzz, float resolution) {
            this.axis = axis;
            this.source = source;
            this.min = min;
            this.max = max;
            this.flat = flat;
            this.fuzz = fuzz;
            this.resolution = resolution;
        }

        public int getAxis() {
            return axis;
        }

        public int getSource() {
            return source;
        }

        public float getMin() {
            return min;
        }

        public float getMax() {
            return max;
        }

        public float getFlat() {
            return flat;
        }

        public float getFuzz() {
            return fuzz;
        }

        public float getResolution() {
            return resolution;
        }

        public float getRange() {
            return max - min;
        }

        public boolean isFromSource(int source) {
            return (this.source & source) != 0;
        }
    }
}