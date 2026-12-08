// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;

/**
 * One game's achievements as a wall of medals. Each is a card with two faces: its picture, name and score on
 * the front, what it is for and when it was earned on the back.
 *
 * The cards are raised in a wave when the screen opens. The one under the cursor lifts off the wall, grows,
 * throws a wider shadow and floats, leaning as it does; moving the cursor makes the next card swing toward
 * where the cursor came from. Pressing it turns it over.
 *
 * Only the card under the cursor is ever moving, and it steps at the rate chosen for background animation.
 */
final class AchievementsScreen extends Screens.Screen {
    private final Games.Game g;

    AchievementsScreen(MainActivity a, Games.Game g) { super(a); this.g = g; }

    @Override Screens.Screen fresh() { return new AchievementsScreen(a, g); }
    @Override void scene(BreachView b) {
        if (a.wide) b.scene(0.86f, 0.3f, 70, 0.7f, 0.9f, g.kind, g.tint);
        else b.scene(0.5f, 1.05f, 120, 0.5f, 0f, g.kind, g.tint);
    }

    static Achievements.Set of(MainActivity a, Games.Game g) {
        return a.games.demo != null ? Achievements.demo() : Achievements.orPlaceholder(a, g);
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        s[0].setClipChildren(false);
        LinearLayout head = header(g.title.replace(":", ""), T.t("Achievements"));
        col.addView(head);
        final Achievements.Set set = of(a, g);
        if (set != null && set.placeholder) {
            head.addView(Kit.chip(a.ui, T.t("Placeholder list"), Ui.WARN));
            Kit.add(col, Ui.text(a.ui, T.t("These are stand-ins. This game's own achievements, with their pictures, replace them once it is part of Emergence Native and has been played."), 13.5f, Ui.MUTED), -1, -2, 10);
        }
        if (set == null || set.items.isEmpty()) {
            LinearLayout p = Kit.column(a.ui);
            p.setBackground(new Plate(Plate.PANEL));
            p.setPadding(Ui.dp(22), Ui.dp(22), Ui.dp(22), Ui.dp(22));
            p.addView(Ui.display(a.ui, T.t("Nothing yet"), Ui.locust ? 20 : 24, Ui.TEXT));
            Kit.add(p, Ui.text(a.ui, T.t("The game's own achievements show up here, with their pictures, after it has been played once. ")
                    + T.t("They come from your copy of the game."), 15, Ui.SECOND), -1, -2, 10);
            Kit.add(col, p, -1, -2, 18);
            View back = Kit.button(a.ui, T.t("Back"), Plate.SECONDARY, v -> a.back());
            Kit.add(col, back, -2, -2, 14);
            focus = back;
            return s[0];
        }

        // How far along: the count runs up to its number, the score sits beside it, one bar.
        LinearLayout top = new LinearLayout(a.ui);
        top.setGravity(Gravity.BOTTOM);
        final TextView count = Ui.medium(a.ui, "0", a.dual ? 46 : 54, Ui.TEXT);
        count.setIncludeFontPadding(false);
        top.addView(count);
        TextView of = Ui.medium(a.ui, T.t("of ") + set.items.size(), 18, Ui.SECOND);
        of.setPadding(Ui.dp(10), 0, 0, Ui.dp(6));
        top.addView(of);
        View grow = new View(a.ui);
        top.addView(grow, new LinearLayout.LayoutParams(0, 1, 1));
        final TextView score = Ui.medium(a.ui, "0 / " + set.scoreTotal + " G", 18, Ui.ACCENT_TEXT);
        score.setPadding(0, 0, 0, Ui.dp(6));
        top.addView(score);
        Kit.add(col, top, -1, -2, 16);
        Kit.add(col, new Screens.Bar(a.ui, set.unlocked / (float) set.items.size()), -1, Ui.dp(6), 8);
        if (Ui.still()) { count.setText(String.valueOf(set.unlocked)); score.setText(set.score + " / " + set.scoreTotal + " G"); }
        else {
            ValueAnimator run = Ui.animator(0f, 1f, 520, Ui.OUT);
            run.setStartDelay(30);
            run.addUpdateListener(v -> {
                float f = (float) v.getAnimatedValue();
                count.setText(String.valueOf(Math.round(set.unlocked * f)));
                score.setText(Math.round(set.score * f) + " / " + set.scoreTotal + " G");
            });
            run.start();
        }

        ArrayList<Achievements.Item> all = ordered(set), order = new ArrayList<>();
        int earned = 0, under = 0;
        for (Achievements.Item it : all) { if (it.at != 0) earned++; else if (it.progress() > 0f) under++; }
        if (filter == 2 && under == 0 || filter == 1 && earned == 0 || filter == 3 && earned == all.size()) filter = 0;
        for (Achievements.Item it : all)
            if (filter == 0 || filter == 1 && it.at != 0 || filter == 2 && it.at == 0 && it.progress() > 0f || filter == 3 && it.at == 0) order.add(it);
        a.achievementGame(g);
        a.achievementFocus(null, null);
        FOCUSED = a::achievementFocus;

        // What to look at: everything, what is won, what is under way, what is left.
        String[] names = {T.t("All") + " " + all.size(), T.t("Earned") + " " + earned, T.t("In progress") + " " + under, T.t("Locked") + " " + (all.size() - earned)};
        boolean[] can = {true, earned > 0, under > 0, earned < all.size()};
        LinearLayout chips = new LinearLayout(a.ui);
        chips.setClipChildren(false);
        for (int i = 0; i < names.length; i++) {
            if (!can[i]) continue;
            final int at = i;
            final boolean on = i == filter;
            TextView t = Ui.medium(a.ui, names[i], 14, on ? 0xFFFFFFFF : Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setBackground(new Plate(on ? Plate.PRIMARY : Plate.SECONDARY).cut(6));
            t.setMinHeight(Ui.dp(40));
            t.setPadding(Ui.dp(10), Ui.dp(5), Ui.dp(10), Ui.dp(6));
            Kit.pressable(t);
            t.setOnClickListener(v -> { if (!on) { filter = at; a.refresh(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (chips.getChildCount() > 0) lp.leftMargin = Ui.dp(8);
            chips.addView(t, lp);
        }
        Kit.add(col, chips, -1, -2, 12);

        View[] first = new View[1];
        Kit.add(col, wall(a.ui, g, order, a.wide ? 5 : a.dual ? 3 : 2, a.dual ? 158 : 172, first), -1, -2, 12);
        focus = first[0];
        Kit.add(col, Ui.text(a.ui, T.t("Press a card to turn it over."), 13, Ui.MUTED), -2, -2, 16);
        return s[0];
    }

    /**
     * An achievement's picture, decoded once and kept: opening the section or a game's wall no longer decodes dozens
     * of files on the main thread before the first frame (owner, 2026-12-06: the screens "come in slow").
     */
    private static final android.util.LruCache<String, android.graphics.Bitmap> ICONS = new android.util.LruCache<String, android.graphics.Bitmap>(12 << 20) {
        @Override protected int sizeOf(String k, android.graphics.Bitmap b) { return b.getByteCount(); }
    };
    static android.graphics.Bitmap icon(java.io.File f) {
        String k = f.getPath() + "@" + f.lastModified();
        android.graphics.Bitmap b = ICONS.get(k);
        if (b == null) {
            try { b = BitmapFactory.decodeFile(f.getPath()); } catch (RuntimeException | OutOfMemoryError e) { b = null; }
            if (b != null) ICONS.put(k, b);
        }
        return b;
    }

    /** Earned first, newest at the top; then what is left, in the game's own order. */
    static ArrayList<Achievements.Item> ordered(Achievements.Set set) {
        ArrayList<Achievements.Item> order = new ArrayList<>();
        for (Achievements.Item it : set.items) if (it.at != 0) order.add(it);
        order.sort((x, y) -> Long.compare(y.at, x.at));
        // Locked: the ones under way first, closest to done at the front; then the rest in the game's own order.
        ArrayList<Achievements.Item> under = new ArrayList<>();
        for (Achievements.Item it : set.items) if (it.at == 0 && it.progress() > 0f) under.add(it);
        under.sort((x, y) -> Float.compare(y.progress(), x.progress()));
        order.addAll(under);
        for (Achievements.Item it : set.items) if (it.at == 0 && !(it.progress() > 0f)) order.add(it);
        return order;
    }

    /** The wall of cards on its own, for any place that wants it (the launcher's screen, the lower screen in play). */
    static LinearLayout wall(Context c, Games.Game g, ArrayList<Achievements.Item> order, int columns, int heightDp, View[] first) {
        LinearLayout col = Kit.column(c);
        col.setClipChildren(false); col.setClipToPadding(false);
        DateFormat day = DateFormat.getDateInstance(DateFormat.MEDIUM);
        LinearLayout line = null;
        for (int i = 0; i < order.size(); i++) {
            if (i % columns == 0) {
                line = new LinearLayout(c);
                line.setClipChildren(false); line.setClipToPadding(false);
                Kit.add(col, line, -1, -2, i == 0 ? 0 : 10);
            }
            Card card = new Card(c, g, order.get(i), day, i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(heightDp), 1);
            if (i % columns > 0) lp.leftMargin = Ui.dp(10);
            line.addView(card, lp);
            if (i == 0 && first != null) first[0] = card;
        }
        // Fill the last row so its cards keep their width.
        for (int i = order.size(); i % columns != 0; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
            lp.leftMargin = Ui.dp(10);
            line.addView(new View(c), lp);
        }
        return col;
    }

    /** Told which achievement the cursor (or a finger) is on, so the upper screen can hang it on the chain. */
    static java.util.function.BiConsumer<Games.Game, Achievements.Item> FOCUSED;

    /** Which achievements a game's page shows: 0 all, 1 earned, 2 under way, 3 locked. Kept while the app runs. */
    private static int filter;

    /** A medal: a shadow on the wall and a two-faced slab that can lift, lean and turn. */
    static final class Card extends FrameLayout {
        private final View shadow;
        private final FrameLayout slab;
        private final View front, back, sheen;
        private final Medal medal;
        private final boolean got;
        private boolean lifted, turned, turning;
        private float lift, kick, sheenAt = -1f;
        private long since;
        private final Games.Game ofGame;
        private final Achievements.Item item;

        Card(Context c, Games.Game g, Achievements.Item it, DateFormat day, int index) {
            super(c);
            ofGame = g; item = it;
            got = it.at != 0;
            boolean secret = !got && it.secret();
            setClipChildren(false); setClipToPadding(false);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setContentDescription((secret ? T.t("Secret achievement") : it.label) + ", " + (got ? "unlocked" : "locked") + ", " + it.score
                    + T.t(" gamerscore. ") + (secret ? "" : got || it.lockedText.isEmpty() ? it.text : it.lockedText));

            shadow = new Shadow(c);
            addView(shadow, new LayoutParams(-1, -1));

            slab = new FrameLayout(c);
            slab.setBackground(new Plate(Plate.CARD).accent(got ? Ui.EMBER : 0xFF5A4E48));
            slab.setSelected(got);
            slab.setCameraDistance(c.getResources().getDisplayMetrics().density * 9000f);
            addView(slab, new LayoutParams(-1, -1));

            // Front: the picture large, the name, the score.
            LinearLayout f = Kit.column(c);
            f.setGravity(Gravity.CENTER_HORIZONTAL);
            f.setPadding(Ui.dp(8), Ui.dp(10), Ui.dp(8), Ui.dp(10));
            // Its own emblem: the game's picture set into a medal when there is one, a sign of its own otherwise.
            android.graphics.Bitmap pic = it.icon != null && !secret ? icon(it.icon) : null;
            medal = new Medal(c, it, pic);
            f.setClipChildren(false); f.setClipToPadding(false);
            f.addView(medal, new LinearLayout.LayoutParams(Ui.dp(76), Ui.dp(76)));
            TextView name = Ui.medium(c, secret ? T.t("Secret") : it.label, 13.5f, got ? Ui.TEXT : Ui.SECOND);
            name.setGravity(Gravity.CENTER); name.setMaxLines(2); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            Kit.add(f, name, -1, 0, 6);
            ((LinearLayout.LayoutParams) name.getLayoutParams()).weight = 1;
            // A counted achievement that is under way: how far, as a bar and as numbers, where the score alone was.
            float far = secret ? -1f : it.progress();
            if (far >= 0f) {
                Kit.add(f, new Screens.Bar(c, far), -1, Ui.dp(5), 0);
                TextView pts = Ui.medium(c, it.have + " / " + it.need + "   ·   " + it.score + " G", 12, far > 0f ? Ui.SECOND : Ui.MUTED);
                pts.setGravity(Gravity.CENTER);
                Kit.add(f, pts, -1, -2, 4);
            } else {
                TextView pts = Ui.medium(c, it.score + " G", 13, got ? Ui.ACCENT_TEXT : Ui.MUTED);
                pts.setGravity(Gravity.CENTER);
                f.addView(pts, new LinearLayout.LayoutParams(-1, -2));
            }
            front = f;
            slab.addView(f, new LayoutParams(-1, -1));

            // Back: what it is for, and when.
            LinearLayout b = Kit.column(c);
            b.setGravity(Gravity.CENTER);
            b.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
            TextView what = Ui.text(c, secret ? T.t("Keep playing to find it.") : got || it.lockedText.isEmpty() ? it.text : it.lockedText, 13, Ui.TEXT);
            what.setGravity(Gravity.CENTER); what.setMaxLines(5); what.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.addView(what, new LinearLayout.LayoutParams(-1, -2));
            TextView when = Ui.medium(c, got ? (it.at > 1 ? day.format(new Date(it.at)) : T.t("Unlocked"))
                    : far >= 0f ? it.have + " / " + it.need : T.t("Locked"), 12, got ? Ui.OK : Ui.MUTED);
            when.setGravity(Gravity.CENTER); when.setLetterSpacing(0.08f);
            Kit.add(b, when, -1, -2, 8);
            back = b;
            b.setVisibility(INVISIBLE);
            slab.addView(b, new LayoutParams(-1, -1));

            // A band of light for earned cards, crossing once when the cursor arrives.
            sheen = new View(c) {
                private final Paint sp = new Paint();
                @Override protected void onDraw(Canvas cv) {
                    if (sheenAt < 0f) return;
                    float w = getWidth(), h = getHeight(), x = -h + (w + h * 2) * sheenAt;
                    cv.save(); cv.skew(-0.45f, 0);
                    sp.setColor(0x26FFFFFF); cv.drawRect(x, 0, x + w * 0.34f, h, sp);
                    sp.setColor(0x33FFFFFF); cv.drawRect(x + w * 0.1f, 0, x + w * 0.15f, h, sp);
                    cv.restore();
                }
            };
            slab.addView(sheen, new LayoutParams(-1, -1));
            slab.setClipToOutline(false);
            slab.setClipChildren(true);

            setOnClickListener(v -> { if (FOCUSED != null) FOCUSED.accept(ofGame, item); turn(); });
            // Raised in a wave: each card swings up from lying flat, a beat after the one before it.
            if (!Ui.still()) {
                slab.setAlpha(0f); slab.setRotationX(-68f); slab.setTranslationY(Ui.dp(26));
                shadow.setAlpha(0f);
                long delay = 20 + Math.min(index, 14) * 22L;
                slab.animate().alpha(got ? 1f : 0.8f).rotationX(0f).translationY(0f).setStartDelay(delay).setDuration(300).setInterpolator(Ui.OUT).start();
                shadow.animate().alpha(1f).setStartDelay(delay + 60).setDuration(220).start();
            } else slab.setAlpha(got ? 1f : 0.8f);
        }

        @Override protected void onFocusChanged(boolean has, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(has, direction, previous);
            lifted = has;
            if (has && FOCUSED != null) FOCUSED.accept(ofGame, item);
            if (has) {
                // Swing toward where the cursor came from, then settle into the hover.
                kick = direction == FOCUS_RIGHT ? -15f : direction == FOCUS_LEFT ? 15f : 0f;
                since = SystemClock.uptimeMillis();
                setTranslationZ(Ui.dpf(8));   // above its neighbours while it is the one being looked at
                if (got && !Ui.still()) {
                    ValueAnimator s = Ui.animator(0f, 1f, 460, Ui.INOUT);
                    s.setStartDelay(40);
                    s.addUpdateListener(v -> { sheenAt = (float) v.getAnimatedValue(); sheen.invalidate(); });
                    s.addListener(new android.animation.AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(android.animation.Animator an) { sheenAt = -1f; sheen.invalidate(); }
                    });
                    s.start();
                }
                removeCallbacks(step);
                step.run();
            } else {
                setTranslationZ(0f);
                if (turned) turn();
            }
        }

        /** The hover. Runs only while this card has the cursor, at the rate chosen for background animation. */
        private final Runnable step = new Runnable() {
            @Override public void run() {
                float target = lifted ? 1f : 0f;
                lift += (target - lift) * (Ui.still() ? 1f : 0.24f);
                kick *= 0.86f;
                float t = (SystemClock.uptimeMillis() - since) / 1000f;
                boolean float_ = lifted && !Ui.still();
                if (!turning) {
                    slab.setRotationY(kick + (float_ ? (float) Math.sin(t * 1.3f) * 5.5f * lift : 0f));
                    slab.setRotationX(float_ ? (float) Math.cos(t * 1.05f) * 3.6f * lift : 0f);
                }
                float s = 1f + 0.1f * lift;
                slab.setScaleX(s); slab.setScaleY(s);
                slab.setTranslationY(-Ui.dpf(7) * lift + (float_ ? (float) Math.sin(t * 1.7f) * Ui.dpf(2.2f) * lift : 0f));
                slab.setTranslationZ(Ui.dpf(10) * lift);
                slab.setAlpha(got ? 1f : 0.8f + 0.2f * lift);
                shadow.setScaleX(1f + 0.16f * lift); shadow.setScaleY(1f + 0.22f * lift);
                shadow.setTranslationY(Ui.dpf(9) * lift);
                shadow.setAlpha(0.55f + 0.45f * lift);
                medal.hover(lift, t);
                boolean rest = !lifted && lift < 0.01f && Math.abs(kick) < 0.2f;
                if (rest) { lift = 0f; medal.hover(0f, 0f); slab.setRotationY(0f); slab.setRotationX(0f); slab.setScaleX(1f); slab.setScaleY(1f); slab.setTranslationY(0f); return; }
                // On the display's beat while it moves (a 16 ms timer drifts against the panel and stutters), and
                // at the player's chosen rate once it is only floating.
                if (Ui.still()) return;
                boolean settled = lifted && lift > 0.98f && Math.abs(kick) < 0.3f;
                if (!settled || Ui.fps >= 60) postOnAnimation(this); else postDelayed(this, 1000 / Math.max(15, Ui.fps));
            }
        };

        /** Over on its back and round again: out to the edge, the faces change, and in from the other side. */
        private void turn() {
            if (turning) return;
            turned = !turned;
            if (Ui.still()) { front.setVisibility(turned ? INVISIBLE : VISIBLE); back.setVisibility(turned ? VISIBLE : INVISIBLE); return; }
            turning = true;
            slab.animate().rotationY(90f).setStartDelay(0).setDuration(150).setInterpolator(Ui.IN).withEndAction(() -> {
                front.setVisibility(turned ? INVISIBLE : VISIBLE);
                back.setVisibility(turned ? VISIBLE : INVISIBLE);
                slab.setRotationY(-90f);
                slab.animate().rotationY(0f).setDuration(300).setInterpolator(new android.view.animation.OvershootInterpolator(1.6f))
                        .withEndAction(() -> { turning = false; since = SystemClock.uptimeMillis(); }).start();
            }).start();
        }

        @Override protected void onDetachedFromWindow() { removeCallbacks(step); super.onDetachedFromWindow(); }
    }

    /** A soft dark pool under a card; it spreads and drops as the card lifts. */
    private static final class Shadow extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Shadow(Context c) { super(c); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            p.setShader(new RadialGradient(0.5f, 0.5f, 0.62f, new int[]{0xD0000000, 0x8A000000, 0x00000000}, new float[]{0.55f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas c) {
            c.save();
            c.scale(getWidth(), getHeight());
            c.drawRect(-0.15f, -0.15f, 1.15f, 1.15f, p);
            c.restore();
        }
    }

    private static android.graphics.ColorMatrix grey() {
        android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
        m.setSaturation(0f);
        return m;
    }
}
