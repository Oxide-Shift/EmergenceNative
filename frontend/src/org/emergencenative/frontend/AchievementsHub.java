// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Every game's achievements in one place: the total across all four at the top, then a slab per game with how
 * far the player is and a row of its medals. Opening a slab goes to that game's wall.
 *
 * The slabs come up one after another when the screen opens and the totals count up. The slab under the cursor
 * lifts and one wave runs along its medals, each one rising, turning its ring and catching the light in turn.
 * Then it is still: nothing on this screen moves unless the cursor does.
 */
final class AchievementsHub extends Screens.Screen {
    AchievementsHub(MainActivity a) { super(a); }

    @Override boolean top() { return true; }
    @Override Screens.Screen fresh() { return new AchievementsHub(a); }
    @Override void scene(BreachView b) {
        if (a.wide) b.scene(0.84f, 0.3f, 76, 0.75f, 0.9f, Art.TALONS, Ui.BLOOD);
        else b.scene(0.5f, 1.05f, 120, 0.5f, 0f, Art.TALONS, Ui.BLOOD);
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        s[0].setClipChildren(false);
        col.addView(header(null, T.t("Achievements")));
        a.achievementGame(null);
        a.achievementFocus(null, null);

        final Achievements.Set[] sets = new Achievements.Set[Games.ALL.length];
        int got = 0, all = 0, score = 0, scoreAll = 0;
        boolean anyReal = false;
        for (int i = 0; i < sets.length; i++) {
            sets[i] = AchievementsScreen.of(a, Games.ALL[i]);
            if (sets[i] == null) continue;
            // A stand-in list is not counted: the totals are what the player can really earn here.
            if (sets[i].placeholder && a.games.demo == null) continue;
            all += sets[i].items.size(); scoreAll += sets[i].scoreTotal;
            got += sets[i].unlocked; score += sets[i].score;
            anyReal |= !sets[i].placeholder;
        }

        // Everything, across all four games.
        LinearLayout top = new LinearLayout(a.ui);
        top.setGravity(Gravity.BOTTOM);
        final TextView count = Ui.medium(a.ui, "0", a.dual ? 46 : 54, Ui.TEXT);
        count.setIncludeFontPadding(false);
        top.addView(count);
        TextView of = Ui.medium(a.ui, T.t("of ") + all + T.t(" across ") + Games.ALL.length + T.t(" games"), 16, Ui.SECOND);
        of.setPadding(Ui.dp(10), 0, 0, Ui.dp(7));
        top.addView(of);
        top.addView(new View(a.ui), new LinearLayout.LayoutParams(0, 1, 1));
        final TextView points = Ui.medium(a.ui, "0 / " + scoreAll + " G", 18, Ui.ACCENT_TEXT);
        points.setPadding(0, 0, 0, Ui.dp(6));
        top.addView(points);
        // "0 of 0" says nothing: the totals appear once at least one game has handed over its real list.
        if (all > 0) {
            Kit.add(col, top, -1, -2, 14);
            Kit.add(col, new Screens.Bar(a.ui, got / (float) all), -1, Ui.dp(6), 8);
        }
        final int fGot = got, fScore = score, fAll = scoreAll;
        if (Ui.still()) { count.setText(String.valueOf(got)); points.setText(score + " / " + scoreAll + " G"); }
        else {
            ValueAnimator run = Ui.animator(0f, 1f, 520, Ui.OUT);
            run.setStartDelay(30);
            run.addUpdateListener(v -> {
                float f = (float) v.getAnimatedValue();
                count.setText(String.valueOf(Math.round(fGot * f)));
                points.setText(Math.round(fScore * f) + " / " + fAll + " G");
            });
            run.start();
        }

        for (int i = 0; i < Games.ALL.length; i++) {
            if (sets[i] == null) continue;
            Slab slab = new Slab(a.ui, Games.ALL[i], sets[i], i);
            Kit.add(col, slab, -1, -2, i == 0 ? 16 : 10);
            if (focus == null && slab.isFocusable()) focus = slab;
        }

        // Collectibles: the campaign's COG tags and documents, one row per game, each opening its finder.
        TextView ch = Ui.display(a.ui, T.t("Collectibles"), Ui.locust ? 14 : 17, Ui.TEXT);
        ch.setLetterSpacing(Ui.locust ? 0.04f : 0.1f);
        Kit.add(col, ch, -1, -2, 26);
        Kit.add(col, Ui.text(a.ui, T.t("Where every COG tag and document is, and which you have."), 13.5f, Ui.MUTED), -1, -2, 4);
        for (int i = 0; i < Games.ALL.length; i++) {
            final Games.Game g = Games.ALL[i];
            Collectibles.Set cs = Collectibles.load(a, g);
            if (cs == null || cs.items.isEmpty()) continue;
            LinearLayout row = new LinearLayout(a.ui);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(new Plate(Plate.CARD).accent(g.tint));
            row.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            Kit.Seal seal = new Kit.Seal(a.ui, g.kind, g.tint);
            seal.tile = true;
            row.addView(seal, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
            LinearLayout words = Kit.column(a.ui);
            words.setPadding(Ui.dp(12), 0, Ui.dp(10), 0);
            words.addView(Ui.medium(a.ui, g.title, 15.5f, Ui.TEXT));
            Kit.add(words, new Screens.Bar(a.ui, cs.found / (float) cs.items.size()), -1, Ui.dp(4), 8);
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(Ui.medium(a.ui, cs.found + " / " + cs.items.size(), 16, Ui.TEXT));
            View chev = new Kit.Glyph(a.ui, Art.CHEVRON, Ui.MUTED);
            row.addView(chev, new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
            Ui.margins(chev, 10, 0, 0, 0);
            row.setContentDescription(g.title + ", " + cs.found + T.t(" of ") + cs.items.size() + T.t(" collectibles found"));
            Kit.pressable(row);
            row.setOnClickListener(v -> a.go(new CollectiblesScreen(a, g)));
            Kit.add(col, row, -1, -2, i == 0 ? 12 : 8);
            if (focus == null) focus = row;
        }
        return s[0];
    }

    /** One game: its seal, its numbers, a row of its medals. */
    private final class Slab extends FrameLayout {
        private final ArrayList<Medal> medals = new ArrayList<>();
        private final LinearLayout body;
        private boolean lifted;
        private float lift;
        private long since;
        private final Games.Game game;

        Slab(Context c, final Games.Game g, Achievements.Set set, int index) {
            super(c);
            game = g;
            setClipChildren(false); setClipToPadding(false);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setContentDescription(g.title + ", " + set.unlocked + T.t(" of ") + set.items.size() + " achievements, " + set.score + T.t(" gamerscore")
                    + (set.placeholder ? T.t(", placeholder list") : ""));

            body = Kit.column(c);
            body.setBackground(new Plate(Plate.CARD).accent(g.tint));
            body.setPadding(Ui.dp(14), Ui.dp(14), Ui.dp(14), Ui.dp(14));
            body.setClipChildren(false); body.setClipToPadding(false);
            body.setCameraDistance(c.getResources().getDisplayMetrics().density * 9000f);
            addView(body, new LayoutParams(-1, -2));

            LinearLayout head = new LinearLayout(c);
            head.setGravity(Gravity.CENTER_VERTICAL);
            Kit.Seal seal = new Kit.Seal(c, g.kind, g.tint);
            seal.tile = true;
            head.addView(seal, new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
            LinearLayout names = Kit.column(c);
            names.setPadding(Ui.dp(12), 0, Ui.dp(8), 0);
            names.addView(Ui.medium(c, g.title, 16.5f, Ui.TEXT));
            // Without its real list a game shows no made-up medals: it says when its own will appear.
            final boolean waiting = set.placeholder && a.games.demo == null;
            TextView sub = Ui.text(c, waiting ? T.t("Its achievements appear here after you first play it") : set.placeholder ? T.t("Placeholder list") : set.unlocked == set.items.size() ? T.t("Complete") : (set.items.size() - set.unlocked) + T.t(" to go"), 13, set.placeholder && !waiting ? Ui.WARN : Ui.MUTED);
            sub.setPadding(0, Ui.dp(2), 0, 0);
            names.addView(sub);
            head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout nums = Kit.column(c);
            nums.setGravity(Gravity.END);
            nums.addView(Ui.medium(c, set.unlocked + " / " + set.items.size(), 17, Ui.TEXT));
            nums.addView(Ui.medium(c, set.score + " / " + set.scoreTotal + " G", 13, Ui.ACCENT_TEXT));
            if (!waiting) {
                head.addView(nums);
                head.addView(new Kit.Glyph(c, Art.CHEVRON, Ui.MUTED), new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
                Ui.margins(head.getChildAt(head.getChildCount() - 1), 10, 0, 0, 0);
            }
            body.addView(head);
            if (waiting) {
                setFocusable(false);
                setAlpha(0.72f);
                return;
            }

            Kit.add(body, new Screens.Bar(c, set.items.isEmpty() ? 0 : set.unlocked / (float) set.items.size()), -1, Ui.dp(4), 12);

            // A row of its medals: the most recently earned first, then the ones still to win.
            LinearLayout row = new LinearLayout(c);
            row.setClipChildren(false); row.setClipToPadding(false);
            ArrayList<Achievements.Item> order = AchievementsScreen.ordered(set);
            int show = Math.min(order.size(), a.wide ? 10 : 6);
            for (int i = 0; i < show; i++) {
                Achievements.Item it = order.get(i);
                android.graphics.Bitmap pic = it.icon != null && !(it.at == 0 && it.secret()) ? AchievementsScreen.icon(it.icon) : null;
                Medal m = new Medal(c, it, pic);
                medals.add(m);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(a.wide ? 56 : 52), 1);
                row.addView(m, lp);
            }
            Kit.add(body, row, -1, -2, 12);

            setOnClickListener(v -> a.go(new AchievementsScreen(a, g)));
            if (!Ui.still()) {
                body.setAlpha(0f); body.setTranslationY(Ui.dp(30)); body.setRotationX(-24f);
                body.animate().alpha(1f).translationY(0f).rotationX(0f).setStartDelay(20 + index * 40L).setDuration(320).setInterpolator(Ui.OUT).start();
            }
        }

        @Override protected void onFocusChanged(boolean has, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(has, direction, previous);
            lifted = has;
            if (has) a.achievementGame(game);   // its tags brighten on the wall above
            setTranslationZ(has ? Ui.dpf(8) : 0f);
            if (has) since = SystemClock.uptimeMillis();
            removeCallbacks(step);
            step.run();
        }

        /** The lift and the wave along the medals. Runs only while this slab has the cursor. */
        private final Runnable step = new Runnable() {
            @Override public void run() {
                lift += ((lifted ? 1f : 0f) - lift) * (Ui.still() ? 1f : 0.22f);
                float t = (SystemClock.uptimeMillis() - since) / 1000f;
                float s = 1f + 0.035f * lift;
                body.setScaleX(s); body.setScaleY(s);
                body.setTranslationY(-Ui.dpf(4) * lift);
                body.setSelected(lifted);
                for (int i = 0; i < medals.size(); i++) {
                    // One wave, left to right, as the cursor arrives; then the medals stand still, a little raised.
                    float pass = t * 3.2f - i * 0.55f;
                    float wave = lifted && !Ui.still() && pass > 0f && pass < 3.14f ? (float) Math.sin(pass) : 0f;
                    Medal m = medals.get(i);
                    float up = lift * (0.35f + 0.65f * wave);
                    m.hover(up, t + i * 0.4f);
                    m.setTranslationY(-Ui.dpf(5) * up);
                    float ms = 1f + 0.12f * up;
                    m.setScaleX(ms); m.setScaleY(ms);
                }
                if (!lifted && lift < 0.01f) {
                    lift = 0f;
                    for (Medal m : medals) { m.hover(0f, 0f); m.setTranslationY(0f); m.setScaleX(1f); m.setScaleY(1f); }
                    body.setScaleX(1f); body.setScaleY(1f); body.setTranslationY(0f);
                    return;
                }
                // Nothing left to move once the lift has settled and the wave has passed the last medal.
                boolean passed = t * 3.2f - (medals.size() - 1) * 0.55f > 3.14f;
                if (lifted && lift > 0.995f && passed) return;
                if (!Ui.still()) postOnAnimation(this);   // on the display's beat, not a drifting 16 ms timer
            }
        };

        @Override protected void onDetachedFromWindow() { removeCallbacks(step); super.onDetachedFromWindow(); }
    }
}
