// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * The first-run walkthrough: the real screens with everything dimmed except the one thing being talked about,
 * and a small card beside it. Nine short steps; A or a tap moves on, B goes back, Skip leaves at any point.
 * It walks through the launcher itself (it changes section when a step is about another section), so what the
 * player is shown is where the thing really is.
 *
 * The light moves from one target to the next and lands with a single ring; after that nothing is animated.
 * It is shown once, and again from Settings.
 */
final class Tour extends FrameLayout implements ViewTreeObserver.OnGlobalLayoutListener {
    /** One stop: what to light (views by tag, or given views), which section it is in, what to say. */
    static final class Step {
        final String title, body;
        int tab = -1;
        String tag, action, chapter;
        View[] views;
        Runnable act;
        java.util.function.BooleanSupplier done;
        Step(String title, String body) { this.title = title; this.body = body; }
        Step at(int tab) { this.tab = tab; return this; }
        Step light(String tag) { this.tag = tag; return this; }
        Step light(View... views) { this.views = views; return this; }
        Step offer(String action, Runnable act) { this.action = action; this.act = act; return this; }
        /** The chapter it belongs to, shown above the title with the count. */
        Step chapter(String name) { this.chapter = name; return this; }
        /** When this holds, the step's action has been done: its button turns into a quiet check mark. */
        Step done(java.util.function.BooleanSupplier d) { this.done = d; return this; }
    }

    private final MainActivity a;
    private final ViewGroup world;
    private final ArrayList<Step> steps = new ArrayList<>();
    private final Runnable done;
    private final Shade shade;
    private final LinearLayout card;
    private final TextView count, title, body, extra, next, prev, skip, small;
    private final LinearLayout row;
    private final RectF judged = new RectF();
    private int judgedAt = -1, judgedW, judgedH;
    private boolean judgedLit, tight;
    private final RectF hole = new RectF(), from = new RectF(), to = new RectF();
    private boolean lit, wasLit;
    private float ring = 1f, glow;
    private ValueAnimator move;
    private int at = -1;

    Tour(MainActivity a, ViewGroup world, Runnable done) {
        super(a.ui);
        this.a = a; this.world = world; this.done = done;
        Context c = a.ui;
        setClickable(true);   // nothing underneath can be pressed while the walkthrough is up
        setFocusable(false);
        shade = new Shade(c);
        addView(shade, Kit.fill());

        card = Kit.column(c);
        card.setBackground(new Plate(Plate.PANEL).accent(Ui.BLOOD));
        card.setPadding(Ui.dp(22), Ui.dp(20), Ui.dp(22), Ui.dp(16));
        card.setClipChildren(false); card.setClipToPadding(false);
        card.setClickable(true);
        count = Ui.eyebrow(c, "", Ui.ACCENT_TEXT);
        card.addView(count);
        title = Ui.display(c, "", Ui.locust ? 19 : 22, Ui.TEXT);
        Kit.add(card, title, -1, -2, 6);
        body = Ui.text(c, "", 16.5f, Ui.SECOND);
        body.setLineSpacing(Ui.dpf(2), 1f);
        Kit.add(card, body, -1, -2, 10);
        extra = Kit.button(c, "", Plate.SECONDARY, v -> { Step s = steps.get(at); if (s.act != null) s.act.run(); });
        Kit.add(card, extra, -1, Ui.dp(50), 14);
        row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        skip = Kit.button(c, T.t("Skip"), Plate.GHOST, v -> finish());
        row.addView(skip, new LinearLayout.LayoutParams(-2, Ui.dp(48)));
        small = Ui.eyebrow(c, "", Ui.ACCENT_TEXT);   // the count moves down here when the card has to be short
        small.setGravity(Gravity.CENTER);
        small.setVisibility(INVISIBLE);
        row.addView(small, new LinearLayout.LayoutParams(0, -2, 1));
        prev = Kit.button(c, T.t("Back"), Plate.SECONDARY, v -> go(at - 1));
        row.addView(prev, new LinearLayout.LayoutParams(-2, Ui.dp(48)));
        next = Kit.button(c, T.t("Next"), Plate.PRIMARY, v -> go(at + 1));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, Ui.dp(48));
        np.leftMargin = Ui.dp(10);
        row.addView(next, np);
        next.setMinWidth(Ui.dp(120));
        Kit.add(card, row, -1, -2, 16);
        addView(card, new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    }

    Tour add(Step s) { steps.add(s); return this; }

    void start() {
        if (!Ui.still()) { setAlpha(0f); animate().alpha(1f).setDuration(260).setUpdateListener(v -> invalidate()).start(); }
        go(0);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); getViewTreeObserver().addOnGlobalLayoutListener(this); }
    @Override protected void onDetachedFromWindow() { getViewTreeObserver().removeOnGlobalLayoutListener(this); if (move != null) move.cancel(); super.onDetachedFromWindow(); }

    /** Screens are rebuilt under the walkthrough (a name was set, a section changed): keep the light on the right thing. */
    @Override public void onGlobalLayout() { if (at >= 0 && (move == null || !move.isRunning())) place(false); }

    /** The cursor belongs on Next, also when the last thing used was a finger. */
    void focus() { if (!next.requestFocus()) next.requestFocusFromTouch(); }

    /** A pressed before the cursor is anywhere: that means Next. */
    void advance() { go(at + 1); }

    /** B on a controller, or the system Back: one step back; from the first step it does nothing. */
    void back() { if (at > 0) go(at - 1); }

    private void go(int index) {
        if (index >= steps.size()) { finish(); return; }
        if (index < 0) return;
        boolean first = at < 0;
        at = index;
        final Step s = steps.get(index);
        if (s.tab >= 0) a.tab(s.tab);
        count.setText((s.chapter != null ? s.chapter + "  ·  " : "") + (index + 1) + T.t(" of ") + steps.size());
        small.setText(count.getText());
        title.setText(s.title);
        body.setText(s.body);
        actionState();
        prev.setVisibility(index == 0 ? INVISIBLE : VISIBLE);
        next.setText(index == steps.size() - 1 ? T.t("Move out") : T.t("Next"));   // the answer to "Control, this is Delta."
        if (!Ui.still() && !first) { card.setAlpha(0.2f); card.animate().alpha(1f).setDuration(220).setUpdateListener(v -> invalidate()).start(); }
        // The section's own entrance has to finish before its views are where they will stay.
        final int mine = index;
        postDelayed(() -> { if (at == mine) place(true); }, s.tab >= 0 && !first ? Ui.ms(430) : 60);
        post(this::focus);
    }

    /** The step's action button: offered, or (once done) a check mark that does nothing. */
    private void actionState() {
        if (at < 0) return;
        Step s = steps.get(at);
        extra.setVisibility(s.action == null ? GONE : VISIBLE);
        if (s.action == null) return;
        boolean ok = s.done != null && s.done.getAsBoolean();
        extra.setText(ok ? "✓  " + T.t("Done") : s.action);
        extra.setEnabled(!ok);
        extra.setAlpha(ok ? 0.6f : 1f);
    }

    /** Back from an Android settings page or a picker: what the step asked for may be done now. */
    void recheck() { actionState(); }

    private void finish() {
        Prefs.get(a).edit().putBoolean(Prefs.TOUR_DONE, true).apply();
        animate().alpha(0f).setDuration(Ui.ms(220)).setUpdateListener(v -> invalidate()).withEndAction(() -> { ((ViewGroup) getParent()).removeView(this); done.run(); }).start();
    }

    // ---- Where the light falls ----

    private static void collect(View v, String tag, ArrayList<View> out) {
        if (tag.equals(v.getTag()) && v.isShown()) out.add(v);
        if (v instanceof ViewGroup && v.getVisibility() == VISIBLE) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), tag, out);
        }
    }

    private void place(boolean arrive) {
        Step s = steps.get(at);
        ArrayList<View> targets = new ArrayList<>();
        if (s.tag != null) collect(world, s.tag, targets);
        if (s.views != null) for (View v : s.views) if (v != null && v.isShown()) targets.add(v);
        // A row further down a long page (Settings > Updates) is scrolled into view before the light lands on it.
        if (arrive && targets.size() == 1) {
            View v = targets.get(0);
            v.requestRectangleOnScreen(new android.graphics.Rect(0, -Ui.dp(120), v.getWidth(), v.getHeight() + Ui.dp(260)), true);
        }
        RectF r = new RectF();
        int[] me = new int[2], it = new int[2];
        getLocationInWindow(me);
        for (View v : targets) {
            if (v.getWidth() == 0) continue;
            v.getLocationInWindow(it);
            float l = it[0] - me[0], t = it[1] - me[1];
            r.union(l, t, l + v.getWidth() * v.getScaleX(), t + v.getHeight() * v.getScaleY());
            if (r.isEmpty()) r.set(l, t, l + v.getWidth(), t + v.getHeight());
        }
        boolean has = !r.isEmpty();
        if (has) {
            float pad = Ui.dpf(7);
            r.inset(-pad, -pad);
            r.intersect(Ui.dpf(4), Ui.dpf(4), getWidth() - Ui.dpf(4), getHeight() - Ui.dpf(4));
        }
        if (!arrive && has == lit && (!has || near(r, to))) { seat(); return; }
        if (move != null) move.cancel();
        // From nothing, the light opens out of the target's own middle; to nothing, it closes there.
        from.set(lit ? hole : has ? new RectF(r.centerX(), r.centerY(), r.centerX(), r.centerY()) : hole);
        to.set(has ? r : new RectF(hole.centerX(), hole.centerY(), hole.centerX(), hole.centerY()));
        wasLit = lit; lit = has;
        if (Ui.still() || !arrive) { hole.set(to); ring = 1f; glow = 1f; shade.invalidate(); seat(); return; }
        move = ValueAnimator.ofFloat(0f, 1f);
        move.setDuration(620);
        move.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue(), k = Ui.INOUT.getInterpolation(Math.min(1f, f / 0.62f));
            hole.set(from.left + (to.left - from.left) * k, from.top + (to.top - from.top) * k,
                    from.right + (to.right - from.right) * k, from.bottom + (to.bottom - from.bottom) * k);
            ring = Math.max(0f, (f - 0.55f) / 0.45f);   // one ring, as the light lands
            glow = k;
            shade.invalidate();
        });
        move.start();
        seat();
    }

    private static boolean near(RectF x, RectF y) {
        return Math.abs(x.left - y.left) < 2 && Math.abs(x.top - y.top) < 2 && Math.abs(x.right - y.right) < 2 && Math.abs(x.bottom - y.bottom) < 2;
    }

    /** The card goes where there is room: under the light, over it, or in the middle when there is no light. */
    private void seat() {
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        int roomy = Math.min(Ui.dp(470), w - Ui.dp(28)), wide = w - Ui.dp(28);
        // Decided once per stop and target (changing the card's shape lays out again, which calls back here).
        if (judgedAt != at || judgedLit != lit || judgedW != w || judgedH != h || !near(judged, to)) {
            judgedAt = at; judgedLit = lit; judgedW = w; judgedH = h; judged.set(to);
            tight(false);
            if (lit) {
                card.measure(MeasureSpec.makeMeasureSpec(roomy, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST));
                float need = card.getMeasuredHeight() + Ui.dpf(24);
                // The target fills the screen (four game cards on a lower screen): a short, wide card covers least.
                if (h - to.bottom < need && to.top < need && Math.max(to.left, w - to.right) < roomy + Ui.dpf(32)) tight(true);
            }
        }
        int cw = tight ? wide : roomy;
        LayoutParams lp = (LayoutParams) card.getLayoutParams();
        if (lp.width != cw) { lp.width = cw; card.setLayoutParams(lp); }
        card.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST));
        float ch = card.getMeasuredHeight(), gap = Ui.dpf(tight ? 6 : 16), y, x = 0;
        if (!lit) y = (h - ch) / 2f;
        else {
            float below = h - to.bottom, above = to.top, beside = Math.max(to.left, w - to.right);
            if (below >= ch + gap * 1.5f) y = to.bottom + gap;
            else if (above >= ch + gap * 1.5f) y = to.top - gap - ch;
            else if (beside >= cw + gap * 2f) {
                // A tall target (the side rail on a wide screen): sit beside it, level with its middle.
                y = Math.max(gap, Math.min(h - ch - gap, to.centerY() - ch / 2f));
                x = to.left > w - to.right ? to.left - gap - cw - (w - cw) / 2f : to.right + gap - (w - cw) / 2f;
            } else { gap = Ui.dpf(5); y = below > above ? h - ch - gap : gap; }   // no room anywhere: hug the edge, cover as little as possible
            // Keep it near the thing it describes, sideways too, when the target is narrow.
            if (x == 0 && !tight && to.width() < w * 0.6f) x = Math.max(-(w - cw) / 2f + gap, Math.min((w - cw) / 2f - gap, to.centerX() - w / 2f));
        }
        y = Math.max(gap, Math.min(h - ch - gap, y));
        if (Ui.still() || card.getTranslationY() == 0f) { card.setTranslationY(y); card.setTranslationX(x); shade.invalidate(); }
        else card.animate().translationY(y).translationX(x).setDuration(360).setInterpolator(Ui.OUT).setUpdateListener(v -> invalidate()).start();
    }

    /** The short form of the card: less air, smaller words, the count beside the buttons. */
    private void tight(boolean on) {
        if (tight == on) return;
        tight = on;
        card.setPadding(Ui.dp(on ? 16 : 22), Ui.dp(on ? 10 : 20), Ui.dp(on ? 16 : 22), Ui.dp(on ? 8 : 16));
        count.setVisibility(on ? GONE : VISIBLE);
        small.setVisibility(on ? VISIBLE : INVISIBLE);
        body.setTextSize(on ? 15f : 16.5f);   // readable even in the short form
        top(title, on ? 0 : 6); top(body, on ? 4 : 10); top(row, on ? 8 : 16);
        for (View v : new View[]{skip, prev, next}) { v.getLayoutParams().height = Ui.dp(48); v.requestLayout(); }
    }

    private static void top(View v, int dp) {
        ((LinearLayout.LayoutParams) v.getLayoutParams()).topMargin = Ui.dp(dp);
        v.requestLayout();
    }

    /** The dark, with the hole in it. */
    private final class Shade extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path(), cut = new Path();
        Shade(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            path.rewind();
            path.setFillType(Path.FillType.EVEN_ODD);
            path.addRect(0, 0, w, h, Path.Direction.CW);
            boolean open = (lit || wasLit) && hole.width() > 2 && hole.height() > 2;
            if (open) {
                Plate.outline(cut, hole.left, hole.top, hole.right, hole.bottom, Math.min(Ui.dpf(12), Math.min(hole.width(), hole.height()) / 3f));
                path.addPath(cut);
            }
            p.setStyle(Paint.Style.FILL); p.setColor(0xE6060404);
            c.drawPath(path, p);
            if (!open || !lit) return;
            // The edge of the light: a hot line, and one ring that opens and fades as it lands.
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2)); p.setColor(Ui.alpha(Ui.BLOOD_HOT, glow));
            c.drawPath(cut, p);
            if (ring > 0f && ring < 1f) {
                float grow = Ui.dpf(22) * Ui.OUT.getInterpolation(ring);
                Plate.outline(cut, hole.left - grow, hole.top - grow, hole.right + grow, hole.bottom + grow, Ui.dpf(12) + grow * 0.5f);
                p.setStrokeWidth(Ui.dpf(3) * (1f - ring) + 1f); p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.8f * (1f - ring)));
                c.drawPath(cut, p);
            }
        }
    }
}
