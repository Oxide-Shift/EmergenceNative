// SPDX-License-Identifier: GPL-3.0-only
package org.libsdl.app;

public final class TouchPadTest {
    private static int checks;
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
    private static void axis(int i, float expected) { check(Math.abs(SDLControllerManager.axes[i] - expected) < .0001f, "axis " + i); }
    public static void main(String[] args) {
        TouchPad.prepare(false); TouchPad.poll(); check(SDLControllerManager.adds == 0, "Off does not register");
        TouchPad.prepare(true); check(!TouchPad.ready(), "wait for SDL poll");
        TouchPad.poll(); TouchPad.poll(); check(SDLControllerManager.adds == 1, "register once");
        check(SDLControllerManager.device < -1, "cannot collide with Android IDs");
        check(SDLControllerManager.count == 6 && SDLControllerManager.axisMask == 63, "six mapped axes");
        check(SDLControllerManager.mask == 0x7fdf, "all game buttons except guide");
        TouchPad.activate(true);
        TouchPad.stick(0, .8f, -.4f); axis(0, .8f); axis(1, -.4f);
        TouchPad.button(6, true); axis(4, 1); check(TouchPad.aiming(), "LT gates gyro");
        TouchPad.button(7, true); axis(5, 1);
        TouchPad.stick(1, .7f, -.6f); TouchPad.gyro(.6f, -.6f); axis(2, 1); axis(3, -1);
        TouchPad.gyro(0, 0); axis(2, .7f); axis(3, -.6f);
        TouchPad.button(6, false); axis(4, -1); check(!TouchPad.aiming(), "LT release");
        int[] keys = {96, 97, 99, 100, 102, 103, 0, 0, 19, 20, 21, 22, 106, 107, 108, 109};
        for (int i = 0; i < keys.length; i++) if (i != 6 && i != 7) {
            TouchPad.button(i, true); check(SDLControllerManager.buttons[keys[i]], "Xbox button " + i);
        }
        TouchPad.activate(false);
        for (boolean pressed : SDLControllerManager.buttons) check(!pressed, "all native keys released");
        for (int i = 0; i < 6; i++) axis(i, i < 4 ? 0 : -1);
        TouchPad.gyro(1, 1); TouchPad.stick(0, 1, 1); TouchPad.button(0, true);
        axis(0, 0); axis(2, 0); check(!SDLControllerManager.buttons[96], "inactive input ignored");
        System.out.println("TouchPadTest: " + checks + " JNI-boundary checks passed (stub; no native runtime)");
    }
}
