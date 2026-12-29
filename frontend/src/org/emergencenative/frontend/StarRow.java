// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * One question with five stars (the feedback form). A tap or a drag sets them; on a controller left and right do, and
 * A adds one. The stars light up one after another with a small jump. 0 is "not answered".
 */
final class StarRow extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path star = new Path();
    private final String label;
    private final java.util.function.IntConsumer changed;
    private int value, from;
    private float t = 1f;   // 0 as the value changes, 1 once it has settled
    private ValueAnimator run;

    StarRow(Context c, String label, java.util.function.IntConsumer changed) {
        super(c);
        this.label = label;
        this.changed = changed;
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        text.setTypeface(Ui.MEDIUM);
        text.setColor(Ui.TEXT);
        for (int i = 0; i < 10; i++) {   // a five-pointed star round 0,0 with a radius of 1
            double a = -Math.PI / 2 + i * Math.PI / 5, r = i % 2 == 0 ? 1 : 0.45;
            float x = (float) (Math.cos(a) * r), y = (float) (Math.sin(a) * r);
            if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
        }
        star.close();
        describe();
    }

    int value() { return value; }

    private void describe() { setContentDescription(label + ", " + (value == 0 ? T.t("Not rated yet") : value + " / 5")); }

    private void set(int to) {
        to = Math.max(1, Math.min(5, to));
        if (to == value) return;
        from = value;
        value = to;
        describe();
        UiFeedback.dialed(getContext());
        if (run != null) run.cancel();
        if (Ui.still()) t = 1f;
        else {
            t = 0f;
            run = ValueAnimator.ofFloat(0f, 1f);
            run.setDuration(420);
            run.setInterpolator(new android.view.animation.LinearInterpolator());
            run.addUpdateListener(a -> { t = (Float) a.getAnimatedValue(); invalidate(); });
            run.start();
        }
        invalidate();
        if (changed != null) changed.accept(value);
    }

    private boolean narrow() { return getWidth() < Ui.dp(430); }   // half of the two-column form
    private float size() { return Ui.dpf(narrow() ? 12.5f : 15); }
    private float pitch() { return Ui.dpf(narrow() ? 30 : 37); }
    private float firstX() { return getWidth() - Ui.dpf(16) - size() - pitch() * 4; }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(48)); }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && value > 1) { set(value - 1); return true; }
        // Past the last star, right moves on to what is beside the row.
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT && value < 5) { set(value + 1); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (e.getRepeatCount() == 0) set(value % 5 + 1);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(e.getX() > firstX() - pitch());
        if (e.getX() > firstX() - pitch() * 0.7f && (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE))
            set(Math.round((e.getX() - firstX()) / pitch()) + 1);
        return true;
    }

    private static float back(float x) { float s = 1.9f, y = x - 1; return y * y * ((s + 1) * y + s) + 1; }   // past the end and back

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cy = h / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(isFocused() ? 0xFF2A1F1D : 0xFF1A1413);
        c.drawRect(0, 0, w, h, p);
        if (isFocused()) { p.setColor(Ui.BLOOD_HOT); c.drawRect(0, 0, Ui.dpf(3), h, p); }
        float room = firstX() - size() - Ui.dpf(28);
        text.setTextSize(Ui.dpf(15.5f));
        float need = text.measureText(label);
        if (need > room) text.setTextSize(Math.max(Ui.dpf(10.5f), Ui.dpf(15.5f) * room / need));
        c.drawText(label, Ui.dpf(16), cy + text.getTextSize() * 0.36f, text);
        for (int i = 0; i < 5; i++) {
            float x = firstX() + i * pitch(), r = size();
            p.setColor(0xFF372C29);
            draw(c, x, cy, r);
            if (i >= value) continue;
            // the ones that are new come in one after another
            float k = i < from ? 1f : Math.max(0f, Math.min(1f, (t - (i - from) * 0.12f) / 0.45f));
            if (k <= 0f) continue;
            float size = r * (i < from ? 1f : Math.max(0f, back(k)));
            if (k < 1f) { p.setColor(Math.round(120 * (1 - k)) << 24 | 0xE0353F); c.drawCircle(x, cy, r * (0.9f + k * 0.9f), p); }
            p.setColor(0x33E0353F);
            draw(c, x, cy, size * 1.28f);
            p.setColor(Ui.BLOOD_HOT);
            draw(c, x, cy, size);
        }
    }

    private void draw(Canvas c, float x, float y, float r) {
        c.save();
        c.translate(x, y + r * 0.06f);
        c.scale(r, r);
        c.drawPath(star, p);
        c.restore();
    }

    @Override protected void onFocusChanged(boolean gain, int dir, android.graphics.Rect prev) {
        super.onFocusChanged(gain, dir, prev);
        invalidate();
    }
}