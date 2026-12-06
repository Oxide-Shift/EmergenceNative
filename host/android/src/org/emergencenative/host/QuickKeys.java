// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Volume and brightness from the controller while playing (owner, 2026-12-04): hold Select and push the right stick
 * up or down for the brightness, or press the right bumper (up) or left bumper (down) for the volume. A small bar shows the new level at
 * the top of the game for a moment, in the overlay's colours.
 *
 * Volume is the media stream (the game's sound), in the system's own steps. Brightness is the system's, in steps of
 * a tenth, and needs the "Modify system settings" access the overlay's brightness slider asks for; without it the
 * bar says where to allow it instead of changing anything.
 */
final class QuickKeys {
    private final Activity host;
    private Bar bar;

    QuickKeys(Activity host) { this.host = host; }

    void volume(int dir) {
        AudioManager a = host.getSystemService(AudioManager.class);
        if (a == null) return;
        int max = Math.max(1, a.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        int now = Math.max(0, Math.min(max, a.getStreamVolume(AudioManager.STREAM_MUSIC) + dir));
        try { a.setStreamVolume(AudioManager.STREAM_MUSIC, now, 0); } catch (RuntimeException ignored) {}
        show(true, now / (float) max, null);
    }

    void brightness(int dir) {
        if (!Settings.System.canWrite(host)) {
            show(false, -1f, "Allow brightness: Home, then Brightness in the overlay");
            return;
        }
        android.content.ContentResolver r = host.getContentResolver();
        float level;
        try { level = Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS) / 255f; } catch (Settings.SettingNotFoundException e) { level = 0.5f; }
        level = Math.max(0.02f, Math.min(1f, Math.round(level * 10 + dir) / 10f));
        try {
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, Math.round(level * 255));
        } catch (RuntimeException ignored) {}
        show(false, level, null);
    }

    private void show(boolean volume, float level, String note) {
        if (bar == null) {
            bar = new Bar(host);
            float d = host.getResources().getDisplayMetrics().density;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(300 * d), Math.round(44 * d), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = Math.round(24 * d);
            host.addContentView(bar, lp);
        }
        bar.set(volume, level, note);
    }

    /** The level bar: an icon word, twenty slanted segments, the percentage; fades away after a moment. */
    private static final class Bar extends View {
        private static final int SEGMENTS = 20;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path seg = new android.graphics.Path();
        private final float d;
        private boolean volume;
        private float level;
        private String note;
        private final Runnable hide = () -> animate().alpha(0f).setDuration(400).start();

        Bar(Activity c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            text.setColor(0xFFEFE6D6);
            text.setTextSize(14 * d);
            setAlpha(0f);
        }

        void set(boolean volume, float level, String note) {
            this.volume = volume; this.level = level; this.note = note;
            removeCallbacks(hide);
            animate().cancel();
            setAlpha(1f);
            invalidate();
            postDelayed(hide, note != null ? 2500 : 1300);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cy = h / 2f;
            p.setColor(0xE6120D0C);
            c.drawRoundRect(new RectF(0, 0, w, h), 6 * d, 6 * d, p);
            p.setColor(0xFFE0353F);
            c.drawRect(0, 0, 3 * d, h, p);
            if (note != null) {
                text.setTextSize(12.5f * d);
                c.drawText(note, 12 * d, cy + 5 * d, text);
                return;
            }
            text.setTextSize(14 * d);
            String word = volume ? "Volume" : "Brightness";
            c.drawText(word, 14 * d, cy + 5 * d, text);
            String pct = Math.round(level * 100) + "%";
            float pw = text.measureText(pct);
            c.drawText(pct, w - 12 * d - pw, cy + 5 * d, text);
            float left = 14 * d + text.measureText("Brightness") + 12 * d, right = w - 20 * d - text.measureText("100%");
            float bh = 12 * d, gap = 2 * d, sw = (right - left - gap * (SEGMENTS - 1)) / SEGMENTS, lean = bh * 0.32f, top = cy - bh / 2f;
            int lit = Math.round(level * SEGMENTS);
            for (int i = 0; i < SEGMENTS; i++) {
                float x = left + i * (sw + gap);
                seg.rewind();
                seg.moveTo(x + lean, top); seg.lineTo(x + sw + lean, top); seg.lineTo(x + sw, top + bh); seg.lineTo(x, top + bh); seg.close();
                p.setColor(i < lit - 1 ? 0xFFA52630 : i == lit - 1 ? 0xFFE0353F : 0xFF302725);
                c.drawPath(seg, p);
            }
        }
    }
}
