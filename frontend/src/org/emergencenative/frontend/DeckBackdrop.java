// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * The lower screen's background: scored iron with a fault in it, and something alive underneath.
 *
 * A crack runs down the gap between the game cards and turns along the band above the sections: a dark opening
 * of uneven width with hairline branches and a pale broken lip. The light inside it breathes, slowly; a few
 * sparks lift out of it and drift up through the gaps. Nothing travels along it. When the player picks
 * another game the whole fault flares once. The cards cover most of it, so everything here is small and slow.
 *
 * Cost: the still parts and the blurred glow are painted once per size; a frame is one plain copy of the
 * still picture, the glow (half resolution), one hairline and a dozen and a half dots, drawn at most twenty
 * times a second (15 on battery saver, nothing after three idle minutes, nothing at all with reduced motion or while
 * a game is running or the screen is not showing).
 */
final class DeckBackdrop extends View {
    private static DeckBackdrop current;
    /** A game is on the upper screen: hold still. */
    static boolean rest;

    private static final int SPARKS = 12;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), add = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path fault = new Path(), spur = new Path(), fissure = new Path(), lip = new Path();
    private final PathMeasure measure = new PathMeasure();
    private final Matrix m = new Matrix();
    private final RectF dst = new RectF();
    private final float[] pos = new float[2];
    private final java.util.Random rnd = new java.util.Random(5);
    private final float[] sx = new float[SPARKS], sy = new float[SPARKS], svx = new float[SPARKS], svy = new float[SPARKS],
            sage = new float[SPARKS], slife = new float[SPARKS], ssize = new float[SPARKS];
    private Bitmap glow, base;
    private Shader pool, blob;
    private float length, flare, runAt = -10f, nextRun = 2.5f, clock;
    private long last, flareAt = -1;
    private final boolean simple;

    DeckBackdrop(Context c) {
        super(c);
        add.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        simple = Prefs.get(c).getBoolean(Prefs.SIMPLE_ART, false);
        for (int i = 0; i < SPARKS; i++) { slife[i] = 1; sage[i] = 2; }
        blob = new RadialGradient(0, 0, 1, new int[]{0xFFFFB08A, 0x88E0353F, 0}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
    }

    /** The player chose another game: the fault flares once and throws a few sparks. */
    static void flare() {
        DeckBackdrop d = current;
        if (d == null || Ui.still() || rest) return;
        d.flareAt = SystemClock.uptimeMillis();
        for (int i = 0; i < SPARKS; i += 3) d.spawn(i, true);
        d.invalidate();
    }

    /** Wakes it after a game ends or the screen comes back. */
    static void wake() { DeckBackdrop d = current; if (d != null) { d.last = 0; d.invalidate(); } }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); current = this; }
    @Override protected void onDetachedFromWindow() { if (current == this) current = null; super.onDetachedFromWindow(); }
    @Override protected void onVisibilityChanged(View v, int vis) { super.onVisibilityChanged(v, vis); if (vis == VISIBLE) { last = 0; invalidate(); } }
    @Override protected void onWindowVisibilityChanged(int vis) { super.onWindowVisibilityChanged(vis); if (vis == VISIBLE) { last = 0; invalidate(); } }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (w <= 0 || h <= 0) return;
        float u = Ui.dpf(1), bandY = h - 64 * u - 13 * u;
        java.util.Random r = new java.util.Random(11);
        // The crack's spine: down the gap between the cards, then along the band above the sections. Short uneven
        // steps that wander, the way stressed iron lets go.
        java.util.ArrayList<float[]> pts = new java.util.ArrayList<>();
        float x = w / 2f + 2 * u, y = 66 * u;
        pts.add(new float[]{x, y});
        while (y < bandY - 16 * u) {
            y += (4 + r.nextInt(10)) * u;
            // Mostly it creeps on from where it was; now and then it jumps sideways.
            x = Math.max(w / 2f - 4.2f * u, Math.min(w / 2f + 4.2f * u, x + (r.nextFloat() - 0.5f) * (r.nextInt(4) == 0 ? 7f : 3f) * u));
            pts.add(new float[]{x, Math.min(y, bandY - 9 * u)});
        }
        pts.add(new float[]{w / 2f + 7 * u, bandY});
        float bx = w / 2f + 7 * u;
        while (bx < w - 14 * u) {
            bx += (5 + r.nextInt(15)) * u;
            pts.add(new float[]{Math.min(bx, w - 6 * u), bandY + (r.nextFloat() - 0.45f) * (r.nextInt(4) == 0 ? 8f : 4f) * u});
        }
        int n = pts.size();
        fault.rewind(); spur.rewind(); fissure.rewind(); lip.rewind();
        for (int k = 0; k < n; k++) { float[] q = pts.get(k); if (k == 0) fault.moveTo(q[0], q[1]); else fault.lineTo(q[0], q[1]); }
        // The opening: a sliver at both ends, widest where it turns, and never the same width twice.
        float[] lx = new float[n], ly = new float[n], rx = new float[n], ry = new float[n], wd = new float[n];
        for (int k = 0; k < n; k++) {
            float[] a = pts.get(Math.max(0, k - 1)), b = pts.get(Math.min(n - 1, k + 1)), q = pts.get(k);
            float dx = b[0] - a[0], dy = b[1] - a[1], len = (float) Math.max(0.001, Math.hypot(dx, dy)), nx = -dy / len, ny = dx / len;
            float along = k / (float) (n - 1), taper = (float) Math.pow(Math.sin(Math.PI * Math.min(1f, along * 1.08f)), 0.55);
            float pinch = r.nextFloat();
            wd[k] = (0.3f + 3.4f * taper * (0.12f + 0.88f * pinch * pinch)) * u;
            float jl = (r.nextFloat() - 0.5f) * 0.9f * u, jr = (r.nextFloat() - 0.5f) * 0.9f * u;
            lx[k] = q[0] + nx * (wd[k] / 2f + jl); ly[k] = q[1] + ny * (wd[k] / 2f + jl);
            rx[k] = q[0] - nx * (wd[k] / 2f + jr); ry[k] = q[1] - ny * (wd[k] / 2f + jr);
        }
        fissure.moveTo(pts.get(0)[0], pts.get(0)[1] - 5 * u);
        for (int k = 0; k < n; k++) fissure.lineTo(lx[k], ly[k]);
        fissure.lineTo(pts.get(n - 1)[0] + 6 * u, pts.get(n - 1)[1]);
        for (int k = n - 1; k >= 0; k--) fissure.lineTo(rx[k], ry[k]);
        fissure.close();
        // Hairline branches: each leaves the spine at an angle, kinks once or twice, and thins to nothing.
        for (int b = 0; b < 14; b++) {
            // Most of them along the open band at the foot, where they can be seen.
            int at = b < 9 ? n * 3 / 5 + r.nextInt(Math.max(1, n * 2 / 5 - 2)) : 2 + r.nextInt(Math.max(1, n - 4));
            float[] a = pts.get(at - 1), q = pts.get(at), nxt = pts.get(at + 1);
            double dir = Math.atan2(nxt[1] - a[1], nxt[0] - a[0]) + (r.nextBoolean() ? 1 : -1) * Math.toRadians(32 + r.nextInt(46));
            float bw = wd[at] * (0.35f + 0.3f * r.nextFloat()), px = q[0], py = q[1];
            int segs = 2 + r.nextInt(3);
            float[] sxs = new float[segs + 1], sys = new float[segs + 1];
            sxs[0] = px; sys[0] = py;
            spur.moveTo(px, py);
            for (int sg = 1; sg <= segs; sg++) {
                float step = (5 + r.nextInt(11)) * u;
                dir += Math.toRadians(r.nextInt(51) - 25);
                px += (float) Math.cos(dir) * step; py += (float) Math.sin(dir) * step;
                if (py > bandY + 9 * u) py = bandY + 9 * u;
                sxs[sg] = px; sys[sg] = py;
                spur.lineTo(px, py);
            }
            // A thin wedge along the branch: its width at the root, nothing at the tip.
            fissure.moveTo(sxs[0], sys[0]);
            for (int sg = 1; sg <= segs; sg++) {
                float k = 1f - sg / (float) segs;
                fissure.lineTo(sxs[sg] + bw * 0.5f * k, sys[sg] - bw * 0.5f * k);
            }
            for (int sg = segs - 1; sg >= 1; sg--) {
                float k = 1f - sg / (float) segs;
                fissure.lineTo(sxs[sg] - bw * 0.5f * k, sys[sg] + bw * 0.5f * k);
            }
            fissure.close();
        }
        lip.addPath(fissure, 0.9f * u, 1.0f * u);
        measure.setPath(fault, false);
        length = measure.getLength();

        // The light from inside it, blurred once at half size: it hugs the opening and falls off quickly, the way
        // a glow from below lights only the edges of the gap it comes through.
        if (glow != null) glow.recycle();
        glow = Bitmap.createBitmap(Math.max(1, w / 2), Math.max(1, h / 2), Bitmap.Config.ARGB_8888);
        Canvas gc = new Canvas(glow);
        gc.scale(0.5f, 0.5f);
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setStyle(Paint.Style.FILL_AND_STROKE); g.setStrokeJoin(Paint.Join.ROUND);
        g.setMaskFilter(new BlurMaskFilter(9 * u, BlurMaskFilter.Blur.NORMAL));
        g.setColor(0x4AB0262F); g.setStrokeWidth(5 * u); gc.drawPath(fissure, g);
        g.setMaskFilter(new BlurMaskFilter(2.6f * u, BlurMaskFilter.Blur.NORMAL));
        g.setColor(0x8CC8303A); g.setStrokeWidth(1.2f * u); gc.drawPath(fissure, g);

        pool = new RadialGradient(w / 2f, h * 1.05f, h * 0.9f, new int[]{0xFFA52630, 0x48A52630, 0}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        // Everything that never moves (the iron, the red pool at rest, the scratches) is painted once into one
        // opaque picture, so a frame starts with a single plain copy instead of three blended full-screen fills.
        if (base != null) base.recycle();
        base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(base);
        bc.drawColor(Ui.BG);
        Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        bp.setShader(pool); bp.setAlpha(100); bc.drawRect(0, 0, w, h, bp);
        bp.setShader(Grit.scratches()); bp.setAlpha(130); bc.drawRect(0, 0, w, h, bp);
        // The broken edge catches a little light on the side away from us: a pale lip just off the opening.
        bp.setShader(null); bp.setStyle(Paint.Style.FILL); bp.setColor(0x2EF3E9D8); bc.drawPath(lip, bp);
        base.setHasAlpha(false);
        last = 0;
    }

    private void spawn(int i, boolean thrown) {
        if (length <= 0) return;
        // Most sparks leave the band above the sections (it is the open part); the rest climb out of the gutter.
        float d = rnd.nextFloat() < 0.62f ? length * (0.55f + rnd.nextFloat() * 0.45f) : length * rnd.nextFloat() * 0.55f;
        measure.getPosTan(d, pos, null);
        float u = Ui.dpf(1);
        sx[i] = pos[0]; sy[i] = pos[1];
        svx[i] = (rnd.nextFloat() - 0.5f) * (thrown ? 46 : 12) * u;
        svy[i] = -(thrown ? 30 + rnd.nextFloat() * 70 : 9 + rnd.nextFloat() * 24) * u;
        slife[i] = thrown ? 0.8f + rnd.nextFloat() * 1.1f : 2.6f + rnd.nextFloat() * 4.4f;
        ssize[i] = (0.7f + rnd.nextFloat() * rnd.nextFloat() * 1.6f) * u;
        sage[i] = 0;
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        boolean live = !Ui.still() && !rest && Ui.ambient() > 0;
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 || !live ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        clock += dt;
        float t = clock, u = Ui.dpf(1);
        if (flareAt >= 0) {
            float k = (now - flareAt) / 1500f;
            if (k >= 1f) { flareAt = -1; flare = 0; } else { float e = 1f - k; flare = e * e * (k < 0.12f ? k / 0.12f : 1f); }
        }
        float breath = live ? 0.5f + 0.5f * (float) Math.sin(t * 0.8f) * (float) Math.sin(t * 0.27f + 1.1f) : 0.5f;

        p.setStyle(Paint.Style.FILL); p.setShader(null); p.setAlpha(255);
        if (base != null) c.drawBitmap(base, 0, 0, null); else c.drawColor(Ui.BG);
        if (flare > 0.01f) {   // the pool swells only on a flare; at rest it is part of the picture above
            p.setShader(pool); p.setAlpha(Math.round(Math.min(255, 90 * flare)));
            c.drawRect(0, h * 0.35f, w, h, p);
            p.setShader(null);
        }

        // It breathes: a slow swell of the light inside, never quite regular, and nothing that travels.
        float inhale = live ? 0.5f + 0.5f * (float) Math.sin(t * 0.62f) : 0.5f;
        float swell = live ? inhale * inhale * (0.82f + 0.18f * (float) Math.sin(t * 0.21f + 1.3f)) : 0.3f;
        if (glow != null) {
            dst.set(0, 0, w, h);
            p.setAlpha(Math.round(Math.min(255, 70 + 150 * swell + 120 * flare)));
            c.drawBitmap(glow, null, dst, p);
        }
        // The opening itself is dark: there is depth in it, not a neon line.
        p.setStyle(Paint.Style.FILL); p.setColor(0xFF050303);
        c.drawPath(fissure, p);
        // Deep inside, the heat: a thread along the spine that comes up and sinks back with the breath.
        p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.MITER); p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(Ui.mix(0xFF8E1F28, 0xFFFF7A52, Math.min(1f, swell * 0.55f + flare * 0.7f)));
        p.setAlpha(Math.round(Math.min(255, 50 + 170 * swell + 80 * flare))); p.setStrokeWidth(0.8f * u);
        c.drawPath(fault, p);
        p.setAlpha(Math.round(Math.min(255, 20 + 70 * swell + 50 * flare))); p.setStrokeWidth(0.6f * u);
        c.drawPath(spur, p);
        p.setStyle(Paint.Style.FILL); p.setAlpha(255);

        if (live) {
            // Sparks.
            add.setStyle(Paint.Style.FILL);
            int count = simple ? SPARKS / 3 : SPARKS;
            for (int i = 0; i < count; i++) {
                sage[i] += dt;
                if (sage[i] > slife[i]) { if (rnd.nextFloat() < dt * 0.9f + 0.004f) spawn(i, false); else continue; }
                float life = sage[i] / slife[i];
                svx[i] += (float) Math.sin(t * 1.4f + i * 1.9f) * 9 * u * dt;
                svy[i] *= 1f - 0.2f * dt;
                sx[i] += svx[i] * dt; sy[i] += svy[i] * dt;
                float a = Math.min(1f, life * 7f) * (1f - life) * (0.65f + 0.35f * (float) Math.sin(t * 8f + i * 2.3f));
                add.setColor(Ui.alpha(Ui.mix(Ui.EMBER, Ui.BLOOD_HOT, Math.min(1f, life * 1.4f)), a));
                c.drawCircle(sx[i], sy[i], ssize[i], add);
                add.setAlpha(add.getAlpha() / 4);
                c.drawCircle(sx[i], sy[i], ssize[i] * 3f, add);
            }
            schedule();
        }
    }

    // The same pacing as the upper screen: count the display's own frames so slow motion steps evenly.
    private int skip;
    private boolean pacing;
    private final android.view.Choreographer.FrameCallback pace = new android.view.Choreographer.FrameCallback() {
        @Override public void doFrame(long nanos) {
            if (skip-- > 0 && isAttachedToWindow()) { android.view.Choreographer.getInstance().postFrameCallback(this); return; }
            pacing = false;
            invalidate();
        }
    };

    private void schedule() {
        int rate = Ui.ambient();
        if (rate <= 0) return;
        android.view.Display d = getDisplay();
        float hz = d == null ? 60f : d.getRefreshRate();
        // At the player's animation rate, up to 60 (it was held at 20, which read as judder next to cards gliding at
        // the display's rate; owner, 2026-12-06: "BUTTERY smooth"). A flare always gets every frame.
        skip = flareAt >= 0 ? 0 : Math.max(0, Math.round(hz / Math.min(rate, 60)) - 1);
        if (skip == 0) postInvalidateOnAnimation();
        else if (!pacing) { pacing = true; android.view.Choreographer.getInstance().postFrameCallback(pace); }
    }
}
