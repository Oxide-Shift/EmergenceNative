// SPDX-License-Identifier: GPL-3.0-only
package org.libsdl.app;

import android.view.KeyEvent;

/** A pad on SDL's Android driver, using its existing JNI ABI. No native library of our own. */
public final class TouchPad {
    // Android assigns nonnegative IDs. This is distinct from its virtual keyboard (-1).
    private static final int DEVICE = -24001;
    private static final int[] KEYS = {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT};
    private static volatile boolean enabled, registered, polled;
    private static boolean active, aiming;
    private static float rightX, rightY, gyroX, gyroY;
    private static final float[] axes = {0, 0, 0, 0, -1, -1};

    private TouchPad() {}
    /** Before SDL starts. Keep this device for the session, so input handover never changes user slots. */
    public static void prepare(boolean allow) { enabled = allow; registered = polled = false; }
    public static void enable(boolean allow) {
        enabled = allow;
        if (allow && polled && !registered) poll();
    }

    /** Called by SDL's device poll, under SDL's joystick lock, before physical device discovery. */
    static void poll() {
        polled = true;
        if (!enabled || registered) return;
        // SDL's Android mapping uses six axes. L2/R2 key codes are NOT trigger bindings in that mapping.
        // SDL initializes mapped trigger axes at their minimum when it opens the gamepad.
        SDLControllerManager.nativeAddJoystick(DEVICE, "Emergence Touch", "Emergence Touch v1",
                0, 0, 0x7fdf, 6, 0x3f, 0, false, false, false, false);
        registered = true;
    }
    public static boolean ready() { return registered; }
    public static boolean active() { return active && registered; }
    public static boolean aiming() { return aiming; }
    public static void activate(boolean value) { active = value; if (!value) release(); }
    public static void button(int button, boolean down) {
        if (!active() || button < 0 || button >= KEYS.length) return;
        if (button == 6) aiming = down;
        if (button == 6 || button == 7) { axis(button - 2, down ? 1 : -1); return; }
        if (down) SDLControllerManager.onNativePadDown(DEVICE, KEYS[button], 0);
        else SDLControllerManager.onNativePadUp(DEVICE, KEYS[button], 0);
    }
    public static void stick(int stick, float x, float y) {
        if (!active()) return;
        if (stick == 1) { rightX = x; rightY = y; sendRight(); }
        else {
            axis(0, x); axis(1, y);
        }
    }
    public static void gyro(float x, float y) {
        if (!active()) return;
        gyroX = x; gyroY = y; sendRight();
    }
    private static void sendRight() {
        axis(2, Math.max(-1, Math.min(1, rightX + gyroX)));
        axis(3, Math.max(-1, Math.min(1, rightY + gyroY)));
    }
    private static void axis(int axis, float value) {
        // Android's driver calibrates on its first sample. Send the previous value first, so a first
        // movement/trigger press after SDL opens the pad is not mistaken for that axis's resting value.
        SDLControllerManager.onNativeJoy(DEVICE, axis, axes[axis]);
        if (value != axes[axis]) SDLControllerManager.onNativeJoy(DEVICE, axis, value);
        axes[axis] = value;
    }
    public static void release() {
        aiming = false; rightX = rightY = gyroX = gyroY = 0;
        if (!registered) return;
        for (int i = 0; i < KEYS.length; i++) if (i != 6 && i != 7) SDLControllerManager.onNativePadUp(DEVICE, KEYS[i], 0);
        for (int i = 0; i < 6; i++) axis(i, i < 4 ? 0 : -1);
    }
}
