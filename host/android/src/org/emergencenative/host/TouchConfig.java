// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.view.InputDevice;

/** Settings cross the launcher/game process boundary as extras, never through cached preferences. */
public final class TouchConfig {
    public int mode = TouchPolicy.AUTO, opacity = 90, size = 100, sensitivity = 100;
    /** How the look side works: TouchInput.LOOK_STICK (0, a stick under the thumb) or LOOK_SWIPE (1, the camera follows the finger's speed). */
    public int lookStyle = TouchInput.LOOK_STICK;
    /** aimHold: Aim only while held (off: a tap turns it on, the next one off). runDouble: a second tap keeps the run going. */
    public boolean leftHanded, aimHold, runDouble, fade = true, vibrate = true;
    public static final String PREFIX = "en.touch.";
    public static boolean screen(Context c) {
        return c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
    }
    // What each device was found to be, kept by id: asking for its keys goes to the system every time.
    private static final int SEEN = 16;
    private static final int[] seenId = new int[SEEN], seenKind = new int[SEEN];
    private static int seen, seenNext;
    /** TouchPolicy's NO_PAD, PAD or BUILT_IN_PAD (see TouchPolicy.pad for what counts). Main thread only. */
    public static int kind(InputDevice d) {
        if (d == null) return TouchPolicy.NO_PAD;
        int id = d.getId();
        for (int i = 0; i < seen; i++) if (seenId[i] == id) return seenKind[i];
        boolean[] keys = d.hasKeys(android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.KeyEvent.KEYCODE_BUTTON_B);
        int kind = TouchPolicy.pad(d.getSources(), keys.length > 0 && keys[0], keys.length > 1 && keys[1],
                d.getMotionRange(android.view.MotionEvent.AXIS_X) != null, d.getMotionRange(android.view.MotionEvent.AXIS_Y) != null,
                d.isVirtual(), d.isExternal());
        int at = seen < SEEN ? seen++ : (seenNext = (seenNext + 1) % SEEN);
        seenId[at] = id; seenKind[at] = kind;
        return kind;
    }
    /** A device came, went or changed: it is looked at again when next asked about. */
    public static void forget() { seen = seenNext = 0; }
    public static boolean pad(InputDevice d) { return kind(d) != TouchPolicy.NO_PAD; }
    public static boolean builtIn() {
        // Some USB-connected built-in pads claim to be external (including Odin/Thor).
        String maker = android.os.Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT);
        if (maker.contains("ayn") || maker.contains("retroid") || maker.contains("anbernic")
                || maker.contains("ayaneo") || maker.contains("gpd")) return true;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            int kind = kind(d);
            if (kind == TouchPolicy.NO_PAD) continue;
            String name = d.getName().toLowerCase(java.util.Locale.ROOT);
            if (kind == TouchPolicy.BUILT_IN_PAD || name.contains("odin") || name.contains("thor") || name.contains("retroid")
                    || name.contains("anbernic") || name.contains("ayaneo")) return true;
        }
        return false;
    }
    public static SharedPreferences preferences(Context c) { return c.getSharedPreferences("touch", Context.MODE_PRIVATE); }
    public static TouchConfig load(Context c) {
        SharedPreferences p = preferences(c);
        TouchConfig v = new TouchConfig();
        v.mode = p.getInt("mode", 0); v.opacity = p.getInt("opacity", 90); v.size = p.getInt("size", 100);
        v.sensitivity = p.getInt("sensitivity", 100); v.leftHanded = p.getBoolean("left", false);
        v.aimHold = p.getBoolean("aim_hold", false); v.runDouble = p.getBoolean("run_double", false);
        v.fade = p.getBoolean("fade", true); v.vibrate = p.getBoolean("vibrate", true); v.lookStyle = p.getInt("look_style", 0);
        v.clamp(); return v;
    }
    public void save(Context c) {
        preferences(c).edit().putInt("mode", mode).putInt("opacity", opacity).putInt("size", size)
                .putInt("sensitivity", sensitivity).putBoolean("left", leftHanded).putBoolean("aim_hold", aimHold)
                .putBoolean("run_double", runDouble).putBoolean("fade", fade).putBoolean("vibrate", vibrate)
                .putInt("look_style", lookStyle).apply();
    }
    public void write(Intent in) {
        in.putExtra(PREFIX + "mode", mode).putExtra(PREFIX + "opacity", opacity).putExtra(PREFIX + "size", size)
                .putExtra(PREFIX + "sensitivity", sensitivity).putExtra(PREFIX + "left", leftHanded)
                .putExtra(PREFIX + "aim_hold", aimHold).putExtra(PREFIX + "run_double", runDouble)
                .putExtra(PREFIX + "fade", fade).putExtra(PREFIX + "vibrate", vibrate).putExtra(PREFIX + "look_style", lookStyle);
    }
    public static TouchConfig read(Intent in) {
        TouchConfig v = new TouchConfig();
        if (in != null) {
            v.mode = in.getIntExtra(PREFIX + "mode", 0); v.opacity = in.getIntExtra(PREFIX + "opacity", 90);
            v.size = in.getIntExtra(PREFIX + "size", 100); v.sensitivity = in.getIntExtra(PREFIX + "sensitivity", 100);
            v.leftHanded = in.getBooleanExtra(PREFIX + "left", false);
            v.aimHold = in.getBooleanExtra(PREFIX + "aim_hold", false); v.runDouble = in.getBooleanExtra(PREFIX + "run_double", false);
            v.fade = in.getBooleanExtra(PREFIX + "fade", true); v.vibrate = in.getBooleanExtra(PREFIX + "vibrate", true);
            v.lookStyle = in.getIntExtra(PREFIX + "look_style", 0);
        }
        v.clamp(); return v;
    }
    private void clamp() {
        mode = Math.max(0, Math.min(2, mode)); opacity = Math.max(20, Math.min(100, opacity));
        size = Math.max(70, Math.min(140, size)); sensitivity = Math.max(25, Math.min(250, sensitivity));
        if (lookStyle != TouchInput.LOOK_SWIPE) lookStyle = TouchInput.LOOK_STICK;
    }
    public boolean available(Context c) { return screen(c) && mode != TouchPolicy.OFF && (mode == TouchPolicy.ON || !builtIn()); }
}
