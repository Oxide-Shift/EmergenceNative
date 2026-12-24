// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * The small tile in front of an add-on's name. The packages' own pictures are no help (every one of a game's
 * carries the same 64-pixel emblem), so the tile says what the add-on is, drawn here: the number of maps in a map
 * pack, an open book for a story add-on, a key for one that unlocks what is on the disc. Its state shows too:
 * dark when it is not on the device, lit with a check once it is, and a ring that fills while it installs.
 */
final class AddonTile extends View {
    static final int ABSENT = 0, FOUND = 1, WAITING = 2, INSTALLING = 3, INSTALLED = 4;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path(), g = new Path();
    private final RectF r = new RectF();
    private final String what;
    private int state;
    private float progress, shown;
    private final long born = SystemClock.uptimeMillis();

    AddonTile(Context c, String what, int state) { super(c); this.what = what == null ? "" : what; this.state = state; }

    void state(int s) { if (s != state) { state = s; invalidate(); } }
    void progress(float f) { progress = Math.max(0f, Math.min(1f, f)); invalidate(); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cut = Math.min(w, h) * 0.2f;
        boolean in = state == INSTALLED, busy = state == INSTALLING || state == WAITING;
        shape.reset();
        shape.moveTo(cut, 0); shape.lineTo(w, 0); shape.lineTo(w, h - cut); shape.lineTo(w - cut, h); shape.lineTo(0, h); shape.lineTo(0, cut); shape.close();
        // the plate: lit once the add-on is on the device
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, 0, w, h, in ? 0xFF7A1A22 : 0xFF1C1614, in ? 0xFF2A0C0F : 0xFF0E0B0B, Shader.TileMode.CLAMP));
        c.drawPath(shape, p);
        p.setShader(null);
        // what it is
        int ink = in ? Ui.TEXT : state == ABSENT ? 0xFF8C7F75 : Ui.SECOND;
        if (what.equals("story")) book(c, w, h, ink);
        else if (what.equals("key")) key(c, w, h, ink);
        else if (!what.isEmpty() && Character.isDigit(what.charAt(0))) number(c, w, h, ink);
        else plus(c, w, h, ink);
        // the edge: a found copy asks to be noticed, quietly
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dpf(1.2f));
        float pulse = state == FOUND && !Ui.still() ? 0.55f + 0.45f * (float) Math.sin((SystemClock.uptimeMillis() - born) / 520.0) : 1f;
        p.setColor(in ? Ui.alpha(Ui.BLOOD_HOT, 0.55f) : state == FOUND ? Ui.alpha(Ui.BLOOD_HOT, 0.35f + 0.5f * pulse) : 0xFF3B312E);
        c.drawPath(shape, p);
        if (busy) {
            // a ring that fills with the install; while it waits its turn, a short arc goes round
            float rad = Math.min(w, h) * 0.5f - Ui.dpf(3);
            r.set(w / 2f - rad, h / 2f - rad, w / 2f + rad, h / 2f + rad);
            p.setStrokeWidth(Ui.dpf(2.4f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(0x33FFFFFF);
            c.drawOval(r, p);
            p.setColor(Ui.BLOOD_HOT);
            if (state == WAITING) {
                float a = Ui.still() ? 0 : (SystemClock.uptimeMillis() % 1800) / 1800f * 360f;
                c.drawArc(r, a - 90, 46, false, p);
            } else {
                shown += (progress - shown) * 0.18f;
                c.drawArc(r, -90, Math.max(4f, 360f * shown), false, p);
            }
            p.setStrokeCap(Paint.Cap.BUTT);
        }
        if (in) {
            // the check, bottom right, as on a game's cover once it is ready
            float rad = h * 0.2f, cx = w - rad * 1.05f, cy = h - rad * 1.05f;
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.BLOOD_HOT); c.drawCircle(cx, cy, rad, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, rad * 0.26f)); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(0xFFFFFFFF);
            g.reset(); g.moveTo(cx - rad * 0.45f, cy + rad * 0.02f); g.lineTo(cx - rad * 0.1f, cy + rad * 0.36f); g.lineTo(cx + rad * 0.48f, cy - rad * 0.32f);
            c.drawPath(g, p);
            p.setStrokeCap(Paint.Cap.BUTT);
        }
        p.setStyle(Paint.Style.FILL);
        if (!Ui.still() && (state == FOUND || busy)) Ui.nextFrame(this);
    }

    /** A map pack: how many maps, large, over the faint fold lines of a map. */
    private void number(Canvas c, float w, float h, int ink) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1)); p.setColor(Ui.alpha(ink, 0.16f));
        c.save(); c.clipPath(shape);
        c.drawLine(w * 0.36f, 0, w * 0.24f, h, p);
        c.drawLine(w * 0.72f, 0, w * 0.6f, h, p);
        c.drawLine(0, h * 0.62f, w, h * 0.5f, p);
        c.restore();
        p.setStyle(Paint.Style.FILL); p.setColor(ink);
        p.setTypeface(Ui.DISPLAY_PLAIN); p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(h * (what.length() > 1 ? 0.5f : 0.6f));
        Paint.FontMetrics m = p.getFontMetrics();
        c.drawText(what, w / 2f, h / 2f - (m.ascent + m.descent) / 2f, p);
        p.setTypeface(null); p.setTextAlign(Paint.Align.LEFT);
    }

    /** A story add-on: an open book. */
    private void book(Canvas c, float w, float h, int ink) {
        float cx = w / 2f, top = h * 0.3f, bot = h * 0.7f, half = w * 0.3f, dip = h * 0.07f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1.7f)); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(ink);
        g.reset();
        g.moveTo(cx, top + dip); g.lineTo(cx - half, top); g.lineTo(cx - half, bot); g.lineTo(cx, bot + dip); g.close();
        g.moveTo(cx, top + dip); g.lineTo(cx + half, top); g.lineTo(cx + half, bot); g.lineTo(cx, bot + dip);
        c.drawPath(g, p);
        p.setStrokeWidth(Ui.dpf(1)); p.setColor(Ui.alpha(ink, 0.55f));
        for (int i = 1; i <= 2; i++) {
            float y = top + (bot - top) * i / 3f;
            c.drawLine(cx - half * 0.72f, y, cx - half * 0.22f, y + dip * 0.7f, p);
            c.drawLine(cx + half * 0.22f, y + dip * 0.7f, cx + half * 0.72f, y, p);
        }
    }

    /** One that unlocks what the disc already holds: a key. */
    private void key(Canvas c, float w, float h, int ink) {
        float cx = w * 0.36f, cy = h * 0.42f, rad = h * 0.14f;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1.9f)); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(ink);
        c.drawCircle(cx, cy, rad, p);
        float ex = w * 0.74f, ey = h * 0.72f, sx = cx + rad * 0.72f, sy = cy + rad * 0.72f;
        c.drawLine(sx, sy, ex, ey, p);
        // two teeth, square to the shaft
        float dx = (ex - sx), dy = (ey - sy), len = (float) Math.hypot(dx, dy), nx = -dy / len, ny = dx / len, tooth = h * 0.1f;
        for (float t : new float[]{0.62f, 0.86f}) c.drawLine(sx + dx * t, sy + dy * t, sx + dx * t - nx * tooth, sy + dy * t - ny * tooth, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void plus(Canvas c, float w, float h, int ink) {
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2)); p.setColor(ink);
        c.drawLine(w * 0.34f, h / 2f, w * 0.66f, h / 2f, p);
        c.drawLine(w / 2f, h * 0.34f, w / 2f, h * 0.66f, p);
    }
}
