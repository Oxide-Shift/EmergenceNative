// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** The layout on real screen shapes, what counts as a pad, and the rules found wanting in review. Plain Java. */
public final class TouchLayoutTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static void near(float a, float b, String message) { check(Math.abs(a - b) < .01f, message + ": " + a + " not " + b); }
    private static final class Pad implements TouchInput.Sink {
        final boolean[] buttons = new boolean[16];
        final float[] axes = new float[4];
        public void button(int b, boolean down) { buttons[b] = down; }
        public void stick(int s, float x, float y) { axes[s * 2] = x; axes[s * 2 + 1] = y; }
        public void control(int c, boolean down) {}
        public void panel() {}
    }
    // Screens in dp with their density: three phones and a tablet.
    private static final String[] NAME = {"16:9", "2:1", "21:9", "4:3"};
    private static final float[][] SCREEN = {{640, 360, 3}, {720, 360, 3}, {840, 360, 3}, {1024, 768, 2}};
    private static final float[] SIZE = {.7f, 1, 1.4f};
    private static final float MARGIN = 10;

    /** As the layer does it: a 10 dp margin inside the glass, nothing cut out. */
    private static TouchLayout screen(int n, float size, boolean left) {
        float d = SCREEN[n][2], w = SCREEN[n][0] * d, h = SCREEN[n][1] * d, m = MARGIN * d;
        TouchLayout l = new TouchLayout();
        l.view(w, h, 0);
        l.fit(m, m, w - 2 * m, h - 2 * m, d, size, left);
        l.zoomOn = true;
        return l;
    }
    private static boolean button(int i) { return i != TouchLayout.FIRE && i != TouchLayout.STICK && !TouchLayout.tag(i); }
    /** How far apart two controls are as drawn; under 0 they overlap. */
    private static float gap(TouchLayout l, int i, int j) {
        float dx = Math.abs(l.cx[i] - l.cx[j]), dy = Math.abs(l.cy[i] - l.cy[j]);
        if (!TouchLayout.tag(i) && !TouchLayout.tag(j)) return (float) Math.hypot(dx, dy) - l.radius[i] - l.radius[j];
        // a tag is a box; a cog is taken as its box too, which only makes the test stricter
        return Math.max(dx - l.halfWidth(i) - l.halfWidth(j), dy - l.radius[i] - l.radius[j]);
    }

    private static void pads() {
        final int KEYBOARD = 0x101, DPAD = 0x201, GAMEPAD = TouchPolicy.GAMEPAD, JOYSTICK = TouchPolicy.JOYSTICK;
        check(GAMEPAD == 0x401 && JOYSTICK == 0x1000010, "Android's source numbers");
        // sources, A, B, X axis, Y axis, virtual, external -> what it is
        Object[][] table = {
                {"phone fingerprint sensor", GAMEPAD | KEYBOARD, false, false, false, false, false, false, TouchPolicy.NO_PAD},
                {"fingerprint sensor with a d-pad", GAMEPAD | DPAD | KEYBOARD, false, false, false, false, false, false, TouchPolicy.NO_PAD},
                {"accelerometer as a joystick", JOYSTICK, false, false, true, true, false, false, TouchPolicy.NO_PAD},
                {"TV remote, d-pad only", DPAD | KEYBOARD, false, false, false, false, false, true, TouchPolicy.NO_PAD},
                {"TV remote that says gamepad", GAMEPAD | DPAD | KEYBOARD, true, false, false, false, false, true, TouchPolicy.NO_PAD},
                {"keyboard", KEYBOARD, false, false, false, false, false, true, TouchPolicy.NO_PAD},
                {"Bluetooth pad", GAMEPAD | JOYSTICK | KEYBOARD, true, true, true, true, false, true, TouchPolicy.PAD},
                {"pad seen as buttons only", GAMEPAD | KEYBOARD, true, true, false, false, false, true, TouchPolicy.PAD},
                {"flight stick, one button", JOYSTICK, true, false, true, true, false, true, TouchPolicy.PAD},
                {"built-in handheld pad", GAMEPAD | JOYSTICK | KEYBOARD, true, true, true, true, false, false, TouchPolicy.BUILT_IN_PAD},
                {"our own virtual pad", GAMEPAD | JOYSTICK, true, true, true, true, true, false, TouchPolicy.NO_PAD}};
        for (Object[] r : table)
            check(TouchPolicy.pad((Integer) r[1], (Boolean) r[2], (Boolean) r[3], (Boolean) r[4], (Boolean) r[5], (Boolean) r[6], (Boolean) r[7])
                    == (Integer) r[8], "pad or not: " + r[0]);
    }

    /** One report after another, as the engine sends them; each row: place, cinematic, the set after it. */
    private static void replay(String game, Object[][] steps) {
        int state = TouchPolicy.FULL;
        for (int n = 0; n < steps.length; n++) {
            state = TouchPolicy.state(game, (String) steps[n][0], (Boolean) steps[n][1], state);
            check(state == (Integer) steps[n][2], game + ", step " + n + ", \"" + steps[n][0] + "\"" + ((Boolean) steps[n][1] ? ", cinematic" : "") + ": " + state);
        }
    }
    /** Which set shows, from what the engine reports: the device's own sequences, then the rule's corners. */
    private static void states() {
        final int FULL = TouchPolicy.FULL, MENU = TouchPolicy.MENU, CUT = TouchPolicy.CUTSCENE;
        check(FULL == 0 && MENU == 1 && CUT == 2, "the three sets");
        // Gears 3 (the Thor's log, 2026-12-23): start-up, the front end, the pregame lobby, a map, and back
        replay("gow3", new Object[][] {
                {"Core", false, FULL}, {"GameFramework", false, FULL}, {"GuidCache", false, FULL},
                {"GearStart", false, MENU}, {"GearStart / GearStart", false, MENU}, {"GearStart / GuidCache_Campaign", false, MENU},
                {"gearstart", false, MENU}, {"GuidCache_Campaign", true, MENU}, {"gearstart", true, MENU},
                {"MP_Gridlock", false, FULL}, {"MP_Gridlock / MP_Gridlock", false, FULL}, {"COG_AssaultRifle", false, FULL},
                {"MP_Gridlock / MP_Gridlock", true, CUT}, {"GuidCache", true, CUT}, {"MP_Gridlock / MP_Gridlock", false, FULL},
                {"SP_Prison_P / SP_Birds", true, CUT}, {"SP_Prison_P / SP_Birds", false, FULL},
                {"gearstart", false, MENU}, {"GearStart / GearStart", false, MENU},
                // a match as Gears 3 really reports it: the front end's name stays in the first half through the load and the play
                {"gearstart / GearStartTransition", false, MENU}, {"gearstart / GEARGAMETDM_NEWB_CONTENT_SF", false, MENU},
                {"gearstart / MP_Academy", false, FULL}, {"gearstart / MP_Academy", true, CUT}, {"gearstart / MP_Academy", false, FULL},
                {"gearstart", false, MENU}});
        // Gears 2: "GearStart" alone, and its menu's background counts as a cutscene
        replay("gow2", new Object[][] {
                {"Core", false, FULL}, {"Engine", false, FULL}, {"GearGame", false, FULL}, {"GearGame_LOC_int", false, FULL},
                {"Startup_int", false, FULL}, {"GuidCache", false, FULL}, {"GearStart", false, MENU}, {"GearStart", true, MENU},
                {"GuidCache_DLC1", true, MENU}, {"GuidCache_DLC3", true, MENU}, {"Art_DLC4", true, MENU},
                {"SP_Hospital_P", false, FULL}, {"SP_Hospital_P / SP_Hospital_01", false, FULL}, {"SP_Hospital_P / SP_Hospital_01", true, CUT},
                {"Art_DLC4", true, CUT}, {"SP_Hospital_P / SP_Hospital_01", false, FULL}, {"Art_DLC4", true, FULL},
                {"GearStart", true, MENU}, {"GuidCache_DLC1", true, MENU}});
        // Gears 1
        replay("gow1", new Object[][] {
                {"Core", false, FULL}, {"EditorResources", false, FULL}, {"WarAnnexMenus", false, MENU}, {"COG_AssaultRifle", false, MENU},
                {"EditorResources", true, MENU}, {"warannexmenus", false, MENU}, {"SP_Prison_P / SP_Birds", false, FULL},
                {"SP_Prison_P / SP_Birds", true, CUT}, {"COG_AssaultRifle", false, CUT}, {"SP_Prison_P / SP_Birds", false, FULL},
                {"MP_Gridlock / MP_Gridlock", false, FULL}, {"WarAnnexMenus / WarAnnexMenus", true, MENU}});
        // Judgment
        replay("gowj", new Object[][] {
                // Judgment as a Thor logged it (2026-12-23): the same front end name as Gears 2 and 3
                {"Core", false, FULL}, {"GameFramework", false, FULL}, {"Startup", false, FULL}, {"GuidCache", false, FULL},
                {"GearStart / GuidCache", false, MENU}, {"GearStart / GearStart", false, MENU}, {"GearStart / GearStart_Skelmeshes", false, MENU},
                {"gearstart / GearStart_Skelmeshes", false, MENU}, {"gearstart / GearStartTransition", false, MENU},
                {"gearstart / GEARGAMETDM_NEWB_CONTENT_SF", false, MENU}, {"gearstart / MP_Gondola_FFA", false, FULL},
                {"gearstart / MP_Gondola_FFA", true, CUT}, {"WarAnnexMenus", true, CUT}, {"SP_Museum_P / SP_Museum", false, FULL},
                {"GearStart / GearStart", false, MENU}});
        // the rule's corners: game, place, cinematic, the set before -> the set
        Object[][] table = {
                // the front end in any letter case, alone or as the first part, trimmed
                // the campaign's map alone, after the main menu: the game
                {"gow3", "GearGame_P chapter=0", false, MENU, FULL}, {"gowj", "geargame_p chapter=12", false, MENU, FULL}, {"gow2", "GearGame_P", true, MENU, CUT},
                {"gow3", "GearGame_P chapter=0 / GuidCache", false, MENU, FULL}, {"gow1", "GearGame_P chapter=0", false, MENU, MENU}, {"gow3", "GearGame", false, MENU, MENU},
                {"gow2", "GEARSTART", false, FULL, MENU}, {"gow2", " GearStart ", false, CUT, MENU}, {"gow2", "GearStart  / Anything", true, FULL, MENU},
                {"gow1", "WARANNEXMENUS / x", false, FULL, MENU},
                // each game has its own; another's is any other package
                {"gow1", "GearStart / GearStart", false, FULL, FULL}, {"gow1", "GearStart", true, CUT, CUT}, {"gow2", "WarAnnexMenus", false, FULL, FULL},
                {"gow3", "WarAnnexMenus", true, MENU, MENU},
                // near misses are other packages: nothing changes, whatever it was
                {"gow2", "GearStartX", false, FULL, FULL}, {"gow2", "GearStartX / GearStart", true, FULL, FULL}, {"gow2", "XGearStart", false, CUT, CUT},
                {"gow2", "GearStar", false, FULL, FULL}, {"gow2", "Gear Start", false, FULL, FULL}, {"gow2", "GearStart/GearStart", false, FULL, FULL},
                {"gow2", "GearStart /", false, FULL, FULL}, {"gow2", " / GearStart", false, FULL, FULL}, {"gow1", "WarAnnexMenu", false, FULL, FULL},
                {"gow1", "WarAnnexMenusX", true, FULL, FULL},
                // a map is SP_ or MP_ in any case, in either part (Gears 3: "gearstart / MP_Academy" is a match)
                {"gow2", "sp_prison_p", false, MENU, FULL}, {"gow2", "mp_gridlock / x", true, MENU, CUT}, {"gow2", "Core / SP_Birds", false, MENU, FULL},
                {"gow2", "GuidCache / MP_Gridlock", true, FULL, CUT}, {"gow2", "SP", false, MENU, MENU}, {"gow2", "MP", true, MENU, MENU},
                {"gow2", "SPX_Level", false, MENU, MENU}, {"gow2", "XSP_Level", true, MENU, MENU}, {"gow2", "SP_", false, MENU, FULL},
                {"gow2", " MP_Gridlock / MP_Gridlock", true, FULL, CUT}, {"gow2", "SP_Prison_P / GearStart", false, MENU, FULL},
                // the cutscene flag outside a map is ignored
                {"gow3", "Core", true, FULL, FULL}, {"gow3", "GuidCache", false, CUT, CUT}, {"gow3", "Art_DLC4", true, MENU, MENU},
                // nothing, or nothing usable: as it was
                {"gow2", null, false, FULL, FULL}, {"gow2", null, true, FULL, FULL}, {"gow2", null, false, MENU, MENU}, {"gow2", "", true, CUT, CUT},
                {"gow2", "", true, FULL, FULL}, {"gow2", "   ", false, MENU, MENU}, {"gow2", " / ", true, FULL, FULL},
                // a game not known here has no front end, but its maps are maps
                {null, "GearStart / GearStart", false, FULL, FULL}, {null, null, true, FULL, FULL}, {"", "GearStart", false, FULL, FULL},
                {"GOW2", "GearStart", false, FULL, FULL}, {"other", "SP_Level", true, FULL, CUT}, {null, "MP_Level", true, MENU, CUT}};
        for (Object[] r : table)
            check(TouchPolicy.state((String) r[0], (String) r[1], (Boolean) r[2], (Integer) r[3]) == (Integer) r[4],
                    "the set for " + r[0] + " at \"" + r[1] + "\"" + ((Boolean) r[2] ? ", cinematic" : "") + " after " + r[3]);
        settles();
    }
    /** A reported set counts after 300 ms as the latest one; the clock is the test's own. */
    private static void settles() {
        final int FULL = TouchPolicy.FULL, MENU = TouchPolicy.MENU, CUT = TouchPolicy.CUTSCENE;
        check(TouchPolicy.SETTLE_MS == 300, "the settle time");
        TouchPolicy.Settle s = new TouchPolicy.Settle();
        check(s.settled(0) == FULL && s.due() == 0, "nothing reported: the full set, nothing waiting");
        check(s.settled(1000000) == FULL && s.due() == 0, "however long");
        s.report(FULL, 1000); check(s.due() == 0, "the set that is showing, reported: nothing waits");
        s.report(MENU, 2000); check(s.settled(2000) == FULL && s.due() == 2300, "a new set waits 300 ms");
        check(s.settled(2299) == FULL, "not at 299 ms"); check(s.settled(2300) == MENU && s.due() == 0, "at 300 ms it shows");
        // the same set reported again does not start the wait again
        s.report(CUT, 5000); s.report(CUT, 5200); check(s.due() == 5300 && s.settled(5300) == CUT, "reported twice: counted from the first");
        // a map load out of the front end, as the engine tells it: the package's name alone, then the level
        TouchPolicy.Settle load = new TouchPolicy.Settle();
        load.report(TouchPolicy.state("gow2", "GearStart / GearStart", false, FULL), 0); check(load.settled(300) == MENU, "in the front end");
        load.report(TouchPolicy.state("gow2", "SP_Prison_P", true, MENU), 10000); check(load.settled(10050) == MENU, "the label flickers: the menu stays");
        load.report(TouchPolicy.state("gow2", "GearStart / GearStart", false, CUT), 10080);
        check(load.due() == 0 && load.settled(10400) == MENU && load.settled(99999) == MENU, "back before it settled: nothing ever changed");
        load.report(TouchPolicy.state("gow2", "sp_prison_p", false, MENU), 20000);
        load.report(TouchPolicy.state("gow2", "SP_Prison_P / SP_Birds", true, FULL), 20100);
        check(load.settled(20299) == MENU && load.settled(20350) == MENU, "each new set starts its own wait: no full set in between");
        check(load.due() == 20400 && load.settled(20400) == CUT, "the cutscene 300 ms after it was first reported");
        load.report(FULL, 30000); load.report(CUT, 30100); load.report(FULL, 30200); load.report(CUT, 30250);
        check(load.settled(30500) == CUT && load.due() == 0, "a flicker that ends where it began shows nothing");
        load.report(FULL, 40000); load.report(MENU, 40200); load.report(FULL, 40290);
        check(load.settled(40300) == CUT && load.settled(40589) == CUT && load.settled(40590) == FULL, "the wait is from the last change");
    }

    /** A menu's and a cutscene's sets on every screen shape, size setting and hand. */
    private static void sets() {
        final int A = TouchLayout.COVER, B = TouchLayout.MELEE, X = TouchLayout.USE, Y = TouchLayout.EYE;
        for (int n = 0; n < SCREEN.length; n++) for (float size : SIZE) for (int hand = 0; hand < 2; hand++) for (int state = TouchPolicy.MENU; state <= TouchPolicy.CUTSCENE; state++) {
            // a menu is laid out the same for either hand: its few buttons are in two columns at the side edges
            boolean menu = state == TouchPolicy.MENU, lefty = hand == 1 && !menu;
            TouchLayout full = screen(n, size, lefty), l = screen(n, size, hand == 1);
            // what the player did to the game's set in the editor must not move a menu's or a cutscene's
            l.x[A] = .5f; l.y[A] = .5f; l.scale[A] = 1.8f; l.x[B] = .5f; l.scale[B] = 1.8f; l.x[TouchLayout.PAUSE] = .1f; l.scale[TouchLayout.STICK] = .65f;
            l.zoomOn = false; l.state = state;
            check(l.fit(l.left, l.top, l.width, l.height, l.density, size, hand == 1), "another set is a change");
            check(!l.fit(l.left, l.top, l.width, l.height, l.density, size, hand == 1), "the same set again is none");
            if (menu) {
                check(!l.fit(l.left, l.top, l.width, l.height, l.density, size, hand != 1), "in a menu the other hand changes nothing");
                l.fit(l.left, l.top, l.width, l.height, l.density, size, hand == 1);
            }
            String at = (menu ? " (menu, " : " (cutscene, ") + NAME[n] + ", " + Math.round(size * 100) + "%, " + (hand == 1 ? "left" : "right") + "-handed)";
            float d = l.density, right = l.left + l.width, bottom = l.top + l.height;
            // the 16:9 picture in the middle of the glass, and the strip at each side of it that no menu writes in
            float glassW = l.fullRight - l.fullLeft, pictureW = Math.min(glassW, (l.fullBottom - l.fullTop) * 16 / 9), pictureLeft = l.fullLeft + (glassW - pictureW) / 2;
            float least = TouchLayout.TARGET_DP * d / 2;
            for (int i = 0; i < TouchLayout.COUNT; i++) {
                boolean corner = i >= TouchLayout.LT;
                // a menu: the tags, and B, X and Y (no A: a tap anywhere is A; no stick: the glass is swiped). A cutscene: the tags, A, the stick.
                boolean there = menu ? TouchLayout.tag(i) || i == B || i == X || i == Y : !corner && (TouchLayout.tag(i) || i == TouchLayout.STICK || i == A);
                check(l.shown(i) == there, "which controls are there: " + i + at);
                if (!there || i == TouchLayout.STICK) continue;
                float r = l.radius[i], hw = l.halfWidth(i);
                check(l.cx[i] - hw >= l.left - .01f && l.cx[i] + hw <= right + .01f, "inside the safe rectangle across: " + i + at);
                check(l.cy[i] + r <= bottom + .01f, "inside the safe rectangle down: " + i + at);
                if (menu && TouchLayout.tag(i)) {
                    // a menu's tags: two columns at the side edges, clear of the top, the bottom and the middle, where the menus write
                    boolean rightSide = i == TouchLayout.RB || i == TouchLayout.RT;
                    near(hw, r * TouchLayout.EDGE_WIDE, "a column's tag is narrower than a top tag" + at);
                    float strip = pictureLeft + pictureW * TouchLayout.EDGE_STRIP - l.left;
                    near(r, Math.min(.034f * Math.min(l.height, TouchLayout.MAX_DP * d / .086f) * size, Math.max(TouchLayout.EDGE_MIN_DP * d, strip) / 2 / TouchLayout.EDGE_WIDE),
                            "one size for all seven, the size setting applied, held to the strip: " + i + at);
                    if (size <= 1) check(r >= full.radius[TouchLayout.PANEL] - .01f, "up to 100% no smaller than a top tag in the game: " + i + at);
                    check(hw * 2 >= TouchLayout.EDGE_MIN_DP * d * Math.min(1, size) - .01f, "wide enough to read: " + i + at);
                    check(l.cy[i] - r > l.top + l.height * .1f && l.cy[i] + r < l.top + l.height * .9f, "in the middle four fifths of the height, clear of the corners: " + i + at);
                    if (rightSide) {
                        near(l.cx[i], l.cx[X], "RB and RT are over the cogs, on their line: " + i + at);
                        check(l.cx[i] - hw >= l.cx[X] - l.radius[X] - .01f, "and no nearer the menu's text than the cogs: " + i + at);
                    } else {
                        near(l.cx[i] - hw, l.left, "the left column is against the safe rectangle's edge: " + i + at);
                        check(l.cx[i] + hw <= pictureLeft + pictureW * TouchLayout.EDGE_STRIP + .01f, "inside the strip no menu writes in (Gears 2's lobby starts at .069): " + i + at);
                    }
                    // a row is a thumb's height: half of 44 dp up and down from its middle is this tag's
                    check(l.hit(l.cx[i], l.cy[i] - least * .98f, false) == i && l.hit(l.cx[i], l.cy[i] + least * .98f, false) == i, "a target 44 dp high: " + i + at);
                    check(l.hit(l.cx[i] - least * .98f, l.cy[i], false) == i && l.hit(l.cx[i] + least * .98f, l.cy[i], false) == i, "and 44 dp wide: " + i + at);
                } else if (TouchLayout.tag(i)) {
                    // a cutscene's three stay along the top: it has its words at the bottom
                    near(l.cy[i] - r, TouchLayout.TAG_GAP_DP * d, "a tag's top edge is 8 dp under the top" + at);
                    near(r, full.radius[i], "as large as in the game: " + i + at);
                    near(hw, r * TouchLayout.TAG_WIDE, "and as wide: " + i + at);
                    near(l.cx[i], full.cx[i], "in a cutscene a tag is where the game's set has it: " + i + at);
                } else {
                    check(l.cy[i] - r >= l.top - .01f, "under the safe top: " + i + at);
                    check(r >= TouchLayout.MIN_DP * d * size - .01f && r <= TouchLayout.MAX_DP * d * size + .01f, "between 20 and 46 dp at 100%: " + i + " is " + r / d + at);
                    near(r, Math.max(TouchLayout.MIN_DP * d, (menu ? TouchLayout.MENU_RADIUS : TouchLayout.CUTSCENE_RADIUS) * Math.min(l.height, TouchLayout.MAX_DP * d / .086f)) * size,
                            "a modest cog, the size setting applied, the editor's size not: " + i + at);
                    if (menu) {
                        // the column: at the right edge, a few dp in, about the middle of the height; nothing in the lower corners or the middle
                        near(right - l.cx[i] - r, TouchLayout.COLUMN_IN_DP * d, "the column is 4 dp inside the right edge: " + i + at);
                        check(l.cy[i] - r > l.top + l.height * .1f && l.cy[i] + r < l.top + l.height * .9f, "in the middle four fifths of the height, clear of the corners: " + i + at);
                        check(l.cx[i] - r > l.left + l.width * .85f, "in the last seventh of the width, clear of the menu's own text: " + i + at);
                        check(r <= .07f * Math.min(l.height, TouchLayout.MAX_DP * d / .086f) * size + .01f, "no larger than it was in the diamond: " + i + at);
                    } else {
                        // the run of blood under a cog (0.3 of a radius and its drop) stays in the rectangle too
                        check(l.cy[i] + r * 1.4f <= bottom + .01f, "room under it: " + i + at);
                        check(lefty ? l.cx[i] < l.left + l.width * .3f : l.cx[i] > l.left + l.width * .7f, "in the corner's third across: " + i + at);
                        check(l.cy[i] > l.top + l.height * .45f, "in the lower half: " + i + at);
                        check((l.cx[i] < l.divider) == lefty, "on the look side: " + i + at);
                    }
                }
                check(l.hit(l.cx[i], l.cy[i], false) == i, "its own middle: " + i + at);
                for (int k = 0; k < 16; k++) {
                    double a = k * Math.PI / 8;
                    float part = TouchLayout.tag(i) && !menu ? .6f : .98f;   // (a cutscene's tags as the game's set is tested: Pause and Scores are a hair apart there)
                    float px = l.cx[i] + (float) Math.cos(a) * hw * part, py = l.cy[i] + (float) Math.sin(a) * r * part;
                    check(l.hit(px, py, false) == i, "what is drawn is its own: " + i + " towards " + k + at);
                }
                // a thumb gets at least what a top tag gives it in the game
                if (TouchLayout.tag(i)) check(l.hit(l.cx[i], l.cy[i] + (menu ? Math.min(r * 1.7f, least * .98f) : r * 1.7f), false) == i, "a tag answers a little under what is drawn: " + i + at);
                // nothing that is there lies over anything else that is there, at any size: cog on cog, cog on tag, tag on tag
                for (int j = i + 1; j < TouchLayout.COUNT; j++) {
                    if (!l.shown(j) || j == TouchLayout.STICK) continue;
                    boolean pair = i == TouchLayout.PAUSE && j == TouchLayout.SCORES;   // as in the game's set, and only up to 100%
                    if (!menu && TouchLayout.tag(i) && TouchLayout.tag(j)) { if (size <= 1) check(gap(l, i, j) >= (pair ? -d : 0), "tags apart: " + i + "/" + j + at); }
                    else check(gap(l, i, j) >= 0, "drawn apart: " + i + "/" + j + " by " + gap(l, i, j) / d + " dp" + at);
                }
            }
            if (menu) {
                // Y on top, X in the middle, B at the bottom; one size; evenly apart
                float r = l.radius[X];
                near(l.radius[B], r, "one size" + at); near(l.radius[Y], r, "one size" + at);
                near(l.cx[Y], l.cx[X], "one column" + at); near(l.cx[B], l.cx[X], "one column" + at);
                check(l.cy[Y] < l.cy[X] && l.cy[X] < l.cy[B], "Y, X, B from the top" + at);
                near(l.cy[X] - l.cy[Y], l.cy[B] - l.cy[X], "evenly apart" + at);
                // two columns of five rows, the same rows on both sides: LB, LT and the three top tags; RB, RT, Y, X, B
                int[] leftColumn = {TouchLayout.LB, TouchLayout.LT, TouchLayout.PANEL, TouchLayout.PAUSE, TouchLayout.SCORES}, rightColumn = {TouchLayout.RB, TouchLayout.RT, Y, X, B};
                for (int k = 0; k < 5; k++) {
                    near(l.cy[leftColumn[k]], l.cy[rightColumn[k]], "the same row on both sides: " + k + at);
                    near(l.cx[leftColumn[k]], l.cx[leftColumn[0]], "the left column is one line: " + k + at);
                    check(l.cx[leftColumn[k]] < l.left + l.width * .15f && l.cx[rightColumn[k]] > l.left + l.width * .85f, "the columns are at the two edges, for either hand: " + k + at);
                    if (k == 0) continue;
                    float pitch = l.cy[rightColumn[k]] - l.cy[rightColumn[k - 1]], rr = Math.max(l.radius[rightColumn[k]], l.radius[leftColumn[k]]);
                    check(pitch >= TouchLayout.TARGET_DP * d - .01f, "a row is at least 44 dp high: " + k + at);
                    check(pitch <= Math.max(TouchLayout.TARGET_DP * d, rr * 2 + TouchLayout.TAG_GAP_DP * d * size) + .01f, "and no more than its cog or tag and 8 dp (at 100%): " + k + at);
                }
                near(l.cy[TouchLayout.RB] - (l.cy[TouchLayout.RT] - l.cy[TouchLayout.RB]) / 2 - l.top, bottom - l.cy[B] - (l.cy[B] - l.cy[X]) / 2, "the columns are centred on the height" + at);
                if (size <= 1) near(l.cy[B] - l.cy[X], Math.max(TouchLayout.TARGET_DP * d, r * 2 + TouchLayout.TAG_GAP_DP * d * size), "up to 100% two cogs are 8 dp apart, or a thumb's 44 dp from middle to middle" + at);
                // everything else is the surface: the middle, the top, the bottom, the corners, the edges of the glass
                float[][] free = {{.5f, .5f}, {.05f, .97f}, {.95f, .97f}, {.5f, .97f}, {.05f, .03f}, {.95f, .03f}, {.5f, .03f}, {.2f, .05f}, {.8f, .05f}, {.3f, .7f}, {.7f, .3f}, {.6f, .08f}, {.12f, .5f}, {.86f, .5f}};
                for (float[] p : free) check(l.hit(l.left + l.width * p[0], l.top + l.height * p[1], false) == TouchLayout.SURFACE, "free for the menu and the swipe: " + p[0] + ", " + p[1] + at);
                check(l.hit(l.fullLeft, l.fullBottom, false) == TouchLayout.SURFACE && l.hit(l.fullRight, l.fullBottom, false) == TouchLayout.SURFACE, "out to the corners of the glass" + at);
                check(l.hit(l.fullLeft, l.fullTop, false) == TouchLayout.SURFACE && l.hit(l.fullRight, l.fullTop, false) == TouchLayout.SURFACE, "the upper corners too" + at);
                // the caption: in the band under the picture's lowest text (Gears 2's copyright ends at .921), on the glass, over no control
                float half = 13 * d * .8f, cy = l.captionY(half), glassH = l.fullBottom - l.fullTop, pictureH = Math.min(glassH, glassW * 9 / 16), pictureBottom = l.fullTop + (glassH + pictureH) / 2;
                check(cy - half >= pictureBottom - pictureH * TouchLayout.CAPTION_BAND - .01f, "the caption is under the menus' last line" + at);
                check(cy + half <= l.fullBottom - TouchLayout.CAPTION_GAP_DP * d + .01f, "and on the glass" + at);
                for (int i = 0; i < TouchLayout.COUNT; i++) if (l.shown(i) && i != TouchLayout.STICK) check(l.cy[i] + l.radius[i] < cy - half, "no control reaches down to the caption: " + i + at);
            } else {
                // the stick is as in the game's set (its resting place the default one), on its own side
                float ring = l.radius[TouchLayout.STICK], sx = l.cx[TouchLayout.STICK], r = l.radius[A];
                check(lefty ? sx - ring >= l.divider - .01f : sx + ring <= l.divider + .01f, "the ring keeps to its side" + at);
                near(sx, full.cx[TouchLayout.STICK], "the stick rests where it does in the game" + at);
                if (size <= 1) near(ring / full.radius[TouchLayout.STICK], 1, "and is as large (the editor's size is the game's only)" + at);
                near(bottom - l.cy[A], r * (1 + TouchLayout.FACE_LOW), "A's place from the bottom, in radii" + at);
                near(lefty ? l.cx[A] - l.left : right - l.cx[A], r * (1 + TouchLayout.FACE_SIDE), "A's place from the side, in radii" + at);
            }
            // nowhere on the glass does a touch reach a control that is not there
            for (int gx = 0; gx <= 60; gx++) for (int gy = 0; gy <= 40; gy++) {
                int hit = l.hit(l.fullLeft + (l.fullRight - l.fullLeft) * gx / 60f, l.fullTop + (l.fullBottom - l.fullTop) * gy / 40f, false);
                check(hit < 0 || hit >= TouchLayout.COUNT || (l.shown(hit) && hit != TouchLayout.STICK), "a touch found a control that is not there: " + hit + at);
                check(menu ? hit != TouchLayout.MOVE && hit != TouchLayout.LOOK && hit != -1 : hit != TouchLayout.SURFACE, "a menu is all surface; the other sets have none" + at);
            }
            // back in the game: the game's set exactly, the editor's changes with it
            l.state = TouchPolicy.FULL;
            check(l.fit(l.left, l.top, l.width, l.height, l.density, size, hand == 1), "back is a change too");
            near(l.x[A], .5f, "the editor's place was kept" + at); near(l.scale[A], 1.8f, "and its size" + at);
            near(l.cx[A], l.left + l.width * .5f, "and is used again in the game" + at);
            for (int i = 0; i < TouchLayout.COUNT; i++) {
                check(l.shown(i) == (i < TouchLayout.LT), "the game's set has everything but a menu's tags: " + i);
                if (i >= TouchLayout.LT) check(l.hit(l.cx[i], l.cy[i], false) != i && l.hit(l.cx[i], l.cy[i], true) != i, "which cannot be touched there, nor edited: " + i + at);
            }
        }
        // the report's numbers: a menu's places as parts of the safe rectangle on a 16:9 phone at 100%, right-handed
        TouchLayout l = screen(0, 1, false); l.state = TouchPolicy.MENU; l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        if (System.getProperty("touch.places") != null) for (int i = 0; i < TouchLayout.COUNT; i++)
            if (l.shown(i)) System.out.println("menu 16:9 control " + i + ": " + (l.cx[i] - l.left) / l.width + ", " + (l.cy[i] - l.top) / l.height + ", r " + l.radius[i] / l.height);
        float[][] menu = {{TouchLayout.RB, .961f, .224f}, {TouchLayout.RT, .961f, .353f}, {Y, .961f, .488f}, {X, .961f, .629f}, {B, .961f, .771f},
                {TouchLayout.LB, .023f, .224f}, {TouchLayout.LT, .023f, .353f}, {TouchLayout.PANEL, .023f, .488f}, {TouchLayout.PAUSE, .023f, .629f}, {TouchLayout.SCORES, .023f, .771f}};
        // a 16:9 screen with 40 dp cut out of its left: little of the strip is left, and the tags keep inside the safe rectangle at their least width
        TouchLayout cut = new TouchLayout(); cut.state = TouchPolicy.MENU; cut.view(1920, 1080, 0);
        cut.fit(150, 30, 1740, 1020, 3, 1, false);
        for (int i = TouchLayout.PANEL; i <= TouchLayout.RT; i++) {
            near(cut.halfWidth(i) * 2, TouchLayout.EDGE_MIN_DP * 3, "cut out: a tag at its least width: " + i);
            check(cut.cx[i] - cut.halfWidth(i) >= 150 - .01f && cut.cx[i] + cut.halfWidth(i) <= 1890 + .01f, "cut out: inside the safe rectangle: " + i);
            check(cut.hit(cut.cx[i], cut.cy[i], false) == i, "cut out: its own middle: " + i);
        }
        // a cutout under the caption lifts it; a gesture strip does not (the caption takes no touch)
        float capHalf = 13 * 3 * .8f, capFree = cut.captionY(capHalf);
        check(capFree - capHalf >= 1080 * (1 - TouchLayout.CAPTION_BAND) - .01f && capFree + capHalf <= 1080, "the caption's band on a 16:9 glass, whatever the safe rectangle");
        cut.view(1920, 1080, 0, 1000); cut.fit(150, 30, 1740, 1020, 3, 1, false);
        near(cut.captionY(capHalf), 1000 - capHalf - TouchLayout.CAPTION_GAP_DP * 3, "over a cutout at the bottom");
        for (float[] m : menu) {
            check(Math.abs((l.cx[(int) m[0]] - l.left) / l.width - m[1]) < .001f, "menu, 16:9: across, " + (int) m[0] + " is " + (l.cx[(int) m[0]] - l.left) / l.width);
            check(Math.abs((l.cy[(int) m[0]] - l.top) / l.height - m[2]) < .001f, "menu, 16:9: down, " + (int) m[0] + " is " + (l.cy[(int) m[0]] - l.top) / l.height);
        }
    }

    /** The line that teaches a menu's way: it waits for the first touch, then has 2.5 s more; when it returns; when it stops for good. The clock is the test's own. */
    private static void hints() {
        check(TouchPolicy.Hint.AFTER_MS == 2500 && TouchPolicy.Hint.FADE_MS == 300 && TouchPolicy.Hint.AWAY_MS == 60000, "the hint's times");
        TouchPolicy.Hint h = new TouchPolicy.Hint();
        check(h.alpha(0) == 0 && h.next(0) == 0 && !h.moving(0), "nothing before a menu");
        h.menu(false, 500); check(h.alpha(600) == 0, "nor in the game");
        h.touched(700); h.touched(800); check(h.alpha(900) == 0 && h.next(900) == 0, "a touch in the game or a cutscene brings nothing");
        h.menu(true, 1000);
        near(h.alpha(1000), 0, "it comes in from nothing"); near(h.alpha(1150), .5f, "half way in at 150 ms"); near(h.alpha(1300), 1, "there at 300 ms");
        check(h.moving(1100) && h.next(1100) == 1300, "frames while it comes in, and one when it is whole");
        // with no touch it stays, for as long as it takes, and asks for nothing
        long[] later = {1300, 4500, 10000, 600000, 86400000L, 1000000000000L};
        for (long at : later) check(h.alpha(at) == 1 && !h.moving(at) && h.next(at) == 0, "no touch: whole, still, and no frame or timer wanted, at " + at);
        // the first touch: 2.5 s more, then 300 ms going
        h.touched(700000);
        near(h.alpha(700000), 1, "the touch itself changes nothing to see"); check(h.next(700000) == 702500 && !h.moving(700000), "it starts to go 2.5 s after the first touch");
        h.touched(701000); h.touched(702400); check(h.next(702400) == 702500, "later touches do not put that off");
        near(h.alpha(702499), 1, "whole to the last"); check(h.moving(702500) && h.next(702500) == 702800, "going, and gone 300 ms later");
        near(h.alpha(702650), .5f, "half gone"); check(h.alpha(702800) == 0 && h.next(702800) == 0 && !h.moving(702800), "gone at 2.8 s");
        check(h.alpha(9000000) == 0, "and stays gone");
        h.touched(710000); check(h.alpha(710100) == 0, "a touch after it has gone brings nothing back");
        h.menu(true, 720000); check(h.alpha(720500) == 0, "the same menu said again is not a new one");
        // back after a short time away: not again. After 60 s of something else: again, and waiting again.
        h.menu(false, 800000); h.menu(true, 810000); check(h.alpha(810500) == 0 && h.next(810500) == 0, "back after 10 s: no hint");
        h.menu(false, 820000); h.menu(true, 879999); check(h.alpha(880500) == 0, "back after 59.999 s: no hint");
        h.menu(false, 900000); h.menu(true, 960000); near(h.alpha(960300), 1, "back after 60 s: the hint again");
        check(h.alpha(5000000) == 1 && h.next(5000000) == 0, "and it waits for a touch again");
        // a touch quicker than its coming in: it still comes in, and has its 2.5 s
        h.menu(false, 5000001); h.menu(true, 6000000); h.touched(6000100);
        near(h.alpha(6000150), .5f, "touched while coming in: it comes in all the same"); near(h.alpha(6001000), 1, "whole");
        check(h.next(6000150) == 6000300 && h.next(6001000) == 6002600 && h.alpha(6002900) == 0, "and goes 2.5 s after that touch");
        // leaving while it is up takes it down at once; in the game and in a cutscene it is never there
        h.menu(false, 7000000); h.menu(true, 8000000); near(h.alpha(8000300), 1, "up, waiting");
        h.menu(false, 8001000); check(h.alpha(8001000) == 0 && h.next(8001000) == 0 && !h.moving(8001000), "the menu went (a map, a cutscene): so does the hint");
        h.touched(8002000); check(h.alpha(8002100) == 0 && h.alpha(8100000) == 0, "and nothing brings it up outside a menu");
        // one of the two is not enough; both, and it goes at once (over its 300 ms) and never comes again
        h.menu(true, 9000000); near(h.alpha(9000500), 1, "up again");
        h.touched(9000600); h.swiped(9000700); near(h.alpha(9001000), 1, "swiped only: it stays"); check(h.next(9001000) == 9003100, "to its end, 2.5 s after the first touch");
        h.tapped(9001000); near(h.alpha(9001000), 1, "tapped too: it starts to go from where it is"); check(h.next(9001000) == 9001300 && h.moving(9001000), "and is gone in 300 ms");
        near(h.alpha(9001150), .5f, "going"); check(h.alpha(9001300) == 0, "gone");
        h.menu(false, 9100000); h.menu(true, 9900000); check(h.alpha(9900300) == 0 && h.next(9900300) == 0, "learned: never again in this run");
        // learned while it still waits for its first touch (the swipe and the tap are touches the layer may tell it of in any order)
        TouchPolicy.Hint w = new TouchPolicy.Hint(); w.menu(true, 0); w.swiped(5000); check(w.alpha(60000) == 1, "one of the two: it waits on");
        w.tapped(70000); check(w.next(70000) == 70300 && w.alpha(70300) == 0, "both: gone at once");
        // learned before it ever showed
        TouchPolicy.Hint k = new TouchPolicy.Hint(); k.tapped(10); k.swiped(20); k.menu(true, 1000); check(k.alpha(1300) == 0, "swiped and tapped already: not shown");
        // learned while it is already going: it is not held up
        TouchPolicy.Hint g = new TouchPolicy.Hint(); g.menu(true, 0); g.touched(600); g.swiped(700); g.tapped(3300); check(g.next(3300) == 3400 && g.alpha(3400) == 0, "its end is not put off");
    }
    private static void shapes() {
        for (int n = 0; n < SCREEN.length; n++) for (float size : SIZE) for (int hand = 0; hand < 2; hand++) {
            TouchLayout l = screen(n, size, hand == 1);
            String at = " (" + NAME[n] + ", " + Math.round(size * 100) + "%, " + (hand == 1 ? "left" : "right") + "-handed)";
            float d = l.density;
            for (int i = 0; i < TouchLayout.COUNT; i++) {
                if (i >= TouchLayout.LT) { check(!l.shown(i), "a menu's tags are not in the game's set: " + i + at); continue; }
                float r = l.radius[i], hw = l.halfWidth(i);
                check(l.cx[i] - hw >= l.left - .01f && l.cx[i] + hw <= l.left + l.width + .01f, "inside the safe rectangle across: " + i + at);
                check(l.cy[i] + r <= l.top + l.height + .01f, "inside the safe rectangle down: " + i + at);
                if (TouchLayout.tag(i)) near(l.cy[i] - r, TouchLayout.TAG_GAP_DP * d, "a tag's top edge is 8 dp under the top" + at);
                else check(l.cy[i] - r >= l.top - .01f, "under the safe top: " + i + at);
                if (button(i)) {
                    check(r >= TouchLayout.MIN_DP * d * size - .01f, "no button under 20 dp at 100%: " + i + " is " + r / d + at);
                    check(r <= TouchLayout.MAX_DP * d * size + .01f, "no button over 46 dp at 100%: " + i + " is " + r / d + at);
                }
                if (!TouchLayout.tag(i)) check(l.reach(i) >= r * 1.06f - .01f && l.reach(i) >= r + 6 * d - .01f, "reach: the larger of 1.06 r and r + 6 dp");
                // No neighbour takes a control's place: its middle is its own, and so is most of what is drawn.
                if (i == TouchLayout.STICK) continue;
                check(l.hit(l.cx[i], l.cy[i], false) == i, "its own middle: " + i + at);
                for (int k = 0; k < 8; k++) {
                    double a = k * Math.PI / 4;
                    float px = l.cx[i] + (float) Math.cos(a) * hw * .6f, py = l.cy[i] + (float) Math.sin(a) * r * .6f;
                    check(l.hit(px, py, false) == i, "not swallowed by a neighbour: " + i + " towards " + k + at);
                }
            }
            // Fire and the stick keep their proportion to the largest button, whatever the screen.
            near(l.radius[TouchLayout.FIRE] / l.radius[TouchLayout.COVER], .111f / .086f, "Fire to Cover" + at);
            // (at 140% on a phone the ring meets its own limit, a quarter of the screen's height)
            if (size <= 1) near(l.radius[TouchLayout.STICK] / l.radius[TouchLayout.COVER], .194f / .086f, "the stick to Cover" + at);
            // The stick's rest ring is wholly on the stick's side.
            float ring = l.radius[TouchLayout.STICK], sx = l.cx[TouchLayout.STICK];
            check(hand == 1 ? sx - ring >= l.divider - .01f : sx + ring <= l.divider + .01f, "the ring keeps to its side" + at);
            // Up to 100% nothing drawn lies over anything else: cog on cog, cog on tag, the ring on its neighbours.
            for (int i = 0; i < TouchLayout.LT; i++) for (int j = i + 1; j < TouchLayout.LT; j++) {
                // (Pause and Scores are a pair, a hair apart on the sheet: on the narrowest screen their outlines meet.)
                boolean pair = i == TouchLayout.PAUSE && j == TouchLayout.SCORES;
                if (size <= 1) check(gap(l, i, j) >= (pair ? -d : 0), "drawn apart: " + i + "/" + j + " by " + gap(l, i, j) / d + " dp" + at);
                // and at any size a cog never reaches a tag along the top
                else if (TouchLayout.tag(i) != TouchLayout.tag(j)) check(gap(l, i, j) >= 0, "cog against tag: " + i + "/" + j + at);
            }
            // A touch on what is drawn is that control's, also where a neighbour's reach comes over it.
            for (int i = 0; i < TouchLayout.STICK; i++) for (int k = 0; k < 16 && size <= 1; k++) {
                double a = k * Math.PI / 8;
                float px = l.cx[i] + (float) Math.cos(a) * l.radius[i] * .98f, py = l.cy[i] + (float) Math.sin(a) * l.radius[i] * .98f;
                check(l.hit(px, py, false) == i, "the drawn edge is its own: " + i + at);
            }
            // The editor's bar and its line of help are under the tags, and its buttons are where they are drawn.
            float tagsEnd = l.cy[TouchLayout.PANEL] + l.radius[TouchLayout.PANEL];
            check(l.barY - l.unit * 2.05f >= tagsEnd, "the editor's bar is clear of the tags" + at);
            for (int k = 0; k < TouchLayout.BAR_ITEMS; k++) check(l.bar(l.barX(k), l.barY) == k, "the bar's button " + k + at);
            // Weapons: low, left of the middle (mirrored for the left hand).
            float wx = (l.cx[TouchLayout.WEAPONS] - l.left) / l.width, wy = (l.cy[TouchLayout.WEAPONS] - l.top) / l.height;
            check(Math.abs((hand == 1 ? 1 - wx : wx) - .30f) < .02f && wy > .80f && wy <= .88f + .001f, "Weapons at 30% across, 88% down" + at);
        }
    }

    private static void edges() {
        // A phone with a cutout on the left and round corners: the safe rectangle is well inside the glass.
        float w = 2400, h = 1080, d = 3;
        TouchLayout l = new TouchLayout();
        l.view(w, h, 0);
        check(l.fit(150, 80, w - 300, h - 160, d, 1, false), "the first fit is a change");
        check(!l.fit(150, 80, w - 300, h - 160, d, 1, false), "the same again is no change");
        l.view(w, h, 0); check(!l.fit(150, 80, w - 300, h - 160, d, 1, false), "nor is the same view");
        check(l.fit(150, 90, w - 300, h - 170, d, 1, false), "another inset is");
        check(l.fit(150, 90, w - 300, h - 170, d, 1.1f, false), "another size is");
        check(l.fit(150, 90, w - 300, h - 170, d, 1.1f, true), "the other hand is");
        l.fit(150, 80, w - 300, h - 160, d, 1, false);
        // the tags hug the top of the glass, not the safe rectangle that the round corners pushed down
        near(l.cy[TouchLayout.PAUSE] - l.radius[TouchLayout.PAUSE], 8 * d, "tags 8 dp under the top");
        check(l.cy[TouchLayout.PAUSE] < l.top, "above the rectangle the cogs keep to");
        near((l.cx[TouchLayout.PANEL] - l.left) / l.width, .334f, "the panel tag keeps its place across");
        check(l.hit(l.cx[TouchLayout.PAUSE], l.cy[TouchLayout.PAUSE], false) == TouchLayout.PAUSE, "and is pressed where it is");
        // the two sides run to the physical edges
        float low = h * .7f;
        check(l.hit(0, low, false) == TouchLayout.MOVE && l.hit(3, h - 1, false) == TouchLayout.MOVE, "the stick's side reaches the left and bottom edges");
        check(l.hit(w - 1, low, false) == TouchLayout.LOOK && l.hit(w - 1, 0, false) == TouchLayout.LOOK
                && l.hit(w * .6f, h - 1, false) == TouchLayout.LOOK, "the look side reaches the right, top and bottom edges");
        Pad p = new Pad(); TouchInput t = new TouchInput(l, p); t.fadeIdle = false; t.started = true;
        t.press(0, 2, low, 1000); check(t.owner(0) == TouchLayout.MOVE && t.moving(), "a thumb at the very edge has the stick");
        float knob = l.radius[TouchLayout.STICK] * TouchLayout.KNOB;
        near(t.originX, knob, "its cog stays on the glass");
        t.move(0, 2 + l.radius[TouchLayout.STICK] * 2, low, 1016); check(p.axes[0] > .9f, "and it moves");
        t.press(1, w - 2, low, 1016); t.move(1, w - 40, low, 1032); check(t.owner(1) == TouchLayout.LOOK && p.axes[2] < 0, "a thumb at the other edge looks");
        t.cancel();
        TouchLayout m = new TouchLayout(); m.view(w, h, 0); m.fit(150, 80, w - 300, h - 160, d, 1, true);
        check(m.hit(w - 1, low, false) == TouchLayout.MOVE && m.hit(0, low, false) == TouchLayout.LOOK, "left-handed: the same, mirrored");
    }

    private static void editor() {
        TouchLayout l = screen(1, 1, false);
        int s = TouchLayout.STICK;
        l.move(s, l.left + l.width, l.cy[s]); l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        near(l.cx[s] + l.radius[s], l.divider, "the stick dragged across stops at the divider");
        l.move(s, -500, l.cy[s]); l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        near(l.cx[s] - l.radius[s], l.left, "and at the safe edge");
        TouchLayout m = screen(1, 1, true);
        m.move(s, m.left, m.cy[s]); m.fit(m.left, m.top, m.width, m.height, m.density, 1, true);
        near(m.cx[s] - m.radius[s], m.divider, "left-handed: the same from the other side");
        check(m.x[s] <= 1 - TouchLayout.STICK_SIDE + .2f, "kept as a place on the stick's side");
        // A control that lies under the bar: picked anywhere but on the bar's own four buttons.
        int e = TouchLayout.EYE;
        float between = (l.barX(1) + l.barX(2)) / 2;
        l.move(e, between, l.barY + l.unit * 1.2f); l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        check(Math.abs(l.cy[e] - l.barY) < l.unit + l.radius[e], "the control lies partly under the bar");
        check(l.bar(between, l.barY + l.unit * .9f) == -1 && l.hit(between, l.barY + l.unit * .9f, true) == e, "between the bar's buttons the control is picked");
        check(l.bar(l.barX(2), l.barY) == 2, "on the bar's own button, the button");
        // and it cannot be dropped with its middle under the bar: at least half of it stays out
        l.move(e, l.barX(2), l.barY + l.unit * .3f); l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        near(l.cy[e], l.barY + l.unit, "dropped on the bar, it comes to rest at the bar's edge");
        check(l.bar(l.cx[e], l.cy[e] + l.radius[e] * .5f) == -1 && l.hit(l.cx[e], l.cy[e] + l.radius[e] * .5f, true) == e, "and can be picked up again");
        l.move(e, l.barX(0), l.barY - l.unit * .3f); l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        near(l.cy[e], l.barY - l.unit, "or at its upper edge");
        // a button inside the stick's ring is still picked, not the ring
        l.reset(); l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        l.move(e, l.cx[s] + l.radius[s] * .7f, l.cy[s]); l.fit(l.left, l.top, l.width, l.height, l.density, 1, false);
        check(l.hit(l.cx[e], l.cy[e], true) == e && l.hit(l.cx[s], l.cy[s], true) == s, "a button in the ring, and the ring's own cog");
    }

    private static void rules() {
        TouchLayout l = screen(1, 1, false); l.zoomOn = false;
        Pad p = new Pad(); TouchInput t = new TouchInput(l, p); t.fadeIdle = false; t.started = true;
        float sx = l.cx[TouchLayout.STICK], sy = l.cy[TouchLayout.STICK], ring = l.radius[TouchLayout.STICK];
        float cx = l.cx[TouchLayout.COVER], cy = l.cy[TouchLayout.COVER];
        // a made tap is held 120 ms, as the host's own Select tap is
        check(TouchInput.TAP_MS == 120, "a tap lasts 120 ms");
        t.press(0, cx, cy, 1000); t.lift(0, 1010); t.tick(1119); check(p.buttons[TouchInput.A], "still down at 119 ms");
        t.tick(1120); check(!p.buttons[TouchInput.A], "up at 120 ms");
        // double tap to keep running: only with the stick pushed, and it ends when the stick rests or is let go
        t.runDouble = true;
        long now = 5000;
        t.press(9, sx, sy, now); t.move(9, sx + ring * .04f, sy, now + 16);
        check(p.axes[0] == 0 && p.axes[1] == 0, "the stick is in its dead zone");
        t.press(0, cx, cy, now + 100); t.lift(0, now + 150); t.press(0, cx, cy, now + 250); t.lift(0, now + 300);
        t.move(9, sx + ring * .05f, sy, now + 320); t.tick(now + 600);
        check(!t.latched() && !p.buttons[TouchInput.A], "a double tap with the stick at rest holds nothing");
        t.lift(9, now + 700); t.tick(now + 900); check(!p.buttons[TouchInput.A], "nor after the thumb lifts");
        now += 2000;
        t.press(0, cx, cy, now); t.lift(0, now + 50); t.press(0, cx, cy, now + 150); t.lift(0, now + 200); t.tick(now + 500);
        check(!t.latched() && !p.buttons[TouchInput.A], "nor with no thumb on the stick at all");
        now += 2000;
        t.press(9, sx, sy, now); t.move(9, sx, sy - ring, now + 16);
        t.press(0, cx, cy, now + 100); t.lift(0, now + 150); t.press(0, cx, cy, now + 250); t.lift(0, now + 300);
        check(t.latched() && p.buttons[TouchInput.A], "pushed: the run is kept");
        t.move(9, sx, sy - ring * .05f, now + 400); t.tick(now + 600);
        check(!t.latched() && !p.buttons[TouchInput.A], "back inside the dead zone: the run ends");
        t.move(9, sx, sy - ring, now + 700);
        t.press(0, cx, cy, now + 800); t.lift(0, now + 850); t.press(0, cx, cy, now + 950); t.lift(0, now + 1000); check(t.latched(), "kept again");
        t.lift(9, now + 1100); t.tick(now + 1400); check(!t.latched() && !p.buttons[TouchInput.A], "thumb off the stick: the run ends");
        t.runDouble = false; t.cancel();
        // a tapped Aim does not outlive a pause, the panel or a controller taking over (the layer cancels on each)
        t.press(0, l.cx[TouchLayout.AIM], l.cy[TouchLayout.AIM], 20000); t.lift(0, 20200);
        check(t.aim() && p.buttons[TouchInput.LT] && l.zoomOn, "Aim tapped on");
        t.cancel(); check(!t.aim() && !p.buttons[TouchInput.LT] && !l.zoomOn, "cancel lets a tapped Aim go, and Zoom with it");
        // never fainter than a tenth, however see-through and however faded
        near(TouchInput.alpha(.2f, TouchInput.FADED), .1f, "20% opacity, faded: floored at 10%");
        near(TouchInput.alpha(.9f, TouchInput.FADED), .9f * TouchInput.FADED, "90% opacity, faded: as before");
        near(TouchInput.alpha(.2f, 1), .2f, "not faded: the setting");
        near(TouchInput.alpha(1, 1), 1, "full");
        for (int o = 20; o <= 100; o += 5) for (float f = TouchInput.FADED; f <= 1; f += .04f)
            check(TouchInput.alpha(o / 100f, f) >= .0999f && TouchInput.alpha(o / 100f, f) <= o / 100f + .0001f, "between the floor and the setting");
        // The touch that takes the game back from a controller only shows the layer; later ones are plain touches.
        TouchPolicy policy = new TouchPolicy(); policy.touchscreen = true;
        check(!policy.touch(), "no controller: a touch is a touch");
        policy.controller(); check(!policy.visible(), "a pad in use hides the layer");
        check(policy.touch() && policy.visible(), "the first touch only brings it back");
        check(!policy.touch(), "the next one counts");
    }

    public static void main(String[] args) {
        pads(); states(); hints(); shapes(); sets(); edges(); editor(); rules();
        System.out.println("TouchLayoutTest: " + checks + " checks passed");
    }
}
