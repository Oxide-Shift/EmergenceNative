// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * The opening, on a cold start of the launcher: four seconds, cut to the project's own sound cue ("The Breach",
 * horror cut; design in docs/design/2026-12-02-startup-horror). Six iron plates close over the vault's opening and
 * lock on the blow (0.43 s), the three spikes seat on the accents (0.74 s, 1.24 s), the wordmark comes up, and at
 * 2.98 s the picture splits down a red fault and slides apart over the live Library, which is already laid out
 * behind it. On two screens the lower one shows the floor of the same vault and splits at the same instant.
 *
 * The first three seconds are the design's film (assets/opening: upper, lower, single), so the plates and the vault
 * look exactly as drawn. Everything after is drawn here over the real screens: the last film frame is cut in two
 * along a fault and the halves are moved by hand, with the launcher's own hot edge and embers. The handheld is
 * given the blow in the hand as well (a short rumble on the lock, a tick on each accent).
 *
 * It never holds anyone up: any key or touch ends it at once, it is skipped with Reduce motion, on a start that asks
 * for a screen or a game (tools, tests, coming back from a game), and if the film cannot be played. Menu music waits
 * for it; with menu music off, the opening is silent too.
 */
final class Opening {
    /** Once per process: an activity that is rebuilt (a setting changed) does not play it again. */
    static boolean played;

    private static final long LOCK = 432, ACCENT_1 = 744, ACCENT_2 = 1244, SPLIT = 2980, CLEAR = 3910, END = 4050;

    private final MainActivity a;
    private final Runnable reveal, done;
    private final Screen top, low;
    private MediaPlayer sound;      // the upper film's player: it carries the cue
    private long t0 = -1;           // uptime when the film started (moved to follow the cue's clock)
    private long wall0 = -1;        // uptime when the film started, never moved
    private boolean revealed, finished, buzzed1, buzzed2, buzzed3;
    private float level = 1f;

    /** One display's share: the film, then the two halves of its last frame. */
    private final class Screen {
        final FrameLayout layer;
        final TextureView film;
        final Doors doors;
        MediaPlayer player;
        boolean ready;
        final String asset;
        final boolean withSound;
        int vw = 16, vh = 9;

        Screen(Context c, String asset, boolean withSound) {
            this.asset = asset; this.withSound = withSound;
            layer = new FrameLayout(c);
            layer.setBackgroundColor(0xFF000000);
            layer.setClickable(true);
            layer.setOnClickListener(v -> skip());
            film = new TextureView(c);
            film.setOpaque(false);
            layer.addView(film, new FrameLayout.LayoutParams(-1, -1));
            doors = new Doors(c);
            layer.addView(doors, new FrameLayout.LayoutParams(-1, -1));
            film.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { open(new Surface(s)); }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { cover(); }
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
            });
        }

        void open(Surface surface) {
            try (AssetFileDescriptor fd = a.getAssets().openFd(asset)) {
                final MediaPlayer p = new MediaPlayer();
                player = p;
                p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
                p.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
                p.setSurface(surface);
                float v = withSound ? level : 0f;
                p.setVolume(v, v);
                p.setOnVideoSizeChangedListener((mp, w, h) -> { if (w > 0 && h > 0) { vw = w; vh = h; cover(); } });
                p.setOnPreparedListener(mp -> { ready = true; startWhenBothReady(); });
                p.setOnErrorListener((mp, what, extra) -> { finish(false); return true; });
                p.prepareAsync();
            } catch (java.io.IOException | RuntimeException e) {
                finish(false);
            }
        }

        /** The film fills the screen whatever its shape, cropped at the edges rather than stretched, a touch oversize so the blow can shake it. */
        void cover() {
            int w = film.getWidth(), h = film.getHeight();
            if (w == 0 || h == 0) return;
            float sx = 1f, sy = 1f, view = w / (float) h, video = vw / (float) vh;
            if (video > view) sx = video / view; else sy = view / video;
            Matrix m = new Matrix();
            m.setScale(sx * 1.03f, sy * 1.03f, w / 2f, h / 2f);
            film.setTransform(m);
        }

        void release() {
            MediaPlayer p = player;
            player = null;
            if (p != null) try { p.release(); } catch (RuntimeException ignored) {}
            ViewGroup parent = (ViewGroup) layer.getParent();
            if (parent != null) parent.removeView(layer);
        }
    }

    /** The last film frame in two halves, parted along a fault that runs top to bottom near the middle. */
    private static final class Doors extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path left = new Path(), right = new Path(), fault = new Path();
        private final float[] seed = new float[60];
        private Bitmap frame;
        private float open;      // 0 shut .. 1 clear
        private long since;

        Doors(Context c) {
            super(c);
            java.util.Random r = new java.util.Random(7);
            for (int i = 0; i < seed.length; i++) seed[i] = r.nextFloat();
        }

        void cut(Bitmap b) {
            frame = b;
            since = SystemClock.uptimeMillis();
            int w = getWidth(), h = getHeight();
            // The fault: a jagged line down the middle, wandering a little, as in the design's lower screen.
            int steps = 9;
            float[] xs = new float[steps + 1];
            for (int i = 0; i <= steps; i++) xs[i] = w / 2f + (seed[i] - 0.5f) * w * 0.045f;
            fault.reset(); left.reset(); right.reset();
            left.moveTo(-w, 0); left.lineTo(xs[0], 0);
            right.moveTo(2 * w, 0); right.lineTo(xs[0], 0);
            fault.moveTo(xs[0], 0);
            for (int i = 1; i <= steps; i++) {
                float y = h * i / (float) steps;
                left.lineTo(xs[i], y); right.lineTo(xs[i], y); fault.lineTo(xs[i], y);
            }
            left.lineTo(-w, h); left.close();
            right.lineTo(2 * w, h); right.close();
            invalidate();
        }

        void open(float k) { open = k; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            if (frame == null) return;
            int w = getWidth(), h = getHeight();
            float travel = open * (w * 0.5f + w * 0.06f);
            android.graphics.Rect all = new android.graphics.Rect(0, 0, w, h);
            for (int side = -1; side <= 1; side += 2) {
                c.save();
                c.translate(side * travel, 0);
                c.clipPath(side < 0 ? left : right);
                p.setAlpha(255);
                c.drawBitmap(frame, null, all, p);
                c.restore();
                // The broken edge: hot where the picture tore, cooling as the halves part.
                c.save();
                c.translate(side * travel, 0);
                p.setStyle(Paint.Style.STROKE);
                float heat = 1f - 0.55f * open;
                p.setStrokeWidth(Ui.dpf(7)); p.setColor(Ui.alpha(Ui.EMBER, 0.20f * heat)); c.drawPath(fault, p);
                p.setStrokeWidth(Ui.dpf(2.2f)); p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.95f * heat)); c.drawPath(fault, p);
                p.setStyle(Paint.Style.FILL);
                c.restore();
            }
            // Embers thrown from the fault as it opens.
            float age = (SystemClock.uptimeMillis() - since) / 900f;
            if (age < 1.3f) {
                for (int i = 0; i < 20; i++) {
                    float a = seed[i * 3 % seed.length], b = seed[(i * 3 + 1) % seed.length], s = seed[(i * 3 + 2) % seed.length];
                    float life = age / (0.5f + 0.8f * s);
                    if (life >= 1f) continue;
                    float dir = i % 2 == 0 ? -1f : 1f;
                    float x = w / 2f + dir * (Ui.dpf(10) + w * 0.20f * life * (0.4f + a));
                    float y = h * b + Ui.dpf(60) * life * life - Ui.dpf(24) * life;
                    p.setColor(Ui.alpha(i % 4 == 0 ? 0xFFFFFFFF : Ui.EMBER, (1f - life) * 0.9f));
                    c.drawCircle(x, y, Ui.dpf(1f + 2f * s) * (1f - life * 0.5f), p);
                }
            }
        }
    }

    /**
     * @param lowerHost the lower display's root when there are two screens, else null
     * @param reveal    run as the picture splits: the screens behind come to life
     * @param done      run when it is over (also when skipped or when it could not play)
     */
    Opening(MainActivity a, FrameLayout upperHost, FrameLayout lowerHost, Runnable reveal, Runnable done) {
        this.a = a; this.reveal = reveal; this.done = done;
        boolean music = Prefs.get(a).getBoolean(Prefs.MENU_MUSIC, true);
        level = music ? Prefs.musicVolume(a) / 100f : 0f;
        boolean dual = lowerHost != null;
        top = new Screen(a, dual ? "opening/upper.mp4" : "opening/single.mp4", true);
        low = dual ? new Screen(lowerHost.getContext(), "opening/lower.mp4", false) : null;
        upperHost.addView(top.layer, new FrameLayout.LayoutParams(-1, -1));
        if (dual) lowerHost.addView(low.layer, new FrameLayout.LayoutParams(-1, -1));
        // If the film has not started by then (no decoder, a slow device), nothing is held up.
        top.layer.postDelayed(() -> { if (t0 < 0) finish(false); }, 2500);
    }

    private void startWhenBothReady() {
        if (finished || t0 >= 0 || !top.ready || (low != null && !low.ready)) return;
        try {
            top.player.start();
            if (low != null) low.player.start();
        } catch (IllegalStateException e) { finish(false); return; }
        sound = top.player;
        t0 = wall0 = SystemClock.uptimeMillis();
        Choreographer.getInstance().postFrameCallback(tick);
        // A second guard that does not depend on frames being drawn at all.
        top.layer.postDelayed(() -> { if (!finished) finish(true); }, END + 2500);
    }

    private final Choreographer.FrameCallback tick = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameNanos) {
            if (finished) return;
            long now = SystemClock.uptimeMillis(), wall = now - wall0;
            long t = now - t0;
            // The cue's own clock, while it runs: picture and blow stay on the sound.
            try { if (sound != null && sound.isPlaying()) { int pos = sound.getCurrentPosition(); if (pos > 0 && Math.abs(pos - t) > 40) { t0 = now - pos; t = pos; } } }
            catch (IllegalStateException ignored) {}
            // But the sound may never hold the opening back: an audio output that stalls (a Bluetooth headset that
            // stops taking samples) stops that clock, and the opening sat on its last frame for good (2026-12-03).
            // It falls at most a quarter second behind real time, and it is over by END plus two seconds whatever happens.
            if (t < wall - 250) { t = wall - 250; t0 = now - t; }
            if (wall >= END + 2000) { finish(true); return; }
            if (!buzzed1 && t >= LOCK) { buzzed1 = true; buzz(46, 255); }
            if (!buzzed2 && t >= ACCENT_1) { buzzed2 = true; buzz(14, 120); }
            if (!buzzed3 && t >= ACCENT_2) { buzzed3 = true; buzz(18, 160); }
            // The blow shakes the picture for a moment.
            float shake = t >= LOCK && t < LOCK + 260 ? (1f - (t - LOCK) / 260f) : 0f;
            float dx = shake * Ui.dpf(7) * (float) Math.sin(t * 0.21), dy = shake * Ui.dpf(5) * (float) Math.cos(t * 0.17);
            top.film.setTranslationX(dx); top.film.setTranslationY(dy);
            if (low != null) { low.film.setTranslationX(-dx * 0.6f); low.film.setTranslationY(dy * 0.6f); }
            if (t >= SPLIT) {
                if (!revealed) split();
                float k = Math.min(1f, (t - SPLIT) / (float) (CLEAR - SPLIT));
                float eased = k < 0.5f ? 4 * k * k * k : 1f - (float) Math.pow(-2 * k + 2, 3) / 2f;
                top.doors.open(eased);
                if (low != null) low.doors.open(eased);
            }
            if (t >= END) { finish(true); return; }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    /** The film's last frame becomes the doors; the film itself goes, and the live screens show between them. */
    private void split() {
        revealed = true;
        for (Screen s : new Screen[]{top, low}) {
            if (s == null) continue;
            Bitmap b = null;
            try { b = s.film.getBitmap(); } catch (RuntimeException | OutOfMemoryError ignored) {}
            s.film.setTranslationX(0); s.film.setTranslationY(0);
            s.film.setAlpha(0f);                 // kept alive: its player still carries the cue
            s.layer.setBackground(null);
            s.layer.setClickable(false);
            if (b != null) s.doors.cut(b);
        }
        reveal.run();
    }

    private void buzz(int ms, int amplitude) {
        try {
            android.os.Vibrator v = a.getSystemService(android.os.Vibrator.class);
            if (v == null || !v.hasVibrator()) return;
            v.vibrate(android.os.VibrationEffect.createOneShot(ms, v.hasAmplitudeControl() ? amplitude : android.os.VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (RuntimeException ignored) {}
    }

    /** A key or a touch: over at once. */
    void skip() { finish(false); }

    private void finish(boolean played) {
        if (finished) return;
        finished = true;
        Choreographer.getInstance().removeFrameCallback(tick);
        if (!revealed) { revealed = true; reveal.run(); }
        final Screen[] screens = {top, low};
        if (played) {
            for (Screen s : screens) if (s != null) s.release();
        } else {
            // Cut short: the picture and the cue go out together, quickly.
            final long from = SystemClock.uptimeMillis();
            top.layer.post(new Runnable() {
                @Override public void run() {
                    float k = Math.min(1f, (SystemClock.uptimeMillis() - from) / 180f);
                    for (Screen s : screens) if (s != null) s.layer.setAlpha(1f - k);
                    try { if (sound != null) sound.setVolume(level * (1f - k), level * (1f - k)); } catch (IllegalStateException ignored) {}
                    if (k < 1f) top.layer.postOnAnimation(this);
                    else for (Screen s : screens) if (s != null) s.release();
                }
            });
        }
        done.run();
    }
}
