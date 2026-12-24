// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Random;

/**
 * What the upper screen of a dual-screen handheld shows while the lower one is on a section other than the library
 * (owner, 2026-12-05: "we should have something happen on the top screen as we navigate through the bottom screens
 * ... I want whatever we do up there to look insanely good"; one scene per section).
 *
 * Section 1, Achievements: the tag wall. Rows of cog tags hang on chains and sway; one is lit for every achievement
 * the player has earned, in its game's colour. In front, the newest unlock is set into a large medal that turns
 * slowly on its chain under a moving light, and the service record counts up beside it. Embers rise through it all.
 *
 * Everything is drawn here (no pictures of ours or anyone's, except the player's own achievement picture from their
 * own game). It draws at the launcher's animation rate, stands still with reduced motion, and stops when hidden.
 */
final class TopScene extends View {
    private static final int ROWS = 5, COLS = 17, EMBERS = 46, TEETH = 14, SEGMENTS = 22;
    /** Lit tags hang in the left part of the wall, where the record does not cover them. */
    private static final int LIT_COLS = 11;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cog = new Path(), seg = new Path(), clip = new Path();
    private final Camera camera = new Camera();
    private final Matrix m = new Matrix();
    private final Random random = new Random(77);
    private final java.util.HashMap<Integer, RadialGradient> halos = new java.util.HashMap<>();

    /** Preview aid (software drawing on an emulator, where animated view properties do not repaint): no fades. */
    static boolean snap;

    private int section;          // the lower screen's section this scene is for; 0 = none (the stage shows)
    private long shownAt;         // uptime when the current scene came up: drives the arrival
    private boolean loaded;

    // The wall: for each slot the tint it is lit in (0 = unlit), and its own sway.
    private final int[] lit = new int[ROWS * COLS];
    private final float[] phase = new float[ROWS * COLS], drop = new float[ROWS * COLS];
    private final float[] ex = new float[EMBERS], ey = new float[EMBERS], es = new float[EMBERS], ep = new float[EMBERS];

    // The record.
    private static final class Row { String name; int tint, unlocked, total; boolean played; }
    private final ArrayList<Row> rows = new ArrayList<>();
    private int unlocked, total, score;
    private String heroName = "", heroLine = "", heroScore = "";
    private int heroTint = Ui.BLOOD;
    private Bitmap heroPicture;
    private BitmapShader heroShader;

    private final MainActivity a;

    // Section 2, Storage: the stores. One supply crate per game on a shelf under a swinging lamp; beside them how
    // much room the device has left and what each game holds.
    private static final class Crate { String mark, name, size; int tint, lamp; boolean present; long bytes; }
    private final ArrayList<Crate> crates = new ArrayList<>();
    private String freeText = "", totalText = "";
    private float usedShare;
    private long largest = 1;

    // Section 3, Settings: the mechanism. The omen's cog drives a train of gears; beside it, how this device is set.
    private static final int[] GEAR_TEETH = {30, 14, 20, 10, 38};
    private static final int[] GEAR_PARENT = {-1, 0, 0, 1, 0};
    private static final float[] GEAR_AT = {0f, -38f, 152f, -84f, 78f};   // degrees from the parent's centre
    private final Path[] gears = new Path[GEAR_TEETH.length];
    private final Path turned = new Path();
    private final float[] gx = new float[GEAR_TEETH.length], gy = new float[GEAR_TEETH.length], gr = new float[GEAR_TEETH.length], gphi = new float[GEAR_TEETH.length];
    private final String[][] setup = new String[5][3];   // label, value, note
    private String setupFoot = "";
    private long setupAt;

    TopScene(MainActivity activity) {
        super(activity);
        a = activity;
        for (int g = 0; g < gears.length; g++) {
            // Radius 1 at the tooth tips, a tooth centred on angle 0; the same tooth size on every gear.
            int n = GEAR_TEETH[g];
            float inner = 1f - 2.3f / n;
            Path path = new Path();
            for (int i = 0; i < n * 4; i++) {
                double ang = Math.PI * 2 * i / (n * 4) - Math.PI / (n * 4);
                float r = (i % 4 < 2) ? 1f : inner;
                float x = (float) Math.cos(ang) * r, y = (float) Math.sin(ang) * r;
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
            gears[g] = path;
        }
        setAlpha(0f);
        setVisibility(GONE);
        for (int i = 0; i < lit.length; i++) { phase[i] = random.nextFloat() * 6.283f; drop[i] = 0.35f + random.nextFloat() * 0.65f; }
        for (int i = 0; i < EMBERS; i++) { ex[i] = random.nextFloat(); ey[i] = random.nextFloat(); es[i] = 0.4f + random.nextFloat() * 0.9f; ep[i] = random.nextFloat() * 6.283f; }
        // One cog outline, radius 1: teeth as flat-topped steps round a disc.
        for (int i = 0; i < TEETH * 4; i++) {
            double a = Math.PI * 2 * i / (TEETH * 4) - Math.PI / 2 - Math.PI / (TEETH * 4);
            float r = (i % 4 < 2) ? 1f : 0.86f;
            float x = (float) Math.cos(a) * r, y = (float) Math.sin(a) * r;
            if (i == 0) cog.moveTo(x, y); else cog.lineTo(x, y);
        }
        cog.close();
    }

    /** True when showing this section will play the tear (a different scene, with motion on). */
    /** The scene for a section of the bar: collectibles hang on the achievements' wall. */
    private static int sceneOf(int tab) {
        return tab == MainActivity.TAB_ACHIEVEMENTS || tab == MainActivity.TAB_COLLECTIBLES ? 1
                : tab == MainActivity.TAB_STORAGE ? 2 : tab == MainActivity.TAB_SETTINGS ? 3 : 0;
    }

    boolean willTear(int tab) {
        int want = sceneOf(tab);
        return want != section && !(snap && probe < 0) && !Ui.still();
    }

    /** The lower screen is now on this section (0 library, 1 achievements, 2 storage, 3 settings). */
    void show(int tab) {
        int want = sceneOf(tab);
        boolean wasTags = tags;
        tags = tab == MainActivity.TAB_COLLECTIBLES;
        if (!tags) { docBody = null; docLayout = null; }
        if (want == section) { if (want != 0) fill(want); if (tags != wasTags) { heroAt = SystemClock.uptimeMillis(); invalidate(); } return; }
        long now = SystemClock.uptimeMillis();
        int was = section;
        if (probe >= 0 && presetFrom != 0) { was = presetFrom; shownAt = now - 10000; fill(was); }
        section = want;
        if (want != 0) fill(want);
        setAlpha(1f);
        if ((snap && probe < 0) || Ui.still()) {   // no motion: the scene is simply there, or gone
            cutAt = 0; from = 0;
            setVisibility(want == 0 ? GONE : VISIBLE);
            shownAt = now - 10000;
            invalidate();
            return;
        }
        // The cut: a saw line rips across whatever is showing, its two halves part, and the next scene (or the stage
        // beneath this view) is behind them. The new scene's own arrival starts as the halves begin to move.
        from = was; fromShownAt = shownAt;
        cutDir = want == 0 ? -1 : was == 0 || want > was ? 1 : -1;
        cutAt = now;
        shownAt = now + Math.round(CUT * 1000);
        cutPending = probe < 0;   // its clock starts on the first frame drawn, not before the page below is built
        edgeW = 0;   // a new tear each time
        setVisibility(VISIBLE);
        invalidate();
    }

    /** Preview aid: as if this section had been showing for a while. */
    void preset(int s) {
        if (s < 1 || s > 3) return;
        presetFrom = s;
    }
    private int presetFrom;

    /** Preview aid: at 0 or more, the cut stands still at this many seconds in, to be looked at. */
    static float probe = -1f;

    private static final float CUT = 0.10f, PART = 0.36f;
    /**
     * How much faster than written each scene's arrival plays (owner, 2026-12-06: the Storage dials "come in slow";
     * "BUTTERY smooth, like almost oddly fast and responsive"). The timings below read as authored; at 2x the last
     * bar is full a little over a second after the press, the crates land in about half a second.
     */
    private static final float PACE = 2.0f;
    /** Scene seconds (already paced) after which nothing is arriving any more, only the ambient motion. */
    private static final float ARRIVED = 2.4f;
    private static final int EDGE = 41, SPARKS = 64;
    private long cutAt, fromShownAt;   // uptime when the cut started (0 = none); when the scene being cut came up
    private boolean cutPending;
    private int from, cutDir = 1, cutCount;      // the section being cut away (0 = the stage); which way the saw runs
    private float edgeW;
    private final float[] edgeX = new float[EDGE], edgeY = new float[EDGE];
    private final float[] spAt = new float[SPARKS], spX = new float[SPARKS], spVx = new float[SPARKS], spVy = new float[SPARKS], spLife = new float[SPARKS], spSize = new float[SPARKS];
    private final Path rip = new Path(), upper = new Path(), lower = new Path(), gap = new Path();

    /** The tear for this cut, in its own frame: along x through the middle of the screen, ragged in y. */
    private void tear(float w, float h, float u) {
        edgeW = w;
        Random r = new Random(4099 + 31L * cutCount++);
        float reach = (float) Math.hypot(w, h) * 0.54f, far = reach * 2.2f;
        rip.rewind(); upper.rewind(); lower.rewind();
        for (int i = 0; i < EDGE; i++) {
            edgeX[i] = -reach + 2 * reach * i / (EDGE - 1f);
            edgeY[i] = (r.nextFloat() - 0.5f) * (i % 2 == 0 ? 34 : 14) * u;
            if (i == 0) { rip.moveTo(edgeX[i], edgeY[i]); upper.moveTo(edgeX[i], edgeY[i]); lower.moveTo(edgeX[i], edgeY[i]); }
            else { rip.lineTo(edgeX[i], edgeY[i]); upper.lineTo(edgeX[i], edgeY[i]); lower.lineTo(edgeX[i], edgeY[i]); }
        }
        upper.lineTo(reach, -far); upper.lineTo(-reach, -far); upper.close();
        lower.lineTo(reach, far); lower.lineTo(-reach, far); lower.close();
        for (int i = 0; i < SPARKS; i++) {
            float f = r.nextFloat();
            spX[i] = -reach + 2 * reach * f;
            spAt[i] = CUT * (cutDir > 0 ? f : 1f - f);
            spVx[i] = (-cutDir * (120 + 520 * r.nextFloat()) + (r.nextFloat() - 0.5f) * 260) * u;
            spVy[i] = (r.nextBoolean() ? 1 : -1) * (180 + 900 * r.nextFloat() * r.nextFloat()) * u;
            spLife[i] = 0.22f + 0.3f * r.nextFloat();
            spSize[i] = (1.8f + 2.6f * r.nextFloat()) * u;
        }
    }

    /** One frame of the cut, tp seconds in. */
    private void cut(Canvas c, float w, float h, float u, float t, long now, float tp) {
        if (edgeW != w) tear(w, h, u);
        final float cx = w / 2f, cy = h / 2f, tilt = -8f * cutDir;
        final float reach = edgeX[EDGE - 1];
        final float oldSince = since(fromShownAt, now);
        if (tp < CUT) {
            // The saw runs: what is showing judders under it.
            if (from != 0) {
                c.save();
                c.translate((float) Math.sin(tp * 190f) * 4 * u, (float) Math.cos(tp * 247f) * 3 * u);
                scene(c, from, w, h, u, t, oldSince, now);
                c.restore();
            }
            float q = tp / CUT, head = cutDir > 0 ? -reach + 2 * reach * q : reach - 2 * reach * q;
            c.save();
            c.translate(cx, cy); c.rotate(tilt);
            c.save();
            if (cutDir > 0) c.clipRect(-reach, -200 * u, head, 200 * u); else c.clipRect(head, -200 * u, reach, 200 * u);
            hot(c, u, 0f);
            c.restore();
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF000000); p.setShader(new RadialGradient(head, 0, 230 * u, new int[]{0xFFFFF4DC, 0x99FF9A4A, 0x00FF5A2A}, new float[]{0f, 0.25f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(head, 0, 230 * u, p);
            p.setShader(null);
            sparks(c, u, tp);
            c.restore();
            return;
        }
        final float g = ease((tp - CUT) / PART);                          // snaps apart, then settles out of sight
        final float off = g * (h * 0.5f + w * 0.08f) * 1.08f, slide = g * 120 * u * cutDir;
        final float newSince = since(shownAt, now);
        if (from == 0) {
            // Over the stage (not ours to move): the wound opens on the new scene.
            gap.rewind();
            for (int i = 0; i < EDGE; i++) { if (i == 0) gap.moveTo(edgeX[i], edgeY[i] - off); else gap.lineTo(edgeX[i], edgeY[i] - off); }
            for (int i = EDGE - 1; i >= 0; i--) gap.lineTo(edgeX[i], edgeY[i] + off);
            gap.close();
            c.save();
            c.translate(cx, cy); c.rotate(tilt);
            c.clipPath(gap);
            c.rotate(-tilt); c.translate(-cx, -cy);
            scene(c, section, w, h, u, t, newSince, now);
            c.restore();
        } else {
            if (section != 0) scene(c, section, w, h, u, t, newSince, now);
            for (int side = -1; side <= 1; side += 2) {
                c.save();
                c.translate(cx, cy); c.rotate(tilt);
                c.translate(-side * slide, side * off);
                // The shadow each half throws on what is behind it.
                p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(70 * u); p.setColor(alpha(0xFF000000, 0.28f * (1f - g)));
                c.drawPath(rip, p);
                p.setStyle(Paint.Style.FILL);
                c.clipPath(side < 0 ? upper : lower);
                c.translate(side * slide, -side * off);
                c.rotate(-tilt); c.translate(-cx, -cy);
                scene(c, from, w, h, u, t, oldSince, now);
                c.drawColor(alpha(0xFF000000, 0.6f * g));                 // it falls into the dark as it goes
                c.restore();
            }
        }
        c.save();
        c.translate(cx, cy); c.rotate(tilt);
        for (int side = -1; side <= 1; side += 2) {
            c.save();
            c.translate(from == 0 ? 0 : -side * slide, side * off);
            hot(c, u, g);
            c.restore();
        }
        sparks(c, u, tp);
        c.restore();
    }

    /** The torn edge, glowing: white-hot when fresh (cool 0), down through ember to a dull red (cool 1). */
    private void hot(Canvas c, float u, float cool) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        float live = 1f - 0.75f * cool;
        int glow = Ui.mix(0xFFFF8A3A, Ui.BLOOD, cool);
        p.setStrokeWidth(46 * u); p.setColor(alpha(glow, 0.10f * live)); c.drawPath(rip, p);
        p.setStrokeWidth(24 * u); p.setColor(alpha(glow, 0.20f * live)); c.drawPath(rip, p);
        p.setStrokeWidth(10 * u); p.setColor(alpha(glow, 0.65f * live)); c.drawPath(rip, p);
        p.setStrokeWidth(3.5f * u); p.setColor(alpha(Ui.mix(0xFFFFF6E0, 0xFFFF7A3A, Math.min(1f, cool * 1.6f)), live)); c.drawPath(rip, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    /** What the saw throws: short bright streaks off the line, falling. In the cut's own frame. */
    private void sparks(Canvas c, float u, float tp) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        final float fall = 1700 * u;
        for (int i = 0; i < SPARKS; i++) {
            float age = tp - spAt[i];
            if (age <= 0f || age >= spLife[i]) continue;
            float k = age / spLife[i], back = Math.max(0f, age - 0.03f);
            float x = spX[i] + spVx[i] * age, y = spVy[i] * age + 0.5f * fall * age * age;
            float x0 = spX[i] + spVx[i] * back, y0 = spVy[i] * back + 0.5f * fall * back * back;
            p.setStrokeWidth(spSize[i] * 2.6f); p.setColor(alpha(0xFFFF7A3A, 0.28f * (1f - k)));
            c.drawLine(x0, y0, x, y, p);
            p.setStrokeWidth(spSize[i]); p.setColor(alpha(Ui.mix(0xFFFFF4DC, 0xFFFF8A3A, k), 1f - k * k));
            c.drawLine(x0, y0, x, y, p);
        }
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    private static float since(long at, long now) { return Ui.still() ? 10f : (now - at) / 1000f * PACE; }

    private void fill(int which) {
        if (which == 1) { load(); if (tags) loadTags(); }
        else if (which == 2) stores();
        else settings();
    }

    /** What each game holds and how much room is left. Small reads; on the main thread like the Storage screen's. */
    private void stores() {
        crates.clear();
        largest = 1;
        try {
            for (Games.Game g : Games.ALL) {
                Games.Status st = a.games.status(g);
                Crate cr = new Crate();
                cr.mark = g.kind == Art.I ? "1" : g.kind == Art.II ? "2" : g.kind == Art.III ? "3" : "J";
                cr.name = g.title.replace(":", "");
                cr.tint = g.tint;
                cr.present = st.state != Games.State.COMING;
                cr.bytes = cr.present ? Math.max(0, st.gameBytes) + Math.max(0, st.saveBytes) + Math.max(0, st.cacheBytes) : 0;
                cr.size = cr.present ? Games.size(cr.bytes) : T.t("Not installed");
                cr.lamp = st.state == Games.State.READY || st.state == Games.State.RUNNING ? Ui.OK
                        : st.state == Games.State.COMING ? 0 : Ui.WARN;
                largest = Math.max(largest, cr.bytes);
                crates.add(cr);
            }
            android.os.StatFs fs = new android.os.StatFs(a.getFilesDir().getPath());
            long free = fs.getAvailableBytes(), all = Math.max(1, fs.getTotalBytes());
            freeText = Games.size(free);
            totalText = Games.size(all);
            usedShare = 1f - free / (float) all;
        } catch (RuntimeException ignored) {}
    }

    /** How this device is set, read again now and then while the scene is up (the switches are on the lower screen). */
    private void settings() {
        setupAt = SystemClock.uptimeMillis();
        try {
            android.content.SharedPreferences sp = Prefs.get(a);
            boolean auto = Graphics.AUTO.equals(Graphics.chosen(a));
            set(0, T.t("Graphics"), Graphics.name(Graphics.effective(a)), auto ? T.t("recommended") : "");
            boolean music = sp.getBoolean(Prefs.MENU_MUSIC, true);
            set(1, T.t("Menu music"), music ? String.valueOf(Prefs.musicVolume(a)) : T.t("Off"), music ? "%" : "");
            set(2, T.t("Interface sounds"), sp.getBoolean(Prefs.UI_SOUNDS, true) ? T.t("On") : T.t("Off"), "");
            set(3, T.t("Controller rumble"), sp.getBoolean(Prefs.UI_RUMBLE, true) ? T.t("On") : T.t("Off"), "");
            set(4, T.t("Language"), Games.languageName(T.chosen(a)), "");
            Device.Info d = Device.info(a);
            setupFoot = a.version() + (d.gpu.isEmpty() ? "" : "   ·   " + d.gpu) + (d.soc.isEmpty() ? "" : "   ·   " + d.soc);
            if (focusRows != null) {
                String[][] rows = focusRows.get();
                for (int i = 0; i < setup.length; i++) {
                    if (rows != null && i < rows.length) set(i, rows[i][0], rows[i][1], rows[i][2] == null ? "" : rows[i][2]);
                    else setup[i][0] = null;
                }
            }
        } catch (RuntimeException ignored) {}
    }

    private void set(int i, String label, String value, String note) { setup[i][0] = label; setup[i][1] = value; setup[i][2] = note; }

    // The Settings plate under the cursor on the lower screen: its name heads the panel, its own values fill it,
    // its mark stands on the cog's plate, and the train takes a step as the cursor lands.
    private String focusHead;
    private java.util.function.Supplier<String[][]> focusRows;
    private Path focusMark;
    private long kickAt;
    private float kickFrom;
    private static final float KICK = 0.34f, KICK_S = 0.45f;

    /** Follows a plate (head, its rows, its mark in a box of 100), or with nulls goes back to the whole setup. */
    void focus(String head, java.util.function.Supplier<String[][]> rows, Path mark) {
        boolean same = head == null ? focusHead == null : head.equals(focusHead);
        focusHead = head; focusRows = rows; focusMark = mark;
        if (section != 3) return;
        if (!same) {
            kickFrom += KICK * kick();
            kickAt = SystemClock.uptimeMillis();
        }
        settings();
        invalidate();
    }

    // Storage: the crate under the cursor on the lower screen (-1 = none), and how far each has lifted.
    private int hotCrate = -1;
    private final float[] lift = new float[8];
    private boolean lifting, wallMoving;

    /** The game whose crate the cursor is on (its place in Games.ALL), or -1. */
    void storeFocus(int game) {
        if (game == hotCrate) return;
        hotCrate = game;
        if (section == 2) invalidate();
    }

    // Achievements: the game under the cursor on the lower screen (its colour; 0 = none) brightens its own tags and
    // dims the rest, and inside a game the medal on the chain is the achievement under the cursor.
    private int hotTint;
    private float hot;
    private String heroCaption = "", defName = "", defLine = "", defScore = "";
    private int defTint = Ui.BLOOD;
    private Bitmap defPicture;
    private boolean heroOver;
    private long heroAt;

    // Collectibles: a scene of its own (owner, 2026-12-10: "something totally different from cog tag wall ... tie it
    // into the game"). In Gears of War a Crimson Omen sprayed on a wall means a COG tag is near, and the omen on the
    // screen fills with red as a Gear is hurt. Here both: the omen sprayed large on a concrete wall under a work
    // lamp, filling with red as far as the game under the cursor (or the one last played) is found, and round it
    // one mark for every tag and document in that game, in the game's order, lit where found. Under it, the next
    // one to look for. The record beside it counts all four games.
    private boolean tags;
    private final ArrayList<Row> tagRows = new ArrayList<>();
    private int tagFound, tagTotal, tagTint = Ui.BLOOD;
    private String tagName = "", tagLine = "";
    private final java.util.HashMap<String, String[]> tagNext = new java.util.HashMap<>();
    private final java.util.HashMap<String, Collectibles.Set> tagSets = new java.util.HashMap<>();
    private Collectibles.Set tagRing;
    private float omenFill;
    private final android.graphics.ColorMatrixColorFilter omenDry;
    { android.graphics.ColorMatrix m = new android.graphics.ColorMatrix(); m.setSaturation(0.7f);
      android.graphics.ColorMatrix d = new android.graphics.ColorMatrix(); d.setScale(0.50f, 0.34f, 0.34f, 1f); m.postConcat(d);
      omenDry = new android.graphics.ColorMatrixColorFilter(m); }
    private String tagDefault;

    /** Every game's collectibles: small lists from the app's own files, read here as the Collectibles page reads them. */
    private void loadTags() {
        tagRows.clear(); tagNext.clear(); tagSets.clear();
        tagFound = tagTotal = 0; tagDefault = null;
        String last = Prefs.get(a).getString(Prefs.LAST_GAME, "");
        try {
            for (Games.Game g : Games.ALL) {
                Collectibles.Set s = Collectibles.load(a, g);
                if (s == null || s.items.isEmpty()) continue;
                Row r = new Row();
                r.name = g.title.replace(":", ""); r.tint = g.tint; r.unlocked = s.found; r.total = s.items.size(); r.played = true;
                tagRows.add(r);
                tagSets.put(g.id, s);
                tagFound += s.found; tagTotal += s.items.size();
                CollectibleCard.Facts f = CollectibleCard.Facts.of(s);
                if (f.next != null) {
                    String where = f.next.area.isEmpty() ? f.next.name : f.next.area;
                    String line = (f.next.area.isEmpty() ? "" : f.next.name + "  ·  ") + r.name
                            + (f.next.chapterName.isEmpty() ? "" : "  ·  " + f.next.chapterName);
                    tagNext.put(g.id, new String[]{where, line});
                    if (tagDefault == null || g.id.equals(last)) tagDefault = g.id;
                } else tagNext.put(g.id, new String[]{T.t("All found"), r.name});
            }
        } catch (RuntimeException ignored) {}
        tagHero(tagHeroGame);
    }

    private Games.Game tagHeroGame;

    /** The game whose next collectible is stamped on the tag (null = the game last played). */
    void tagHero(Games.Game g) {
        if (docBody != null && g != tagHeroGame) document(null, null, null);   // another game: its page comes down
        boolean same = g == tagHeroGame;
        tagHeroGame = g;
        String id = g != null ? g.id : tagDefault;
        String[] n = id == null ? null : tagNext.get(id);
        Games.Game of = g != null ? g : id == null ? null : Games.byId(id);
        String was = tagName;
        tagRing = id == null ? null : tagSets.get(id);
        if (n == null) { tagName = tagTotal > 0 ? T.t("All found") : T.t("No collectibles yet"); tagLine = ""; tagTint = Ui.BLOOD; }
        else { tagName = n[0]; tagLine = n[1]; tagTint = of != null ? of.tint : Ui.BLOOD; }
        if (!same || !tagName.equals(was)) heroAt = SystemClock.uptimeMillis();
        if (section == 1 && tags) invalidate();
    }

    // A found collectible's own text, as a sheet of paper taped to the wall in front of the omen: read here, large,
    // while its row is open on the lower screen. The text is the game's, read from the player's files (CollectibleLore).
    private String docEyebrow, docTitle, docBody;
    private int docKind;
    private String docShape = "";
    private android.text.StaticLayout docLayout;
    private float docFor;
    private long docAt;

    /** Puts a page up (body null takes it down). */
    void document(String eyebrow, String title, String body) { document(eyebrow, title, body, CollectiblePage.TYPED); }

    /** kind: CollectiblePage.HAND, TYPED or TAG: how the thing itself looks. */
    void document(String eyebrow, String title, String body, int kind) { document(eyebrow, title, body, kind, ""); }

    /** shape: for an object or a plate, what it is (CollectiblePage.shape). */
    void document(String eyebrow, String title, String body, int kind, String shape) {
        docKind = kind;
        docShape = shape == null ? "" : shape;
        docEyebrow = eyebrow == null ? "" : eyebrow; docTitle = title == null ? "" : title; docBody = body;
        docLayout = null;
        docAt = SystemClock.uptimeMillis();
        heroAt = docAt;   // the omen and its ring run in again when the page comes down
        if (section == 1 && tags) invalidate();
    }

    private void page(Canvas c, float w, float h, float u) {
        float a = Ui.still() ? 1f : ease((SystemClock.uptimeMillis() - docAt) / 340f);
        if (a < 1f) wallMoving = true;
        if (docKind == CollectiblePage.TAG) { tagSheet(c, w, h, u, a); return; }
        if (docKind == CollectiblePage.PLATE) { plateSheet(c, w, h, u, a, docShape.equals("stone")); return; }
        if (docKind == CollectiblePage.OBJECT) { objectSheet(c, w, h, u, a); return; }
        final boolean blue = docKind == CollectiblePage.BLUEPRINT;   // a drawn plan: white line on blue
        boolean hand = docKind == CollectiblePage.HAND;
        android.graphics.Typeface face = CollectiblePage.face(docKind, false), strong = CollectiblePage.face(docKind, true);
        // The sheet is as tall as what is written on it needs, up to the screen.
        float pw = 1280 * u, fullH = 1010 * u, headH = (docTitle.isEmpty() ? 100 + 30 : 100 + 96) * u;
        float bodyW = pw - 2 * 104 * u, bodyRoom = fullH - headH - 34 * u - 84 * u;
        if (docLayout == null || docFor != bodyW) {
            for (float size = (hand ? 43 : 37) * u; ; size -= 2 * u) {
                android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
                tp.setTypeface(face);
                tp.setTextSize(size);
                tp.setColor(blue ? 0xFFEAF2FF : hand ? 0xFF0E1626 : 0xFF16100C);   // a pen's blue-black, ribbon ink, or a plan's white line
                // The hand's own strokes are hairlines (owner: "too hard to see"): thickened, as a soft pencil pressed hard.
                // The typewriter face is as thin (owner, 2026-12-11, of a typed medical file: "hard to read"): struck
                // harder too, as keys on a fresh ribbon.
                tp.setStyle(Paint.Style.FILL_AND_STROKE); tp.setStrokeWidth(size * (hand ? 0.035f : 0.04f)); tp.setStrokeJoin(Paint.Join.ROUND);
                docLayout = android.text.StaticLayout.Builder.obtain(docBody, 0, docBody.length(), tp, Math.max(1, (int) bodyW))
                        .setLineSpacing(0f, hand ? 0.98f : 1.22f).build();
                if (docLayout.getHeight() <= bodyRoom || size <= 26 * u) break;
            }
            docFor = bodyW;
        }
        float ph = Math.max(440 * u, Math.min(fullH, headH + 34 * u + docLayout.getHeight() + 110 * u));
        float cx = w * 0.5f, cy = h * 0.5f + (1f - a) * 46 * u;
        float l = cx - pw / 2f, t = cy - ph / 2f;
        Random rnd = new Random(docTitle.hashCode() * 31L + docBody.length());
        c.save();
        c.rotate(-1.3f + rnd.nextFloat() * 1.2f + (1f - a) * 2.2f, cx, cy);

        // The sheet's outline: carried in a pocket through a war. Edges nibbled, a corner torn off, a rip in one side.
        sheet.rewind();
        float jag = 7 * u, stepX = 44 * u;
        sheet.moveTo(l + rnd.nextFloat() * jag, t + rnd.nextFloat() * jag);
        for (float x = l + stepX; x < l + pw - stepX / 2; x += stepX * (0.6f + rnd.nextFloat() * 0.8f))
            sheet.lineTo(x, t + (rnd.nextFloat() - 0.4f) * jag);
        sheet.lineTo(l + pw - rnd.nextFloat() * jag, t + rnd.nextFloat() * jag);
        float torn = (150 + rnd.nextFloat() * 90) * u;   // the bottom right corner is gone
        for (float y = t + stepX; y < t + ph - torn; y += stepX * (0.6f + rnd.nextFloat() * 0.8f))
            sheet.lineTo(l + pw - rnd.nextFloat() * jag, y);
        for (int i = 0; i <= 6; i++) {
            float f = i / 6f;
            sheet.lineTo(l + pw - torn * f + (rnd.nextFloat() - 0.5f) * 26 * u, t + ph - torn * (1f - f) + (rnd.nextFloat() - 0.5f) * 26 * u);
        }
        for (float x = l + pw - torn - stepX; x > l + stepX / 2; x -= stepX * (0.6f + rnd.nextFloat() * 0.8f))
            sheet.lineTo(x, t + ph - (rnd.nextFloat() - 0.3f) * jag * 1.6f);
        sheet.lineTo(l + rnd.nextFloat() * jag, t + ph - rnd.nextFloat() * jag);
        float rip = t + ph * (0.52f + rnd.nextFloat() * 0.2f);
        for (float y = t + ph - stepX; y > t + stepX / 2; y -= stepX * (0.6f + rnd.nextFloat() * 0.8f)) {
            if (Math.abs(y - rip) < stepX * 0.7f) {   // the rip: a thin wedge into the page
                sheet.lineTo(l + 4 * u, rip + 12 * u); sheet.lineTo(l + (70 + rnd.nextFloat() * 50) * u, rip); sheet.lineTo(l + 3 * u, rip - 10 * u);
            } else sheet.lineTo(l + rnd.nextFloat() * jag, y);
        }
        sheet.close();

        // Its shadow on the concrete, then everything of the paper inside that outline.
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        c.save(); c.translate(16 * u, 22 * u);
        p.setColor(alpha(0xA6000000, a));
        c.drawPath(sheet, p);
        c.restore();
        c.save();
        c.clipPath(sheet);
        p.setColor(0xFF000000); p.setShader(new LinearGradient(l, t, l + pw, t + ph, alpha(blue ? 0xFF27507F : 0xFFDCCFB0, a), alpha(blue ? 0xFF183860 : 0xFFB9A680, a), Shader.TileMode.CLAMP));
        c.drawRect(l - 20 * u, t - 20 * u, l + pw + 20 * u, t + ph + 20 * u, p);
        if (blue) {
            // The plan's grid, fine and coarse, in the white of its lines.
            p.setShader(null);
            for (float gx = l + 40 * u, i = 0; gx < l + pw; gx += 40 * u, i++) { p.setColor(alpha(i % 4 == 0 ? 0x30FFFFFF : 0x14FFFFFF, a)); c.drawRect(gx, t, gx + 1.5f * u, t + ph, p); }
            for (float gy = t + 40 * u, i = 0; gy < t + ph; gy += 40 * u, i++) { p.setColor(alpha(i % 4 == 0 ? 0x30FFFFFF : 0x14FFFFFF, a)); c.drawRect(l, gy, l + pw, gy + 1.5f * u, p); }
            // What was being drawn: a geared part in outline, with centre lines and a dimension, faint under the notes.
            ensureCog();
            float gx = l + pw * 0.74f, gy = t + ph * 0.56f, gr = Math.min(pw, ph) * 0.34f;
            p.setStyle(Paint.Style.STROKE);
            c.save(); c.translate(gx, gy); c.scale(gr, gr);
            p.setStrokeWidth(0.012f); p.setColor(alpha(0x40FFFFFF, a)); c.drawPath(cogTag, p);
            p.setStrokeWidth(0.008f); c.drawCircle(0, 0, 0.47f, p); c.drawCircle(0, 0, 0.62f, p);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{0.08f, 0.03f, 0.015f, 0.03f}, 0f));
            p.setColor(alpha(0x33FFFFFF, a)); c.drawLine(-1.25f, 0, 1.25f, 0, p); c.drawLine(0, -1.25f, 0, 1.25f, p);
            p.setPathEffect(null);
            c.drawLine(-1f, 1.16f, 1f, 1.16f, p); c.drawLine(-1f, 1.08f, -1f, 1.24f, p); c.drawLine(1f, 1.08f, 1f, 1.24f, p);
            c.restore();
            // The title block in the corner, ruled, as on any drawing office sheet.
            float bx = l + pw - 380 * u, by = t + ph - 150 * u;
            p.setStrokeWidth(2 * u); p.setColor(alpha(0x59FFFFFF, a));
            c.drawRect(bx, by, l + pw - 40 * u, t + ph - 40 * u, p);
            c.drawLine(bx, by + 36 * u, l + pw - 40 * u, by + 36 * u, p); c.drawLine(bx, by + 72 * u, l + pw - 40 * u, by + 72 * u, p);
            c.drawLine(bx + 150 * u, by + 36 * u, bx + 150 * u, t + ph - 40 * u, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF000000);
        }
        // Grime worked in from the edges.
        p.setShader(new RadialGradient(cx, cy, pw * 0.66f, new int[]{0x00402410, 0x00402410, alpha(0x8C402410, a)}, new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(l, t, l + pw, t + ph, p);
        // Where it got wet: a dark soaked corner, and the tide lines the water left as it dried.
        float wx = l + pw * (0.08f + rnd.nextFloat() * 0.2f), wy = t + ph * (0.78f + rnd.nextFloat() * 0.2f), wr = (300 + rnd.nextFloat() * 160) * u;
        p.setShader(new RadialGradient(wx, wy, wr, new int[]{alpha(0x3C352614, a), alpha(0x2C352614, a), alpha(0x55513A1C, a), 0x00513A1C}, new float[]{0f, 0.72f, 0.86f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(wx, wy, wr, p);
        for (int i = 0; i < 3; i++) {
            float sx = l + pw * (0.25f + rnd.nextFloat() * 0.7f), sy = t + ph * rnd.nextFloat(), sr = (90 + rnd.nextFloat() * 170) * u;
            p.setShader(new RadialGradient(sx, sy, sr, new int[]{alpha(0x14604020, a), alpha(0x10604020, a), alpha(0x4A6B4A22, a), 0x006B4A22}, new float[]{0f, 0.8f, 0.92f, 1f}, Shader.TileMode.CLAMP));
            c.save(); c.scale(1f, 0.72f + rnd.nextFloat() * 0.4f, sx, sy); c.drawCircle(sx, sy, sr, p); c.restore();
        }
        // Blood, long dry: a smear near an edge and what flew from it.
        float bx = l + pw * (0.74f + rnd.nextFloat() * 0.18f), by = t + ph * (0.08f + rnd.nextFloat() * 0.2f), br = (70 + rnd.nextFloat() * 50) * u;
        p.setShader(new RadialGradient(bx, by, br, new int[]{alpha(0x9A4A0C10, a), alpha(0x664A0C10, a), 0x004A0C10}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.save(); c.rotate(rnd.nextFloat() * 180f, bx, by); c.scale(1.7f, 0.7f, bx, by); c.drawCircle(bx, by, br, p); c.restore();
        p.setShader(null);
        for (int i = 0; i < 14; i++) {
            float ang = rnd.nextFloat() * 6.28f, d = br * (0.9f + rnd.nextFloat() * 2.4f);
            p.setColor(alpha(0x8A4A0C10, a));
            c.drawCircle(bx + (float) Math.cos(ang) * d, by + (float) Math.sin(ang) * d * 0.7f, (1.5f + rnd.nextFloat() * 6f) * u, p);
        }
        // Dirt in the grain.
        for (int i = 0; i < 90; i++) {
            p.setColor(alpha(rnd.nextBoolean() ? 0x33402410 : 0x22000000, a));
            c.drawCircle(l + rnd.nextFloat() * pw, t + rnd.nextFloat() * ph, (0.8f + rnd.nextFloat() * 2.6f) * u, p);
        }
        // Folded in four: a dark line where the crease opens, a light one where it catches the lamp.
        float fy = cy + (rnd.nextFloat() - 0.5f) * 30 * u, fx = cx + (rnd.nextFloat() - 0.5f) * 60 * u;
        p.setColor(alpha(0x33000000, a)); c.drawRect(l, fy - 1.5f * u, l + pw, fy + 0.5f * u, p);
        p.setColor(alpha(0x24FFFFFF, a)); c.drawRect(l, fy + 0.5f * u, l + pw, fy + 3 * u, p);
        p.setColor(alpha(0x26000000, a)); c.drawRect(fx - 1.5f * u, t, fx + 0.5f * u, t + ph, p);
        p.setColor(alpha(0x1CFFFFFF, a)); c.drawRect(fx + 0.5f * u, t, fx + 3 * u, t + ph, p);

        float pad = 104 * u, tx = l + pad, ty = t + 100 * u, tw = pw - 2 * pad;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.2f);
        text.setTextSize(21 * u);
        text.setColor(alpha(blue ? 0xFFB9D4FF : 0xFF7A1A20, a * 0.9f));
        c.drawText(docEyebrow.toUpperCase(java.util.Locale.ROOT), tx, ty, text);
        float top = ty + 30 * u;
        if (!docTitle.isEmpty()) {
            text.setTypeface(strong);
            text.setLetterSpacing(hand ? 0f : 0.02f);
            float size = (hand ? 54 : 44) * u;
            text.setTextSize(size);
            float mw = text.measureText(docTitle);
            if (mw > tw) text.setTextSize(size * tw / mw);
            text.setColor(alpha(blue ? 0xFFEAF2FF : hand ? 0xFF0E1626 : 0xFF16100C, a));
            text.setStyle(Paint.Style.FILL_AND_STROKE); text.setStrokeWidth(text.getTextSize() * 0.03f);
            c.drawText(docTitle, tx, ty + 70 * u, text);
            text.setStyle(Paint.Style.FILL); text.setStrokeWidth(0f);
            top = ty + 96 * u;
        }
        text.setTypeface(Ui.MEDIUM);
        p.setColor(alpha(blue ? 0x99EAF2FF : 0x662A2018, a));
        c.drawRect(tx, top, tx + tw, top + 2 * u, p);
        c.save();
        c.translate(tx, top + 34 * u);
        docLayout.getPaint().setAlpha(Math.round(255 * a));
        docLayout.draw(c);
        c.restore();
        c.restore();   // the outline's clip

        // Tape across the two top corners, yellowed.
        p.setColor(alpha(0xB0CFC08C, a));
        c.save(); c.rotate(-40f, l + 30 * u, t + 30 * u); c.drawRect(l - 70 * u, t + 6 * u, l + 130 * u, t + 56 * u, p); c.restore();
        c.save(); c.rotate(40f, l + pw - 30 * u, t + 30 * u); c.drawRect(l + pw - 130 * u, t + 6 * u, l + pw + 70 * u, t + 56 * u, p); c.restore();
        c.restore();
    }

    private final Path sheet = new Path();

    /**
     * A COG tag: not paper, and not a soldier's dog tag (owner, 2026-12-10, with photographs: "They use cog tags").
     * A Gear's tag is a cog: a broad ring of dull cast metal with eight square teeth, lettered round its band, worn
     * in pairs on a ball chain through one tooth. Here the pair hangs against the wall: the front one stamped with
     * the Gear's name over the top of its band and the Coalition's mark of ownership under it, scratched, pitted and
     * bloodied. Beside it, in the launcher's own hand, who it was and how they fell.
     */
    private void tagSheet(Canvas c, float w, float h, float u, float a) {
        Random rnd = new Random(docTitle.hashCode() * 17L + 5);
        float r = 318 * u, cx = w * 0.275f, cy = h * 0.56f;
        long now = SystemClock.uptimeMillis();
        float t = Ui.still() ? 0f : (now % 100000) / 1000f;
        // It drops in on its chain and settles to a slow sway from the point the chain leaves the screen.
        float sway = (1f - a) * 16f + (Ui.still() ? 0f : (float) Math.sin(t * 0.8f) * 1.6f);
        float px = cx - 40 * u, py = -60 * u;
        c.save();
        c.rotate(sway, px, py);
        c.translate(0, -(1f - a) * 240 * u);
        ensureCog();

        // The second tag of the pair, behind and to the right, turned a little; then the one that is read.
        for (int pass = 0; pass < 2; pass++) {
            boolean front = pass == 1;
            float tx = front ? cx : cx + 250 * u, ty = front ? cy : cy + 54 * u, tr = front ? r : r * 0.94f;
            float turn = front ? -7f + rnd.nextFloat() * 5f : 19f + rnd.nextFloat() * 8f;
            // Its tooth with the hole points up along the chain.
            float hx = tx + (float) Math.sin(Math.toRadians(turn)) * tr * 0.90f, hy = ty - (float) Math.cos(Math.toRadians(turn)) * tr * 0.90f;

            c.save();
            c.translate(tx, ty); c.rotate(turn); c.scale(tr, tr);
            p.setStyle(Paint.Style.FILL);
            p.setPathEffect(new android.graphics.CornerPathEffect(0.035f));
            // Shadow on the wall: a ring's shadow is a ring. Through the hole the wall is as lit as beside the tag, with
            // only the crescent the band throws across it (owner, 2026-12-11: "the holes here are shaded": the shadow
            // was the whole cog, hole and all, with a shade laid over it besides).
            c.save(); c.translate(0.055f, 0.075f);
            c.clipOutPath(cogHole);
            p.setShader(null); p.setColor(alpha(0xB3000000, a));
            c.drawPath(cogTag, p);
            c.restore();
            // The hole through its middle (owner: "cog tags by lore have holes in the center"): nothing of the tag is
            // drawn there, so the wall, and the tag behind, show through it. (An even-odd path did not cut it on
            // this renderer; the hole is clipped out instead.)
            c.save();
            c.clipOutPath(cogHole);
            // Cast metal: dull pewter, lighter where the lamp falls.
            p.setColor(0xFF000000);
            p.setShader(new LinearGradient(-0.9f, -1f, 0.8f, 1f, new int[]{alpha(front ? 0xFFB4B0AA : 0xFF8C8882, a), alpha(front ? 0xFF7C7873 : 0xFF5E5A56, a), alpha(front ? 0xFF3E3B39 : 0xFF2C2A28, a)},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.drawPath(cogTag, p);
            p.setShader(null);
            p.setPathEffect(null);
            c.save();
            c.clipPath(cogTag);
            // Pitted in the casting, scratched in the field, dark in the low places.
            Random wear = new Random(docTitle.hashCode() * 13L + pass);
            for (int i = 0; i < 150; i++) {
                double g = wear.nextFloat() * 6.283, d = 0.47 + wear.nextFloat() * 0.53;
                p.setColor(alpha(wear.nextBoolean() ? 0x38000000 : 0x1EFFFFFF, a));
                c.drawCircle((float) (Math.cos(g) * d), (float) (Math.sin(g) * d), 0.004f + wear.nextFloat() * 0.012f, p);
            }
            p.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < 34; i++) {
                float sx = -1f + wear.nextFloat() * 2f, sy = -1f + wear.nextFloat() * 2f, len = 0.08f + wear.nextFloat() * 0.5f, g = -0.7f + wear.nextFloat() * 0.9f;
                p.setStrokeWidth(0.003f + wear.nextFloat() * 0.005f);
                p.setColor(alpha(wear.nextBoolean() ? 0x33FFFFFF : 0x40000000, a));
                c.drawLine(sx, sy, sx + (float) Math.cos(g) * len, sy + (float) Math.sin(g) * len, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF000000);
            p.setShader(new RadialGradient(0.2f, 0.3f, 1.25f, new int[]{0x00201410, 0x00201410, alpha(0x8C1A1210, a)}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(-1.1f, -1.1f, 1.1f, 1.1f, p);
            if (front) {
                // Old blood across the lower band and the teeth under it.
                float bx = 0.28f + wear.nextFloat() * 0.3f, by = 0.52f + wear.nextFloat() * 0.2f;
                p.setShader(new RadialGradient(bx, by, 0.3f, new int[]{alpha(0xB84A0C10, a), alpha(0x704A0C10, a), 0x004A0C10}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
                c.save(); c.scale(1.6f, 0.75f, bx, by); c.drawCircle(bx, by, 0.3f, p); c.restore();
                p.setShader(null);
                for (int i = 0; i < 10; i++) {
                    double g = wear.nextFloat() * 6.283, d = 0.22 + wear.nextFloat() * 0.4;
                    p.setColor(alpha(0x994A0C10, a));
                    c.drawCircle(bx + (float) (Math.cos(g) * d), by + (float) (Math.sin(g) * d * 0.7), 0.006f + wear.nextFloat() * 0.02f, p);
                }
            }
            p.setShader(null);
            c.restore();   // the cog's own outline
            c.restore();   // the hole
            // The band's raised rims, inner and outer, and the lip of the hole.
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.016f); p.setColor(alpha(0x70000000, a));
            c.drawCircle(0, 0, 0.80f, p); c.drawCircle(0, 0, 0.505f, p);
            p.setStrokeWidth(0.008f); p.setColor(alpha(0x50FFFFFF, a));
            c.drawCircle(0.004f, 0.006f, 0.787f, p); c.drawCircle(0.004f, 0.006f, 0.518f, p);
            p.setStrokeWidth(0.02f); p.setColor(alpha(0x66FFFFFF, a));
            c.drawArc(-0.47f, -0.47f, 0.47f, 0.47f, 20f, 140f, false, p);
            p.setColor(alpha(0x8C000000, a));
            c.drawArc(-0.47f, -0.47f, 0.47f, 0.47f, 200f, 140f, false, p);
            p.setStyle(Paint.Style.FILL);
            // The chain's hole in the top tooth.
            p.setColor(alpha(0xFF0C0A09, a));
            c.drawCircle(0, -0.90f, 0.045f, p);

            if (front) {
                // Struck into the band: the name over the top, the Coalition's line under, reading round the ring.
                text.setTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD));
                text.setTextAlign(Paint.Align.LEFT);
                String name = (docTitle.isEmpty() ? docEyebrow : docTitle).toUpperCase(java.util.Locale.ROOT);
                ringText(c, name, 0.595f, 197f, 146f, 0.125f, 0.12f, a);
                ringText(c, T.t("Property of the Coalition of Ordered Governments").toUpperCase(java.util.Locale.ROOT), 0.735f, 172f, -164f, 0.074f, 0.08f, a);
            }
            c.restore();   // the tag's place, turn and size

            // The chain: two strands from the hole up and out of the top of the screen, as a loop round a neck would hang.
            for (int strand = 0; strand < 2; strand++) {
                float ex = hx + (strand == 0 ? -230 : 170) * u + (front ? 0 : 120 * u), ey = -40 * u - (py < 0 ? 0 : 0);
                for (int i = 0; i <= 26; i++) {
                    float f = i / 26f, kx = hx + (ex - hx) * f * f, ky = hy + (ey - hy) * f;
                    p.setShader(null); p.setColor(alpha(0xFF0C0A09, a));
                    c.drawCircle(kx + 2 * u, ky + 3 * u, 8f * u, p);
                    p.setColor(0xFF000000); p.setShader(new RadialGradient(kx - 2 * u, ky - 2 * u, 10 * u, alpha(front ? 0xFFB9AEA2 : 0xFF8E857C, a), alpha(0xFF4A423D, a), Shader.TileMode.CLAMP));
                    c.drawCircle(kx, ky, 7f * u, p);
                }
            }
            p.setShader(null);
            // The split ring through the hole.
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(6 * u); p.setColor(alpha(0xFF8A8078, a));
            c.drawCircle(hx, hy - 6 * u, 20 * u, p);
            p.setStrokeWidth(2 * u); p.setColor(alpha(0x66FFFFFF, a));
            c.drawArc(hx - 20 * u, hy - 26 * u, hx + 20 * u, hy + 14 * u, 200f, 100f, false, p);
            p.setStyle(Paint.Style.FILL);
        }
        c.restore();

        sideText(c, w, h, u, T.t("COG tag recovered"));
        wallMoving |= !Ui.still();   // the pair sways on its chain
    }

    /** Beside the thing itself, in the launcher's own face: what it is, a line, what the game says of it, where it was. */
    private void sideText(Canvas c, float w, float h, float u, String heading) {
        float left = w * 0.575f, right = w - 100 * u, top = h * 0.30f;
        float ta = ease((SystemClock.uptimeMillis() - docAt - 260) / 420f);
        if (Ui.still()) ta = 1f;
        if (ta < 1f) wallMoving = true;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.24f);
        text.setTextSize(22 * u);
        text.setColor(alpha(Ui.ACCENT_TEXT, ta));
        c.drawText(heading.toUpperCase(java.util.Locale.ROOT), left, top, text);
        text.setLetterSpacing(0.01f);
        text.setColor(alpha(Ui.TEXT, ta));
        String who = docTitle.isEmpty() ? docEyebrow : docTitle;
        text.setTextSize(66 * u);
        float nw = text.measureText(who), room = right - left;
        if (nw > room) text.setTextSize(66 * u * room / nw);
        c.drawText(who, left + (1f - ta) * 30 * u, top + 86 * u, text);
        p.setColor(0xFF000000); p.setShader(new LinearGradient(left, 0, right, 0, alpha(0xFF8A5148, ta), 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(left, top + 122 * u, right, top + 124 * u, p);
        p.setShader(null);
        if (docLayout == null || docFor != room) {
            for (float size = 40 * u; ; size -= 2 * u) {
                android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
                tp.setTypeface(Ui.MEDIUM);
                tp.setTextSize(size);
                tp.setColor(Ui.SECOND);
                docLayout = android.text.StaticLayout.Builder.obtain(docBody, 0, docBody.length(), tp, Math.max(1, (int) room))
                        .setLineSpacing(0f, 1.3f).build();
                if (docLayout.getHeight() <= h * 0.46f || size <= 24 * u) break;
            }
            docFor = room;
        }
        c.save();
        c.translate(left, top + 160 * u);
        docLayout.getPaint().setAlpha(Math.round(255 * ta));
        docLayout.draw(c);
        c.restore();
        if (!docTitle.isEmpty()) {
            text.setLetterSpacing(0.2f);
            text.setTextSize(20 * u);
            text.setColor(alpha(Ui.MUTED, ta));
            c.drawText(docEyebrow.toUpperCase(java.util.Locale.ROOT), left, top + 200 * u + docLayout.getHeight() + 30 * u, text);
        }
    }

    /** One worn-metal or stone fill for the shapes below, with the lamp from the upper left. */
    private void metal(float x0, float y0, float x1, float y1, int light, int mid, int dark, float a) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(x0, y0, x1, y1, new int[]{alpha(light, a), alpha(mid, a), alpha(dark, a)}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
    }

    /**
     * Something engraved: a bronze plaque bolted at its corners, or a slab of stone, with the game's words cut into
     * it. The lettering is centred and as large as the slab allows.
     */
    private void plateSheet(Canvas c, float w, float h, float u, float a, boolean stone) {
        float pw = 1240 * u, fullH = 940 * u, pad = 110 * u, bodyW = pw - 2 * pad;
        float headH = (docTitle.isEmpty() ? 60 : 150) * u, room = fullH - headH - 150 * u;
        android.graphics.Typeface cut = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD);
        if (docLayout == null || docFor != bodyW) {
            for (float size = 38 * u; ; size -= 2 * u) {
                android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
                tp.setTypeface(cut);
                tp.setTextSize(size);
                tp.setColor(stone ? 0xFF16130F : 0xFF1A1108);
                tp.setShadowLayer(0.01f, 0, 2.2f * u, stone ? 0x55FFFFFF : 0x66FFE2A8);   // the lower lip of each cut catches the lamp
                docLayout = android.text.StaticLayout.Builder.obtain(docBody, 0, docBody.length(), tp, Math.max(1, (int) bodyW))
                        .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.24f).build();
                if (docLayout.getHeight() <= room || size <= 24 * u) break;
            }
            docFor = bodyW;
        }
        float ph = Math.max(420 * u, Math.min(fullH, headH + docLayout.getHeight() + 190 * u));
        float cx = w * 0.5f, cy = h * 0.5f + (1f - a) * 46 * u, l = cx - pw / 2f, t = cy - ph / 2f, rad = (stone ? 10 : 22) * u;
        Random rnd = new Random(docTitle.hashCode() * 29L + 3);
        c.save();
        c.rotate((1f - a) * 1.6f - 0.4f, cx, cy);
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setColor(alpha(0xB3000000, a));
        c.drawRoundRect(l + 18 * u, t + 24 * u, l + pw + 18 * u, t + ph + 24 * u, rad, rad, p);
        if (stone) metal(l, t, l + pw, t + ph, 0xFF9A958C, 0xFF6F6A62, 0xFF45413C, a);
        else metal(l, t, l + pw, t + ph, 0xFFB08A4E, 0xFF7C5A2E, 0xFF45301A, a);
        c.drawRoundRect(l, t, l + pw, t + ph, rad, rad, p);
        p.setShader(null);
        clip.rewind();
        clip.addRoundRect(l, t, l + pw, t + ph, rad, rad, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        // Weather: streaks down the face, pits, and (on bronze) the green that grows in the low places.
        for (int i = 0; i < 26; i++) {
            float sx = l + rnd.nextFloat() * pw, len = (0.2f + rnd.nextFloat() * 0.7f) * ph, wd = (4 + rnd.nextFloat() * 22) * u;
            p.setColor(0xFF000000);
            p.setShader(new LinearGradient(0, t, 0, t + len, alpha(stone ? 0x2A000000 : (rnd.nextInt(3) == 0 ? 0x383E7A5E : 0x30000000), a), 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(sx, t, sx + wd, t + len, p);
        }
        p.setShader(null);
        for (int i = 0; i < 160; i++) {
            p.setColor(alpha(rnd.nextBoolean() ? 0x33000000 : 0x1AFFFFFF, a));
            c.drawCircle(l + rnd.nextFloat() * pw, t + rnd.nextFloat() * ph, (0.8f + rnd.nextFloat() * 3.2f) * u, p);
        }
        if (stone) {
            // A crack from one edge, and a chipped corner.
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3 * u); p.setColor(alpha(0x99201C18, a));
            float kx = l + pw * (0.7f + rnd.nextFloat() * 0.2f), ky = t;
            seg.rewind(); seg.moveTo(kx, ky);
            for (int i = 0; i < 7; i++) { kx += (rnd.nextFloat() - 0.6f) * 60 * u; ky += (30 + rnd.nextFloat() * 50) * u; seg.lineTo(kx, ky); }
            c.drawPath(seg, p);
            p.setStyle(Paint.Style.FILL);
        }
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(cx, cy, pw * 0.7f, new int[]{0x00100A06, 0x00100A06, alpha(0x80100A06, a)}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(l, t, l + pw, t + ph, p);
        p.setShader(null);
        c.restore();
        // A raised border, and on a plaque the four bolts that hold it to the wall.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(6 * u); p.setColor(alpha(0x70000000, a));
        c.drawRoundRect(l + 30 * u, t + 30 * u, l + pw - 30 * u, t + ph - 30 * u, rad, rad, p);
        p.setStrokeWidth(2 * u); p.setColor(alpha(stone ? 0x33FFFFFF : 0x55FFE2A8, a));
        c.drawRoundRect(l + 35 * u, t + 35 * u, l + pw - 35 * u, t + ph - 35 * u, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
        if (!stone) for (int i = 0; i < 4; i++) {
            float bx = i % 2 == 0 ? l + 62 * u : l + pw - 62 * u, by = i < 2 ? t + 62 * u : t + ph - 62 * u;
            metal(bx - 16 * u, by - 16 * u, bx + 16 * u, by + 16 * u, 0xFFD2B078, 0xFF7C5A2E, 0xFF2E1E10, a);
            c.drawCircle(bx, by, 15 * u, p);
            p.setShader(null);
            p.setColor(alpha(0x99000000, a));
            c.drawRect(bx - 10 * u, by - 1.5f * u, bx + 10 * u, by + 1.5f * u, p);
        }
        // The words: the title in capitals over a rule, then the text, all cut in.
        float ty = t + 120 * u;
        if (!stone) {
            // Cast into the bronze at either end of the head: the Coalition's cog, raised.
            ensureCog();
            for (int side = -1; side <= 1; side += 2) {
                float ex = cx + side * (pw / 2f - 150 * u), ey = t + 108 * u, er = 44 * u;
                c.save(); c.translate(ex + 3 * u, ey + 4 * u); c.scale(er, er); p.setShader(null); p.setColor(alpha(0x80000000, a)); c.drawPath(cogTag, p); c.restore();
                c.save(); c.translate(ex, ey); c.scale(er, er);
                metal(-1f, -1f, 1f, 1f, 0xFFE2C48A, 0xFF9A7436, 0xFF4A3216, a); c.drawPath(cogTag, p);
                p.setShader(null); p.setColor(alpha(0xFF5E4220, a)); c.drawCircle(0, 0, 0.47f, p);
                c.restore();
            }
        }
        if (!docTitle.isEmpty()) {
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(cut);
            text.setLetterSpacing(0.12f);
            String head = docTitle.toUpperCase(java.util.Locale.ROOT);
            text.setTextSize(50 * u);
            float hw = text.measureText(head);
            if (hw > bodyW) text.setTextSize(50 * u * bodyW / hw);
            text.setColor(alpha(stone ? 0x55FFFFFF : 0x66FFE2A8, a));
            c.drawText(head, cx, ty + 2.6f * u, text);
            text.setColor(alpha(stone ? 0xFF16130F : 0xFF1A1108, a));
            c.drawText(head, cx, ty, text);
            p.setColor(alpha(0x66000000, a));
            c.drawRect(cx - 160 * u, ty + 34 * u, cx + 160 * u, ty + 37 * u, p);
            ty += 90 * u;
        } else ty -= 40 * u;
        c.save();
        c.translate(l + pad, ty);
        docLayout.getPaint().setAlpha(Math.round(255 * a));
        docLayout.draw(c);
        c.restore();
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.2f);
        text.setTextSize(19 * u);
        text.setColor(alpha(stone ? 0xCC16130F : 0xCC1A1108, a));
        c.drawText(docEyebrow.toUpperCase(java.util.Locale.ROOT), cx, t + ph - 64 * u, text);
        c.restore();
    }

    /**
     * An object: the thing itself, drawn, lying on a square of field cloth against the wall, and beside it what the
     * game says of it. Shapes: a championship ring, a bayonet, a Locust hammer, medals, tollbooth tokens, a stack of
     * banknotes, a framed painting.
     */
    private void objectSheet(Canvas c, float w, float h, float u, float a) {
        float cx = w * 0.275f, cy = h * 0.52f + (1f - a) * 60 * u, r = 300 * u;
        Random rnd = new Random(docTitle.hashCode() * 23L + 11);
        c.save();
        c.rotate(-2.5f + (1f - a) * 5f, cx, cy);
        // The cloth: olive drab, frayed, pinned at two corners.
        sheet.rewind();
        float cl = cx - r * 1.18f, ct = cy - r * 1.12f, cw = r * 2.36f, ch = r * 2.24f, step = 38 * u;
        sheet.moveTo(cl, ct);
        for (float x = cl + step; x < cl + cw; x += step) sheet.lineTo(x, ct + (rnd.nextFloat() - 0.5f) * 8 * u);
        sheet.lineTo(cl + cw, ct);
        for (float y = ct + step; y < ct + ch; y += step) sheet.lineTo(cl + cw + (rnd.nextFloat() - 0.5f) * 8 * u, y);
        sheet.lineTo(cl + cw, ct + ch);
        for (float x = cl + cw - step; x > cl; x -= step) sheet.lineTo(x, ct + ch + (rnd.nextFloat() - 0.5f) * 10 * u);
        sheet.lineTo(cl, ct + ch);
        for (float y = ct + ch - step; y > ct; y -= step) sheet.lineTo(cl + (rnd.nextFloat() - 0.5f) * 8 * u, y);
        sheet.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        c.save(); c.translate(14 * u, 20 * u); p.setColor(alpha(0xA6000000, a)); c.drawPath(sheet, p); c.restore();
        metal(cl, ct, cl + cw, ct + ch, 0xFF5A5A40, 0xFF41412E, 0xFF2A2A1E, a);
        c.drawPath(sheet, p);
        p.setShader(null);
        c.save();
        c.clipPath(sheet);
        for (float y = ct; y < ct + ch; y += 7 * u) { p.setColor(alpha(0x12000000, a)); c.drawRect(cl, y, cl + cw, y + 2 * u, p); }   // the weave
        for (float x = cl; x < cl + cw; x += 7 * u) { p.setColor(alpha(0x0CFFFFFF, a)); c.drawRect(x, ct, x + 2 * u, ct + ch, p); }
        // It was folded in a pack: soft ridges across it where the folds were, light on one side and dark on the other.
        for (int i = 0; i < 3; i++) {
            float fx = cl + cw * (0.22f + i * 0.28f + (rnd.nextFloat() - 0.5f) * 0.08f);
            p.setColor(0xFF000000);
            p.setShader(new LinearGradient(fx - 46 * u, 0, fx + 46 * u, 0, new int[]{0x00000000, alpha(0x24000000, a), alpha(0x14FFFFFF, a), 0x00FFFFFF}, new float[]{0f, 0.46f, 0.54f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(fx - 46 * u, ct, fx + 46 * u, ct + ch, p);
        }
        float fy = ct + ch * (0.48f + (rnd.nextFloat() - 0.5f) * 0.1f);
        p.setShader(new LinearGradient(0, fy - 46 * u, 0, fy + 46 * u, new int[]{0x00000000, alpha(0x24000000, a), alpha(0x14FFFFFF, a), 0x00FFFFFF}, new float[]{0f, 0.46f, 0.54f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(cl, fy - 46 * u, cl + cw, fy + 46 * u, p);
        p.setShader(null);
        // Stains: oil, and where something wet stood on it.
        for (int i = 0; i < 4; i++) {
            float sx = cl + rnd.nextFloat() * cw, sy = ct + rnd.nextFloat() * ch, sr = (60 + rnd.nextFloat() * 120) * u;
            p.setColor(0xFF000000);
            p.setShader(new RadialGradient(sx, sy, sr, new int[]{alpha(0x38100C08, a), alpha(0x26100C08, a), 0x00100C08}, new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, sr, p);
        }
        p.setShader(null);
        // The hem: a turned edge, sewn with a running stitch.
        p.setColor(alpha(0x33000000, a));
        c.drawRect(cl, ct + 26 * u, cl + cw, ct + 29 * u, p); c.drawRect(cl, ct + ch - 29 * u, cl + cw, ct + ch - 26 * u, p);
        c.drawRect(cl + 26 * u, ct, cl + 29 * u, ct + ch, p); c.drawRect(cl + cw - 29 * u, ct, cl + cw - 26 * u, ct + ch, p);
        p.setColor(alpha(0x99B8B48A, a));
        for (float x = cl + 34 * u; x < cl + cw - 30 * u; x += 22 * u) { c.drawRect(x, ct + 15 * u, x + 12 * u, ct + 17.5f * u, p); c.drawRect(x, ct + ch - 17.5f * u, x + 12 * u, ct + ch - 15 * u, p); }
        for (float y = ct + 34 * u; y < ct + ch - 30 * u; y += 22 * u) { c.drawRect(cl + 15 * u, y, cl + 17.5f * u, y + 12 * u, p); c.drawRect(cl + cw - 17.5f * u, y, cl + cw - 15 * u, y + 12 * u, p); }
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(cx, cy, r * 1.7f, new int[]{0x00100C08, 0x00100C08, alpha(0x99100C08, a)}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(cl, ct, cl + cw, ct + ch, p);
        p.setShader(null);
        c.restore();

        // The thing itself (CollectibleObjects), in a unit space of its own (1 = r), under a light that travels.
        c.save();
        c.translate(cx, cy);
        float fit = docShape.equals("blade") || docShape.equals("hammer") ? 1.04f : 0.94f;
        c.scale(r * fit, r * fit);
        CollectibleObjects.draw(c, p, text, docShape, a, Ui.still() ? 0f : (SystemClock.uptimeMillis() % 1000000L) / 1000f, docTitle.hashCode() * 31L + 7);
        c.restore();
        wallMoving |= !Ui.still();
        c.restore();
        sideText(c, w, h, u, T.t("Recovered"));
    }

    /** The Coalition's cog in a unit space, built once: eight blunt teeth on a ring. */
    private void ensureCog() {
        if (!cogTag.isEmpty()) return;
        // Eight teeth, each a blunt block, on a ring; the hole through its middle makes it a ring (even-odd).
        for (int k = 0; k < 8; k++) {
            double base = Math.toRadians(k * 45 - 90);
            double[] ang = {-22.5, -15.5, -13.0, 13.0, 15.5, 22.5};
            float[] rad = {0.845f, 0.845f, 1f, 1f, 0.845f, 0.845f};
            for (int i = 0; i < ang.length; i++) {
                double g = base + Math.toRadians(ang[i]);
                float x = (float) Math.cos(g) * rad[i], y = (float) Math.sin(g) * rad[i];
                if (k == 0 && i == 0) cogTag.moveTo(x, y); else cogTag.lineTo(x, y);
            }
        }
        cogTag.close();
        cogHole.addCircle(0, 0, 0.47f, Path.Direction.CW);
    }

    private final Path cogTag = new Path(), cogHole = new Path(), arc = new Path();

    /**
     * Lettering struck round the band, in the tag's own unit space: along a circle of the given radius from the start
     * angle through the sweep (negative runs it under the ring, left to right, feet outward), as tall as "size" and
     * closed up to fit the arc.
     */
    private void ringText(Canvas c, String s, float radius, float start, float sweep, float size, float spacing, float a) {
        arc.rewind();
        arc.addArc(-radius, -radius, radius, radius, start, sweep);
        float length = (float) (Math.abs(sweep) / 360.0 * 2 * Math.PI * radius);
        // Text this small in unit space loses its hinting: it is measured and drawn a hundred times larger, scaled down.
        float k = 100f;
        c.save();
        c.scale(1f / k, 1f / k);
        arc.transform(scaleUp);
        text.setLetterSpacing(spacing);
        text.setTextSize(size * k);
        float tw = text.measureText(s);
        if (tw > length * k * 0.97f) { text.setTextSize(size * k * length * k * 0.97f / tw); tw = text.measureText(s); }
        float off = (length * k - tw) / 2f;
        text.setColor(alpha(0x66FFFFFF, a));
        c.drawTextOnPath(s, arc, off, size * k * 0.035f + 1.2f, text);
        text.setColor(alpha(0xFF171311, a));
        c.drawTextOnPath(s, arc, off, 0f, text);
        c.restore();
    }

    private final android.graphics.Matrix scaleUp = new android.graphics.Matrix();
    { scaleUp.setScale(100f, 100f); }

    private void stamp(Canvas c, String s, float x, float y, float u, float a) {
        text.setColor(alpha(0x70FFFFFF, a));
        c.drawText(s, x, y + 2.6f * u, text);
        text.setColor(alpha(0xFF1C1715, a));
        c.drawText(s, x, y, text);
    }

    void wallFocus(int tint) {
        if (tint == hotTint) return;
        hotTint = tint;
        if (section == 1) invalidate();
    }

    /** The achievement to hang on the chain (name null = back to the latest unlock). */
    void hero(String caption, String name, String line, String score, int tint, Bitmap picture) {
        if (name == null) {
            if (!heroOver) return;
            heroOver = false;
            heroCaption = ""; heroName = defName; heroLine = defLine; heroScore = defScore; heroTint = defTint; heroPicture = defPicture;
        } else {
            heroOver = true;
            heroCaption = caption; heroName = name; heroLine = line; heroScore = score; heroTint = tint; heroPicture = picture;
        }
        heroShader = heroPicture == null ? null : new BitmapShader(heroPicture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        heroAt = SystemClock.uptimeMillis();
        if (section == 1) invalidate();
    }

    /** How far through its step the train is: 0 to 1. */
    private float kick() {
        if (kickAt == 0 || Ui.still()) return kickAt == 0 ? 0f : 1f;
        return ease((SystemClock.uptimeMillis() - kickAt) / 1000f / KICK_S);
    }

    /** Reads every game's achievements off the main thread and lays out the wall. */
    private void load() {
        final Context app = getContext().getApplicationContext();
        new Thread(() -> {
            final ArrayList<Row> r = new ArrayList<>();
            final ArrayList<Integer> tints = new ArrayList<>();
            int u = 0, t = 0, s = 0;
            Achievements.Item newest = null;
            Games.Game newestGame = null;
            for (Games.Game g : Games.ALL) {
                Row row = new Row();
                row.name = g.title.replace(":", "");
                row.tint = g.tint;
                Achievements.Set set = null;
                try { set = Achievements.load(app, g); } catch (RuntimeException ignored) {}
                if (set != null && !set.items.isEmpty() && !set.placeholder) {
                    row.played = true; row.unlocked = set.unlocked; row.total = set.items.size();
                    u += set.unlocked; t += set.items.size(); s += set.score;
                    for (Achievements.Item it : set.items) {
                        if (it.at == 0) continue;
                        tints.add(g.tint);
                        if (newest == null || it.at > newest.at) { newest = it; newestGame = g; }
                    }
                }
                r.add(row);
            }
            Bitmap pic = null;
            if (newest != null && newest.icon != null) try { pic = BitmapFactory.decodeFile(newest.icon.getPath()); } catch (RuntimeException | OutOfMemoryError ignored) {}
            final int fu = u, ft = t, fs = s;
            final Achievements.Item fn = newest;
            final Games.Game fg = newestGame;
            final Bitmap fp = pic;
            post(() -> {
                rows.clear(); rows.addAll(r);
                unlocked = fu; total = ft; score = fs;
                // Lit tags: one per unlock, scattered the same way every time so the wall is a place, not noise.
                java.util.Arrays.fill(lit, 0);
                Random place = new Random(1911);
                ArrayList<Integer> slots = new ArrayList<>();
                for (int i = 0; i < lit.length; i++) if (i % COLS < LIT_COLS) slots.add(i);
                java.util.Collections.shuffle(slots, place);
                for (int i = 0; i < tints.size() && i < slots.size(); i++) lit[slots.get(i)] = tints.get(i);
                final String wasName = heroName, wasLine = heroLine, wasScore = heroScore;
                final int wasTint = heroTint;
                if (fn != null) {
                    heroName = fn.label;
                    heroTint = fg.tint;
                    heroLine = fg.title.replace(":", "") + (fn.at > 1 ? "  ·  " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(fn.at)) : "");
                    heroScore = fn.score + " G";
                } else {
                    heroName = T.t("No achievements yet");
                    heroLine = T.t("Your first unlock hangs here");
                    heroScore = "";
                    heroTint = Ui.BLOOD;
                }
                defName = heroName; defLine = heroLine; defScore = heroScore; defTint = heroTint; defPicture = fp;
                if (heroOver) { heroName = wasName; heroLine = wasLine; heroScore = wasScore; heroTint = wasTint; }
                if (!heroOver) {
                    heroPicture = fp;
                    heroShader = fp == null ? null : new BitmapShader(fp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                }
                loaded = true;
                invalidate();
            });
        }, "top-scene").start();
    }

    private static float ease(float x) { x = Math.max(0f, Math.min(1f, x)); return 1f - (1f - x) * (1f - x) * (1f - x); }

    @Override protected void onDraw(Canvas c) {
        // Decoration must never take the launcher down: a drawing fault ends this scene, not the app.
        try { paint(c); } catch (RuntimeException e) {
            android.util.Log.w("EmergenceNative", "top scene: " + e);
            section = 0; from = 0; cutAt = 0;
            post(() -> setVisibility(GONE));
        }
    }

    private void paint(Canvas c) {
        final float w = getWidth(), h = getHeight(), u = h / 1080f;
        final long now = SystemClock.uptimeMillis();
        final float t = Ui.still() ? 0f : (now % 3600000L) / 1000f;                 // seconds, for the motion that loops
        if (cutAt != 0) {
            // The lower screen's new page is laid out in the same moments the cut was asked for; counting from
            // then would open on a frame already 50 ms in. The saw starts at its own first frame instead.
            if (cutPending) { cutPending = false; cutAt = now; shownAt = now + Math.round(CUT * 1000); }
            float tp = probe >= 0 ? probe : (now - cutAt) / 1000f;
            if (tp < CUT + PART) { cut(c, w, h, u, t, now, tp); postInvalidateOnAnimation(); return; }   // the cut always runs smooth
            cutAt = 0; from = 0;
            if (section == 0) post(() -> { if (section == 0 && cutAt == 0) setVisibility(GONE); });
        }
        if (section == 0) return;   // nothing of ours: the stage shows through
        float since = since(shownAt, now);
        scene(c, section, w, h, u, t, since, now);
        if (!Ui.still() && isShown()) {
            // While the scene is arriving: the player's rate (the display's own beat at the default 60). Once it has
            // arrived only embers and sway are left, and those ease off when nobody is touching anything.
            // Full rate while the scene arrives and while the train steps under a newly focused plate; ambient after.
            boolean stepping = (section == 3 && kickAt != 0 && now - kickAt < 900) || lifting || wallMoving;
            lifting = false; wallMoving = false;
            Ui.nextFrame(this, since < ARRIVED || stepping ? Ui.fps : Math.max(15, Ui.ambient()));
        }
    }

    /** One whole scene, edge to edge. */
    private void scene(Canvas c, int drawn, float w, float h, float u, float t, float since, long now) {

        // The room: iron dark above, a low red light from below, as in the launcher's own backdrop.
        p.setColor(0xFF000000); p.setShader(new LinearGradient(0, 0, 0, h, 0xFF14100F, 0xFF060505, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(w * 0.34f, h * 1.12f, h * 0.95f, new int[]{0x66A01C24, 0x22701018, 0x00000000}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        if (drawn == 2) {
            storesScene(c, w, h, u, t, since);
            embers(c, w, h, u, t);
        } else if (drawn == 3) {
            if (now - setupAt > 1200) settings();
            mechanism(c, w, h, u, t, since);
            embers(c, w, h, u, t);
            setupPanel(c, w, h, u, since);
        } else if (tags) {
            omenWall(c, w, h, u, t, since);
            p.setColor(0xFF000000); p.setShader(new LinearGradient(w * 0.46f, 0, w * 0.74f, 0, 0x00070606, 0xF0070606, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            embers(c, w, h, u, t);
            if (docBody != null) page(c, w, h, u);
            else {
                omenMark(c, w * 0.30f, h * 0.385f, 214 * u, u, t, since);
                record(c, w, h, u, since);
            }
        } else {
            wall(c, w, h, u, t, since);
            // The wall falls back into the dark on the right, where the record is written.
            p.setColor(0xFF000000); p.setShader(new LinearGradient(w * 0.42f, 0, w * 0.74f, 0, 0x00070606, 0xE6070606, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            embers(c, w, h, u, t);
            if (loaded) {
                medal(c, w * 0.305f, h * 0.44f, 196 * u, u, t, since);
                record(c, w, h, u, since);
            }
        }

        // Edges sink, so nothing meets the bezel hard.
        p.setColor(0xFF000000); p.setShader(new RadialGradient(w / 2f, h * 0.46f, Math.max(w, h) * 0.72f, new int[]{0x00000000, 0x00000000, 0xC8000000}, new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    /** The concrete the omen is sprayed on: poured panels with their seams and tie holes, damp below, a work lamp above. */
    private void omenWall(Canvas c, float w, float h, float u, float t, float since) {
        float in = ease(since / 0.9f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000); p.setShader(new LinearGradient(0, 0, 0, h, 0xFF2C2724, 0xFF120F0E, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // Panels: a seam every 430 wide and 360 tall, a shade lighter above each seam and darker below it.
        float pw = 430 * u, ph = 360 * u, ox = -70 * u, oy = -40 * u;
        for (float y = oy; y < h; y += ph) {
            p.setColor(0x66000000); c.drawRect(0, y, w, y + 4 * u, p);
            p.setColor(0x1AFFFFFF); c.drawRect(0, y - 2 * u, w, y, p);
        }
        for (float x = ox; x < w; x += pw) {
            p.setColor(0x66000000); c.drawRect(x, 0, x + 4 * u, h, p);
            p.setColor(0x16FFFFFF); c.drawRect(x + 4 * u, 0, x + 6 * u, h, p);
            for (float y = oy; y < h; y += ph) {
                // Tie holes, two to a panel edge.
                p.setColor(0x80000000);
                c.drawCircle(x + 46 * u, y + 52 * u, 7 * u, p);
                c.drawCircle(x + pw - 46 * u, y + 52 * u, 7 * u, p);
                c.drawCircle(x + 46 * u, y + ph - 52 * u, 7 * u, p);
                c.drawCircle(x + pw - 46 * u, y + ph - 52 * u, 7 * u, p);
            }
        }
        // Damp, rising from the floor, and old runs down the face.
        p.setColor(0xFF000000); p.setShader(new LinearGradient(0, h * 0.62f, 0, h, 0x00000000, 0x8A050404, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.62f, w, h, p);
        p.setShader(null);
        Random run = new Random(4107);
        for (int i = 0; i < 16; i++) {
            float x = run.nextFloat() * w * 0.7f, top = run.nextFloat() * h * 0.3f, len = (0.25f + run.nextFloat() * 0.5f) * h, wd = (5 + run.nextFloat() * 16) * u;
            p.setColor(0xFF000000); p.setShader(new LinearGradient(0, top, 0, top + len, 0x1F000000, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(x, top, x + wd, top + len, p);
        }
        p.setShader(null);
        // The lamp: a warm pool on the wall that breathes a little, as a lamp on a tired generator does.
        float flick = 0.9f + 0.06f * (float) Math.sin(t * 2.3f) + 0.04f * (float) Math.sin(t * 7.1f + 1.3f);
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(w * 0.30f, h * 0.30f, h * 0.78f, new int[]{alpha(0x8CE8B98A, in * flick), alpha(0x3CC08A5A, in * flick), 0x00000000},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    /**
     * The omen and its ring. The picture is drawn twice: dried and dark, then wet and red up to the level the game is
     * found to, with a slow swell along the line between them. Runs hang from it, longer the fuller it is.
     */
    private void omenMark(Canvas c, float cx, float cy, float r, float u, float t, float since) {
        Collectibles.Set s = tagRing;
        int n = s == null ? 0 : s.items.size();
        float want = n == 0 ? 0f : s.found / (float) n;
        omenFill = Ui.still() ? want : omenFill + (want - omenFill) * 0.07f;
        if (Math.abs(want - omenFill) > 0.002f) wallMoving = true; else omenFill = want;
        if (heroAt != 0 && SystemClock.uptimeMillis() - heroAt < 1400) wallMoving = true;
        float in = ease((since - 0.2f) / 0.9f);
        // A found one always shows: the level never sits under the omen's lowest tooth.
        float fill = (want > 0f ? 0.06f + 0.94f * omenFill : 0f) * ease((since - 0.5f) / 1.4f);

        // Overspray: the red haze a spray can leaves round a stencil.
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(cx, cy, r * 1.55f, new int[]{alpha(0x66A01C24, in), alpha(0x2A701018, in), 0x00000000}, new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 1.55f, p);
        p.setShader(null);

        // Runs from the lower teeth: fixed places, each its own length, growing with the level.
        float[] dx = {-0.52f, -0.21f, 0.08f, 0.33f, 0.61f}, dl = {0.55f, 1f, 0.42f, 0.8f, 0.36f};
        for (int i = 0; i < dx.length; i++) {
            float x = cx + dx[i] * r, top = cy + r * (float) Math.sqrt(Math.max(0f, 1f - dx[i] * dx[i])) * 0.93f;
            float len = r * (0.10f + 0.62f * Math.min(1f, fill * 1.6f)) * dl[i] * in, wd = (5.5f - i % 2 * 1.5f) * u;
            p.setColor(0xFF000000); p.setShader(new LinearGradient(0, top, 0, top + len, alpha(0xFF7A1218, in), alpha(0xFFA81C24, in), Shader.TileMode.CLAMP));
            c.drawRoundRect(x - wd, top - 10 * u, x + wd, top + len, wd, wd, p);
            p.setShader(null);
            p.setColor(alpha(0xFFC4262E, in));
            c.drawCircle(x, top + len, wd * 1.35f, p);
        }

        // Dried: the whole omen, dark.
        p.setColorFilter(omenDry);
        Art.omen(c, p, cx, cy, r, Ui.alpha(0xFFB02020, in), 0, 0);
        p.setColorFilter(null);
        // Wet: the same picture, red, up to the level; the line between them swells slowly.
        if (fill > 0f) {
            float level = cy + r - 2f * r * fill, x0 = cx - r * 1.7f, x1 = cx + r * 1.7f;
            clip.rewind();
            clip.moveTo(x0, cy + r * 1.8f);
            for (int i = 0; i <= 24; i++) {
                float x = x0 + (x1 - x0) * i / 24f;
                clip.lineTo(x, level + (float) Math.sin(i * 0.9f + t * 1.4f) * 4.5f * u + (float) Math.sin(i * 0.37f - t * 0.8f) * 3f * u);
            }
            clip.lineTo(x1, cy + r * 1.8f);
            clip.close();
            c.save();
            c.clipPath(clip);
            Art.omen(c, p, cx, cy, r, Ui.alpha(0xFFB02020, in), 0, 0);
            c.restore();
        }

        // The ring: one mark for each, clockwise from the top in the game's order, a wider step where the act changes.
        if (n > 0) {
            float ringR = r * 1.27f, units = n;
            for (int i = 0; i < n; i++) if (s.items.get(i).act != s.items.get((i + n - 1) % n).act) units += 1.1f;
            float step = 360f / units, len = 30 * u, wd = (float) Math.min(13 * u, 2 * Math.PI * ringR / units * 0.56f);
            float per = Math.min(34f, 760f / n);
            long sinceHero = heroAt == 0 || Ui.still() ? 100000 : SystemClock.uptimeMillis() - heroAt;
            float ang = -90f;
            for (int i = 0; i < n; i++) {
                Collectibles.Item it = s.items.get(i);
                if (it.act != s.items.get((i + n - 1) % n).act) ang += step * 1.1f;
                float a = Math.min(in, Math.max(0f, Math.min(1f, (sinceHero - i * per) / 240f)));
                if (a > 0f) {
                    boolean here = s.here(it);
                    c.save();
                    c.rotate(ang + 90f, cx, cy);
                    float top = cy - ringR - len / 2f - (1f - a) * 14 * u;
                    if (it.found) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(alpha(here ? 0xFFE0353F : 0xFFB52A35, a));
                        c.drawRoundRect(cx - wd / 2f, top, cx + wd / 2f, top + len, wd * 0.3f, wd * 0.3f, p);
                    } else {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(alpha(0xFF2A2220, a));
                        c.drawRoundRect(cx - wd / 2f, top, cx + wd / 2f, top + len, wd * 0.3f, wd * 0.3f, p);
                        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, 1.6f * u));
                        p.setColor(alpha(here ? Ui.EMBER : 0xFF5E4E48, a));
                        c.drawRoundRect(cx - wd / 2f, top, cx + wd / 2f, top + len, wd * 0.3f, wd * 0.3f, p);
                        p.setStyle(Paint.Style.FILL);
                    }
                    if (here) {
                        p.setColor(alpha(Ui.EMBER, a));
                        c.drawRect(cx - wd / 2f, top - 9 * u, cx + wd / 2f, top - 5 * u, p);
                    }
                    c.restore();
                }
                ang += step;
            }
        }

        // What to look for next, beneath.
        float ty = cy + r * 1.27f + 92 * u;
        float a = ease((since - 0.7f) / 0.6f);
        if (heroAt != 0 && !Ui.still()) a = Math.min(a, ease((SystemClock.uptimeMillis() - heroAt) / 280f));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.22f);
        text.setTextSize(22 * u);
        text.setColor(alpha(Ui.ACCENT_TEXT, a));
        boolean done = n > 0 && s.found == n;
        c.drawText((done ? T.t("Complete") : T.t("Next to find")).toUpperCase(java.util.Locale.ROOT), cx, ty, text);
        text.setLetterSpacing(0.01f);
        text.setColor(alpha(Ui.TEXT, a));
        text.setTextSize(46 * u);
        float most = 900 * u, tw = text.measureText(tagName);
        if (tw > most) text.setTextSize(46 * u * most / tw);
        c.drawText(tagName, cx, ty + 58 * u, text);
        text.setLetterSpacing(0.04f);
        text.setTextSize(24 * u);
        text.setColor(alpha(Ui.SECOND, a));
        tw = text.measureText(tagLine);
        if (tw > most) text.setTextSize(24 * u * most / tw);
        c.drawText(tagLine, cx, ty + 100 * u, text);
    }

    /** Rows of tags on chains from rails. Unlit ones are shapes in the dark; lit ones carry their game's colour. */
    private void wall(Canvas c, float w, float h, float u, float t, float since) {
        float gapX = w / (COLS + 0.5f), railGap = h / (ROWS + 0.35f), r = 31 * u;
        float hotWant = hotTint != 0 ? 1f : 0f;
        hot = Ui.still() ? hotWant : hot + (hotWant - hot) * 0.2f;
        if (Math.abs(hotWant - hot) > 0.01f) wallMoving = true; else hot = hotWant;
        if (heroAt != 0 && SystemClock.uptimeMillis() - heroAt < 500) wallMoving = true;
        for (int row = 0; row < ROWS; row++) {
            float ry = railGap * (row + 0.22f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF1E1816);
            c.drawRect(0, ry - 2.5f * u, w, ry + 2.5f * u, p);
            p.setColor(0x33000000);
            c.drawRect(0, ry + 2.5f * u, w, ry + 6 * u, p);
            float depth = 0.55f + 0.45f * row / (ROWS - 1f);   // lower rows nearer: larger and a little brighter
            for (int col = 0; col < COLS; col++) {
                int i = row * COLS + col;
                float x = gapX * (col + 0.75f) + (row % 2 == 0 ? 0 : gapX * 0.5f);
                float len = (58 + 70 * drop[i]) * u * depth;
                float swing = (float) Math.sin(t * (0.55f + 0.25f * drop[i]) + phase[i]) * (3.2f + 2.2f * drop[i]);
                // Arrival: the wall drops in row by row and settles.
                float in = ease((since - 0.05f * row - 0.006f * col) / 0.7f);
                swing += (1f - in) * 14f * (float) Math.sin(phase[i]);
                c.save();
                c.translate(x, ry);
                c.rotate(swing);
                float rr = r * depth;
                p.setStrokeWidth(1.6f * u);
                p.setStyle(Paint.Style.STROKE);
                p.setColor(0xFF2A2321);
                c.drawLine(0, 0, 0, len * in, p);
                c.translate(0, len * in + rr);
                int tint = lit[i];
                p.setStyle(Paint.Style.FILL);
                if (tint != 0) {
                    // A warm halo, then the tag in worn metal with its colour at the heart.
                    float breathe = 0.75f + 0.25f * (float) Math.sin(t * 1.3f + phase[i]);
                    float mine = hotTint != 0 && tint == hotTint ? hot : 0f, other = hotTint != 0 && tint != hotTint ? hot : 0f;
                    if (mine > 0f) { float big = 1f + 0.32f * mine; c.scale(big, big); breathe = Math.min(1.25f, breathe + 0.4f * mine); }
                    breathe *= 1f - 0.65f * other;
                    RadialGradient halo = halos.get(tint);
                    if (halo == null) {   // one per game colour, at radius 1: made once, scaled at each tag
                        int warm = Ui.mix(tint, 0xFFFF6A3A, 0.55f) & 0x00FFFFFF;   // the game's colour, heated
                        halo = new RadialGradient(0, 0, 1f, new int[]{warm | 0x8C000000, warm | 0x30000000, warm}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
                        halos.put(tint, halo);
                    }
                    c.save(); c.scale(rr * 3.2f, rr * 3.2f);
                    p.setShader(halo);
                    p.setAlpha(Math.round(255 * Math.min(1f, breathe) * in));
                    c.drawCircle(0, 0, 1f, p);
                    p.setShader(null);
                    p.setAlpha(255);
                    c.restore();
                    c.save(); c.scale(rr, rr);
                    p.setColor(Ui.mix(0xFFA89C90, tint, 0.2f));
                    c.drawPath(cog, p);
                    c.restore();
                    p.setColor(0xFF1A1413);
                    c.drawCircle(0, 0, rr * 0.64f, p);
                    p.setColor(Ui.mix(Ui.mix(tint, 0xFFFF7A3A, 0.5f), 0xFFFFE2C0, 0.15f + 0.3f * breathe));
                    c.drawCircle(0, 0, rr * 0.46f, p);
                    p.setColor(0x55FFFFFF);
                    c.drawCircle(-rr * 0.14f, -rr * 0.16f, rr * 0.13f, p);
                } else {
                    c.save(); c.scale(rr, rr);
                    p.setColor(Ui.mix(0xFF241D1B, 0xFF3A302D, (depth - 0.55f) / 0.45f));
                    c.drawPath(cog, p);
                    c.restore();
                    p.setColor(0xFF100D0C);
                    c.drawCircle(0, 0, rr * 0.6f, p);
                }
                c.restore();
            }
        }
    }

    private void embers(Canvas c, float w, float h, float u, float t) {
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < EMBERS; i++) {
            float life = (ey[i] + t * 0.035f * es[i]) % 1f;
            float y = h * (1.05f - life * 1.15f);
            float x = w * ex[i] + (float) Math.sin(t * 0.7f * es[i] + ep[i]) * 26 * u;
            float flicker = 0.55f + 0.45f * (float) Math.sin(t * 5.1f * es[i] + ep[i] * 3f);
            float a = (float) Math.sin(Math.PI * life) * flicker;
            float r = (1.6f + 2.4f * es[i]) * u;
            p.setColor((Math.round(60 * a) << 24) | 0xFF7A3A);
            c.drawCircle(x, y, r * 2.6f, p);
            p.setColor((Math.round(215 * a) << 24) | 0xFFC98A);
            c.drawCircle(x, y, r, p);
        }
    }

    /** The newest unlock: a cog medal on a ball chain, turning a little either way under a light that moves across it. */
    private void medal(Canvas c, float cx, float cy, float r, float u, float t, float since) {
        float in = ease((since - 0.25f) / 0.9f);
        float turn = (float) Math.sin(t * 0.45f) * 24f + (1f - in) * 80f;       // degrees about the chain
        float sway = (float) Math.sin(t * 0.38f + 1.1f) * 10 * u;
        float y = cy - (1f - in) * 260 * u + (float) Math.sin(t * 0.9f) * 4 * u;
        float x = cx + sway;

        // Light behind it, in the game's colour.
        float pulse = 0.8f + 0.2f * (float) Math.sin(t * 1.1f);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(x, y, r * 2.5f, new int[]{(heroTint & 0x00FFFFFF) | (Math.round(0x70 * pulse * in) << 24), (heroTint & 0x00FFFFFF) | (Math.round(0x22 * in) << 24), heroTint & 0x00FFFFFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r * 2.5f, p);
        p.setShader(null);

        // The chain: beads from the top of the screen to the medal's ring, following the sway.
        p.setStyle(Paint.Style.FILL);
        float topY = -10 * u, ringY = y - r * 1.08f;
        int beads = 26;
        for (int i = 0; i <= beads; i++) {
            float f = i / (float) beads;
            float bx = cx + sway * f * f, by = topY + (ringY - topY) * f;
            p.setColor(0xFF0C0A09);
            c.drawCircle(bx + 1.5f * u, by + 2 * u, 5.2f * u, p);
            p.setColor(0xFF000000); p.setShader(new RadialGradient(bx - 1.5f * u, by - 1.5f * u, 6 * u, 0xFFB9AEA2, 0xFF4A423D, Shader.TileMode.CLAMP));
            c.drawCircle(bx, by, 4.6f * u, p);
            p.setShader(null);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(7 * u);
        p.setColor(0xFF6E655D);
        c.drawCircle(x, y - r * 1.02f, 15 * u, p);
        p.setStyle(Paint.Style.FILL);

        // The medal itself, turned in depth.
        c.save();
        camera.save();
        camera.setLocation(0, 0, -14f);
        camera.rotateY(turn);
        camera.getMatrix(m);
        camera.restore();
        m.preTranslate(-x, -y);
        m.postTranslate(x, y);
        c.concat(m);

        // Drop shadow on the wall behind.
        p.setColor(0xFF000000); p.setShader(new RadialGradient(x + 18 * u, y + 26 * u, r * 1.25f, 0x99000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawCircle(x + 18 * u, y + 26 * u, r * 1.25f, p);
        // Body: worn steel, lighter where the light falls.
        c.save(); c.translate(x, y); c.scale(r, r);
        p.setColor(0xFF000000); p.setShader(new LinearGradient(-1, -1, 1, 1, new int[]{0xFFCFC5B8, 0xFF7B7168, 0xFF2E2826}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(cog, p);
        c.restore();
        p.setShader(null);
        // A dark seat, a ring in the game's colour, then the picture.
        p.setColor(0xFF161211);
        c.drawCircle(x, y, r * 0.80f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.045f);
        p.setColor(Ui.mix(heroTint, 0xFFFFD9B0, 0.15f));
        c.drawCircle(x, y, r * 0.755f, p);
        p.setStyle(Paint.Style.FILL);
        float pr = r * 0.70f;
        if (heroShader != null && heroPicture != null) {
            m.reset();
            float s = pr * 2f / Math.min(heroPicture.getWidth(), heroPicture.getHeight());
            m.setScale(s, s);
            m.postTranslate(x - heroPicture.getWidth() * s / 2f, y - heroPicture.getHeight() * s / 2f);
            heroShader.setLocalMatrix(m);
            p.setColor(0xFF000000);
            p.setShader(heroShader);
            c.drawCircle(x, y, pr, p);
            p.setShader(null);
        } else {
            p.setColor(0xFF000000); p.setShader(new RadialGradient(x, y - pr * 0.3f, pr * 1.3f, 0xFF3A1A1C, 0xFF140C0C, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, pr, p);
            p.setShader(null);
            Art.omen(c, p, x, y, pr * 0.62f, Ui.mix(Ui.BLOOD, Ui.BLOOD_HOT, 0.35f), 0, 0);
        }
        // The light: a soft band that crosses the face as the medal turns, kept inside its outline.
        clip.rewind();
        clip.addCircle(x, y, r * 0.98f, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        float band = x + (turn / 24f) * r * 0.9f;
        p.setColor(0xFF000000); p.setShader(new LinearGradient(band - r * 0.55f, y - r, band + r * 0.55f, y + r, new int[]{0x00FFFFFF, 0x3DFFFFFF, 0x00FFFFFF}, new float[]{0.2f, 0.5f, 0.8f}, Shader.TileMode.CLAMP));
        c.drawRect(x - r, y - r, x + r, y + r, p);
        p.setShader(null);
        c.restore();
        c.restore();

        // What it is, beneath.
        float ty = cy + r * 1.42f;
        float a = ease((since - 0.7f) / 0.6f);
        // A new achievement on the chain writes itself in again.
        if (heroAt != 0 && !Ui.still()) a = Math.min(a, ease((SystemClock.uptimeMillis() - heroAt) / 280f));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.22f);
        text.setTextSize(22 * u);
        text.setColor(alpha(Ui.ACCENT_TEXT, a));
        c.drawText((heroCaption.isEmpty() ? T.t("Latest unlock") : heroCaption).toUpperCase(java.util.Locale.ROOT), cx, ty, text);
        // As on the unlock card: the display face has letters and digits only, and its '!' reads as a '1' ("Freebaird!"
        // showed "FREEBAIRD1" here, owner, 2026-12-10). A name with anything else in it is set in the plain bold face.
        boolean plainName = !Ui.locust || !heroName.matches("[A-Za-z0-9 ]*");
        text.setTypeface(plainName ? Ui.MEDIUM : Ui.DISPLAY);
        text.setLetterSpacing(plainName ? 0.01f : 0.03f);
        text.setColor(alpha(Ui.TEXT, a));
        float size = plainName ? 50 * u : 54 * u;
        text.setTextSize(size);
        float most = 760 * u, tw = text.measureText(heroName);
        if (tw > most) text.setTextSize(size * most / tw);
        c.drawText(heroName, cx, ty + 62 * u, text);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.04f);
        text.setTextSize(25 * u);
        text.setColor(alpha(Ui.SECOND, a));
        c.drawText(heroLine + (heroScore.isEmpty() ? "" : "  ·  " + heroScore), cx, ty + 106 * u, text);
    }

    /** The service record: the count, the score, and a line for each game. */
    private void record(Canvas c, float w, float h, float u, float since) {
        final boolean tg = tags;
        final ArrayList<Row> rows = tg ? tagRows : this.rows;
        final int unlocked = tg ? tagFound : this.unlocked, total = tg ? tagTotal : this.total;
        float left = w * 0.615f, right = w - 90 * u, top = h * 0.17f;
        float a = ease((since - 0.35f) / 0.6f);
        float count = ease((since - 0.45f) / 1.3f);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.24f);
        text.setTextSize(22 * u);
        text.setColor(alpha(Ui.ACCENT_TEXT, a));
        c.drawText((tg ? T.t("Field recovery") : T.t("Service record")).toUpperCase(java.util.Locale.ROOT), left, top, text);

        text.setTypeface(Ui.DISPLAY);
        text.setLetterSpacing(0.02f);
        text.setTextSize(190 * u);
        text.setColor(alpha(Ui.TEXT, a));
        String big = String.valueOf(Math.round(unlocked * count));
        c.drawText(big, left - 6 * u, top + 190 * u, text);
        float bw = text.measureText(big);
        // "of N" in the plain face: the heading face has no slash.
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.02f);
        text.setTextSize(56 * u);
        text.setColor(alpha(Ui.MUTED, a));
        c.drawText("/ " + total, left + bw + 22 * u, top + 190 * u, text);
        text.setLetterSpacing(0.05f);
        text.setTextSize(30 * u);
        text.setColor(alpha(Ui.SECOND, a));
        c.drawText(tg ? T.t("collectibles found") : T.t("achievements unlocked"), left, top + 246 * u, text);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setTypeface(Ui.DISPLAY);
        text.setLetterSpacing(0.02f);
        text.setTextSize((tg ? 32 : 46) * u);   // "164 TO FIND" is longer than "80 G": smaller, clear of the label
        text.setColor(alpha(Ui.EMBER, a));
        c.drawText(tg ? (total - unlocked == 0 ? T.t("All found") : (total - Math.round(unlocked * count)) + " " + T.t("to find")).toUpperCase(java.util.Locale.ROOT)
                : Math.round(score * count) + " G", right, top + 248 * u, text);

        // A hairline, then the games.
        p.setColor(0xFF000000); p.setShader(new LinearGradient(left, 0, right, 0, alpha(0xFF8A5148, a), 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(left, top + 284 * u, right, top + 286 * u, p);
        p.setShader(null);
        float y = top + 356 * u;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            float ra = ease((since - 0.6f - 0.12f * i) / 0.55f);
            float shift = (1f - ra) * 40 * u;
            String tally = r.played ? r.unlocked + " / " + r.total : T.t("Not played yet");
            text.setTextAlign(Paint.Align.RIGHT);
            text.setTypeface(Ui.MEDIUM);
            text.setLetterSpacing(0.03f);
            text.setTextSize(27 * u);
            text.setColor(alpha(r.played ? Ui.SECOND : Ui.MUTED, ra));
            c.drawText(tally, right, y, text);
            float room = right - left - text.measureText(tally) - 36 * u;
            // The name takes the room the count leaves: a long one is set smaller, never under the numbers.
            String name = r.name.toUpperCase(java.util.Locale.ROOT);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(Ui.DISPLAY);
            text.setTextSize(34 * u);
            float nw = text.measureText(name);
            if (nw > room) text.setTextSize(34 * u * room / nw);
            text.setColor(alpha(Ui.mix(r.played ? Ui.TEXT : Ui.MUTED, Ui.EMBER, hotTint != 0 && r.tint == hotTint ? hot : 0f), ra));
            c.drawText(name, left + shift, y, text);
            // The bar: slanted segments, lit in the game's colour as far as the player has come.
            float bt = y + 20 * u, bh = 15 * u, gap = 5 * u, sw = (right - left - gap * (SEGMENTS - 1)) / SEGMENTS, lean = bh * 0.5f;
            float filled = r.played && r.total > 0 ? r.unlocked / (float) r.total * ease((since - 0.8f - 0.12f * i) / 1.0f) : 0f;
            int on = Math.round(filled * SEGMENTS);
            if (r.unlocked > 0 && filled > 0f) on = Math.max(1, on);
            p.setStyle(Paint.Style.FILL);
            for (int sIx = 0; sIx < SEGMENTS; sIx++) {
                float x = left + shift + sIx * (sw + gap);
                seg.rewind();
                seg.moveTo(x + lean, bt); seg.lineTo(x + sw + lean, bt); seg.lineTo(x + sw, bt + bh); seg.lineTo(x, bt + bh); seg.close();
                p.setColor(alpha(sIx < on - 1 ? Ui.mix(r.tint, 0xFF000000, 0.15f) : sIx == on - 1 ? Ui.mix(r.tint, 0xFFFFE2C0, 0.35f) : 0xFF2A2321, ra));
                c.drawPath(seg, p);
            }
            y += 112 * u;
        }
    }

    // ---- Section 2: the stores ----

    private void storesScene(Canvas c, float w, float h, float u, float t, float since) {
        // The lamp: a shade on a cord, swinging a little, and the pool of light it throws.
        float px = 600 * u, cord = 250 * u;
        float swing = (float) Math.sin(t * 0.8f) * 0.16f;
        float lx = px + (float) Math.sin(swing) * cord, ly = (float) Math.cos(swing) * cord - 20 * u;
        float lampIn = ease(since / 0.8f);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(lx, ly + 330 * u, 760 * u, new int[]{alpha(0x66FFC98A, lampIn), alpha(0x22FF9A5A, lampIn), 0x00000000}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);

        // The shelf.
        float shelfY = 800 * u, left = 70 * u, right = 1130 * u;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000); p.setShader(new LinearGradient(0, shelfY, 0, shelfY + 30 * u, 0xFF4A413B, 0xFF1B1716, Shader.TileMode.CLAMP));
        c.drawRect(left, shelfY, right, shelfY + 30 * u, p);
        p.setColor(0xFF000000); p.setShader(new LinearGradient(0, shelfY + 30 * u, 0, shelfY + 130 * u, 0x99000000, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(left, shelfY + 30 * u, right, shelfY + 130 * u, p);
        p.setShader(null);
        p.setColor(0xFF2A2421);
        for (float bx : new float[]{left + 60 * u, (left + right) / 2f, right - 60 * u}) {
            seg.rewind();
            seg.moveTo(bx - 14 * u, shelfY + 30 * u); seg.lineTo(bx + 14 * u, shelfY + 30 * u); seg.lineTo(bx + 14 * u, shelfY + 60 * u); seg.lineTo(bx - 14 * u, shelfY + 150 * u); seg.close();
            c.drawPath(seg, p);
        }

        // The crates: dropped onto the shelf one after another, lit by how near the lamp hangs.
        float cw = 240 * u, ch = 262 * u, gap = 20 * u, x0 = left + 22 * u;
        for (int i = 0; i < crates.size(); i++) {
            Crate cr = crates.get(i);
            float in = ease((since - 0.15f - 0.13f * i) / 0.55f);
            // The crate the cursor is on, on the lower screen, lifts off the shelf into the light.
            float want = i == hotCrate ? 1f : 0f;
            if (i < lift.length) {
                lift[i] = Ui.still() ? want : lift[i] + (want - lift[i]) * 0.22f;
                if (Math.abs(want - lift[i]) > 0.01f) lifting = true; else lift[i] = want;
            }
            float up = i < lift.length ? lift[i] : 0f;
            float x = x0 + i * (cw + gap), y = shelfY - ch - (1f - in) * 420 * u - up * 22 * u;
            float cx = x + cw / 2f;
            float lightAt = (cx - lx) / (430 * u);
            float light = 0.5f + 0.5f * (float) Math.exp(-lightAt * lightAt);
            float k = (cr.present ? light : light * 0.45f) * (1f + 0.4f * up);
            if (up > 0.01f) {
                p.setColor(0xFF000000); p.setShader(new RadialGradient(cx, y + ch * 0.5f, cw * 0.95f, alpha(0x66FFB36B, up), 0x00FFB36B, Shader.TileMode.CLAMP));
                c.drawCircle(cx, y + ch * 0.5f, cw * 0.95f, p);
                p.setShader(null);
            }
            int a0 = Math.round(255 * Math.min(1f, in * 1.4f));
            // Body.
            p.setColor(0xFF000000); p.setShader(new LinearGradient(x, y, x, y + ch, shade(0xFF5A4E42, k), shade(0xFF2B2520, k), Shader.TileMode.CLAMP));
            p.setAlpha(a0);
            c.drawRect(x, y, x + cw, y + ch, p);
            p.setShader(null);
            // Frame and slats.
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(12 * u);
            p.setColor(alpha(shade(0xFF3A322B, k), a0 / 255f));
            c.drawRect(x + 6 * u, y + 6 * u, x + cw - 6 * u, y + ch - 6 * u, p);
            p.setStrokeWidth(3 * u);
            p.setColor(alpha(shade(0xFF1D1916, k), a0 / 255f));
            c.drawLine(x + 12 * u, y + ch * 0.26f, x + cw - 12 * u, y + ch * 0.26f, p);
            c.drawLine(x + 12 * u, y + ch * 0.74f, x + cw - 12 * u, y + ch * 0.74f, p);
            p.setStyle(Paint.Style.FILL);
            // Corner plates with a rivet each.
            for (int corner = 0; corner < 4; corner++) {
                float ax = corner % 2 == 0 ? x : x + cw - 34 * u, ay = corner < 2 ? y : y + ch - 34 * u;
                p.setColor(alpha(shade(0xFF7A7067, k), a0 / 255f));
                c.drawRect(ax, ay, ax + 34 * u, ay + 34 * u, p);
                p.setColor(alpha(shade(0xFF2A2522, k), a0 / 255f));
                c.drawCircle(ax + 17 * u, ay + 17 * u, 5 * u, p);
            }
            // The game's number, stencilled in its colour; worn where the crate is not there yet.
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Ui.DISPLAY);
            text.setLetterSpacing(0f);
            text.setTextSize(124 * u);
            text.setColor(alpha(cr.present ? Ui.mix(cr.tint, 0xFFFFE2C0, 0.2f * light) : 0xFF4A423C, (cr.present ? 0.92f : 0.6f) * a0 / 255f));
            c.drawText(cr.mark, cx, y + ch * 0.5f + 44 * u, text);
            // Its lamp.
            if (cr.lamp != 0) {
                float beat = 0.7f + 0.3f * (float) Math.sin(t * 2.1f + i);
                p.setColor(alpha(cr.lamp, 0.35f * beat * a0 / 255f));
                c.drawCircle(x + cw - 52 * u, y + 52 * u, 16 * u, p);
                p.setColor(alpha(cr.lamp, a0 / 255f));
                c.drawCircle(x + cw - 52 * u, y + 52 * u, 6.5f * u, p);
            }
            // What it holds, on the strip below the shelf's lip.
            text.setTypeface(Ui.MEDIUM);
            text.setLetterSpacing(0.04f);
            text.setTextSize(27 * u);
            text.setColor(alpha(cr.present ? Ui.TEXT : Ui.MUTED, ease((since - 0.6f - 0.1f * i) / 0.5f)));
            c.drawText(cr.size, cx, shelfY + 84 * u, text);
        }

        // The lamp itself, in front of its light.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4 * u);
        p.setColor(0xFF1A1615);
        c.drawLine(px, -20 * u, lx, ly, p);
        p.setStyle(Paint.Style.FILL);
        c.save();
        c.rotate((float) Math.toDegrees(-swing), lx, ly);
        seg.rewind();
        seg.moveTo(lx - 26 * u, ly); seg.lineTo(lx + 26 * u, ly); seg.lineTo(lx + 74 * u, ly + 58 * u); seg.lineTo(lx - 74 * u, ly + 58 * u); seg.close();
        p.setColor(0xFF000000); p.setShader(new LinearGradient(lx - 74 * u, 0, lx + 74 * u, 0, 0xFF2E2825, 0xFF5A5049, Shader.TileMode.CLAMP));
        c.drawPath(seg, p);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(lx, ly + 62 * u, 60 * u, alpha(0xFFFFE9C4, lampIn), 0x00FFC98A, Shader.TileMode.CLAMP));
        c.drawCircle(lx, ly + 62 * u, 60 * u, p);
        p.setShader(null);
        c.restore();

        // The record of room.
        float rl = w * 0.635f, rr = w - 90 * u, top = h * 0.19f;
        float al = ease((since - 0.35f) / 0.6f);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.24f);
        text.setTextSize(22 * u);
        text.setColor(alpha(Ui.ACCENT_TEXT, al));
        c.drawText(T.t("Stores").toUpperCase(java.util.Locale.ROOT), rl, top, text);
        text.setLetterSpacing(0.01f);
        text.setTextSize(150 * u);
        text.setColor(alpha(Ui.TEXT, al));
        c.drawText(freeText, rl - 6 * u, top + 168 * u, text);
        text.setLetterSpacing(0.05f);
        text.setTextSize(30 * u);
        text.setColor(alpha(Ui.SECOND, al));
        c.drawText(T.t("free of ") + totalText, rl, top + 224 * u, text);
        bar(c, rl, rr, top + 262 * u, 18 * u, usedShare * ease((since - 0.6f) / 1.0f), Ui.BLOOD, al);
        float y = top + 372 * u;
        for (int i = 0; i < crates.size(); i++) {
            Crate cr = crates.get(i);
            float ra = ease((since - 0.6f - 0.12f * i) / 0.55f), shift = (1f - ra) * 40 * u;
            text.setTextAlign(Paint.Align.RIGHT);
            text.setTypeface(Ui.MEDIUM);
            text.setLetterSpacing(0.03f);
            text.setTextSize(27 * u);
            text.setColor(alpha(cr.present ? Ui.SECOND : Ui.MUTED, ra));
            c.drawText(cr.size, rr, y, text);
            float room = rr - rl - text.measureText(cr.size) - 36 * u;
            String name = cr.name.toUpperCase(java.util.Locale.ROOT);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(Ui.DISPLAY);
            text.setTextSize(32 * u);
            float nw = text.measureText(name);
            if (nw > room) text.setTextSize(32 * u * room / nw);
            text.setColor(alpha(Ui.mix(cr.present ? Ui.TEXT : Ui.MUTED, Ui.EMBER, i < lift.length ? lift[i] : 0f), ra));
            c.drawText(name, rl + shift, y, text);
            bar(c, rl + shift, rr, y + 20 * u, 13 * u, cr.present ? cr.bytes / (float) largest * ease((since - 0.8f - 0.12f * i) / 1.0f) : 0f, cr.tint, ra);
            y += 104 * u;
        }
    }

    /** A bar of slanted segments from x0 to x1, lit as far as share. */
    private void bar(Canvas c, float x0, float x1, float top, float bh, float share, int tint, float a) {
        float gap = bh * 0.33f, sw = (x1 - x0 - gap * (SEGMENTS - 1)) / SEGMENTS, lean = bh * 0.5f;
        int on = Math.round(Math.max(0f, Math.min(1f, share)) * SEGMENTS);
        if (share > 0.004f) on = Math.max(1, on);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < SEGMENTS; i++) {
            float x = x0 + i * (sw + gap);
            seg.rewind();
            seg.moveTo(x + lean, top); seg.lineTo(x + sw + lean, top); seg.lineTo(x + sw, top + bh); seg.lineTo(x, top + bh); seg.close();
            p.setColor(alpha(i < on - 1 ? Ui.mix(tint, 0xFF000000, 0.15f) : i == on - 1 ? Ui.mix(tint, 0xFFFFE2C0, 0.35f) : 0xFF2A2321, a));
            c.drawPath(seg, p);
        }
    }

    private static int shade(int color, float k) {
        k = Math.max(0f, Math.min(1.25f, k));
        int r = Math.min(255, Math.round(((color >> 16) & 255) * k)), g = Math.min(255, Math.round(((color >> 8) & 255) * k)), b = Math.min(255, Math.round((color & 255) * k));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ---- Section 3: the mechanism ----

    private void mechanism(Canvas c, float w, float h, float u, float t, float since) {
        // Where each gear sits: the omen's cog, and the others meshed to their parent at a set angle.
        float depth0 = 0f;
        for (int g = 0; g < gears.length; g++) {
            float r = 262 * u * GEAR_TEETH[g] / GEAR_TEETH[0];
            gr[g] = r;
            if (GEAR_PARENT[g] < 0) {
                gx[g] = 560 * u; gy[g] = 520 * u;
                // It creeps (owner, 2026-12-05: "they should sorta creep along - it's gears. tiny bit of horror"):
                // slow, never quite even, all but stopping now and then before it goes on.
                gphi[g] = 0.05f * (t + 1.3f * (float) Math.sin(t * 0.7f)) + kickFrom + KICK * kick();
                depth0 = r * 2.3f / GEAR_TEETH[g];
            } else {
                int par = GEAR_PARENT[g];
                double th = Math.toRadians(GEAR_AT[g]);
                float dist = gr[par] + r - depth0 * 0.92f;
                gx[g] = gx[par] + (float) Math.cos(th) * dist;
                gy[g] = gy[par] + (float) Math.sin(th) * dist;
                float pitch = (float) (Math.PI * 2 / GEAR_TEETH[g]);
                gphi[g] = (float) (th + Math.PI + pitch / 2f - (gphi[par] - th) * GEAR_TEETH[par] / (float) GEAR_TEETH[g]);
            }
        }
        // The red heat behind the works.
        float pulse = 0.82f + 0.18f * (float) Math.sin(t * 0.9f);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(gx[0], gy[0], gr[0] * 2.5f, new int[]{alpha(0x80B01E28, pulse), 0x22701018, 0x00000000}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // Far gears first, the omen's cog last.
        int[] order = {4, 2, 3, 1, 0};
        for (int g : order) gear(c, g, u, ease((since - 0.1f - 0.1f * g) / 0.7f));
        // The omen on its plate: it does not turn with the cog.
        float r0 = gr[0];
        p.setColor(0xFF000000); p.setShader(new RadialGradient(gx[0], gy[0] - r0 * 0.2f, r0 * 0.75f, 0xFF2A1416, 0xFF0E0909, Shader.TileMode.CLAMP));
        c.drawCircle(gx[0], gy[0], r0 * 0.56f, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r0 * 0.02f);
        p.setColor(Ui.mix(Ui.BLOOD, 0xFFFFD9B0, 0.12f));
        c.drawCircle(gx[0], gy[0], r0 * 0.56f, p);
        p.setStyle(Paint.Style.FILL);
        if (focusMark == null) Art.omen(c, p, gx[0], gy[0], r0 * 0.4f, Ui.mix(Ui.BLOOD, Ui.BLOOD_HOT, 0.3f + 0.2f * pulse), 0, 0);
        else {
            // The plate's own mark, struck onto the cog's plate as the train steps.
            float in = kick(), size = r0 * 0.66f * (0.86f + 0.14f * in);
            m.reset();
            m.setScale(size / 100f, size / 100f);
            m.postTranslate(gx[0] - size / 2f, gy[0] - size / 2f);
            turned.rewind();
            focusMark.transform(m, turned);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeJoin(Paint.Join.MITER);
            p.setStrokeWidth(r0 * 0.05f);
            p.setColor(alpha(0xFF000000, 0.5f * in));
            c.save(); c.translate(3 * u, 4 * u); c.drawPath(turned, p); c.restore();
            p.setStrokeWidth(r0 * 0.034f);
            p.setColor(alpha(Ui.mix(Ui.BLOOD, Ui.BLOOD_HOT, 0.45f + 0.3f * pulse), 0.25f + 0.75f * in));
            c.drawPath(turned, p);
            p.setStyle(Paint.Style.FILL);
        }
        // A spark where the two front gears bite, now and then.
        float bite = (float) Math.pow(Math.max(0, Math.sin(t * 2.3f) * Math.sin(t * 0.61f + 1f)), 6);
        if (bite > 0.02f) {
            double th = Math.toRadians(GEAR_AT[1]);
            float sx = gx[0] + (float) Math.cos(th) * (gr[0] - 6 * u), sy = gy[0] + (float) Math.sin(th) * (gr[0] - 6 * u);
            p.setColor(0xFF000000); p.setShader(new RadialGradient(sx, sy, 70 * u, alpha(0xFFFFD9A0, bite), 0x00FF9A5A, Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, 70 * u, p);
            p.setShader(null);
        }
        // The works fall back into the dark on the right, where the setup is written.
        p.setColor(0xFF000000); p.setShader(new LinearGradient(w * 0.5f, 0, w * 0.72f, 0, 0x00070606, 0xEB070606, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    private void gear(Canvas c, int g, float u, float in) {
        float x = gx[g], y = gy[g], r = gr[g];
        float far = g == 0 ? 1f : g == 1 || g == 3 ? 0.82f : 0.6f;    // the back gears sit in shadow
        m.reset();
        m.setScale(r, r);
        m.postRotate((float) Math.toDegrees(gphi[g]));
        m.postTranslate(x, y);
        turned.rewind();
        gears[g].transform(m, turned);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
        // Shadow, body under a fixed light from the upper left, then the dark web inside the rim.
        p.setColor(alpha(0xFF000000, 0.45f * in));
        c.save(); c.translate(10 * u, 14 * u); c.drawPath(turned, p); c.restore();
        p.setColor(0xFF000000); p.setShader(new LinearGradient(x - r, y - r, x + r, y + r, new int[]{shade(0xFF9C9288, far), shade(0xFF544C46, far), shade(0xFF1E1A18, far)}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        p.setAlpha(Math.round(255 * in));
        c.drawPath(turned, p);
        p.setShader(null);
        p.setColor(alpha(shade(0xFF151110, far), in));
        c.drawCircle(x, y, r * 0.78f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.025f);
        p.setColor(alpha(shade(0xFF6A6058, far), in));
        c.drawCircle(x, y, r * 0.79f, p);
        // Spokes that turn with it.
        int spokes = g == 0 ? 0 : 5;
        p.setStrokeWidth(r * 0.13f);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(alpha(shade(0xFF463E39, far), in));
        for (int s = 0; s < spokes; s++) {
            double sa = gphi[g] + Math.PI * 2 * s / spokes;
            c.drawLine(x, y, x + (float) Math.cos(sa) * r * 0.76f, y + (float) Math.sin(sa) * r * 0.76f, p);
        }
        p.setStyle(Paint.Style.FILL);
        // Hub and its bolts.
        if (g != 0) {
            p.setColor(0xFF000000); p.setShader(new RadialGradient(x - r * 0.08f, y - r * 0.08f, r * 0.3f, shade(0xFFB0A69A, far), shade(0xFF3A332F, far), Shader.TileMode.CLAMP));
            p.setAlpha(Math.round(255 * in));
            c.drawCircle(x, y, r * 0.26f, p);
            p.setShader(null);
            p.setColor(alpha(0xFF151211, in));
            for (int b = 0; b < 6; b++) {
                double ba = gphi[g] + Math.PI * 2 * b / 6;
                c.drawCircle(x + (float) Math.cos(ba) * r * 0.16f, y + (float) Math.sin(ba) * r * 0.16f, r * 0.028f, p);
            }
        }
        // Light on the upper-left rim.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * u);
        p.setColor(alpha(0xFFFFFFFF, 0.16f * far * in));
        c.drawArc(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, 195, 80, false, p);
        // And the red of the works below on the other side.
        p.setStrokeWidth(4 * u);
        p.setColor(alpha(Ui.BLOOD_HOT, 0.3f * in));
        c.drawArc(x - r * 0.8f, y - r * 0.8f, x + r * 0.8f, y + r * 0.8f, 25, 85, false, p);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    private void setupPanel(Canvas c, float w, float h, float u, float since) {
        float left = w * 0.635f, right = w - 90 * u, top = h * 0.19f;
        float al = ease((since - 0.35f) / 0.6f);
        // A plate under the cursor writes its own rows in: they come across again each time the cursor moves on.
        if (kickAt != 0 && !Ui.still()) since = Math.min(since, 0.5f + (SystemClock.uptimeMillis() - kickAt) / 1000f * PACE);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.24f);
        text.setTextSize(22 * u);
        text.setColor(alpha(Ui.ACCENT_TEXT, al));
        c.drawText((focusHead != null ? focusHead : T.t("Your setup")).toUpperCase(java.util.Locale.ROOT), left, top, text);
        float y = top + 96 * u;
        for (int i = 0; i < setup.length; i++) {
            if (setup[i][0] == null) continue;
            float ra = ease((since - 0.5f - 0.1f * i) / 0.55f), shift = (1f - ra) * 40 * u;
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(Ui.MEDIUM);
            text.setLetterSpacing(0.14f);
            text.setTextSize(21 * u);
            text.setColor(alpha(Ui.MUTED, ra));
            c.drawText(setup[i][0].toUpperCase(java.util.Locale.ROOT), left + shift, y, text);
            text.setTypeface(Ui.DISPLAY);
            text.setLetterSpacing(0.03f);
            text.setTextSize(50 * u);
            text.setColor(alpha(Ui.TEXT, ra));
            String value = setup[i][1].toUpperCase(java.util.Locale.ROOT);
            // Through the display helper: the Locust face has no full stop (it leaves a gap), so the version read
            // "0 7 0" here; the helper takes the punctuation that face lacks from the plain one.
            Ui.drawDisplay(c, value, left + shift, y + 58 * u, text);
            if (!setup[i][2].isEmpty()) {
                float vw = Ui.measureDisplay(value, text);
                text.setTypeface(Ui.MEDIUM);
                text.setLetterSpacing(0.04f);
                text.setTextSize(27 * u);
                text.setColor(alpha(Ui.SECOND, ra));
                c.drawText(setup[i][2], left + shift + vw + 16 * u, y + 56 * u, text);
            }
            p.setColor(0xFF000000); p.setShader(new LinearGradient(left, 0, right, 0, alpha(0x668A5148, ra), 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(left, y + 82 * u, right, y + 83.5f * u, p);
            p.setShader(null);
            y += 128 * u;
        }
        text.setTypeface(Ui.MEDIUM);
        text.setLetterSpacing(0.04f);
        text.setTextSize(22 * u);
        text.setColor(alpha(Ui.MUTED, ease((since - 1.1f) / 0.6f)));
        text.setTextAlign(Paint.Align.LEFT);
        float fw = text.measureText(setupFoot), most = right - left;
        if (fw > most) text.setTextSize(22 * u * most / fw);
        c.drawText(setupFoot, left, y + 6 * u, text);
    }

    private static int alpha(int color, float a) {
        return (Math.round(((color >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, a))) << 24) | (color & 0x00FFFFFF);
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && section != 0) invalidate();   // the loop stops while hidden; start it again
    }
}
