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
 * and a small card beside it. Ten short steps; A or a tap moves on, B goes back, Skip leaves at any point.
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
        /** Words worked out when the step shows (what was found so far), in place of the fixed ones. */
        java.util.function.Supplier<String> live;
        Step live(java.util.function.Supplier<String> words) { this.live = words; return this; }
        String text() { String t = live == null ? null : live.get(); return t == null ? body : t; }
        /** Shown only while this holds; asked again until the player has reached it (see Tour.sift). */
        java.util.function.BooleanSupplier when;
        Step when(java.util.function.BooleanSupplier w) { this.when = w; return this; }
        Step at(int tab) { this.tab = tab; return this; }
        Step light(String tag) { this.tag = tag; return this; }
        Step light(View... views) { this.views = views; return this; }
        Step offer(String action, Runnable act) { this.action = action; this.act = act; return this; }
        /** The chapter it belongs to, shown above the title with the count. */
        Step chapter(String name) { this.chapter = name; return this; }
        /** When this holds, the step's action has been done: its button turns into a quiet check mark. */
        Step done(java.util.function.BooleanSupplier d) { this.done = d; return this; }
        /** Something to look at under the text (a checklist, say), shown in place of a wall of lines. */
        View view;
        Step view(View v) { this.view = v; return this; }
        /** On two screens: the picture for the upper screen, made there (in its own context) when the step shows. */
        java.util.function.Supplier<View> top;
        Step top(java.util.function.Supplier<View> v) { this.top = v; return this; }
        /** On two screens: the game's artwork shows through the upper screen for this step. */
        boolean showArt;
        Step showArt() { this.showArt = true; return this; }
        /** Run when the step comes up and its action is not done yet: asks right there instead of saying "later". */
        Runnable onShow;
        Step onShow(Runnable r) { this.onShow = r; return this; }
        /** Run every time the step comes up, done or not. */
        Runnable onArrive;
        Step onArrive(Runnable r) { this.onArrive = r; return this; }
        /** Run before the step is drawn, every time: for a step whose action depends on something that arrives later. */
        Runnable before;
        Step before(Runnable r) { this.before = r; return this; }
        /**
         * A step whose action picks something (a folder): once picked, it says what was picked and its button turns
         * into {@code confirm}, which moves on; the pick can still be changed. Owner, 2026-12-06: after choosing a backup
         * folder the step "still says 'choose back up folder'... no feedback at that stage... Make it say the destination
         * selected and change to confirm once selected".
         */
        java.util.function.Supplier<String> chosen;
        String confirm;
        Step chosen(java.util.function.Supplier<String> what, String confirm) { this.chosen = what; this.confirm = confirm; return this; }
        /** What was picked, or null while nothing is. */
        String picked() { String p = chosen == null ? null : chosen.get(); return p == null || p.isEmpty() ? null : p; }
        /** The action button's words now. */
        String label(boolean done) { return done ? "✓  " + T.t("Done") : picked() != null ? confirm : action; }
    }

    /**
     * A step's picture that can give up height when the screen is short (a 16:9 handheld has about 455 dp): 0 is its
     * usual shape, 1 less air between its rows, 2 its smallest (smaller art, two lines put on one). Its words keep
     * their sizes at every level.
     */
    interface Squeezable { void squeeze(int level); }

    /**
     * The step's picture in a window of its own, for when even its smallest shape is taller than the screen leaves
     * room for: it scrolls there by touch and with the right stick (MainActivity.stickTarget looks for scroll views
     * on the walkthrough), and the title, the words and Skip / Back / Next stay where they are. It never takes the
     * cursor: with the cursor on it, A would stop meaning Next.
     */
    private static final class Pane extends android.widget.ScrollView {
        int cap = Integer.MAX_VALUE;
        Pane(Context c) {
            super(c);
            setFocusable(false);
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setVerticalFadingEdgeEnabled(true);   // what runs on below (or above) fades out instead of ending in a hard cut
            setFadingEdgeLength(Ui.dp(22));
        }
        @Override protected void onMeasure(int w, int h) {
            super.onMeasure(w, cap == Integer.MAX_VALUE ? h : MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
        }
    }

    /** The upper screen's half of the walkthrough, when there is an upper screen. */
    private TourStage stage;

    /** The lower screen's deck, when there is an upper screen: it takes the place of the dim card. */
    private TourDeck deck;

    /** Two screens: the explanation goes up, and the lower screen becomes the walkthrough's deck (TourDeck). */
    Tour upper(FrameLayout upperRoot) {
        stage = new TourStage(upperRoot.getContext());
        upperRoot.addView(stage, Kit.fill());
        deck = new TourDeck(getContext(), () -> go(at + 1), this::back, this::finish, this::act);   // the deck's own buttons say what they do
        deck.onChange = this::change;
        addView(deck, Kit.fill());
        shade.setVisibility(GONE);
        card.setVisibility(GONE);
        return this;
    }

    /**
     * One screen: the same stage and deck as two screens have, one over the other, instead of a card on the dimmed
     * library: the words on the left, the picture or the deck's centrepiece on the right, the buttons along the foot.
     */
    Tour solo() {
        stage = new TourStage(getContext(), true);
        addView(stage, Kit.fill());
        deck = new TourDeck(getContext(), () -> go(at + 1), this::back, this::finish, this::act, stage);
        deck.onChange = this::change;
        addView(deck, Kit.fill());
        shade.setVisibility(GONE);
        card.setVisibility(GONE);
        return this;
    }

    private final android.graphics.Rect cleared = new android.graphics.Rect();
    /** One screen: the stage fills it all, its words and buttons stay off system bars and the camera cutout. */
    private void clear() {
        android.view.WindowInsets in = getRootWindowInsets();
        if (stage == null || stage.getParent() != this || in == null) return;
        android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
        int[] me = new int[2];
        getLocationInWindow(me);
        int w = getRootView().getWidth(), h = getRootView().getHeight();
        android.graphics.Rect r = new android.graphics.Rect(Math.max(0, i.left - me[0]), Math.max(0, i.top - me[1]),
                Math.max(0, i.right - (w - me[0] - getWidth())), Math.max(0, i.bottom - (h - me[1] - getHeight())));
        if (r.equals(cleared)) return;
        cleared.set(r);
        stage.clear(r.left, r.top, r.right, r.bottom);
        deck.clear(r.left, r.top, r.right, r.bottom);
    }

    /** Whether the lower screen is the deck (two screens), where nothing takes the cursor. */
    boolean decked() { return deck != null; }

    private boolean isDone(Step s) { return s.done != null && s.done.getAsBoolean(); }

    /** X: the step's own action, unless it is done already. */
    void act() {
        if (at < 0) return;
        Step s = steps.get(at);
        if (s.act == null || isDone(s)) return;
        if (s.picked() != null) advance();   // picked already: the button says Confirm
        else {
            s.act.run();
            // An action that finishes on the spot (a switch turned on) shows as done at once, not on the next visit.
            post(this::recheck);
        }
    }

    /** Pick again (a different folder), on a step that has picked already. */
    void change() {
        if (at < 0) return;
        Step s = steps.get(at);
        if (s.act != null) s.act.run();
    }

    /**
     * On the deck, a step that asks for something and has not had it: A does that thing (the thumb rests on A while
     * reading, so A must not skip past it), and X leaves it for later. Once done, A means Next again. Owner, 2026-12-06.
     */
    boolean asking() {
        if (deck == null || at <= 0) return false;
        Step s = steps.get(at);
        return s.act != null && !isDone(s);
    }
    /** A on the deck. */
    void primary() { if (asking()) act(); else advance(); }
    /** X on the deck. */
    void secondary() { if (asking()) advance(); else act(); }

    private final MainActivity a;
    private final ViewGroup world;
    private final ArrayList<Step> steps = new ArrayList<>(), all = new ArrayList<>();   // shown now; every one there is
    private final Runnable done;
    private final Shade shade;
    private final LinearLayout card;
    private final TextView count, title, body, extra, other, next, prev, skip, small;
    private final LinearLayout row;
    private final FrameLayout slot;
    private final LinearLayout pair, left, right;
    private final Pane pane;
    private final float otherSp;
    private final RectF judged = new RectF();
    private int judgedAt = -1, judgedW, judgedH, judgedPic, edgeTop, edgeBottom;
    private long judgedWhen;
    private boolean judgedLit, tight, sideBySide, lean, wordsTooTall;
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
        // The words and the step's own view: one under the other, or side by side when that would not fit the
        // screen's height (owner, 2026-12-21: step 7 ran off the bottom of a 1080p handheld; "wider two-column card").
        pair = new LinearLayout(c);
        pair.setOrientation(LinearLayout.VERTICAL);
        pair.setClipChildren(false);
        Kit.add(card, pair, -1, -2, 0);
        // The words' side: the words, and beside the step's view also its buttons (the space under the words is free).
        left = Kit.column(c);
        Kit.add(pair, left, -1, -2, 0);
        body = Ui.text(c, "", 16.5f, Ui.SECOND);
        body.setLineSpacing(Ui.dpf(2), 1f);
        Kit.add(left, body, -1, -2, 10);
        // The other side: the step's own view; on a step without one, its buttons go here instead.
        right = Kit.column(c);
        right.setClipChildren(false);
        Kit.add(pair, right, -1, -2, 0);
        slot = new FrameLayout(c);
        slot.setClipChildren(false);
        Kit.add(right, slot, -1, -2, 12);
        pane = new Pane(c);
        extra =Kit.button(c, "", Plate.SECONDARY, v -> act());
        Kit.add(card, extra, -1, Ui.dp(50), 14);
        other = Kit.button(c, T.t("Choose another folder"), Plate.GHOST, v -> change());
        other.setVisibility(GONE);
        // As tall as its words need: a fixed height cut the second line when the label wrapped in the narrow
        // side-by-side column (Odin 3, 2026-12-23). It is kept to one line where it can be (oneLine): a ghost button
        // has no plate to keep clear of, so its words get nearly the whole width of the column.
        Kit.add(card, other, -1, -2, 6);
        other.setMinimumHeight(Ui.dp(44));
        other.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(12));
        otherSp = other.getTextSize() / c.getResources().getDisplayMetrics().scaledDensity;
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

    Tour add(Step s) { all.add(s); return this; }

    /**
     * Which steps there are, as things stand: everything up to the one on screen stays as it was (Back finds what was
     * seen), and what is still ahead is asked whether it has something to say.
     */
    private void sift() {
        Step here = current();
        int from = here == null ? 0 : all.indexOf(here) + 1;
        while (steps.size() > at + 1) steps.remove(steps.size() - 1);
        for (int i = from; i < all.size(); i++) if (all.get(i).when == null || all.get(i).when.getAsBoolean()) steps.add(all.get(i));
    }

    /**
     * A first start: up from the very first frame (no fade over a library the player has not seen yet), and at the
     * end it hands over at once to what comes next (the opening, whose black covers it) instead of fading out.
     */
    private boolean cold;
    void cold() { cold = true; }

    void start() {
        if (cold && stage != null) stage.instant();
        if (!Ui.still() && !cold) { setAlpha(0f); animate().alpha(1f).setDuration(260).setUpdateListener(v -> invalidate()).start(); }
        go(0);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); getViewTreeObserver().addOnGlobalLayoutListener(this); }
    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnGlobalLayoutListener(this);
        if (move != null) move.cancel();
        if (stage != null && stage.getParent() != null && stage.getParent() != this) ((ViewGroup) stage.getParent()).removeView(stage);   // however it ended
        super.onDetachedFromWindow();
    }

    /** Screens are rebuilt under the walkthrough (a name was set, a section changed): keep the light on the right thing. */
    @Override public void onGlobalLayout() { if (at >= 0 && (move == null || !move.isRunning())) place(false); }

    /** The cursor belongs on Next, also when the last thing used was a finger. */
    void focus() { if (!next.requestFocus()) next.requestFocusFromTouch(); }

    /** A pressed before the cursor is anywhere: that means Next. */
    void advance() { go(at + 1); }

    /** On the last page (the release check stops there). */
    boolean last() { return at >= steps.size() - 1; }

    /** B on a controller, or the system Back: one step back; from the first step it does nothing. */
    void back() { if (at > 0) go(at - 1); }

    /** Straight to a step further on (the walkthrough was interrupted there). */
    void jump(Step s) { sift(); int i = steps.indexOf(s); if (i > at) go(i); }

    private void go(int index) {
        if (index > at) sift();
        if (index >= steps.size()) { finish(); return; }
        if (index < 0) return;
        boolean first = at < 0;
        at = index;
        final Step s = steps.get(index);
        if (s.before != null) s.before.run();
        if (s.tab >= 0) a.tab(s.tab);
        count.setText((s.chapter != null ? s.chapter + "  ·  " : "") + (index + 1) + T.t(" of ") + steps.size());
        small.setText(count.getText());
        title.setText(s.title);
        body.setText(s.text());
        body.setVisibility(s.text() == null || s.text().isEmpty() ? GONE : VISIBLE);
        pane.removeAllViews();
        pane.cap = Integer.MAX_VALUE;
        pane.scrollTo(0, 0);
        slot.removeAllViews();
        slot.setClipChildren(false);
        if (stage != null) {
            // The words and the picture are read up there; this card says where to look and holds the buttons.
            stage.show(count.getText().toString(), s);
            boolean said = s.text() != null && !s.text().isEmpty() || s.top != null || s.view != null;
            body.setText(T.t("Read more on the top screen."));
            body.setVisibility(said ? VISIBLE : GONE);
            body.setTextColor(Ui.MUTED);
            slot.setVisibility(GONE);
        } else if (s.view != null) {
            if (s.view.getParent() instanceof ViewGroup) ((ViewGroup) s.view.getParent()).removeView(s.view);
            slot.addView(s.view, new LayoutParams(-1, -2));
        }
        if (stage == null) slot.setVisibility(s.view == null ? GONE : VISIBLE);
        actionState();
        if (deck != null) deck.show(index, steps.size(), s, isDone(s));
        prev.setVisibility(index == 0 ? INVISIBLE : VISIBLE);
        next.setText(index == steps.size() - 1 ? T.t("Move out") : T.t("Next"));   // the answer to "Control, this is Delta."
        row.post(() -> { if (row.getWidth() > 0) Kit.fitRow(row, row.getWidth()); });   // a small square screen
        if (!Ui.still() && !first && deck == null) { card.setAlpha(0.2f); card.animate().alpha(1f).setDuration(220).setUpdateListener(v -> invalidate()).start(); }
        // The section's own entrance has to finish before its views are where they will stay.
        final int mine = index;
        postDelayed(() -> { if (at == mine) place(true); }, s.tab >= 0 && !first ? Ui.ms(430) : 60);
        post(this::focus);
        if (s.onShow != null && (s.done == null || !s.done.getAsBoolean()))
            postDelayed(() -> { if (at == mine && isAttachedToWindow()) s.onShow.run(); }, Ui.ms(520));
        if (s.onArrive != null)
            postDelayed(() -> { if (at == mine && isAttachedToWindow()) s.onArrive.run(); }, Ui.ms(520) + 60);
    }

    /** The step's action button: offered, or (once done) a check mark that does nothing. */
    private void actionState() {
        if (at < 0) return;
        Step s = steps.get(at);
        extra.setVisibility(s.action == null ? GONE : VISIBLE);
        if (s.action == null) { other.setVisibility(GONE); return; }
        boolean ok = s.done != null && s.done.getAsBoolean();
        extra.setText(s.label(ok));
        extra.setEnabled(!ok);
        extra.setAlpha(ok ? 0.6f : 1f);
        // One screen: what was picked goes under the words (on two screens the deck shows it under its button).
        String p = s.picked();
        if (stage == null && s.chosen != null) body.setText(p == null ? s.text() : s.text() + "\n\n" + T.t("Backups go to:") + " " + p);
        other.setVisibility(p != null && !ok ? VISIBLE : GONE);
        // The card may have grown (a folder was picked: its line and "Choose another folder"): judge its shape again
        // at the next layout (owner, 2026-12-21: step 10 ran off the screen after a folder was chosen).
        judgedAt = -1;
    }

    /** Back from an Android settings page or a picker: what the step asked for may be done now. */
    /** The step on screen, or null before the first and after the last. */
    Step current() { return at >= 0 && at < steps.size() ? steps.get(at) : null; }

    /** The step is on screen or already behind the player. */
    boolean reached(Step s) { int i = steps.indexOf(s); return i >= 0 && i <= at; }

    void recheck() {
        if (at >= 0) {   // what was just done can change the step's words (where the games go, a permission given)
            Step s = steps.get(at);
            if (s.live != null) { if (stage != null) stage.words(s); else body.setText(s.text()); }
        }
        actionState();
        if (deck != null && at >= 0) deck.show(at, steps.size(), steps.get(at), isDone(steps.get(at)));
    }

    private void finish() {
        Prefs.get(a).edit().putBoolean(Prefs.TOUR_DONE, true).apply();
        // A first start: this version's "updated" note would only repeat what the walkthrough just said.
        if (!Prefs.get(a).contains(Prefs.NEWS_SEEN)) WhatsNew.seen(a);
        if (cold && !Ui.still()) {
            done.run();   // the opening goes up over this; it is taken away underneath once the black is there
            postDelayed(() -> {
                if (stage != null && stage.getParent() != this) stage.leave();
                if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
            }, 900);
            return;
        }
        if (stage != null && stage.getParent() != this) stage.leave();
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
        if (deck != null) { clear(); return; }   // the deck covers the lower screen: nothing to light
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
        // The step's picture changed its own height since the card was shaped (the install board grows when a game
        // starts copying): shape the card again. Not more than a few times a second, so two views that each settle
        // after the other cannot keep this going.
        View pic = picture();
        long now = android.os.SystemClock.uptimeMillis();
        boolean grew = pic != null && judgedAt == at && pic.getMeasuredHeight() != judgedPic && now - judgedWhen > 250;
        // Clear of the screen's edges, top and bottom: 24 dp inside what the window shows (owner, 2026-12-23: steps
        // 8 and 9 filled a 1080p handheld's whole height, the buttons under the system's gesture line).
        int wasTop = edgeTop, wasBottom = edgeBottom;
        edges();
        if (wasTop != edgeTop || wasBottom != edgeBottom) grew = true;   // a system bar came or went
        if (grew || judgedAt != at || judgedLit != lit || judgedW != w || judgedH != h || !near(judged, to)) {
            judgedAt = at; judgedLit = lit; judgedW = w; judgedH = h; judged.set(to); judgedWhen = now;
            tight(false);
            sideBySide(false);
            lean(false);
            body.setTextSize(16.5f);
            pane.cap = Integer.MAX_VALUE;   // the picture is measured at its full height, in its window or not
            Squeezable soft = pic instanceof Squeezable ? (Squeezable) pic : null;
            if (soft != null) soft.squeeze(0);
            int fits = h - edgeTop - edgeBottom;
            // A card that would not fit the screen's height goes wide: the words on one side, and on the other the
            // step's own view, or on a step without one its buttons.
            boolean view = slot.getVisibility() == VISIBLE && slot.getChildCount() > 0;
            if (view || extra.getVisibility() == VISIBLE || other.getVisibility() == VISIBLE) {
                oneLine(roomy);
                // Only just too tall: its picture with a little less air keeps the card in its usual shape.
                if (soft != null && tall(roomy) > fits) soft.squeeze(1);
                if (tall(roomy) > fits) {
                    if (soft != null) soft.squeeze(0);
                    sideBySide(true);
                }
            }
            if (lit && !sideBySide) {
                card.measure(MeasureSpec.makeMeasureSpec(roomy, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST));
                float need = card.getMeasuredHeight() + Ui.dpf(24);
                // The target fills the screen (four game cards on a lower screen): a short, wide card covers least.
                if (h - to.bottom < need && to.top < need && Math.max(to.left, w - to.right) < roomy + Ui.dpf(32)) tight(true);
            }
            int width = tight || sideBySide ? wide : roomy;
            oneLine(width);
            // Still too tall for this screen. The picture gives up height first: less air, then its smallest shape;
            // then the count moves down beside the buttons (the wide card has the room for it there).
            if (view) for (int level = 1; level <= 2 && soft != null && tall(width) > fits; level++) soft.squeeze(level);
            if (sideBySide && tall(width) > fits) lean(true);
            // Then the words (a short screen, or long words in another language) get smaller until it fits, down
            // to a size that is still easy to read; with a picture, only while the words are what is in the way.
            // No card leaves the screen.
            float size = tight ? 15f : 16.5f;
            int least = Ui.dp(140), room = room(width, fits, view, least);
            while (size > 12.5f && wordsTooTall) { size -= 0.5f; body.setTextSize(size); room = room(width, fits, view, least); }
            // Last of all the picture scrolls in a window of its own, as tall as the room that is left.
            window(pic, view && room < slot.getMeasuredHeight() ? Math.max(room, Ui.dp(56)) : -1);
            tall(width);
            judgedPic = pic == null ? 0 : pic.getMeasuredHeight();
            // The trial measures above leave the words' lines broken for another width, and a view asked again for a
            // width it has seen before answers from memory without breaking its lines again: everything measures anew.
            // Once per stop (this block), so the layout it asks for does not come back here for more.
            forceAll(card);
            card.requestLayout();
        }
        int cw = tight || sideBySide ? wide : roomy;
        LayoutParams lp = (LayoutParams) card.getLayoutParams();
        if (lp.width != cw) { lp.width = cw; card.setLayoutParams(lp); }
        card.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST));
        float ch = card.getMeasuredHeight(), gap = Ui.dpf(tight ? 6 : 16), y, x = 0;
        final float floor = edgeTop, ceiling = h - edgeBottom;   // the card stays between these
        if (!lit) y = (floor + ceiling - ch) / 2f;
        else {
            float below = ceiling - to.bottom, above = to.top - floor, beside = Math.max(to.left, w - to.right);
            if (below >= ch + gap) y = to.bottom + gap;
            else if (above >= ch + gap) y = to.top - gap - ch;
            else if (beside >= cw + gap * 2f) {
                // A tall target (the side rail on a wide screen): sit beside it, level with its middle.
                y = to.centerY() - ch / 2f;
                x = to.left > w - to.right ? to.left - gap - cw - (w - cw) / 2f : to.right + gap - (w - cw) / 2f;
            } else y = below > above ? ceiling - ch : floor;   // no room anywhere: at the nearer edge, covering as little as possible
            // Keep it near the thing it describes, sideways too, when the target is narrow.
            if (x == 0 && !tight && to.width() < w * 0.6f) x = Math.max(-(w - cw) / 2f + gap, Math.min((w - cw) / 2f - gap, to.centerX() - w / 2f));
        }
        // Never nearer the top or bottom than the clear margin; a card taller than the room between (nothing should
        // be, after the above) sits in the middle rather than running off one end.
        y = ceiling - ch < floor ? (h - ch) / 2f : Math.max(floor, Math.min(ceiling - ch, y));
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

    /** Words on the left, the step's view on the right; or (off) the usual one under the other. */
    private void sideBySide(boolean on) {
        if (sideBySide == on) return;
        sideBySide = on;
        pair.setOrientation(on ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        boolean view = slot.getVisibility() == VISIBLE && slot.getChildCount() > 0;
        LinearLayout.LayoutParams b = (LinearLayout.LayoutParams) left.getLayoutParams();
        LinearLayout.LayoutParams s = (LinearLayout.LayoutParams) right.getLayoutParams();
        b.width = on ? 0 : -1; b.weight = on ? (view ? 1f : 1.4f) : 0f;
        s.width = on ? 0 : -1; s.weight = on ? (view ? 1.15f : 1f) : 0f;
        s.leftMargin = on ? Ui.dp(24) : 0;
        // The shorter side sits level with the middle of the taller one: buttons beside long words, and a picture
        // that is short for its column (the squad's cogs) instead of hanging at the top with nothing under it.
        s.gravity = on ? Gravity.CENTER_VERTICAL : Gravity.NO_GRAVITY;
        ((LinearLayout.LayoutParams) slot.getLayoutParams()).topMargin = Ui.dp(on ? 10 : 12);
        left.setLayoutParams(b); right.setLayoutParams(s);
        // The step's own button and "Choose another folder" go under the words beside a view (the space there is
        // free), or make the other column on a step with words only; the card is no taller than its columns.
        for (View v : new View[]{extra, other}) {
            ((ViewGroup) v.getParent()).removeView(v);
            if (on) (view ? left : right).addView(v);
            else card.addView(v, card.indexOfChild(row));
        }
        card.setPadding(Ui.dp(22), Ui.dp(on ? 14 : 20), Ui.dp(22), Ui.dp(on ? 12 : 16));
        top(row, on ? 12 : 16);
    }

    /** The wide card's count goes down beside the buttons (as in the short form), and the picture gets its line. */
    private void lean(boolean on) {
        if (lean == on) return;
        lean = on;
        count.setVisibility(on ? GONE : VISIBLE);
        small.setVisibility(on ? VISIBLE : INVISIBLE);
        top(title, on ? 0 : 6);
    }

    /** The step's own view on this card (one screen), or null. */
    private View picture() {
        Step s = current();
        return stage == null && s != null && s.view != null && slot.getVisibility() == VISIBLE ? s.view : null;
    }

    /** The clear margins: 24 dp inside the part of the window no system bar or display cutout covers. */
    private void edges() {
        int top = 0, bottom = 0;
        android.view.WindowInsets in = getRootWindowInsets();
        if (in != null) {
            android.graphics.Insets bars = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            int[] me = new int[2];
            getLocationInWindow(me);
            top = Math.max(0, bars.top - me[1]);
            bottom = Math.max(0, bars.bottom - (getRootView().getHeight() - me[1] - getHeight()));
        }
        edgeTop = top + Ui.dp(24);
        edgeBottom = bottom + Ui.dp(24);
    }

    /**
     * "Choose another folder" on one line (owner, 2026-12-23: in the narrow column beside the words it broke in two
     * and hung under Confirm): at its own size where that fits the width it gets, a little smaller where it does
     * not, and on two lines only when even that is not enough (a long translation).
     */
    private void oneLine(int width) {
        if (other.getVisibility() != VISIBLE) return;
        other.setMaxLines(1);
        other.setTextSize(otherSp);
        tall(width);
        int room = other.getMeasuredWidth();
        float sp = otherSp;
        while (wide(other) > room && sp > otherSp - 2f) { sp -= 0.5f; other.setTextSize(sp); }
        if (wide(other) > room) { other.setTextSize(otherSp); other.setMaxLines(2); }
    }

    /** How wide a label is on one line, its padding included. */
    private static int wide(TextView v) {
        v.forceLayout();
        v.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return v.getMeasuredWidth();
    }

    /**
     * How tall the step's picture may be for the card to fit the height it has ({@code fits}); its own full height
     * when the card fits as it is. Also says whether the words are what is in the way: beside the picture, when
     * their side alone is too tall; over it, when they leave the picture less than {@code least}.
     */
    private int room(int width, int fits, boolean view, int least) {
        int over = tall(width) - fits;
        if (!view) { wordsTooTall = over > 0; return 0; }
        int pic = slot.getMeasuredHeight();
        if (over <= 0) { wordsTooTall = false; return pic; }
        if (sideBySide) {
            int most = pair.getMeasuredHeight() - over;   // as tall as the two sides may be
            wordsTooTall = left.getMeasuredHeight() > most;
            return Math.min(pic, most - (right.getMeasuredHeight() - pic));
        }
        wordsTooTall = pic - over < Math.min(least, pic);
        return pic - over;
    }

    /** The picture in its scrolling window, {@code cap} tall; or (under 0) straight on the card at its full height. */
    private void window(View v, int cap) {
        if (v == null) return;
        boolean in = v.getParent() == pane;
        if (cap < 0) {
            pane.cap = Integer.MAX_VALUE;
            if (!in) return;
            pane.removeView(v);
            slot.removeView(pane);
            slot.addView(v, new LayoutParams(-1, -2));
            slot.setClipChildren(false);
            return;
        }
        if (!in) {
            if (v.getParent() != slot) return;
            slot.removeView(v);
            pane.addView(v, new LayoutParams(-1, -2));
            slot.addView(pane, new LayoutParams(-1, -2));
            slot.setClipChildren(true);   // a scroll view's content is cut to its edges by its parent
        }
        pane.cap = cap;
    }

    /** How tall the card is at this width, with no limit on its height. */
    private int tall(int width) {
        forceAll(card);
        card.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return card.getMeasuredHeight();
    }

    private static void forceAll(View v) {
        v.forceLayout();
        if (v instanceof ViewGroup) { ViewGroup g = (ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) forceAll(g.getChildAt(i)); }
    }

    static void top(View v, int dp) {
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
