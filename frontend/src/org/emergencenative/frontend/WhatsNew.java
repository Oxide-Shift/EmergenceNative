// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * "Emergence Native updated": a few short lines on what changed, once after the launcher updates (owner, 2026-12-09:
 * "a modal that pops up that says Emergence Native updated and explains some of the changes... not too bulky").
 * A first start never shows it: the walkthrough marks the version it began on as seen. A version without notes
 * here shows nothing.
 */
final class WhatsNew {
    private WhatsNew() {}

    /** Notes per launcher version, newest first. Keep each to a short line. */
    private static final String[][] NOTES = {
        // Everything since 0.6.0: 0.6.1 and 0.6.2 went out quietly, with no note of their own.
        {"0.6.3",
            "Collectibles has its own section, with a new upper screen: the Crimson Omen fills in as you find them.",
            "Read what you find: a found collectible opens its own text in Gears of War 2, 3 and Judgment, read from your own game. COG tags hang as COG tags.",
            "The games track collectibles themselves now, and show where you are in the campaign.",
            "Gyro aim can be switched and tuned in the in-game overlay.",
            "The screen turns to either landscape side.",
            "Gears of War: the black wedge on Marcus's back is gone, and starting a new campaign is guarded against a crash.",
            "Home, or B on the Library, asks before leaving."},
        // Everything since 0.5.4, the last GitHub release: most players come straight from there.
        {"0.6.0",
            "Collectible finder: every COG tag and document with a hint to where it is. Under Achievements, and on the lower screen while you play.",
            "Gyro aim: turn the device to aim, always or only while aiming down the sights. Off by default; switch it on in Settings > In game.",
            "Keyboard and mouse (early): connect a keyboard and play with WASD and the mouse.",
            "A controls screen in the walkthrough: Select + right stick for brightness, Select + LB / RB for volume, Home for the overlay.",
            "Bigger \"Did you know\" facts while a game loads."},
        {"0.5.5",
            "Gyro aim: turn the device to aim, always or only while aiming down the sights. Off by default; switch it on in Settings > In game.",
            "The walkthrough shows the quick keys for volume and brightness.",
            "Bigger \"Did you know\" facts while a game loads.",
            "Walkthrough buttons fit at larger display and text sizes."},
        {"0.5.4",
            "More disc versions work: European, German, Italian, Spanish and more.",
            "Two copies of a game? Pick one; its title update comes with it.",
            "Discs that can't run yet are flagged up front.",
            "The walkthrough checks versions too."},
    };

    private static String version(MainActivity a) { return a.version().replace("v", ""); }

    private static String[] notes(String v) {
        for (String[] n : NOTES) if (n[0].equals(v)) return n;
        return null;
    }

    /** Marks this version as seen without showing anything (a first start: the walkthrough covers it). */
    static void seen(MainActivity a) { Prefs.get(a).edit().putString(Prefs.NEWS_SEEN, version(a)).apply(); }

    /** Shows the note when this version has one the player has not seen. True when it opened. */
    static boolean offer(MainActivity a) {
        String v = version(a);
        if (v.equals(Prefs.get(a).getString(Prefs.NEWS_SEEN, ""))) return false;
        seen(a);
        return show(a);
    }

    /** Shows this version's note whether seen or not ("--es news show" on the launch intent, for design review). */
    static boolean show(MainActivity a) {
        String v = version(a);
        String[] n = notes(v);
        if (n == null) return false;
        Journal.note("whats new", "shown for " + v);
        LinearLayout p = Screens.panel(a, T.t("Version ") + v, T.t("Emergence Native updated"), null);
        for (int i = 1; i < n.length; i++) {
            LinearLayout row = new LinearLayout(a.ui);
            row.setGravity(Gravity.TOP);
            TextView dot = Ui.text(a.ui, "•", 15.5f, Ui.BLOOD_HOT);
            row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(18), -2));
            row.addView(Ui.text(a.ui, T.t(n[i]), 15.5f, Ui.SECOND), new LinearLayout.LayoutParams(0, -2, 1));
            Kit.add(p, row, -1, -2, i == 1 ? 14 : 8);
        }
        android.view.View ok = Kit.button(a.ui, T.t("Got it"), Plate.PRIMARY, x -> a.closeDialog());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(20); lp.gravity = Gravity.END;
        p.addView(ok, lp);
        a.dialog(p, ok);
        return true;
    }
}
