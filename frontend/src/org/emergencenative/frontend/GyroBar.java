// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * Gyro aim from inside the in-game overlay (owner, 2026-12-09: "patch settings for the gyro assist into the overlay
 * so people can tweak it live"), under Brightness and Volume and drawn the same way: a mark, the words, the slanted
 * segment bar for sensitivity, and the mode at the end. A (or a tap on the words) steps the mode, Off, While aiming,
 * Always; left and right (or a drag on the bar) set the sensitivity. Each change is saved for later games and handed
 * to the running game at once ({@link Listener}); the game is paused under the overlay, so it is live from the
 * moment the player returns.
 */
final class GyroBar extends View {
    interface Listener { void changed(String mode, float gain); }

    private static final String[] MODES = {"off", "aim", "always"};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path seg = new Path();
    private final RectF box = new RectF();
    private final Listener listener;
    private final String label;
    private String mode;
    private int level;   // 1..Prefs.GYRO_LEVELS

    GyroBar(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        label = T.t("Gyro aim");
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        text.setTypeface(Ui.MEDIUM); text.setColor(Ui.TEXT); text.setTextSize(Ui.dpf(15));
        small.setTypeface(Ui.MEDIUM); small.setTextSize(Ui.dpf(13)); small.setTextAlign(Paint.Align.RIGHT);
        mode = Prefs.gyroAim(c);
        level = Prefs.gyroLevel(c);
        describe();
    }

    private String modeName() {
        return "aim".equals(mode) ? T.t("While aiming") : "always".equals(mode) ? T.t("Always") : T.t("Off");
    }

    private void describe() {
        setContentDescription(label + ", " + modeName() + ", " + Math.round(100f * level / Prefs.GYRO_LEVELS) + "%");
    }

    private void changed() {
        Prefs.setGyro(getContext(), mode, level);
        describe();
        invalidate();
        if (listener != null) listener.changed(mode, Prefs.gyroGain(getContext()));
    }

    private void nextMode() {
        int i = java.util.Arrays.asList(MODES).indexOf(mode);
        mode = MODES[(i + 1) % MODES.length];
        changed();
    }

    private void setLevel(int to) {
        to = Math.max(1, Math.min(Prefs.GYRO_LEVELS, to));
        if (to == level) return;
        level = to;
        changed();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) { setLevel(level - 1); return true; }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { setLevel(level + 1); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (e.getRepeatCount() == 0) nextMode();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    private boolean dragging;

    @Override public boolean onTouchEvent(MotionEvent e) {
        float left = barLeft(), right = barRight();
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                dragging = e.getX() >= left - Ui.dpf(8) && e.getX() <= right + Ui.dpf(8);
                if (dragging) setLevel(Math.round((e.getX() - left) / Math.max(1f, right - left) * Prefs.GYRO_LEVELS + 0.5f));
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) setLevel(Math.round((e.getX() - left) / Math.max(1f, right - left) * Prefs.GYRO_LEVELS + 0.5f));
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) nextMode();   // a tap on the words or the mode steps the mode
                dragging = false;
                return true;
            default:
                dragging = false;
                return super.onTouchEvent(e);
        }
    }

    private final RowLabel words = new RowLabel(T.t("Gyro aim"));

    private float barLeft() {
        float wide = words.lay(text, barRight() - Ui.dpf(62) - Ui.dpf(12) - Ui.dpf(54));
        return Math.max(BrightnessBar.barLeft(getContext()), Ui.dpf(54) + wide + Ui.dpf(12));
    }

    /** The bar stops short of the mode's words, sized for the longest of them. */
    private float barRight() {
        float word = Math.max(small.measureText(T.t("While aiming")), Math.max(small.measureText(T.t("Always")), small.measureText(T.t("Off"))));
        return getWidth() - Ui.dpf(16) - word - Ui.dpf(14);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cy = h / 2f;
        boolean on = !"off".equals(mode);
        p.setStyle(Paint.Style.FILL); p.setColor(isFocused() ? 0xFF2A1F1D : 0xFF1A1413);
        c.drawRect(0, 0, w, h, p);
        if (isFocused()) { p.setColor(Ui.BLOOD_HOT); c.drawRect(0, 0, Ui.dpf(3), h, p); }
        // Mark: the handheld seen from the front, with a turning arc over it.
        float sx = Ui.dpf(16) + Ui.dpf(13);
        p.setColor(on ? Ui.TEXT : Ui.MUTED);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2));
        box.set(sx - Ui.dpf(10), cy - Ui.dpf(3), sx + Ui.dpf(10), cy + Ui.dpf(8));
        c.drawRoundRect(box, Ui.dpf(3), Ui.dpf(3), p);
        box.set(sx - Ui.dpf(9), cy - Ui.dpf(11), sx + Ui.dpf(9), cy + Ui.dpf(3));
        c.drawArc(box, 205, 130, false, p);
        p.setStyle(Paint.Style.FILL);
        float ax = sx + Ui.dpf(7.5f), ay = cy - Ui.dpf(8.5f);
        seg.rewind(); seg.moveTo(ax + Ui.dpf(3), ay - Ui.dpf(1)); seg.lineTo(ax - Ui.dpf(2), ay - Ui.dpf(3)); seg.lineTo(ax, ay + Ui.dpf(3)); seg.close();
        c.drawPath(seg, p);
        text.setColor(Ui.TEXT);
        barLeft();   // lays the words out
        words.draw(c, text, Ui.dpf(54), cy);
        small.setColor(on ? Ui.ACCENT_TEXT : Ui.MUTED);
        c.drawText(modeName(), w - Ui.dpf(16), cy + Ui.dpf(5), small);
        // Segments: sensitivity, dimmer while gyro is off (still settable, for when it is switched on).
        float left = barLeft(), right = barRight(), bh = Math.min(h * 0.36f, Ui.dpf(16)), gap = Ui.dpf(3);
        int n = Prefs.GYRO_LEVELS;
        float sw = (right - left - gap * (n - 1)) / n, lean = bh * 0.32f, top = cy - bh / 2f;
        for (int i = 0; i < n; i++) {
            float x = left + i * (sw + gap);
            seg.rewind();
            seg.moveTo(x + lean, top); seg.lineTo(x + sw + lean, top); seg.lineTo(x + sw, top + bh); seg.lineTo(x, top + bh); seg.close();
            int lit = i < level - 1 ? (on ? 0xFFA52630 : 0xFF5A3A38) : i == level - 1 ? (on ? 0xFFE0353F : 0xFF7A4A47) : 0xFF302725;
            p.setColor(lit);
            c.drawPath(seg, p);
        }
    }

    @Override protected void onFocusChanged(boolean gain, int dir, android.graphics.Rect prev) {
        super.onFocusChanged(gain, dir, prev);
        invalidate();
    }
}
