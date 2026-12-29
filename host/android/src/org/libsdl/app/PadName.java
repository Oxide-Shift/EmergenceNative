package org.libsdl.app;

/**
 * The name a controller is given to SDL under. SDL refuses every pad with " Keyboard" in its name (SDL_gamepad.c,
 * SDL_gamepad_blacklist_words) and says nothing about it: a real Bluetooth pad called "Gamepad Keyboard" worked in
 * the launcher and in no game (GitHub issue 14, 2026-12-27). A device Android itself calls a gamepad and a joystick,
 * with a stick and the A and B buttons, is handed over without that word; a real keyboard keeps its name.
 */
final class PadName {
    static final int GAMEPAD = 0x401, JOYSTICK = 0x01000010;   // InputDevice.SOURCE_GAMEPAD, SOURCE_JOYSTICK
    private static final int A_AND_B = 3;                       // the first two bits of SDL's button mask
    private static final String WORD = " Keyboard";

    private PadName() {}

    static String of(String name, int sources, int axes, int buttons) {
        if (name == null || !name.contains(WORD)) return name;
        boolean pad = (sources & GAMEPAD) == GAMEPAD && (sources & JOYSTICK) == JOYSTICK && axes >= 2 && (buttons & A_AND_B) == A_AND_B;
        if (!pad) return name;
        String rest = name.replace(WORD, "").trim();
        return rest.isEmpty() ? "Gamepad" : rest;
    }
}