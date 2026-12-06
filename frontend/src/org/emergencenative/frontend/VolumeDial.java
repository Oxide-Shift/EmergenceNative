// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * A volume knob: a cog that turns through three quarters of a circle, a red arc round it that fills as it
 * turns, and a notch showing where it points. Dragged with a finger (right or up is louder); the row that holds
 * it steps it with left and right on a controller.
 */
final class VolumeDial extends View {
    interface Changed { void to(int percent); }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cog = new Path();
    private final RectF arc = new RectF();
    private int value;
    private float shown;          // what is drawn; it eases toward value
    private Changed changed;
    private float downX, downY;
    private int downValue;

    VolumeDial(Context c, int percent, Changed l) {
        super(c);
        value = clamp(percent); shown = value; changed = l;
        int teeth = 10;
        for (int i = 0; i < teeth; i++) {
            double a = i * 2 * Math.PI / teeth, half = Math.PI / teeth;
            double a0 = a - half * 0.52, a1 = a - half * 0.36, a2 = a + half * 0.36, a3 = a + half * 0.52, next = a + 2 * half - half * 0.52;
            float root = 0.82f;
            if (i == 0) cog.moveTo(root * (float) Math.cos(a0), root * (float) Math.sin(a0));
            else cog.lineTo(root * (float) Math.cos(a0), root * (float) Math.sin(a0));
            cog.lineTo((float) Math.cos(a1), (float) Math.sin(a1));
            cog.lineTo((float) Math.cos(a2), (float) Math.sin(a2));
            cog.lineTo(root * (float) Math.cos(a3), root * (float) Math.sin(a3));
            cog.lineTo(root * (float) Math.cos(next), root * (float) Math.sin(next));
        }
        cog.close();
    }

    private static int clamp(int v) { return Math.max(0, Math.min(100, v)); }
    int value() { return value; }

    /** Sets it (a controller step, a tap): it turns to the new place rather than jumping. */
    void set(int percent) {
        int v = clamp(percent);
        if (v == value) return;
        value = v;
        if (Ui.still()) shown = v;
        if (changed != null) changed.to(v);
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); downValue = value;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE: {
                // Right or up is louder; a comfortable thumb's sweep covers the whole range. Whole fives only.
                float travel = (e.getX() - downX) - (e.getY() - downY);
                set(Math.round((downValue + travel / Ui.dpf(1.6f)) / 5f) * 5);
                return true;
            }
            case MotionEvent.ACTION_UP:
                if (Math.abs(e.getX() - downX) < Ui.dp(6) && Math.abs(e.getY() - downY) < Ui.dp(6)) performClick();
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override public boolean performClick() { super.performClick(); ((View) getParent()).performClick(); return true; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f - Ui.dpf(1);
        if (Math.abs(shown - value) > 0.4f) { shown += (value - shown) * 0.28f; postInvalidateOnAnimation(); } else shown = value;
        float k = shown / 100f, sweep = 270f * k, ring = Ui.dpf(3);

        // The arc: a dim track for the whole travel, red-hot as far as it is turned up.
        arc.set(cx - r + ring / 2f, cy - r + ring / 2f, cx + r - ring / 2f, cy + r - ring / 2f);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(ring); p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(0x26F3E9D8); c.drawArc(arc, 135f, 270f, false, p);
        if (sweep > 0.5f) { p.setColor(Ui.BLOOD_HOT); c.drawArc(arc, 135f, sweep, false, p); }

        // The cog itself, turned with the value.
        float cr = r - ring - Ui.dpf(3.5f);
        c.save();
        c.translate(cx, cy); c.rotate(135f + sweep); c.scale(cr, cr);
        p.setStyle(Paint.Style.FILL); p.setColor(0xFF2A2221); c.drawPath(cog, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.07f); p.setColor(0xFF6A5650); c.drawPath(cog, p);
        p.setStyle(Paint.Style.FILL); p.setColor(0xFF151011); c.drawCircle(0, 0, 0.5f, p);
        // The notch: where it points.
        p.setColor(k > 0.004f ? Ui.EMBER : Ui.MUTED);
        c.drawRect(0.34f, -0.075f, 0.8f, 0.075f, p);
        c.restore();
    }
}
