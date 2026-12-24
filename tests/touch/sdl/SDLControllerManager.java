// SPDX-License-Identifier: GPL-3.0-only
package org.libsdl.app;

/** JNI boundary recorder, including Android SDL's first-sample calibration. No native code runs. */
final class SDLControllerManager {
    static int adds, mask, count, axisMask, device;
    static final float[] axes = new float[6];
    static final boolean[] initial = new boolean[6], buttons = new boolean[300];
    static void nativeAddJoystick(int id, String name, String desc, int vendor, int product, int buttons,
            int axes, int axisMask, int hats, boolean rumble, boolean led, boolean accel, boolean gyro) {
        adds++; device = id; mask = buttons; count = axes; SDLControllerManager.axisMask = axisMask;
    }
    static boolean onNativePadDown(int device, int key, int scan) { buttons[key] = true; return true; }
    static boolean onNativePadUp(int device, int key, int scan) { buttons[key] = false; return true; }
    static void onNativeJoy(int device, int axis, float value) {
        if (!initial[axis]) { initial[axis] = true; return; }
        axes[axis] = value;
    }
}
