package com.rsps1008.fcmguard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.provider.Settings;
import android.view.Display;

/** Saves and verifies the original display density before a temporary Timeline repair. */
final class TimelineDisplayDensity {
    private static final String PREFS = "timeline_density_restore";
    private static final String SAVED = "saved";
    private static final String ORIGINAL = "original";
    private static final String ORIGINAL_BASE = "original_base";
    private static final String SNAPSHOT_VERSION = "snapshot_version";

    static boolean begin(Context context) {
        if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean(SAVED, false)) return false;
        try {
            Object wm = windowManager();
            int base = readDensity(wm, "getBaseDisplayDensity");
            int physical = readDensity(wm, "getInitialDisplayDensity");
            String value = Settings.Secure.getString(context.getContentResolver(), "display_density_forced");
            int override = validatedOverride(value, base, physical);
            DisplayManager manager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
            if (display == null) return false;
            Point size = new Point();
            display.getRealSize(size);
            int target = Math.min(size.x, size.y) * 160 / 640;
            if (target < 72) return false;
            if (!prefs.edit().putInt(ORIGINAL, override).putInt(ORIGINAL_BASE, base)
                    .putInt(SNAPSHOT_VERSION, 1).putBoolean(SAVED, true).commit()) return false;
            setDensity(wm, target);
            if (readDensity(wm, "getBaseDisplayDensity") != target) {
                restore(context);
                return false;
            }
            return true;
        } catch (Throwable error) {
            restore(context);
            return false;
        }
    }

    /** Returns zero only when there is no override and the actual density matches the physical one. */
    static int validatedOverride(String value, int base, int physical) {
        if (base <= 0 || physical <= 0) throw new IllegalArgumentException("Invalid display density");
        if (value == null || value.trim().isEmpty()) {
            if (base != physical) throw new IllegalStateException("Density override cannot be determined");
            return 0;
        }
        int override = Integer.parseInt(value.trim());
        if (override <= 0 || override != base) throw new IllegalStateException("Density readings disagree");
        return override;
    }

    static boolean restore(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(SAVED, false)) return true;
        try {
            int original = prefs.getInt(ORIGINAL, 0);
            // A legacy zero did not record the actual density. Never reset it blindly.
            if (!prefs.contains(SNAPSHOT_VERSION) && original <= 0) return false;
            int expected = prefs.getInt(ORIGINAL_BASE, original);
            if (expected <= 0) return false;
            Object wm = windowManager();
            Class<?> iface = Class.forName("android.view.IWindowManager");
            if (original > 0) {
                setDensity(wm, original);
            } else {
                iface.getMethod("clearForcedDisplayDensityForUser", int.class, int.class).invoke(wm, 0, 0);
            }
            String actual = Settings.Secure.getString(context.getContentResolver(), "display_density_forced");
            if (original > 0 ? !Integer.toString(original).equals(actual) : actual != null && !actual.isEmpty()) return false;
            if (readDensity(wm, "getBaseDisplayDensity") != expected) return false;
            return prefs.edit().clear().commit();
        } catch (Throwable error) {
            return false;
        }
    }

    private static Object windowManager() throws Exception {
        return Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null);
    }

    private static int readDensity(Object wm, String method) throws Exception {
        return (Integer) Class.forName("android.view.IWindowManager").getMethod(method, int.class).invoke(wm, 0);
    }

    private static void setDensity(Object wm, int density) throws Exception {
        Class.forName("android.view.IWindowManager")
                .getMethod("setForcedDisplayDensityForUser", int.class, int.class, int.class)
                .invoke(wm, 0, density, 0);
    }
}
