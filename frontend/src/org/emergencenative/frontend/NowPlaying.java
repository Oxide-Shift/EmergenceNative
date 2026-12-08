// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * The card that names the piece of music: small, in a corner, there for a few seconds and gone.
 *
 * It is drawn by hand so every part can move on its own clock.
 *
 * Coming in: a spark is struck at the left and runs across, dragging a red hairline behind it and shedding
 * embers. Where it stops the line flashes white and splits open into the slab, which overshoots and settles.
 * The emblem drops in spinning and lands with a ring of light thrown outward, inside a cog that spins up and
 * then keeps turning for as long as the music plays. The title and the collection are burned in from left to
 * right behind a hot edge, light runs once across the iron, and the four bars stand up one after another.
 * Along the foot of the slab runs a saw chain: its teeth travel while the piece plays, red-hot as far as the
 * piece has got, and throw sparks where the hot part ends.
 *
 * Going out it is the same in reverse and quicker: the words burn away, the emblem spins off, the slab snaps
 * shut to the line, and the line is drawn back into a spark that breaks into embers and falls.
 *
 * Nothing is drawn, and nothing asks for a frame, while it is not on screen.
 */
final class NowPlaying extends View {
    private static final long IN = 1050, HOLD = 5200, OUT = 760;
    private static final int SPARKS = 14;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG), sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path slab = new Path(), cog = new Path(), tooth = new Path();
    /** Where the piece has got, 0..1, or -1 when nothing is loaded: the launcher's Music, or the preparing screen's player. */
    interface Source { float progress(); }

    private final Source music;
    private final boolean right;
    private final float[] seed = new float[SPARKS * 3];
    private String shown = "", collection = "";
    private boolean playing;
    private long since = -1;
    private float width;
    private Shader sheen;

    /** @param right anchor to the right edge of this view instead of the left */
    NowPlaying(Context c, Source music, boolean right) {
        super(c);
        this.music = music; this.right = right;
        title.setTypeface(Ui.DISPLAY); title.setTextSize(Ui.dpf(Ui.locust ? 11.5f : 13.5f)); title.setColor(Ui.TEXT);
        title.setLetterSpacing(Ui.locust ? 0.03f : 0.08f);
        sub.setTypeface(Ui.MEDIUM); sub.setTextSize(Ui.dpf(9.5f)); sub.setColor(Ui.ACCENT_TEXT); sub.setLetterSpacing(0.24f);
        java.util.Random r = new java.util.Random(11);
        for (int i = 0; i < seed.length; i++) seed[i] = r.nextFloat();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // The cog the emblem sits in: ten square teeth on a ring of radius 1, turned while the music plays.
        int teeth = 10;
        for (int i = 0; i < teeth; i++) {
            double a = i * 2 * Math.PI / teeth, half = Math.PI / teeth;
            double a0 = a - half * 0.52, a1 = a - half * 0.36, a2 = a + half * 0.36, a3 = a + half * 0.52, next = a + 2 * half - half * 0.52;
            float root = 0.84f;
            if (i == 0) cog.moveTo(root * (float) Math.cos(a0), root * (float) Math.sin(a0));
            else cog.lineTo(root * (float) Math.cos(a0), root * (float) Math.sin(a0));
            cog.lineTo((float) Math.cos(a1), (float) Math.sin(a1));
            cog.lineTo((float) Math.cos(a2), (float) Math.sin(a2));
            cog.lineTo(root * (float) Math.cos(a3), root * (float) Math.sin(a3));
            cog.lineTo(root * (float) Math.cos(next), root * (float) Math.sin(next));
        }
        cog.close();
        cog.addCircle(0, 0, 0.66f, Path.Direction.CW);
        cog.setFillType(Path.FillType.EVEN_ODD);
        // One link of the saw chain: a raked tooth, unit width.
        tooth.moveTo(0, 0); tooth.lineTo(0.18f, -1f); tooth.lineTo(0.62f, -0.55f); tooth.lineTo(1f, 0); tooth.close();
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(Ui.dp(500), Ui.dp(96)); }

    /** Brings the card in (or restarts its stay if it is already there). */
    void show(String name, String collection, boolean playing) {
        String upper = name.toUpperCase(java.util.Locale.ROOT);
        this.collection = collection.toUpperCase(java.util.Locale.ROOT);
        this.playing = playing;
        float max = Ui.dpf(350);   // the face has no ellipsis: wide enough that no title of ours is cut
        shown = TextUtils.ellipsize(upper, title, max, TextUtils.TruncateAt.END).toString();
        float text = Math.max(Ui.measureDisplay(shown, title), sub.measureText(this.collection));
        width = Ui.dpf(64) + text + Ui.dpf(playing ? 50 : 22);
        long now = SystemClock.uptimeMillis();
        // Already up: keep it open and let the words change, rather than playing the entrance twice.
        since = since >= 0 && now - since < IN + HOLD ? now - IN : now;
        announceForAccessibility(name + ", " + collection);
        invalidate();
    }

    /** Takes the card away at once: a dialog has opened, and the card must never sit over its title or buttons. */
    void away() {
        if (since < 0) return;
        since = -1;
        invalidate();
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
    private static float ease(float v) { return Ui.OUT.getInterpolation(clamp(v)); }
    /** Out past the mark and back onto it: for things that land. */
    private static float spring(float v) {
        if (v <= 0f) return 0f;
        if (v >= 1f) return 1f;
        return 1f - (float) (Math.pow(2, -8 * v) * Math.cos(v * 9.4));
    }

    @Override protected void onDraw(Canvas c) {
        if (since < 0) return;
        long t = SystemClock.uptimeMillis() - since;
        if (t > IN + HOLD + OUT) { since = -1; return; }
        boolean still = Ui.still();
        boolean leaving = t > IN + HOLD;
        float o = leaving ? (t - IN - HOLD) / (float) OUT : 0f;   // 0..1 through the exit

        // Each part's own 0..1. The exit runs the parts in the opposite order.
        float strike = still ? 1f : ease(t / 300f);                                    // the spark's run
        float open = still ? (leaving ? 0f : 1f) : leaving ? 1f - ease((o - 0.42f) / 0.2f) : spring((t - 300) / 420f);
        float mark = still ? open : leaving ? 1f - ease((o - 0.14f) / 0.24f) : ease((t - 520) / 300f);
        float burn1 = still ? open : leaving ? 1f - ease(o / 0.3f) : ease((t - 600) / 330f);
        float burn2 = still ? open : leaving ? 1f - ease((o - 0.05f) / 0.3f) : ease((t - 700) / 330f);
        float retract = leaving ? ease((o - 0.62f) / 0.26f) : 0f;                      // the line drawn back to the left

        float h = Ui.dpf(50), pad = Ui.dpf(10);
        float l = right ? getWidth() - width - pad : pad, r = l + width, cy = getHeight() / 2f;
        float vis = clamp(open);
        float half = h / 2f * Math.max(0f, open);
        float top = cy - half, bottom = cy + half, cut = Ui.dpf(9) * vis;

        // Anchored right, the whole card arrives from the right and leaves that way, and its spark runs right to left.
        float slide = !right || still ? 0f : (leaving ? ease((o - 0.45f) / 0.55f) : 1f - ease(t / 420f)) * Ui.dpf(44);
        c.translate(slide, 0);
        if (right) { c.save(); c.scale(-1f, 1f, (l + r) / 2f, cy); }

        // The hairline, its spark, and the embers the spark sheds.
        float lineTo = leaving ? l + (r - l) * (1f - retract) : l + (r - l) * strike;
        boolean lineVisible = leaving ? o > 0.5f && retract < 1f : open < 0.98f;
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        if (lineVisible) {
            p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.95f));
            c.drawRect(l, cy - Ui.dpf(0.8f), lineTo, cy + Ui.dpf(0.8f), p);
            float glowA = leaving ? 1f : 1f - vis;
            for (int k = 4; k >= 1; k--) {
                p.setColor(Ui.alpha(Ui.EMBER, 0.14f * glowA));
                c.drawCircle(lineTo, cy, Ui.dpf(3.4f) * k, p);
            }
            p.setColor(Ui.alpha(0xFFFFFFFF, glowA));
            c.drawCircle(lineTo, cy, Ui.dpf(2.3f), p);
        }
        if (!still) {
            // Embers: thrown back along the line while the spark runs; scattered and falling when it dies.
            float age = leaving ? (o - 0.86f) / 0.14f : t / 520f;
            if (age > 0f && age < 1.6f) {
                for (int i = 0; i < SPARKS; i++) {
                    float a = seed[i * 3], b = seed[i * 3 + 1], s = seed[i * 3 + 2];
                    float born = leaving ? 0f : a * 0.75f;
                    float life = (age - born) / (leaving ? 1.3f : 0.55f);
                    if (life <= 0f || life >= 1f) continue;
                    float ox = leaving ? l + (b - 0.3f) * Ui.dpf(46) * life : l + (r - l) * ease(born / 0.58f) - Ui.dpf(26) * life * (0.4f + b);
                    float oy = cy + (s - 0.5f) * Ui.dpf(leaving ? 30 : 22) * life + Ui.dpf(leaving ? 26 : 9) * life * life;
                    p.setColor(Ui.alpha(i % 3 == 0 ? 0xFFFFFFFF : Ui.EMBER, (1f - life) * 0.95f));
                    c.drawCircle(ox, oy, Ui.dpf(0.8f + 1.5f * s) * (1f - life * 0.5f), p);
                }
            }
        }
        if (right) c.restore();
        if (open <= 0.01f) { if (!still) postInvalidateOnAnimation(); else postInvalidateDelayed(250); return; }

        // The white crack as the line splits, just for a moment.
        if (!still && !leaving && t > 280 && t < 470) {
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.85f * (1f - (t - 280) / 190f)));
            c.drawRect(l, cy - Ui.dpf(1.6f), r, cy + Ui.dpf(1.6f), p);
        }

        // The slab: a soft shadow, dark iron, a hairline of light along the top, a hot edge on the left.
        Plate.outline(slab, l, top, r, bottom, cut);
        p.setStyle(Paint.Style.STROKE); p.setShader(null);
        for (int k = 3; k >= 1; k--) {
            p.setStrokeWidth(Ui.dpf(2.4f) * k); p.setColor(Ui.alpha(0xFF000000, 0.11f * vis));
            c.drawPath(slab, p);
        }
        p.setStyle(Paint.Style.FILL); p.setColor(Ui.alpha(0xFF151011, 0.94f * vis));
        c.drawPath(slab, p);
        c.save();
        c.clipPath(slab);
        p.setColor(Ui.alpha(0xFF3A1418, 0.55f * vis));
        c.drawRect(l, top, l + Ui.dpf(70), bottom, p);
        if (sheen == null) sheen = new LinearGradient(0, 0, Ui.dpf(90), 0, new int[]{0, 0x30FFFFFF, 0}, null, Shader.TileMode.CLAMP);
        if (!still && !leaving && t > 640 && t < 1640) {
            // Light running once across the iron as it settles.
            float sx = l - Ui.dpf(90) + (width + Ui.dpf(180)) * ((t - 640) / 1000f);
            c.save(); c.translate(sx, 0); c.skew(-0.35f, 0);
            p.setShader(sheen); p.setColor(0xFFFFFFFF);
            c.drawRect(0, top, Ui.dpf(90), bottom, p);
            p.setShader(null); c.restore();
        }
        p.setColor(Ui.alpha(Ui.BLOOD_HOT, vis));
        c.drawRect(l, top, l + Ui.dpf(3), bottom, p);
        p.setColor(Ui.alpha(0xFFFFFFFF, 0.09f * vis));
        c.drawRect(l, top, r, top + Ui.dpf(1), p);
        c.restore();
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1)); p.setColor(Ui.alpha(0xFF4A3A36, vis));
        c.drawPath(slab, p);
        p.setStyle(Paint.Style.FILL);

        // The emblem: it drops in turning and lands; a ring of light is thrown outward from where it hits.
        float ex = l + Ui.dpf(32);
        if (mark > 0.01f) {
            // The cog first, under the emblem: it spins down hard as it arrives, then turns steadily with the music.
            float turn = still ? 0f : (playing ? t * 0.036f : 0f) + (leaving ? (1f - mark) * 240f : -(1f - mark) * (1f - mark) * 420f);
            c.save();
            c.translate(ex, cy); c.rotate(turn); c.scale(Ui.dpf(20.5f) * (0.6f + 0.4f * mark), Ui.dpf(20.5f) * (0.6f + 0.4f * mark));
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.alpha(0xFF5E161C, clamp(mark * 1.4f)));
            c.drawPath(cog, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.05f); p.setColor(Ui.alpha(0xFFC8303A, 0.85f * clamp(mark * 1.4f)));
            c.drawPath(cog, p);
            p.setStyle(Paint.Style.FILL);
            c.restore();
            float size = Ui.dpf(11.5f) * (leaving ? mark : 1.7f - 0.7f * mark);
            c.save();
            c.rotate((1f - mark) * (leaving ? 160f : -210f), ex, cy);
            Art.omen(c, p, ex, cy - (leaving ? 0 : (1f - mark) * Ui.dpf(16)), size, Ui.alpha(0xFFE0353F, clamp(mark * 1.6f)), Ui.alpha(0xFF160405, mark), 0);
            c.restore();
            if (!still && !leaving && t > 800 && t < 1220) {
                float k = (t - 800) / 420f;
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1.6f) * (1f - k));
                p.setColor(Ui.alpha(Ui.EMBER, 0.8f * (1f - k)));
                c.drawCircle(ex, cy, Ui.dpf(20) + Ui.dpf(20) * ease(k), p);
                p.setStyle(Paint.Style.FILL);
            }
        }

        // Title, then the collection: burned in from the left behind a hot edge (and burned away the same way).
        float tx = l + Ui.dpf(62), textRight = r - Ui.dpf(playing ? 44 : 16);
        words(c, shown, title, tx, cy - Ui.dpf(3), textRight, burn1, top, cy + Ui.dpf(1));
        words(c, collection, sub, tx, cy + Ui.dpf(13), textRight, burn2, cy + Ui.dpf(1), bottom);

        // Where the piece is, as a thread under the words.
        float pr = playing ? music.progress() : -1f;
        if (pr >= 0 && burn2 > 0.01f) {
            // A saw chain for the thread: the bar, and teeth that run along it while the piece plays. Hot as far
            // as the piece has got, cold iron beyond; sparks where the two meet.
            float y = bottom - Ui.dpf(4.5f), head = tx + (textRight - tx) * pr * burn2, pitch = Ui.dpf(7), th = Ui.dpf(3.2f);
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.1f * burn2)); c.drawRect(tx, y, textRight, y + Ui.dpf(1.2f), p);
            p.setColor(Ui.alpha(Ui.BLOOD_HOT, burn2)); c.drawRect(tx, y, head, y + Ui.dpf(1.2f), p);
            float run = still ? 0f : (t * 0.028f * Ui.dpf(1)) % pitch;
            c.save();
            c.clipRect(tx, y - th - 1, textRight, y + 1);
            for (float x = tx - pitch + run; x < textRight; x += pitch) {
                p.setColor(x + pitch * 0.5f < head ? Ui.alpha(Ui.BLOOD_HOT, burn2) : Ui.alpha(0xFFFFFFFF, 0.16f * burn2));
                c.save(); c.translate(x, y); c.scale(pitch * 0.72f, th);
                c.drawPath(tooth, p);
                c.restore();
            }
            c.restore();
            if (!still && !leaving && burn2 > 0.9f) {
                for (int i = 0; i < 4; i++) {
                    float ph = ((t + i * 173) % 520) / 520f, s = seed[i * 3 + 1];
                    p.setColor(Ui.alpha(i == 0 ? 0xFFFFFFFF : Ui.EMBER, (1f - ph) * 0.9f));
                    c.drawCircle(head + Ui.dpf(3 + 13 * s) * ph, y - th * 0.6f - Ui.dpf(7 * seed[i * 3]) * ph + Ui.dpf(5) * ph * ph, Ui.dpf(1.1f) * (1f - ph * 0.5f), p);
                }
                p.setColor(0xFFFFFFFF); c.drawCircle(head, y - th * 0.4f, Ui.dpf(1.3f), p);
            }
        }

        // Four bars keeping time; they stand up one after another. They only move like the sound.
        if (playing) {
            float bx = r - Ui.dpf(32), bw = Ui.dpf(2.5f), gap = Ui.dpf(3f), base = cy + Ui.dpf(8);
            for (int i = 0; i < 4; i++) {
                float up = still ? vis : leaving ? 1f - ease((o - 0.03f * (3 - i)) / 0.22f) : spring((t - 760 - i * 70) / 320f);
                if (up <= 0.01f) continue;
                float beat = still ? 0.5f : 0.5f + 0.5f * (float) Math.sin(t / (150.0 + i * 37) + i * 1.9) * (float) Math.sin(t / (410.0 + i * 61) + i);
                float bh = (Ui.dpf(3) + Ui.dpf(13) * Math.abs(beat)) * up;
                p.setColor(Ui.alpha(i == 1 || i == 2 ? Ui.EMBER : Ui.ACCENT_TEXT, 0.9f * clamp(up)));
                c.drawRect(bx + i * (bw + gap), base - bh, bx + i * (bw + gap) + bw, base, p);
            }
        }
        if (!still) postInvalidateOnAnimation();
        else postInvalidateDelayed(250);
    }

    /** A line of text revealed up to a moving edge, with the edge itself glowing while it travels. */
    private void words(Canvas c, String s, TextPaint paint, float x, float baseline, float limit, float k, float clipTop, float clipBottom) {
        if (k <= 0.01f) return;
        float w = Math.min(Ui.measureDisplay(s, paint), limit - x), edge = x + (w + Ui.dpf(6)) * k;
        c.save();
        c.clipRect(x - Ui.dpf(2), clipTop, edge, clipBottom);
        paint.setAlpha(255);
        Ui.drawDisplay(c, s, x, baseline, paint);
        c.restore();
        if (k < 0.995f) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.alpha(Ui.EMBER, 0.35f)); c.drawRect(edge - Ui.dpf(7), clipTop + Ui.dpf(5), edge, clipBottom - Ui.dpf(3), p);
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.9f)); c.drawRect(edge - Ui.dpf(1.5f), clipTop + Ui.dpf(5), edge, clipBottom - Ui.dpf(3), p);
        }
    }
}
