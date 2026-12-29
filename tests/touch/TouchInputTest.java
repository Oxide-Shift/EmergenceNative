// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** Plain Java, no Android test runner or dependencies. */
public final class TouchInputTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static void near(float a, float b, String message) { check(Math.abs(a - b) < .0001f, message + ": " + a); }
    private static final class Pad implements TouchInput.Sink {
        final boolean[] buttons = new boolean[16];
        final int[] downs = new int[16], ups = new int[16], pressed = new int[TouchLayout.COUNT];
        final float[] axes = new float[4];
        int panels, sent;
        long trace;   // everything sent, in order, as one number
        public void button(int b, boolean down) { buttons[b] = down; if (down) downs[b]++; else ups[b]++; sent++; trace = trace * 31 + b * 2 + (down ? 1 : 0); }
        public void stick(int s, float x, float y) {
            axes[s * 2] = x; axes[s * 2 + 1] = y; sent++;
            trace = (trace * 31 + s) * 31 + Float.floatToIntBits(x); trace = trace * 31 + Float.floatToIntBits(y);
        }
        public void control(int c, boolean down) { if (down) pressed[c]++; }
        public void panel() { panels++; }
        void neutral() {
            for (boolean b : buttons) check(!b, "all buttons released");
            for (float a : axes) near(a, 0, "all axes released");
        }
    }
    private static final float W = 1200, H = 600, L = 30, T = 20;
    // At 1 px to the dp this is a large screen: everything is drawn as if it were this high (the largest button 46 dp).
    private static final float BASE = Math.min(H, TouchLayout.MAX_DP / .086f);
    private static TouchLayout layout() {
        TouchLayout l = new TouchLayout(); l.fit(L, T, W, H, 1, 1, false); return l;
    }
    private static void press(TouchInput t, TouchLayout l, int pointer, int control, long now) {
        t.press(pointer, l.cx[control], l.cy[control], now);
    }
    /** A press and a lift, held long enough that the release is not a timed one. */
    private static void tap(TouchInput t, TouchLayout l, int control, long now) {
        press(t, l, 0, control, now); t.lift(0, now + 100);
    }
    // an empty place on each side: the look side's middle, the stick side's lower middle
    private static final float LOOK_X = L + W * .58f, LOOK_Y = T + H * .5f, STICK_X = L + W * .15f, STICK_Y = T + H * .7f;

    public static void main(String[] args) {
        firstTap();
        swipedOpen();
        TouchLayout l = layout(); Pad p = new Pad(); TouchInput t = new TouchInput(l, p); t.started = true;
        t.fadeIdle = false;
        long now = 1000;

        // ---- the layout: the sheet's places, mirrored for the left hand ----
        near(l.cx[TouchLayout.FIRE], L + W * .8775f, "Fire x"); near(l.cy[TouchLayout.FIRE], T + H * .642f, "Fire y");
        near(l.radius[TouchLayout.FIRE], BASE * .111f, "a radius is a part of the height, up to the largest a thumb needs");
        near(l.radius[TouchLayout.STICK], BASE * .194f, "the stick's ring");
        check(l.hit(0, T + H * .5f, false) == TouchLayout.MOVE && l.hit(L + W + 25, LOOK_Y, false) == TouchLayout.LOOK, "outside the safe area: still a side");
        check(l.hit(LOOK_X, LOOK_Y, false) == TouchLayout.LOOK, "look side");
        check(l.hit(STICK_X, STICK_Y, false) == TouchLayout.MOVE, "stick side");
        check(l.hit(L + W * .41f, STICK_Y, false) == TouchLayout.MOVE && l.hit(L + W * .43f, STICK_Y, false) == TouchLayout.LOOK, "the sides meet at 42%");
        check(l.hit(STICK_X, T + H * .1f, false) == -1, "above the stick's side: nothing");
        for (int i = 0; i < TouchLayout.COUNT; i++) {
            if (i == TouchLayout.STICK || i == TouchLayout.ZOOM) continue;
            if (i >= TouchLayout.LT) { check(!l.shown(i) && l.hit(l.cx[i], l.cy[i], true) != i, "a menu's tags are not in the game's set, nor in its editor: " + i); continue; }
            check(l.hit(l.cx[i], l.cy[i], false) == i, "every control is where it is drawn: " + i);
        }
        check(l.hit(l.cx[TouchLayout.ZOOM], l.cy[TouchLayout.ZOOM], false) == TouchLayout.LOOK, "Zoom is not there while Aim is off");
        check(l.hit(l.cx[TouchLayout.ZOOM], l.cy[TouchLayout.ZOOM], true) == TouchLayout.ZOOM, "the editor reaches Zoom");
        check(l.hit(l.cx[TouchLayout.STICK], l.cy[TouchLayout.STICK], true) == TouchLayout.STICK, "the editor reaches the stick");
        for (int i = 0; i < TouchLayout.LT; i++) for (int j = i + 1; j < TouchLayout.LT; j++) {
            if (TouchLayout.tag(i) || TouchLayout.tag(j) || i == TouchLayout.STICK || j == TouchLayout.STICK) continue;
            double d = Math.hypot(l.cx[i] - l.cx[j], l.cy[i] - l.cy[j]);
            check(d >= l.radius[i] + l.radius[j], "no two cogs overlap at 2:1: " + i + "/" + j);
        }
        TouchLayout m = new TouchLayout(); m.fit(L, T, W, H, 1, 1, true);
        near(m.cx[TouchLayout.FIRE], L + W * (1 - .8775f), "left-handed Fire");
        check(m.hit(L + W - (STICK_X - L), STICK_Y, false) == TouchLayout.MOVE, "left-handed stick side");
        check(m.hit(L + W - (LOOK_X - L), LOOK_Y, false) == TouchLayout.LOOK, "left-handed look side");
        m.move(TouchLayout.FIRE, -1000, 9999); m.scale[TouchLayout.FIRE] = 999; m.fit(L, T, W, H, 1, 1, true);
        check(m.cx[0] - m.radius[0] >= L - .01f && m.cy[0] + m.radius[0] <= T + H + .01f, "an edit stays in the safe area");
        near(m.scale[0], 1.8f, "resize is bounded");
        m.reset(); m.fit(L, T, W, H, 1, 1, false);
        near(m.x[TouchLayout.FIRE], .8775f, "reset: the table's place"); near(m.scale[0], 1, "reset: the table's size");
        near(TouchLayout.bound(Float.NaN, 0, 1), 0, "bad saved number");
        TouchLayout big = new TouchLayout(); big.fit(L, T, W, H, 1, 1.4f, false);
        near(big.radius[TouchLayout.COVER], BASE * .086f * 1.4f, "the size setting scales radii");

        // ---- every plain button: down at once, a short tap stays down 120 ms ----
        int[][] plain = {{TouchLayout.FIRE, TouchInput.RT}, {TouchLayout.COVER, TouchInput.A}, {TouchLayout.USE, TouchInput.X},
                {TouchLayout.MELEE, TouchInput.B}, {TouchLayout.RELOAD, TouchInput.RB}, {TouchLayout.EYE, TouchInput.Y},
                {TouchLayout.TACCOM, TouchInput.LB}, {TouchLayout.PAUSE, TouchInput.START}, {TouchLayout.SCORES, TouchInput.BACK}};
        for (int[] c : plain) {
            press(t, l, 0, c[0], now); check(p.buttons[c[1]], "control " + c[0] + " holds pad button " + c[1]);
            check(p.pressed[c[0]] > 0, "the layer hears the press");
            t.lift(0, now + 5); check(p.buttons[c[1]], "quick tap latched");
            check(t.tick(now + 119), "release pending"); check(p.buttons[c[1]], "still down"); t.tick(now + 120); check(!p.buttons[c[1]], "tap released");
            now += 1000;
        }
        press(t, l, 13, TouchLayout.RELOAD, now); check(p.buttons[TouchInput.RB], "Reload goes down with the finger");
        t.lift(13, now + 300); check(!p.buttons[TouchInput.RB], "a long hold ends at once");
        // Two fingers on one button cannot release each other.
        press(t, l, 3, TouchLayout.USE, now); press(t, l, 9, TouchLayout.USE, now + 1); t.lift(3, now + 200);
        check(p.buttons[TouchInput.X], "second owner still holds"); t.lift(9, now + 201); check(!p.buttons[TouchInput.X], "last owner releases");
        t.cancel(); p.neutral(); now += 1000;

        // ---- Aim: a tap turns it on, the next one off; Zoom is there only while it is on ----
        tap(t, l, TouchLayout.AIM, now); check(p.buttons[TouchInput.LT] && t.aim(), "a tap turns Aim on, and it stays");
        check(l.hit(l.cx[TouchLayout.ZOOM], l.cy[TouchLayout.ZOOM], false) == TouchLayout.ZOOM, "Zoom shows with Aim");
        press(t, l, 4, TouchLayout.ZOOM, now + 200); check(p.buttons[TouchInput.R3], "Zoom clicks the right stick"); t.lift(4, now + 400);
        tap(t, l, TouchLayout.AIM, now + 500); check(!p.buttons[TouchInput.LT] && !t.aim(), "the next tap turns it off");
        check(l.hit(l.cx[TouchLayout.ZOOM], l.cy[TouchLayout.ZOOM], false) != TouchLayout.ZOOM, "Zoom goes with Aim");
        now += 1000;
        // a run turns a tapped Aim off; a tap into cover does not
        tap(t, l, TouchLayout.AIM, now);
        press(t, l, 1, TouchLayout.COVER, now + 200); check(t.tick(now + 300), "the run's threshold is pending");
        check(t.aim() && t.cover() == TouchInput.STANDING, "a short press of Cover leaves Aim on");
        t.tick(now + 379); check(t.aim(), "not a run yet");
        t.tick(now + 380); check(!t.aim() && !p.buttons[TouchInput.LT], "starting a run turns Aim off");
        check(t.cover() == TouchInput.RUN && p.buttons[TouchInput.A], "held: Cover shows Run");
        t.lift(1, now + 600); check(t.cover() == TouchInput.STANDING && !p.buttons[TouchInput.A], "let go: back to Cover");
        now += 1000;
        // the setting: hold to aim
        t.aimHold = true;
        press(t, l, 2, TouchLayout.AIM, now); check(p.buttons[TouchInput.LT] && t.aim(), "hold: on while held");
        press(t, l, 1, TouchLayout.COVER, now); t.tick(now + 400); check(t.aim(), "hold: a run does not take a held Aim away");
        t.lift(1, now + 500);
        t.lift(2, now + 600); check(!p.buttons[TouchInput.LT] && !t.aim(), "hold: off when let go");
        t.aimHold = false; t.cancel(); p.neutral(); now += 1000;
        // a pause lets a tapped Aim go
        tap(t, l, TouchLayout.AIM, now); t.cancel(); check(!t.aim(), "cancel turns Aim off"); p.neutral(); now += 1000;

        // ---- the stick: lands under the thumb, follows it, double tap clicks ----
        float ring = l.radius[TouchLayout.STICK];
        t.press(27, STICK_X, STICK_Y, now); near(t.originX, STICK_X, "the stick lands under the thumb"); near(p.axes[0], 0, "at rest where it landed");
        check(p.pressed[TouchLayout.STICK] > 0, "the layer hears the stick");
        t.move(27, STICK_X + 2, STICK_Y, now + 16); near(p.axes[0], 0, "rest band");
        check(t.cover() == TouchInput.STANDING, "stick at rest: Cover");
        t.move(27, STICK_X + ring * .5f, STICK_Y, now + 32); check(p.axes[0] > .4f && p.axes[0] < .5f, "half way out");
        check(t.cover() == TouchInput.ROLL, "stick pushed: Roll");
        near(t.originX, STICK_X, "inside the ring the stick stays put");
        t.move(27, STICK_X + ring + 150, STICK_Y, now + 48);
        near(p.axes[0], 1, "full push"); near(t.originX, STICK_X + 150, "past the ring the stick follows: the thumb stays on its edge");
        t.move(27, STICK_X + ring + 150, STICK_Y + 400, now + 64);
        near((float) Math.hypot(p.axes[0], p.axes[1]), 1, "radial clamp");
        near((float) Math.hypot(t.knobX - t.originX, t.knobY - t.originY), ring, "the thumb is on the ring's edge");
        t.press(1, STICK_X, STICK_Y, now + 64); check(t.owner(1) == -1, "one movement owner"); t.lift(1, now + 65);
        t.lift(27, now + 80); near(p.axes[0], 0, "stick released"); near(p.axes[1], 0, "stick released");
        now += 1000;
        t.press(0, STICK_X, STICK_Y, now); t.lift(0, now + 60);
        t.press(0, STICK_X + 4, STICK_Y - 3, now + 200); check(p.buttons[TouchInput.L3], "double tap clicks the left stick");
        check(t.tick(now + 319), "the click's release is pending"); t.tick(now + 320); check(!p.buttons[TouchInput.L3], "the click lasts 120 ms");
        t.lift(0, now + 330); check(p.downs[TouchInput.L3] == 1, "one click");
        now += 1000;
        t.press(0, STICK_X, STICK_Y, now); t.lift(0, now + 60);
        t.press(0, STICK_X, STICK_Y, now + 400); check(!p.buttons[TouchInput.L3], "too slow: no click"); t.lift(0, now + 450);
        now += 1000;
        t.press(0, STICK_X, STICK_Y, now); t.move(0, STICK_X + ring, STICK_Y, now + 30); t.lift(0, now + 60);
        t.press(0, STICK_X, STICK_Y, now + 200); check(!p.buttons[TouchInput.L3], "a flick then a press is not a double tap"); t.lift(0, now + 260);
        now += 1000;
        t.press(0, STICK_X, STICK_Y, now); t.lift(0, now + 60);
        t.press(0, STICK_X + ring, STICK_Y, now + 200); check(!p.buttons[TouchInput.L3], "two taps far apart are not a double tap"); t.lift(0, now + 260);
        t.press(0, L + 1, T + 300, now + 1000);
        check(t.originX - ring * TouchLayout.KNOB >= L - .01f, "the stick's cog stays inside the safe area"); t.lift(0, now + 1100);
        t.cancel(); p.neutral(); now += 2000;

        // ---- look, the swipe style: a drag on the look side, and from Fire, Aim, Cover and Melee while they stay held ----
        t.lookStyle = TouchInput.LOOK_SWIPE;
        t.press(8, LOOK_X, LOOK_Y, now); t.move(8, LOOK_X + 20, LOOK_Y, now + 16); check(p.axes[2] > 0 && p.axes[3] == 0, "drag looks");
        check(t.tick(now + 40), "look pending"); t.tick(now + 64); near(p.axes[2], 0, "a still finger stops the look");
        t.lift(8, now + 70);
        now += 1000;
        int[][] looking = {{TouchLayout.FIRE, TouchInput.RT}, {TouchLayout.COVER, TouchInput.A}, {TouchLayout.MELEE, TouchInput.B}, {TouchLayout.AIM, TouchInput.LT}};
        for (int[] c : looking) {
            press(t, l, 18, c[0], now);
            t.move(18, l.cx[c[0]] + 1, l.cy[c[0]], now + 16); near(p.axes[2], 0, "a press that barely moves does not turn the camera: " + c[0]);
            t.move(18, l.cx[c[0]] + 60, l.cy[c[0]] - 10, now + 32); t.move(18, l.cx[c[0]] + 120, l.cy[c[0]] - 30, now + 48);
            check(p.buttons[c[1]] && p.axes[2] > 0 && p.axes[3] < 0, "a drag from control " + c[0] + " looks and keeps it held");
            t.tick(now + 97); near(p.axes[2], 0, "a still drag stops looking"); check(p.buttons[c[1]], "and the button stays held");
            t.lift(18, now + 300); t.cancel(); p.neutral(); now += 1000;
        }
        press(t, l, 18, TouchLayout.USE, now); t.move(18, l.cx[TouchLayout.USE] + 80, l.cy[TouchLayout.USE], now + 16); t.move(18, l.cx[TouchLayout.USE] + 160, l.cy[TouchLayout.USE], now + 32);
        near(p.axes[2], 0, "other buttons do not look"); t.lift(18, now + 200); now += 1000;
        // Four fingers: move, look, aim, fire; lifting out of order keeps each one's own.
        t.press(27, STICK_X, STICK_Y, now); t.move(27, STICK_X + 500, STICK_Y + 500, now + 16);
        press(t, l, 2, TouchLayout.AIM, now + 16); t.lift(2, now + 120);
        press(t, l, 18, TouchLayout.FIRE, now + 130);
        t.press(8, LOOK_X, LOOK_Y, now + 130); t.move(8, LOOK_X + 20, LOOK_Y, now + 146);
        check(p.buttons[TouchInput.LT] && p.buttons[TouchInput.RT] && p.axes[0] > 0 && p.axes[2] > 0, "move, look, aim and fire together");
        t.move(18, l.cx[TouchLayout.FIRE], l.cy[TouchLayout.FIRE], now + 147); check(p.axes[2] > 0, "a still button finger cannot erase the look");
        t.lift(8, now + 148); near(p.axes[2], 0, "look release"); check(p.buttons[TouchInput.RT] && p.axes[0] > 0, "the others go on");
        t.cancel(); t.tick(now + 5000); p.neutral(); now += 6000;
        t.lookStyle = TouchInput.LOOK_STICK;
        // A canceled timed tap must never come back.
        press(t, l, 0, TouchLayout.TACCOM, now); t.lift(0, now + 1); t.cancel(); check(!t.tick(now + 130), "cancel clears timed work"); p.neutral();
        now += 1000;

        // ---- Weapons: press and flick ----
        float wx = l.cx[TouchLayout.WEAPONS], wy = l.cy[TouchLayout.WEAPONS], wr = l.radius[TouchLayout.WEAPONS];
        float[][] flick = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        for (int k = 0; k < 4; k++) {
            int pad = TouchInput.UP + k;
            t.press(5, wx, wy, now); check(t.slots() && t.lean() == -1, "finger down: the slots open");
            for (int b = TouchInput.UP; b <= TouchInput.RIGHT; b++) check(!p.buttons[b], "nothing is sent while the finger is down");
            t.move(5, wx + flick[k][0] * wr * .5f, wy + flick[k][1] * wr * .5f, now + 16); check(t.lean() == -1, "a short lean picks nothing");
            t.move(5, wx + flick[k][0] * wr * .9f, wy + flick[k][1] * wr * .9f, now + 32); check(t.lean() == k, "the lean lights slot " + k);
            t.lift(5, now + 200); check(p.buttons[pad] && p.downs[pad] == 1, "lift sends direction " + k);
            check(!t.slots() && t.lastWeapon() == k, "the slots close; the pick is remembered");
            check(t.tick(now + 319), "the tap is pending"); t.tick(now + 320); check(!p.buttons[pad], "a 120 ms tap");
            now += 1000;
        }
        t.press(5, wx, wy, now); t.move(5, wx + wr, wy, now + 16); t.move(5, wx + 2, wy, now + 32); check(t.lean() == -1, "leaning back cancels");
        t.lift(5, now + 100);
        check(t.slots() && p.downs[TouchInput.RIGHT] == 1, "a tap without a flick shows the slots and sends nothing");
        check(t.lastWeapon() == 3, "the last pick stays marked");
        check(t.tick(now + 1099), "the reminder is pending"); check(t.slots(), "for one second");
        check(!t.tick(now + 1100) && !t.slots(), "then the slots go and no frame is asked for");
        t.cancel(); p.neutral(); now += 2000;

        // ---- Run: hold, or double tap to keep running ----
        press(t, l, 1, TouchLayout.COVER, now); t.lift(1, now + 50); t.tick(now + 90);
        press(t, l, 1, TouchLayout.COVER, now + 150); t.lift(1, now + 250);
        check(!p.buttons[TouchInput.A] && !t.latched(), "hold setting: a double tap is two taps");
        now += 1000;
        t.runDouble = true;
        t.press(27, STICK_X, STICK_Y, now); t.move(27, STICK_X, STICK_Y - ring, now + 16);
        press(t, l, 1, TouchLayout.COVER, now + 100); t.lift(1, now + 150); t.tick(now + 190);
        press(t, l, 1, TouchLayout.COVER, now + 250); t.lift(1, now + 300);
        check(p.buttons[TouchInput.A] && t.latched(), "double tap keeps A held");
        t.tick(now + 2000); check(p.buttons[TouchInput.A] && t.cover() == TouchInput.RUN, "still running, shown as Run");
        t.move(27, STICK_X, STICK_Y, now + 2100); check(!p.buttons[TouchInput.A] && !t.latched(), "the stick back at rest ends the run");
        t.lift(27, now + 2200); now += 3000;
        t.press(27, STICK_X, STICK_Y, now); t.move(27, STICK_X, STICK_Y - ring, now + 16);
        press(t, l, 1, TouchLayout.COVER, now + 100); t.lift(1, now + 150); t.tick(now + 190);
        press(t, l, 1, TouchLayout.COVER, now + 250); t.lift(1, now + 300); check(t.latched(), "running again");
        press(t, l, 1, TouchLayout.COVER, now + 1000); check(!t.latched() && p.buttons[TouchInput.A], "pressing A again takes the run back to the finger");
        t.lift(1, now + 1200); check(!p.buttons[TouchInput.A], "and it ends with that finger");
        press(t, l, 1, TouchLayout.COVER, now + 1300); t.lift(1, now + 1500); check(!t.latched() && !p.buttons[TouchInput.A], "the press that ended a run does not start one");
        t.lift(27, now + 1600);
        press(t, l, 1, TouchLayout.COVER, now + 3000); t.lift(1, now + 3050); t.tick(now + 3100);
        press(t, l, 1, TouchLayout.COVER, now + 3400); t.lift(1, now + 3600); check(!t.latched() && !p.buttons[TouchInput.A], "a slow second tap is only a tap");
        // lifting the thumb off the stick ends a kept run too
        t.press(27, STICK_X, STICK_Y, now + 5000); t.move(27, STICK_X, STICK_Y - ring, now + 5016);
        tap(t, l, TouchLayout.COVER, now + 5100); tap(t, l, TouchLayout.COVER, now + 5250); check(t.latched(), "kept");
        t.lift(27, now + 6000); check(!t.latched() && !p.buttons[TouchInput.A], "thumb off the stick: the run ends");
        t.runDouble = false; t.cancel(); p.neutral(); now += 8000;

        // ---- the panel tag: the app's own, never the pad ----
        int downs = 0; for (int d : p.downs) downs += d;
        press(t, l, 6, TouchLayout.PANEL, now); t.lift(6, now + 100); check(p.panels == 1, "a tap on the tag opens the panel");
        press(t, l, 6, TouchLayout.PANEL, now + 200); t.move(6, LOOK_X, LOOK_Y, now + 216); t.lift(6, now + 300); check(p.panels == 1, "sliding off it does not");
        int after = 0; for (int d : p.downs) after += d; check(after == downs, "the panel tag sends nothing to the game");
        now += 1000;

        // ---- the fade: 4 s idle, down to 0.12 over 400 ms, back over 150 ms; every touch counts, faded or not ----
        t.fadeIdle = true; t.idle(now);
        near(t.fade(), 1, "starts at full strength"); check(t.fadeAt() == now + 4000, "the fade is due 4 s after the last finger");
        check(!t.tick(now + 3999), "nothing to do while waiting: no frame loop"); near(t.fade(), 1, "not yet");
        check(t.tick(now + 4020), "fading"); check(t.fade() < 1, "on its way down");
        t.tick(now + 4200); check(t.fade() > .12f && t.fade() < 1, "half way");
        check(!t.tick(now + 4400), "the fade ends"); near(t.fade(), .12f, "at 0.12");
        check(!t.tick(now + 60000), "and asks for nothing more"); near(t.fade(), .12f, "stays there");
        now += 60000;
        // The fade is for the eye only: a touch on a faded button counts at once (a first touch that only woke the
        // layer was tried and dropped: on "press start" the tap did nothing).
        press(t, l, 0, TouchLayout.FIRE, now); check(p.buttons[TouchInput.RT], "a touch on a faded button is sent to the game at once");
        check(t.tick(now + 16), "coming back"); t.tick(now + 150); near(t.fade(), 1, "back in 150 ms");
        t.lift(0, now + 400); check(!p.buttons[TouchInput.RT], "released");
        t.tick(now + 4399); near(t.fade(), 1, "the count starts from the last lift");
        t.tick(now + 4420); t.tick(now + 4900); near(t.fade(), .12f, "faded again");
        now += 10000;
        t.press(27, STICK_X, STICK_Y, now); t.move(27, STICK_X + ring, STICK_Y, now + 16); check(p.axes[0] > .9f, "the stick always works, faded or not");
        t.lift(27, now + 100); t.tick(now + 300);
        t.tick(now + 4600); t.tick(now + 5000); near(t.fade(), .12f, "faded once more");
        now += 10000;
        t.press(8, LOOK_X, LOOK_Y, now); t.move(8, LOOK_X + 20, LOOK_Y, now + 16); check(p.axes[2] > 0, "so does looking");
        t.lift(8, now + 30); t.tick(now + 200);
        t.tick(now + 4100); t.tick(now + 5000);
        now += 10000;
        press(t, l, 0, TouchLayout.PANEL, now); t.lift(0, now + 100); check(p.panels == 2, "a faded tag works at once too");
        t.tick(now + 300);
        // a finger kept down keeps the layer there
        press(t, l, 0, TouchLayout.FIRE, now + 400); check(p.buttons[TouchInput.RT], "awake"); t.tick(now + 20000); near(t.fade(), 1, "no fade under a finger");
        t.lift(0, now + 20100);
        // the setting off: never fades
        t.fadeIdle = false; t.idle(now + 30000); check(t.fadeAt() == 0 && !t.tick(now + 90000), "fade off: nothing is due"); near(t.fade(), 1, "fade off: full strength");
        t.cancel(); p.neutral(); now += 100000;

        // ---- when the layer shows and hides ----
        TouchPolicy policy = new TouchPolicy(); policy.touchscreen = true;
        check(policy.visible(), "phone starts visible"); policy.controller(); check(!policy.visible(), "physical use hides");
        check(policy.touch() && policy.visible(), "touch reclaims, and says that is all it did"); policy.builtIn = true; check(!policy.visible(), "built-in Auto suppressed");
        policy.mode = TouchPolicy.ON; check(policy.visible(), "On permits handheld");
        policy.controller(); check(!policy.visible(), "On also yields to physical input");
        policy.touch(); policy.suspended = true; check(!policy.visible(), "paused hidden");
        policy.suspended = false; policy.mode = TouchPolicy.OFF; check(!policy.available(), "Off never captures");
        policy.mode = TouchPolicy.ON; policy.touchscreen = false; check(!policy.available(), "no touchscreen");

        // ---- pointer churn, every setting: outputs stay bounded and cancel always clears every hold ----
        java.util.Random random = new java.util.Random(24001);
        t.fadeIdle = true;
        for (int n = 0; n < 20000; n++) {
            int id = random.nextInt(32); now += random.nextInt(120);
            float x = L + random.nextFloat() * W, y = T + random.nextFloat() * H;
            if (n % 2500 == 0) { t.cancel(); t.aimHold = !t.aimHold; if (n % 5000 == 0) t.runDouble = !t.runDouble; }
            if (n % 1250 == 0) { t.cancel(); t.lookStyle = n % 2500 == 0 ? TouchInput.LOOK_STICK : TouchInput.LOOK_SWIPE; }
            if (n % 700 == 350) { l.state = (n / 700) % 3; l.fit(L, T, W, H, 1, 1, false); t.switched(l.state == TouchPolicy.CUTSCENE, now); p.neutral(); }
            switch (random.nextInt(4)) {
                case 0: t.press(id, x, y, now); break;
                case 1: t.move(id, x, y, now); break;
                case 2: t.lift(id, now); break;
                default: t.tick(now);
            }
            for (float axis : p.axes) check(Float.isFinite(axis) && Math.abs(axis) <= 1.00001f, "bounded finite axis");
            check(t.fade() >= .1199f && t.fade() <= 1.0001f, "bounded fade");
            if (n % 101 == 0) { t.cancel(); p.neutral(); check(!t.aim() && !t.latched() && !t.slots(), "cancel clears every state"); }
        }
        // every finger lifted and time run out: nothing may stay held but a tapped Aim (a kept run needs the stick)
        l.state = TouchPolicy.FULL; l.fit(L, T, W, H, 1, 1, false);
        t.cancel(); t.aimHold = false; t.runDouble = true; t.lookStyle = TouchInput.LOOK_STICK;
        for (int n = 0; n < 4000; n++) {
            int id = random.nextInt(8); now += random.nextInt(60);
            float x = L + random.nextFloat() * W, y = T + random.nextFloat() * H;
            if (random.nextBoolean()) t.press(id, x, y, now); else t.lift(id, now);
            if (n % 200 == 199) {
                for (int i = 0; i < 8; i++) t.lift(i, now);
                now += 500; t.tick(now);
                for (int b = 0; b < 16; b++) check(!p.buttons[b] || (b == TouchInput.LT && t.aim()), "no finger, no hold: " + b);
                check(!t.latched(), "no finger, no kept run");
                near(p.axes[0], 0, "no finger, no movement"); near(p.axes[2], 0, "no finger, no look");
                t.cancel();
            }
        }
        t.cancel(); p.neutral();
        lookStick(); lookSwipe(); lookDrawn(); states();
        System.out.println("TouchInputTest: " + checks + " checks passed");
    }

    /** What the look stick gives at a part of its radius (0..1) from its centre. */
    private static float curve(float part) {
        if (part <= TouchInput.LOOK_DEAD) return 0;
        float along = Math.min(1, (part - TouchInput.LOOK_DEAD) / (1 - TouchInput.LOOK_DEAD));
        return TouchInput.LOOK_START + (1 - TouchInput.LOOK_START) * (float) Math.pow(along, TouchInput.LOOK_CURVE);
    }

    // ---- look, the stick style (the default): a stick that lands under the right thumb ----
    private static void lookStick() {
        TouchLayout l = layout(); Pad p = new Pad(); TouchInput t = new TouchInput(l, p); t.started = true;
        t.fadeIdle = false;
        check(t.lookStyle == TouchInput.LOOK_STICK, "the stick is the default");
        long now = 1000;
        float r = t.lookRadius();
        near(r, l.radius[TouchLayout.STICK] * .8f, "its radius: 0.8 of the left stick's ring at 100% sensitivity");
        near(curve(.25f), .3205f, "the curve at a quarter"); near(curve(.5f), .5002f, "the curve at a half"); near(curve(1), 1, "the curve at the edge");
        // the table: centre, inside the dead zone, 25%, 50%, 100%
        t.press(8, LOOK_X, LOOK_Y, now);
        near(p.axes[2], 0, "centre: nothing"); check(!t.looking(), "a finger that has not moved shows no stick");
        near(t.lookOriginX, LOOK_X, "the stick lands under the thumb"); near(t.lookOriginY, LOOK_Y, "the stick lands under the thumb");
        t.move(8, LOOK_X + r * .07f, LOOK_Y, now + 16); near(p.axes[2], 0, "inside the dead zone: nothing"); check(!t.looking(), "nor is it shown");
        t.move(8, LOOK_X + r * .0801f, LOOK_Y, now + 20); near(p.axes[2], .25f, "just past the dead zone it starts at 0.25");
        check(t.looking(), "past the dead zone the stick shows");
        t.move(8, LOOK_X + r * .25f, LOOK_Y, now + 32); near(p.axes[2], curve(.25f), "25%"); near(p.axes[3], 0, "25%: straight");
        t.move(8, LOOK_X, LOOK_Y - r * .5f, now + 48); near(p.axes[3], -curve(.5f), "50%, up"); near(p.axes[2], 0, "50%: straight");
        t.move(8, LOOK_X + r * .6f, LOOK_Y + r * .8f, now + 64);
        near(p.axes[2], .6f, "100% on a slant: x"); near(p.axes[3], .8f, "100% on a slant: y");
        t.move(8, LOOK_X + r, LOOK_Y, now + 80); near(p.axes[2], 1, "100%"); near(t.lookOriginX, LOOK_X, "inside the ring the centre stays put");
        // held: the push stays for as long as the thumb does, with no further events and no frame asked for
        int sent = p.sent;
        check(!t.tick(now + 200), "a held look asks for no frame"); t.tick(now + 5000); t.tick(now + 60000);
        near(p.axes[2], 1, "a thumb at rest off-centre keeps turning"); check(p.sent == sent, "and nothing more is sent");
        // beyond the radius the centre follows, so turning back answers at once
        t.move(8, LOOK_X + r + 100, LOOK_Y, now + 60016); near(p.axes[2], 1, "beyond the ring: full");
        near(t.lookOriginX, LOOK_X + 100, "the centre came along, the thumb on its edge");
        near(t.lookKnobX, LOOK_X + r + 100, "the knob is under the thumb");
        t.move(8, LOOK_X + 100 + r * .5f, LOOK_Y, now + 60032); near(p.axes[2], curve(.5f), "back half a radius: half a push, at once");
        t.move(8, LOOK_X + 100 - r * .5f, LOOK_Y, now + 60048); near(p.axes[2], -curve(.5f), "and on through the centre: the other way");
        check(LOOK_X + 100 - r * .5f > LOOK_X, "(a place that was still to the right of where the thumb landed)");
        // a second finger never takes the look
        t.press(9, LOOK_X + 60, LOOK_Y - 150, now + 60050); t.move(9, LOOK_X + 100, LOOK_Y - 100, now + 60066);
        near(p.axes[2], -curve(.5f), "a second finger changes nothing"); near(p.axes[3], 0, "a second finger changes nothing");
        check(t.owner(9) == TouchLayout.LOOK, "though it is on the look side");
        // release: zero. The finger still down takes the stick where it is when it next moves.
        t.lift(8, now + 60100); near(p.axes[2], 0, "release: zero"); near(p.axes[3], 0, "release: zero"); check(!t.looking(), "and the stick is gone");
        t.move(9, LOOK_X + 120, LOOK_Y - 100, now + 60116); near(p.axes[2], 0, "the other finger starts from its own centre");
        t.move(9, LOOK_X + 120 + r * .5f, LOOK_Y - 100, now + 60132); near(p.axes[2], curve(.5f), "and looks from there");
        t.lift(9, now + 60200); p.neutral(); now += 70000;
        // a tap that never moves: nothing sent, nothing shown
        sent = p.sent;
        t.press(8, LOOK_X, LOOK_Y, now); check(!t.looking(), "a tap shows no stick"); t.lift(8, now + 80);
        check(p.sent == sent && !t.looking(), "a tap on the look side sends nothing"); now += 1000;
        // sensitivity: the higher, the less travel; never under 18 dp
        t.sensitivity = 2; near(t.lookRadius(), r / 2, "200%: half the travel");
        t.press(8, LOOK_X, LOOK_Y, now); t.move(8, LOOK_X + r / 2, LOOK_Y, now + 16); near(p.axes[2], 1, "200%: full at half the distance"); t.lift(8, now + 32);
        t.sensitivity = .25f; near(t.lookRadius(), r * 4, "25%: four times the travel");
        t.press(8, LOOK_X, LOOK_Y, now + 100); t.move(8, LOOK_X + r, LOOK_Y, now + 116); near(p.axes[2], curve(.25f), "25%: a quarter push at the same distance"); t.lift(8, now + 132);
        t.sensitivity = 2.5f; near(t.lookRadius(), r / 2.5f, "250%, the most the setting gives: above the floor on this screen");
        t.sensitivity = 40; near(t.lookRadius(), TouchInput.LOOK_FLOOR_DP * l.density, "the floor: 18 dp");
        TouchLayout dense = new TouchLayout(); dense.fit(L, T, 600, 300, 3, .7f, false);
        TouchInput small = new TouchInput(dense, new Pad()); small.started = true; small.sensitivity = 2.5f;
        near(small.lookRadius(), 54, "a small dense screen at 250%: the floor, 18 dp of 3 px");
        t.sensitivity = 1; now += 1000;
        // from a held Fire: the centre is where the finger passed the slop, and Fire stays down
        float fx = l.cx[TouchLayout.FIRE], fy = l.cy[TouchLayout.FIRE];
        t.press(18, fx, fy, now); check(p.buttons[TouchInput.RT], "Fire down");
        t.move(18, fx + 1, fy, now + 16); near(p.axes[2], 0, "a press that barely moves does not look"); check(!t.looking(), "and shows no stick");
        t.move(18, fx + 60, fy - 10, now + 32); near(p.axes[2], 0, "passing the slop sets the centre and looks nowhere yet");
        near(t.lookOriginX, fx + 60, "the centre is where it passed the slop"); near(t.lookOriginY, fy - 10, "the centre is where it passed the slop");
        t.move(18, fx + 60 + r * .5f, fy - 10, now + 48); near(p.axes[2], curve(.5f), "a drag from Fire looks");
        t.tick(now + 3000); near(p.axes[2], curve(.5f), "and holds"); check(p.buttons[TouchInput.RT], "Fire stays down all the while");
        // a finger on the look side cannot take it from Fire's
        t.press(8, LOOK_X, LOOK_Y, now + 3010); t.move(8, LOOK_X - 200, LOOK_Y, now + 3026); near(p.axes[2], curve(.5f), "the look is Fire's finger's");
        t.lift(8, now + 3040);
        t.lift(18, now + 3100); check(!p.buttons[TouchInput.RT], "Fire released"); near(p.axes[2], 0, "and the look with it");
        p.neutral(); now += 5000;
        // Aim: the look is 0.7 of itself, and changes with Aim at once under a resting thumb
        check(TouchInput.AIM_LOOK == .7f, "the Aim factor");
        t.press(8, LOOK_X, LOOK_Y, now); t.move(8, LOOK_X + r * .5f, LOOK_Y, now + 16); near(p.axes[2], curve(.5f), "Aim off: the whole push");
        tap1(t, l, 3, TouchLayout.AIM, now + 100); check(t.aim(), "Aim on");
        near(p.axes[2], curve(.5f) * .7f, "Aim on: 0.7 of it, with no move of the thumb");
        t.move(8, LOOK_X + r * 3, LOOK_Y, now + 300); near(p.axes[2], .7f, "Aim on: 0.7 at the edge");
        tap1(t, l, 3, TouchLayout.AIM, now + 400); check(!t.aim(), "Aim off"); near(p.axes[2], 1, "Aim off again: full");
        t.lift(8, now + 600); t.cancel(); p.neutral();
    }
    private static void tap1(TouchInput t, TouchLayout l, int pointer, int control, long now) {
        press(t, l, pointer, control, now); t.lift(pointer, now + 50);
    }

    // ---- look, the swipe style: the first build's way with three times the gain ----
    private static void lookSwipe() {
        TouchLayout l = layout(); Pad p = new Pad(); TouchInput t = new TouchInput(l, p); t.started = true;
        t.fadeIdle = false; t.lookStyle = TouchInput.LOOK_SWIPE;
        long now = 1000;
        near(l.unit, 27, "the look's own measure on this screen");
        check(TouchInput.SWIPE_MS == 48, "three times the first build's 16");
        t.press(8, LOOK_X, LOOK_Y, now); near(p.axes[2], 0, "a finger down looks nowhere");
        t.move(8, LOOK_X + 2, LOOK_Y, now + 16); near(p.axes[2], .29f + .71f * (2 / 27f * 3), "2 px in 16 ms: 0.29 + 0.71 x 0.222");
        t.move(8, LOOK_X + 8, LOOK_Y, now + 32); near(p.axes[2], .29f + .71f * (6 / 27f * 3), "6 px in 16 ms: 0.76 (it was 0.45)");
        t.move(8, LOOK_X + 8, LOOK_Y - 9, now + 48); near(p.axes[3], -1, "9 px in 16 ms: full"); near(p.axes[2], 0, "straight up");
        check(!t.looking(), "the swipe style has no stick to show");
        check(t.tick(now + 60), "the look runs out by time"); t.tick(now + 48 + TouchInput.LOOK_MS); near(p.axes[3], 0, "a still finger stops the look");
        t.lift(8, now + 200); now += 1000;
        // Aim: 0.7 of the gain
        tap(t, l, TouchLayout.AIM, now); check(t.aim(), "Aim on");
        t.press(8, LOOK_X, LOOK_Y, now + 200); t.move(8, LOOK_X + 2, LOOK_Y, now + 216);
        near(p.axes[2], .29f + .71f * (2 / 27f * 3 * .7f), "Aim on: 0.7 of the gain");
        t.lift(8, now + 300);
        // sensitivity is the gain's too
        t.cancel(); t.sensitivity = 2;
        t.press(8, LOOK_X, LOOK_Y, now + 1000); t.move(8, LOOK_X + 2, LOOK_Y, now + 1016);
        near(p.axes[2], .29f + .71f * (2 / 27f * 6), "200%: twice the gain");
        t.cancel(); p.neutral();
    }

    /** Everything a frame of the layer reads from TouchInput to draw, the look stick first. */
    private static float frame(TouchInput t, long now) {
        float seen = t.looking() ? t.lookOriginX + t.lookOriginY + t.lookKnobX + t.lookKnobY : 0;
        seen += t.lookRadius() + t.fade() + t.originX + t.originY + t.knobX + t.knobY + t.cover() + t.lean() + t.lastWeapon();
        if (t.moving() || t.aim() || t.slots() || t.latched()) seen++;
        t.fadeAt();
        t.dirty = false;   // as the layer does when it has drawn
        return seen;
    }

    // ---- drawing never changes what is sent: one stream of events, with and without a frame between each two ----
    private static void lookDrawn() {
        for (int style = 0; style < 2; style++) {
            TouchLayout la = layout(), lb = layout(); Pad pa = new Pad(), pb = new Pad();
            TouchInput a = new TouchInput(la, pa), b = new TouchInput(lb, pb); a.started = true;
            a.lookStyle = b.lookStyle = style;
            java.util.Random random = new java.util.Random(77 + style);
            long now = 1000;
            int shown = 0;
            for (int n = 0; n < 30000; n++) {
                int id = random.nextInt(6); now += random.nextInt(40);
                // mostly on the look side and round Fire, so there are long drags
                float x = L + W * (.45f + random.nextFloat() * .55f), y = T + random.nextFloat() * H;
                int what = random.nextInt(10);
                if (what < 2) { a.press(id, x, y, now); b.press(id, x, y, now); }
                else if (what < 8) { a.move(id, x, y, now); b.move(id, x, y, now); }
                else if (what < 9) { a.lift(id, now); b.lift(id, now); }
                else { a.tick(now); b.tick(now); }
                frame(b, now);
                if (b.looking()) shown++;
                check(pa.trace == pb.trace && pa.sent == pb.sent, "drawing changed what was sent, style " + style + ", event " + n);
                check(pa.axes[2] == pb.axes[2] && pa.axes[3] == pb.axes[3], "drawing changed the look, style " + style);
            }
            check(pa.sent > 2000, "the stream sent enough to mean something: " + pa.sent + ", style " + style);
            check(style == TouchInput.LOOK_STICK ? shown > 300 : shown == 0, "the stick was there to draw in the stick style only");
        }
    }

    /**
     * In a cutscene a swipe up opens the full controls. TouchControls keeps the gesture, but passes its lift on: a
     * finger never lifted here is taken as still down, and the next tap would be lost (Gears 2's menu, 2026-12-27).
     */
    private static void swipedOpen() {
        TouchLayout l = layout(); Pad p = new Pad(); TouchInput t = new TouchInput(l, p); t.started = true;
        to(l, t, TouchPolicy.CUTSCENE, 1000); t.tick(3000);
        t.press(0, PX, PY, 4000);
        to(l, t, TouchPolicy.FULL, 4100);
        t.lift(0, 4200); p.neutral();
        press(t, l, 0, TouchLayout.COVER, 7000); check(p.buttons[TouchInput.A], "the first tap after the swipe counts");
        t.lift(0, 7005); t.tick(7400); p.neutral();
    }

    // ---- the sets: the game, a menu, a cutscene ----
    private static void to(TouchLayout l, TouchInput t, int state, long now) {
        l.state = state; l.fit(L, T, W, H, 1, 1, false); t.switched(state == TouchPolicy.CUTSCENE, now);
    }
    // a free place in the middle of the glass
    private static final float PX = L + W * .5f, PY = T + H * .5f;
    /** How many presses of the pad's cross there have been. */
    private static int cross(Pad p) { return p.downs[TouchInput.UP] + p.downs[TouchInput.DOWN] + p.downs[TouchInput.LEFT] + p.downs[TouchInput.RIGHT]; }
    /** Never two directions down at once. */
    private static void checkOne(Pad p) {
        int held = 0; for (int b = TouchInput.UP; b <= TouchInput.RIGHT; b++) if (p.buttons[b]) held++;
        check(held <= 1, "two directions held at once");
    }
    /** Whether a step's arrow was left at this time, that way. */
    private static boolean trail(TouchInput t, long at, int dir) {
        for (int k = 0; k < TouchInput.TRAILS; k++) if (t.trailAt[k] == at && t.trailDir[k] == dir) return true;
        return false;
    }
    private static void states() {
        TouchLayout l = layout(), full = layout(); Pad p = new Pad(); TouchInput t = new TouchInput(l, p); t.started = true;
        t.fadeIdle = false;
        long now = 1000;
        int[] hidden = {TouchLayout.FIRE, TouchLayout.AIM, TouchLayout.RELOAD, TouchLayout.WEAPONS, TouchLayout.TACCOM, TouchLayout.ZOOM};
        int[][] face = {{TouchLayout.COVER, TouchInput.A}, {TouchLayout.MELEE, TouchInput.B}, {TouchLayout.USE, TouchInput.X}, {TouchLayout.EYE, TouchInput.Y}};
        int[][] tags = {{TouchLayout.PAUSE, TouchInput.START}, {TouchLayout.SCORES, TouchInput.BACK}};

        // a switch lets everything go: Fire held, Aim tapped on, the stick pushed, a look going, a tap still timed
        tap(t, l, TouchLayout.AIM, now);
        press(t, l, 1, TouchLayout.FIRE, now + 200);
        t.press(2, STICK_X, STICK_Y, now + 200); t.move(2, STICK_X + 80, STICK_Y, now + 216);
        t.press(3, LOOK_X, LOOK_Y, now + 216); t.move(3, LOOK_X + 60, LOOK_Y, now + 232);
        press(t, l, 4, TouchLayout.RELOAD, now + 232); t.lift(4, now + 236);
        check(p.buttons[TouchInput.RT] && p.buttons[TouchInput.LT] && p.buttons[TouchInput.RB] && p.axes[0] > 0 && p.axes[2] > 0 && t.looking(), "all of it held");
        to(l, t, TouchPolicy.MENU, now + 240);
        p.neutral(); check(!t.aim() && !t.moving() && !t.looking() && !l.zoomOn, "a switch lets everything go");
        check(!t.tick(now + 400), "and leaves nothing timed"); p.neutral();
        // the fingers that were down across it do nothing until they have lifted: no step, no tap
        int sent = p.sent, pressed = 0, after = 0; for (int c : p.pressed) pressed += c;
        check(t.owner(1) >= TouchLayout.COUNT && t.owner(2) >= TouchLayout.COUNT && t.owner(1) != TouchLayout.SURFACE, "they own nothing");
        for (int k = 0; k < 40; k++) {
            float a = k * .7f;
            t.move(1, PX + (float) Math.cos(a) * 30 * k, PY + (float) Math.sin(a) * 10 * k, now + 400 + k * 16);
            t.move(2, STICK_X + (float) Math.cos(a) * 20 * k, STICK_Y, now + 400 + k * 16);
            t.move(3, LOOK_X - 15 * k, LOOK_Y, now + 400 + k * 16);
        }
        t.press(1, PX, PY, now + 1100);   // a second down for a finger that never lifted
        t.tick(now + 1200);
        for (int c : p.pressed) after += c;
        check(p.sent == sent && after == pressed, "a finger down across the switch sends nothing, wherever it goes");
        // while they are still down a new finger works
        t.press(6, PX, PY - 100, now + 1300); t.lift(6, now + 1400); check(p.buttons[TouchInput.A], "a new finger works at once: a tap is A");
        t.tick(now + 1600); check(!p.buttons[TouchInput.A], "and lets go");
        sent = p.sent;
        t.lift(1, now + 1700); t.lift(2, now + 1700); t.lift(3, now + 1700); t.tick(now + 2000); check(p.sent == sent, "their lift sends nothing: no tap");
        t.press(1, PX, PY, now + 2100); t.lift(1, now + 2150); check(p.buttons[TouchInput.A], "once lifted, the same finger works again");
        t.tick(now + 2500); p.neutral(); now += 4000;

        // ---- a menu: the whole glass is swiped to move and tapped to choose; the few buttons are on the edges ----
        float first = t.menuFirst(), next = t.menuNext();
        near(first, 30, "the first step: 5% of a 600 px glass"); near(next, 54, "each further step: 9%");
        TouchLayout tiny = new TouchLayout(); tiny.fit(0, 0, 900, 300, 3, 1, false);
        near(new TouchInput(tiny, new Pad()).menuFirst(), 66, "never under 22 dp (a 100 dp high glass at 3 px to the dp)");
        near(new TouchInput(tiny, new Pad()).menuNext(), 66 * 1.8f, "and the further steps in proportion");
        TouchLayout huge = new TouchLayout(); huge.fit(0, 0, 3000, 2000, 1, 1, false);
        near(new TouchInput(huge, new Pad()).menuFirst(), 44, "never over 44 dp");
        TouchLayout phone = new TouchLayout(); phone.view(1920, 1080, 0); phone.fit(30, 30, 1860, 1020, 3, 1, false);
        near(new TouchInput(phone, new Pad()).menuFirst(), 66, "a 360 dp phone: 5% is 18 dp, so 22 dp; measured on the whole glass, not the safe rectangle");
        check(l.hit(PX, PY, false) == TouchLayout.SURFACE && l.hit(2, 2, false) == TouchLayout.SURFACE && l.hit(L + W + 20, T + H + 15, false) == TouchLayout.SURFACE,
                "anywhere that is not a button is the surface, out to the edges of the glass");
        check(l.hit(STICK_X, STICK_Y, false) == TouchLayout.SURFACE && l.hit(LOOK_X, LOOK_Y, false) == TouchLayout.SURFACE, "there is no stick's side and no look side");
        check(!l.shown(TouchLayout.STICK) && !l.shown(TouchLayout.COVER), "no stick and no A cog in a menu");

        // one flick is exactly one step, a press of 120 ms, and never a tap as well
        int[] dirs = {TouchInput.UP, TouchInput.DOWN, TouchInput.LEFT, TouchInput.RIGHT};
        float[][] way = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        for (int k = 0; k < 4; k++) {
            int b = dirs[k], was = p.downs[b], all = cross(p), as = p.downs[TouchInput.A], steps = t.menuSteps;
            t.press(0, PX, PY, now);
            t.move(0, PX + way[k][0] * (first - 1), PY + way[k][1] * (first - 1), now + 16); check(cross(p) == all, "short of the threshold: nothing yet: " + k);
            t.move(0, PX + way[k][0] * (first + 1), PY + way[k][1] * (first + 1), now + 32);
            check(p.buttons[b] && p.downs[b] == was + 1 && cross(p) == all + 1, "past it: one step that way: " + k);
            check(t.menuSteps == steps + 1, "counted, for the hint");
            check(t.trailAt[(steps) % TouchInput.TRAILS] == now + 32 || trail(t, now + 32, k), "and it leaves its arrow where the finger was");
            t.move(0, PX + way[k][0] * (first + next - 2), PY + way[k][1] * (first + next - 2), now + 48); check(cross(p) == all + 1, "short of the next 9%: still one");
            t.lift(0, now + 80); check(t.tick(now + 151), "the press is being held"); check(p.buttons[b], "for 120 ms"); t.tick(now + 152); check(!p.buttons[b], "then let go");
            t.tick(now + 1000); check(cross(p) == all + 1 && p.downs[TouchInput.A] == as, "a flick is one step, and a swipe never taps: " + k);
            near(p.axes[0], 0, "a menu has no stick"); near(p.axes[2], 0, "and no look");
            p.neutral(); now += 2000;
        }
        // A flick is one row, however far it goes: a finger down less than 300 ms steps once each way. A finger
        // down longer walks a list, from where it is at 300 ms: one step for each further 9% of the height.
        check(TouchInput.MENU_FLICK_MS == 300, "a flick is a finger down under 300 ms");
        // {how far (px), over how long (ms), then held still until (ms), the steps expected}
        float[][] drags = {{250, 200, 0, 1}, {250, 200, 1000, 1}, {400, 1200, 0, 6}, {first - 1, 100, 0, 0}, {first + .5f, 100, 0, 1}, {first + next * 9, 16, 3000, 1},
                {first + next * 9, 296, 3000, 1}, {first + next + .5f, 800, 0, 1}, {first + next * 2 - 1, 2400, 0, 2}, {500, 2000, 0, 8}};
        for (float[] drag : drags) for (int axis = 0; axis < 2; axis++) {
            int b = axis == 0 ? TouchInput.DOWN : TouchInput.RIGHT, was = p.downs[b], all = cross(p), ups = p.ups[b], as = p.downs[TouchInput.A], want = (int) drag[3];
            float x0 = axis == 0 ? PX : PX - 250, y0 = axis == 0 ? PY - 250 : PY;
            check(l.hit(x0, y0, false) == TouchLayout.SURFACE, "the drag starts on the glass");
            t.press(0, x0, y0, now);
            // what the rule gives for these events, worked out here: one step at the threshold; while a flick no more;
            // from the first event at 300 ms on, one for each further 9% from where the finger was just before that event
            int ruled = 0; float from = 0, before = 0; boolean walking = false;
            long at = now;
            for (long ms = 8; ; ms = Math.min(ms + 8, (long) drag[1])) {
                float d = drag[0] * ms / drag[1];
                at = now + ms; t.move(0, x0 + (axis == 0 ? 3 : d), y0 + (axis == 0 ? d : -3), at); t.tick(at); checkOne(p);
                boolean flick = ms < 300;
                if (!flick && !walking) { walking = true; if (ruled > 0 && before > from) from = before; }
                if (ruled == 0) { if (d >= first) { ruled = 1; from = first; } }
                if (ruled > 0 && !flick) while (d - from >= next) { ruled++; from += next; }
                before = d;
                if (ms >= (long) drag[1]) break;
            }
            for (long ms = (long) drag[1] + 10; ms <= (long) drag[2]; ms += 10) { at = now + ms; t.tick(at); checkOne(p); }
            if (drag[2] > 0) { at += 8; t.move(0, x0 + (axis == 0 ? 3 : drag[0]), y0 + (axis == 0 ? drag[0] : -3), at); }   // an event with no travel after the wait: nothing new
            t.lift(0, at);
            for (int k = 0; k < 400; k++) { at += 10; t.tick(at); checkOne(p); }
            String what = (axis == 0 ? "down " : "across ") + drag[0] + " px in " + (int) drag[1] + " ms" + (drag[2] > 0 ? ", held to " + (int) drag[2] + " ms" : "");
            check(ruled == want, "the test's own count for " + what + ": " + ruled + " not " + want);
            check(p.downs[b] == was + want && cross(p) == all + want, what + " is " + want + " steps, got " + (p.downs[b] - was) + " (" + (cross(p) - all) + " of all ways)");
            check(p.ups[b] == ups + want, "each one pressed and let go, so the game sees them all: " + what);
            check(p.downs[TouchInput.A] == as + (want == 0 ? 1 : 0), "and never a tap as well (short of a step and quick, it is a tap): " + what);
            p.neutral(); now = at + 2000;
        }
        // a flick down and straight back up is one of each, and no more of either
        {
            int d0 = p.downs[TouchInput.DOWN], u0 = p.downs[TouchInput.UP], all = cross(p);
            t.press(0, PX, PY - 250, now);
            for (int k = 1; k <= 12; k++) t.move(0, PX, PY - 250 + k * 20, now + k * 8);
            for (int k = 11; k >= 0; k--) t.move(0, PX, PY - 250 + k * 20, now + 96 + (12 - k) * 8);
            for (int k = 1; k <= 12; k++) t.move(0, PX, PY - 250 + k * 20, now + 192 + k * 8);
            t.lift(0, now + 296); for (int k = 0; k < 200; k++) { t.tick(now + 300 + k * 10); checkOne(p); }
            check(p.downs[TouchInput.DOWN] == d0 + 1 && p.downs[TouchInput.UP] == u0 + 1 && cross(p) == all + 2, "a flick down, up and down again inside 300 ms: one down, one up");
            p.neutral(); now += 4000;
        }
        // (a step is held 120 ms and the next comes no sooner than 60 ms after it)
        check(TouchInput.TAP_MS == 120 && TouchInput.MENU_GAP_MS == 60, "a step's press and the gap after it");
        // turning back: a step the other way once the finger is back the first distance from where it turned
        int ups0 = p.downs[TouchInput.UP], downs0 = p.downs[TouchInput.DOWN];
        t.press(0, PX, PY, now); t.move(0, PX, PY + first + 20, now + 16); check(p.downs[TouchInput.DOWN] == downs0 + 1, "down one");
        t.tick(now + 300);
        t.move(0, PX, PY + 20.5f, now + 316); check(p.downs[TouchInput.UP] == ups0, "back 29 px from the turn: not yet");
        t.move(0, PX, PY + 19.5f, now + 332); check(p.downs[TouchInput.UP] == ups0 + 1 && p.buttons[TouchInput.UP], "back 30 px from the turn: one step up");
        t.tick(now + 700);
        t.move(0, PX, PY + 20.5f - next, now + 716); check(p.downs[TouchInput.UP] == ups0 + 1, "on upwards: the next after a further 9%, not before");
        t.move(0, PX, PY + 19.5f - next, now + 732); check(p.downs[TouchInput.UP] == ups0 + 2, "then the second up");
        t.tick(now + 1100);
        t.move(0, PX, PY + 20 - next + first, now + 1116); check(p.downs[TouchInput.DOWN] == downs0 + 2, "and turned again: down");
        t.lift(0, now + 1200); t.tick(now + 2000); check(p.downs[TouchInput.UP] == ups0 + 2 && p.downs[TouchInput.DOWN] == downs0 + 2, "four steps in all");
        p.neutral(); now += 4000;
        // a slant goes the way it mostly goes, and stays that way: no chatter
        float[][] slant = {{1, 1}, {.5f, 1}, {-.6f, 1}, {1, .5f}, {1, -.6f}, {-1, .3f}, {.2f, -1}};
        int[] slantDir = {1, 1, 1, 3, 3, 2, 0};
        for (int n = 0; n < slant.length; n++) {
            int b = dirs[slantDir[n]], was = p.downs[b], all = cross(p);
            t.press(0, PX, PY, now);
            long at = now;
            for (int k = 1; k <= 100; k++) {
                // a shaky hand: a few pixels to either side of the line
                float shake = (k % 2 == 0 ? 4 : -4);
                at += 8; t.move(0, PX + slant[n][0] * k * 2.5f + shake * slant[n][1], PY + slant[n][1] * k * 2.5f - shake * slant[n][0], at); t.tick(at);
            }
            t.lift(0, at); for (int k = 0; k < 300; k++) { at += 10; t.tick(at); }
            check(p.downs[b] - was >= 3 && cross(p) - all == p.downs[b] - was, "a slant of " + slant[n][0] + ", " + slant[n][1] + " steps one way only: "
                    + (p.downs[b] - was) + " of " + (cross(p) - all));
            p.neutral(); now = at + 2000;
        }
        // but a real turn is taken: down the list, then across
        int rights = p.downs[TouchInput.RIGHT], lefts = p.downs[TouchInput.LEFT]; downs0 = p.downs[TouchInput.DOWN];
        t.press(0, PX, PY, now); t.move(0, PX, PY + first + 5, now + 16); t.tick(now + 300);
        t.move(0, PX + next - 1, PY + first + 5, now + 316); check(p.downs[TouchInput.RIGHT] == rights, "across, short of a turn's distance (the further one, 9%): nothing");
        t.move(0, PX + next + 1, PY + first + 8, now + 332); check(p.downs[TouchInput.RIGHT] == rights + 1 && p.downs[TouchInput.DOWN] == downs0 + 1, "across past it: one step right");
        t.tick(now + 700); t.move(0, PX + next * 2 + 2, PY + first + 8, now + 716); check(p.downs[TouchInput.RIGHT] == rights + 2, "and on to the right");
        t.lift(0, now + 800); t.tick(now + 1500); check(p.downs[TouchInput.LEFT] == lefts, "never left"); p.neutral(); now += 3000;

        // tap to choose: down and up within 250 ms without a step is A, for 120 ms
        int as = p.downs[TouchInput.A], taps = t.menuTaps;
        t.press(0, PX, PY, now); check(p.sent == (sent = p.sent), "a finger down sends nothing yet"); t.lift(0, now + 60);
        check(p.buttons[TouchInput.A] && p.downs[TouchInput.A] == as + 1 && t.menuTaps == taps + 1, "a tap is A");
        check(t.tick(now + 179), "held"); check(p.buttons[TouchInput.A], "for 120 ms"); t.tick(now + 180); check(!p.buttons[TouchInput.A], "then let go");
        t.press(0, PX, PY, now + 1000); t.move(0, PX + first - 2, PY - 5, now + 1100); t.lift(0, now + 1250);
        check(p.downs[TouchInput.A] == as + 2, "a tap may wander short of the threshold, and may take 250 ms"); t.tick(now + 1500);
        t.press(0, PX, PY, now + 2000); t.lift(0, now + 2251); t.tick(now + 2600); check(p.downs[TouchInput.A] == as + 2, "251 ms is no tap");
        sent = p.sent;
        t.press(0, PX, PY, now + 3000); t.tick(now + 4000); t.move(0, PX + 3, PY + 2, now + 5000); t.tick(now + 9000); t.lift(0, now + 9100); t.tick(now + 9500);
        check(p.sent == sent, "a thumb at rest on the glass does nothing, however long, and nothing when it lifts");
        // where the game's buttons were is the surface too: nothing of theirs is there to take a touch
        for (int i : hidden) {
            int heard = p.pressed[i];
            check(!l.shown(i) && l.hit(full.cx[i], full.cy[i], false) == TouchLayout.SURFACE, "menu: where " + i + " was is only the surface");
            sent = p.sent;
            t.press(0, full.cx[i], full.cy[i], now + 10000); t.tick(now + 10400); t.lift(0, now + 10500); t.tick(now + 10800);
            check(p.sent == sent && p.pressed[i] == heard, "menu: a hidden control takes no touch and sends nothing: " + i);
        }
        for (int b = 0; b < 16; b++) if (b == TouchInput.L3 || b == TouchInput.R3) check(p.downs[b] == 0, "no stick click was ever sent: " + b);
        p.neutral(); now += 12000;

        // the edge buttons: B, X and Y in their column, the tags along the top; each pressed and let go
        int[][] edge = {{TouchLayout.MELEE, TouchInput.B}, {TouchLayout.USE, TouchInput.X}, {TouchLayout.EYE, TouchInput.Y},
                {TouchLayout.LT, TouchInput.LT}, {TouchLayout.LB, TouchInput.LB}, {TouchLayout.RB, TouchInput.RB}, {TouchLayout.RT, TouchInput.RT},
                {TouchLayout.PAUSE, TouchInput.START}, {TouchLayout.SCORES, TouchInput.BACK}};
        for (int[] c : edge) {
            check(l.shown(c[0]) && l.hit(l.cx[c[0]], l.cy[c[0]], false) == c[0], "menu: the button is where it is drawn: " + c[0]);
            int was = p.downs[c[1]], all = cross(p), a0 = p.downs[TouchInput.A];
            press(t, l, 0, c[0], now); check(p.buttons[c[1]] && p.downs[c[1]] == was + 1, "menu: it presses its pad button: " + c[1]);
            t.tick(now + 3000); check(p.buttons[c[1]], "menu: for as long as it is held");
            // dragged off across the glass it is still that button: no step, no look
            t.move(0, l.cx[c[0]] - 200, l.cy[c[0]] + 150, now + 3050); t.move(0, l.cx[c[0]] - 400, l.cy[c[0]] + 250, now + 3066); check(p.buttons[c[1]] && cross(p) == all, "menu: a finger from a button never swipes");
            near(p.axes[2], 0, "menu: nor looks");
            t.lift(0, now + 3100); check(!p.buttons[c[1]], "menu: and lets go with the finger");
            press(t, l, 0, c[0], now + 4000); t.lift(0, now + 4010); check(p.buttons[c[1]], "menu: a quick tap is held 120 ms"); t.tick(now + 4130); check(!p.buttons[c[1]], "menu: then let go");
            check(p.downs[TouchInput.A] == a0 && !t.aim() && !l.zoomOn, "menu: a button is not a tap on the glass, and LT is not the game's Aim");
            now += 5000;
        }
        int panels = p.panels; tap(t, l, TouchLayout.PANEL, now); check(p.panels == panels + 1, "menu: the panel tag works"); now += 500;
        p.neutral();
        // a button held and the glass swiped beside it: both
        press(t, l, 5, TouchLayout.RB, now); t.press(0, PX, PY, now + 10); t.move(0, PX, PY - first - 1, now + 30);
        check(p.buttons[TouchInput.RB] && p.buttons[TouchInput.UP], "a tag held and a swipe: both"); t.lift(0, now + 400); t.lift(5, now + 400); t.tick(now + 800); p.neutral(); now += 2000;

        // two fingers dragged together: the right stick's up and down only, for a menu that scrolls with it
        int all = cross(p); as = p.downs[TouchInput.A];
        t.press(0, PX, PY, now); t.press(1, PX + 120, PY + 10, now + 30);
        t.move(0, PX, PY + first * .4f, now + 46); t.move(1, PX + 120, PY + 10 + first * .4f, now + 46); near(p.axes[3], 0, "two fingers: a small drag is nothing yet");
        t.move(0, PX + 40, PY + first * 2, now + 62); t.move(1, PX + 150, PY + 10 + first * 2, now + 62);
        check(p.axes[3] > .25f && p.axes[3] < 1, "two fingers down the glass: the right stick down, part way"); near(p.axes[2], 0, "and never sideways");
        t.move(0, PX + 40, PY + first * 4, now + 78); t.move(1, PX + 150, PY + 10 + first * 4, now + 78); near(p.axes[3], 1, "further: all the way");
        check(!t.tick(now + 2000), "held there with nothing timed"); near(p.axes[3], 1, "it stays while both are down");
        t.move(0, PX + 40, PY - first * 4, now + 2016); t.move(1, PX + 150, PY + 10 - first * 4, now + 2016); near(p.axes[3], -1, "and up");
        near(p.axes[0], 0, "the left stick is never touched"); near(p.axes[1], 0, "the left stick is never touched");
        t.lift(1, now + 2100); near(p.axes[3], 0, "one finger lifted: the scroll ends");
        t.move(0, PX - 300, PY + 200, now + 2116); t.move(0, PX + 300, PY - 200, now + 2132); t.lift(0, now + 2150); t.tick(now + 2600);
        check(cross(p) == all && p.downs[TouchInput.A] == as, "two fingers never step or tap, nor does the one left over");
        t.press(0, PX, PY, now + 3000); t.press(1, PX + 100, PY, now + 3010); t.lift(0, now + 3060); t.lift(1, now + 3070); t.tick(now + 3500);
        check(cross(p) == all && p.downs[TouchInput.A] == as, "a two-finger tap is nothing");
        t.press(0, PX, PY, now + 4000); t.press(1, PX + 100, PY, now + 4010); t.press(2, PX - 100, PY, now + 4020);
        t.move(2, PX - 100, PY + 300, now + 4040); near(p.axes[3], 0, "a third finger is nothing"); check(cross(p) == all, "a third finger is nothing");
        t.lift(2, now + 4050); t.lift(1, now + 4060); t.lift(0, now + 4070); t.tick(now + 4500); check(p.downs[TouchInput.A] == as, "nor a tap");
        p.neutral(); now += 6000;

        // the set changes in the middle of a gesture: nothing more comes of it
        for (int toSet = TouchPolicy.FULL; toSet <= TouchPolicy.CUTSCENE; toSet += 2) {
            // ... of a swipe with steps still waiting their turn
            t.press(0, PX, PY, now); t.move(0, PX, PY + first + next * 4, now + 16);
            check(p.buttons[TouchInput.DOWN], "swiping");
            to(l, t, toSet, now + 40); p.neutral(); sent = p.sent;
            t.move(0, PX, PY + 400, now + 56); t.move(0, PX + 300, PY, now + 72);
            for (int k = 0; k < 200; k++) t.tick(now + 80 + k * 10);
            t.lift(0, now + 2100); t.tick(now + 2500); check(p.sent == sent, "a swipe cut short by another set: no more steps, no stick, no tap");
            to(l, t, TouchPolicy.MENU, now + 3000);
            // ... of a tap
            t.press(0, PX, PY, now + 4000); to(l, t, toSet, now + 4050); sent = p.sent; t.lift(0, now + 4100); t.tick(now + 4500);
            check(p.sent == sent, "a tap cut short by another set is no tap");
            // ... and into a menu: the finger that was down is no swipe and no tap there
            t.press(0, PX, PY, now + 5000); to(l, t, TouchPolicy.MENU, now + 5050); sent = p.sent;
            t.move(0, PX, PY + 300, now + 5066); t.lift(0, now + 5100); t.tick(now + 5500);
            check(p.sent == sent, "a finger down as the menu comes in does nothing in it");
            t.press(0, PX, PY, now + 6000); t.lift(0, now + 6050); check(p.buttons[TouchInput.A], "the next one does");
            t.tick(now + 6500); p.neutral(); now += 8000;
        }
        // a cutscene: A and the tags; down to the idle level until a touch, whatever the fade setting
        to(l, t, TouchPolicy.CUTSCENE, now);
        check(t.fadeAt() == now, "cutscene: the fade is due at once");
        check(t.tick(now + 16), "cutscene: fading"); t.tick(now + 200); check(t.fade() < 1 && t.fade() > TouchInput.FADED, "cutscene: on its way down");
        check(!t.tick(now + 420), "cutscene: down in 400 ms"); near(t.fade(), TouchInput.FADED, "cutscene: at the idle level, with the fade setting off");
        check(!t.tick(now + 60000), "cutscene: and no frame loop"); now += 60000;
        // the layer coming back into view (the finger that takes the game back from a controller is never given
        // to TouchInput) is at full strength in a cutscene too: on the Thor it stayed faded under that finger
        t.idle(now); near(t.fade(), 1, "cutscene: back in view at full strength");
        // ... and gone again soon: in a cutscene the layer leaves 1.5 s after the last finger, whatever the fade setting
        check(t.fades() && t.idleMs() == TouchInput.CUT_IDLE_MS, "cutscene: it always fades, and soon");
        t.tick(now + 1400); near(t.fade(), 1, "cutscene: still there for a moment");
        t.tick(now + 1500 + 420); near(t.fade(), TouchInput.FADED, "cutscene: gone 1.5 s after it came back");
        check(!t.tick(now + 30000), "cutscene: and no frame loop after that");
        now += 40000; to(l, t, TouchPolicy.CUTSCENE, now); t.tick(now + 500); near(t.fade(), TouchInput.FADED, "cutscene: (unchanged set: a second switch dims again)"); now += 1000;
        float bx = l.cx[TouchLayout.MELEE], by = l.cy[TouchLayout.MELEE];
        for (int i = 0; i < TouchLayout.STICK; i++) check(l.shown(i) == (i == TouchLayout.COVER), "cutscene: of the cogs only A is there: " + i);
        sent = p.sent;
        for (int[] c : face) if (c[0] != TouchLayout.COVER) {
            check(l.hit(l.cx[c[0]], l.cy[c[0]], false) != c[0], "cutscene: no " + c[0]);
        }
        // gone from view, the first touch only brings the layer back: a tap to see the controls must not skip the scene
        press(t, l, 0, TouchLayout.COVER, now); check(!p.buttons[TouchInput.A] && p.sent == sent, "cutscene: a touch on the unseen A only shows the layer");
        check(t.tick(now + 16), "cutscene: a touch brings the layer back"); t.tick(now + 150); near(t.fade(), 1, "cutscene: back in 150 ms");
        t.lift(0, now + 300);
        press(t, l, 0, TouchLayout.COVER, now + 600); check(p.buttons[TouchInput.A], "cutscene: seen, A skips or goes on");
        t.lift(0, now + 800); t.tick(now + 1000); check(!p.buttons[TouchInput.A], "cutscene: released");
        t.tick(now + 800 + 1500 + 420); near(t.fade(), TouchInput.FADED, "cutscene: gone again 1.5 s after the last finger");
        t.tick(now + 30000);
        // the tags: one touch to see them, then they work
        t.press(1, LOOK_X, LOOK_Y, now + 30900); t.lift(1, now + 30950); t.tick(now + 31000);
        for (int[] c : tags) { press(t, l, 0, c[0], now + 31000); check(p.buttons[c[1]], "cutscene: the tag works: " + c[0]); t.lift(0, now + 31200); }
        t.press(2, STICK_X, STICK_Y, now + 32000); t.move(2, STICK_X + 200, STICK_Y, now + 32016); near(p.axes[0], 1, "cutscene: the stick is there under a thumb");
        check(!p.buttons[TouchInput.RIGHT], "cutscene: the stick is not the cross there (nor in the game)");
        t.lift(2, now + 32100); p.neutral(); now += 40000;
        // a finger down as the cutscene starts keeps the layer up until it lifts; then it goes down
        to(l, t, TouchPolicy.FULL, now); t.tick(now + 200); near(t.fade(), 1, "back in the game: full strength");
        press(t, l, 0, TouchLayout.FIRE, now + 300); check(p.buttons[TouchInput.RT], "the game's set again: Fire");
        to(l, t, TouchPolicy.CUTSCENE, now + 400); check(!p.buttons[TouchInput.RT], "let go by the cutscene");
        t.tick(now + 2000); near(t.fade(), 1, "not faded under a finger");
        t.lift(0, now + 2100); t.tick(now + 2116); t.tick(now + 2600); near(t.fade(), TouchInput.FADED, "faded once it has lifted");
        // out of the cutscene the layer comes back by itself
        to(l, t, TouchPolicy.FULL, now + 5000); check(t.tick(now + 5016), "coming back"); t.tick(now + 5200); near(t.fade(), 1, "the game's set at full strength");
        for (int i = 0; i < TouchLayout.COUNT; i++) {
            near(l.cx[i], full.cx[i], "back in the game everything is where it was: " + i); near(l.cy[i], full.cy[i], "and as high: " + i);
            near(l.radius[i], full.radius[i], "and as large: " + i);
        }
        // with the fade setting on, the idle fade still runs in a menu, and a cutscene does not wait for it
        t.fadeIdle = true; t.idle(now + 9000);
        to(l, t, TouchPolicy.MENU, now + 10000); check(t.fadeAt() == now + 10000 + TouchInput.IDLE_MS, "menu: the idle count starts at the switch");
        to(l, t, TouchPolicy.CUTSCENE, now + 11000); check(t.fadeAt() == now + 11000, "cutscene: at once");
        t.cancel(); p.neutral();
    }
    // The first tap of a run is Start (a game opens on "press Start"); every one after it is A. Start's own tag counts too.
    static void firstTap() {
        TouchLayout l = layout();
        Pad p = new Pad(); TouchInput t = new TouchInput(l, p); to(l, t, TouchPolicy.MENU, 500);
        t.press(0, PX, PY, 1000); t.lift(0, 1060);
        check(p.downs[TouchInput.START] == 1 && p.downs[TouchInput.A] == 0, "the first tap is Start");
        t.tick(1400);
        t.press(0, PX, PY, 2000); t.lift(0, 2060);
        check(p.downs[TouchInput.START] == 1 && p.downs[TouchInput.A] == 1, "the next is A");
        t.tick(2400);
    }
}
