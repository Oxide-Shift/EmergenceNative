// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Choreographer;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.RoundedCorner;
import android.view.View;
import android.view.WindowInsets;
import org.libsdl.app.TouchPad;

/**
 * The touch controls' layer: one view over the game. TouchLayout says where things are, TouchInput what the
 * fingers mean, TouchArt how it looks and moves; this joins them to Android and to the pad. Fingers and frames
 * use only what was made at the start, and a frame is asked for only while something is moving.
 */
final class TouchControls extends View implements TouchInput.Sink, Choreographer.FrameCallback, InputManager.InputDeviceListener {
    // Each control's own wear (a fixed seed) and its pad letter where the games prompt with one. A control's
    // TouchArt id is its TouchLayout number; the weapon slots take the four after.
    private static final int[] SEED = {11, 23, 37, 41, 53, 67, 71, 83, 97, 101, 113};
    private static final char[] PIP = {0, 'A', 0, 'X', 'B', 0, 'Y', 0, 0, 0, 0};
    private static final int[] ICON = {TouchArt.FIRE_HIP, TouchArt.COVER, TouchArt.AIM_OFF, TouchArt.USE, TouchArt.MELEE,
            TouchArt.RELOAD, TouchArt.EYE, TouchArt.WEAPONS, TouchArt.TACCOM, TouchArt.ZOOM, TouchArt.STICK,
            TouchArt.PANEL, TouchArt.START, TouchArt.SCORES, TouchArt.TAG_LT, TouchArt.TAG_LB, TouchArt.TAG_RB, TouchArt.TAG_RT};
    // The four weapon slots round Weapons, as the pad's cross has them: up, down, left, right.
    private static final int SLOT = 14;
    private static final long RESET_ASK_MS = 3000;
    private static final int[] SLOT_ICON = {TouchArt.GRENADE, TouchArt.PISTOL, TouchArt.RIFLE, TouchArt.SHOTGUN};
    private static final int[] SLOT_SEED = {131, 149, 163, 179};
    private static final float[] SLOT_X = {0, 0, -1, 1}, SLOT_Y = {-1, 1, 0, 0};
    // Judgment lays its pad out differently from the other three (its own controller screen, read 2026-12-26): Y
    // switches weapon, the left bumper throws the grenade, and the cross is point of interest (up) and Tac-Com (down)
    // with nothing left or right. The controls send the same pad buttons as ever; only their pictures change.
    private static final int[] JUDGMENT_SLOT = {TouchArt.EYE, TouchArt.TACCOM, -1, -1};
    // a slot is this much of Weapons, and this far out from it (in its radii) when fully open
    private static final float SLOT_SIZE = .78f, SLOT_OUT = 1.95f;
    private static final char MARK = '\u25c6';   // on the slot last picked
    // In a menu the four face buttons, and in a cutscene A, are other sizes than in the game: they have their
    // own pictures (TouchArt ids), as has the look stick's knob. Their icons are the pad's letters alone.
    private static final int FACE = 18, CUT_A = 22, LOOK_KNOB = 23;
    // A menu's hint, one line at the very bottom ("swipe to move, tap to choose"), under the games' own lowest
    // line (TouchLayout.captionY), and the arrow each step of a swipe leaves (dp).
    private static final float HINT_DP = 13, TRAIL_DP = 16, TRAIL_OUT_DP = 30;
    // Kept for the whole run, not the layer: once swiped and tapped, the hint is not shown again.
    private static final TouchPolicy.Hint HINT = new TouchPolicy.Hint();
    private static final int[] FACE_SEED = {193, 197, 199, 211}, FACE_ICON = {TouchArt.LETTER_A, TouchArt.LETTER_B, TouchArt.LETTER_X, TouchArt.LETTER_Y};

    private static final int CUT_SEED = 223, LOOK_SEED = 227;
    /** One set of controls gives way to another in this long (seconds). */
    private static final float SWITCH_S = .18f;
    /** The look stick is drawn between these parts of the left stick's ring, whatever its real travel, and this much fainter. */
    private static final float LOOK_SMALLEST = .45f, LOOK_LARGEST = .9f, LOOK_RING_ALPHA = .8f, LOOK_KNOB_ALPHA = .7f;

    // ---- where the game is, from the engine (GameHostActivity.onGameState). All of it on the main thread. ----
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static TouchControls live;

    private static long reportedAt;
    // The set each kind of game is in by what was reported so far (TouchPolicy.state needs what it said before,
    // and the reports may begin before there is a layer to say which game this is).
    private static final String[] KIND = {"gow1", "gow2", "gowj"};   // Gears 3 goes by Gears 2's rules; anything else by Judgment's
    private static final int[] reported = new int[KIND.length];
    /** From any thread (the engine calls on SDL's own). The last word is kept, so a layer made later starts from it. */
    static void gameState(final String where, final boolean cutscene) {
        final long at = SystemClock.uptimeMillis();
        MAIN.post(() -> {
            for (int k = 0; k < KIND.length; k++) reported[k] = TouchPolicy.state(KIND[k], where, cutscene, reported[k]);
            reportedAt = at;
            if (live != null) live.gameState(false);
        });
    }
    // A set counts once it has been the latest one reported for a moment (TouchPolicy.Settle): labels flicker at a map load.
    private final TouchPolicy.Settle settle = new TouchPolicy.Settle();
    private final Runnable settleKick = () -> gameState(false);
    // In a cutscene only the skip button is there. Some stretches the game calls a cutscene are played (Gears 3's
    // flashbacks keep the bars on while the player runs), so the player can ask for the controls: a swipe up brings
    // the full set back until the game's state next changes, and a pill at the top says so and takes them away again.
    private static final float SWIPE_DP = 56, CUT_DP = 15.5f;   // the pill's letters: a little larger than a menu's hint, it has to be read in a glance
    private static final long CUT_HINT_MS = 3500;
    private boolean cutsceneOpen, swipeDone;
    private long cutShownAt;
    private int swipeId = -1;
    private float swipeX, swipeY;
    private void gameState(boolean first) {
        // an older engine never says anything: the full set, as before
        settle.report(reported["gow1".equals(game) ? 0 : "gow2".equals(game) || "gow3".equals(game) ? 1 : 2], reportedAt);
        long now = SystemClock.uptimeMillis();
        int next = settle.settled(now);
        MAIN.removeCallbacks(settleKick);
        if (settle.due() != 0) MAIN.postDelayed(settleKick, Math.max(1, settle.due() - now));
        if (next != TouchPolicy.CUTSCENE) cutsceneOpen = false;
        int want = next == TouchPolicy.CUTSCENE && cutsceneOpen ? TouchPolicy.FULL : next;
        boolean changed = next != gameState;
        if (!changed && (editing || want == layout.state)) return;
        gameState = next;
        if (changed && next == TouchPolicy.CUTSCENE) {
            // the pill shows for a moment as a cutscene begins, so the way out is known before it is needed
            cutShownAt = now;
            MAIN.postDelayed(hintKick, CUT_HINT_MS + 20);
            invalidate();
        }
        if (first) layout.state = want;   // a new layer starts in its set; nothing to fade from
        else if (!editing) show(want);    // the editor works on the full set; it catches up when it closes
        hint();
    }
    private final Runnable hintKick = () -> { invalidate(); hint(); };
    /** Tells the hint whether a menu's set is up, and asks for the frames in which it comes and goes. */
    private void hint() {
        long now = SystemClock.uptimeMillis();
        HINT.menu(layout.state == TouchPolicy.MENU && !editing, now);
        removeCallbacks(hintKick);
        long at = HINT.next(now);
        if (at != 0) { postDelayed(hintKick, at - now + 1); invalidate(); }
    }
    /** Another set of controls: what is held is let go first, then the old set fades out as the new one comes in. */
    private void show(int next) {
        if (layout.state == next) return;
        from.state = layout.state;
        for (int i = 0; i < TouchLayout.COUNT; i++) { from.x[i] = layout.x[i]; from.y[i] = layout.y[i]; from.scale[i] = layout.scale[i]; }
        fit(from);
        input.switched(next == TouchPolicy.CUTSCENE, SystemClock.uptimeMillis());
        art.release();
        layout.state = next;
        arrange();
        switchIn = shown ? 0 : 1;
        removeCallbacks(fadeKick);
        if (shown && config.fade && next != TouchPolicy.CUTSCENE) postDelayed(fadeKick, TouchInput.IDLE_MS + 20);
        schedule();
    }
    private static int artId(TouchLayout l, int control) {

        int f = l.state == TouchPolicy.FULL ? -1 : TouchLayout.face(control);
        return f < 0 ? control : l.state == TouchPolicy.MENU ? FACE + f : CUT_A;
    }

    private final GameHostActivity activity;
    private final boolean allowed;
    private final Runnable panel;
    private final TouchLayout layout = new TouchLayout();
    // the set that is fading out while another comes in
    private final TouchLayout from = new TouchLayout();
    private final String game;
    private int gameState = TouchPolicy.FULL;
    private float switchIn = 1, lookIn, lastLookX, lastLookY, lastLookKnobX, lastLookKnobY;
    private final TouchInput input = new TouchInput(layout, this);
    private final TouchPolicy policy = new TouchPolicy();
    private final TouchArt art;
    private TouchConfig config;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Choreographer clock = Choreographer.getInstance();
    private final InputManager devices;
    private final Vibrator vibrator;
    private final VibrationEffect tick;
    private final SharedPreferences positions;
    private final String[] positionX = new String[TouchLayout.COUNT], positionY = new String[TouchLayout.COUNT], scales = new String[TouchLayout.COUNT];
    private final String done, reset, resetAsk, editHelp, menuHint, cutHint, cutHide;
    private float hintWide, hintFloor, cutHintWide, cutHideWide;
    private int seenSteps, seenTaps;
    private boolean frame, editing, shown, savePending, resumeGyro, easing;
    private int selected = TouchLayout.FIRE, editorPointer = -1;
    private float insetLeft, insetTop, insetRight, insetBottom, usableTop, cutBottom, dragX, dragY;
    // the pad whose use hid the layer (its device id), and when Reset was first pressed (it asks once more)
    private int hidBy = -1;
    private long resetAsked;
    // how far in the stick, Zoom and the weapon slots are (0 gone .. 1 there), and where the stick last was
    private float stickIn, zoomIn, slotsIn, lastOriginX, lastOriginY, lastKnobX, lastKnobY;
    private long drawn;
    private final float density;
    private final Runnable openPanel;
    // Settings writes and activity launches run outside the MotionEvent call stack.
    private final Runnable editorDone = () -> finishEdit();
    private final Runnable editorReset = () -> { layout.reset(); arrange(); savePending = true; };
    private final Runnable resetLapsed = () -> { resetAsked = 0; invalidate(); };
    // Four seconds after the last finger: one frame, and the fade takes it from there.
    private final Runnable fadeKick = new Runnable() {
        @Override public void run() {
            long at = input.fadeAt(), now = SystemClock.uptimeMillis();
            if (at == 0 || !shown) return;
            if (now < at) postDelayed(this, at - now + 20); else schedule();
        }
    };

    TouchControls(GameHostActivity a, TouchConfig config, boolean allowed, Runnable panel) {
        super(a);
        activity = a; this.config = config; this.allowed = allowed; this.panel = panel;
        openPanel = () -> { release(); this.panel.run(); };
        density = getResources().getDisplayMetrics().density;
        art = new TouchArt(density);
        art.spins(TouchLayout.FIRE, true);
        art.saw(TouchLayout.MELEE);
        policy.touchscreen = TouchConfig.screen(a); policy.builtIn = TouchConfig.builtIn();
        policy.suspended = true;
        // v2: the control list changed with the design, so a v1 layout's numbers would mean other controls.
        positions = a.getSharedPreferences("touch-layout-v2", android.content.Context.MODE_PRIVATE);
        for (int i = 0; i < TouchLayout.COUNT; i++) {
            positionX[i] = "x" + i; positionY[i] = "y" + i; scales[i] = "s" + i;
            layout.x[i] = TouchLayout.bound(positions.getFloat(positionX[i], layout.x[i]), 0, 1);
            layout.y[i] = TouchLayout.bound(positions.getFloat(positionY[i], layout.y[i]), 0, 1);
            layout.scale[i] = TouchLayout.bound(positions.getFloat(scales[i], 1), .65f, 1.8f);
        }
        Intent in = a.getIntent();
        done = word(in, "done", "Done"); reset = word(in, "reset", "Reset"); resetAsk = word(in, "reset_ask", "Reset?");
        editHelp = word(in, "help", "Drag a control; use - / + to resize it.");
        text.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        menuHint = word(in, "menu_hint", "Swipe to move  \u00b7  Tap to choose");
        text.setTextSize(HINT_DP * density);
        hintWide = text.measureText(menuHint);   // measured once, here
        cutHint = word(in, "cut_hint", "Swipe up for controls");
        cutHide = word(in, "cut_hide", "Hide controls");
        text.setTextSize(CUT_DP * density);
        cutHintWide = text.measureText(cutHint); cutHideWide = text.measureText(cutHide);
        game = in.getStringExtra("game");
        live = this;
        gameState(true);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        devices = a.getSystemService(InputManager.class);
        if (devices != null) devices.registerInputDeviceListener(this, null);
        // A press is felt on glass: one short, light tick, made once.
        Vibrator v = a.getSystemService(Vibrator.class);
        vibrator = v != null && v.hasVibrator() ? v : null;
        tick = vibrator == null ? null
                : VibrationEffect.createOneShot(12, vibrator.hasAmplitudeControl() ? 70 : VibrationEffect.DEFAULT_AMPLITUDE);
        apply(config);
    }
    private static String word(Intent in, String key, String fallback) {
        String v = in.getStringExtra(TouchConfig.PREFIX + key); return v == null ? fallback : v;
    }
    void apply(TouchConfig c) {
        release(); switchIn = 1; config = c; policy.mode = c.mode; input.sensitivity = c.sensitivity / 100f;
        input.aimHold = c.aimHold; input.runDouble = c.runDouble; input.fadeIdle = c.fade; input.lookStyle = c.lookStyle;
        TouchPad.enable(allowed && policy.available());
        arrange(); visibility(); rest();
    }
    void resume(boolean running) {
        policy.suspended = !running;
        if (!running) { release(); saveLayout(); }
        visibility();
        if (editing && running) EnSurface.panel(true);
    }
    void release() {
        input.cancel(); input.dirty = false; art.release(); TouchPad.activate(false);
        resumeGyro = false;
        editorPointer = -1;
        if (frame) { clock.removeFrameCallback(this); frame = false; }
        rest();
        invalidate();
    }
    /** The idle count starts again from now. */
    private void rest() {
        removeCallbacks(fadeKick);
        if (!shown || editing) return;
        input.idle(SystemClock.uptimeMillis());
        // (A cutscene dims the layer only as it begins, in show: here the layer has just come into view, perhaps
        // under the one finger that brought it back from a controller, which TouchInput never hears of.)
        if (input.fades()) postDelayed(fadeKick, input.idleMs() + 20);
    }
    void close() {
        release(); if (devices != null) devices.unregisterInputDeviceListener(this);
        removeCallbacks(openPanel); removeCallbacks(editorDone); removeCallbacks(editorReset); removeCallbacks(fadeKick);
        removeCallbacks(resetLapsed); removeCallbacks(hintKick);
        saveLayout();
        art.forget();
        if (live == this) live = null;
        MAIN.removeCallbacks(settleKick);
    }
    private void visibility() {
        boolean next = allowed && policy.visible();
        if (shown != next) {
            shown = next; setVisibility(next ? VISIBLE : INVISIBLE);
            stickIn = zoomIn = slotsIn = lookIn = 0; switchIn = 1;
            if (next) pictures();
            rest();
        }
        TouchPad.activate(next && !editing);
    }
    /** A pad's button or stick was used: the layer goes, and everything held with it (a tapped Aim too). */
    void controller(int device) {
        hidBy = device;
        if (policy.physicalUsed && !shown && !editing) return;
        release(); policy.controller();
        if (editing) finishEdit();
        activity.pauseTouchGyro(false);
        visibility();
    }
    // What each pad's axes are, kept by device id so a stick event looks nothing up: whether it is a pad at
    // all, which axes are its right stick, and each trigger axis's resting value and range (0: not a trigger).
    private static final int PADS = 8;
    private static final int[] TRIGGER = {MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_BRAKE,
            MotionEvent.AXIS_GAS, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ};
    private static final int[] padId = new int[PADS], padRight = new int[PADS];
    private static final boolean[] padReal = new boolean[PADS];
    private static final float[] padMin = new float[PADS * 6], padRange = new float[PADS * 6];
    private static int pads, padNext;
    /** How far a stick has to be pushed to count as the pad being used; a trigger or the d-pad, less. */
    static final float STICK_USED = .35f, PRESS_USED = .2f;
    private static int pad(MotionEvent e) {
        int id = e.getDeviceId();
        for (int i = 0; i < pads; i++) if (padId[i] == id) return i;
        InputDevice device = e.getDevice();
        if (device == null) return -1;
        int at = pads < PADS ? pads++ : (padNext = (padNext + 1) % PADS);
        padId[at] = id; padReal[at] = TouchConfig.pad(device);
        boolean separate = device.getMotionRange(MotionEvent.AXIS_LTRIGGER) != null || device.getMotionRange(MotionEvent.AXIS_BRAKE) != null;
        boolean z = device.getMotionRange(MotionEvent.AXIS_Z) != null && device.getMotionRange(MotionEvent.AXIS_RZ) != null;
        boolean rx = device.getMotionRange(MotionEvent.AXIS_RX) != null && device.getMotionRange(MotionEvent.AXIS_RY) != null;
        padRight[at] = z && (separate || !rx) ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX;
        for (int k = 0; k < 6; k++) {
            // Z and RZ are triggers only on a pad that has its right stick on RX/RY and no other trigger axes.
            InputDevice.MotionRange range = k >= 4 && (separate || !z || !rx) ? null : device.getMotionRange(TRIGGER[k]);
            padMin[at * 6 + k] = range == null ? 0 : range.getMin();
            padRange[at * 6 + k] = range == null ? 0 : range.getRange();
        }
        return at;
    }
    /**
     * Whether a pad was really used. Joystick noise at rest is not use (nor a trigger whose idle value is -1),
     * and neither is anything from a device that is not a pad (TouchPolicy.pad).
     */
    static boolean used(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return false;
        int at = pad(e);
        if (at < 0 || !padReal[at]) return false;
        int rightX = padRight[at], rightY = rightX == MotionEvent.AXIS_Z ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY;
        if (Math.abs(e.getAxisValue(MotionEvent.AXIS_X)) > STICK_USED || Math.abs(e.getAxisValue(MotionEvent.AXIS_Y)) > STICK_USED
                || Math.abs(e.getAxisValue(rightX)) > STICK_USED || Math.abs(e.getAxisValue(rightY)) > STICK_USED
                || Math.abs(e.getAxisValue(MotionEvent.AXIS_HAT_X)) > PRESS_USED || Math.abs(e.getAxisValue(MotionEvent.AXIS_HAT_Y)) > PRESS_USED) return true;
        for (int k = 0; k < 6; k++) {
            float range = padRange[at * 6 + k];
            if (range > 0 && (e.getAxisValue(TRIGGER[k]) - padMin[at * 6 + k]) / range > PRESS_USED) return true;
        }
        return false;
    }
    // A device that only appears or changes hides nothing and lets nothing go: only a pad being used does
    // (controller). What is known about the devices is looked up afresh, and if that changes whether the
    // touch controls are offered at all (a handheld's own pad), what is held is let go.
    private void devices() {
        TouchConfig.forget(); pads = padNext = 0;
        boolean was = policy.available();
        policy.builtIn = TouchConfig.builtIn();
        if (was != policy.available()) release();
        visibility();
    }
    @Override public void onInputDeviceAdded(int id) { devices(); }
    @Override public void onInputDeviceChanged(int id) { devices(); }
    @Override public void onInputDeviceRemoved(int id) {
        // The pad that hid the layer is gone (switched off, out of battery): the touch controls come back.
        if (id == hidBy) { hidBy = -1; policy.touch(); }
        devices();
    }

    void edit() {
        if (!allowed || !policy.available()) return;
        release(); editing = true;
        if (layout.state != TouchPolicy.FULL) { layout.state = TouchPolicy.FULL; arrange(); }
        switchIn = 1; hint();
        policy.touch(); visibility(); removeCallbacks(fadeKick);
        EnSurface.panel(true); activity.pauseTouchGyro(true); invalidate();
    }
    boolean editing() { return editing; }
    private void finishEdit() {
        editing = false; editorPointer = -1; resetAsked = 0; removeCallbacks(resetLapsed); saveLayout();
        if (layout.state != gameState) { layout.state = gameState; arrange(); }
        hint();
        EnSurface.panel(false); activity.pauseTouchGyro(false); visibility(); rest(); invalidate();
    }
    private void saveLayout() {
        if (!savePending) return;
        SharedPreferences.Editor e = positions.edit();
        for (int i = 0; i < TouchLayout.COUNT; i++) e.putFloat(positionX[i], layout.x[i]).putFloat(positionY[i], layout.y[i]).putFloat(scales[i], layout.scale[i]);
        e.apply(); savePending = false;
    }
    @Override public WindowInsets onApplyWindowInsets(WindowInsets in) {
        android.graphics.Insets safe = in.getInsets(WindowInsets.Type.systemGestures() | WindowInsets.Type.displayCutout());
        insetLeft = safe.left; insetTop = safe.top; insetRight = safe.right; insetBottom = safe.bottom;
        usableTop = safe.top;   // for the tags: they are along the middle of the top edge, clear of the round corners
        // for a menu's caption: it takes no touch and is in the middle of the bottom edge, so only a cutout moves it
        cutBottom = in.getInsets(WindowInsets.Type.displayCutout()).bottom;
        if (Build.VERSION.SDK_INT >= 31) {
            for (int i = 0; i < 4; i++) {
                RoundedCorner corner = in.getRoundedCorner(i);
                if (corner == null) continue;
                float r = corner.getRadius() * .5f;
                if (i == RoundedCorner.POSITION_TOP_LEFT || i == RoundedCorner.POSITION_BOTTOM_LEFT) insetLeft = Math.max(insetLeft, r);
                else insetRight = Math.max(insetRight, r);
                if (i == RoundedCorner.POSITION_TOP_LEFT || i == RoundedCorner.POSITION_TOP_RIGHT) insetTop = Math.max(insetTop, r);
                else insetBottom = Math.max(insetBottom, r);
            }
        }
        // The system sends these often, mostly with nothing new: fingers are let go only if a control moved.
        if (arrange()) release();
        visibility(); return in;
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { if (arrange()) release(); visibility(); }
    /** True when the layout came out different from the one before. */
    private boolean arrange() {
        boolean changed = fit(layout);
        pictures();
        invalidate();
        return changed;
    }
    private boolean fit(TouchLayout l) {
        float margin = 10 * density;
        l.view(getWidth(), getHeight(), usableTop, getHeight() - cutBottom);
        l.aimLeft = config.aimLeft;
        return l.fit(insetLeft + margin, insetTop + margin,
                getWidth() - insetLeft - insetRight - margin * 2, getHeight() - insetTop - insetBottom - margin * 2,
                density, config.size / 100f, config.leftHanded);
    }
    /** The look stick's ring as drawn: its real travel, kept a little smaller than the left stick's ring and never tiny. */
    private float lookRing() {
        float ring = layout.radius[TouchLayout.STICK];
        return TouchLayout.bound(input.lookRadius(), ring * LOOK_SMALLEST, ring * LOOK_LARGEST);
    }
    /** The cogs' pictures, made as soon as their sizes are known (Zoom's and the weapon slots' too), not by a frame. */
    private void pictures() {
        if (getWidth() <= 0 || getHeight() <= 0 || !allowed || !policy.available()) return;
        int s = TouchLayout.STICK;
        art.prepare(s, layout.radius[s] * TouchLayout.KNOB, SEED[s]);
        art.prepare(LOOK_KNOB, lookRing() * TouchLayout.KNOB, LOOK_SEED);
        if (layout.state == TouchPolicy.FULL) {
            for (int i = 0; i < s; i++) art.prepare(i, layout.radius[i], SEED[i]);
            for (int k = 0; k < 4; k++) art.prepare(SLOT + k, layout.radius[TouchLayout.WEAPONS] * SLOT_SIZE, SLOT_SEED[k]);
        } else if (layout.state == TouchPolicy.MENU) {
            for (int i = 0; i < s; i++) if (layout.shown(i) && TouchLayout.face(i) >= 0) art.prepare(FACE + TouchLayout.face(i), layout.radius[i], FACE_SEED[TouchLayout.face(i)]);
        } else art.prepare(CUT_A, layout.radius[TouchLayout.COVER], CUT_SEED);
    }

    // ---- frames: only while something moves ----

    private void schedule() { if (!frame) { frame = true; clock.postFrameCallback(this); } }
    @Override public void doFrame(long nanos) {
        frame = false;
        if (resumeGyro) { resumeGyro = false; activity.pauseTouchGyro(false); }
        // A tap's timed release, the run's threshold, the slots' reminder, the fade: all of them are due by time.
        boolean pending = input.tick(nanos / 1000000);
        redraw();
        if (pending) schedule();
    }
    private void redraw() {
        if (input.dirty || easing || art.animating()) { input.dirty = false; invalidate(); }
    }

    // ---- what the fingers did, from TouchInput ----

    @Override public void button(int button, boolean down) { TouchPad.button(button, down); }
    @Override public void stick(int stick, float x, float y) { TouchPad.stick(stick, x, y); }
    @Override public void control(int control, boolean down) {
        if (control == TouchLayout.STICK) {
            art.press(control, down, input.originX, input.originY, layout.radius[control] * TouchLayout.KNOB);
            return;   // no tick for the stick: the thumb lives there
        }
        if (!TouchLayout.tag(control)) art.press(artId(layout, control), down, layout.cx[control], layout.cy[control], layout.radius[control]);
        if (!down) return;
        if (control == TouchLayout.RELOAD) art.snap(control);
        if (config.vibrate && tick != null) {
            try { vibrator.vibrate(tick); } catch (RuntimeException ignored) {}
        }
    }
    @Override public void panel() { post(openPanel); }

    /** The middle of the cutscene pill, and half its height. */
    private float cutPillY() { return layout.top + CUT_DP * density * 2.1f; }
    /**
     * In a cutscene: a swipe up (longer than SWIPE_DP, more up than sideways) opens the full controls; with them
     * open, a tap on the pill closes them. True when this event was the gesture and is not for the controls.
     */
    private boolean cutGesture(MotionEvent e, int action, int index) {
        if (action == MotionEvent.ACTION_DOWN) {
            swipeId = e.getPointerId(index); swipeX = e.getX(index); swipeY = e.getY(index); swipeDone = false;
            float size = CUT_DP * density, hw = cutHideWide / 2 + size * 2, hh = size * 1.9f;
            if (cutsceneOpen && Math.abs(swipeX - (layout.left + layout.width / 2)) <= hw && Math.abs(swipeY - cutPillY()) <= hh) {
                swipeDone = true; cutsceneOpen = false; gameState(false);
                // The cutscene set comes back dimmed, but frames stop once the switch has eased in: ask for the ones in
                // which it fades, or the last bright frame stays on the glass until the next touch (tablet, 2026-12-26).
                for (int ms = 300; ms <= 2700; ms += 300) MAIN.postDelayed(hintKick, ms);
                return true;
            }
            return false;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { boolean was = swipeDone; swipeId = -1; swipeDone = false; return was; }
        if (swipeDone) return true;   // the finger that made the gesture does nothing more
        if (cutsceneOpen || swipeId < 0 || action != MotionEvent.ACTION_MOVE) return false;
        int i = e.findPointerIndex(swipeId);
        if (i < 0) return false;
        float dx = e.getX(i) - swipeX, dy = e.getY(i) - swipeY;
        if (dy > -SWIPE_DP * density || -dy < 1.5f * Math.abs(dx)) return false;
        swipeDone = true; cutsceneOpen = true; gameState(false);
        return true;
    }
    /** The host calls this even while this view is invisible, to allow a touch to reclaim the pad. */
    boolean touch(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_TOUCHSCREEN) != InputDevice.SOURCE_TOUCHSCREEN
                || !allowed || !policy.available() || policy.suspended) return false;
        int action = e.getActionMasked(), index = e.getActionIndex();
        if (action == MotionEvent.ACTION_CANCEL) { release(); activity.pauseTouchGyro(true); return true; }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            // A controller had the game: this finger only brings the layer back. It is never given to
            // TouchInput, so it owns nothing until it lifts. (Not so for the idle fade: there every touch counts.)
            boolean reveal = policy.touch();
            visibility();
            if (reveal) return true;
        }
        if (!shown) return true;
        if (editing) { editTouch(e); return true; }
        if (!TouchPad.ready()) return true;
        long now = e.getEventTime();
        if (gameState == TouchPolicy.CUTSCENE && cutGesture(e, action, index)) {
            // the gesture's own lift still starts the idle fade, or what it left on screen would stay until the next touch
            // TouchInput saw this finger go down, so it has to see it lift, or it ignores the next touch (Gears 2's menu, 2026-12-27).
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) input.lift(e.getPointerId(index), now);
            if (action == MotionEvent.ACTION_UP) { removeCallbacks(fadeKick); if (input.fades()) postDelayed(fadeKick, input.idleMs() + 20); }
            schedule(); redraw(); return true;
        }
        if (action == MotionEvent.ACTION_DOWN) { resumeGyro = true; removeCallbacks(fadeKick); }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            // the hint waits for the first touch of a menu visit, then has a little longer
            if (layout.state == TouchPolicy.MENU) { HINT.touched(SystemClock.uptimeMillis()); hint(); }
            input.press(e.getPointerId(index), e.getX(index), e.getY(index), now);
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < e.getPointerCount(); i++) input.move(e.getPointerId(i), e.getX(i), e.getY(i), now);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            int id = e.getPointerId(index);
            input.move(id, e.getX(index), e.getY(index), now);
            input.lift(id, now);
            if (action == MotionEvent.ACTION_UP && input.fades()) postDelayed(fadeKick, input.idleMs() + 20);
        } else return true;
        // the hint has done its work once the player has both swiped and tapped
        if (input.menuSteps != seenSteps) { seenSteps = input.menuSteps; HINT.swiped(SystemClock.uptimeMillis()); hint(); }
        if (input.menuTaps != seenTaps) { seenTaps = input.menuTaps; HINT.tapped(SystemClock.uptimeMillis()); hint(); }
        schedule();
        redraw();
        return true;
    }
    private void editTouch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            float x = e.getX(), y = e.getY();
            // The bar's own four buttons (smaller, larger, Reset, Done) come first; the rest of the bar lets a
            // control that lies under it be picked.
            int item = layout.bar(x, y);
            if (item >= 0) {
                long now = SystemClock.uptimeMillis();
                boolean sure = item == 2 && resetAsked != 0 && now - resetAsked < RESET_ASK_MS;
                removeCallbacks(resetLapsed); resetAsked = 0;
                if (item < 2) { layout.scale[selected] = TouchLayout.bound(layout.scale[selected] + (item == 0 ? -.1f : .1f), .65f, 1.8f); arrange(); savePending = true; }
                else if (item == 3) post(editorDone);
                else if (sure) post(editorReset);
                else { resetAsked = now; postDelayed(resetLapsed, RESET_ASK_MS); }   // Reset asks once more
                invalidate();
                return;
            }
            int hit = layout.hit(x, y, true);
            if (hit >= 0) { selected = hit; editorPointer = e.getPointerId(0); dragX = x - layout.cx[hit]; dragY = y - layout.cy[hit]; invalidate(); }
        } else if (action == MotionEvent.ACTION_MOVE && editorPointer >= 0) {
            int i = e.findPointerIndex(editorPointer);
            if (i >= 0) { layout.move(selected, e.getX(i) - dragX, e.getY(i) - dragY); arrange(); savePending = true; }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) editorPointer = -1;
    }

    // ---- drawing: all of it through TouchArt ----

    /** One step of something coming in or going out; says so while it is still on its way. */
    private float ease(float v, boolean in, float dt, float rate) {
        float to = in ? 1 : 0;
        if (v == to) return v;
        v += (to - v) * Math.min(1, rate * dt);
        if (Math.abs(to - v) < .01f) return to;
        easing = true;
        return v;
    }
    @Override protected void onDraw(Canvas c) {
        if (!shown) return;
        long now = SystemClock.uptimeMillis();
        float dt = drawn == 0 ? .016f : Math.min(.05f, (now - drawn) / 1000f);
        drawn = now;
        boolean aim = !editing && input.aim(), stick = !editing && input.moving(), slots = !editing && input.slots();
        boolean look = !editing && input.looking();
        int lean = slots ? input.lean() : -1;
        for (int i = 0; i <= TouchLayout.STICK; i++) art.lit(i, editing ? i == selected : i == TouchLayout.AIM && aim);
        for (int k = 0; k < 4; k++) art.lit(SLOT + k, lean == k);
        art.frame(now);
        easing = false;
        stickIn = ease(stickIn, stick, dt, stick ? 30 : 11);
        zoomIn = ease(zoomIn, aim, dt, 16);
        slotsIn = ease(slotsIn, slots, dt, slots ? 24 : 12);
        lookIn = ease(lookIn, look, dt, look ? 46 : 30);   // in over about 100 ms, out over about 150
        if (switchIn < 1) { switchIn = editing ? 1 : Math.min(1, switchIn + dt / SWITCH_S); if (switchIn < 1) easing = true; }
        boolean fading = switchIn < 1;

        float a = editing ? config.opacity / 100f : TouchInput.alpha(config.opacity / 100f, input.fade());
        // A cutscene: gone altogether when left alone (no faint idle level, no floor), back in full on a touch.
        if (!editing && input.cutscene())
            a = config.opacity / 100f * Math.max(0f, (input.fade() - TouchInput.FADED) / (1 - TouchInput.FADED));
        art.drops(c, a);
        // In a menu (it lay over the menu's rows) and in a cutscene the stick's resting place is not drawn: the
        // stick is there only under a thumb.
        boolean cut = layout.state != TouchPolicy.FULL, wasCut = fading && from.state != TouchPolicy.FULL;
        float rest = cut ? (fading && !wasCut ? 1 - switchIn : 0) : wasCut ? switchIn : 1;

        // The stick: at rest only the faint ring where the thumb goes; under a thumb, the ring and its cog.
        int s = TouchLayout.STICK;
        float ring = layout.radius[s], knob = ring * TouchLayout.KNOB;
        if (stick) { lastOriginX = input.originX; lastOriginY = input.originY; lastKnobX = input.knobX; lastKnobY = input.knobY; }
        if (editing) {
            art.ring(c, layout.cx[s], layout.cy[s], ring, a);
            art.button(c, s, layout.cx[s], layout.cy[s], knob, SEED[s], TouchArt.STICK, (char) 0, a);
        } else {
            if (stickIn < 1 && rest > 0) art.ring(c, layout.cx[s], layout.cy[s], ring, a * .55f * (1 - stickIn) * rest);
            // and its cog, fainter, so the place to put a thumb can be seen before the first touch
            if (stickIn < 1 && rest > 0) art.button(c, s, layout.cx[s], layout.cy[s], knob, SEED[s], TouchArt.STICK, (char) 0, a * .5f * (1 - stickIn) * rest);
            if (stickIn > 0) {
                // let go, the cog slides home to the middle of its ring as both go
                float kx = lastOriginX + (lastKnobX - lastOriginX) * (stick ? 1 : stickIn);
                float ky = lastOriginY + (lastKnobY - lastOriginY) * (stick ? 1 : stickIn);
                art.ring(c, lastOriginX, lastOriginY, ring, a * stickIn);
                art.button(c, s, kx, ky, knob, SEED[s], TouchArt.STICK, (char) 0, a * stickIn);
            }
        }

        // While a menu's hint is up, its tags and its column of cogs are never under half strength, whatever the
        // idle fade: there has to be something to see to touch. (The hint itself is always at full strength.)
        float ha = !editing && layout.state == TouchPolicy.MENU ? HINT.alpha(now) : 0;
        hintFloor = config.opacity / 100f * .5f * ha;
        // The set that is going, under the one that is coming; then the look stick over both.
        if (fading) set(c, from, layout, a, 1 - switchIn, false, aim);
        set(c, layout, fading ? from : null, a, fading ? switchIn : 1, true, aim);

        // The look stick: a ring where the thumb landed and its plain cog under the thumb, smaller and fainter
        // than the left stick. It shows what TouchInput has already worked out and gives nothing back to it.
        if (look) { lastLookX = input.lookOriginX; lastLookY = input.lookOriginY; lastLookKnobX = input.lookKnobX; lastLookKnobY = input.lookKnobY; }
        if (lookIn > 0) {
            // the cog is at the ring's edge exactly when the push is full, however long the real travel is
            float lr = lookRing(), k = lr / input.lookRadius() * (look ? 1 : lookIn);
            art.ring(c, lastLookX, lastLookY, lr, a * LOOK_RING_ALPHA * lookIn);
            art.button(c, LOOK_KNOB, lastLookX + (lastLookKnobX - lastLookX) * k, lastLookY + (lastLookKnobY - lastLookY) * k,
                    lr * TouchLayout.KNOB, LOOK_SEED, TouchArt.STICK, (char) 0, a * LOOK_KNOB_ALPHA * lookIn);
        }
        if (!editing && layout.state == TouchPolicy.MENU) {
            // each step of a swipe leaves a small arrow beside the finger, going on its way as it fades
            for (int k = 0; k < TouchInput.TRAILS; k++) {
                long at = input.trailAt[k];
                if (at == 0 || now < at || now - at >= TouchInput.TRAIL_MS) continue;
                float t = (now - at) / (float) TouchInput.TRAIL_MS, out = TRAIL_OUT_DP * density * (1 + .5f * t);
                int dir = input.trailDir[k];
                art.chevron(c, input.trailX[k] + SLOT_X[dir] * out, input.trailY[k] + SLOT_Y[dir] * out, TRAIL_DP * density, dir, a * .7f * (1 - t));
                easing = true;
            }
            // the hint: one small line at the very bottom, under the games' own last line (Gears 2's title has
            // its copyright there), on a soft dark pill so it reads over any picture
            if (ha > 0) {
                float size = HINT_DP * density, hw = hintWide / 2 + size, hh = size * .8f;
                float x = layout.left + layout.width / 2, y = layout.captionY(hh);
                paint.setStyle(Paint.Style.FILL); paint.setColor(TouchArt.WELL); paint.setAlpha(Math.round(170 * ha));
                c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, hh, hh, paint);
                text.setTextSize(size); text.setColor(TouchArt.BONE); text.setAlpha(Math.round(235 * ha));
                c.drawText(menuHint, x, y + size * .35f, text);
                if (HINT.moving(now)) easing = true;
            }
        }
        if (!editing && gameState == TouchPolicy.CUTSCENE) {
            // the cutscene pill, at the top (a cutscene has its words at the bottom): how to get the controls, or,
            // with them open, where to tap to put them away. As a cutscene begins it shows for a moment by itself;
            // after that it comes and goes with the layer.
            float full = config.opacity > 0 ? Math.min(1, a / (config.opacity / 100f)) : 0;
            float begin = Math.max(0, Math.min(1, (CUT_HINT_MS - (now - cutShownAt)) / 400f));
            float pa = cutsceneOpen ? Math.max(.45f, full) : Math.max(begin, full);
            if (pa > 0) {
                String say = cutsceneOpen ? cutHide : cutHint;
                float size = CUT_DP * density, hw = (cutsceneOpen ? cutHideWide : cutHintWide) / 2 + size, hh = size * .8f;
                float x = layout.left + layout.width / 2, y = cutPillY();
                paint.setStyle(Paint.Style.FILL); paint.setColor(TouchArt.WELL); paint.setAlpha(Math.round(170 * pa));
                c.drawRoundRect(x - hw, y - hh, x + hw, y + hh, hh, hh, paint);
                text.setTextSize(size); text.setColor(TouchArt.BONE); text.setAlpha(Math.round(235 * pa));
                c.drawText(say, x, y + size * .35f, text);
                if (begin > 0 && begin < 1) easing = true;
            }
        }
        if (editing) editor(c);
        if (easing || art.animating()) schedule();
    }
    /**
     * One set's cogs and tags. part: how much of it is there while two sets cross (1 when it is alone); other:
     * the set it crosses with, or null. A tag that is the same in both is drawn once, by the set coming in, at
     * full strength, so the top edge does not blink when the set changes.
     */
    private void set(Canvas c, TouchLayout l, TouchLayout other, float a, float part, boolean coming, boolean aim) {
        boolean full = l.state == TouchPolicy.FULL;
        // The weapon slots open round Weapons, under the cogs that are always there.
        if (full && slotsIn > 0) {
            int w = TouchLayout.WEAPONS;
            float r = l.radius[w], far = r * (SLOT_OUT - .6f + .6f * slotsIn), small = r * SLOT_SIZE, room = r * SLOT_OUT + small;
            // near an edge of the glass the four open a little way in from Weapons, so none of them is cut off
            float fx = TouchLayout.bound(l.cx[w], l.fullLeft + room, l.fullRight - room);
            float fy = TouchLayout.bound(l.cy[w], l.fullTop + room, l.fullBottom - room);
            boolean judgment = "gowj".equals(game);
            for (int k = 0; k < 4; k++) {
                int slot = judgment ? JUDGMENT_SLOT[k] : SLOT_ICON[k];
                if (slot < 0) continue;   // nothing on that arm of the cross in this game
                art.button(c, SLOT + k, fx + SLOT_X[k] * far, fy + SLOT_Y[k] * far, small, SLOT_SEED[k],
                        slot, !judgment && input.lastWeapon() == k ? MARK : (char) 0, a * part * slotsIn);
            }
        }
        for (int i = 0; i < TouchLayout.STICK; i++) {
            if (!l.shown(i)) continue;
            float show = a * part;
            int icon = ICON[i], seed = SEED[i], f = full ? -1 : TouchLayout.face(i);
            if ("gowj".equals(game)) {
                if (i == TouchLayout.EYE) icon = TouchArt.RIFLE;             // Y: switch weapon (the cross picture read as a d-pad)
                else if (i == TouchLayout.TACCOM) icon = TouchArt.GRENADE;   // left bumper: grenade
                else if (i == TouchLayout.WEAPONS) icon = TouchArt.EYE;      // the cross: point of interest, Tac-Com
            }
            char pip = PIP[i];
            if (f >= 0) { icon = FACE_ICON[f]; pip = 0; seed = l.state == TouchPolicy.MENU ? FACE_SEED[f] : CUT_SEED; }
            if (f >= 0 && l == layout && l.state == TouchPolicy.MENU) show = Math.max(show, hintFloor * part);
            else switch (i) {
                case TouchLayout.FIRE: icon = aim ? TouchArt.FIRE_AIMED : TouchArt.FIRE_HIP; break;
                case TouchLayout.AIM: icon = aim ? TouchArt.AIM_ON : TouchArt.AIM_OFF; break;
                case TouchLayout.COVER:
                    if (!editing) { int doing = input.cover(); icon = doing == TouchInput.RUN ? TouchArt.RUN : doing == TouchInput.ROLL ? TouchArt.ROLL : TouchArt.COVER; }
                    break;
                case TouchLayout.ZOOM: if (!editing) show *= zoomIn; break;   // there only while Aim is on
                default: break;
            }
            art.button(c, artId(l, i), l.cx[i], l.cy[i], l.radius[i], seed, icon, pip, show);
        }

        for (int i = TouchLayout.PANEL; i <= TouchLayout.RT; i++) {
            if (!l.shown(i)) continue;
            boolean both = other != null && other.shown(i) && other.cx[i] == l.cx[i] && other.cy[i] == l.cy[i] && other.radius[i] == l.radius[i];
            if (both && !coming) continue;
            float h = l.radius[i] * 2, w = l.halfWidth(i) * 2;
            float show = both ? a : a * part;
            if (i <= TouchLayout.SCORES && l == layout && l.state == TouchPolicy.MENU) show = Math.max(show, hintFloor * (both ? 1 : part));
            art.tag(c, l.cx[i] - w / 2, l.cy[i] - h / 2, w, h, ICON[i], show);
        }
    }
    /** The layout editor's own marks: what is picked, and the bar with smaller, larger, Reset and Done. */
    private void editor(Canvas c) {
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(density * 1.5f); paint.setColor(0xB0F3E9D8);
        float sx = layout.cx[selected], sy = layout.cy[selected], sr = layout.radius[selected] * 1.14f, sw = layout.halfWidth(selected) * 1.14f;
        if (TouchLayout.tag(selected)) c.drawRect(sx - sw, sy - sr, sx + sw, sy + sr, paint);
        else c.drawCircle(sx, sy, sr, paint);
        c.drawLine(layout.divider, layout.top + layout.height * TouchLayout.STICK_TOP, layout.divider, layout.top + layout.height, paint);
        float y = layout.barY;
        paint.setStyle(Paint.Style.FILL); paint.setColor(0xF0100E0E);
        c.drawRect(layout.left + layout.width * .28f, y - layout.unit, layout.left + layout.width * .72f, y + layout.unit, paint);
        text.setColor(0xFFF3E9D8); text.setTextSize(layout.unit * .6f);
        for (int i = 0; i < TouchLayout.BAR_ITEMS; i++) c.drawText(i == 0 ? "-" : i == 1 ? "+" : i == 2 ? (resetAsked != 0 ? resetAsk : reset) : done,
                layout.barX(i), y + layout.unit * .2f, text);
        text.setTextSize(Math.min(layout.unit * .55f, layout.width / Math.max(1, text.measureText(editHelp)) * text.getTextSize() * .9f));
        c.drawText(editHelp, layout.left + layout.width / 2, y - layout.unit * 1.5f, text);
    }
}
