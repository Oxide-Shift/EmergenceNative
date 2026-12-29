// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.net.Uri;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * The handheld's screen brightness, from inside the in-game overlay: a sun mark, the word, and the same slanted
 * segment bar the loading screen uses. Drag it, or left and right on the pad (10% a press). It sets the system
 * brightness itself (and switches automatic brightness off while doing so, as the system's own slider does), so
 * the game and everything else follow at once.
 *
 * Changing system brightness needs Android's "Modify system settings" access for this app. Until it is given, a
 * press opens that page instead (one switch, then back); nothing is changed behind the player's back.
 */
final class BrightnessBar extends View {
    private static final int SEGMENTS = 20;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path seg = new Path();
    private float level;   // 0..1
    /**
     * The same bar for the handheld's media volume instead (owner, 2026-12-04: "cook system volume into the overlay
     * as well, with the brightness"): the game's sound and everything else on the media stream, steps of the
     * system's own. Needs no access.
     */
    private final boolean volume;
    private final String label;

    BrightnessBar(Context c) { this(c, false); }

    BrightnessBar(Context c, boolean volume) {
        super(c);
        this.volume = volume;
        label = volume ? T.t("Volume") : T.t("Brightness");
        setFocusable(true);
        setClickable(true);
        // The launcher's own cursor ring goes round it (Kit.FocusRing), not Android's thin green outline.
        setDefaultFocusHighlightEnabled(false);
        text.setTypeface(Ui.MEDIUM); text.setColor(Ui.TEXT); text.setTextSize(Ui.dpf(15));
        level = read();
        setContentDescription(label);
    }

    private android.media.AudioManager audio() { return getContext().getSystemService(android.media.AudioManager.class); }

    private float read() {
        if (volume) {
            android.media.AudioManager a = audio();
            if (a == null) return 0.5f;
            int max = Math.max(1, a.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
            return a.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / (float) max;
        }
        try { return Settings.System.getInt(getContext().getContentResolver(), Settings.System.SCREEN_BRIGHTNESS) / 255f; }
        catch (Settings.SettingNotFoundException | RuntimeException e) { return 0.5f; }
    }

    private boolean allowed() { return volume || Settings.System.canWrite(getContext()); }

    private void askAccess() {
        try {
            getContext().startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + getContext().getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {}
    }

    private void set(float to) {
        if (volume) {
            android.media.AudioManager a = audio();
            if (a == null) return;
            int max = Math.max(1, a.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
            int step = Math.max(0, Math.min(max, Math.round(Math.max(0f, Math.min(1f, to)) * max)));
            try { a.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, step, 0); } catch (RuntimeException ignored) {}
            level = step / (float) max;
            setContentDescription(label + ", " + Math.round(level * 100) + "%");
            invalidate();
            return;
        }
        to = Math.max(0.02f, Math.min(1f, to));
        if (!allowed()) { askAccess(); return; }
        level = to;
        try {
            android.content.ContentResolver r = getContext().getContentResolver();
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, Math.round(level * 255));
        } catch (RuntimeException ignored) {}
        invalidate();
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) { set(level - step()); return true; }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { set(level + step()); return true; }
        if (code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            set(level >= 0.99f ? (volume ? 0f : 0.1f) : level + step()); return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
            float left = barLeft(), right = getWidth() - Ui.dpf(16);
            set((e.getX() - left) / Math.max(1f, right - left));
            return true;
        }
        return super.onTouchEvent(e);
    }

    /** One press: 10% of brightness, or one of the system's own volume steps (at least 1/15). */
    private float step() {
        if (!volume) return 0.1f;
        android.media.AudioManager a = audio();
        int max = a == null ? 15 : Math.max(1, a.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
        return Math.max(1f / max, 1f / 15f) + 0.001f;
    }

    private float barLeft() { return barLeft(getContext()); }

    /** All the overlay's bars (and GyroBar's) start their segments at the same place, after the longest word, so they line up. */
    static float barLeft(android.content.Context c) {
        Paint text = new Paint();
        text.setTypeface(Ui.MEDIUM); text.setTextSize(Ui.dpf(15));
        float word = Math.max(Math.max(text.measureText(T.t("Brightness")), text.measureText(T.t("Volume"))), Math.min(Ui.dpf(96), text.measureText(T.t("Gyro aim"))));   // a long one (Russian) fits itself: RowLabel
        return Ui.dpf(16) + Ui.dpf(26) + Ui.dpf(12) + word + Ui.dpf(20);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cy = h / 2f;
        // Plate behind it, lit when focused, like the buttons around it.
        p.setStyle(Paint.Style.FILL); p.setColor(isFocused() ? 0xFF2A1F1D : 0xFF1A1413);
        c.drawRect(0, 0, w, h, p);
        if (isFocused()) { p.setColor(Ui.BLOOD_HOT); c.drawRect(0, 0, Ui.dpf(3), h, p); }
        float sx = Ui.dpf(16) + Ui.dpf(13);
        p.setColor(Ui.TEXT);
        if (volume) {
            // Speaker: a box and a cone, then two arcs (none when muted).
            seg.rewind();
            seg.moveTo(sx - Ui.dpf(9), cy - Ui.dpf(4)); seg.lineTo(sx - Ui.dpf(5), cy - Ui.dpf(4)); seg.lineTo(sx, cy - Ui.dpf(9));
            seg.lineTo(sx, cy + Ui.dpf(9)); seg.lineTo(sx - Ui.dpf(5), cy + Ui.dpf(4)); seg.lineTo(sx - Ui.dpf(9), cy + Ui.dpf(4)); seg.close();
            c.drawPath(seg, p);
            p.setStrokeWidth(Ui.dpf(2)); p.setStyle(Paint.Style.STROKE);
            if (level > 0f) {
                c.drawArc(sx - Ui.dpf(3), cy - Ui.dpf(5), sx + Ui.dpf(7), cy + Ui.dpf(5), -50, 100, false, p);
                if (level > 0.5f) c.drawArc(sx - Ui.dpf(4), cy - Ui.dpf(10), sx + Ui.dpf(12), cy + Ui.dpf(10), -50, 100, false, p);
            } else {
                c.drawLine(sx + Ui.dpf(4), cy - Ui.dpf(4), sx + Ui.dpf(11), cy + Ui.dpf(4), p);
                c.drawLine(sx + Ui.dpf(4), cy + Ui.dpf(4), sx + Ui.dpf(11), cy - Ui.dpf(4), p);
            }
        } else {
            // Sun: a disc and eight short rays.
            c.drawCircle(sx, cy, Ui.dpf(5), p);
            p.setStrokeWidth(Ui.dpf(2)); p.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                c.drawLine(sx + (float) Math.cos(a) * Ui.dpf(8), cy + (float) Math.sin(a) * Ui.dpf(8),
                        sx + (float) Math.cos(a) * Ui.dpf(11), cy + (float) Math.sin(a) * Ui.dpf(11), p);
            }
        }
        p.setStyle(Paint.Style.FILL);
        c.drawText(label, Ui.dpf(16) + Ui.dpf(26) + Ui.dpf(12), cy + Ui.dpf(5), text);
        // Segments: lit up to the level, the leading one hot.
        float left = barLeft(), right = w - Ui.dpf(16), bh = Math.min(h * 0.36f, Ui.dpf(16)), gap = Ui.dpf(3);
        float sw = (right - left - gap * (SEGMENTS - 1)) / SEGMENTS, lean = bh * 0.32f, top = cy - bh / 2f;
        int lit = Math.round(level * SEGMENTS);
        for (int i = 0; i < SEGMENTS; i++) {
            float x = left + i * (sw + gap);
            seg.rewind();
            seg.moveTo(x + lean, top); seg.lineTo(x + sw + lean, top); seg.lineTo(x + sw, top + bh); seg.lineTo(x, top + bh); seg.close();
            p.setColor(i < lit - 1 ? 0xFFA52630 : i == lit - 1 ? 0xFFE0353F : 0xFF302725);
            c.drawPath(seg, p);
        }
    }

    @Override protected void onFocusChanged(boolean gain, int dir, android.graphics.Rect prev) {
        super.onFocusChanged(gain, dir, prev);
        level = read();
        invalidate();
    }
}
