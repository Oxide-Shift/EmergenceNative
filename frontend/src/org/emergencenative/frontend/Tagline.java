// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * A game's tagline, set like the line on a poster: a stroke of blood is dragged across, and the words are
 * stamped onto it one letter after another, each landing a little too big and settling. Then it is still.
 * It plays once each time it appears; nothing moves afterwards.
 */
final class Tagline extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final String words;
    private final boolean own;
    private final char[] marks;
    private final android.graphics.Path markPath = new android.graphics.Path();
    private final android.graphics.Rect markBox = new android.graphics.Rect();
    private final float[] at;
    private final float size, textWidth;
    private long since = -1;

    /** @param sp the size of the letters */
    Tagline(Context c, String words, float sp) {
        super(c);
        // Capitals are the display face's clean cut; a tagline is short enough to carry them.
        String upper = words.toUpperCase(java.util.Locale.ROOT);
        size = Ui.dpf(sp);
        // A translated tagline: accented Latin letters are stamped as the bare letter with its mark painted on;
        // another alphabet takes the plain heavy face. (See Ui.locustText for the same rule in headings.)
        own = Ui.locust && Ui.locustCan(upper);
        ink.setTypeface(own || !Ui.locust ? Ui.DISPLAY : Ui.DISPLAY_PLAIN); ink.setTextSize(size); ink.setColor(Ui.TEXT);
        ink.setLetterSpacing(Ui.locust ? 0.06f : 0.12f);
        ink.setShadowLayer(Ui.dpf(6), 0, Ui.dpf(2), 0xC0000000);
        marks = new char[upper.length()];
        StringBuilder bare = new StringBuilder(upper);
        for (int i = 0; own && i < upper.length(); i++) {
            char[] a = upper.charAt(i) >= 0x80 ? Ui.accented(upper.charAt(i)) : null;
            if (a != null) { bare.setCharAt(i, a[0]); marks[i] = a[1]; }
        }
        this.words = bare.toString();
        at = new float[this.words.length() + 1];
        float x = 0;
        for (int i = 0; i < this.words.length(); i++) {
            at[i] = x;
            boolean plain = own && Ui.plain(this.words.charAt(i));
            if (plain) ink.setTypeface(Ui.MEDIUM);
            x += ink.measureText(this.words, i, i + 1);
            if (plain) ink.setTypeface(Ui.DISPLAY);
        }
        at[this.words.length()] = x;
        textWidth = x;
        setContentDescription(words);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(Math.round(textWidth + size * 2.2f), Math.round(size * 2.5f));
    }

    private boolean forged;
    private RailSwap.Sparks sparks;
    private final int[] here = new int[2], sky = new int[2];
    private long lastSpark = -1;

    /**
     * Comes in the way the game's name does when the game changes (RailSwap.title), not stamped letter by letter:
     * the stroke is dragged in quickly and the words are drawn out of it by the same molten edge, cooling from amber
     * to white with sparks off the edge, a moment ahead of the name so the two read as one (owner, 2026-12-09: the
     * stamped line and the forged name "feel at ends").
     */
    Tagline forged() { forged = true; return this; }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); since = SystemClock.uptimeMillis() + (forged ? 0 : 260); }

    @Override protected void onDetachedFromWindow() {
        if (sparks != null) { sparks.release(); sparks = null; }
        super.onDetachedFromWindow();
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    @Override protected void onDraw(Canvas c) {
        long t = Ui.still() || since < 0 ? 100000 : SystemClock.uptimeMillis() - since;
        float w = getWidth(), h = getHeight(), cy = h * 0.52f;
        if (t < 0) { postInvalidateOnAnimation(); return; }

        // The stroke: dragged in from the left, hard at first, slowing.
        float drag = Ui.OUT.getInterpolation(clamp(t / (forged ? 300f : 420f)));
        Bitmap smear = Grit.smear();
        c.save();
        c.rotate(-2.2f, 0, cy);
        c.clipRect(0, 0, w * drag, h);
        dst.set(-size * 0.5f, cy - size * 1.05f, w, cy + size * 1.05f);
        p.setAlpha(235);
        c.drawBitmap(smear, null, dst, p);
        c.restore();

        // The letters: each one comes down large and tilted and is driven flat.
        float x0 = size * 0.9f, base = cy + size * 0.36f;
        boolean moving = drag < 1f;
        if (forged && !Ui.still()) { if (forge(c, t, x0, base, cy) || moving) postInvalidateOnAnimation(); return; }
        c.save();
        c.rotate(-2.2f, 0, cy);
        for (int i = 0; i < words.length(); i++) {
            char ch = words.charAt(i);
            if (ch == ' ') continue;
            float k = clamp((t - 240 - i * 34f) / 190f);
            if (k <= 0f) { moving = true; continue; }
            if (k < 1f) moving = true;
            float land = Ui.OUT.getInterpolation(k);
            float scale = 2.1f - 1.1f * land, tilt = (1f - land) * ((i & 1) == 0 ? -9f : 7f);
            float cx = x0 + (at[i] + at[i + 1]) / 2f;
            c.save();
            c.rotate(tilt, cx, base - size * 0.35f);
            c.scale(scale, scale, cx, base - size * 0.35f);
            ink.setAlpha(Math.round(255 * Math.min(1f, k * 2.2f)));
            boolean plain = own && Ui.plain(ch);
            if (plain) ink.setTypeface(Ui.MEDIUM);
            c.drawText(words, i, i + 1, x0 + at[i], base, ink);
            if (plain) ink.setTypeface(Ui.DISPLAY);
            if (marks[i] != 0) Ui.drawMark(c, marks[i], x0 + at[i], base, at[i + 1] - at[i], ink, markPath, markBox);
            c.restore();
        }
        c.restore();
        if (moving) postInvalidateOnAnimation();
    }

    private static final android.view.animation.PathInterpolator FORGE = new android.view.animation.PathInterpolator(0.25f, 0.1f, 0.25f, 1f);

    /** The words drawn out by the molten edge (timing as RailSwap.forge). True while it is still moving. */
    private boolean forge(Canvas c, long t, float x0, float base, float cy) {
        float raw = clamp((t - 60) / 720f), k = FORGE.getInterpolation(raw);
        float band = Ui.dpf(22), cool = Ui.dpf(120), tip = Ui.dpf(4);
        float edge = x0 - band + (textWidth + band + cool) * k;
        boolean done = raw >= 1f;
        c.save();
        c.rotate(-2.2f, 0, cy);
        if (!done) {
            c.clipRect(0, 0, edge + tip, getHeight());
            ink.setShader(new android.graphics.LinearGradient(edge - cool, 0, edge + tip, 0,
                    new int[]{Ui.TEXT, 0xFFFFD49A, 0xFFFF6A1E, 0x00FF6A1E},
                    new float[]{0f, (cool - band) / (cool + tip), cool / (cool + tip), 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            float glow = 1f - k * k;
            ink.setShadowLayer(Ui.dpf(6) + Ui.dpf(10) * glow, 0, Ui.dpf(2) * (1f - glow), RailSwap.mix(0xC0000000, 0xD0FF4A10, glow));
        }
        ink.setAlpha(255);
        for (int i = 0; i < words.length(); i++) {
            char ch = words.charAt(i);
            if (ch == ' ') continue;
            boolean plain = own && Ui.plain(ch);
            if (plain) ink.setTypeface(Ui.MEDIUM);
            c.drawText(words, i, i + 1, x0 + at[i], base, ink);
            if (plain) ink.setTypeface(Ui.DISPLAY);
            if (marks[i] != 0) Ui.drawMark(c, marks[i], x0 + at[i], base, at[i + 1] - at[i], ink, markPath, markBox);
        }
        c.restore();
        ink.setShader(null);
        ink.setShadowLayer(Ui.dpf(6), 0, Ui.dpf(2), 0xC0000000);

        // Sparks off the edge while it crosses the words, on the window above everything.
        long now = SystemClock.uptimeMillis();
        if (!done && edge > x0 && edge < x0 + textWidth && isAttachedToWindow()) {
            if (sparks == null) sparks = RailSwap.Sparks.over(this);
            getLocationInWindow(here);
            sparks.sky().getLocationInWindow(sky);
            long dt = lastSpark < 0 ? 16 : now - lastSpark;
            int n = Math.max(1, Math.round(dt / 12f));
            double tilt = Math.toRadians(-2.2);
            for (int i = 0; i < n; i++) {
                float y = base - size * (0.1f + (float) Math.random() * 0.62f);
                float rx = (float) (edge * Math.cos(tilt) - (y - cy) * Math.sin(tilt));
                float ry = (float) (edge * Math.sin(tilt) + (y - cy) * Math.cos(tilt)) + cy;
                sparks.spawn(here[0] - sky[0] + rx, here[1] - sky[1] + ry);
            }
        }
        lastSpark = now;
        if (done && sparks != null) { sparks.release(); sparks = null; }
        return !done;
    }
}
