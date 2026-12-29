// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The walkthrough's upper screen on a two-screen device (owner, 2026-12-06: "it's all lower screen, let's make it
 * use both"). The lower screen keeps the light on the real controls and a short card with the buttons; up here
 * each step is told large: its chapter and count, its title, the explanation, and a picture when one says it
 * better (the checklist, the two screens). A step about the library lets the game's artwork show through.
 */
final class TourStage extends FrameLayout {
    private final View shade;
    private final LinearLayout col;
    private final TextView count, title, body;
    private final FrameLayout slot;
    private boolean first = true;
    /** One screen (owner, 2026-12-27: "the two screen version is so much prettier"): this stage, with the deck's parts laid over it. */
    private final boolean solo;
    /** One screen: under the words, the step's own button when a picture has the other side (TourDeck fills it). */
    final FrameLayout foot;

    TourStage(Context c) { this(c, false); }

    TourStage(Context c, boolean solo) {
        super(c);
        this.solo = solo;
        setClickable(false);
        shade = new Iron(c);
        ((Iron) shade).solo = solo;
        addView(shade, Kit.fill());
        // The words on the left, the picture (when there is one) on the right: the upper screen is wide, not tall.
        col = new LinearLayout(c);
        col.setOrientation(LinearLayout.HORIZONTAL);
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.setPadding(Ui.dp(64), Ui.dp(28), Ui.dp(56), Ui.dp(28));
        col.setClipChildren(false); col.setClipToPadding(false);
        LinearLayout words = Kit.column(c);
        Kit.Seal mark = new Kit.Seal(c, Art.TALONS, Ui.BLOOD);
        words.addView(mark, new LinearLayout.LayoutParams(Ui.dp(34), Ui.dp(34)));
        count = Ui.eyebrow(c, "", Ui.ACCENT_TEXT);
        Kit.add(words, count, -2, -2, 14);
        title = Ui.display(c, "", Ui.locust ? 30 : 34, Ui.TEXT);
        title.setShadowLayer(Ui.dp(10), 0, Ui.dp(2), 0xFF000000);
        Kit.add(words, title, -1, -2, solo ? 0 : 6);
        // a blood-red rule under the title, hot at the start and fading out
        View rule = new View(c);
        rule.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFE0301E, 0xFF8A1A14, 0x008A1A14}));
        Kit.add(words, rule, Ui.dp(320), Ui.dp(3), 10);
        body = Ui.text(c, "", 17.5f, Ui.SECOND);
        body.setLineSpacing(Ui.dpf(3), 1f);
        Kit.add(words, body, -1, -2, 14);
        foot = new FrameLayout(c);
        foot.setClipChildren(false);
        if (solo) {   // the count is in the strip along the top, and height is short
            mark.setVisibility(GONE); count.setVisibility(GONE);
            words.setClipChildren(false);
            Kit.add(words, foot, -1, -2, 12);
            clear(0, 0, 0, 0);
        }
        col.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        slot = new FrameLayout(c);
        slot.setClipChildren(false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.leftMargin = Ui.dp(40);
        col.addView(slot, sp);
        addView(col, new LayoutParams(-1, -1));
        art(false);
    }

    static final int STRIP = 40, BAR = 62;   // one screen: the deck's strip above and its buttons below, dp

    /** One screen: between the strip and the fissure, and clear of a camera cutout. */
    void clear(int l, int t, int r, int b) {
        col.setPadding(l + Ui.dp(48), t + Ui.dp(STRIP), r + Ui.dp(SIDE), b + Ui.dp(BAR + 24));
        ((Iron) shade).foot = b;
    }
    static final int SIDE = 40;

    /** One screen: how much of the width the deck's centrepiece gets on a step without a picture of its own. */
    static float share(Tour.Step s) { return s.action == null ? 0.36f : 0.43f; }

    /** The art behind shows through (a step about the games), or the stage is dark iron. */
    private void art(boolean through) {
        ((Iron) shade).through = through;
        shade.invalidate();
    }

    /** The words' own band is told to the iron, which darkens the art behind them there (see Iron.band). */
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        View words = col.getChildAt(0);
        if (words != null && words.getHeight() > 0) ((Iron) shade).band(col.getTop() + words.getTop(), col.getTop() + words.getBottom());
    }

    /**
     * The stage behind the words: black iron, a fissure of red light breaking across it with embers rising out of
     * it, and the Crimson Omen large and faint behind everything. With the game's art showing through, the iron
     * thins to the right so the picture carries the screen.
     */
    static final class Iron extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path crack = new Path();
        private final Kit.Seal omen;
        boolean through, solo;
        int foot;
        /**
         * Where the step's words stand, top and bottom. With the art showing through, the library behind is still a
         * lit page: its tagline and its buttons ghosted right behind the sentences (Thor, 2026-12-24). The iron is
         * thicker in this one band, nearly solid where the lines start and thinning to the right, feathered above
         * and below; the art still carries the rest of the screen.
         */
        private float bandTop, bandBottom;
        private Shader[] bandShade;
        private static final int STRIPS = 48;   // fine enough that no step between two shows

        // One screen: the games' key art, faint, behind a step that has no picture of its own (the deck has it on two).
        private android.graphics.Bitmap art, artWas;
        private float artAlpha, artAlphaWas;
        private long artAt;
        private final Paint ap = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Matrix am = new android.graphics.Matrix();
        void art(android.graphics.Bitmap b, float alpha) {
            if (b == art && alpha == artAlpha) return;
            artWas = art; artAlphaWas = artAlpha; art = b; artAlpha = alpha; artAt = android.os.SystemClock.uptimeMillis();
            invalidate();
        }
        private void drawArt(Canvas c, android.graphics.Bitmap b, float alpha, float w, float h) {
            if (b == null || alpha <= 0.01f) return;
            float left = w * 0.36f, wide = w - left;
            float drift = Ui.still() ? 0f : 0.5f - 0.5f * (float) Math.cos((android.os.SystemClock.uptimeMillis() - t0) / 9000.0);
            float k = Math.max(wide / b.getWidth(), h / b.getHeight()) * (1.05f + 0.07f * drift);
            am.setScale(k, k);
            am.postTranslate(left + (wide - b.getWidth() * k) / 2f, (h - b.getHeight() * k) * 0.35f);
            ap.setAlpha(Math.round(255 * alpha));
            c.save();
            c.clipRect(left, 0, w, h);
            c.drawBitmap(b, am, ap);
            c.restore();
        }
        private void drawArts(Canvas c, float w, float h) {
            float in = Ui.still() ? 1f : Math.min(1f, (android.os.SystemClock.uptimeMillis() - artAt) / 700f);
            if (art == null && (artWas == null || in >= 1f)) return;
            drawArt(c, artWas, artAlphaWas * (1f - in), w, h);
            drawArt(c, art, artAlpha * in, w, h);
            // out of the iron on the left, and down into the dark where the buttons stand
            p.setColor(0xFFFFFFFF);
            p.setShader(new LinearGradient(w * 0.36f, 0, w * 0.80f, 0, 0xFF0C0808, 0x000C0808, Shader.TileMode.CLAMP));
            c.drawRect(w * 0.35f, 0, w, h, p);
            p.setShader(new LinearGradient(0, h * 0.55f, 0, h * 0.86f, 0x00070505, 0xFF070505, Shader.TileMode.CLAMP));
            c.drawRect(0, h * 0.55f, w, h, p);
            p.setShader(null);
        }

        void band(float top, float bottom) {
            if (top == bandTop && bottom == bandBottom) return;
            bandTop = top; bandBottom = bottom; bandShade = null;
            if (through) invalidate();
        }

        private void drawBand(Canvas c, float w) {
            float feather = Ui.dpf(46), t = bandTop - feather, b = bandBottom + feather, k = feather / (b - t);
            if (bandShade == null) {
                bandShade = new Shader[STRIPS];
                for (int i = 0; i < STRIPS; i++) {
                    // solid to just under half-way across, then easing off towards the right edge
                    float x = (i + 0.5f) / STRIPS, a = x < 0.45f ? 0.86f : 0.86f - 0.40f * (x - 0.45f) / 0.55f;
                    int ink = Ui.alpha(0xFF050303, a);
                    bandShade[i] = new LinearGradient(0, t, 0, b, new int[]{0x00050303, ink, ink, 0x00050303}, new float[]{0f, k, 1f - k, 1f}, Shader.TileMode.CLAMP);
                }
            }
            for (int i = 0; i < STRIPS; i++) {
                p.setShader(bandShade[i]);
                c.drawRect(Math.round(w * i / STRIPS), t, Math.round(w * (i + 1) / STRIPS), b, p);   // whole pixels: no seams
            }
            p.setShader(null);
        }

        private final float[] ex = new float[28], ey = new float[28], es = new float[28];
        private long t0 = android.os.SystemClock.uptimeMillis();

        Iron(Context c) {
            super(c);
            omen = new Kit.Seal(c, Art.TALONS, Ui.BLOOD);
            java.util.Random r = new java.util.Random(7);
            for (int i = 0; i < ex.length; i++) { ex[i] = r.nextFloat(); ey[i] = r.nextFloat(); es[i] = 0.4f + r.nextFloat(); }
            // No blur filter: it needs software drawing, which cannot draw the omen's hardware bitmap (crashed on the
            // Thor, 2026-12-06). The glow is three widening strokes, each fainter.
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            int s = (int) (h * 1.15f);
            omen.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY));
            omen.layout(0, 0, s, s);
            // A jagged break from the lower left towards the upper right, as in the opening.
            crack.rewind();
            java.util.Random r = new java.util.Random(31);
            // Kept low (under the words and the cards), so it never strikes through text.
            // One screen: the break runs just over the buttons, which stand on the dark below it.
            float base = solo ? h - foot - Ui.dpf(BAR + 2) : h, top = solo ? base - Ui.dpf(14) : h * 0.88f;
            float x = -w * 0.02f, y = base;
            crack.moveTo(x, y);
            if (solo) {   // up and down between the two, no two teeth alike
                boolean up = true;
                while (x < w * 1.02f) {
                    x += w * (0.012f + r.nextFloat() * 0.045f);
                    float deep = r.nextFloat();
                    crack.lineTo(x, up ? top + (base - top) * 0.45f * deep : base - (base - top) * 0.45f * deep);
                    if (r.nextFloat() < 0.8f) up = !up;
                }
                return;
            }
            while (x < w * 1.02f) { x += w * (0.03f + r.nextFloat() * 0.05f); y -= h * (0.004f + r.nextFloat() * 0.02f) - h * 0.006f * (r.nextFloat() - 0.5f) * 4; crack.lineTo(x, Math.max(top, y)); }
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            // the iron (opaque paint: the embers' fading colour would otherwise carry into the next frame's iron)
            p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF);
            p.setShader(new LinearGradient(0, 0, w, 0, through ? new int[]{0xF6060404, 0xDC070505, 0x66060404} : new int[]{0xFF070505, 0xFF0D0909, 0xFF0A0707},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            if (through && bandBottom > bandTop) drawBand(c, w);
            if (solo) drawArts(c, w, h);
            p.setShader(new android.graphics.RadialGradient(w * 0.12f, h * 1.05f, h * 0.9f, 0x55A01818, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            // the omen, large and faint, to the right
            if (!through && art == null) {
                c.save();
                c.translate(w - omen.getWidth() * 0.72f, (h - omen.getHeight()) / 2f);
                c.saveLayerAlpha(0, 0, omen.getWidth(), omen.getHeight(), 16);
                omen.draw(c);
                c.restore(); c.restore();
            }
            // the fissure: a wide red glow, then the hot core
            float breathe = Ui.still() ? 0.8f : 0.7f + 0.3f * (float) Math.sin((android.os.SystemClock.uptimeMillis() - t0) / 900.0);
            glow.setStyle(Paint.Style.STROKE); glow.setStrokeJoin(Paint.Join.ROUND); glow.setStrokeCap(Paint.Cap.ROUND);
            float[] wide = {26, 14, 7}, strength = {0.10f, 0.20f, 0.38f};
            for (int i = 0; i < wide.length; i++) {
                glow.setStrokeWidth(Ui.dpf(wide[i])); glow.setColor(Ui.alpha(0xFFE0301E, strength[i] * breathe));
                c.drawPath(crack, glow);
            }
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2)); p.setColor(Ui.alpha(0xFFFFB27A, 0.9f * breathe));
            p.setStrokeJoin(Paint.Join.MITER);
            c.drawPath(crack, p);
            p.setStyle(Paint.Style.FILL);
            // embers rising out of it
            if (!Ui.still()) {
                float sec = (android.os.SystemClock.uptimeMillis() - t0) / 1000f;
                for (int i = 0; i < ex.length; i++) {
                    float k = (sec * 0.05f * es[i] + ey[i]) % 1f;
                    float x = ex[i] * w + (float) Math.sin(sec * es[i] + i) * Ui.dpf(10);
                    float y = h * (1f - k);
                    p.setColor(Ui.alpha(0xFFFF7A3A, 0.65f * (1f - k)));
                    c.drawCircle(x, y, Ui.dpf(1.2f + es[i]), p);
                }
                Ui.nextFrame(this);
            }
        }
    }

    void show(final String chapterCount, final Tour.Step s) {
        Runnable fill = () -> {
            count.setText(chapterCount);
            title.setText(s.title);
            body.setText(s.text());
            body.setVisibility(s.text() == null || s.text().isEmpty() ? GONE : VISIBLE);
            slot.removeAllViews();
            View v = s.top != null ? s.top.get() : null;
            if (v != null) {
                if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
                // Cards get a set width; the words keep at least half the screen.
                boolean wide = "wide".equals(v.getTag());   // a controls card: rows of keys and words side by side
                // The install board too: it fills whatever width it is offered, and offered all of it, it left the
                // step's title and words no room at all: the two install steps showed the board and nothing to say
                // what the step was (Thor, 2026-12-24; the lower screen only says "Read more on the top screen").
                boolean board = v instanceof InstallsCard;
                boolean card = wide || board || v instanceof FoundCard || "needs".equals(v.getTag());
                int cw = wide ? Math.min(Ui.dp(540), getWidth() / 2 - Ui.dp(10)) : board ? Math.min(Ui.dp(460), getWidth() / 2 - Ui.dp(30)) : Math.min(Ui.dp(420), getWidth() / 2 - Ui.dp(60));
                if (solo) {
                    int most = getHeight() - col.getPaddingTop() - col.getPaddingBottom();
                    if (v instanceof Tour.Squeezable) for (int level = 0; level <= 2; level++) {
                        ((Tour.Squeezable) v).squeeze(level);
                        v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                        if (v.getMeasuredHeight() <= most) break;
                    }
                    Shrink in = new Shrink(getContext(), v, false);
                    in.most = most;
                    slot.addView(in, new LayoutParams(card ? cw : getWidth() / 2 - Ui.dp(40), -2));
                } else slot.addView(v, new LayoutParams(card ? cw : -2, -2));
                title.setTextSize(titleSp = v != null && card ? (Ui.locust ? 26 : 30) : (Ui.locust ? 30 : 34));
            } else if (solo) {   // the deck's centrepiece stands here
                slot.addView(new View(getContext()), new LayoutParams(Math.round(getWidth() * share(s)), 1));
                title.setTextSize(titleSp = Ui.locust ? 28 : 32);
            }
            slot.setVisibility(v == null && !solo ? GONE : VISIBLE);
            art(s.showArt);
            shown = s;
            if (solo) {
                java.util.List<android.graphics.Bitmap> all = GameArt.tour(getContext());
                boolean bare = v == null && s.action != null && !all.isEmpty();   // reading steps have the art in its steel frame
                if (bare) { ((Iron) shade).art(all.get(piece % all.size()), piece == 0 ? 0.55f : 0.42f); piece++; }
                else ((Iron) shade).art(null, 0f);
            }
            fitWords();
        };
        if (solo && getWidth() == 0) { post(() -> { if (getWidth() > 0) show(chapterCount, s); }); return; }
        if (Ui.still() || first) {
            first = false;
            fill.run();
            if (instant && !Ui.still()) {   // a first start: the stage is there at once, only the words come in
                col.setAlpha(0f); col.setTranslationX(Ui.dpf(24));
                col.animate().alpha(1f).translationX(0f).setStartDelay(250).setDuration(420).setInterpolator(Ui.OUT).start();
            } else if (!Ui.still()) { setAlpha(0f); animate().alpha(1f).setDuration(420).start(); }
            return;
        }
        col.animate().alpha(0f).translationX(-Ui.dpf(18)).setDuration(150).withEndAction(() -> {
            fill.run();
            col.setTranslationX(Ui.dpf(24));
            col.animate().alpha(1f).translationX(0f).setDuration(320).setInterpolator(Ui.OUT).start();
        }).start();
    }

    private Tour.Step shown;
    private int piece;
    private float titleSp = 30f;

    /** The step's words changed while it is on screen. */
    void words(Tour.Step s) {
        if (s != shown || s.text() == null || s.text().contentEquals(body.getText())) return;
        body.setText(s.text());
        fitWords();
    }

    /**
     * Long words beside a card ran down into the glowing fissure (Thor, 2026-12-27; other languages are longer still):
     * they get smaller, a little at a time, until they end above it.
     */
    void fitWords() {
        if (getWidth() == 0) { post(() -> { if (getWidth() > 0) fitWords(); }); return; }
        View words = col.getChildAt(0);
        float size = 17.5f, least = solo ? 11.5f : 13.5f;
        float most = solo ? getHeight() - col.getPaddingTop() - col.getPaddingBottom() : getHeight() * 0.76f;
        body.setTextSize(size);
        // One screen, and a low one (a phone on its side): the title gives way before the words get hard to read.
        float head = titleSp, headLeast = solo ? 19f : titleSp;
        if (solo) title.setTextSize(head);
        while (true) {
            col.measure(MeasureSpec.makeMeasureSpec(getWidth(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            if (words.getMeasuredHeight() <= most) break;
            if (size > 14.5f || head <= headLeast) {
                if (size <= least) break;
                body.setTextSize(size -= 0.5f);
            } else title.setTextSize(head -= 1f);
        }
        col.requestLayout();
    }

    private boolean instant;
    void instant() { instant = true; }

    void leave() {
        animate().alpha(0f).setDuration(Ui.ms(260)).withEndAction(() -> { if (getParent() != null) ((ViewGroup) getParent()).removeView(this); }).start();
    }
}
