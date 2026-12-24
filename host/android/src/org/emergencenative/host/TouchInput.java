// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/**
 * Which finger owns what, and what the pad says because of it. The caller supplies monotonic milliseconds.
 * No Android types and nothing created after the constructor: every finger and every frame runs on these arrays.
 */
public final class TouchInput {
    public interface Sink {
        /** A pad button, by the numbers below. */
        void button(int button, boolean down);
        /** Stick 0 (move) or 1 (look), -1..1. */
        void stick(int stick, float x, float y);
        /** A finger went down on, or came off, a control (TouchLayout's numbers; STICK for the stick itself). */
        void control(int control, boolean down);
        /** The app's own panel tag was tapped. */
        void panel();
    }
    // The pad's buttons, in TouchPad's order.
    public static final int A = 0, B = 1, X = 2, Y = 3, LB = 4, RB = 5, LT = 6, RT = 7,
            UP = 8, DOWN = 9, LEFT = 10, RIGHT = 11, L3 = 12, R3 = 13, START = 14, BACK = 15;
    /** What each control holds on the pad; -1 where the control has its own rules. */
    private static final int[] PAD = {RT, A, LT, X, B, RB, Y, -1, LB, R3, -1, -1, START, BACK, LT, LB, RB, RT};
    public static final int POINTERS = 32;
    /** Cover's three faces. */
    public static final int STANDING = 0, ROLL = 1, RUN = 2;
    // TAP_MS: a tap made here (a quick press, a weapon flick, the stick's click) is held this long, so a game
    // polling on a slow frame still sees it. The host's own Select tap uses the same.
    public static final long TAP_MS = 120, LOOK_MS = 48, DOUBLE_MS = 280, RUN_MS = 180, REMIND_MS = 1000,
            IDLE_MS = 4000, FADE_OUT_MS = 400, FADE_IN_MS = 150;
    public static final float FADED = .12f, WAKES_BELOW = .3f;
    /** However see-through the player sets them, faded controls can still be found. */
    public static final float FLOOR = .1f;
    /** What the layer is drawn at: the opacity setting (0..1) times the fade, never under FLOOR. */
    public static float alpha(float opacity, float fade) { return Math.max(Math.min(opacity, FLOOR), opacity * fade); }
    private static final int WAKE = 99;   // a finger that was down when the set of controls changed: it owns nothing until it lifts

    // Looking. STICK: the look side is a stick that lands under the thumb, like the left one. SWIPE: the
    // camera follows the finger's speed and stops when it stops (the first build's way, with three times its gain).
    public static final int LOOK_STICK = 0, LOOK_SWIPE = 1;
    /** The look stick's radius as a part of the left stick's ring at 100% sensitivity, and the least it may be (dp). */
    public static final float LOOK_RING = .8f, LOOK_FLOOR_DP = 18;
    /** Its dead zone (a part of the radius), what it starts at past that (to clear the games' own dead zone), and its curve. */
    public static final float LOOK_DEAD = .08f, LOOK_START = .25f, LOOK_CURVE = 1.4f;
    /** While Aim is on the look is this much of itself, in both styles: aiming wants the finer hand. */
    public static final float AIM_LOOK = .7f;
    /**
     * A menu: the whole glass is the control (TouchLayout.SURFACE). A finger that travels is the pad's cross:
     * one step when it has gone MENU_FIRST of the glass's height (never under MENU_MIN_DP nor over MENU_MAX_DP)
     * the way it mostly goes, one more for every further MENU_NEXT of the height (in the same proportion), and
     * a step back when it has come back the first distance from where it turned. A step is one press of TAP_MS,
     * and two of them are at least MENU_GAP_MS apart so the game sees each. A finger that lifts within
     * MENU_TAP_MS without a step is A; held longer it is nothing, so a resting thumb never chooses. A finger
     * that has stepped one way turns to the other (down a list, then across) only when it has gone the further
     * distance that way and MENU_TURN times as far as along its own: a slant, however shaky, keeps its way.
     * A flick is one row: a finger that has been down less than MENU_FLICK_MS makes at most one step each way,
     * however far it goes (on a Thor, 2026-12-24, 250 px in 200 ms went four rows down Gears 2's menu). Only a
     * finger down that long walks a list, and it starts from where it is then: what it travelled in the flick
     * past its one step is not counted.
     */
    public static final float MENU_FIRST = .05f, MENU_NEXT = .09f, MENU_MIN_DP = 22, MENU_MAX_DP = 44, MENU_TURN = 2;
    public static final long MENU_TAP_MS = 250, MENU_GAP_MS = 60, MENU_FLICK_MS = 300;
    /** Each step leaves a small arrow where the finger was, for this long; the layer draws the last few. */
    public static final long TRAIL_MS = 200;
    public static final int TRAILS = 4;
    /** SWIPE: a finger moving one unit in this many milliseconds is a full push at 100% sensitivity. */
    public static final float SWIPE_MS = 48;

    private final TouchLayout layout;
    private final Sink sink;
    private final int[] owner = new int[POINTERS], holds = new int[16];
    private final boolean[] touching = new boolean[POINTERS], looks = new boolean[POINTERS];
    private final float[] downX = new float[POINTERS], downY = new float[POINTERS];
    private final float[] lastX = new float[POINTERS], lastY = new float[POINTERS];
    private final long[] lastTime = new long[POINTERS], pressedAt = new long[16], releaseAt = new long[16];
    private final boolean[] down = new boolean[16];
    private int mover = -1, looker = -1, fingers;
    public float originX, originY, knobX, knobY, moveX, moveY, lookX, lookY;
    /** The look stick's centre and where its thumb is, for the layer to draw. Nothing here reads them back but the stick itself. */
    public float lookOriginX, lookOriginY, lookKnobX, lookKnobY;
    private boolean lookSeen;
    private long lookUntil;
    // a menu's fingers: when each landed, the way of its last step (-1: none yet), how far past that step it has
    // been, and whether it has stepped or scrolled (then its lift is no tap). The step it measures from is in downX/downY.
    private final long[] downTime = new long[POINTERS];
    private final int[] stepDir = new int[POINTERS];
    private final float[] far = new float[POINTERS];
    private final boolean[] moved = new boolean[POINTERS];
    // the ways it has stepped while still a flick (a bit each), and whether it has been down long enough to walk a list
    private final int[] flicked = new int[POINTERS];
    private final boolean[] walking = new boolean[POINTERS];
    // steps waiting their turn (a fast drag makes them quicker than a game can read them), and when the next may go
    private final int[] queue = new int[16];
    private int queueHead, queueSize;
    private long stepFree;
    // two fingers dragged together are the right stick's up and down, for a menu that scrolls with it
    private int scrollA = -1, scrollB = -1;
    private float scrollFrom;
    /** The last few steps, for the layer to draw: where the finger was, which way (0 up, 1 down, 2 left, 3 right), and when (0: none). */
    public final float[] trailX = new float[TRAILS], trailY = new float[TRAILS];
    public final int[] trailDir = new int[TRAILS];
    public final long[] trailAt = new long[TRAILS];
    private int trailNext;
    /** How many steps and taps a menu has had from the glass: the layer's hint stops once both have been made. */
    public int menuSteps, menuTaps;
    boolean started;   // Start has been pressed in this run, by a tap or by its tag

    // the settings
    public float sensitivity = 1;
    /** LOOK_STICK or LOOK_SWIPE. */
    public int lookStyle = LOOK_STICK;
    /** Aim: false, a tap turns it on and the next one off; true, it is on while held. */
    public boolean aimHold;
    /** Run: a second press of Cover soon after the first keeps it held. */
    public boolean runDouble;
    /** Whether the layer fades after a while with no finger down. */
    public boolean fadeIdle = true;

    private boolean aimOn, running, latched;
    private int aimFingers;
    private long coverSince, coverDownAt;
    // the stick's double tap
    private long stickDownAt;
    private float stickDownX, stickDownY;
    private boolean stickStill;
    // weapons
    private int weaponFinger = -1, lean = -1, lastWeapon = -1;
    private long remindUntil;
    // the fade
    private float level = 1;
    private long idleSince, wokeAt, fadeClock, dimAt;
    private boolean dim;   // a cutscene began: faded until the next touch, whatever the fade setting
    private boolean cutscene;   // a cutscene is on: the layer is gone unless touched, and goes again soon after
    /** In a cutscene the layer leaves this long after the last finger (owner, 2026-12-23: "it needs to go away quickly"). */
    public static final long CUT_IDLE_MS = 1500;
    /** How long after the last finger the layer fades: short in a cutscene. */
    public long idleMs() { return cutscene ? CUT_IDLE_MS : IDLE_MS; }
    /** Whether the layer fades when left alone: the player's setting, and always in a cutscene. */
    public boolean fades() { return fadeIdle || cutscene; }
    /** True in a cutscene: there the faded layer is drawn at nothing at all, not at its faint idle level. */
    public boolean cutscene() { return cutscene; }
    /** Something the layer draws has changed. The layer clears it. */
    public boolean dirty;

    public TouchInput(TouchLayout layout, Sink sink) {
        this.layout = layout; this.sink = sink;
        for (int i = 0; i < POINTERS; i++) owner[i] = -1;
    }

    // ---- what the layer asks ----

    public boolean pressed(int button) { return button >= 0 && button < 16 && down[button]; }
    public boolean moving() { return mover >= 0; }
    public int owner(int id) { return id >= 0 && id < POINTERS ? owner[id] : -1; }
    public boolean aim() { return aimOn; }
    public boolean latched() { return latched; }
    /** What a press of Cover does right now: STANDING (into cover), ROLL (the stick is pushed) or RUN (it is held). */
    public int cover() { return running ? RUN : moveX != 0 || moveY != 0 ? ROLL : STANDING; }
    /** Whether the four weapon slots show: a finger is on Weapons, or a tap just asked for the reminder. */
    public boolean slots() { return weaponFinger >= 0 || remindUntil != 0; }
    /** The slot the finger leans to (0 up, 1 down, 2 left, 3 right), or -1. */
    public int lean() { return lean; }
    /** The slot last sent, or -1. */
    public int lastWeapon() { return lastWeapon; }
    /** The whole layer's fade, FADED..1, eased. */
    public float fade() {
        float t = (level - FADED) / (1 - FADED);
        return FADED + (1 - FADED) * t * t * (3 - 2 * t);
    }
    /** When the idle fade starts if nothing touches the screen, or 0: the layer wakes one frame then. */
    public long fadeAt() { return fingers != 0 || level <= FADED ? 0 : dim ? dimAt : fades() ? idleSince + idleMs() : 0; }
    /** The layer came into view: the idle count starts here, at full strength. */
    public void idle(long now) { idleSince = wokeAt = fadeClock = now; level = 1; dim = false; dirty = true; }
    /** Whether the look stick is there to draw: a thumb is on it and has left its dead zone at least once. */
    public boolean looking() { return lookSeen; }
    /** How far from its centre the look stick is fully pushed: less travel the higher the sensitivity, never twitchy. */
    public float lookRadius() {
        return Math.max(LOOK_FLOOR_DP * layout.density, layout.radius[TouchLayout.STICK] * LOOK_RING / sensitivity);
    }
    /**
     * The set of controls changed (TouchLayout.state: a menu, a cutscene, back to the game). Everything held is
     * let go, as for a pause; a finger that is down now does nothing more until it has lifted. cutscene: the
     * layer goes down to its idle level until the next touch.
     */
    public void switched(boolean cutscene, long now) {
        advance(now);
        cancel(true);
        idleSince = wokeAt = now;
        this.cutscene = cutscene;
        if (cutscene) dim(now); else dim = false;
    }
    /** A cutscene is on: from now the layer is at its idle level until the next touch, whatever the fade setting. */
    public void dim(long now) { dim = true; dimAt = now; dirty = true; }

    // ---- fingers ----

    public void press(int id, float x, float y, long now) {
        if (id < 0 || id >= POINTERS || touching[id]) return;
        advance(now);
        boolean faded = fade() < WAKES_BELOW;
        touching[id] = true;
        if (fingers++ == 0) wokeAt = now;
        dim = false;
        dirty = true;
        // In a cutscene the layer is invisible until touched: that touch only brings it back, or a tap meant to
        // show the controls would land on a skip button nobody could see.
        if (cutscene && faded) return;
        int zone = layout.hit(x, y, false);
        if (zone < 0) return;
        if (zone == TouchLayout.MOVE && mover >= 0) return;
        downX[id] = lastX[id] = x; downY[id] = lastY[id] = y; lastTime[id] = now; looks[id] = false;
        // A faded layer's buttons cannot be seen: the first touch on one only brings the layer back.
        // (Tried and dropped, 2026-12-23: a first touch that only woke the layer. On "press start" the tap did
        // nothing. The fade is for the eye only; every touch counts.)
        owner[id] = zone;
        if (zone == TouchLayout.MOVE) { stickDown(id, x, y, now); return; }
        if (zone == TouchLayout.SURFACE) { surfaceDown(id, y, now); return; }
        if (zone == TouchLayout.LOOK) {
            // The look stick lands under the thumb. A second finger never takes a look that is going on.
            if (lookStyle == LOOK_STICK && looker < 0) stickLook(id, x, y);
            return;
        }
        sink.control(zone, true);
        switch (zone) {
            case TouchLayout.AIM:
                if (!aimHold) aim(!aimOn, now);
                else if (aimFingers++ == 0) aim(true, now);
                break;
            case TouchLayout.COVER:
                hold(A, now);
                // A run is kept going only while the stick is pushed: with it at rest a second tap is a tap.
                if (latched) { latched = false; coverDownAt = 0; unhold(A, now); }
                // (and only in the game: in a menu or a cutscene A is a plain button)
                else if (runDouble && layout.state == TouchPolicy.FULL && (moveX != 0 || moveY != 0) && coverDownAt != 0 && now - coverDownAt <= DOUBLE_MS) { latched = true; coverDownAt = 0; hold(A, now); }
                else coverDownAt = now;
                break;
            case TouchLayout.WEAPONS:
                if (weaponFinger < 0) { weaponFinger = id; lean = -1; remindUntil = 0; }
                break;
            default:
                if (PAD[zone] >= 0) hold(PAD[zone], now);
        }
    }

    public void move(int id, float x, float y, long now) {
        if (id < 0 || id >= POINTERS) return;
        int zone = owner[id];
        if (zone < 0 || zone == WAKE) return;
        if (zone == TouchLayout.SURFACE) {
            if (id == scrollA || id == scrollB) { lastY[id] = y; scroll(); }
            else { swipe(id, x, y, now); lastX[id] = x; lastY[id] = y; }
        } else if (zone == TouchLayout.MOVE) {
            stickMove(x, y, now);
        } else if (zone == TouchLayout.WEAPONS) {
            if (id == weaponFinger) {
                float dx = x - downX[id], dy = y - downY[id], far = layout.radius[TouchLayout.WEAPONS] * .6f;
                int to = dx * dx + dy * dy <= far * far ? -1 : Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? 2 : 3) : (dy < 0 ? 0 : 1);
                if (to != lean) { lean = to; dirty = true; }
            }
        } else if (layout.state != TouchPolicy.MENU && (zone == TouchLayout.LOOK || zone == TouchLayout.FIRE || zone == TouchLayout.AIM
                || zone == TouchLayout.COVER || zone == TouchLayout.MELEE)) {   // (a menu has no look: B dragged there is only B)
            if (zone != TouchLayout.LOOK && !looks[id]) {
                // A press is not a drag: the finger has to leave where it landed before it turns the camera.
                // Where it does is the look stick's centre.
                float dx = x - downX[id], dy = y - downY[id], slop = layout.radius[zone] * .2f;
                if (dx * dx + dy * dy > slop * slop) { looks[id] = true; if (lookStyle == LOOK_STICK) stickLook(id, x, y); }
            } else if (lookStyle == LOOK_STICK) {
                stickLook(id, x, y);
            } else {
                float dx = x - lastX[id], dy = y - lastY[id];
                // A stationary button finger must not cancel another finger's look.
                if ((dx != 0 || dy != 0) && (looker < 0 || looker == id || now >= lookUntil)) {
                    looker = id;
                    float dt = Math.max(8, Math.min(50, now - lastTime[id]));
                    float gain = sensitivity * SWIPE_MS / dt * (aimOn ? AIM_LOOK : 1);
                    float vx = dx / layout.unit * gain, vy = dy / layout.unit * gain;
                    float mag = (float) Math.sqrt(vx * vx + vy * vy);
                    float out = Math.min(1, .29f + .71f * mag);
                    setLook(vx / mag * out, vy / mag * out);
                    lookUntil = now + LOOK_MS;
                }
            }
        }
        lastX[id] = x; lastY[id] = y; lastTime[id] = now;
    }

    public void lift(int id, long now) {
        if (id < 0 || id >= POINTERS || !touching[id]) return;
        advance(now);
        touching[id] = false;
        if (--fingers == 0) idleSince = now;
        dirty = true;
        int zone = owner[id]; owner[id] = -1;
        if (zone >= 0 && zone < TouchLayout.COUNT) {
            sink.control(zone, false);
            switch (zone) {
                case TouchLayout.AIM:
                    if (aimHold && aimFingers > 0 && --aimFingers == 0) aim(false, now);
                    break;
                case TouchLayout.COVER: unhold(A, now); break;
                case TouchLayout.WEAPONS:
                    if (id == weaponFinger) {
                        weaponFinger = -1;
                        if (lean >= 0) { lastWeapon = lean; hold(UP + lean, now); unhold(UP + lean, now); }
                        else remindUntil = now + REMIND_MS;
                        lean = -1;
                    }
                    break;
                case TouchLayout.PANEL:
                    if (layout.hit(lastX[id], lastY[id], false) == TouchLayout.PANEL) sink.panel();
                    break;
                default:
                    if (PAD[zone] >= 0) unhold(PAD[zone], now);
            }
        }
        if (zone == TouchLayout.SURFACE) {
            if (id == scrollA || id == scrollB) {
                // one of the two has lifted: the scroll ends, and the other does nothing more until it lifts too
                int other = id == scrollA ? scrollB : scrollA;
                scrollA = scrollB = -1; setLook(0, 0);
                if (owner[other] == TouchLayout.SURFACE) owner[other] = WAKE;
            } else if (!moved[id] && now - downTime[id] <= MENU_TAP_MS) {
                // A tap anywhere chooses. The first one of a run is Start instead: a game opens on "press Start",
                // and Gears 2 and 3 take nothing else there (seen on a Thor, 2026-12-24: three taps, still the title).
                int b = started ? A : START;
                menuTaps++; hold(b, now); unhold(b, now);
            }
        }
        if (id == mover) {
            mover = -1; setMove(0, 0, now);
            if (latched) { latched = false; unhold(A, now); }   // the thumb left the stick: a kept run ends
            sink.control(TouchLayout.STICK, false);
        }
        if (id == looker) { looker = -1; lookUntil = 0; lookSeen = false; setLook(0, 0); }
    }

    // ---- a menu: swipe to move, tap to choose ----

    /** How far a finger travels for a menu's first step, and for each one after. */
    public float menuFirst() {
        return TouchLayout.bound((layout.fullBottom - layout.fullTop) * MENU_FIRST, MENU_MIN_DP * layout.density, MENU_MAX_DP * layout.density);
    }
    public float menuNext() { return menuFirst() * (MENU_NEXT / MENU_FIRST); }

    private void surfaceDown(int id, float y, long now) {
        downTime[id] = now; stepDir[id] = -1; far[id] = 0; moved[id] = false; flicked[id] = 0; walking[id] = false;
        if (scrollA >= 0) { owner[id] = WAKE; return; }   // a third finger is nothing
        for (int j = 0; j < POINTERS; j++) {
            if (j == id || owner[j] != TouchLayout.SURFACE) continue;
            // a second finger beside the first: from here the two scroll, and neither steps or taps
            scrollA = j; scrollB = id; moved[j] = moved[id] = true;
            scrollFrom = (lastY[j] + y) / 2;
            return;
        }
    }

    private void scroll() {
        float d = (lastY[scrollA] + lastY[scrollB]) / 2 - scrollFrom, first = menuFirst(), dead = first * .5f, whole = first * 3;
        float t = Math.min(1, (Math.abs(d) - dead) / (whole - dead));
        setLook(0, t <= 0 ? 0 : (d < 0 ? -1 : 1) * (LOOK_START + (1 - LOOK_START) * t));
    }

    private void swipe(int id, float x, float y, long now) {
        float first = menuFirst(), next = menuNext();
        boolean flick = now - downTime[id] < MENU_FLICK_MS;
        if (!flick && !walking[id]) {
            // no longer a flick: the walk starts where the finger was when it stopped being one (its last place
            // before this event), not from what the flick went past its step
            walking[id] = true;
            int dir = stepDir[id];
            if (dir >= 0) {
                boolean across = dir >= 2;
                float sign = dir == 0 || dir == 2 ? -1 : 1, along = (across ? lastX[id] - downX[id] : lastY[id] - downY[id]) * sign;
                if (along > 0) {
                    // (to the side too: what a slanted flick drifted is no turn)
                    downX[id] = lastX[id]; downY[id] = lastY[id];
                    far[id] = Math.max(0, far[id] - along);
                }
            }
        }
        // (two events far apart may be several steps: each turn of this takes one)
        for (int guard = 0; guard < queue.length; guard++) {
            float dx = x - downX[id], dy = y - downY[id];
            int dir = stepDir[id];
            if (dir < 0) {
                if (Math.max(Math.abs(dx), Math.abs(dy)) < first) return;
                dir = Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? 2 : 3) : (dy < 0 ? 0 : 1);
                if (flick && (flicked[id] & 1 << dir) != 0) return;   // a flick has had its one step that way
                step(id, dir, first, x, y, now);
                continue;
            }
            boolean across = dir >= 2;
            float sign = dir == 0 || dir == 2 ? -1 : 1, along = (across ? dx : dy) * sign, side = across ? dy : dx;
            if (along > far[id]) far[id] = along;
            if (along >= next) { if (flick) return; step(id, dir, next, x, y, now); }
            // turned back: a step the other way once it has come back the first distance from where it turned
            else if (far[id] - along >= first) { if (flick && (flicked[id] & 1 << (dir ^ 1)) != 0) return; step(id, dir ^ 1, first - far[id], x, y, now); }
            // the other way altogether, when that is clearly what is meant: a slant does not chatter
            else if (Math.abs(side) >= next && Math.abs(side) > Math.abs(along) * MENU_TURN) {
                stepDir[id] = -1;
                if (across) downX[id] = x; else downY[id] = y;
            } else return;
        }
    }

    /** One step that way. The place it is measured from moves on by this much that way, and comes level with the finger the other way. */
    private void step(int id, int dir, float by, float x, float y, long now) {
        float sign = dir == 0 || dir == 2 ? -1 : 1;
        if (dir >= 2) { downX[id] += sign * by; downY[id] = y; } else { downY[id] += sign * by; downX[id] = x; }
        stepDir[id] = dir; far[id] = 0; moved[id] = true;
        if (now - downTime[id] < MENU_FLICK_MS) flicked[id] |= 1 << dir;
        menuSteps++;
        trailX[trailNext] = x; trailY[trailNext] = y; trailDir[trailNext] = dir; trailAt[trailNext] = now;
        trailNext = (trailNext + 1) % TRAILS;
        if (queueSize < queue.length) { queue[(queueHead + queueSize) % queue.length] = dir; queueSize++; }
        pump(now);
        dirty = true;
    }

    /** The next waiting step, if the last one has been let go long enough for the game to have seen it. */
    private void pump(long now) {
        if (queueSize == 0 || now < stepFree) return;
        int dir = queue[queueHead];
        queueHead = (queueHead + 1) % queue.length; queueSize--;
        hold(UP + dir, now); unhold(UP + dir, now);
        stepFree = now + TAP_MS + MENU_GAP_MS;
    }
    // ---- the look stick: where the thumb is from its centre, held for as long as the thumb stays there ----

    private void stickLook(int id, float x, float y) {
        if (looker < 0) { looker = id; lookOriginX = x; lookOriginY = y; lookSeen = false; }   // it lands here
        if (looker != id) return;
        float r = lookRadius(), dx = x - lookOriginX, dy = y - lookOriginY;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d > r) {   // the thumb left the ring: the centre comes with it, so turning back answers at once
            float k = (d - r) / d;
            lookOriginX += dx * k; lookOriginY += dy * k;
            dx = x - lookOriginX; dy = y - lookOriginY; d = r;
        }
        lookKnobX = x; lookKnobY = y;
        float dead = r * LOOK_DEAD;
        if (d <= dead) { setLook(0, 0); if (lookSeen) dirty = true; return; }
        // gentle near the middle for small corrections, full speed at the edge
        float t = Math.min(1, (d - dead) / (r - dead));
        float out = (LOOK_START + (1 - LOOK_START) * (float) Math.pow(t, LOOK_CURVE)) * (aimOn ? AIM_LOOK : 1);
        setLook(dx / d * out, dy / d * out);
        lookSeen = true; dirty = true;
    }

    // ---- the stick: it lands under the thumb and is dragged along when the thumb leaves its ring ----

    private void stickDown(int id, float x, float y, long now) {
        mover = id;
        float knob = layout.radius[TouchLayout.STICK] * TouchLayout.KNOB, near = knob * 1.2f;
        float ddx = x - stickDownX, ddy = y - stickDownY;
        boolean twice = stickDownAt != 0 && now - stickDownAt <= DOUBLE_MS && stickStill && ddx * ddx + ddy * ddy <= near * near;
        stickDownAt = twice ? 0 : now; stickDownX = x; stickDownY = y; stickStill = true;
        // The cog stays on the glass; the safe rectangle is for the buttons, not for where a thumb may land.
        originX = TouchLayout.bound(x, layout.fullLeft + knob, layout.fullRight - knob);
        originY = TouchLayout.bound(y, layout.fullTop + knob, layout.fullBottom - knob);
        sink.control(TouchLayout.STICK, true);
        if (twice) { hold(L3, now); unhold(L3, now); }   // the left stick's click, as one short tap
        stickMove(x, y, now);
    }

    private void stickMove(float x, float y, long now) {
        float r = layout.radius[TouchLayout.STICK];
        float dx = x - originX, dy = y - originY;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d > r) {   // the thumb left the ring: the ring comes with it, the thumb stays on its edge
            float k = (d - r) / d;
            originX += dx * k; originY += dy * k;
        }
        float mag = Math.min(1, d / r), out = Math.max(0, (mag - .08f) / .92f);
        knobX = x; knobY = y;

        float sx = x - stickDownX, sy = y - stickDownY, still = r * TouchLayout.KNOB * .6f;
        if (sx * sx + sy * sy > still * still) stickStill = false;
        setMove(d > 0 ? dx / d * out : 0, d > 0 ? dy / d * out : 0, now);
        dirty = true;
    }

    // ---- the pad ----

    private void aim(boolean on, long now) {
        if (aimOn == on) return;
        aimOn = on; layout.zoomOn = on; dirty = true;
        if (on) hold(LT, now); else unhold(LT, now);
        // a thumb resting on the look stick: its push changes with Aim at once
        if (lookStyle == LOOK_STICK && looker >= 0) stickLook(looker, lastX[looker], lastY[looker]);
    }
    /** One more reason for a button to be down. It goes down at once. */
    private void hold(int b, long now) {
        if (b == START) started = true;
        if (holds[b]++ != 0) return;
        releaseAt[b] = 0;
        if (!down[b]) { down[b] = true; pressedAt[b] = now; sink.button(b, true); }
        if (b == A) coverSince = now;
    }
    /** One reason fewer. The last one lets go, but never sooner than a tap the game can see. */
    private void unhold(int b, long now) {
        if (holds[b] == 0 || --holds[b] != 0) return;
        if (b == A && running) { running = false; dirty = true; }
        if (now - pressedAt[b] >= TAP_MS) release(b);
        else releaseAt[b] = pressedAt[b] + TAP_MS;
    }
    private void release(int i) { releaseAt[i] = 0; down[i] = false; sink.button(i, false); }
    private void setMove(float x, float y, long now) {
        if (moveX != x || moveY != y) { moveX = x; moveY = y; dirty = true; sink.stick(0, x, y); }
        // The stick is at rest (it came back, or never left its dead zone): a run that was kept going ends.
        if (x == 0 && y == 0 && latched) { latched = false; unhold(A, now); }
    }
    private void setLook(float x, float y) {
        if (lookX == x && lookY == y) return;
        lookX = x; lookY = y; sink.stick(1, x, y);
    }

    // ---- time ----

    private float target(long now) { return fingers == 0 && (dim || (fades() && now - idleSince >= idleMs())) ? FADED : 1; }
    private void advance(long now) {
        long dt = now - fadeClock;
        fadeClock = now;
        if (dt <= 0) return;
        float to = target(now);
        if (level == to) return;
        // Only the time since the fade was due counts: a long sleep must not jump it.
        long since = to == 1 ? wokeAt : dim ? dimAt : idleSince + idleMs();
        float step = Math.min(dt, Math.max(0, now - since)) * (1 - FADED);
        level = level < to ? Math.min(to, level + step / FADE_IN_MS) : Math.max(to, level - step / FADE_OUT_MS);
        dirty = true;
    }

    /** Moves time on. True while something timed is still to come; there is no idle frame loop. */
    public boolean tick(long now) {
        advance(now);
        if (lookUntil != 0 && now >= lookUntil) { lookUntil = 0; looker = -1; setLook(0, 0); }
        boolean pending = lookUntil != 0;
        for (int i = 0; i < 16; i++) {
            if (releaseAt[i] != 0 && now >= releaseAt[i]) release(i);
            pending |= releaseAt[i] != 0;
        }
        if (holds[A] > 0 && !running) {
            if (now - coverSince >= RUN_MS) {
                // Held: this is a run. A run lowers the weapon, so a tapped Aim goes off with it.
                running = true; dirty = true;
                if (!aimHold) aim(false, now);
            } else pending = true;
        }
        if (remindUntil != 0) {
            if (now >= remindUntil) { remindUntil = 0; dirty = true; } else pending = true;
        }
        // a menu's steps that had to wait their turn
        pump(now);
        if (queueSize > 0) pending = true;
        return pending || level != target(now);
    }

    /** Everything let go at once: a pause, lost focus, a controller taking over. */
    public void cancel() { cancel(false); }
    /** waiting: the fingers that are down stay known, owning nothing, so each is ignored until it lifts. */
    private void cancel(boolean waiting) {
        fingers = 0;
        for (int i = 0; i < POINTERS; i++) {
            if (waiting && touching[i]) { owner[i] = WAKE; fingers++; } else { owner[i] = -1; touching[i] = false; }
        }
        for (int i = 0; i < 16; i++) { holds[i] = 0; releaseAt[i] = 0; if (down[i]) release(i); }
        mover = looker = weaponFinger = lean = scrollA = scrollB = -1; lookUntil = remindUntil = 0; lookSeen = false;
        queueSize = 0;
        aimOn = running = latched = false; aimFingers = 0; coverDownAt = stickDownAt = 0;
        layout.zoomOn = false;
        if (moveX != 0 || moveY != 0) { moveX = moveY = 0; sink.stick(0, 0, 0); }
        setLook(0, 0);
        dirty = true;
    }
}
