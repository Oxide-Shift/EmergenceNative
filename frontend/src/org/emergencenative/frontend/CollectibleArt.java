// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

/**
 * The collectibles' own drawings (owner, 2026-12-10: "totally reimagine the tab pop up and the card that opens up"),
 * in the launcher's crimson-on-iron style. The centre of it is the rail: every item in the game as one small tag, in
 * the game's own order with a gap between acts, crimson where found and underlined in ember where the player is, so
 * the whole hunt reads at a glance. Around it: the cut iron panel both the readout and the dossier sit on, the small
 * tags that stand for one chapter's items, and the tag-shaped tick on a row. All drawn, no pictures; nothing moves
 * once it has arrived.
 */
final class CollectibleArt {
    private CollectibleArt() {}

    private static final int LIT = 0xFFB52A35, HOT = 0xFFE0353F, DARK = 0xFF3E302C, EDGE = 0xFF6E5C56, HOLE = 0xFF140E0D;

    /** A tag, leaning a little, as a path inside the box (x, y, w, h). */
    static void tag(Path p, float x, float y, float w, float h) {
        p.rewind();
        float lean = w * 0.18f, cut = w * 0.22f;
        p.moveTo(x + lean + cut, y);
        p.lineTo(x + w, y + h * 0.06f);
        p.lineTo(x + w - lean, y + h - cut * 0.6f);
        p.lineTo(x + w - lean - cut, y + h);
        p.lineTo(x, y + h * 0.94f);
        p.lineTo(x + lean, y + cut * 0.6f);
        p.close();
    }

    /**
     * The iron panel: cut at the top left and bottom right, darker toward the bottom, with a light of the accent
     * colour in its top left corner and a hot edge running from that cut along the top.
     */
    static final class Panel extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path(), hot = new Path();
        private final int accent;
        private Shader fill, glow, edge;

        Panel(int accent) { this.accent = accent; }

        @Override protected void onBoundsChange(Rect b) {
            float l = b.left + 0.5f, t = b.top + 0.5f, r = b.right - 0.5f, bt = b.bottom - 0.5f, cut = Ui.dpf(14);
            path.rewind();
            path.moveTo(l + cut, t); path.lineTo(r, t); path.lineTo(r, bt - cut); path.lineTo(r - cut, bt);
            path.lineTo(l, bt); path.lineTo(l, t + cut); path.close();
            hot.rewind();
            hot.moveTo(l, t + cut + Ui.dpf(18)); hot.lineTo(l, t + cut); hot.lineTo(l + cut, t); hot.lineTo(l + (r - l) * 0.55f, t);
            fill = new LinearGradient(0, t, 0, bt, 0xF4241A18, 0xF40D0908, Shader.TileMode.CLAMP);
            glow = new RadialGradient(l + Ui.dpf(40), t + Ui.dpf(20), Math.max(1f, (bt - t) * 1.2f),
                    new int[]{Ui.alpha(accent, 0.30f), Ui.alpha(accent, 0f)}, null, Shader.TileMode.CLAMP);
            edge = new LinearGradient(l, 0, l + (r - l) * 0.55f, 0, accent, Ui.alpha(accent, 0f), Shader.TileMode.CLAMP);
        }

        @Override public void draw(Canvas c) {
            if (fill == null) return;
            p.setStyle(Paint.Style.FILL);
            p.setShader(fill);
            c.drawPath(path, p);
            p.setShader(glow);
            c.drawPath(path, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1)); p.setColor(0xFF4A3833);
            c.drawPath(path, p);
            p.setStrokeWidth(Ui.dpf(2)); p.setShader(edge);
            c.drawPath(hot, p);
            p.setShader(null);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * The rail: every item as a tag, left to right in the game's order, a wider gap where the act changes; on two
     * rows when one would make the tags too small to read. Found ones are crimson; the chapter the player is in is
     * lighter and underlined in ember. It always spans the width it is given. {@link #play} runs it in from the left.
     */
    static final class Rail extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tag = new Path();
        private final float capH;
        private boolean[] found = new boolean[0], here = new boolean[0];
        private int[] act = new int[0];
        private float[] xs = new float[0], ys = new float[0];
        private float tw, th;
        private long from = -1;

        Rail(Context c, float capHeightDp) { super(c); capH = Ui.dpf(capHeightDp); }

        void set(Collectibles.Set s) {
            int n = s.items.size();
            found = new boolean[n]; here = new boolean[n]; act = new int[n];
            for (int i = 0; i < n; i++) {
                Collectibles.Item it = s.items.get(i);
                found[i] = it.found; here[i] = s.here(it); act[i] = it.act;
            }
            setContentDescription(s.found + T.t(" of ") + n + T.t(" found"));
            requestLayout(); invalidate();
        }

        void play(long delay) {
            if (Ui.still()) { from = -1; invalidate(); return; }
            from = SystemClock.uptimeMillis() + delay;
            postInvalidateOnAnimation();
        }

        /** Width of the items a..b in tag widths: the tags, the gaps between them, the wider gaps between acts. */
        private float units(int a, int b) {
            float u = b - a + 0.4f * Math.max(0, b - a - 1);
            for (int i = a + 1; i < b; i++) if (act[i] != act[i - 1]) u += 0.8f;
            return u;
        }

        private int place(int w) {
            int n = found.length;
            xs = new float[n]; ys = new float[n];
            if (n == 0 || w <= 0) { tw = th = 0; return 0; }
            float capW = capH * 0.62f;
            int split = n;
            tw = Math.min(capW, w / units(0, n));
            if (tw < Ui.dpf(6) && n >= 16) {
                // Two rows, broken where an act ends if one ends near the middle.
                split = (n + 1) / 2;
                for (int d = 0; d < n / 4; d++) {
                    if (act[split - d] != act[split - d - 1]) { split -= d; break; }
                    if (split + d < n && act[split + d] != act[split + d - 1]) { split += d; break; }
                }
                tw = Math.min(capW, w / Math.max(units(0, split), units(split, n)));
            }
            th = tw / 0.62f;
            // The gaps stretch so the longer row spans the width; the other keeps the same pitch.
            int la = units(0, split) >= units(split, n) ? 0 : split, lb = la == 0 ? split : n;
            float gaps = units(la, lb) - (lb - la);
            float scale = gaps > 0 ? Math.max(1f, (w - (lb - la) * tw) / (gaps * tw)) : 1f;
            float under = Ui.dpf(5), rowGap = th * 0.3f;
            for (int row = 0, a = 0; a < n; row++) {
                int b = row == 0 ? split : n;
                float x = 0;
                for (int i = a; i < b; i++) {
                    if (i > a) x += tw * scale * (act[i] != act[i - 1] ? 1.2f : 0.4f);
                    xs[i] = x; ys[i] = row * (th + under + rowGap);
                    x += tw;
                }
                a = b;
            }
            int rows = split < n ? 2 : 1;
            return (int) Math.ceil(rows * (th + under) + (rows - 1) * rowGap);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? Ui.dp(320) : MeasureSpec.getSize(ws);
            setMeasuredDimension(w, place(w));
        }

        @Override protected void onDraw(Canvas c) {
            int n = found.length;
            if (n == 0 || tw <= 0) return;
            long now = SystemClock.uptimeMillis();
            boolean more = false;
            float per = Math.min(40f, 700f / n);
            float mark = Ui.dpf(2);
            for (int i = 0; i < n; i++) {
                float a = 1f;
                if (from > 0) {
                    a = Math.max(0f, Math.min(1f, (now - from - i * per) / 220f));
                    if (a < 1f) more = true;
                }
                if (a <= 0f) continue;
                int ia = Math.round(255 * a);
                float x = xs[i], y = ys[i] + (1f - a) * th * 0.5f;
                tag(tag, x, y, tw, th);
                p.setStyle(Paint.Style.FILL);
                p.setColor(found[i] ? (here[i] ? HOT : LIT) : here[i] ? 0xFF5E463E : DARK); p.setAlpha(ia);
                c.drawPath(tag, p);
                if (!found[i]) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, tw * 0.09f));
                    p.setColor(here[i] ? Ui.EMBER : EDGE); p.setAlpha(here[i] ? ia : ia * 3 / 4);
                    c.drawPath(tag, p);
                    p.setStyle(Paint.Style.FILL);
                }
                if (tw >= Ui.dpf(7)) {
                    p.setColor(found[i] ? 0xFF5A0E14 : HOLE); p.setAlpha(ia);
                    c.drawCircle(x + tw * 0.58f, y + th * 0.2f, tw * 0.09f, p);
                }
                if (here[i]) {
                    // The ember line under where the player is, unbroken across the chapter's tags.
                    boolean joins = i + 1 < n && here[i + 1] && ys[i + 1] == ys[i];
                    p.setColor(Ui.EMBER); p.setAlpha(ia);
                    c.drawRect(x, ys[i] + th + mark, joins ? xs[i + 1] : x + tw, ys[i] + th + mark * 2, p);
                }
            }
            p.setAlpha(255);
            if (more) postInvalidateOnAnimation(); else from = -1;
        }
    }

    /** A chapter's items as a row of small tags, filled crimson for those found (up to 14). */
    static final class Pips extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tag = new Path();
        private boolean[] found = new boolean[0];

        Pips(Context c) { super(c); }

        void set(boolean[] found) { this.found = found; requestLayout(); invalidate(); }

        @Override protected void onMeasure(int ws, int hs) {
            int h = MeasureSpec.getMode(hs) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(hs) : Ui.dp(14);
            int n = Math.min(found.length, 14);
            setMeasuredDimension(Math.round(n * h * 0.78f + Math.max(0, n - 1) * h * 0.22f), h);
        }

        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = h * 0.78f, step = w + h * 0.22f;
            for (int i = 0; i < Math.min(found.length, 14); i++) {
                tag(tag, i * step, 0, w, h - 1);
                p.setStyle(Paint.Style.FILL);
                p.setColor(found[i] ? HOT : DARK);
                c.drawPath(tag, p);
                if (!found[i]) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1f, h * 0.07f)); p.setColor(EDGE);
                    c.drawPath(tag, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setColor(found[i] ? 0xFF5A0E14 : HOLE);
                c.drawCircle(i * step + w * 0.58f, h * 0.24f, Math.max(1f, h * 0.075f), p);
            }
        }
    }

    /** The tick on a finder row: a dark tag while missing, a crimson tag with a check once found. */
    static final class Tick extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tag = new Path(), check = new Path();
        private final boolean found;

        Tick(Context c, boolean found) { super(c); this.found = found; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), tw = h * 0.78f, x = (w - tw) / 2f;
            tag(tag, x, h * 0.04f, tw, h * 0.92f);
            if (found) {
                p.setStyle(Paint.Style.FILL); p.setColor(Ui.BLOOD);
                c.drawPath(tag, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(h * 0.1f); p.setColor(0xFFFFFFFF);
                p.setStrokeCap(Paint.Cap.SQUARE); p.setStrokeJoin(Paint.Join.MITER);
                check.rewind();
                check.moveTo(x + tw * 0.26f, h * 0.52f); check.lineTo(x + tw * 0.46f, h * 0.70f); check.lineTo(x + tw * 0.78f, h * 0.32f);
                c.drawPath(check, p);
            } else {
                p.setStyle(Paint.Style.FILL); p.setColor(0xFF2E2321);
                c.drawPath(tag, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, h * 0.07f)); p.setColor(0xFF6A5852);
                c.drawPath(tag, p);
                p.setColor(HOLE);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(x + tw * 0.58f, h * 0.22f, h * 0.05f, p);
            }
        }
    }
}
