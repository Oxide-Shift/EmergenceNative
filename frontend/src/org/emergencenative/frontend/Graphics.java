// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;

/**
 * The player's graphics quality, one setting for every game: Low, Medium or High, or
 * Recommended, which picks for the device's graphics chip so nobody has to know what theirs can do.
 *
 * High is the full picture, the highest we can run and the one the games were tuned and tested with on the
 * Adreno 740 (AYN Thor): nothing is changed. Medium and Low reduce from there, as far as is reasonable, to ease the
 * load on weaker chips: each step down gives up what is reasonable to give up. What they reduce today is texture filtering (the engine's
 * anisotropic filtering: its own 4x on High, 2x, 1x); the host turns the level into engine options
 * (GameHostActivity, "en.graphics"), and more reductions join there as the engine and the games offer them.
 * Resolution is a separate setting: every game draws at its native 720p (a sharpening upscale to 1080p is planned).
 * Options that change how the games themselves draw (anti-aliasing, the shader path) are deliberately not here:
 * the shadow fix depends on them; and anything that touches the cutscenes' look must pass a frame-by-frame check.
 */
final class Graphics {
    static final String AUTO = "auto", LOW = "low", MEDIUM = "medium", HIGH = "high";
    /** Launch extra: "low", "medium" or "high" (never "auto"). */
    static final String EXTRA = "en.graphics";
    private static final String[] ORDER = {AUTO, LOW, MEDIUM, HIGH};

    private Graphics() {}

    /**
     * The level for this device's graphics chip. A judgement from the chip's class, not a measurement: only the
     * Adreno 740 has been run, and it runs High. The 740's class and above (730 and up), and anything unreadable:
     * High. The class below (Adreno 7xx under 730): Medium. Older or smaller chips: Low.
     */
    static String recommended(Context c) {
        int adreno = Device.info(c).adreno;
        if (adreno == 0 || adreno >= 730) return HIGH;
        if (adreno >= 700) return MEDIUM;
        return LOW;
    }

    /** What the player chose: "auto" unless they picked a level. */
    static String chosen(Context c) {
        String v = Prefs.get(c).getString(Prefs.GRAPHICS, AUTO);
        for (String o : ORDER) if (o.equals(v)) return o;
        return AUTO;
    }

    /** The level games start with. */
    static String effective(Context c) {
        String v = chosen(c);
        return AUTO.equals(v) ? recommended(c) : v;
    }

    /** Steps the setting on: Recommended, Low, Medium, High, and round again. */
    static void next(Context c) {
        String v = chosen(c);
        int i = 0;
        while (i < ORDER.length && !ORDER[i].equals(v)) i++;
        Prefs.get(c).edit().putString(Prefs.GRAPHICS, ORDER[(i + 1) % ORDER.length]).apply();
    }

    static String name(String level) {
        return LOW.equals(level) ? T.t("Low") : HIGH.equals(level) ? T.t("High") : T.t("Medium");
    }

    /** "Recommended: Medium", or the level the player picked. */
    static String label(Context c) {
        String v = chosen(c);
        return AUTO.equals(v) ? T.t("Recommended: ") + name(recommended(c)) : name(v);
    }
}
