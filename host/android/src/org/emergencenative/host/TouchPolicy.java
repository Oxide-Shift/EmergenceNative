// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** Visibility follows the last input source, except on built-in pads in Auto. No Android types. */
public final class TouchPolicy {
    public static final int AUTO = 0, ON = 1, OFF = 2;
    public int mode = AUTO;
    public boolean touchscreen, builtIn, physicalUsed, suspended;
    public boolean available() { return touchscreen && mode != OFF && (mode == ON || !builtIn); }
    public boolean visible() { return available() && !physicalUsed && !suspended; }
    /**
     * A finger went down. True when a controller had the game until now: that finger only brings the layer
     * back, and does nothing in the game until it lifts.
     */
    public boolean touch() { boolean was = physicalUsed; physicalUsed = false; return was; }
    public void controller() { physicalUsed = true; }

    // Android's InputDevice.SOURCE_GAMEPAD and SOURCE_JOYSTICK, and what pad() answers.
    public static final int GAMEPAD = 0x401, JOYSTICK = 0x1000010;
    public static final int NO_PAD = 0, PAD = 1, BUILT_IN_PAD = 2;
    /**
     * Whether a device is a game pad, from what it can be seen to have. A source flag alone is not enough: a
     * fingerprint reader or a sensor may report itself as a gamepad or a joystick. A pad has face buttons (A
     * and B), or a stick (X and Y) and at least one of them.
     */
    public static int pad(int sources, boolean hasA, boolean hasB, boolean axisX, boolean axisY,
            boolean isVirtual, boolean isExternal) {
        if (isVirtual) return NO_PAD;
        boolean buttons = (sources & GAMEPAD) == GAMEPAD && hasA && hasB;
        boolean stick = (sources & JOYSTICK) == JOYSTICK && axisX && axisY && (hasA || hasB);
        return !buttons && !stick ? NO_PAD : isExternal ? PAD : BUILT_IN_PAD;
    }

    // Which set of controls the game needs right now. FULL is also what shows while the engine has said nothing.
    // (A game with no front end known here only ever leaves FULL for a cutscene in a map.)
    public static final int FULL = 0, MENU = 1, CUTSCENE = 2;
    /**
     * From what the engine reports (GameHostActivity.onGameState): its place, "Package / Level" or a package
     * alone, and whether a cutscene is playing. The place is the package loaded last, so it wanders (Core,
     * GuidCache, Art_DLC4, a weapon's package), and only two kinds of it say anything: the game's front end
     * (in any letter case: a lobby reports it in lower case) is MENU, and a map (SP_, MP_ or the campaign's GearGame_P) is the game, or
     * CUTSCENE while a cutscene plays in it. Anything else, a null or empty place among it, leaves the set as
     * it was, and so does the cutscene flag outside a map: Gears 2's menu background counts as a cutscene.
     * previous: what this answered last time; FULL before the first report.
     */
    public static int state(String game, String place, boolean cinematic, int previous) {
        String menus = "gow1".equals(game) ? "WarAnnexMenus" : "gow2".equals(game) || "gow3".equals(game) || "gowj".equals(game) ? "GearStart" : null;
        if (place == null) return previous;
        int cut = place.indexOf(" / ");
        String first = (cut < 0 ? place : place.substring(0, cut)).trim();
        String second = cut < 0 ? "" : place.substring(cut + 3).trim();
        // A map in either half is the game: Gears 3 reports a running match as "gearstart / MP_Academy", its
        // front end's name still in the first half (seen on a Thor, 2026-12-23: the menu set stood over a match).
        // "GearGame_P chapter=0" is the campaign's own map (Gears 2, 3 and Judgment). A level loaded again after the
        // main menu names no SP_ package any more, and the menu's set stood over it (Gears 3's log, 2026-12-27).
        boolean campaign = "GearStart".equals(menus) && first.regionMatches(true, 0, "GearGame_P", 0, 10);
        if (campaign || map(first) || map(second)) return cinematic ? CUTSCENE : FULL;
        if (menus != null && menus.equalsIgnoreCase(first)) return MENU;
        return previous;
    }
    private static boolean map(String s) { return s.regionMatches(true, 0, "SP_", 0, 3) || s.regionMatches(true, 0, "MP_", 0, 3); }
    /**
     * At a map load the engine's label changes in steps (its second half clears first, so a package's name may
     * come alone for a moment): a newly reported set counts only once it has been the latest one reported for
     * SETTLE_MS, so the controls do not flash from set to set. The caller supplies monotonic milliseconds.
     */
    public static final long SETTLE_MS = 300;
    public static final class Settle {
        private int settled = FULL, latest = FULL;
        private long since;
        /** The engine reported this set at this time (the same one again changes nothing). */
        public void report(int state, long now) { if (state != latest) { latest = state; since = now; } }
        /** The set to show now. */
        public int settled(long now) { if (latest != settled && now - since >= SETTLE_MS) settled = latest; return settled; }
        /** When to ask again because a newer set is waiting, or 0. */
        public long due() { return latest != settled ? since + SETTLE_MS : 0; }
    }
    /**
     * The line that teaches a menu's way ("swipe to move, tap to choose"): it comes in (over FADE_MS) when the
     * menu's set does, and again when that comes back after at least AWAY_MS of something else, and it stays
     * until the player's first touch in that visit (on the Thor a line that went by itself was gone before
     * anybody looked); from that touch it stays AFTER_MS more, then goes over FADE_MS. Once the player has both
     * swiped and tapped it is not shown again, and goes at once if it is up. While it waits nothing changes:
     * no frame is needed. The caller supplies monotonic milliseconds.
     */
    public static final class Hint {
        public static final long AFTER_MS = 2500, FADE_MS = 300, AWAY_MS = 60000;
        private static final long WAITING = Long.MAX_VALUE;
        private boolean in, shown, swiped, tapped;
        private long since, left, until;   // until: when it is gone; WAITING until the first touch; 0 when it is not up
        /** The menu's set is there, or is not. */
        public void menu(boolean on, long now) {
            if (on == in) return;
            in = on;
            if (!on) { left = now; until = 0; return; }
            if ((swiped && tapped) || (shown && now - left < AWAY_MS)) return;
            shown = true; since = now; until = WAITING;
        }
        /** A finger went down in the menu: the first one of a visit starts the line's last AFTER_MS. */
        public void touched(long now) { if (until == WAITING) until = now + AFTER_MS + FADE_MS; }
        public void swiped(long now) { swiped = true; learned(now); }
        public void tapped(long now) { tapped = true; learned(now); }
        private void learned(long now) { if (swiped && tapped && until != 0 && (until == WAITING || until - now > FADE_MS)) until = now + FADE_MS; }
        /** How much of the line is there, 0..1. */
        public float alpha(long now) {
            if (until == 0 || now >= until) { until = 0; return 0; }
            float in = (now - since) / (float) FADE_MS;
            return Math.max(0f, Math.min(1f, until == WAITING ? in : Math.min(in, (until - now) / (float) FADE_MS)));
        }
        /** When it next changes by itself (it is whole, it starts to go, it is gone), or 0: not up, or waiting for a touch. */
        public long next(long now) {
            if (until == 0 || now >= until) return 0;
            if (now < since + FADE_MS) return since + FADE_MS;
            return until == WAITING ? 0 : now < until - FADE_MS ? until - FADE_MS : until;
        }
        /** Whether it is on its way in or out just now: only then does it need a frame after this one. */
        public boolean moving(long now) {
            return until != 0 && now < until && (now - since < FADE_MS || (until != WAITING && now >= until - FADE_MS));
        }
    }
}