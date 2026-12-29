// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * The touch controls at a glance, for the walkthrough on a device that will be played on the glass: a phone on its
 * side with the two sticks where the thumbs land, Aim and Fire beside the right one, and the tags on the top edge.
 * The left thumb pushes, then the right one, over and over. Drawn, no art; still when motion is reduced.
 */
final class TouchCard extends View implements Tour.Squeezable {
    private static final long LOOP_MS = 5200;
    private static final int[] HEIGHTS = {210, 176, 146};

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glass = new Path(), tag = new Path();
    private final String move, look, menu;
    private final long t0 = SystemClock.uptimeMillis();
    private Shader screen;
    private int level;

    /** This device will be played on the glass: the touch controls come up by themselves and no controller is connected. */
    static boolean wanted(Context c) {
        if (!org.emergencenative.host.TouchConfig.load(c).available(c)) return false;
        for (int id : android.view.InputDevice.getDeviceIds())
            if (org.emergencenative.host.TouchConfig.pad(android.view.InputDevice.getDevice(id))) return false;
        return true;
    }

    static View build(Context c) {
        TouchCard v = new TouchCard(c);
        v.setTag("wide");   // the walkthrough's upper screen gives it a wide card's width
        return v;
    }

    private TouchCard(Context c) {
        super(c);
        move = T.t("Move").toUpperCase(java.util.Locale.ROOT);
        look = T.t("Look around").toUpperCase(java.util.Locale.ROOT);
        menu = T.t("Panel").toUpperCase(java.util.Locale.ROOT);
        t.setTypeface(Ui.display(c, "", 14, Ui.TEXT).getTypeface());
        t.setTextAlign(Paint.Align.CENTER);
        setContentDescription(T.t("Touch controls: the left thumb moves, the right thumb looks"));
    }

    @Override public void squeeze(int l) { if (l != level) { level = l; requestLayout(); } }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getMode(w) == MeasureSpec.UNSPECIFIED ? Ui.dp(420) : MeasureSpec.getSize(w);
        // A phone's shape, 2:1, as wide as the room and never taller than the level's height.
        setMeasuredDimension(width, Math.min(Ui.dp(HEIGHTS[Math.min(level, 2)]), width / 2));
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float pw = Math.min(w, h * 2f), x = (w - pw) / 2f, in = Ui.dpf(2);
        Plate.outline(glass, x + in, in, x + pw - in, h - in, Ui.dpf(14));
        screen = new LinearGradient(0, 0, 0, h, 0xFF3A1613, 0xFF120B0A, Shader.TileMode.CLAMP);
    }

    /** 0 at rest, up to 1 pushed: one thumb's part of the loop. */
    private static float push(float at, float from, float to) {
        if (at < from || at > to) return 0f;
        return (float) Math.sin(Math.PI * (at - from) / (to - from));
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), pw = Math.min(w, h * 2f), x0 = (w - pw) / 2f;
        p.setStyle(Paint.Style.FILL); p.setShader(screen); c.drawPath(glass, p); p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2)); p.setColor(Ui.BLOOD_HOT); c.drawPath(glass, p);

        // Still: both sticks a little pushed, so they read as sticks.
        float at = Ui.still() ? -1f : ((SystemClock.uptimeMillis() - t0) % LOOP_MS) / (float) LOOP_MS;
        float left = at < 0 ? 0.6f : push(at, 0.04f, 0.46f), right = at < 0 ? 0.6f : push(at, 0.52f, 0.94f);
        float r = h * 0.17f, y = h * 0.60f;
        stick(c, x0 + pw * 0.19f, y, r, left, 0f, -1f, move);
        stick(c, x0 + pw * 0.70f, y, r, right, 1f, 0f, look);

        // Aim and Fire, where the right thumb reaches them.
        button(c, x0 + pw * 0.885f, h * 0.64f, h * 0.115f, true);
        button(c, x0 + pw * 0.885f, h * 0.36f, h * 0.085f, false);

        // The tags on the top edge; the first is the session panel.
        t.setTextSize(h * 0.072f); t.setColor(Ui.TEXT);
        float tw = Math.max(h * 0.40f, t.measureText(menu) + h * 0.12f), th = h * 0.13f, small = h * 0.20f, gap = h * 0.05f;
        float x = x0 + pw / 2f - (tw + 2 * small + 2 * gap) / 2f;
        for (int i = 0; i < 3; i++) {
            float wide = i == 0 ? tw : small;
            Plate.outline(tag, x, Ui.dpf(2), x + wide, Ui.dpf(2) + th, Ui.dpf(5));
            p.setStyle(Paint.Style.FILL); p.setColor(i == 0 ? Ui.BLOOD : 0xFF2C2321); c.drawPath(tag, p);
            if (i == 0) c.drawText(menu, x + wide / 2f, Ui.dpf(2) + th / 2f - (t.ascent() + t.descent()) / 2f, t);
            x += wide + gap;
        }
        if (at >= 0 && isShown()) Ui.nextFrame(this);
    }

    /** A stick's well and its cap, pushed k of the way towards (dx, dy), with the word for it underneath. */
    private void stick(Canvas c, float x, float y, float r, float k, float dx, float dy, String word) {
        p.setStyle(Paint.Style.FILL); p.setColor(0x66000000); c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1.6f));
        p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.35f + 0.65f * k)); c.drawCircle(x, y, r, p);
        float cx = x + dx * r * 0.48f * k, cy = y + dy * r * 0.48f * k;
        p.setStyle(Paint.Style.FILL); p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.22f * k)); c.drawCircle(cx, cy, r * 0.78f, p);
        p.setColor(0xFF574B46); c.drawCircle(cx, cy, r * 0.52f, p);
        p.setColor(0xFF2A2421); c.drawCircle(cx, cy, r * 0.40f, p);
        t.setTextSize(r * 0.44f); t.setColor(k > 0.3f ? Ui.TEXT : Ui.SECOND);
        c.drawText(word, x, y + r * 1.62f, t);
    }

    /** Fire (a filled round with a point in it) or Aim (cross hairs). */
    private void button(Canvas c, float x, float y, float r, boolean fire) {
        p.setStyle(Paint.Style.FILL); p.setColor(fire ? Ui.BLOOD : 0xFF2C2321); c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1.6f)); p.setColor(Ui.TEXT);
        c.drawCircle(x, y, r * 0.42f, p);
        if (fire) { p.setStyle(Paint.Style.FILL); c.drawCircle(x, y, r * 0.16f, p); return; }
        for (int i = 0; i < 4; i++) {
            float ax = i == 0 ? 1 : i == 1 ? -1 : 0, ay = i == 2 ? 1 : i == 3 ? -1 : 0;
            c.drawLine(x + ax * r * 0.30f, y + ay * r * 0.30f, x + ax * r * 0.68f, y + ay * r * 0.68f, p);
        }
    }
}
