// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

/**
 * The lower screen of a dual-screen handheld, when there really is one.
 *
 * Android also lists other "presentation" displays: an HDMI or USB-C screen, a screen recorder's or casting app's
 * virtual display, the developer option that simulates a second display, and on some single-screen handhelds an
 * output that is listed while nothing is plugged in. Taking any of those for a lower screen put the launcher's
 * controls on a screen the player can't see (a single-screen player, 2026-12-08: "immediately starts the setup as if
 * its a dual screen so can't progress"). A built-in lower panel is switched on, public, and close to square (the
 * Thor's is about 1.15:1, a Duo's about 1.33:1); TVs, monitors and recorder surfaces are 16:9 or wider.
 */
final class Displays {
    private Displays() {}

    static final float MAX_ASPECT = 1.45f;

    /** The real lower screen, or null on a single-screen device. */
    static Display lower(Context c) {
        DisplayManager dm = c.getSystemService(DisplayManager.class);
        if (dm == null) return null;
        boolean mainOn = mainOn(dm);
        for (Display d : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) if (isLowerPanel(d, mainOn)) return d;
        return null;
    }

    static boolean isLowerPanel(Display d, boolean mainOn) {
        if (d == null || d.getDisplayId() == Display.DEFAULT_DISPLAY) return false;
        if ((d.getFlags() & Display.FLAG_PRIVATE) != 0) return false;
        // Off while the main screen is on: not a screen the player can use. (While the whole device sleeps both
        // report off, as the Thor's do, so off alone proves nothing.)
        if (d.getState() != Display.STATE_ON && mainOn) return false;
        android.graphics.Point size = new android.graphics.Point();
        d.getRealSize(size);
        int lo = Math.min(size.x, size.y), hi = Math.max(size.x, size.y);
        if (lo < 400) return false;
        return hi / (float) lo < MAX_ASPECT;
    }

    private static boolean mainOn(DisplayManager dm) {
        Display main = dm.getDisplay(Display.DEFAULT_DISPLAY);
        return main != null && main.getState() == Display.STATE_ON;
    }

    /** For the journal: every presentation display Android lists, and whether it counts as a lower screen. */
    static String describe(Context c) {
        DisplayManager dm = c.getSystemService(DisplayManager.class);
        if (dm == null) return "none";
        StringBuilder b = new StringBuilder();
        boolean mainOn = mainOn(dm);
        for (Display d : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            android.graphics.Point s = new android.graphics.Point();
            d.getRealSize(s);
            if (b.length() > 0) b.append("; ");
            b.append('#').append(d.getDisplayId()).append(' ').append(s.x).append('x').append(s.y)
                    .append(" state ").append(d.getState()).append(" flags 0x").append(Integer.toHexString(d.getFlags()))
                    .append(isLowerPanel(d, mainOn) ? " lower screen" : " not used");
        }
        if (b.length() == 0) return "none";
        return b.append(" (main screen ").append(mainOn ? "on" : "off").append(')').toString();
    }
}
