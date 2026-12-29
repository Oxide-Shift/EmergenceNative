// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * The performance overlay's level, from inside the in-game overlay (owner, 2026-12-27: "Put an option for the
 * performance overlay IN the in-game overlay we've built"), drawn like Brightness, Volume and Gyro aim above it: a
 * mark, the words, three slanted segments for the level, and the level's name at the end. A, a tap, or right steps up
 * (Off, Frame rate, Lite, Full view, and round again); left steps down. Each change is saved for later games and
 * handed to the running game at once: the game is paused under the overlay, so it is there when the player returns.
 */
final class PerfBar extends View {
    interface Listener { void changed(int level); }

    static final int LEVELS = 3;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path seg = new Path();
    private final Listener listener;
    private final String label;
    private int level;

    PerfBar(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        label = T.t("Performance overlay");
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        text.setTypeface(Ui.MEDIUM); text.setColor(Ui.TEXT); text.setTextSize(Ui.dpf(15));
        small.setTypeface(Ui.MEDIUM); small.setTextSize(Ui.dpf(13)); small.setTextAlign(Paint.Align.RIGHT);
        level = level(c);
        describe();
    }

    /** The saved level, 0 (off) to LEVELS. */
    static int level(Context c) { return Math.max(0, Math.min(LEVELS, Prefs.get(c).getInt(Prefs.PERF_HUD, 0))); }

    static String name(int level) {
        return level == 1 ? T.t("Frame rate") : level == 2 ? T.t("Lite") : level == 3 ? T.t("Full view") : T.t("Off");
    }

    private void describe() { setContentDescription(label + ", " + name(level)); }

    private void set(int to) {
        to = (to + LEVELS + 1) % (LEVELS + 1);
        if (to == level) return;
        level = to;
        Prefs.get(getContext()).edit().putInt(Prefs.PERF_HUD, level).apply();
        describe();
        invalidate();
        if (listener != null) listener.changed(level);
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) { if (level > 0) set(level - 1); return true; }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { if (level < LEVELS) set(level + 1); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (e.getRepeatCount() == 0) set(level + 1);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            // A tap on a segment chooses that level; anywhere else steps to the next.
            float left = barLeft(), right = barRight();
            if (e.getX() >= left - Ui.dpf(8) && e.getX() <= right + Ui.dpf(8)) {
                int picked = 1 + Math.max(0, Math.min(LEVELS - 1, (int) ((e.getX() - left) / Math.max(1f, right - left) * LEVELS)));
                set(picked == level ? 0 : picked);
            } else set(level + 1);
        }
        return true;
    }

    private final RowLabel words = new RowLabel(T.t("Performance overlay"));

    private float barLeft() {
        float wide = words.lay(text, barRight() - Ui.dpf(62) - Ui.dpf(12) - Ui.dpf(54));   // what is left beside segments of a usable width
        return Math.max(BrightnessBar.barLeft(getContext()), Ui.dpf(54) + wide + Ui.dpf(12));
    }

    /** The segments stop short of the level's name, sized for the longest of them. */
    private float barRight() {
        float word = 0;
        for (int i = 0; i <= LEVELS; i++) word = Math.max(word, small.measureText(name(i)));
        return getWidth() - Ui.dpf(16) - word - Ui.dpf(14);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cy = h / 2f;
        boolean on = level > 0;
        p.setStyle(Paint.Style.FILL); p.setColor(isFocused() ? 0xFF2A1F1D : 0xFF1A1413);
        c.drawRect(0, 0, w, h, p);
        if (isFocused()) { p.setColor(Ui.BLOOD_HOT); c.drawRect(0, 0, Ui.dpf(3), h, p); }
        // Mark: a trace with a dot at its end, as the overlay itself draws one.
        float sx = Ui.dpf(16) + Ui.dpf(3);
        p.setColor(on ? Ui.TEXT : Ui.MUTED);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2)); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeCap(Paint.Cap.ROUND);
        seg.rewind();
        seg.moveTo(sx, cy + Ui.dpf(5)); seg.lineTo(sx + Ui.dpf(6), cy - Ui.dpf(1)); seg.lineTo(sx + Ui.dpf(11), cy + Ui.dpf(4)); seg.lineTo(sx + Ui.dpf(18), cy - Ui.dpf(6));
        c.drawPath(seg, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(sx + Ui.dpf(18), cy - Ui.dpf(6), Ui.dpf(2.6f), p);
        text.setColor(Ui.TEXT);
        barLeft();   // lays the words out
        words.draw(c, text, Ui.dpf(54), cy);
        small.setColor(on ? Ui.ACCENT_TEXT : Ui.MUTED);
        c.drawText(name(level), w - Ui.dpf(16), cy + Ui.dpf(5), small);
        float left = barLeft(), right = barRight(), bh = Math.min(h * 0.36f, Ui.dpf(16)), gap = Ui.dpf(3);
        float sw = (right - left - gap * (LEVELS - 1)) / LEVELS, lean = bh * 0.32f, top = cy - bh / 2f;
        for (int i = 0; i < LEVELS; i++) {
            float x = left + i * (sw + gap);
            seg.rewind();
            seg.moveTo(x + lean, top); seg.lineTo(x + sw + lean, top); seg.lineTo(x + sw, top + bh); seg.lineTo(x, top + bh); seg.close();
            p.setColor(i < level - 1 ? 0xFFA52630 : i == level - 1 ? 0xFFE0353F : 0xFF302725);
            c.drawPath(seg, p);
        }
    }

    @Override protected void onFocusChanged(boolean gain, int dir, android.graphics.Rect prev) {
        super.onFocusChanged(gain, dir, prev);
        invalidate();
    }
}
