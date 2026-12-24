// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.InputDevice;

/**
 * What the launcher sounds and feels like under a controller: every kind of action has its own sound, and the
 * cursor and the buttons rumble. Touch is silent except for the things that are events in themselves (a dialog, a
 * switch, starting a game).
 *
 * Two sets of sounds. Our own builds carry a licensed set as private assets (assets/ui_&lt;event&gt;.ogg; the files are
 * not in the source: see private/frontend-assets/ui_SOURCE.txt). A build without them falls back to the five
 * CC0 sounds in assets/ui/ (Kenney's Interface Sounds), and events with no sound in either set are simply silent.
 * Each kind can be switched off in Settings.
 *
 * The rumble goes to the controller the press came from when it has a motor of its own, otherwise to the device.
 */
final class UiFeedback {
    /** The events, in the order of their file names. The number is how loud each plays (0..1). */
    private static final String[] NAMES = {"move", "select", "back", "tab", "dialog", "dismiss", "open", "close",
            "on", "off", "play", "danger", "error", "unlock", "done", "dial", "tear"};
    // tear: the upper screen ripping in two on a section change (owner's pick, 2026-12-06: the bandage rip, turned
    // down). Kept below the other menu sounds; the file itself is also 3 dB under the original.
    private static final float[] LEVEL = {0.13f, 0.50f, 0.50f, 0.45f, 0.45f, 0.40f, 0.50f, 0.45f,
            0.45f, 0.40f, 0.70f, 0.60f, 0.45f, 0.80f, 0.60f, 0.25f, 0.30f};
    private static final int MOVE = 0, SELECT = 1, BACK = 2, TAB = 3, DIALOG = 4, DISMISS = 5, OPEN = 6, CLOSE = 7,
            ON = 8, OFF = 9, PLAY = 10, DANGER = 11, ERROR = 12, UNLOCK = 13, DONE = 14, DIAL = 15, TEAR = 16;

    private static SoundPool pool;
    private static final int[] ids = new int[NAMES.length];
    private static final java.util.HashSet<Integer> ready = new java.util.HashSet<>();
    private static int pending; private static float pendingVol;
    private static long lastMove, lastAction, lastEvent, selectAt;
    private static int selectStream;

    private UiFeedback() {}

    static void init(Context c) {
        if (pool != null) return;
        Context app = c.getApplicationContext();
        pool = new SoundPool.Builder().setMaxStreams(5).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        // A sound asked for before it has loaded (the overlay's opening, in a fresh process) plays the moment it has.
        pool.setOnLoadCompleteListener((p, id, status) -> {
            if (status != 0) fallBack(app, id);
            else {
                ready.add(id);
                if (id == pending) { pending = 0; start(id, pendingVol); }
            }
            loadNext(app);
        });
        loadNext(app);
    }

    // One sound decoding at a time. All seventeen at once, beside the opening's videos and the menu music, took
    // Android's media decoder service down on an Odin 3, and the launcher with it (0.6.3 and 0.6.9, 2026-12-16/18).
    private static int next;

    private static void loadNext(Context app) {
        while (next < NAMES.length) {
            int i = next++;
            ids[i] = load(app, "ui_" + NAMES[i] + ".ogg");
            if (ids[i] == 0) ids[i] = load(app, "ui/" + NAMES[i] + ".ogg");
            if (ids[i] != 0) return;   // the next one starts when this one has finished
        }
    }

    /** A licensed sound that will not load (a bad file in a build): that event uses the public set's sound instead. */
    private static void fallBack(Context app, int failed) {
        for (int i = 0; i < NAMES.length; i++)
            if (ids[i] == failed) { ids[i] = load(app, "ui/" + NAMES[i] + ".ogg"); android.util.Log.w("EmergenceNative", "ui sound " + NAMES[i] + " did not load; using the fallback"); }
    }

    private static int load(Context app, String asset) {
        try (AssetFileDescriptor fd = app.getAssets().openFd(asset)) { return pool.load(fd, 1); }
        catch (java.io.IOException | RuntimeException e) { return 0; }
    }

    private static boolean sounds(Context c) { return Prefs.get(c).getBoolean(Prefs.UI_SOUNDS, true); }
    private static boolean rumble(Context c) { return Prefs.get(c).getBoolean(Prefs.UI_RUMBLE, true); }

    /** The cursor moved by a controller press. At most one tick per 45 ms (a held stick races through a list). */
    static void moved(Context c, int deviceId) {
        long now = SystemClock.uptimeMillis();
        if (now - lastMove < 45 || now - lastAction < 220) return;   // a screen change after select/back moves the cursor too
        lastMove = now;
        if (sounds(c)) play(MOVE);
        if (rumble(c)) buzz(c, deviceId, 28, 255);
    }

    /** A pressed: something was chosen. What it does may follow at once with its own sound, which then takes over. */
    static void selected(Context c, int deviceId) {
        lastAction = selectAt = SystemClock.uptimeMillis();
        selectStream = sounds(c) ? play(SELECT) : 0;
        if (rumble(c)) buzz(c, deviceId, 45, 255);
    }

    /** B pressed and something went back. */
    static void wentBack(Context c, int deviceId) {
        long now = SystemClock.uptimeMillis();
        if (sounds(c) && now - lastEvent >= 150) play(BACK);   // a dialog that closed on this press has sounded already
        lastAction = now;
        if (rumble(c)) buzz(c, deviceId, 36, 255);
    }

    /** One of the named events below. If the press that caused it has just sounded, that sound gives way. */
    private static void event(Context c, int which) {
        init(c);
        long now = SystemClock.uptimeMillis();
        // Two events from one press (a choice that also closes its dialog): the first one is the sound.
        if (now - lastEvent < 150) { lastAction = now; return; }
        lastAction = lastEvent = now;
        if (!sounds(c)) return;
        if (selectStream != 0 && now - selectAt < 400) { try { pool.stop(selectStream); } catch (RuntimeException ignored) {} }
        selectStream = 0;
        play(which);
    }

    /** The in-game overlay swings in / away. */
    static void opened(Context c) { event(c, OPEN); if (rumble(c)) buzz(c, -1, 30, 200); }
    static void closed(Context c) { event(c, CLOSE); }
    /** Another section (LB, RB, or the bar under the cards). */
    static void tabbed(Context c) { event(c, TAB); }
    /** Another section on two screens: the upper screen tears in half. A build without the sound uses the tab's. */
    static void tore(Context c) { init(c); event(c, ids[TEAR] != 0 ? TEAR : TAB); }
    /** A dialog comes up / goes away. */
    static void dialog(Context c) { event(c, DIALOG); }
    static void dismissed(Context c) { event(c, DISMISS); }
    /** A switch in Settings. */
    static void switched(Context c, boolean on) { event(c, on ? ON : OFF); }
    /** Play now: a game is starting. */
    static void starting(Context c) { event(c, PLAY); if (rumble(c)) buzz(c, -1, 90, 255); }
    /** A choice that cannot be undone was made (close the game, end the session, clear a cache). */
    static void danger(Context c) { event(c, DANGER); }
    /** Something could not be done. */
    static void error(Context c) { event(c, ERROR); }
    /** An update or an install finished. */
    static void done(Context c) { event(c, DONE); }
    /** One step of a dial. */
    static void dialed(Context c) { long now = SystemClock.uptimeMillis(); if (now - lastMove < 60) return; lastMove = now; if (sounds(c)) play(DIAL); }
    /** An achievement. False when this build has no sound for it (the card then makes its own). */
    static boolean unlocked(Context c) {
        init(c);
        if (ids[UNLOCK] == 0) return false;
        if (sounds(c)) play(UNLOCK);
        return true;
    }

    /** A setting was switched on: one select, so the player hears and feels what they turned on. */
    static void preview(Context c) { selected(c, -1); }

    /**
     * All interface sounds together, on top of each one's own level: 55% (owner, 2026-12-04: "lower all menu sounds to
     * like 60% ... maybe even 50%", they should be background touches, not in your face).
     */
    private static final float MASTER = 0.55f;

    private static int play(int which) { return start(ids[which], LEVEL[which] * MASTER); }

    private static int start(int id, float vol) {
        if (pool == null || id == 0) return 0;
        if (!ready.contains(id)) { pending = id; pendingVol = vol; return 0; }
        try { return pool.play(id, vol, vol, 1, 0, 1f); } catch (RuntimeException e) { return 0; }
    }

    /**
     * Menu rumble length, on top of each press's own (owner, 2026-12-04: "2x the menu rumble"; 2026-12-05: "reduce
     * rumble ... like half back from that last 2x upgrade", so 1.5x).
     */
    private static final float RUMBLE_X = 1.5f;

    private static void buzz(Context c, int deviceId, int ms, int amplitude) {
        ms = Math.round(ms * RUMBLE_X);   // amplitude is at the top already, so the extra comes as length
        try {
            Vibrator v = null;
            InputDevice d = deviceId >= 0 ? InputDevice.getDevice(deviceId) : null;
            if (d != null && !d.isVirtual() && d.isExternal()) {
                Vibrator pad = d.getVibratorManager().getDefaultVibrator();
                if (pad.hasVibrator()) v = pad;
            }
            if (v == null) v = c.getSystemService(Vibrator.class);
            if (v == null || !v.hasVibrator()) return;
            v.vibrate(VibrationEffect.createOneShot(ms, v.hasAmplitudeControl() ? amplitude : VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (RuntimeException ignored) {}
    }
}
