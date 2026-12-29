// SPDX-License-Identifier: GPL-3.0-only
package org.libsdl.app;

/** Which pads lose the word SDL refuses them for, and that real keyboards keep it. */
public final class PadNameTest {
    private static int checks;
    private static void same(String expected, String got) { checks++; if (!String.valueOf(expected).equals(String.valueOf(got))) throw new AssertionError("expected " + expected + ", got " + got); }
    public static void main(String[] args) {
        int pad = 0x1006713;   // the Bluetooth pad of GitHub issue 14
        same("Gamepad", PadName.of("Gamepad Keyboard", pad, 6, 0xFFFF));
        same("PG-9076", PadName.of("PG-9076 Keyboard", 0x1002713, 6, 0xFFFF));
        same("Gamepad", PadName.of(" Keyboard", pad, 4, 3));
        same("Xbox Wireless Controller", PadName.of("Xbox Wireless Controller", pad, 6, 0xFFFF));
        same("USB Keyboard", PadName.of("USB Keyboard", 0x101, 0, 0));
        same("Usb Keyboard Consumer Control", PadName.of("Usb Keyboard Consumer Control", pad, 1, 0xFFFF));
        same("Fancy Keyboard", PadName.of("Fancy Keyboard", 0x01000511, 2, 0));
        same("Fancy Keyboard", PadName.of("Fancy Keyboard", 0x501, 6, 0xFFFF));
        same(null, PadName.of(null, pad, 6, 0xFFFF));
        System.out.println("PadName: " + checks + " checks passed");
    }
}