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

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); since = SystemClock.uptimeMillis() + 260; }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    @Override protected void onDraw(Canvas c) {
        long t = Ui.still() || since < 0 ? 100000 : SystemClock.uptimeMillis() - since;
        float w = getWidth(), h = getHeight(), cy = h * 0.52f;
        if (t < 0) { postInvalidateOnAnimation(); return; }

        // The stroke: dragged in from the left, hard at first, slowing.
        float drag = Ui.OUT.getInterpolation(clamp(t / 420f));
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
}
