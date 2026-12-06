// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * The emergence hole: the one piece of scenery behind every screen. Fractured ground, a black aperture lit
 * from below, the shattered rim (the selected title's seal), pointed iron ribs behind it, drifting dust and
 * rising embers. Screens move it with {@link #scene}; it glides there instead of cutting.
 * All original procedural artwork: no game assets.
 */
final class BreachView extends View {
    private static final int EMBERS = 84, DUST = 5, CRACKS = 7;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint add = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final android.graphics.RectF dst = new android.graphics.RectF();
    private final Path path = new Path(), seg = new Path();
    private final PathMeasure measure = new PathMeasure();
    private final Random rnd = new Random(0xE3E26E);

    // Current and target scene. Position in pixels, radius of the aperture in pixels.
    private float cx, cy, rad, tcx = Float.NaN, tcy, trad, power = 1f, tpower = 1f, scrim, tscrim;
    private int kind = Art.TALONS, tint = Ui.BLOOD;
    private boolean quiet, simple;
    private float burst, rise = 1f, crack = 1f, flare;
    private long last, burstAt = -1, introAt = -1;

    // A game's own picture behind everything, when the player's files have provided one (GameArt).
    private Bitmap art, artOld;
    private boolean artOwn, artOldOwn;
    private float artIn = 1f;
    private int artKey = -1;
    private android.graphics.ColorMatrixColorFilter artFilter;
    private final Paint ap = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final android.graphics.ColorMatrixColorFilter BORROWED = new android.graphics.ColorMatrixColorFilter(new float[]{
            0.20f, 0.42f, 0.08f, 0, 0,   0.05f, 0.11f, 0.02f, 0, 0,   0.06f, 0.12f, 0.03f, 0, 0,   0, 0, 0, 1, 0});

    /**
     * The picture behind the scene. A game's own picture takes the whole stage (the hole and the seal step
     * aside; the light, embers and grain stay). A picture borrowed from another game is only a dark red ghost
     * behind the usual scene.
     */
    void backdrop(Bitmap b, boolean own) {
        if (b == art && own == artOwn) return;
        artOld = art; artOldOwn = artOwn;
        art = b; artOwn = own;
        artIn = Ui.still() ? 1f : 0f;
        invalidate();
    }

    /** Lets go of the pictures while a game runs. {@link #backdrop} brings them back. */
    void release() { art = null; artOld = null; artFilter = null; artKey = -1; veil = null; veilKey = -1; }

    // Stage with a rail (design study): the picture keeps to the space above the rail and nothing is drawn over it.
    // 1 = the whole picture fitted inside that space; 2 = the picture across the full width, its foot behind the rail.
    private int railMode;
    private float railTop;
    void rail(int mode, float top) { if (mode != railMode || top != railTop) { railMode = mode; railTop = top; invalidate(); } }

    /**
     * Where the fires are in the picture on show: x, y (fractions of the picture) and a weight, three numbers
     * each. Sparks rise from those places, and a little light flickers there. Null: along the picture's foot.
     */
    private float[] fires;
    private float artS = 1, artX, artY, artW = 1, artH = 1;
    void fires(float[] xyw) { fires = xyw; }
    /** Where the figures stand in the picture (boxes, four numbers each): sparks go out over them. */
    private float[] figures;
    void figures(float[] boxes) { figures = boxes; }

    /** One screen carries its controls over the picture: shade its top and its lower half so they read. */
    private boolean shade;
    private android.graphics.Shader scrimTop, scrimFoot;
    private int scrimH;
    private final Paint sp = new Paint();
    void scrim(boolean on) { if (on != shade) { shade = on; invalidate(); } }

    private void drawArt(Canvas c, Bitmap b, boolean own, float a, float t, int w, int h, boolean live) {
        if (own && railMode > 0 && railTop > 0) {
            float bw = b.getWidth(), bh = b.getHeight();
            float s = railMode == 1 ? Math.min(w / bw, railTop / bh) : Math.max(w / bw, railTop / bh);
            // A slow breath: the picture swells a hair and settles, held by its top edge so no gap ever opens.
            if (railMode == 2) s *= 1.012f + (live ? 0.012f * (float) Math.sin(t * 0.09f) : 0f);
            float x = (w - bw * s) / 2f + (live && railMode == 2 ? (float) Math.sin(t * 0.05f) * w * 0.004f : 0f);
            float y = railMode == 1 ? (railTop - bh * s) / 2f : 0f;
            m.setScale(s, s);
            m.postTranslate(x, y);
            ap.setColorFilter(null);
            ap.setAlpha(Math.round(255 * a));
            c.drawBitmap(b, m, ap);
            if (b == art) { artS = s; artX = x; artY = y; artW = bw; artH = bh; }
            if (shade && b == art) {
                if (scrimTop == null || scrimH != h) {
                    scrimH = h;
                    scrimTop = new android.graphics.LinearGradient(0, 0, 0, h * 0.2f, 0xB80E0A0A, 0x000E0A0A, android.graphics.Shader.TileMode.CLAMP);
                    scrimFoot = new android.graphics.LinearGradient(0, h * 0.3f, 0, h, new int[]{0x000E0A0A, 0x8C0E0A0A, 0xE60E0A0A, 0xF50E0A0A},
                            new float[]{0f, 0.3f, 0.55f, 1f}, android.graphics.Shader.TileMode.CLAMP);
                }
                sp.setShader(scrimTop); c.drawRect(0, 0, w, h * 0.2f, sp);
                sp.setShader(scrimFoot); c.drawRect(0, h * 0.3f, w, h, sp);
            }
            return;
        }
        float s = Math.max(w / (float) b.getWidth(), h / (float) b.getHeight()) * (1.07f + (live ? 0.03f * (float) Math.sin(t * 0.07f) : 0f));
        m.setScale(s, s);
        // A game's own picture is held by its top edge: key art keeps its heads at the top, so the slight zoom
        // and any extra height go off the bottom instead of cutting into them.
        m.postTranslate((w - b.getWidth() * s) / 2f + (live ? (float) Math.sin(t * 0.045f) * w * 0.012f : 0f), own ? 0f : (h - b.getHeight() * s) / 2f);
        if (own) {
            // It develops with the scene's power: nearly dark and grey when an install starts, full when it is done.
            int key = Math.round(100 * Math.max(0f, Math.min(1f, power)));
            if (key != artKey) {
                artKey = key;
                float d = key / 100f, gain = 0.22f + 0.6f * d;
                android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
                cm.setSaturation(0.15f + 0.8f * d);
                android.graphics.ColorMatrix g = new android.graphics.ColorMatrix();
                g.setScale(gain, gain * 0.97f, gain * 0.95f, 1f);
                cm.postConcat(g);
                artFilter = new android.graphics.ColorMatrixColorFilter(cm);
            }
            ap.setColorFilter(artFilter);
            ap.setAlpha(Math.round(255 * a));
        } else {
            // The game's menu backdrop behind a title that has no picture of its own: quiet, under the scene.
            ap.setColorFilter(null);
            ap.setAlpha(Math.round(205 * a));
        }
        c.drawBitmap(b, m, ap);
    }

    private final Path[] cracks = new Path[CRACKS];
    private final float[] crackLen = new float[CRACKS];
    private final Path hole = new Path(), ground = new Path();
    private final float[] ex = new float[EMBERS], ey = new float[EMBERS], evx = new float[EMBERS],
            evy = new float[EMBERS], eage = new float[EMBERS], elife = new float[EMBERS], esize = new float[EMBERS];
    private final float[] dx = new float[DUST], dy = new float[DUST], dr = new float[DUST], dv = new float[DUST];

    private final RadialGradient glow = new RadialGradient(0, 0, 1, new int[]{0xFFFFFFFF, 0x66FFFFFF, 0x1AFFFFFF, 0},
            new float[]{0f, 0.28f, 0.6f, 1f}, Shader.TileMode.CLAMP);
    private final RadialGradient soft = new RadialGradient(0, 0, 1, new int[]{0xFF000000, 0x99000000, 0},
            new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
    private final RadialGradient vignette = new RadialGradient(0, 0, 1, new int[]{0, 0x33000000, 0xD9000000},
            new float[]{0.45f, 0.75f, 1f}, Shader.TileMode.CLAMP);
    private final RadialGradient molten = new RadialGradient(0, -0.1f, 1.1f,
            new int[]{0xFF0A0203, 0xFF1C0608, 0xFF5A1218, 0xFFC92A33, 0xFFFF9A52},
            new float[]{0f, 0.42f, 0.7f, 0.9f, 1f}, Shader.TileMode.CLAMP);
    private final LinearGradient seam = new LinearGradient(-6, 0, 6, 0, new int[]{0, 0xFFE0353F, 0xFFFFA05A, 0xFFE0353F, 0},
            new float[]{0f, 0.36f, 0.5f, 0.64f, 1f}, Shader.TileMode.CLAMP);
    private final LinearGradient side = new LinearGradient(0, 0, 1, 0, new int[]{0xFF100E0E, 0xE6100E0E, 0x00100E0E},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final RadialGradient fade = new RadialGradient(0, 0, 2.9f, new int[]{0xFF000000, 0xFF000000, 0},
            new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP);
    private static final android.graphics.PorterDuffColorFilter EMBERS_LIGHT =
            new android.graphics.PorterDuffColorFilter(0xFFFF6A4A, PorterDuff.Mode.SRC_IN);
    private final LinearGradient shaft = new LinearGradient(0, 0, 0, -6.5f, new int[]{0xD0E0353F, 0x40A52630, 0},
            new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
    private final BitmapShader grain;

    BreachView(Context c) {
        super(c);
        simple = Prefs.get(c).getBoolean(Prefs.SIMPLE_ART, false) || Ui.saver;
        add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        Bitmap noise = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        int[] px = new int[160 * 160];
        Random r = new Random(7);
        for (int i = 0; i < px.length; i++) {
            int v = r.nextInt(100);
            px[i] = v < 50 ? (r.nextInt(46) << 24) : (r.nextInt(30) << 24 | 0xFFE9D8);
        }
        noise.setPixels(px, 0, 160, 0, 0, 160, 160);
        grain = new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        buildGeometry();
        for (int i = 0; i < EMBERS; i++) { spawn(i, false); eage[i] = rnd.nextFloat() * elife[i]; }
        for (int i = 0; i < DUST; i++) {
            dx[i] = (rnd.nextFloat() - 0.5f) * 3.4f; dy[i] = -rnd.nextFloat() * 4f;
            dr[i] = 1.3f + rnd.nextFloat() * 1.4f; dv[i] = 0.05f + rnd.nextFloat() * 0.08f;
        }
    }

    /** Everything is built once in aperture units (radius 1, centre 0,0) and drawn through a transform. */
    private void buildGeometry() {
        Random r = new Random(41);
        for (int i = 0; i < 14; i++) {
            double a = Math.PI * 2 * i / 14 + (r.nextFloat() - 0.5f) * 0.2f;
            float rr = 0.93f + r.nextFloat() * 0.13f;
            float x = (float) Math.cos(a) * rr, y = (float) Math.sin(a) * rr;
            if (i == 0) hole.moveTo(x, y); else hole.lineTo(x, y);
        }
        hole.close();
        for (int i = 0; i < CRACKS; i++) {
            double a = Math.PI * 2 * i / CRACKS + 0.35 + (r.nextFloat() - 0.5f) * 0.5f;
            float len = 0.9f + r.nextFloat() * 1.5f, d = 1.08f;
            Path c = new Path();
            c.moveTo((float) Math.cos(a) * d, (float) Math.sin(a) * d);
            while (d < 1.08f + len) {
                d += 0.2f + r.nextFloat() * 0.34f;
                a += (r.nextFloat() - 0.5f) * 0.5f;
                float x = (float) Math.cos(a) * d, y = (float) Math.sin(a) * d * 0.86f;
                c.lineTo(x, y);
                if (r.nextFloat() < 0.3f) {
                    double b = a + (r.nextBoolean() ? 0.7 : -0.7);
                    float bl = 0.2f + r.nextFloat() * 0.45f;
                    c.lineTo(x + (float) Math.cos(b) * bl, y + (float) Math.sin(b) * bl);
                    c.moveTo(x, y);
                }
            }
            cracks[i] = c;
            measure.setPath(c, false);
            float total = 0;
            do total += measure.getLength(); while (measure.nextContour());
            crackLen[i] = total;
        }
        // Broken ground: a jagged crater lip that heaves up around the hole.
        ground.moveTo(-14, 6);
        float x = -14;
        while (x < 14) {
            float near = Math.max(0f, 1f - Math.abs(x) / 5f);
            ground.lineTo(x, 1.34f - near * 0.34f + (r.nextFloat() - 0.5f) * (0.1f + near * 0.3f));
            x += 0.3f + r.nextFloat() * 0.75f;
        }
        ground.lineTo(14, 6);
        ground.close();
    }

    private void spawn(int i, boolean thrown) {
        double a = rnd.nextFloat() * Math.PI * 2;
        boolean ring = art == null || !artOwn;   // an emblem is on show: start outside its rim
        float d = ring ? 1.12f + rnd.nextFloat() * 0.6f : (float) Math.sqrt(rnd.nextFloat()) * 0.85f;
        ex[i] = (float) Math.cos(a) * d; ey[i] = ring ? (float) Math.sin(a) * d : (float) Math.sin(a) * d * 0.5f + 0.15f;
        evx[i] = (rnd.nextFloat() - 0.5f) * (thrown ? 1.6f : 0.28f) + (ring ? (float) Math.cos(a) * 0.16f : 0f);
        evy[i] = -(thrown ? 0.9f + rnd.nextFloat() * 1.9f : 0.22f + rnd.nextFloat() * 0.6f);
        elife[i] = thrown ? 0.9f + rnd.nextFloat() * 1.3f : 2.4f + rnd.nextFloat() * 4.2f;
        esize[i] = 0.01f + rnd.nextFloat() * rnd.nextFloat() * 0.03f;
        eage[i] = 0;
        if (!ring && railMode > 0 && rad >= 1f && getWidth() > 0) {
            // Over a picture with a rail: sparks come from where the picture burns.
            float px, py;
            if (fires != null && fires.length >= 3) {
                float total = 0;
                for (int k = 2; k < fires.length; k += 3) total += fires[k];
                float pick = rnd.nextFloat() * total;
                int k = 0;
                for (; k + 3 < fires.length; k += 3) { pick -= fires[k + 2]; if (pick <= 0) break; }
                px = artX + (fires[k] + (rnd.nextFloat() - 0.5f) * 0.07f) * artW * artS;
                py = artY + (fires[k + 1] + (rnd.nextFloat() - 0.5f) * 0.05f) * artH * artS;
            } else {
                px = rnd.nextFloat() * getWidth();
                py = railTop + rnd.nextFloat() * rad * 0.2f;
            }
            ex[i] = (px - cx) / rad; ey[i] = (py - cy) / rad;
            evx[i] = (rnd.nextFloat() - 0.5f) * (thrown ? 1.4f : 0.4f) + 0.12f;   // a faint wind from the left
            evy[i] = -(thrown ? 0.8f + rnd.nextFloat() * 1.6f : 0.3f + rnd.nextFloat() * 0.9f);
            // With no map of the picture they stay low, along the rail, and die before they reach a face.
            boolean mapped = fires != null && fires.length >= 3;
            elife[i] = thrown ? 1.2f + rnd.nextFloat() * 1.6f : mapped ? 3f + rnd.nextFloat() * 5f : 1.3f + rnd.nextFloat() * 1.8f;
            esize[i] *= 0.8f;
            return;
        }
        if (ring || thrown || rad < 1f || getWidth() == 0) return;
        // Over a game's own picture: most sparks rise off the bottom edge across the whole width and climb
        // well up the painting; every third one is shed from the emblem's rim on the right.
        float w = getWidth(), h = getHeight();
        if (i % 3 == 0) {
            float or = Math.min(w, h) * 0.2f / rad, oxu = (w * 0.79f - cx) / rad, oyu = (h * 0.46f - cy) / rad;
            float d2 = or * (1.12f + rnd.nextFloat() * 0.5f);
            ex[i] = oxu + (float) Math.cos(a) * d2; ey[i] = oyu + (float) Math.sin(a) * d2;
            evx[i] = (float) Math.cos(a) * 0.2f + (rnd.nextFloat() - 0.5f) * 0.25f;
            evy[i] = -(0.25f + rnd.nextFloat() * 0.7f);
            elife[i] = 2.2f + rnd.nextFloat() * 3.5f;
        } else {
            ex[i] = (rnd.nextFloat() - 0.5f) * w / rad * 1.05f + (w * 0.5f - cx) / rad;
            ey[i] = (h - cy) / rad + rnd.nextFloat() * 0.3f;
            evx[i] = (rnd.nextFloat() - 0.5f) * 0.5f;
            evy[i] = -(0.45f + rnd.nextFloat() * 1.25f);
            elife[i] = 3.5f + rnd.nextFloat() * 5.5f;
            esize[i] *= 1.1f;
        }
    }

    /**
     * @param fx,fy  centre as fractions of this view
     * @param radius aperture radius in dp
     * @param power  0..1 light and activity
     * @param scrim  0..1 dark veil over the left side, for text that sits on the art
     */
    void scene(float fx, float fy, float radius, float power, float scrim, int kind, int tint) {
        float w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        boolean first = Float.isNaN(tcx);
        tcx = fx; tcy = fy; trad = Ui.dpf(radius); tpower = power; tscrim = scrim;
        if (first || Ui.still()) { cx = fx * w; cy = fy * h; rad = trad; this.power = power; this.scrim = scrim; }
        if (kind != this.kind || tint != this.tint) {
            this.kind = kind; this.tint = tint;
            if (!first) erupt();
        }
        invalidate();
    }

    /** The rim blows outward, the core rises out of the hole, embers are thrown. */
    void erupt() {
        if (Ui.still() || quiet) return;
        burstAt = SystemClock.uptimeMillis();
        for (int i = 0; i < EMBERS; i += 2) spawn(i, true);
        invalidate();
    }

    /** First launch: darkness, then the ground splits and the seal comes up. */
    void intro() {
        if (Ui.still()) return;
        introAt = SystemClock.uptimeMillis();
        invalidate();
    }

    /** Lower-screen idle state: dim, completely static, nothing redraws. */
    void quiet(boolean on) { quiet = on; invalidate(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (!Float.isNaN(tcx)) { cx = tcx * w; cy = tcy * h; rad = trad; }
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        boolean live = !Ui.still() && !quiet;
        float t = live ? (now % 3600000L) / 1000f : 0f;

        if (!Float.isNaN(tcx)) {
            float k = 1f - (float) Math.exp(-dt * 5.5f);
            cx += (tcx * w - cx) * k; cy += (tcy * h - cy) * k; rad += (trad - rad) * k;
            power += (tpower - power) * k; scrim += (tscrim - scrim) * k;
        }
        float intro = 1f;
        if (introAt >= 0) {
            intro = Math.min(1f, (now - introAt) / 1500f);
            crack = Ui.OUT.getInterpolation(Math.min(1f, intro * 1.25f));
            rise = Ui.OUT.getInterpolation(Math.max(0f, intro * 1.6f - 0.6f));
            burst = (1f - Ui.OUT.getInterpolation(Math.min(1f, intro * 1.4f))) * 1.5f;
            flare = (float) Math.sin(Math.min(1f, intro * 1.2f) * Math.PI) * 0.9f;
            if (intro >= 1f) { introAt = -1; crack = 1; rise = 1; burst = 0; flare = 0; }
        } else if (burstAt >= 0) {
            float b = Math.min(1f, (now - burstAt) / 720f);
            // Out fast (first 22%), back heavy.
            burst = b < 0.22f ? Ui.OUT.getInterpolation(b / 0.22f) : 1f - Ui.INOUT.getInterpolation((b - 0.22f) / 0.78f);
            rise = Ui.OUT.getInterpolation(Math.max(0f, b * 1.5f - 0.3f));
            flare = (1f - b) * 0.8f;
            if (b >= 1f) { burstAt = -1; burst = 0; rise = 1; flare = 0; }
        }
        float pulse = live ? 0.86f + 0.14f * (float) Math.sin(t * 1.25f) * (float) Math.sin(t * 0.37f + 1f) : 0.9f;
        float light = Math.min(1.6f, power * pulse * Math.min(1f, intro * 2f) + flare);
        float dim = quiet ? 0.32f : 1f;

        c.drawColor(quiet ? 0xFF000000 : Ui.BG);

        boolean picture = art != null && artOwn && !quiet;
        if (!quiet && (art != null || artOld != null)) {
            artIn = Math.min(1f, artIn + dt / 0.7f);
            float up = Math.min(1f, intro * 1.4f);
            if (artOld != null && artIn < 1f) drawArt(c, artOld, artOldOwn, (1f - artIn) * up, t, w, h, live);
            else artOld = null;
            if (art != null) drawArt(c, art, artOwn, artIn * up, t, w, h, live);
        }

        // Light pouring out of the ground.
        if (!quiet && !(picture && railMode > 0)) {
            m.setScale(rad * 5.2f, rad * 4.4f); m.postTranslate(cx, cy);
            glow.setLocalMatrix(m);
            p.setShader(glow); p.setColorFilter(null); p.setColor(Ui.BLOOD_HOT); p.setAlpha(Math.round(150 * Math.min(1.3f, light)));
            tintPaint(p, Ui.BLOOD_HOT);
            c.drawRect(0, 0, w, h, p);
            p.setColorFilter(null); p.setShader(null);
        }

        if (!picture) {
        c.save();
        c.translate(cx, cy);
        c.scale(rad, rad);

        // A column of red light standing in the dust above the hole.
        if (!quiet) {
            path.rewind();
            path.moveTo(-0.95f, 0); path.lineTo(-2.3f, -7.5f); path.lineTo(2.3f, -7.5f); path.lineTo(0.95f, 0); path.close();
            add.setShader(shaft); add.setAlpha(Math.round(120 * Math.min(1.2f, light)));
            c.drawPath(path, add);
            add.setShader(null); add.setAlpha(255);
        }

        // Pointed iron ribs standing behind the hole.
        if (!quiet) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.MITER); p.setStrokeCap(Paint.Cap.BUTT);
            for (int i = 2; i >= 0; i--) {
                float hw = 1.5f + i * 0.92f, top = -3.1f - i * 1.5f, shoulder = -1.2f - i * 0.75f;
                path.rewind();
                path.moveTo(-hw, 8); path.lineTo(-hw, shoulder); path.lineTo(0, top);
                path.lineTo(hw, shoulder); path.lineTo(hw, 8);
                p.setStrokeWidth(0.3f - i * 0.045f);
                p.setColor(Ui.mix(0xFF231B1A, Ui.CLOT, 0.3f + 0.3f * Math.min(1f, light) / (i + 1)));
                p.setAlpha(Math.round((245 - i * 50) * Math.min(1f, power + 0.25f)));
                c.drawPath(path, p);
                p.setStrokeWidth(0.03f);
                p.setColor(Ui.alpha(Ui.mix(Ui.DIVIDER, Ui.BLOOD_HOT, 0.55f), (0.8f - i * 0.2f) * Math.min(1f, light)));
                c.save(); c.translate(0.11f - i * 0.02f, 0); c.drawPath(path, p); c.restore();
            }
            p.setStyle(Paint.Style.FILL);
        }

        // Dust hanging in the light.
        if (live && !simple) {
            p.setShader(soft);
            for (int i = 0; i < DUST; i++) {
                dy[i] -= dv[i] * dt * 3f;
                if (dy[i] < -5.2f) { dy[i] = 0.4f; dx[i] = (rnd.nextFloat() - 0.5f) * 3.4f; }
                float fade = Math.min(1f, (dy[i] + 5.2f) / 1.6f) * Math.min(1f, (0.9f - dy[i]) / 1.2f);
                m.setScale(dr[i], dr[i] * 0.8f); m.postTranslate(dx[i] + (float) Math.sin(t * 0.21f + i) * 0.35f, dy[i]);
                soft.setLocalMatrix(m);
                p.setAlpha(Math.round(120 * Math.max(0f, fade)));
                c.drawRect(-9, -9, 9, 5, p);
            }
            p.setShader(null); p.setAlpha(255);
        }

        // Broken ground and its hot seam.
        if (!quiet) {
            p.setStyle(Paint.Style.FILL); p.setColor(0xFF0A0808);
            c.drawPath(ground, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.05f); p.setShader(seam);
            p.setAlpha(Math.round(200 * Math.min(1f, light)));
            c.drawPath(ground, p);
            p.setShader(null); p.setStyle(Paint.Style.FILL);
        }

        // Fractures running out from the rim: a black split with a red vein in it.
        if (!quiet) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.MITER);
            for (int i = 0; i < CRACKS; i++) {
                seg.rewind();
                measure.setPath(cracks[i], false);
                float remaining = crackLen[i] * crack;
                do {
                    float l = measure.getLength();
                    if (remaining <= 0) break;
                    measure.getSegment(0, Math.min(l, remaining), seg, true);
                    remaining -= l;
                } while (measure.nextContour());
                p.setShader(fade);
                p.setStrokeWidth(0.1f); p.setColor(0xFF050404);
                c.drawPath(seg, p);
                float vein = live ? 0.55f + 0.45f * (float) Math.sin(t * 0.9f + i * 1.7f) : 0.7f;
                p.setColorFilter(HOT);
                p.setStrokeWidth(0.11f); p.setAlpha(Math.round(70 * vein * Math.min(1f, light)));
                c.drawPath(seg, p);
                p.setColorFilter(EMBERS_LIGHT);
                p.setStrokeWidth(0.032f); p.setAlpha(Math.round(235 * vein * Math.min(1f, light)));
                c.drawPath(seg, p);
                p.setColorFilter(null); p.setAlpha(255);
            }
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
        }

        // The aperture, lit from far below.
        p.setColor(0xFF000000);
        c.drawPath(hole, p);
        if (!quiet) {
            c.save();
            c.clipPath(hole);
            p.setShader(molten); p.setAlpha(Math.round(120 * Math.min(1f, 0.25f + 0.6f * light)));
            c.drawRect(-1.2f, -1.2f, 1.2f, 1.2f, p);
            p.setShader(null); p.setAlpha(255);
            c.restore();
        }
        c.restore();

        // The shattered rim and what rises through it.
        float grow = 1f + 0.16f * burst, shown = Math.min(1f, rise * 1.3f);
        if (!quiet && !simple) {
            // Blood thrown against the wall behind the emblem; it lands a beat before the emblem does.
            android.graphics.Bitmap sp = Grit.splatter();
            float half = rad * 2.55f * (0.9f + 0.1f * shown + 0.1f * burst);
            dst.set(cx - half, cy - half * 0.84f, cx + half, cy + half * 1.16f);
            p.setAlpha(Math.round(225 * Math.min(1f, intro * 2.2f)));
            p.setFilterBitmap(true);
            c.drawBitmap(sp, null, dst, p);
            p.setAlpha(255);
        }
        embers(c, t, dt, light, live);
        int omen = quiet ? 0xFF4A1A1F : Ui.mix(0xFFC2202C, 0xFFF0303C, 0.5f * Math.min(1f, light));
        float hoverY = live ? (float) Math.sin(t * 1.05f) * rad * 0.045f : 0f;
        c.save();
        if (live) c.rotate((float) Math.sin(t * 0.62f + 1f) * 1.1f, cx, cy);
        c.scale(grow, grow, cx, cy);
        c.translate(0, (1f - rise) * rad * 0.18f + hoverY);
        Art.omen(c, p, cx, cy, rad * 1.12f, Ui.alpha(omen, quiet ? 1f : shown), Ui.alpha(0xFF160405, shown), quiet ? 0 : rad * 0.07f);
        c.restore();
        if (!quiet && kind != Art.TALONS && Ui.locust) {
            // The title's number, stamped over the cog like the game logos carry it.
            String n = kind == Art.I ? "1" : kind == Art.II ? "2" : kind == Art.III ? "3" : "j";
            p.setTypeface(Ui.DISPLAY); p.setTextSize(rad * 0.8f); p.setTextAlign(Paint.Align.CENTER);
            float nx = cx + rad * 1.0f, ny = cy + rad * 1.22f + (1f - rise) * rad * 0.4f + hoverY;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(rad * 0.1f); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(Ui.alpha(0xFF0A0606, shown));
            c.drawText(n, nx, ny, p);
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.alpha(Ui.TEXT, shown));
            c.drawText(n, nx, ny, p);
            p.setTextAlign(Paint.Align.LEFT); p.setTypeface(null);
        }

        }

        if (picture && railMode == 0) {
            embers(c, t, dt, light, live);
            pictureOmen(c, w, h, t, light, intro, live);
        } else if (picture) {
            // Firelight: where the picture burns, a soft glow that wavers, and on a change of game a flash of it.
            if (live && fires != null && !simple) {
                add.setShader(glow); add.setColorFilter(HOT);
                for (int k = 0; k + 2 < fires.length; k += 3) {
                    float fx2 = artX + fires[k] * artW * artS, fy2 = artY + fires[k + 1] * artH * artS, fr = rad * (1.5f + fires[k + 2]);
                    float flick = 0.5f + 0.3f * (float) Math.sin(t * 2.3f + k * 1.7f) * (float) Math.sin(t * 0.83f + k) + 0.2f * (float) Math.sin(t * 6.1f + k * 3.1f);
                    m.setScale(fr, fr); m.postTranslate(fx2, fy2);
                    glow.setLocalMatrix(m);
                    add.setAlpha(Math.round(Math.min(255, (26 + 110 * flare) * flick * fires[k + 2] * artIn)));
                    c.drawRect(fx2 - fr, fy2 - fr, fx2 + fr, fy2 + fr, add);
                }
                add.setShader(null); add.setColorFilter(null); add.setAlpha(255);
            }
            embers(c, t, dt, light, live);
        }

        // Veil for text on the left, vignette, film grain. While nothing about them is changing they are one
        // picture, drawn once and reused: four full-screen passes a frame become one.
        boolean settled = !quiet && Math.abs(tscrim - scrim) < 0.004f && w > 0 && h > 0;
        if (settled) {
            int key = Math.round(scrim * 250) * 2 + (simple ? 1 : 0);
            if (veil == null || veil.getWidth() != w / 2 || veil.getHeight() != h / 2 || veilKey != key) {
                if (veil == null || veil.getWidth() != w / 2 || veil.getHeight() != h / 2)
                    veil = Bitmap.createBitmap(Math.max(1, w / 2), Math.max(1, h / 2), Bitmap.Config.ARGB_8888);
                veil.eraseColor(0);
                Canvas vc = new Canvas(veil);
                vc.scale(0.5f, 0.5f);
                veils(vc, w, h, false);
                veilKey = key;
            }
            dst.set(0, 0, w, h);
            p.setShader(null); p.setColorFilter(null); p.setAlpha(255); p.setFilterBitmap(true);
            c.drawBitmap(veil, null, dst, p);
            // Grain is the one part that must stay sharp: it is laid over at full size.
            if (!simple) { p.setShader(grain); p.setAlpha(150); c.drawRect(0, 0, w, h, p); p.setShader(null); p.setAlpha(255); }
        } else veils(c, w, h, true);
        schedule(live, w, h);
    }

    // A timer drifts against the display and makes slow motion judder. Counting the display's own frames and
    // drawing on every second or fourth one keeps the steps exactly even.
    private int skip;
    private boolean pacing;
    private final android.view.Choreographer.FrameCallback pace = new android.view.Choreographer.FrameCallback() {
        @Override public void doFrame(long nanos) {
            // This runs at the start of a display frame; drawing now would land in that same frame.
            if (skip-- > 0 && isAttachedToWindow()) { android.view.Choreographer.getInstance().postFrameCallback(this); return; }
            pacing = false;
            invalidate();
        }
    };

    private Bitmap veil;
    private int veilKey = -1;

    private void veils(Canvas c, int w, int h, boolean withGrain) {
        if (scrim > 0.01f) {
            m.setScale(w * 0.72f, 1); side.setLocalMatrix(m);
            p.setShader(side); p.setAlpha(Math.round(255 * scrim));
            c.drawRect(0, 0, w * 0.72f, h, p);
            p.setAlpha(255);
        }
        if (!quiet) {
            m.setScale(w * 0.78f, h * 0.9f); m.postTranslate(w * 0.5f, h * 0.48f);
            vignette.setLocalMatrix(m);
            p.setShader(vignette);
            c.drawRect(0, 0, w, h, p);
            if (!simple) {
                if (withGrain) { p.setShader(grain); p.setAlpha(150); c.drawRect(0, 0, w, h, p); }
                p.setShader(Grit.scratches()); p.setAlpha(120);
                c.drawRect(0, 0, w, h, p);
            }
            p.setShader(null); p.setAlpha(255);
        }
    }

    private void schedule(boolean live, int w, int h) {
        // Ambient motion (embers, the hover, the picture's drift) is drawn at the rate the player chose (30 frames a second unless
        // changed; 15 at most on battery saver). Full rate is kept for the moments that need it: the intro, a landing blow, a scene change.
        if (live) {
            boolean busy = introAt >= 0 || burstAt >= 0 || artIn < 1f || Float.isNaN(tcx)
                    || Math.abs(tcx * w - cx) > 1f || Math.abs(tcy * h - cy) > 1f || Math.abs(trad - rad) > 0.5f
                    || Math.abs(tpower - power) > 0.01f || Math.abs(tscrim - scrim) > 0.01f;
            int rate = Ui.ambient();
            // Left alone for minutes: hold the picture until someone comes back. Never mid-change, though: a
            // picture fading in or an intro under way runs to its end first, or the hold would be a blank screen.
            if (rate <= 0 && !busy) return;
            android.view.Display d = getDisplay();
            float hz = d == null ? 60f : d.getRefreshRate();
            skip = busy ? 0 : Math.max(0, Math.round(hz / rate) - 1);
            if (skip == 0) postInvalidateOnAnimation();
            else if (!pacing) { pacing = true; android.view.Choreographer.getInstance().postFrameCallback(pace); }
        }
    }

    /**
     * The emblem over a game's own picture, on the right where the picture has room: a pool of shadow and a red
     * halo to lift it off the painting, blood behind it, and a slow hover.
     * It lands with the same blow as on the plain scene when the game changes.
     */
    private void pictureOmen(Canvas c, int w, int h, float t, float light, float intro, boolean live) {
        float r = Math.min(w, h) * 0.2f;
        float ox = w * 0.79f - (live ? (float) Math.sin(t * 0.045f) * w * 0.004f : 0f);
        // It hovers: a slow rise and fall with a trace of tilt, the way a launcher floats its logos.
        float hover = live ? (float) Math.sin(t * 1.05f) : 0f, tilt = live ? (float) Math.sin(t * 0.62f + 1f) * 1.1f : 0f;
        float oy = h * 0.46f + hover * r * 0.045f;
        float shown = Math.min(1f, rise * 1.3f) * Math.min(1f, intro * 1.6f) * (0.3f + 0.7f * Math.min(1f, power));
        if (shown <= 0.01f) return;
        float grow = 1f + 0.18f * burst + (live ? 0.012f * (float) Math.sin(t * 0.8f) : 0f);

        // Shadow pooled behind it, so it reads on any painting.
        // The shadow stays where it is and thins a little as the emblem lifts away from it.
        float sy = h * 0.46f + r * 0.1f;
        m.setScale(r * 2.7f, r * 2.7f); m.postTranslate(ox, sy);
        soft.setLocalMatrix(m);
        p.setColorFilter(null); p.setShader(soft); p.setAlpha(Math.round((178 + 14 * hover) * shown));
        c.drawRect(ox - r * 2.7f, sy - r * 2.7f, ox + r * 2.7f, sy + r * 2.7f, p);
        // A red halo that breathes with the scene's light.
        m.setScale(r * 2.3f, r * 2.3f); m.postTranslate(ox, oy);
        glow.setLocalMatrix(m);
        add.setShader(glow); add.setColorFilter(HOT); add.setAlpha(Math.round(70 * Math.min(1.3f, light) * shown));
        c.drawRect(ox - r * 2.3f, oy - r * 2.3f, ox + r * 2.3f, oy + r * 2.3f, add);
        add.setShader(null); add.setColorFilter(null); add.setAlpha(255);
        p.setShader(null);

        if (!simple) {
            float half = r * 2.35f * (0.9f + 0.1f * Math.min(1f, rise * 1.3f) + 0.1f * burst);
            dst.set(ox - half, oy - half * 0.84f, ox + half, oy + half * 1.16f);
            p.setAlpha(Math.round(215 * Math.min(1f, intro * 2.2f) * (0.3f + 0.7f * Math.min(1f, power))));
            p.setFilterBitmap(true);
            c.drawBitmap(Grit.splatter(), null, dst, p);
            p.setAlpha(255);
        }

        int red = Ui.mix(0xFFC2202C, 0xFFF0303C, 0.5f * Math.min(1f, light));
        c.save();
        c.rotate(tilt, ox, oy);
        c.scale(grow, grow, ox, oy);
        c.translate(0, (1f - rise) * r * 0.18f);
        Art.omen(c, p, ox, oy, r * 1.08f, Ui.alpha(red, shown), Ui.alpha(0xFF160405, shown), r * 0.07f);
        c.restore();

        if (kind != Art.TALONS && Ui.locust) {
            String n = kind == Art.I ? "1" : kind == Art.II ? "2" : kind == Art.III ? "3" : "j";
            p.setTypeface(Ui.DISPLAY); p.setTextSize(r * 0.8f); p.setTextAlign(Paint.Align.CENTER);
            float nx = ox + r * 1.0f, ny = oy + r * 1.22f + (1f - rise) * r * 0.4f;   // rides the hover with the emblem
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.1f); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(Ui.alpha(0xFF0A0606, shown));
            c.drawText(n, nx, ny, p);
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.alpha(Ui.TEXT, shown));
            c.drawText(n, nx, ny, p);
            p.setTextAlign(Paint.Align.LEFT); p.setTypeface(null);
        }
    }
    /** Sparks. Around the emblem, never across it: they are drawn before it and start outside its rim. */
    private void embers(Canvas c, float t, float dt, float light, boolean live) {
        if (live) {
            add.setStyle(Paint.Style.FILL);
            for (int i = 0; i < EMBERS; i++) {
                if (simple && (i & 3) != 0) continue;
                eage[i] += dt;
                if (eage[i] > elife[i]) spawn(i, false);
                float life = eage[i] / elife[i];
                evx[i] += (float) Math.sin(t * 1.3f + i) * 0.5f * dt;
                evy[i] *= 1f - 0.25f * dt;
                ex[i] += evx[i] * dt; ey[i] += evy[i] * dt;
                float a = Math.min(1f, life * 6f) * (1f - life) * (0.6f + 0.4f * (float) Math.sin(t * 9f + i * 2.4f));
                add.setColor(Ui.alpha(Ui.mix(Ui.EMBER, Ui.BLOOD_HOT, Math.min(1f, life * 1.5f)), a * Math.min(1f, light + 0.2f)));
                // Over a painting a spark needs more body than over the dark scene to be seen at all.
                boolean over = art != null && artOwn;
                float px = cx + ex[i] * rad, py = cy + ey[i] * rad, s = esize[i] * rad * (over ? 1.25f : 1f);
                if (figures != null && railMode > 0 && over) {
                    // Out over a figure: the spark fades as it nears the box and is not drawn inside it.
                    float fx = (px - artX) / (artW * artS), fy = (py - artY) / (artH * artS), keep = 1f;
                    for (int k = 0; k + 3 < figures.length && keep > 0f; k += 4) {
                        float out = Math.max(Math.max(figures[k] - fx, fx - figures[k + 2]), Math.max(figures[k + 1] - fy, fy - figures[k + 3]));
                        keep = Math.min(keep, out / 0.03f);
                    }
                    if (keep <= 0.02f) continue;
                    add.setAlpha(Math.round(add.getAlpha() * Math.min(1f, keep)));
                }
                // A streak from where it was last frame to where it is now: the eye joins the steps up.
                float back = Math.min(0.09f, Math.max(dt, 0.016f)) * rad;
                add.setStrokeWidth(s * 2f); add.setStrokeCap(Paint.Cap.ROUND); add.setStyle(Paint.Style.STROKE);
                c.drawLine(px - evx[i] * back, py - evy[i] * back, px, py, add);
                add.setStyle(Paint.Style.FILL);
                add.setAlpha(add.getAlpha() / (over ? 3 : 4));
                c.drawCircle(px, py, s * 2.4f, add);
            }
        }
    }

    private static final android.graphics.PorterDuffColorFilter HOT =
            new android.graphics.PorterDuffColorFilter(Ui.BLOOD_HOT, PorterDuff.Mode.SRC_IN);

    private static void tintPaint(Paint p, int color) { p.setColorFilter(HOT); }
}
