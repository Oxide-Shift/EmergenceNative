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
        {"0.7.0",
            "Touch controls: play without a controller. A stick under each thumb, a smaller set in menus, and they leave the picture in cutscenes. Settings > In game > Touch controls.",
            "New, and only in Emergence Native: bot teammates in Horde for Gears of War 2 and 3. Switch it on from a game's Details page.",
            "Added DLC support: the All Fronts Collection for Gears of War 2, and RAAM's Shadow, Horde Command Pack, Versus Booster, Fenix Rising and Forces of Nature for Gears of War 3.",
            "Your DLC files are found on your storage by themselves and added in one press.",
            "New frame rates for Gears of War 2 and 3 on each game's Details page: 40 is the recommended step up, 60 is experimental and demanding.",
            "Every game uses much less memory at start, which fixes crashes some devices had within minutes of starting.",
            "More shaders are prepared ahead from players' own play, so fewer stutters the first time you see something. Each game prepares them once after this update.",
            "Save backups to a memory card no longer stop working on some devices."},
        // Also carries 0.6.11's server move: GitHub went from 0.6.7 straight to this one.
        {"0.6.12",
            "Downloads and reports now go to a new, more reliable server. If one server is down, the launcher tries another.",
            "The walkthrough fits every screen: long steps lay out side by side instead of running off the bottom.",
            "Each game's tagline now shows on single-screen handhelds too.",
            "The right stick scrolls long pages, as well as touch.",
            "The device check knows the chips players already use, such as the Odin 3's Adreno 830."},
        {"0.6.11",
            "Downloads and reports now go to a new, more reliable server. If one server is down, the launcher tries another.",
            "Fixed a launcher crash while looking for game files, and one during the opening on some handhelds.",
            "Gears of War: new shader lists from players' play, so fewer stutters the first time you see something."},
        // Everything since 0.6.3 again: 0.6.8 went out quietly and many players will skip it.
        {"0.6.9",
            "Gears of War: a save brought in from another emulator now loads with Continue Campaign.",
            "Gears of War: a rare crash in Embry Square is fixed, and damaged game files now say so instead of crashing.",
            "Gears of War 2: long levels no longer crash on devices that run short of memory areas, such as the Odin 3.",
            "Every controller plays as player 1. For split-screen, switch on Settings > In game > Split-screen with a second controller.",
            "Crash reports say where the game stopped and on which graphics driver. Nothing is sent unless you choose Send.",
            "Cleaner shader lists for all four games; each prepares its shaders once after this update."},
        // Everything since 0.6.3: 0.6.4 to 0.6.7 went out with no note of their own.
        {"0.6.8",
            "Gears of War: a rare crash in Embry Square is fixed, and damaged game files now say so instead of crashing.",
            "Gears of War 2: long levels no longer crash on devices that run short of memory areas, such as the Odin 3.",
            "Every controller plays as player 1. For split-screen, switch on Settings > In game > Split-screen with a second controller.",
            "Crash reports say where the game stopped and on which graphics driver. Nothing is sent unless you choose Send.",
            "Cleaner shader lists for all four games; each prepares its shaders once after this update.",
            "Our own graphics driver is now called Nexus."},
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

    /**
     * The newest note this build carries. A small fix release adds no note of its own: the last one stands, and a
     * player who has read it is not shown it again (it is remembered by the note's version, not the app's).
     */
    private static String[] newest() { return NOTES[0]; }

    /** Marks the newest note as seen without showing anything (a first start: the walkthrough covers it). */
    static void seen(MainActivity a) { Prefs.get(a).edit().putString(Prefs.NEWS_SEEN, newest()[0]).apply(); }

    /** True while the newest note is still to be shown (a notice from the list waits behind it). */
    static boolean pending(MainActivity a) { return !newest()[0].equals(Prefs.get(a).getString(Prefs.NEWS_SEEN, "")); }

    /** Shows the newest note when the player has not seen it. True when it opened. */
    static boolean offer(MainActivity a) {
        if (newest()[0].equals(Prefs.get(a).getString(Prefs.NEWS_SEEN, ""))) return false;
        seen(a);
        return show(a);
    }

    /** Shows the newest note whether seen or not ("--es news show" on the launch intent, for design review). */
    static boolean show(MainActivity a) {
        String v = version(a);
        String[] n = newest();
        if (n == null) return false;
        Journal.note("whats new", "shown for " + v);
        LinearLayout p = Screens.panel(a, T.t("Version ") + v, T.t("Emergence Native updated"), null);
        // The note is long: on a short screen (an Odin 3: 480 dp high) it ran off the top and bottom. The lines scroll
        // inside the panel, which never grows past the screen; the title and the button always show.
        final LinearLayout panel = p;
        final LinearLayout lines = new LinearLayout(a.ui);
        lines.setOrientation(LinearLayout.VERTICAL);
        final android.widget.ScrollView scroll = new android.widget.ScrollView(a.ui) {
            @Override protected void onMeasure(int w, int h) {
                android.graphics.Rect seen = new android.graphics.Rect();
                getWindowVisibleDisplayFrame(seen);
                int cap = Math.max(Ui.dp(90), seen.height() - Ui.dp(32) - Screens.around(panel, this, Ui.dp(210)));
                if (android.view.View.MeasureSpec.getMode(h) != android.view.View.MeasureSpec.UNSPECIFIED) cap = Math.min(cap, android.view.View.MeasureSpec.getSize(h));
                super.onMeasure(w, android.view.View.MeasureSpec.makeMeasureSpec(cap, android.view.View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setFocusable(false);
        scroll.setVerticalFadingEdgeEnabled(true); scroll.setFadingEdgeLength(Ui.dp(28));
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(lines, new android.widget.FrameLayout.LayoutParams(-1, -2));
        android.widget.FrameLayout hold = new android.widget.FrameLayout(a.ui);   // Screens.around measures round a held scroller
        hold.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -2));
        Kit.add(p, hold, -1, -2, 6);
        p = lines;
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
        panel.addView(ok, lp);
        // The button holds the cursor; up and down on it move the lines.
        ok.setOnKeyListener((btn, code, e) -> {
            if (code != android.view.KeyEvent.KEYCODE_DPAD_UP && code != android.view.KeyEvent.KEYCODE_DPAD_DOWN) return false;
            if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) scroll.smoothScrollBy(0, (code == android.view.KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1) * Ui.dp(90));
            return true;
        });
        a.dialog(panel, ok, 760);
        // Something that settles after the note opens (the library taking its place at a start) must not keep the cursor.
        for (int ms : new int[]{400, 1200, 2500}) ok.postDelayed(() -> { if (ok.isAttachedToWindow() && !ok.isFocused()) ok.requestFocus(); }, ms);
        return true;
    }
}
