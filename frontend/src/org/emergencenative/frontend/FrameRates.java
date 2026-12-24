// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import org.emergencenative.host.FrameRate;

final class FrameRates {
    private FrameRates() {}

    static String key(String game) { return "frame_rate_" + game; }

    /**
     * True when the device's own settings hold the screen to 60 Hz (seen on an Odin 3, 2026-12-23: a game's request
     * for the 120 Hz mode is then refused, and 40 frames a second are shown unevenly). Unknown counts as not held.
     */
    static boolean screenHeld(Context c) {
        try {
            float peak = android.provider.Settings.System.getFloat(c.getContentResolver(), "peak_refresh_rate", 0f);
            return peak > 1f && peak < 100f;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static int chosen(Context c, String game) {
        return FrameRate.requested(game, Prefs.get(c).getString(key(game), "30"));
    }
}
