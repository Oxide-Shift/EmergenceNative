// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Every game's collectibles in one place, a section of its own beside Achievements (owner, 2026-12-10: "make
 * collectibles just as gorgeous as achievements. Maybe its own pane?"). The total across all four at the top, then a
 * slab per game: its seal, how many are found, the rail of every tag and document in the game's own order (crimson
 * where found), and the next one to look for. Opening a slab goes to that game's dossier; coming back returns to the
 * slab it was opened from.
 *
 * The slabs come up one after another and the total counts up. The slab under the cursor lifts and its rail runs in
 * again from the left, once. Then it is still: nothing here moves unless the cursor does.
 */
final class CollectiblesHub extends Screens.Screen {
    /** The game whose dossier was opened from here: coming back, the cursor returns to its slab, not to the top. */
    private String opened;
    private final String resume;

    CollectiblesHub(MainActivity a) { this(a, null); }
    private CollectiblesHub(MainActivity a, String resume) { super(a); this.resume = resume; }

    @Override boolean top() { return true; }
    @Override Screens.Screen fresh() { return new CollectiblesHub(a, opened); }
    @Override void scene(BreachView b) {
        if (a.wide) b.scene(0.84f, 0.3f, 76, 0.75f, 0.9f, Art.TALONS, Ui.BLOOD);
        else b.scene(0.5f, 1.05f, 120, 0.5f, 0f, Art.TALONS, Ui.BLOOD);
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        s[0].setClipChildren(false);
        col.addView(header(null, T.t("Collectibles")));
        a.collectibleGame(null);

        final Collectibles.Set[] sets = new Collectibles.Set[Games.ALL.length];
        int got = 0, all = 0, games = 0;
        for (int i = 0; i < sets.length; i++) {
            sets[i] = Collectibles.load(a, Games.ALL[i]);
            if (sets[i] == null || sets[i].items.isEmpty()) { sets[i] = null; continue; }
            got += sets[i].found; all += sets[i].items.size(); games++;
        }

        // Everything, across the games.
        LinearLayout top = new LinearLayout(a.ui);
        top.setGravity(Gravity.BOTTOM);
        final TextView count = Ui.medium(a.ui, "0", a.dual ? 46 : 54, Ui.TEXT);
        count.setIncludeFontPadding(false);
        top.addView(count);
        TextView of = Ui.medium(a.ui, T.t("of ") + all + T.t(" across ") + games + T.t(" games"), 16, Ui.SECOND);
        of.setPadding(Ui.dp(10), 0, 0, Ui.dp(7));
        top.addView(of);
        top.addView(new View(a.ui), new LinearLayout.LayoutParams(0, 1, 1));
        TextView left = Ui.medium(a.ui, all - got == 0 ? T.t("All found") : (all - got) + T.t(" to find"), 18, Ui.ACCENT_TEXT);
        left.setPadding(0, 0, 0, Ui.dp(6));
        top.addView(left);
        if (all > 0) {
            Kit.add(col, top, -1, -2, 14);
            Kit.add(col, new Screens.Bar(a.ui, got / (float) all), -1, Ui.dp(6), 8);
            Kit.add(col, Ui.text(a.ui, T.t("Every COG tag and document, where it is, and which you have."), 13.5f, Ui.MUTED), -1, -2, 10);
        }
        final int fGot = got;
        if (Ui.still()) count.setText(String.valueOf(got));
        else {
            ValueAnimator run = Ui.animator(0f, 1f, 520, Ui.OUT);
            run.setStartDelay(30);
            run.addUpdateListener(v -> count.setText(String.valueOf(Math.round(fGot * (float) v.getAnimatedValue()))));
            run.start();
        }

        int shown = 0;
        for (int i = 0; i < Games.ALL.length; i++) {
            if (sets[i] == null) continue;
            Slab slab = new Slab(a.ui, Games.ALL[i], sets[i], shown);
            Kit.add(col, slab, -1, -2, shown == 0 ? 16 : 10);
            if (focus == null || Games.ALL[i].id.equals(resume)) focus = slab;
            shown++;
        }
        if (resume != null && focus != null) {
            final View to = focus;
            s[0].post(() -> s[0].scrollTo(0, Math.max(0, to.getTop() - Ui.dp(72))));   // touch has no cursor to follow
        }
        return s[0];
    }

    /** One game: its seal, its numbers, its rail, the next one to find. */
    private final class Slab extends FrameLayout {
        private final LinearLayout body;
        private final CollectibleArt.Rail rail;
        private final Games.Game game;
        private boolean played;

        Slab(Context c, final Games.Game g, Collectibles.Set set, int index) {
            super(c);
            game = g;
            CollectibleCard.Facts f = CollectibleCard.Facts.of(set);
            int left = f.total - f.found;
            setClipChildren(false); setClipToPadding(false);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            setContentDescription(g.title + ", " + f.found + T.t(" of ") + f.total + T.t(" collectibles found")
                    + (f.next != null ? ", " + T.t("next: ") + f.next.name : ""));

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
            // Where the player is when the game says so; otherwise how far there is to go.
            boolean here = !f.hereName.isEmpty();
            TextView sub = Ui.text(c, left == 0 ? T.t("Complete")
                    : here ? T.t("You are here") + "  ·  " + (f.hereAct > 0 ? T.t("Act ") + f.hereAct + ", " : "") + f.hereName
                    : left + T.t(" to go"), 13, left == 0 ? Ui.OK : here ? Ui.EMBER : Ui.MUTED);
            sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setPadding(0, Ui.dp(2), 0, 0);
            names.addView(sub);
            head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout nums = Kit.column(c);
            nums.setGravity(Gravity.END);
            nums.addView(Ui.medium(c, f.found + " / " + f.total, 17, Ui.TEXT));
            nums.addView(Ui.medium(c, set.tracked ? T.t("Tracked by the game") : T.t("Tick them off"), 12, Ui.ACCENT_TEXT));
            head.addView(nums);
            head.addView(new Kit.Glyph(c, Art.CHEVRON, Ui.MUTED), new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
            Ui.margins(head.getChildAt(head.getChildCount() - 1), 10, 0, 0, 0);
            body.addView(head);

            Kit.add(body, new Screens.Bar(c, f.total == 0 ? 0 : f.found / (float) f.total), -1, Ui.dp(4), 12);

            rail = new CollectibleArt.Rail(c, 22);
            rail.set(set);
            Kit.add(body, rail, -1, -2, 12);

            // The next one to look for, as on the lower screen's readout.
            LinearLayout nx = new LinearLayout(c);
            nx.setGravity(Gravity.CENTER_VERTICAL);
            View bar = new View(c);
            bar.setBackgroundColor(f.next != null ? Ui.BLOOD_HOT : Ui.OK);
            nx.addView(bar, new LinearLayout.LayoutParams(Ui.dp(3), Ui.dp(18)));
            TextView label = Ui.eyebrow(c, f.next != null ? T.t("Next") : T.t("Done"), f.next != null ? Ui.ACCENT_TEXT : Ui.OK);
            label.setPadding(Ui.dp(9), 0, Ui.dp(10), 0);
            nx.addView(label);
            TextView hint = Ui.text(c, f.next != null ? f.next.name + (f.next.area.isEmpty() ? "" : "  —  " + f.next.area)
                    : T.t("Every collectible in this game is found."), 13.5f, Ui.TEXT);
            hint.setSingleLine(true); hint.setEllipsize(TextUtils.TruncateAt.END);
            nx.addView(hint, new LinearLayout.LayoutParams(0, -2, 1));
            Kit.add(body, nx, -1, -2, 10);

            setOnClickListener(v -> { opened = g.id; a.go(new CollectiblesScreen(a, g)); });
            if (!Ui.still()) {
                body.setAlpha(0f); body.setTranslationY(Ui.dp(30)); body.setRotationX(-24f);
                body.animate().alpha(1f).translationY(0f).rotationX(0f).setStartDelay(20 + index * 40L).setDuration(320).setInterpolator(Ui.OUT).start();
                rail.play(120 + index * 60L);
            }
        }

        @Override protected void onFocusChanged(boolean has, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(has, direction, previous);
            if (has) a.collectibleGame(game);   // its tags brighten on the wall above, its next one hangs on the chain
            setTranslationZ(has ? Ui.dpf(8) : 0f);
            body.setSelected(has);
            float s = has ? 1.035f : 1f;
            if (Ui.still()) { body.setScaleX(s); body.setScaleY(s); body.setTranslationY(has ? -Ui.dpf(4) : 0f); return; }
            body.animate().scaleX(s).scaleY(s).translationY(has ? -Ui.dpf(4) : 0f).setStartDelay(0).setDuration(160).setInterpolator(Ui.OUT).start();
            // One run along the tags as the cursor arrives (not the first time: the page's own arrival just ran it).
            if (has && played) rail.play(0);
            if (has) played = true;
        }
    }
}
