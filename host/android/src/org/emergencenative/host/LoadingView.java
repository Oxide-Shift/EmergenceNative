// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * The game's start picture with the shader bar on it. The launcher hands over the background (the game's key art,
 * blurred, darkened and drained of most colour) and the logo with its place, so the first frame here is the last
 * frame the launcher showed. Drawn by hand over that:
 *
 *   - the status, in bone with a short red rule ("Preparing shaders", or "Starting game" before the list begins
 *     and once it is done);
 *   - a segmented bar seated in an iron channel: the filled part is one continuous strip cut by the segment shapes,
 *     so the last segment fills partway, with a thin hot line at its leading edge and no glow anywhere else;
 *   - the percentage, with the time passed under it; on the right the estimate and the count of prepared
 *     combinations, worded as estimates ("About 2 min", "Estimating time", "Still preparing");
 *   - one quiet line about what this is.
 *
 * It redraws only when something visible changed (at most ten times a second, from the host's poll), never
 * animates on its own, and allocates nothing per frame: the segment shapes are built once per size.
 */
final class LoadingView extends View {
    private static final int SEGMENTS = 34;
    private static final int BONE = 0xFFEFE6D6, MUTED = 0xFF9A8F86, HOT = 0xFFE0353F, EMPTY = 0xFF302725,
            FILL_TOP = 0xFFA52630, FILL_LOW = 0xFF7A2029, CHANNEL = 0xFF140E0D;

    // text: 0 preparing, 1 starting game, 2 estimated time left, 3 "%s elapsed", 4 prepared, 5 footer (why it takes
    //       a while), 6 "About %d min", 7 "About %d sec", 8 estimating time, 9 still preparing,
    //       10 "a few minutes the first time" (optional), 11 the facts' heading (optional)
    private final String[] text;
    /** Things worth knowing, one at a time while shaders are prepared, so the wait is not just a bar (may be null). */
    private final String[] facts;
    // Each fact stays long enough to read twice, with an unhurried fade either side (owner, 2026-12-08: hold longer,
    // change more slowly).
    private static final long FACT_MS = 15000, FACT_FADE = 1400;
    /** From the "Did you know" heading's baseline to the fact's first, in layout units. */
    private static final float HEAD_GAP = 60f;
    private long factsFrom = -1;
    private int factShown = -1;
    private String[] factLines = new String[0];
    private float factSize;
    private final Paint factPaint = new Paint(Paint.ANTI_ALIAS_FLAG), eyebrow = new Paint(Paint.ANTI_ALIAS_FLAG),
            lead = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Bitmap bg, logo;
    private final float[] logoAt;
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), solid = new Paint(Paint.ANTI_ALIAS_FLAG),
            caption = new Paint(Paint.ANTI_ALIAS_FLAG), pct = new Paint(Paint.ANTI_ALIAS_FLAG),
            pctSign = new Paint(Paint.ANTI_ALIAS_FLAG), value = new Paint(Paint.ANTI_ALIAS_FLAG),
            label = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG), hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path segments = new Path();
    private final RectF dst = new RectF();
    private int builtW, builtH;
    private float barLeft, barTop, barW, barH;

    private static final int WAITING = 0, PREPARING = 1, DONE = 2;
    private int phase = WAITING;
    private float fraction;
    private long lastDone = -1, lastTotal = -1, lastLeft = Long.MIN_VALUE, lastElapsed = -1;
    private String percentText = "", leftText = "", elapsedText = "", countText = "";
    private final String captionPrep, captionStart, labelLeft, labelPrepared;

    LoadingView(Context c, Bitmap bg, Bitmap logo, float[] logoAt, String[] text, String[] facts) {
        super(c);
        this.bg = bg; this.logo = logo; this.logoAt = logoAt; this.text = text;
        // A different order every start, so a long first preparation and the next short one do not repeat the same few.
        if (facts != null && facts.length > 0) {
            java.util.List<String> l = new java.util.ArrayList<>(java.util.Arrays.asList(facts));
            java.util.Collections.shuffle(l);
            this.facts = l.toArray(new String[0]);
        } else this.facts = null;
        java.util.Locale lc = java.util.Locale.getDefault();
        captionPrep = text[0].toUpperCase(lc); captionStart = text[1].toUpperCase(lc);
        labelLeft = text[2]; labelPrepared = text[4];
        Typeface display;
        try { display = Typeface.createFromAsset(c.getAssets(), "locust.ttf"); }
        catch (RuntimeException e) { display = Typeface.create("sans-serif-condensed", Typeface.BOLD); }
        Typeface body = Typeface.create("sans-serif", Typeface.NORMAL), medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        caption.setTypeface(display); caption.setColor(BONE); caption.setLetterSpacing(0.08f);
        pct.setTypeface(display); pct.setColor(BONE);
        pctSign.setTypeface(medium); pctSign.setColor(BONE);
        value.setTypeface(medium); value.setColor(BONE); value.setFontFeatureSettings("tnum");
        label.setTypeface(body); label.setColor(MUTED);
        small.setTypeface(body); small.setColor(MUTED); small.setFontFeatureSettings("tnum");
        hint.setTypeface(body); hint.setColor(0xFFA59A90); hint.setTextAlign(Paint.Align.CENTER);
        lead.setTypeface(medium); lead.setColor(BONE); lead.setTextAlign(Paint.Align.CENTER);
        eyebrow.setTypeface(medium); eyebrow.setColor(HOT); eyebrow.setLetterSpacing(0.22f); eyebrow.setTextAlign(Paint.Align.CENTER);
        factPaint.setTypeface(body); factPaint.setColor(0xFFD9CFC2); factPaint.setTextAlign(Paint.Align.CENTER);
        for (Paint p : new Paint[]{caption, pct, pctSign, value, label, small, hint, lead, eyebrow, factPaint}) p.setShadowLayer(6, 0, 2, 0xC0000000);
        setContentDescription(text[1]);
    }

    /** Before the list starts: picture, logo and "Starting game". */
    void waiting() { if (phase != WAITING) { phase = WAITING; setContentDescription(text[1]); invalidate(); } }

    /** The list is done and the game is about to show itself: the bar full, "Starting game". */
    void done() { if (phase != DONE) { phase = DONE; fraction = 1f; setContentDescription(text[1]); invalidate(); } }

    /**
     * The bar's state: counts, seconds left (-1 still estimating, -2 no progress for a while), seconds passed.
     * Text is only built, and the view only redrawn, when one of the numbers changed.
     */
    void progress(long done, long total, long leftSeconds, long elapsedSeconds) {
        if (phase == PREPARING && done == lastDone && total == lastTotal && leftSeconds == lastLeft && elapsedSeconds == lastElapsed) return;
        java.util.Locale lc = java.util.Locale.getDefault();
        if (done != lastDone || total != lastTotal) {
            countText = String.format(lc, "%,d / %,d", done, total);
            // Rounded down and held below 100 until the phase is confirmed finished.
            int p = (int) Math.min(99, 100 * done / Math.max(1, total));
            percentText = String.valueOf(p);
            fraction = Math.min(0.999f, done / (float) Math.max(1, total));
            if (phase != PREPARING || p % 25 == 0) setContentDescription(text[0] + " " + p + "%");
        }
        if (leftSeconds != lastLeft) {
            if (leftSeconds == -1) leftText = text[8];
            else if (leftSeconds == -2) leftText = text[9];
            else if (leftSeconds >= 90) leftText = String.format(lc, text[6], (leftSeconds + 30) / 60);
            else leftText = String.format(lc, text[7], Math.max(10, (leftSeconds + 9) / 10 * 10));
        }
        if (elapsedSeconds != lastElapsed) elapsedText = String.format(lc, text[3], clock(elapsedSeconds));
        lastDone = done; lastTotal = total; lastLeft = leftSeconds; lastElapsed = elapsedSeconds;
        phase = PREPARING;
        invalidate();
    }

    private static String clock(long s) { return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w == builtW && h == builtH) return;
        builtW = w; builtH = h;
        float u = h / 1080f;
        barW = Math.min(1280 * u, w - 160 * u); barH = 38 * u; barLeft = (w - barW) / 2f; barTop = h * 0.44f - barH / 2f;
        float gap = 6 * u, sw = (barW - gap * (SEGMENTS - 1)) / SEGMENTS, lean = barH * 0.32f;
        segments.rewind();
        for (int i = 0; i < SEGMENTS; i++) {
            float x = barLeft + i * (sw + gap);
            segments.moveTo(x + lean, barTop); segments.lineTo(x + sw + lean, barTop);
            segments.lineTo(x + sw, barTop + barH); segments.lineTo(x, barTop + barH); segments.close();
        }
        fill.setShader(new LinearGradient(0, barTop, 0, barTop + barH, FILL_TOP, FILL_LOW, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float u = h / 1080f, cx = w / 2f;
        if (bg != null) { dst.set(0, 0, w, h); c.drawBitmap(bg, null, dst, pic); } else c.drawColor(0xFF0B0808);
        if (logo != null) { dst.set(logoAt[0] * w, logoAt[1] * h, logoAt[2] * w, logoAt[3] * h); c.drawBitmap(logo, null, dst, pic); }

        // Status: bone lettering, a short red rule before it.
        String status = phase == PREPARING ? captionPrep : captionStart;
        caption.setTextSize(32 * u);
        float sw = caption.measureText(status), rule = 40 * u, gap = 20 * u;
        float sx = cx - (sw + rule + gap) / 2f, sy = h * 0.392f;
        solid.setColor(HOT);
        c.drawRect(sx, sy - 13 * u, sx + rule, sy - 9 * u, solid);
        c.drawText(status, sx + rule + gap, sy, caption);
        if (phase == WAITING) return;

        // The channel the segments sit in: dark, with a dark lip above and a faint light lip below.
        solid.setColor(CHANNEL);
        c.drawRect(barLeft - 10 * u, barTop - 7 * u, barLeft + barW + 10 * u + barH * 0.32f, barTop + barH + 7 * u, solid);
        solid.setColor(0x66000000);
        c.drawRect(barLeft - 10 * u, barTop - 7 * u, barLeft + barW + 10 * u + barH * 0.32f, barTop - 4 * u, solid);
        solid.setColor(0x14FFFFFF);
        c.drawRect(barLeft - 10 * u, barTop + barH + 5 * u, barLeft + barW + 10 * u + barH * 0.32f, barTop + barH + 7 * u, solid);
        // Empty metal, then the fill as one strip cut by the segment shapes, then the hot leading line.
        solid.setColor(EMPTY);
        c.drawPath(segments, solid);
        float edge = barLeft + (barW + barH * 0.32f) * fraction;
        c.save();
        c.clipPath(segments);
        c.clipRect(barLeft - 2 * u, barTop, edge, barTop + barH);
        c.drawRect(barLeft - 2 * u, barTop, edge, barTop + barH, fill);
        c.restore();
        if (phase == PREPARING && fraction > 0f) {
            c.save();
            c.clipPath(segments);
            solid.setColor(HOT);
            c.drawRect(edge - 3 * u, barTop, edge, barTop + barH, solid);
            c.restore();
        }
        if (phase == DONE) return;

        // The percentage, the time passed under it; the estimate and the count on the right.
        // The percentage is the thing people watch: large, with a % sign of matching weight (the heading face has no
        // % glyph, so the sign is the medium sans at nearly the digits' height, sitting on the same baseline).
        float base = barTop + barH + 132 * u;
        pct.setTextSize(124 * u); pctSign.setTextSize(96 * u);
        c.drawText(percentText, barLeft, base, pct);
        c.drawText("%", barLeft + pct.measureText(percentText) + 10 * u, base, pctSign);
        small.setTextSize(21 * u);
        c.drawText(elapsedText, barLeft + 2 * u, base + 40 * u, small);
        base -= 28 * u;   // the lines below keep their places

        value.setTextSize(38 * u); label.setTextSize(19 * u);
        float right = barLeft + barW, colGap = 64 * u, vy = barTop + barH + 74 * u, ly = vy + 34 * u;
        float w2 = Math.max(value.measureText(countText), label.measureText(labelPrepared));
        float x2 = right - w2;
        c.drawText(countText, x2, vy, value);
        c.drawText(labelPrepared, x2, ly, label);
        float w1 = Math.max(value.measureText(leftText), label.measureText(labelLeft));
        float x1 = x2 - colGap - w1;
        c.drawText(leftText, x1, vy, value);
        c.drawText(labelLeft, x1, ly, label);

        // What is happening, in plain words: the first time takes minutes, and why.
        float textW = barW + barH * 0.32f;
        if (text.length > 10 && text[10] != null && !text[10].isEmpty()) {
            fit(lead, text[10], 27 * u, textW);
            c.drawText(text[10], cx, base + 112 * u, lead);
        }
        fit(hint, text[5], 21 * u, textW);
        c.drawText(text[5], cx, base + 148 * u, hint);
        // Near the foot of the screen, apart from the numbers: its last line sits a fixed margin above the bottom edge,
        // and never climbs into the explanation above it.
        // Wider than the bar (owner, 2026-12-09: "let it go wider"), so most facts take two lines, not three.
        drawFact(c, cx, h - 70 * u, base + 190 * u, u, Math.min(w * 0.86f, textW * 1.2f));
    }

    /** Shrinks a paint's size from want until s fits in maxW. */
    private static void fit(Paint p, String s, float want, float maxW) {
        p.setTextSize(want);
        float w = p.measureText(s);
        if (w > maxW) p.setTextSize(want * maxW / w);
    }

    /** One fact at a time, fading in and out, changing every FACT_MS. Frames are asked for only while it fades. */
    private void drawFact(Canvas c, float cx, float bottom, float top, float u, float maxW) {
        if (facts == null || phase != PREPARING) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (factsFrom < 0) factsFrom = now;
        long t = now - factsFrom;
        int i = (int) ((t / FACT_MS) % facts.length);
        long in = t % FACT_MS;
        float a = in < FACT_FADE ? in / (float) FACT_FADE : in > FACT_MS - FACT_FADE ? (FACT_MS - in) / (float) FACT_FADE : 1f;
        a = a * a * (3f - 2f * a);   // eased, so the fade starts and settles softly
        if (i != factShown) {
            factShown = i;
            // Up to three lines, broken at spaces; a longer fact gets a slightly smaller size rather than a fourth line.
            // Large enough to draw the eye while it loads (owner, 2026-12-09: "both bigger"), and kept clear of the
            // explanation above: a fact that would reach it is set smaller.
            for (factSize = 29 * u; ; factSize -= 1.5f * u) {
                factPaint.setTextSize(factSize);
                factLines = wrap(factPaint, facts[i], maxW);
                float block = HEAD_GAP * u + (factLines.length - 1) * factSize * 1.36f;
                if ((factLines.length <= 3 && block <= bottom - top) || factSize <= 20 * u) break;
            }
            // Even lines rather than a full line and a lone word: narrow the measure while the count holds.
            if (factLines.length > 1) {
                int n = factLines.length;
                for (float w = maxW * 0.95f; w > maxW * 0.5f; w -= maxW * 0.03f) {
                    String[] t2 = wrap(factPaint, facts[i], w);
                    if (t2.length != n) break;
                    factLines = t2;
                }
            }
        }
        factPaint.setTextSize(factSize);
        float step = factSize * 1.36f;
        float first = bottom - (factLines.length - 1) * step;   // baseline of the first line
        float head = Math.max(top, first - HEAD_GAP * u);
        first = head + HEAD_GAP * u;
        if (text.length > 11 && text[11] != null) {
            eyebrow.setTextSize(34 * u);   // the heading larger than the fact under it
            eyebrow.setAlpha(Math.round(255 * a));
            c.drawText(text[11].toUpperCase(java.util.Locale.getDefault()), cx, head, eyebrow);
        }
        factPaint.setAlpha(Math.round(255 * a));
        for (int k = 0; k < factLines.length; k++) c.drawText(factLines[k], cx, first + k * step, factPaint);
        if (in < FACT_FADE || in > FACT_MS - FACT_FADE) postInvalidateOnAnimation();
        else postInvalidateDelayed(FACT_MS - FACT_FADE - in);
    }

    /** s broken at spaces into lines no wider than maxW (a word longer than a line is cut where it must be). */
    private static String[] wrap(Paint p, String s, float maxW) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        String rest = s.trim();
        while (!rest.isEmpty()) {
            int n = p.breakText(rest, true, maxW, null);
            if (n >= rest.length()) { out.add(rest); break; }
            int cut = rest.lastIndexOf(' ', n);
            if (cut <= 0) cut = Math.max(1, n);
            out.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        return out.toArray(new String[0]);
    }

    /** The game has the screen now: the pictures go, and nothing here asks for frames again. */
    void release() {
        if (bg != null) bg.recycle();
        if (logo != null) logo.recycle();
    }
}
