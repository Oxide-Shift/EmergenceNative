// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Changing game on the library rail without rebuilding it (owner, 2026-12-09: "everything that wasn't the title and
 * the tagline stayed still, so it looks very intentional"). The frame (seal, buttons, the bar of prompts) stays put;
 * only what belongs to the game changes, and only when it is actually different.
 *
 * Text views here change what they are given (capitals, the Locust face's worn letters), so what a view shows is
 * never compared with new words: the words it was last given are kept on the view and compared instead. Comparing
 * the shown text made the buttons blink on every change (2026-12-09).
 */
final class RailSwap {
    private RailSwap() {}

    private static final java.util.WeakHashMap<TextView, String> WORDS = new java.util.WeakHashMap<>();

    /** Marks a view as showing these words (call when it is built). */
    static void given(TextView t, String words) { WORDS.put(t, words); }

    private static boolean same(TextView t, String words) {
        String had = WORDS.get(t);
        return words.equals(had != null ? had : t.getText().toString());
    }

    /**
     * The game's name, crossed over: the old name slides on and fades out while the new one slides in and fades up
     * in the same place, so the line is never empty and nothing blinks. The old name is a picture of itself drawn
     * over the column for the moment it takes.
     */
    static void title(TextView t, String words, boolean animate) {
        if (same(t, words)) return;
        t.animate().cancel();
        given(t, words);
        ViewGroup parent = t.getParent() instanceof ViewGroup ? (ViewGroup) t.getParent() : null;
        if (!animate || Ui.still() || parent == null || t.getWidth() == 0 || t.getHeight() == 0) {
            t.setText(words); t.setAlpha(1f); t.setTranslationX(0f); t.setRotationY(0f); t.setScaleX(1f); t.setScaleY(1f); return;
        }
        Bitmap shot = Bitmap.createBitmap(t.getWidth(), t.getHeight(), Bitmap.Config.ARGB_8888);
        t.draw(new Canvas(shot));
        final BitmapDrawable ghost = new BitmapDrawable(t.getResources(), shot);
        final int l = t.getLeft(), top = t.getTop();
        ghost.setBounds(l, top, l + shot.getWidth(), top + shot.getHeight());
        parent.getOverlay().add(ghost);
        // Forged in (owner, 2026-12-09: "fly in", then "way prettier"): the old name lifts away and fades; the new one
        // is drawn out of the metal left to right by a molten edge. Behind the edge the letters glow amber and cool
        // to white, the whole name carries an ember glow that dies down, and sparks fly off the edge as it passes.
        // About seven tenths of a second.
        android.animation.ValueAnimator out = android.animation.ValueAnimator.ofFloat(0f, 1f);
        out.setDuration(240);
        out.setInterpolator(new android.view.animation.DecelerateInterpolator());
        out.addUpdateListener(va -> {
            float k = (float) va.getAnimatedValue();
            int dy = -Math.round(Ui.dp(10) * k);
            ghost.setBounds(l, top + dy, l + shot.getWidth(), top + dy + shot.getHeight());
            ghost.setAlpha(Math.round(255 * (1f - k)));
        });
        out.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) { parent.getOverlay().remove(ghost); shot.recycle(); }
        });
        out.start();
        forge(t, parent, words);
    }

    private static final java.util.WeakHashMap<TextView, android.animation.Animator> RUN = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<TextView, float[]> SHADOW = new java.util.WeakHashMap<>();

    static int mix(int a, int b, float k) {
        k = Math.max(0f, Math.min(1f, k));
        int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return (Math.round(aa + (ba - aa) * k) << 24) | (Math.round(ar + (br - ar) * k) << 16)
                | (Math.round(ag + (bg - ag) * k) << 8) | Math.round(ab + (bb - ab) * k);
    }

    private static void forge(final TextView t, final ViewGroup parent, String words) {
        android.animation.Animator was = RUN.remove(t);
        if (was != null) was.end();
        // The resting shadow, kept from the first time (a forge cut short must not leave its glow behind as the rest).
        float[] s0 = SHADOW.get(t);
        if (s0 == null) { s0 = new float[]{t.getShadowRadius(), t.getShadowDx(), t.getShadowDy(), Float.intBitsToFloat(t.getShadowColor())}; SHADOW.put(t, s0); }
        final float r0 = s0[0], dx0 = s0[1], dy0 = s0[2];
        final int sc0 = Float.floatToRawIntBits(s0[3]);
        final int white = t.getCurrentTextColor();
        t.setText(words);
        t.setAlpha(1f); t.setRotationY(0f); t.setScaleX(1f); t.setScaleY(1f);
        t.getPaint().setShader(new android.graphics.LinearGradient(0, 0, 1, 0, 0x00FFFFFF, 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
        t.invalidate();
        // Sparks fly above and beyond the name's own column, so they live on the window's overlay.
        final ViewGroup sky = t.getRootView() instanceof ViewGroup ? (ViewGroup) t.getRootView() : parent;
        final Sparks sparks = new Sparks();
        sparks.setBounds(0, 0, sky.getWidth(), sky.getHeight());
        sky.getOverlay().add(sparks);
        final int[] at = new int[2], skyAt = new int[2];
        final float band = Ui.dpf(26), cool = Ui.dpf(150);
        final int warm = 0xFFFFD49A, hot = 0xFFFF6A1E, ember = 0xD0FF4A10;
        final android.animation.ValueAnimator in = android.animation.ValueAnimator.ofFloat(0f, 1f);
        in.setStartDelay(90);
        in.setDuration(720);
        in.setInterpolator(new android.view.animation.PathInterpolator(0.25f, 0.1f, 0.25f, 1f));
        final long[] last = {-1};
        in.addUpdateListener(va -> {
            float k = (float) va.getAnimatedValue();
            android.text.Layout lay = t.getLayout();
            float left = t.getTotalPaddingLeft(), w = 0, lineTop = 0, lineBottom = t.getHeight();
            if (lay != null) {
                for (int i = 0; i < lay.getLineCount(); i++) w = Math.max(w, lay.getLineRight(i));
                lineTop = t.getTotalPaddingTop() + lay.getLineTop(0);
                lineBottom = t.getTotalPaddingTop() + lay.getLineBottom(lay.getLineCount() - 1);
            }
            if (w <= 0) w = t.getWidth();
            // The edge runs from before the first letter to past the last, so the cooling reaches the end too.
            float edge = left - band + (w + band + cool) * k;
            t.getPaint().setShader(new android.graphics.LinearGradient(edge - cool, 0, edge + Ui.dpf(4), 0,
                    new int[]{white, warm, hot, mix(hot, 0x00FF6A1E, 1f)},
                    new float[]{0f, (cool - band) / (cool + Ui.dpf(4)), cool / (cool + Ui.dpf(4)), 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            float glow = 1f - k * k;
            t.setShadowLayer(r0 + Ui.dpf(12) * glow, dx0 * (1f - glow), dy0 * (1f - glow), mix(sc0, ember, glow));
            t.setTranslationX(-Ui.dpf(8) * (1f - k));
            t.invalidate();
            // Sparks off the edge while it crosses the letters.
            long now = android.os.SystemClock.uptimeMillis();
            if (last[0] < 0) last[0] = now;
            long dt = now - last[0];
            last[0] = now;
            if (edge > left && edge < left + w) {
                t.getLocationInWindow(at);
                sky.getLocationInWindow(skyAt);
                int n = Math.max(1, Math.round(dt / 9f));
                for (int i = 0; i < n; i++)
                    sparks.spawn(at[0] - skyAt[0] + edge, at[1] - skyAt[1] + lineTop + (float) Math.random() * (lineBottom - lineTop));
            }
        });
        in.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                t.getPaint().setShader(null);
                t.setShadowLayer(r0, dx0, dy0, sc0);
                t.setTranslationX(0f);
                t.invalidate();
                sparks.finish(() -> sky.getOverlay().remove(sparks));
                RUN.remove(t);
            }
        });
        RUN.put(t, in);
        in.start();
    }

    /** Sparks thrown off the molten edge: short hot streaks that rise, fall away and go out. Lives on an overlay. */
    static final class Sparks extends android.graphics.drawable.Drawable {
        /** Sparks over the whole window that {@code v} is in; spawn in the window's own coordinates. */
        static Sparks over(View v) {
            View root = v.getRootView();
            ViewGroup sky = root instanceof ViewGroup ? (ViewGroup) root : (ViewGroup) v.getParent();
            Sparks s = new Sparks();
            s.sky = sky;
            s.setBounds(0, 0, sky.getWidth(), sky.getHeight());
            sky.getOverlay().add(s);
            return s;
        }

        private ViewGroup sky;

        ViewGroup sky() { return sky; }

        /** Lets the last sparks go out, then takes itself off the window. */
        void release() {
            final ViewGroup g = sky;
            if (g != null) finish(() -> g.getOverlay().remove(this));
        }

        private final java.util.ArrayList<float[]> live = new java.util.ArrayList<>();   // x, y, vx, vy, age, life
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.animation.TimeAnimator clock = new android.animation.TimeAnimator();
        private Runnable done;

        Sparks() {
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeWidth(Ui.dpf(1.8f));
            clock.setTimeListener((anim, total, dt) -> {
                float s = Math.min(dt, 40) / 1000f, g = Ui.dpf(620);
                for (int i = live.size() - 1; i >= 0; i--) {
                    float[] q = live.get(i);
                    q[4] += s;
                    if (q[4] >= q[5]) { live.remove(i); continue; }
                    q[0] += q[2] * s; q[1] += q[3] * s; q[3] += g * s; q[2] *= 0.985f;
                }
                invalidateSelf();
                if (live.isEmpty() && done != null) { clock.cancel(); Runnable d = done; done = null; d.run(); }
            });
            clock.start();
        }

        void spawn(float x, float y) {
            if (live.size() > 90) return;
            double a = Math.toRadians(-20 - Math.random() * 70);   // up and to the right, the way the edge travels
            float v = Ui.dpf(90) + (float) Math.random() * Ui.dpf(230);
            live.add(new float[]{x, y, (float) Math.cos(a) * v, (float) Math.sin(a) * v, 0f, 0.28f + (float) Math.random() * 0.38f});
        }

        void finish(Runnable then) {
            if (live.isEmpty()) { clock.cancel(); then.run(); } else done = then;
        }

        @Override public void draw(android.graphics.Canvas c) {
            for (float[] q : live) {
                float k = q[4] / q[5];
                p.setColor(mix(0xFFFFF0C0, 0xFFFF4A10, k));
                p.setAlpha(Math.round(255 * (1f - k)));
                float len = 0.022f;   // a streak along the way it is going: about 22 ms of travel
                c.drawLine(q[0], q[1], q[0] - q[2] * len, q[1] - q[3] * len, p);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** Words that are usually the same between games (a button's action): changed only when different, with a quick fade. */
    static void text(TextView t, String words, boolean animate) {
        if (same(t, words)) return;
        given(t, words);
        t.animate().cancel();
        if (!animate || Ui.still()) { t.setText(words); t.setAlpha(1f); return; }
        t.animate().alpha(0f).setDuration(70).withEndAction(() -> {
            t.setText(words);
            t.animate().alpha(1f).setDuration(130).withEndAction(null).start();
        }).start();
    }

    /** A small group (the state line) rebuilt by {@code fill}, faded through when it changes. */
    static void group(View v, Runnable fill, boolean animate) {
        v.animate().cancel();
        if (!animate || Ui.still()) { fill.run(); v.setAlpha(1f); return; }
        v.animate().alpha(0f).setDuration(70).withEndAction(() -> {
            fill.run();
            v.animate().alpha(1f).setDuration(150).withEndAction(null).start();
        }).start();
    }

    /** What the state line shows, to tell whether it changed. */
    static String key(Games.Status st) {
        return st.label() + "|" + st.badge() + "|" + st.color() + "|" + st.busy();
    }
}
