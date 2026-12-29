// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.StatFs;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

/** Every screen of the shell. Each one says where the emergence hole sits while it is showing. */
final class Screens {

    abstract static class Screen {
        final MainActivity a;
        View focus;
        private View view;
        Screen(MainActivity a) { this.a = a; }
        final View view() { if (view == null) view = build(); return view; }
        abstract View build();
        abstract void scene(BreachView b);
        abstract Screen fresh();
        boolean top() { return false; }
        void entered(boolean first) {}
        /** A controller button other than A, B and the arrows, pressed while this screen is in front. True when used. */
        boolean key(int code) { return false; }
        void focus() { if (focus != null) focus.requestFocus(); }

        /** Scrolling page with the standard margins; top-level pages leave room for the navigation. */
        LinearLayout page(ScrollView[] out) {
            // The page runs under the section bar (lower screen, phones held upright) and the status line. The
            // controller's cursor must never land on a row hidden behind them, so a row it moves to is scrolled
            // clear of both, not only into the page's full height (2026-12-08: Graphics driver sat behind the bar).
            // It also scrolls a step ahead: a strip of the next row stays in view, so the row the cursor moves to is
            // already clear of the bar when it lands there, instead of starting behind it and sliding up (owner,
            // 2026-12-08: "sometimes goes behind the menu on the bottom screen when scrolling down").
            final int under = Ui.dp(14) + (top() && !a.wide ? a.navInset() : 0), over = Ui.dp(58), peek = Ui.dp(72);
            ScrollView s = new ScrollView(a.ui) {
                @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
                    if (getChildCount() == 0) return super.computeScrollDeltaToGetChildRectOnScreen(rect);
                    android.graphics.Rect r = new android.graphics.Rect(rect);
                    // The look-ahead only while it leaves the row itself room; a very tall row just clears the bars.
                    int ahead = r.height() + over + under + peek * 2 <= getHeight() ? peek : 0;
                    r.top = Math.max(0, r.top - over - ahead);
                    r.bottom = Math.min(getChildAt(0).getHeight(), r.bottom + under + ahead);
                    return super.computeScrollDeltaToGetChildRectOnScreen(r);
                }
            };
            s.setFillViewport(true);
            s.setVerticalScrollBarEnabled(false);
            s.setClipToPadding(false);
            LinearLayout col = Kit.column(a.ui);
            int side = Ui.dp(a.wide ? 32 : 18);
            col.setPadding(side + (top() && a.wide ? a.navInset() : 0), Ui.dp(a.wide ? 22 : 18), side,
                    Ui.dp(20) + (top() && !a.wide ? a.navInset() : 0));
            col.setClipChildren(false); col.setClipToPadding(false);
            s.addView(col, new ScrollView.LayoutParams(-1, -2));
            out[0] = s;
            return col;
        }

        LinearLayout header(String crumb, String title) {
            LinearLayout h = new LinearLayout(a.ui);
            h.setGravity(Gravity.CENTER_VERTICAL);
            if (!top()) {
                FrameLayout back = new FrameLayout(a.ui);
                back.setBackground(new Plate(Plate.SECONDARY).cut(6));
                Kit.Glyph g = new Kit.Glyph(a.ui, Art.BACK, Ui.TEXT);
                back.addView(g, new FrameLayout.LayoutParams(Ui.dp(20), Ui.dp(20), Gravity.CENTER));
                back.setContentDescription(T.t("Back"));
                Kit.pressable(back);
                back.setOnClickListener(v -> a.back());
                h.addView(back, new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
                Ui.margins(back, 0, 0, 16, 0);
            }
            // Every section opens with the project's seal beside its name.
            if (top() && (!a.wide || a.dual)) {   // one wide screen has the mark at the head of its rail already
                View mark = Kit.mark(a.ui, 28);
                if (mark != null) { h.addView(mark); Ui.margins(mark, 0, 0, 10, 0); }
            }
            LinearLayout col = Kit.column(a.ui);
            if (crumb != null) col.addView(Ui.eyebrow(a.ui, crumb, Ui.ACCENT_TEXT));
            TextView t = Ui.display(a.ui, title, Ui.locust ? (top() ? 18 : 16) : (top() ? 22 : 20), Ui.TEXT);
            t.setLetterSpacing(Ui.locust ? 0.04f : top() ? 0.12f : 0.06f);
            // A title is one line. With the seal beside it the longest ("Achievements" on the Thor's lower screen,
            // 2026-12-08) wrapped its last letters onto a second line: it shrinks to fit instead.
            t.setSingleLine(true);
            t.addOnLayoutChangeListener((v, l, tp, r, bt, ol, ot, or, ob) -> {
                int room = v.getWidth() - v.getPaddingLeft() - v.getPaddingRight();
                if (room <= 0) return;
                String s = t.getText().toString();
                float need = Ui.measureDisplay(s, t.getPaint()) + t.getTextSize() * 0.15f;
                if (need > room) t.post(() -> t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.getTextSize() * room / need));
            });
            if (crumb != null) t.setPadding(0, Ui.dp(4), 0, 0);
            col.addView(t);
            h.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            // Design-review marker; kept off deeper screens, whose titles need the width more.
            // It sits under the title, clear of whatever stands beside the title (the name button on the library).
            if (a.games.demo != null && top()) Kit.add(col, Kit.chip(a.ui, T.t("Demo data"), Ui.WARN), -2, -2, 5);
            if (a.wide || a.dual) {
                // The status line (time, signal, battery) owns the top right corner: leave it its room. On the
                // lower screen of two a deeper screen shows only time and battery there, so it needs less.
                h.addView(new View(a.ui), new LinearLayout.LayoutParams(Ui.dp(a.dual && !top() ? 160 : 276), 1));
            }
            return h;
        }
    }

    // ------------------------------------------------------------------ Library

    static final class Library extends Screen {
        private LinearLayout hero;
        private final View[] cards = new View[Games.ALL.length];
        private View primary;
        private LinearLayout keys;

        Library(MainActivity a) { super(a); }

        /** X opens the selected game's details, Start plays it and Select changes the name, wherever the cursor is. */
        @Override boolean key(int code) {
            if (code == android.view.KeyEvent.KEYCODE_BUTTON_SELECT) { a.askName(); return true; }
            if (code == android.view.KeyEvent.KEYCODE_BUTTON_X) { secondary(a, a.selected, a.games.status(a.selected)); return true; }
            if (code == android.view.KeyEvent.KEYCODE_BUTTON_START) { primaryAction(a, a.selected, a.games.status(a.selected)); return true; }
            return false;
        }

        /** The cursor lives on the games: the selected game's card is where it starts and where it comes back to. */
        private void aim(Games.Game g) {
            for (int i = 0; i < cards.length; i++) if (Games.ALL[i] == g && cards[i] != null) focus = cards[i];
        }

        /**
         * The two actions under the games are for fingers. With a controller the card itself is the game:
         * A on it plays, X opens its details, so the cursor never has to travel to a button.
         */
        private View action(View button, String key) {
            button.setFocusable(false);
            // One screen has the key line along the bottom; on two, the buttons carry the key themselves.
            return a.dual && Ui.pad() ? Kit.keyed(button, key) : button;
        }
        @Override boolean top() { return true; }
        @Override Screen fresh() { return new Library(a); }

        @Override void scene(BreachView b) {
            Games.Game g = a.selected;
            // One wide screen with the game's picture: the picture is the stage, as on the upper screen of two.
            if (a.wide && a.singleRail(g)) return;
            if (a.wide) b.scene(0.765f, 0.45f, 84, 1f, 0.9f, g.kind, g.tint);
            else b.scene(0.76f, 0.2f, 44, 0.9f, 0.75f, g.kind, g.tint);
        }

        @Override View build() {
            Context c = a.ui;
            ScrollView[] s = new ScrollView[1];
            LinearLayout col = page(s);
            if (a.dual) return deck(s[0], col);
            // As on the lower screen of two: who is playing in the top left corner, the device's state top right.
            // The app's name moves down to the rail, above the game's.
            LinearLayout wideHead;
            if (a.wide) {
                wideHead = new LinearLayout(c);
                wideHead.setGravity(Gravity.CENTER_VERTICAL);
                wideHead.setClipChildren(false);
                wideHead.addView(player(a));
                if (a.games.demo != null) { View chip = Kit.chip(c, T.t("Demo data"), Ui.WARN); wideHead.addView(chip); Ui.margins(chip, 14, 0, 0, 0); }
            } else {
                wideHead = header(null, "Emergence Native");
                wideHead.addView(player(a), wideHead.getChildCount());
            }
            col.addView(wideHead);

            FrameLayout frame = new FrameLayout(c);
            if (!a.wide) frame.setBackground(new Plate(Plate.FRAME));
            hero = Kit.column(c);
            if (a.wide) hero.setPadding(Ui.dp(2), 0, Ui.dp(2), Ui.dp(2));
            else hero.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(22));
            hero.setGravity(a.wide ? Gravity.BOTTOM : Gravity.CENTER_VERTICAL);
            hero.setClipChildren(false); hero.setClipToPadding(false);
            frame.setClipChildren(false);
            frame.addView(hero, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, a.wide ? 0 : -2, a.wide ? 1 : 0);
            fl.topMargin = Ui.dp(14);
            if (!a.wide) frame.setMinimumHeight(Ui.dp(300));
            col.addView(frame, fl);

            LinearLayout strip = new LinearLayout(c);
            strip.setOrientation(a.wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            strip.setClipChildren(false);
            for (int i = 0; i < Games.ALL.length; i++) {
                final Games.Game g = Games.ALL[i];
                View card = card(g);
                LinearLayout.LayoutParams lp = a.wide ? new LinearLayout.LayoutParams(0, Ui.dp(104), 1)
                        : new LinearLayout.LayoutParams(-1, Ui.dp(84));
                if (i > 0) { if (a.wide) lp.leftMargin = Ui.dp(10); else lp.topMargin = Ui.dp(8); }
                strip.addView(card, lp);
                cards[i] = card;
            }
            Kit.add(col, strip, -1, -2, 12);

            if (a.wide) {
                LinearLayout foot = new LinearLayout(c);
                foot.setGravity(Gravity.CENTER_VERTICAL);
                keys = new LinearLayout(c);
                keys.setGravity(Gravity.CENTER_VERTICAL);
                foot.addView(keys);
                Kit.add(col, foot, -1, -2, 12);
            }
            select(a.selected, false);
            return s[0];
        }

        /** Lower screen of a dual-screen device: four big game slabs to touch, then the actions. */
        private View deck(ScrollView scroll, LinearLayout col) {
            // Who is playing, first thing on the first screen: press it to change the name.
            LinearLayout head = new LinearLayout(a.ui);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setClipChildren(false);
            View mark = Kit.mark(a.ui, 38);
            if (mark != null) { head.addView(mark); Ui.margins(mark, 0, 0, 12, 0); }
            head.addView(player(a));
            col.addView(head);
            for (int row = 0; row < 2; row++) {
                LinearLayout line = new LinearLayout(a.ui);
                line.setClipChildren(false);
                for (int k = 0; k < 2; k++) {
                    int i = row * 2 + k;
                    cards[i] = card(Games.ALL[i], new int[]{1, 2, 3, 4}[i % 4]);
                    // The four games are the whole lower screen now: their buttons moved up to the stage as prompts.
                    // Two rows share the screen under the name button and above the sections, whatever its size.
                    int room = a.ui.getResources().getDisplayMetrics().heightPixels - a.navInset() - Ui.dp(18 + 40 + 14 + 10 + 20 + 8);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Math.max(Ui.dp(110), Math.min(Ui.dp(200), room / 2)), 1);
                    if (k > 0) lp.leftMargin = Ui.dp(10);
                    line.addView(cards[i], lp);
                }
                Kit.add(col, line, -1, -2, row == 0 ? 14 : 10);
            }
            hero = Kit.column(a.ui);
            hero.setClipChildren(false);
            Kit.add(col, hero, -1, -2, 14);
            select(a.selected, false);
            // The four cards are the whole screen and stay put: nothing here scrolls. Before, the page could move a few
            // pixels, so the first press down slid the cards instead of moving the cursor and the highlight sat oddly
            // (owner, 2026-12-04: "We gotta lock the cards in place").
            scroll.setSmoothScrollingEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOnScrollChangeListener((v, x, y, ox, oy) -> { if (x != 0 || y != 0) v.scrollTo(0, 0); });
            // And the page must really fit, not merely be held still: a page taller than its window swallows the
            // press down (it thinks it scrolled), so the cursor never reached the sections under the cards. Whatever
            // the page is too tall by comes off the cards, until it fits.
            scroll.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                int passes;
                @Override public void onGlobalLayout() {
                    if (scroll.getHeight() == 0 || col.getHeight() == 0) return;
                    int over = col.getHeight() - (scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom());
                    if (over <= 0) {
                        // It fits: the two rows of cards sit midway between the name button and the sections, the
                        // same gap above as below (owner, 2026-12-04: "center the cards top to bottom").
                        View first = cards[0] == null ? null : (View) cards[0].getParent(), last = cards[2] == null ? null : (View) cards[2].getParent();
                        if (first == null || last == null) return;
                        int above = first.getTop() - head.getBottom();
                        int below = col.getHeight() - (col.getPaddingBottom() - Ui.dp(20)) - last.getBottom();   // down to the sections bar, which lies over the page's bottom padding
                        float shift = (below - above) / 2f;
                        first.setTranslationY(shift); last.setTranslationY(shift);
                        return;
                    }
                    if (passes++ >= 6) return;
                    for (View card : cards) {
                        if (card == null) continue;
                        ViewGroup.LayoutParams lp = card.getLayoutParams();
                        lp.height = Math.max(Ui.dp(90), lp.height - (over + 1) / 2 - 1);
                        card.setLayoutParams(lp);
                    }
                }
            });            // Once the real sizes are known the cards take whatever height is left over, so the block fills the
            // space between the name button and the sections instead of leaving a gap above them.
            scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                boolean fitted;
                @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                    if (fitted || scroll.getHeight() == 0 || col.getHeight() == 0) return;
                    fitted = true;
                    View last = cards[2] == null ? null : (View) cards[2].getParent();
                    if (last == null) return;
                    // What lies between the foot of the second row and the foot of the screen, less a margin like the one above the cards.
                    int spare = scroll.getHeight() - scroll.getPaddingBottom() - col.getTop() - col.getPaddingBottom() - last.getBottom() - Ui.dp(2);
                    if (spare < Ui.dp(6)) return;
                    for (View card : cards) {
                        if (card == null) continue;
                        ViewGroup.LayoutParams lp = card.getLayoutParams();
                        lp.height = Math.min(Ui.dp(250), lp.height + spare / 2);
                        card.setLayoutParams(lp);
                    }
                }
            });
            return scroll;
        }

        private View card(final Games.Game g) { return card(g, 0); }

        /** A game's card; edge = which side has the bite out of it when the four make one broken slab (0 = whole). */
        private View card(final Games.Game g, int edge) {
            Games.Status st = a.games.status(g);
            FrameLayout card = new FrameLayout(a.ui);
            Plate slab = new Plate(Plate.CARD).accent(g.tint).slab(edge);
            card.setBackground(slab);
            android.graphics.Bitmap cover = GameArt.slot(g);
            if (cover != null) card.addView(new GameArt.Cover(a.ui, cover, slab.cutPx()).slab(edge), new FrameLayout.LayoutParams(-1, -1));
            LinearLayout col = Kit.column(a.ui);
            col.setGravity(Gravity.BOTTOM);
            col.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(13));
            TextView t = Ui.medium(a.ui, g.title, 16, Ui.TEXT);
            t.setMaxLines(2);
            LinearLayout line = Kit.status(a.ui, st.label(), st.color(), st.busy());
            if (!a.dual) {
                // The strip of four on one screen is low: a long name shrinks to one line instead of running up
                // under the seal, and a long status ends in an ellipsis instead of pushing out of the card.
                t.setMaxLines(1);
                t.setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                TextView status = (TextView) line.getChildAt(1);
                status.setSingleLine(true);
                status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            }
            col.addView(t, new LinearLayout.LayoutParams(-1, a.dual ? -2 : Ui.dp(24)));
            ((TextView) line.getChildAt(1)).setTextSize(13.5f);
            ((TextView) line.getChildAt(1)).setTextColor(Ui.SECOND);
            line.setPadding(0, Ui.dp(5), 0, 0);
            col.addView(line);
            card.addView(col, new FrameLayout.LayoutParams(-1, -1));
            Kit.Seal seal = new Kit.Seal(a.ui, g.kind, g.tint);
            seal.tile = true;
            seal.bare = true;
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(Ui.dp(34), Ui.dp(34), Gravity.END | Gravity.TOP);
            sp.topMargin = Ui.dp(10); sp.rightMargin = Ui.dp(16);
            card.addView(seal, sp);
            if (a.dual) {
                FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(-2, Ui.dp(36), Gravity.START | Gravity.TOP);
                ap.topMargin = Ui.dp(12); ap.leftMargin = Ui.dp(12);
                card.addView(actionTag(g, st), ap);
                FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(Ui.dp(40), Ui.dp(40), Gravity.END | Gravity.BOTTOM);
                mp.bottomMargin = Ui.dp(12); mp.rightMargin = Ui.dp(12);
                card.addView(moreCorner(g), mp);
            }
            card.setContentDescription(g.title + ", " + st.label());
            card.setTag("tour:card");
            Kit.pressable(card);
            card.setOnFocusChangeListener((v, has) -> { if (has && !v.isInTouchMode()) select(g, true); });
            // The card is the game. A first touch on another game brings it up; pressing the one that is up
            // does what its red button does (play, or set up when it is not installed yet).
            card.setOnClickListener(v -> {
                if (a.selected != g) select(g, true);
                else primaryAction(a, g, a.games.status(g));
            });
            return card;
        }

        void select(Games.Game g, boolean animate) {
            boolean changed = a.selected != g;
            a.selected = g;
            for (int i = 0; i < cards.length; i++) if (cards[i] != null) cards[i].setSelected(Games.ALL[i] == g);
            aim(g);
            if (!changed && hero.getChildCount() > 0) return;
            if (changed) { a.scene(this); if (animate) DeckBackdrop.flare(); }
            final Games.Status st = a.games.status(g);
            if (a.dual) { hero.removeAllViews(); deckActions(g, st, animate); return; }
            if (a.wide) { if (!railUpdate(g, st, animate)) { hero.removeAllViews(); railHero(g, st, animate); } return; }
            hero.removeAllViews();
            hero.addView(Ui.eyebrow(a.ui, T.t("Your library"), Ui.ACCENT_TEXT));
            TextView title = Ui.display(a.ui, g.title.replace(":", ""), a.wide ? (Ui.locust ? 33 : 42) : (Ui.locust ? 24 : 30), Ui.TEXT);
            title.setShadowLayer(Ui.dp(14), 0, Ui.dp(2), 0xE6000000);
            Kit.add(hero, title, -2, -2, 8);
            LinearLayout state = new LinearLayout(a.ui);
            state.setGravity(Gravity.CENTER_VERTICAL);
            state.addView(Kit.status(a.ui, st.label(), st.color(), st.busy()));
            if (st.badge() != null) {
                View chip = Kit.chip(a.ui, st.badge(), Ui.WARN);
                state.addView(chip);
                Ui.margins(chip, 14, 0, 0, 0);
            }
            Kit.add(hero, state, -2, -2, 14);
            if (st.state == Games.State.IMPORTING && st.progress >= 0) Kit.add(hero, new Bar(a.ui, st.progress).live(), Ui.dp(300), Ui.dp(6), 12);
            if (st.note != null) {
                TextView note = Ui.text(a.ui, st.note, 15, Ui.SECOND);
                note.setMaxWidth(Ui.dp(400));
                Kit.add(hero, note, -2, -2, 10);
            }
            LinearLayout actions = new LinearLayout(a.ui);
            actions.setClipChildren(false);
            primary = Kit.button(a.ui, st.action(), Plate.PRIMARY, v -> act(g, st));
            primary.setTag("tour:primary");
            actions.addView(action(primary, "A"));
            View details = action(Kit.button(a.ui, secondaryLabel(st), Plate.SECONDARY, v -> secondary(a, g, st)), "X");
            actions.addView(details);
            Ui.margins(details, 12, 0, 0, 0);
            Kit.add(hero, actions, -2, -2, 22);
            if (keys != null) {
                keys.removeAllViews();
                keys.addView(Kit.hint(a.ui, "A", st.action()));
                keys.addView(Kit.hint(a.ui, "X", secondaryLabel(st)));
                keys.addView(Kit.hint(a.ui, "B", T.t("Back")));
                keys.addView(Kit.hint(a.ui, "LB", ""));
                keys.addView(Kit.hint(a.ui, "RB", T.t("Sections")));
            }
            if (animate) Ui.stagger(hero, 60);
        }

        private void act(Games.Game g, Games.Status st) { primaryAction(a, g, st); }

        /**
         * One wide screen: the same rail as the upper screen of a handheld with two. The picture fills the screen;
         * across its foot run the tagline, the emblem, the name and state, and the two weighted buttons.
         */
        // The rail as built, so a change of game updates it in place: the frame stays still (owner, 2026-12-09).
        private TextView rTitle, rA, rX;
        private LinearLayout rState, rNames;
        private boolean rTall;
        private String rStateKey;
        private Games.Game rGame, rNowG;
        private Games.Status rNowSt;

        private void railState(LinearLayout state, LinearLayout names, Games.Status st) {
            View moved = names.findViewWithTag("rail:chip");
            if (moved != null && moved.getParent() == names) names.removeView(moved);
            state.removeAllViews();
            state.addView(Kit.status(a.ui, st.label(), st.color(), st.busy()));
            if (st.badge() != null) {
                final View chip = Kit.chip(a.ui, st.badge(), Ui.WARN);
                chip.setTag("rail:chip");
                state.addView(chip);
                Ui.margins(chip, 12, 0, 0, 0);
                // On a narrow screen the buttons leave the name little room and the tag was cut short under them
                // ("EXPERIMENTAL BUIL", 2026-12-08): when it does not fit beside the status it goes on a line of its own.
                names.post(() -> {
                    chip.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
                    if (chip.getParent() == state && chip.getWidth() < chip.getMeasuredWidth()) {
                        state.removeView(chip);
                        Ui.margins(chip, 0, 0, 0, 0);
                        Kit.add(names, chip, -2, -2, 4);
                    }
                });
            }
        }

        /** The rail is up already: only what belongs to the game changes. False when it has to be built. */
        private boolean railUpdate(Games.Game g, Games.Status st, boolean animate) {
            boolean tall = a.getResources().getConfiguration().screenHeightDp >= 470;
            if (rTitle == null || rTitle.getParent() == null || rTall != tall || hero.getChildCount() == 0) return false;
            // A progress bar (an install running) changes the rail's shape: build it again then.
            if ((st.state == Games.State.IMPORTING && st.progress >= 0) || rNames.findViewWithTag("rail:bar") != null) return false;
            if (g != rGame && hero.getChildAt(0) instanceof Tagline) {
                View old = hero.getChildAt(0);
                ViewGroup.LayoutParams lp = old.getLayoutParams();
                hero.removeViewAt(0);
                Tagline line = new Tagline(a.ui, g.tagline, tall ? 19 : 14);   // comes in as it appears: forged with the name on a change
                hero.addView(animate ? line.forged() : line, 0, lp);
            }
            RailSwap.title(rTitle, g.title.replace(":", ""), animate);
            String key = RailSwap.key(st);
            if (!key.equals(rStateKey)) { rStateKey = key; RailSwap.group(rState, () -> railState(rState, rNames, st), animate); }
            RailSwap.text(rA, st.action(), animate);
            RailSwap.text(rX, secondaryLabel(st), animate);
            rGame = g; rNowG = g; rNowSt = st;
            return true;
        }

        /**
         * The name beside the buttons, small enough that a number never drops onto a line of its own (the Odin 3 wrote
         * "Gears of War" and a lone "2" under it, 2026-12-26). One size for all four games, so it does not change with
         * the selection; Judgment still takes its two lines.
         */
        private static void oneLine(LinearLayout names, TextView title) {
            final float full = title.getTextSize();
            names.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                int room = r - l - v.getPaddingLeft() - v.getPaddingRight();
                if (room <= 0 || r - l == or - ol) return;
                android.graphics.Paint p = new android.graphics.Paint(title.getPaint());
                p.setTextSize(full);
                float need = Math.max(Ui.measureDisplay("Gears of War 2", p), Ui.measureDisplay("Gears of War 3", p)) * 1.04f;
                float size = need <= room ? full : Math.max(full * 0.7f, full * room / need);
                if (Math.abs(size - title.getTextSize()) > 0.5f) title.post(() -> title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size));
            });
        }

        private void railHero(final Games.Game g, final Games.Status st, boolean animate) {
            // A short screen (a phone on its side, a 1080p handheld) gets the tagline too, smaller, so the picture keeps
            // its room (owner, 2026-12-21: "add the cool taglines to single screen devices, even if small").
            boolean tall = a.getResources().getConfiguration().screenHeightDp >= 470;
            {
                View line = new Tagline(a.ui, g.tagline, tall ? 19 : 14);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
                tp.leftMargin = -Ui.dp(tall ? 8 : 6); tp.bottomMargin = Ui.dp(tall ? 2 : 8);   // the stamp leans: room under it so it clears the name
                hero.addView(line, tp);
            }
            LinearLayout id = new LinearLayout(a.ui);
            id.setGravity(Gravity.CENTER_VERTICAL);
            id.setClipChildren(false);
            if (tall) id.setMinimumHeight(Ui.dp(Ui.locust ? 108 : 122));   // the two-line name's height for every game: nothing jumps
            id.addView(new Kit.Seal(a.ui, Art.TALONS, Ui.BLOOD), new LinearLayout.LayoutParams(Ui.dp(tall ? 46 : 38), Ui.dp(tall ? 46 : 38)));
            LinearLayout names = Kit.column(a.ui);
            names.setPadding(Ui.dp(13), 0, Ui.dp(12), 0);
            TextView crumb = Ui.eyebrow(a.ui, "Emergence Native", Ui.MUTED);
            crumb.setTextSize(Ui.locust ? 8.5f : 11);
            names.addView(crumb);
            TextView title = Ui.display(a.ui, g.title.replace(":", ""), tall ? (Ui.locust ? 25 : 30) : (Ui.locust ? 20 : 25), Ui.TEXT);
            title.setShadowLayer(Ui.dp(8), 0, Ui.dp(2), 0xE6000000);
            title.setPadding(0, Ui.dp(3), 0, 0);
            names.addView(title);
            oneLine(names, title);
            LinearLayout state = new LinearLayout(a.ui);
            state.setGravity(Gravity.CENTER_VERTICAL);
            railState(state, names, st);
            Kit.add(names, state, -2, -2, 5);
            if (st.state == Games.State.IMPORTING && st.progress >= 0) { View bar = new Bar(a.ui, st.progress).live(); bar.setTag("rail:bar"); Kit.add(names, bar, Ui.dp(260), Ui.dp(6), 8); }
            id.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            // The buttons carry their controller key and work under a finger as well. They act on the game shown now
            // (the rail is updated in place when the game changes, so they must not hold on to the first one).
            rNowG = g; rNowSt = st;
            primary = a.railTab("A", st.action(), true);
            primary.setTag("tour:primary");
            primary.setClickable(true); primary.setFocusable(false);
            primary.setOnClickListener(v -> act(rNowG, rNowSt));
            id.addView(primary);
            View x = a.railTab("X", secondaryLabel(st), false);
            x.setClickable(true); x.setFocusable(false);
            x.setOnClickListener(v -> secondary(a, rNowG, rNowSt));
            id.addView(x);
            Ui.margins(x, 12, 0, 0, 0);
            hero.addView(id);
            rTitle = title; rState = state; rNames = names; rTall = tall; rStateKey = RailSwap.key(st); rGame = g;
            rA = (TextView) ((LinearLayout) primary).getChildAt(1); rX = (TextView) ((LinearLayout) x).getChildAt(1);
            RailSwap.given(rTitle, g.title.replace(":", "")); RailSwap.given(rA, st.action()); RailSwap.given(rX, secondaryLabel(st));
            if (keys != null) {
                keys.removeAllViews();
                keys.addView(Kit.hint(a.ui, "B", T.t("Back")));
                keys.addView(Kit.hint(a.ui, "LB", ""));
                keys.addView(Kit.hint(a.ui, "RB", T.t("Sections")));
            }
            if (animate && !Ui.still()) {
                title.setAlpha(0f); title.setTranslationX(-Ui.dp(26));
                title.animate().alpha(1f).translationX(0).setDuration(220).setInterpolator(Ui.OUT).start();
                state.setAlpha(0f); state.setTranslationX(-Ui.dp(14));
                state.animate().alpha(1f).translationX(0).setStartDelay(40).setDuration(200).setInterpolator(Ui.OUT).start();
                primary.setScaleX(1.06f); primary.setScaleY(1.06f); primary.setAlpha(0.4f);
                primary.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(20).setDuration(200).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
                x.setAlpha(0.4f);
                x.animate().alpha(1f).setStartDelay(70).setDuration(160).start();
            }
        }

        /** Dual-screen: the game itself is shown on the upper screen; down here are only its actions. */
        private void deckActions(Games.Game g, Games.Status st, boolean animate) {
            // The selected card wears its own action and a details corner (for touch); the stage shows the prompts.
            for (int i = 0; i < cards.length; i++) {
                if (cards[i] == null) continue;
                boolean on = Games.ALL[i] == g;
                View act = cards[i].findViewWithTag("card:act"), more = cards[i].findViewWithTag("card:more");
                if (act != null) fade(act, on);
                if (more != null) fade(more, on);
            }
            a.stage(g, st, animate);
        }

        private void fade(View v, boolean on) {
            v.animate().cancel();
            if (Ui.still()) { v.setVisibility(on ? View.VISIBLE : View.INVISIBLE); v.setAlpha(1f); v.setTranslationY(0); return; }
            if (on) {
                if (v.getVisibility() != View.VISIBLE) { v.setAlpha(0f); v.setTranslationY(Ui.dp(6)); v.setVisibility(View.VISIBLE); }
                v.animate().alpha(1f).translationY(0).setDuration(170).setInterpolator(Ui.OUT).start();
            } else if (v.getVisibility() == View.VISIBLE) {
                v.animate().alpha(0f).setDuration(90).withEndAction(() -> v.setVisibility(View.INVISIBLE)).start();
            }
        }

        /** What pressing this card does, worn by the selected card on a handheld's lower screen: A and the action. */
        private View actionTag(Games.Game g, Games.Status st) {
            LinearLayout l = new LinearLayout(a.ui);
            l.setGravity(Gravity.CENTER_VERTICAL);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xCC0E0A0A); bg.setCornerRadius(Ui.dp(19)); bg.setStroke(Ui.dp(1), 0x33F3E9D8);
            l.setBackground(bg);
            l.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(14), Ui.dp(3));
            int h = Ui.dp(30);
            l.addView(new PadButton(a.ui, "A"), new LinearLayout.LayoutParams(h, h));
            TextView t = Ui.display(a.ui, st.action(), Ui.locust ? 11 : 13, Ui.TEXT);
            t.setLetterSpacing(0.08f);
            t.setPadding(Ui.dp(8), 0, 0, 0);
            l.addView(t);
            l.setTag("card:act");
            l.setVisibility(View.INVISIBLE);
            return l;
        }

        /** The details corner of the selected card: for fingers; X does the same with a controller. */
        private View moreCorner(final Games.Game g) {
            android.widget.FrameLayout f = new android.widget.FrameLayout(a.ui);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bg.setColor(0xCC0E0A0A); bg.setStroke(Ui.dp(1), 0x40F3E9D8);
            f.setBackground(bg);
            f.addView(new Dots(a.ui), new android.widget.FrameLayout.LayoutParams(-1, -1));
            f.setContentDescription(T.t("Details"));
            f.setClickable(true);
            f.setFocusable(false);
            f.setOnClickListener(v -> a.go(new GameOptions(a, g)));
            f.setTag("card:more");
            f.setVisibility(View.INVISIBLE);
            return f;
        }

        @Override void entered(boolean first) {
            ViewGroup col = (ViewGroup) ((ViewGroup) view()).getChildAt(0);
            if (first) {
                // Cold start: the ground splits first, then the interface comes up out of the dark.
                for (int i = 0; i < col.getChildCount(); i++) Ui.rise(col.getChildAt(i), 620 + 90L * i);
                if (!a.dual) Ui.stagger(hero, 760);
            }
        }
    }

    /** Three dots, drawn: the "more about this" mark. */
    static final class Dots extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Dots(Context c) { super(c); p.setColor(Ui.TEXT); }
        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Ui.dpf(2.2f), gap = Ui.dpf(7);
            for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * gap, cy, r, p);
        }
    }

    /**
     * The player's name as a button: their name once set, an invitation in the accent colour until then. A finger
     * presses it; on a controller Select does (Library.key), so the cursor goes from the sections straight to the
     * games and the button carries its key (owner, 2026-12-26).
     */
    static View player(final MainActivity a) {
        String name = Prefs.cleanName(Prefs.get(a).getString(Prefs.PLAYER_NAME, ""));
        boolean set = !name.isEmpty();
        LinearLayout pill = new LinearLayout(a.ui);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        // On one wide screen the game's picture lies behind it: once there is a name, it steps back (owner, 2026-12-26).
        boolean over = set && a.wide && !a.dual;
        pill.setBackground(new Plate(Plate.SECONDARY).cut(6).glass(over ? 0.28f : 1f));
        pill.setPadding(Ui.dp(12), 0, Ui.dp(14), 0);
        pill.addView(new Kit.Glyph(a.ui, Art.PERSON, set ? Ui.TEXT : Ui.ACCENT_TEXT), new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
        TextView t = set ? Ui.display(a.ui, name, Ui.locust ? 14 : 16, Ui.TEXT) : Ui.medium(a.ui, T.t("Set your name"), 15, Ui.ACCENT_TEXT);
        t.setPadding(Ui.dp(9), 0, 0, 0);
        t.setSingleLine(true);
        if (over) t.setShadowLayer(Ui.dpf(4), 0, Ui.dpf(1), 0xCC000000);   // readable on a bright picture
        pill.addView(t);
        if (Ui.pad()) {
            int h = Ui.dp(21);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(h * 2.5f), h);
            lp.leftMargin = Ui.dp(12);
            PadButton key = new PadButton(a.ui, "SELECT");
            if (over) key.setAlpha(0.6f);
            pill.addView(key, lp);
        }
        pill.setContentDescription(set ? T.t("Player name, ") + name + T.t(". Press to change") : T.t("Set your player name"));
        Kit.pressable(pill);
        pill.setFocusable(false);
        pill.setOnClickListener(v -> a.askName());
        pill.setTag("tour:name");
        pill.setLayoutParams(new LinearLayout.LayoutParams(-2, Ui.dp(40)));
        return pill;
    }

    /** What the device check found, as a plate: its verdict in colour and the reason under it. */
    static View deviceNote(MainActivity a, Device.Info dev) {
        int tone = dev.verdict == Device.Verdict.TESTED || dev.verdict == Device.Verdict.PLAYED ? Ui.OK : dev.verdict == Device.Verdict.UNSUPPORTED ? Ui.ERR : Ui.WARN;
        LinearLayout box = Kit.column(a.ui);
        box.setBackground(new Plate(Plate.ROW).accent(tone));
        box.setSelected(dev.verdict == Device.Verdict.UNSUPPORTED);
        box.setPadding(Ui.dp(18), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        box.addView(Ui.medium(a.ui, Device.title(dev), 16, tone));
        TextView why = Ui.text(a.ui, Device.about(dev), 13.5f, Ui.SECOND);
        why.setPadding(0, Ui.dp(4), 0, 0);
        box.addView(why);
        return box;
    }

    /** A game known to stop on this device's graphics chip, said on that game's setup page under the device check. */
    static View faultNote(MainActivity a, Device.Info dev, Games.Game g) {
        LinearLayout box = Kit.column(a.ui);
        box.setBackground(new Plate(Plate.ROW).accent(Ui.WARN));
        box.setPadding(Ui.dp(18), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        box.addView(Ui.medium(a.ui, Device.faultTitle(), 16, Ui.WARN));
        TextView why = Ui.text(a.ui, Device.faultAbout(dev, g), 13.5f, Ui.SECOND);
        why.setPadding(0, Ui.dp(4), 0, 0);
        box.addView(why);
        return box;
    }

    /** The last start was refused by the engine (Refusal): say why, and lead to the driver choice. */
    static void showRefusal(MainActivity a, Refusal.Found f) {
        Refusal.told(a, f);
        // The game's process can stay behind after a refusal and would end the next start at once. Only one with
        // nothing on screen is ended: a game that is being played is never touched from here.
        MainActivity.endHostedIdle(a);
        Journal.note("start refused", f.game.id + (f.driver ? ", driver" : ", chip") + (f.missing.isEmpty() ? "" : ": " + f.missing));
        LinearLayout p = panel(a, f.game.title.replace(":", ""), Refusal.title(f), Refusal.about(a, f));
        LinearLayout row = Kit.column(a.ui);
        row.setClipChildren(false);
        View first = Kit.button(a.ui, T.t("Graphics driver"), Plate.PRIMARY, v -> { a.closeDialog(); a.open("driver"); });
        Kit.add(row, first, -1, -2, 0);
        Kit.add(row, Kit.button(a.ui, T.t("Back"), Plate.SECONDARY, v -> a.closeDialog()), -1, -2, 8);
        Kit.add(p, row, -1, -2, 18);
        a.dialog(p, first);
    }
    /** The player chose "Play anyway" on a chip the games cannot run on: not asked again until the launcher restarts. */
    private static boolean chipWarned;

    static void play(final MainActivity a, final Games.Game g, boolean running, Runnable start) {
        // A graphics chip the games cannot run on (a player on a Mali chip tried three starts and only saw the
        // game stop, 2026-12): say why before the start, in the words the device check already uses.
        final Device.Info dev = Device.info(a);
        if (!running && !chipWarned && dev.verdict == Device.Verdict.UNSUPPORTED) {
            LinearLayout p = panel(a, g.title.replace(":", ""), Device.title(dev), Device.about(dev));
            LinearLayout row = Kit.column(a.ui);
            row.setClipChildren(false);
            View back = Kit.button(a.ui, T.t("Back"), Plate.PRIMARY, v -> a.closeDialog());
            Kit.add(row, back, -1, -2, 0);
            Kit.add(row, Kit.button(a.ui, T.t("Play anyway"), Plate.SECONDARY, v -> { chipWarned = true; a.closeDialog(); play(a, g, false, start); }), -1, -2, 8);
            Kit.add(p, row, -1, -2, 18);
            a.dialog(p, back);
            return;
        }
        // Speed applies to the whole device. A known fault still gets its own warning per game.
        String speedSeen = a.games.demo == null ? "weakChipSeen" : "demoWeakChipSeen";
        boolean weak = dev.verdict == Device.Verdict.WEAK && !Prefs.get(a).getBoolean(speedSeen, false);
        String seen = weak ? speedSeen : "chipFault." + g.id;
        if (!running && (weak || (Device.knownFault(dev, g) && !Prefs.get(a).getBoolean(seen, false)))) {
            LinearLayout p = panel(a, g.title.replace(":", ""), weak ? Device.title(dev) : Device.faultTitle(),
                    weak ? Device.about(dev) : Device.faultAbout(dev, g));
            LinearLayout row = Kit.column(a.ui);
            row.setClipChildren(false);
            View go = Kit.button(a.ui, T.t("Play anyway"), Plate.PRIMARY, v -> {
                Prefs.get(a).edit().putBoolean(seen, true).apply();
                a.closeDialog(); play(a, g, false, start);
            });
            Kit.add(row, go, -1, -2, 0);
            if (!weak) Kit.add(row, Kit.button(a.ui, T.t("Graphics driver"), Plate.SECONDARY, v -> { a.closeDialog(); a.open("driver"); }), -1, -2, 8);
            Kit.add(row, Kit.button(a.ui, T.t("Back"), Plate.SECONDARY, v -> a.closeDialog()), -1, -2, 8);
            Kit.add(p, row, -1, -2, 18);
            a.dialog(p, go);
            return;
        }
        if (running || Ui.pad() || org.emergencenative.host.TouchConfig.load(a).available(a)) { start.run(); return; }
        LinearLayout p = panel(a, g.title.replace(":", ""), T.t("No controller found"),
                T.t("Connect a controller, or turn on touch controls in Settings > In game."));
        LinearLayout row = Kit.column(a.ui);
        row.setClipChildren(false);
        View back = Kit.button(a.ui, T.t("Back"), Plate.PRIMARY, v -> a.closeDialog());
        Kit.add(row, back, -1, -2, 0);
        Kit.add(row, Kit.button(a.ui, T.t("Play anyway"), Plate.SECONDARY, v -> { a.closeDialog(); start.run(); }), -1, -2, 8);
        Kit.add(p, row, -1, -2, 18);
        a.dialog(p, back);
    }

    static void primaryAction(MainActivity a, Games.Game g, Games.Status st) {
        // Its code is arriving by itself: a press shows how far along it is.
        if (st.fetching) { a.go(new UpdatesScreen(a)); return; }
        if (st.noCode) { noCode(a, g, st.offline); return; }
        switch (st.state) {
            case CHECKING: break;
            case READY: case UNKNOWN: case RUNNING: a.launch(g); break;
            case DISABLED:
                try {
                    a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + g.pkg())));
                } catch (RuntimeException ignored) {}
                break;
            case COMING: coming(a, g); break;
            case IMPORTING:
                if (Install.running(g) != null) a.go(new InstallScreen(a, g));
                else if (st.preparing) preparing(a, g);
                else a.go(new Setup(a, g));
                break;
            default:
                if (st.needsUpdate) TitleUpdateFlow.addLater(a, g); else a.go(new Setup(a, g));
        }
    }

    /**
     * "View progress" on a game that is being got ready (unpacked from an archive, its title update checked): what
     * that is doing and how far it is, and that the install follows by itself. Before 0.7.3 this press opened Set up,
     * which asked for the files again and then answered "Another install is running".
     */
    static void preparing(MainActivity a, Games.Game g) {
        String stage = AutoSetup.prepStage;
        long d = AutoSetup.prepDone, t = AutoSetup.prepTotal;
        if (AutoSetup.preparing != g) {   // it has moved on since the card was drawn: the install is under way, or it stopped
            if (Install.running(g) != null) a.go(new InstallScreen(a, g)); else a.refreshSoon();
            return;
        }
        info(a, g.title.replace(":", ""), (stage != null ? stage : T.t("Starting"))
                + (t > 0 ? "  ·  " + Games.size(d) + T.t(" of ") + Games.size(t) : "") + "\n\n"
                + T.t("Emergence Native is getting your copy ready. The install starts by itself when that is done. Keep the app open."));
    }

    /**
     * The game's code is not on the device and cannot be fetched now. Offline: say what is needed and open Android's
     * internet panel; the download starts by itself when the connection returns (Net.watch). Online but no answer:
     * try again now.
     */
    static void noCode(final MainActivity a, final Games.Game g, boolean offline) {
        String name = g.title.replace(":", "");
        LinearLayout panel = panel(a, name, offline ? T.t("No internet connection") : T.t("Download server not reachable"),
                offline ? T.t("Each game's code is downloaded once, the first time (about 30 MB each). Connect to Wi-Fi or mobile data and keep the connection for a few minutes; the download starts by itself. Everything else works offline, and once a game is downloaded it plays without a connection.")
                        : T.t("Your device is online, but the download server did not answer. It may be busy or briefly away. Try again in a moment; nothing is lost."));
        View first;
        if (offline) {
            first = Kit.button(a.ui, T.t("Internet settings"), Plate.PRIMARY, v -> { a.closeDialog(); Net.openSettings(a); });
            Kit.add(panel, first, -1, Ui.dp(58), 18);
            Kit.add(panel, Kit.button(a.ui, T.t("Try again"), Plate.SECONDARY, v -> { a.closeDialog(); retryCode(a); }), -1, Ui.dp(54), 10);
        } else {
            first = Kit.button(a.ui, T.t("Try again"), Plate.PRIMARY, v -> { a.closeDialog(); retryCode(a); });
            Kit.add(panel, first, -1, Ui.dp(58), 18);
        }
        Kit.add(panel, Kit.button(a.ui, T.t("Not now"), Plate.SECONDARY, v -> a.closeDialog()), -1, Ui.dp(54), 10);
        a.dialog(panel, first);
    }

    private static void retryCode(final MainActivity a) {
        if (!Net.online(a)) { UiFeedback.error(a); Toast.makeText(a, T.t("Still offline. It downloads by itself once you're connected."), Toast.LENGTH_LONG).show(); return; }
        Toast.makeText(a, T.t("Looking for the game code..."), Toast.LENGTH_SHORT).show();
        Packs.check(a, true, () -> {
            if (a.isFinishing()) return;
            a.updateBadgeNow();
            AutoPacks.kick(a);
            a.refreshSoon();
            if (Packs.index == null) Toast.makeText(a, T.t("The download server did not answer. Try again in a moment."), Toast.LENGTH_LONG).show();
        });
    }

    /** A title that is not in this version yet: say so plainly, and that nothing else has to be installed. */
    static void coming(MainActivity a, Games.Game g) {
        if (a.games.status(g).download >= 0) { a.go(new UpdatesScreen(a)); return; }
        info(a, T.t("Not in this version yet"), g.title.replace(":", "") + T.t(" is still being built. ") + Games.SOON
                + T.t(" When it is here you only point it at your own copy of the game."));
    }

    // ------------------------------------------------------------------ Game options

    static final class GameOptions extends Screen {
        final Games.Game g;
        /** A frame rate was just picked here: the page drawn in its place keeps the cursor on that row. */
        private boolean onRate;
        GameOptions(MainActivity a, Games.Game g) { super(a); this.g = g; a.selected = g; }
        @Override Screen fresh() { GameOptions n = new GameOptions(a, g); n.onRate = onRate; return n; }
        @Override void scene(BreachView b) {
            // The page is rows now: the emergence glows low on the right, under them, instead of breaking through on the left.
            if (a.wide) b.scene(0.9f, 1.12f, 110, 0.55f, 0f, g.kind, g.tint);
            else b.scene(0.5f, 1.1f, 80, 0.5f, 0f, g.kind, g.tint);
        }

        /**
         * One page per game, grouped by what the player came to do: its settings, its files, its progress, its
         * version and help. A compact identity band on top (title, tagline, state, Play now) replaces the large
         * artwork the old page reserved; nothing here leads to a "coming later" note.
         */
        @Override View build() {
            final Games.Status st = a.games.status(g);
            final boolean has = st.state != Games.State.COMING && st.state != Games.State.CHECKING;
            ScrollView[] s = new ScrollView[1];
            LinearLayout col = page(s);
            col.addView(header(g.title.replace(":", ""), T.t("Details")));

            // --- Identity band: the game, its line, its state, and its one big action. ---
            LinearLayout band = new LinearLayout(a.ui);
            band.setOrientation(LinearLayout.HORIZONTAL);
            band.setGravity(Gravity.CENTER_VERTICAL);
            band.setBackground(new Plate(Plate.PANEL).accent(g.tint));
            band.setPadding(Ui.dp(22), Ui.dp(18), Ui.dp(22), Ui.dp(18));
            band.setClipChildren(false); band.setClipToPadding(false);
            LinearLayout id = Kit.column(a.ui);
            id.setClipChildren(false);
            TextView title = Ui.display(a.ui, g.title.replace(":", ""), Ui.locust ? 24 : 30, Ui.TEXT);
            title.setShadowLayer(Ui.dp(12), 0, Ui.dp(2), 0xE6000000);
            // On two screens the upper one already shows the title and its line, large: down here only the state.
            if (!a.dual) {
                id.addView(title);
                Kit.add(id, new Tagline(a.ui, g.tagline, 15), -2, -2, 4);
            }
            LinearLayout state = new LinearLayout(a.ui);
            state.setGravity(Gravity.CENTER_VERTICAL);
            state.addView(Kit.status(a.ui, st.label(), st.color(), st.busy()));
            // The version is on its own row below; on the narrow lower screen it would crowd the state line.
            // Only with room for both tags: beside the rail on a narrower screen the second tag was cut off.
            if (st.version != null && !a.dual && a.columns) { View v = Kit.chip(a.ui, st.version, Ui.MUTED); state.addView(v); Ui.margins(v, 14, 0, 0, 0); }
            // The maturity tag shares the state line only with room to spare: beside Play now on the lower screen it
            // was cut to "EXPERIMENTAL BUIL" (2026-12-08), so there it gets a line of its own.
            boolean tagBelow = a.dual || !a.columns;
            View tag = st.badge() == null ? null : Kit.chip(a.ui, st.badge(), Ui.WARN);
            if (tag != null && !tagBelow) { state.addView(tag); Ui.margins(tag, 8, 0, 0, 0); }
            Kit.add(id, state, -2, -2, a.dual ? 0 : 10);
            if (tag != null && tagBelow) Kit.add(id, tag, -2, -2, 8);
            if (st.problem != null) Kit.add(id, Ui.text(a.ui, st.problem, 14, Ui.ERR), -2, -2, 6);
            band.addView(id, new LinearLayout.LayoutParams(0, -2, 1));
            View primary = Kit.button(a.ui, st.action(), Plate.PRIMARY, v -> primaryAction(a, g, st));
            band.addView(primary, new LinearLayout.LayoutParams(-2, Ui.dp(58)));
            Ui.margins(primary, 16, 0, 0, 0);
            Kit.add(col, band, -1, -2, 6);

            // --- The groups. Two columns where there is room, one on the lower screen. ---
            LinearLayout one = Kit.column(a.ui), two = Kit.column(a.ui);
            one.setClipChildren(false); two.setClipChildren(false);

            group(one, T.t("Game settings"), true);
            // Today the games keep their options in their own menus; say so once, plainly, instead of rows that lead nowhere.
            LinearLayout note = Kit.column(a.ui);
            note.setBackground(new Plate(Plate.ROW).accent(Ui.WARN));
            note.setSelected(true);
            note.setPadding(Ui.dp(20), Ui.dp(14), Ui.dp(18), Ui.dp(14));
            note.addView(Ui.medium(a.ui, T.t("Gameplay options are in the game"), 16, Ui.TEXT));
            TextView nt = Ui.text(a.ui, T.t("Use the game's own Options menu for controls and graphics in this build. They will appear here once the game shares them."), 13.5f, Ui.SECOND);
            nt.setPadding(0, Ui.dp(4), 0, 0);
            note.addView(nt);
            // The note goes under the settings that are here: on a short screen (an Odin 3) it filled the first view and
            // pushed the frame rate out of sight.
            // 40 and 60 fps, per game, where the cap has been measured (FrameRate). On the game's own page (owner,
            // 2026-12-24: under Settings > Picture it was "really out of the way"). The console's 30 stays the default;
            // 60 is offered as demanding and experimental, 40 as the one to pick.
            View rate = null;
            if (has && org.emergencenative.host.FrameRate.requested(g.id, "40") == 40) {
                final String[] rates = {"30", "40", "60"};
                rate = Kit.choice(a.ui, T.t("Frame rate"),
                        T.t("40 is the recommended step up: smoother, more battery, and it needs a 120 Hz screen. 60 is experimental and demanding: only the strongest chips hold it, and the device runs hot. Go back to 30 if anything moves at the wrong speed. Used from the next start")
                                + "\n" + T.t("60 is not steady everywhere: heavy cutscenes and some areas can drop to about 40.") + (g.id.equals("gow1") ? " " + T.t("Not tested in network play above 30.") : "") + (FrameRates.screenHeld(a) ? "\n" + T.t("Your screen is set to 60 Hz in the device's settings. Switch it to 120 Hz there, or 40 will look uneven.") : ""),
                        rates, FrameRates.chosen(a, g.id) == 60 ? 2 : FrameRates.chosen(a, g.id) == 40 ? 1 : 0,
                        i -> { Prefs.get(a).edit().putString(FrameRates.key(g.id), rates[i]).apply(); onRate = true; a.refresh(); });
                Kit.add(one, rate, -1, -2, 8);
            }
            // Bot teammates in Horde: on the game's own page, where a player looks first (owner, 2026-12-23:
            // "make it really easy to find"). Also in Settings > In game.
            if (has && org.emergencenative.host.GameHostActivity.HORDE_BOTS.containsKey(g.id))
                Kit.add(one, Kit.toggle(a.ui, T.t("Horde bot teammates"),
                        T.t("Fills your Horde squad to five with the game's own bots, on your team. They fight, and the wave goes on while any of them lives. Used from the next start"),
                        Prefs.HORDE_BOTS + g.id, false, null), -1, -2, 8);
            Kit.add(one, note, -1, -2, 8);

            group(one, T.t("Your files"), false);
            View saves = Kit.row(a.ui, Art.SAVE, T.t("Saves and backups"), T.t("Bring saves in, take them out, see backup status"), null,
                    v -> a.go(new SavesScreen(a)));
            Kit.add(one, saves, -1, -2, 8);
            Kit.add(one, Kit.row(a.ui, Art.FOLDER, T.t("Game files and storage"),
                    has && st.gameBytes >= 0 ? Games.size(st.gameBytes) + T.t(" game files · saves ") + Games.size(Math.max(0, st.saveBytes)) : T.t("Game files, title update and cache"), null,
                    v -> { if (has) a.go(new Setup(a, g)); else coming(a, g); }), -1, -2, 6);
            final long shaders = shaderBytes(a, g);
            if (has && shaders > 0)
                Kit.add(one, Kit.row(a.ui, Art.REFRESH, T.t("Shader cache"), T.t("Prepared for this device. Clearing it makes the next start longer"),
                        Games.size(shaders), v -> clearShadersDialog(a, g)), -1, -2, 6);

            group(two, T.t("Progress and content"), true);
            final Achievements.Set won = has ? AchievementsScreen.of(a, g) : null;
            boolean real = won != null && !won.placeholder;
            Kit.add(two, Kit.row(a.ui, Art.TROPHY, T.t("Achievements"), real ? won.score + T.t(" of ") + won.scoreTotal + " G" : Achievements.missing(a, g),
                    real ? won.unlocked + " / " + won.items.size() : null, v -> { if (has) a.go(new AchievementsScreen(a, g)); else coming(a, g); }), -1, -2, 8);
            final java.util.List<Addons.Addon> extra = has ? Addons.list(g) : new java.util.ArrayList<Addons.Addon>();
            if (!extra.isEmpty()) {
                int got = Addons.installedCount(a, g);
                Kit.add(two, Kit.row(a.ui, Art.PLUS, T.t("Extra content"), extra.get(0).title + (extra.size() > 1 ? T.t(" and more") : "") + T.t(". Optional"),
                        got == 0 ? null : got + T.t(" of ") + extra.size(), v -> a.go(new AddonsScreen(a, g))), -1, -2, 6);
            }

            group(two, T.t("Version and help"), false);
            Install.TitleUpdate tu = Install.titleUpdate(g);
            Kit.add(two, Kit.row(a.ui, Art.REFRESH, T.t("Version and updates"),
                    (st.version != null ? st.version : T.t("This build")) + (tu != null ? " · " + tu.name : ""), null, v -> a.go(new UpdatesScreen(a))), -1, -2, 8);
            Kit.add(two, Kit.row(a.ui, Art.HELP, T.t("Help for this game"), T.t("Setup, save safety and common problems"), null, v -> help(st, tu)), -1, -2, 6);
            if (has) Kit.add(two, Kit.row(a.ui, Art.PLUS, T.t("Add to home screen"), T.t("An icon that starts this game straight away"), null, v -> {
                if (!Shortcuts.pin(a, g)) info(a, T.t("Add to home screen"), T.t("This home screen does not take shortcuts from apps. Long-press the Emergence Native icon instead: the installed games are listed there, and most home screens let you drag one out."));
            }), -1, -2, 6);
            Kit.add(two, Kit.row(a.ui, Art.ALERT, T.t("Report a problem"), T.t("Something wrong in this game? Tell us, and the details we need go with it"), null, v -> PlayerReport.open(a, g.id)), -1, -2, 6);
            if (has && (st.state != Games.State.NEEDS_SETUP || st.needsUpdate))
                Kit.add(two, Kit.row(a.ui, Art.ALERT, T.t("Remove game"), T.t("Frees its space on this device. Your own game files are not touched"), null, v -> removeDialog(a, g)), -1, -2, 6);

            Kit.add(col, Kit.split(a.ui, a.columns, one, 1f, two, 1f, 28), -1, -2, 4);
            // The cursor starts on the first thing to manage: Play now is one press away on Start or the band.
            // After a frame rate was picked the page is drawn again: the cursor stays on the rate now in use.
            focus = onRate && rate != null && rate.getTag() instanceof View ? (View) rate.getTag() : saves;
            return s[0];
        }

        /** A group's heading, in the launcher's eyebrow style. */
        private void group(LinearLayout to, String name, boolean first) {
            Kit.add(to, Ui.eyebrow(a.ui, name, Ui.ACCENT_TEXT), -2, -2, first ? 20 : 22);
        }

        /** Help that is about this game: what it needs, where saves live, and what to do when it will not start. */
        private void help(Games.Status st, Install.TitleUpdate tu) {
            String name = g.title.replace(":", "");
            String body = T.t("Emergence Native runs your own copy of the game; no game files are included.")
                    + (tu != null ? " " + T.t("This version needs {0}. Set up checks the file before anything is changed.").replace("{0}", tu.name) : "")
                    + "\n\n" + T.t("Saves are kept per game and survive removing the game when you choose to keep them. Turn on a backup folder in Saves to copy every save by itself.")
                    + "\n\n" + T.t("If it does not start, check the device line on its Set up screen, and send the crash report when Emergence Native offers one.");
            info(a, name, body);
        }

        @Override boolean key(int code) {
            if (code == android.view.KeyEvent.KEYCODE_BUTTON_START) { primaryAction(a, g, a.games.status(g)); return true; }
            return false;
        }
    }

    // ------------------------------------------------------------------ Setup

    static final class Setup extends Screen {
        final Games.Game g;
        Setup(MainActivity a, Games.Game g) { super(a); this.g = g; }
        @Override Screen fresh() { return new Setup(a, g); }
        @Override void scene(BreachView b) {
            if (a.wide) b.scene(0.3f, 1.06f, 150, 0.6f, 0.6f, g.kind, g.tint);
            else b.scene(0.5f, 1.05f, 120, 0.5f, 0f, g.kind, g.tint);
        }

        @Override View build() {
            final Games.Status st = a.games.status(g);
            ScrollView[] s = new ScrollView[1];
            LinearLayout col = page(s);
            col.addView(header(null, T.t("Set up ") + g.title.replace(":", "")));

            LinearLayout left = Kit.column(a.ui);
            left.setPadding(0, Ui.dp(18), 0, 0);
            left.addView(Ui.eyebrow(a.ui, T.t("Your files   Your game"), Ui.WARN));
            Kit.add(left, Ui.display(a.ui, T.t("One step at a time"), Ui.locust ? 24 : 30, Ui.TEXT), -2, -2, 8);
            TextView body = Ui.text(a.ui, T.t("Emergence Native checks your files and makes its own copy. Your originals stay unchanged."), 16, Ui.SECOND);
            body.setMaxWidth(Ui.dp(360));
            Kit.add(left, body, -2, -2, 12);
            final Install.TitleUpdate tu = Install.titleUpdate(g);
            if (tu != null) Kit.add(left, Kit.row(a.ui, Art.ALERT, T.t("This version needs ") + tu.name,
                    T.t("What it is, and a check for your file"), null, v -> a.go(new UpdateGuide(a, g))), -1, -2, 18);
            Kit.add(left, Ui.text(a.ui, T.t("No game files are included with Emergence Native."), 14, Ui.MUTED), -2, -2, 16);

            int at; // index of the current step
            switch (st.state) {
                case NEEDS_SETUP: at = st.needsUpdate ? 1 : 0; break;
                case CHECKING: case UNKNOWN: case COMING: case DISABLED: at = 0; break;
                case IMPORTING: case ERROR: at = 1; break;
                default: at = 3;
            }
            String[][] steps = {
                    {T.t("Choose game files"), at > 0 ? T.t("Folder accepted") : T.t("Select your extracted game folder")},
                    {T.t("Add title update"), st.needsUpdate && tu != null ? T.t("Choose your ") + tu.name + T.t(" file")
                            : at == 0 && tu != null ? T.t("Then your ") + tu.name + T.t(" file")
                            : st.state == Games.State.ERROR ? st.problem : st.preparing ? st.label() : st.state == Games.State.IMPORTING
                            ? T.t("Copying and checking · ") + Math.round(Math.max(0, st.progress) * 100) + "%" : at > 1 ? T.t("Matches this build") : T.t("Waiting for files")},
                    {T.t("Ready to open"), at > 2 ? T.t("Everything is in place") : T.t("After validation")}};
            LinearLayout right = Kit.column(a.ui);
            right.setClipChildren(false);
            // Before anything is copied: can this device run the games at all.
            final Device.Info dev = Device.info(a);
            final boolean unfit = dev.verdict == Device.Verdict.UNSUPPORTED;
            Kit.add(right, deviceNote(a, dev), -1, -2, 0);
            if (Device.knownFault(dev, g)) Kit.add(right, faultNote(a, dev, g), -1, -2, 8);
            View now = null;
            for (int i = 0; i < steps.length; i++) {
                View step = step(i, steps[i][0], steps[i][1], i < at, i == at, i == at && st.state == Games.State.ERROR);
                if (i == at) now = step;
                Kit.add(right, step, -1, -2, i == 0 ? 10 : 8);
                if (i == 1 && st.state == Games.State.IMPORTING) Kit.add(right, new Bar(a.ui, st.progress).live(), -1, Ui.dp(6), 6);
            }
            boolean soon = st.state == Games.State.COMING;
            // The game's install code decides whether there is a folder to choose; without it (a development
            // build whose files were put in place by hand) the only thing to do is open the game.
            final boolean can = Install.worker(g) != null, busy = Install.running(g) != null, prep = st.preparing;
            String label = st.state == Games.State.CHECKING ? st.label() : soon ? T.t("Learn more") : busy || prep ? T.t("View progress") : st.needsUpdate && can ? T.t("Add title update") : at >= 3 || !can ? T.t("Play now")
                    : unfit ? T.t("Try anyway") : T.t("Set up");
            // On a device that cannot run the games the way in is still there, but it is not the red button.
            View go = Kit.button(a.ui, label, unfit && can && at < 3 && !soon && !busy && !prep ? Plate.SECONDARY : Plate.PRIMARY, v -> {
                if (st.state == Games.State.CHECKING) return;
                if (soon) coming(a, g);
                else if (busy) a.go(new InstallScreen(a, g));
                else if (prep) preparing(a, g);
                else if (can && st.needsUpdate) TitleUpdateFlow.addLater(a, g);
                else if (can && at < 3) TitleUpdateFlow.chooseDisc(a, g);
                else a.launch(g);
            });
            Kit.add(right, go, -1, -2, 14);
            focus = go;
            // The lit step looks like something to press, and on a short screen the button is below it, out of
            // sight: a touch on the step does what the button does.
            if (now != null) now.setOnClickListener(v -> go.performClick());
            Kit.add(col, Kit.split(a.ui, a.columns, left, 1.25f, right, 1f, 44), -1, -2, 12);
            return s[0];
        }

        private View step(int i, String title, String sub, boolean done, boolean current, boolean error) {
            LinearLayout r = new LinearLayout(a.ui);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setBackground(new Plate(Plate.ROW).accent(error ? Ui.ERR : Ui.ACCENT_TEXT));
            r.setSelected(current);
            r.setMinimumHeight(Ui.dp(64));
            r.setPadding(Ui.dp(18), Ui.dp(10), Ui.dp(16), Ui.dp(10));
            TextView n = Ui.display(a.ui, "0" + (i + 1), 15, current ? Ui.ACCENT_TEXT : Ui.MUTED);
            r.addView(n, new LinearLayout.LayoutParams(Ui.dp(40), -2));
            LinearLayout col = Kit.column(a.ui);
            col.addView(Ui.medium(a.ui, title, 16, done || current ? Ui.TEXT : Ui.SECOND));
            TextView s = Ui.text(a.ui, sub, 13.5f, error ? Ui.ERR : Ui.MUTED);
            s.setPadding(0, Ui.dp(3), 0, 0);
            col.addView(s);
            r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            if (done || error) r.addView(new Kit.Glyph(a.ui, done ? Art.CHECK : Art.ALERT, done ? Ui.OK : Ui.ERR), new LinearLayout.LayoutParams(Ui.dp(20), Ui.dp(20)));
            r.setAlpha(done || current ? 1f : 0.72f);
            return r;
        }
    }

    // ------------------------------------------------------------------ Storage

    static final class Storage extends Screen {
        Storage(MainActivity a) { super(a); }
        @Override boolean top() { return true; }
        @Override Screen fresh() { return new Storage(a); }
        @Override void scene(BreachView b) { b.scene(0.6f, 1.14f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

        @Override View build() { return StorageHub.home(this, a); }

        private View figure(String label, String value) {
            LinearLayout c = Kit.column(a.ui);
            c.setGravity(Gravity.END);
            c.setPadding(Ui.dp(8), 0, Ui.dp(18), 0);
            TextView v = Ui.medium(a.ui, value, 15, Ui.TEXT);
            v.setGravity(Gravity.END);
            c.addView(v);
            TextView l = Ui.text(a.ui, label, 12.5f, Ui.MUTED);
            l.setPadding(0, Ui.dp(2), 0, 0);
            c.addView(l);
            c.setMinimumWidth(Ui.dp(104));
            return c;
        }
    }

    // ------------------------------------------------------------------ Settings

    static final class Settings extends Screen {
        Settings(MainActivity a) { super(a); }
        @Override boolean top() { return true; }
        @Override Screen fresh() { return new Settings(a); }
        @Override void scene(BreachView b) { b.scene(0.97f, 1.1f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

        /** Menu music volume: a cog to turn. A drag on the cog, a tap on the row, or left and right on a controller. */
        private View volumeRow() {
            final LinearLayout r = Kit.row(a.ui, null, T.t("Music volume"), T.t("Drag the dial, or press left and right"), null, null);
            final TextView pct = Ui.medium(a.ui, "", 17, Ui.TEXT);   // the heading face has no percent sign
            pct.setMinWidth(Ui.dp(58)); pct.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            pct.setPadding(0, 0, Ui.dp(12), 0);
            final VolumeDial dial = new VolumeDial(a.ui, Prefs.musicVolume(a.ui), v -> {
                Prefs.get(a.ui).edit().putInt(Prefs.MUSIC_VOLUME, v).apply();
                pct.setText(v + "%");
                r.setContentDescription(T.t("Music volume") + ", " + v + "%");
                a.musicVolume();
            });
            pct.setText(dial.value() + "%");
            r.setContentDescription(T.t("Music volume") + ", " + dial.value() + "%");
            r.addView(pct);
            r.addView(dial, new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46)));
            Kit.pressable(r);
            // A press steps it up by ten and comes round to silence after full.
            r.setOnClickListener(v -> dial.set(dial.value() >= 100 ? 0 : dial.value() / 10 * 10 + 10));
            r.setOnKeyListener((v, code, e) -> {
                boolean left = code == android.view.KeyEvent.KEYCODE_DPAD_LEFT, right = code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT;
                if (!left && !right) return false;
                // Right always turns it up. Left turns it down until it is silent; from there it moves the cursor as usual.
                if (left && dial.value() == 0) return false;
                if (e.getAction() == android.view.KeyEvent.ACTION_DOWN) dial.set(dial.value() + (right ? 10 : -10));
                return true;
            });
            return r;
        }

        @Override View build() { return SettingsHub.home(this, a); }

        /** Menu music volume, for the Sound page (the dial itself lives with this section). */
        static View volume(MainActivity a) { return new Settings(a).volumeRow(); }

        private static String playIds() {
            StringBuilder b = new StringBuilder();
            for (Games.Game g : Games.ALL) b.append('\n').append(g.id).append(" · ").append(g.title);
            return b.toString();
        }
        private void section(LinearLayout to, String name, int top) { Kit.add(to, Ui.eyebrow(a.ui, name, Ui.ACCENT_TEXT), -2, -2, top); }
    }

    // ------------------------------------------------------------------ Dialogs

    static View volumeRow(MainActivity a) { return Settings.volume(a); }

    /** Saves Emergence Native's own artwork for other launchers to Pictures, and says where it went. */
    static void brandKit(final MainActivity a) {
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            final int n = BrandKit.save(app);
            a.runOnUiThread(() -> { if (!a.isFinishing()) info(a, T.t("Artwork for other launchers"),
                    n < 0 ? T.t("The pictures could not be saved. Shared storage may be unavailable right now.")
                            : T.t("hero.png (background), logo.png and icon.png are in Pictures > ") + BrandKit.FOLDER
                            + (n > 0 ? " (" + n + T.t(" saved just now).") : ".") + T.t(" Point your launcher at that folder, or pick them from the gallery. They are Emergence Native's own artwork, free to use.")); });
        }, "brand-kit").start();
    }

    static void otherLaunchers(MainActivity a) {
        info(a, T.t("Start a game from another launcher"), T.t("Home screen: open a game's page and choose Add to home screen, or long-press the Emergence Native icon and drag a game out.")
                + "\n\n" + T.t("Frontends: start org.emergencenative.frontend/.MainActivity with the text extra play set to the game:")
                + "\n" + Settings.playIds());
    }

    static LinearLayout panel(MainActivity a, String eyebrow, String title, String body) {
        LinearLayout p = Kit.column(a.ui);
        p.setBackground(new Plate(Plate.PANEL));
        p.setPadding(Ui.dp(24), Ui.dp(24), Ui.dp(24), Ui.dp(20));
        p.setClipChildren(false); p.setClipToPadding(false);
        if (eyebrow != null) p.addView(Ui.eyebrow(a.ui, eyebrow, Ui.ACCENT_TEXT));
        Kit.add(p, Ui.display(a.ui, title, Ui.locust ? 22 : 24, Ui.TEXT), -2, -2, eyebrow != null ? 6 : 0);
        if (body != null) Kit.add(p, Ui.text(a.ui, body, 15.5f, Ui.SECOND), -1, -2, 10);
        return p;
    }

    static void info(MainActivity a, String title, String body) {
        UiFeedback.error(a);
        LinearLayout p = panel(a, null, title, null);
        // The text scrolls inside the panel, so Close always stays on screen: a long one (the performance report,
        // help on the short lower screen) pushed Close out of sight, cursor and all (2026-12-08). When it does not
        // fit, the text takes the cursor too and the arrows scroll it; past its end the cursor goes on to Close.
        final ScrollView scroll = new ScrollView(a.ui) {
            @Override protected void onMeasure(int w, int h) {
                android.graphics.Rect seen = new android.graphics.Rect();
                getWindowVisibleDisplayFrame(seen);
                int cap = Math.max(Ui.dp(120), seen.height() - Ui.dp(210));
                if (View.MeasureSpec.getMode(h) != View.MeasureSpec.UNSPECIFIED) cap = Math.min(cap, View.MeasureSpec.getSize(h));
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(true);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(28));
        scroll.setFocusable(false);
        scroll.addView(Ui.text(a.ui, body, 15.5f, Ui.SECOND), new android.widget.FrameLayout.LayoutParams(-1, -2));
        Kit.add(p, clipped(a, scroll), -1, -2, 10);
        scroll.post(() -> { if (scroll.getChildCount() > 0 && scroll.getChildAt(0).getHeight() > scroll.getHeight()) scroll.setFocusable(true); });
        View ok = Kit.button(a.ui, T.t("Close"), Plate.SECONDARY, v -> a.closeDialog());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(20); lp.gravity = Gravity.END;
        p.addView(ok, lp);
        a.dialog(p, ok);
    }

    /** Settings preview: the same dialog with made-up details. Send and Skip do nothing here. */
    static void crashDialog(MainActivity a, Games.Game g) {
        crash(a, T.t("Sample report"), g.title, "Build " + a.version().replace("v", "") + " · Android API " + android.os.Build.VERSION.SDK_INT
                + "\n" + g.id + " · game · exit 139 · location +0x01a2b3c4"
                + "\nLast event: loading checkpoint · renderer turnip · engine tu6"
                + "\nDevice " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " · arm64-v8a"
                + "\ndisplay count 2 · total ram mib 11400 · available ram mib 5200"
                + "\nsoc " + Device.info(a).soc + " · gpu " + Device.info(a).gpu, null, null);
    }

    /** The summary that would be sent for the selected game's last finished session, read-only: nothing is sent from here. */
    static void perfPreview(MainActivity a) {
        final Games.Game g = a.selected;
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            String text;
            try {
                java.io.File logs = new java.io.File(new java.io.File(Games.base(app), g.id), "logs");
                java.io.File[] all = logs.listFiles((d, n) -> n.startsWith(g.id + "_") && n.endsWith(".log"));
                java.io.File pick = null;
                String running = SessionReports.running(app);
                if (all != null) {
                    java.util.Arrays.sort(all, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
                    for (java.io.File f : all) { if (g.id.equals(running) && pick == null && f == all[0]) continue; pick = f; break; }
                }
                org.json.JSONObject body = pick == null ? null : SessionReports.summarise(app, g.id, pick);
                // A long session carries thousands of shader names and pipeline records. Shown whole, the preview built
                // and laid out megabytes of text and the launcher ran out of memory (a Galaxy Z Fold4 after a
                // 44-minute session, 2026-12-13 and 14). The dialog shows the first entries of each and how many
                // there are; nothing about what would be sent changes.
                text = body == null ? T.t("No session of a minute or more to report yet.") : previewText(body);
                if (body != null) {
                    String s = body.toString();
                    android.util.Log.i("EmergenceNative", "perf report preview " + pick.getName() + " (" + s.length() + " chars): "
                            + s.substring(0, Math.min(2000, s.length())));
                }
            } catch (Exception | OutOfMemoryError e) { text = T.t("The report could not be made: ") + e.getMessage(); }
            final String shown = text;
            a.runOnUiThread(() -> { if (!a.isFinishing()) info(a, T.t("Performance report"), shown); });
        }, "perf-preview").start();
    }

    /** The report as the preview shows it: every field, with long lists and long text cut to their first entries. */
    static String previewText(org.json.JSONObject body) throws org.json.JSONException {
        org.json.JSONObject shown = new org.json.JSONObject(body.toString());
        trimForPreview(shown);
        String s = shown.toString(2);
        return s.length() > 60000 ? s.substring(0, 60000) + "\n…" : s;
    }

    private static void trimForPreview(Object o) throws org.json.JSONException {
        if (o instanceof org.json.JSONObject) {
            org.json.JSONObject j = (org.json.JSONObject) o;
            java.util.List<String> keys = new java.util.ArrayList<>();
            for (java.util.Iterator<String> it = j.keys(); it.hasNext(); ) keys.add(it.next());
            for (String k : keys) {
                Object v = j.get(k);
                if (v instanceof String && ((String) v).length() > 400)
                    j.put(k, ((String) v).substring(0, 400) + "… (" + ((String) v).length() + " characters in all)");
                else trimForPreview(v);
            }
        } else if (o instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) o;
            int n = a.length();
            if (n > 20) {
                while (a.length() > 20) a.remove(a.length() - 1);
                a.put("… " + n + " in all");
            }
            for (int i = 0; i < a.length(); i++) trimForPreview(a.get(i));
        }
    }

    /** A real report waiting on this device. Same consent model as FightNight3OGX: Send, Skip or Copy details. */
    static void offerCrash(MainActivity a) {
        final String[] p = a.reports.pending();
        if (p == null) return;
        String game = Reports.gameOf(p[1]);
        String name = game.equals("shell") ? "Emergence Native" : Games.byId(game).title;
        crash(a, T.t("Crash report"), name, Reports.preview(p[1]),
                () -> a.reports.send(p[0], () -> android.widget.Toast.makeText(a, T.t("Report sent. Thank you."), android.widget.Toast.LENGTH_SHORT).show()),
                () -> a.reports.skip(p[0]));
    }

    private static void crash(MainActivity a, String eyebrow, String name, String text, Runnable onSend, Runnable onSkip) {
        LinearLayout p = panel(a, eyebrow, T.t("Send crash report"),
                name + T.t(" closed unexpectedly. You can send these technical details to the Emergence Native project, with the game's recent logs, Android's record of the crash, and this device's sound, graphics and app settings. No saves, no game files, no account; your player name is taken out of the logs. Nothing is sent unless you choose Send."));
        TextView details = Ui.text(a.ui, text, 12.5f, Ui.SECOND);
        details.setTypeface(Ui.MONO);
        details.setLineSpacing(0, 1.3f);
        details.setBackgroundColor(0xFF0E0B0B);
        details.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        // The details can be long: they sit in their own scrolling box with a capped height, so the buttons below
        // always stay on the screen (on the Thor's short lower screen they used to be pushed off the bottom).
        // The text field scrolls itself (it clips its own lines, whatever the panel around it allows).
        int cap = Math.min(Ui.dp(170), Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.24f));
        details.setMaxHeight(cap);
        details.setVerticalScrollBarEnabled(true);
        details.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        details.setFocusable(true);
        Kit.add(p, details, -1, -2, 14);
        LinearLayout row = new LinearLayout(a.ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.END);
        View copy = Kit.button(a.ui, T.t("Copy details"), Plate.SECONDARY, v -> {
            android.content.ClipboardManager cm = a.getSystemService(android.content.ClipboardManager.class);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText(T.t("Emergence Native diagnostics"), details.getText()));
        });
        View skip = Kit.button(a.ui, T.t("Skip"), Plate.SECONDARY, v -> { if (onSkip != null) onSkip.run(); a.closeDialog(); });
        View send = Kit.button(a.ui, T.t("Send"), Plate.PRIMARY, v -> { if (onSend != null) onSend.run(); a.closeDialog(); });
        // All three on one line, Copy on the left: a separate line for it cost height the short lower screen does not
        // have. (Checked on the emulator at the Thor's lower-screen size.)
        // The three share the width. At their own widths they ran past the panel's left edge: on the Thor's lower screen
        // (2026-12-08), and in Russian on every screen (release check, 2026-12-28).
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1.6f));
        row.addView(skip, new LinearLayout.LayoutParams(0, -2, 0.75f));
        row.addView(send, new LinearLayout.LayoutParams(0, -2, 1f));
        Ui.margins(skip, 8, 0, 0, 0);
        Ui.margins(send, 8, 0, 0, 0);
        Kit.add(p, row, -1, -2, 8);
        a.dialog(p, send);
    }

    /** What X does for a game: "Close game" while it is running (minimized behind the launcher), else "Details". */
    static String secondaryLabel(Games.Status st) { return st.state == Games.State.RUNNING ? T.t("Close game") : T.t("Details"); }

    static void secondary(MainActivity a, Games.Game g, Games.Status st) {
        if (st.state == Games.State.RUNNING) closeGame(a, g); else a.go(new GameOptions(a, g));
    }

    /**
     * Closes a game that is still running behind the launcher, after asking (owner, 2026-12-03: "close game" with X
     * beside "return to game" with A). The same end as End session in the panel over the game.
     */
    static void closeGame(final MainActivity a, final Games.Game g) {
        LinearLayout p = panel(a, g.title.replace(":", ""), T.t("Close this game"),
                T.t("The game closes now. Progress since the last checkpoint is not kept."));
        LinearLayout row = new LinearLayout(a.ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.END);
        View end = Kit.button(a.ui, T.t("Close game"), Plate.DANGER, v -> {
            a.closeDialog();
            Prefs.get(a).edit().putLong(Prefs.SESSION_ENDED, System.currentTimeMillis()).apply();
            Journal.note("close game", g.id + " from the library, game " + (MainActivity.endHosted(a) ? "ended" : "was not running"));
            a.getWindow().getDecorView().postDelayed(a::refresh, 700);
        });
        View keep = Kit.button(a.ui, T.t("Keep it open"), Plate.PRIMARY, v -> a.closeDialog());
        row.addView(end);
        row.addView(keep);
        Ui.margins(keep, 10, 0, 0, 0);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, keep);
    }

    static void endDialog(MainActivity a, Games.Game g) {
        LinearLayout p = panel(a, g.title.replace(":", ""), T.t("End this session"),
                T.t("The game closes after it finishes saving. Progress since the last checkpoint is not kept."));
        LinearLayout row = new LinearLayout(a.ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.END);
        View end = Kit.button(a.ui, T.t("End session"), Plate.DANGER, v -> a.closeDialog());
        View keep = Kit.button(a.ui, T.t("Keep playing"), Plate.PRIMARY, v -> a.closeDialog());
        row.addView(end);
        row.addView(keep);
        Ui.margins(keep, 10, 0, 0, 0);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, keep);
    }

    /**
     * The driver list: every choice on one screen with what it is for, the one in use marked, and adding, replacing
     * or removing your own driver beside them. (It was a row that stepped to the next choice on every press, with
     * nothing saying what came next: hard to steer with a controller, owner 2026-12-07.)
     */
    static void driverDialog(final MainActivity a) {
        final String now = Drivers.chosen(a);
        LinearLayout p = panel(a, null, T.t("Graphics driver"), T.t("Used from the next game start. Picture broken, or a game closes? Try another."));
        LinearLayout list = Kit.column(a.ui);
        list.setClipChildren(false);
        View[] first = {null};
        java.util.function.BiConsumer<View, Boolean> add = (row, current) -> {
            Kit.add(list, row, -1, -2, first[0] == null ? 0 : 6);
            if (first[0] == null || current) first[0] = row;
        };
        java.util.function.Function<String, View.OnClickListener> choose = d -> v -> {
            Prefs.get(a).edit().putString(Prefs.DRIVER, d).apply();
            a.closeDialog();
            a.refresh();
        };
        String inUse = T.t("In use");
        add.accept(Kit.row(a.ui, null, T.t("Recommended"), T.t("Picks for this device: ") + Drivers.name(a, Drivers.recommended(a)),
                Drivers.AUTO.equals(now) ? inUse : null, choose.apply(Drivers.AUTO)), Drivers.AUTO.equals(now));
        if (Drivers.nexusFits(a)) add.accept(Kit.row(a.ui, null, "Nexus", T.t("by OxideShift  \u00b7  for Adreno 6xx and 7xx  \u00b7  tuned for these games; some fixes need it"),
                Drivers.EMERGENCE.equals(now) ? inUse : null, choose.apply(Drivers.EMERGENCE)), Drivers.EMERGENCE.equals(now));
        add.accept(Kit.row(a.ui, null, T.t("This device's own"), Drivers.nexusFits(a) ? T.t("The device's own; best on Adreno 8xx") : T.t("The driver built into your device"),
                Drivers.DEVICE.equals(now) ? inUse : null, choose.apply(Drivers.DEVICE)), Drivers.DEVICE.equals(now));
        if (Drivers.hasCustom(a)) {
            add.accept(Kit.row(a.ui, null, Drivers.customName(a).isEmpty() ? T.t("Your driver") : Drivers.customName(a), Drivers.customOffer(a).isEmpty() ? T.t("The driver you added") : T.t("The driver you downloaded"),
                    Drivers.CUSTOM.equals(now) ? inUse : null, choose.apply(Drivers.CUSTOM)), Drivers.CUSTOM.equals(now));
        }
        if (!Drivers.offers(a).isEmpty()) {
            add.accept(Kit.row(a.ui, null, T.t("Download a driver"), T.t("Drivers other players use, picked for this device"), null, v -> {
                a.closeDialog();
                driverOffers(a);
            }), false);
        }
        add.accept(Kit.row(a.ui, null, Drivers.hasCustom(a) ? T.t("Replace your driver") : T.t("Add your own driver"),
                T.t("A zip made for Android emulators"), null, v -> {
                    a.closeDialog();
                    a.pickFile(uri -> new Thread(() -> {
                        String err = Drivers.add(a, uri);
                        a.runOnUiThread(() -> {
                            android.widget.Toast.makeText(a, err == null ? T.t("Driver added and chosen. It is used from the next game start.") : err, android.widget.Toast.LENGTH_LONG).show();
                            a.refresh();
                        });
                    }, "driver-add").start());
                }), false);
        if (Drivers.hasCustom(a)) {
            add.accept(Kit.row(a.ui, null, T.t("Remove your driver"), T.t("Back to Recommended"), null, v -> {
                Drivers.removeCustom(a);
                a.closeDialog();
                a.refresh();
            }), false);
        }
        listInto(a, p, list);
        a.dialog(p, first[0]);
    }

    /**
     * Drivers to download (owner, 2026-12-08: "make it really easy"): the ones made for this device's chip first,
     * one press to fetch, check and switch. The list comes with the signed update list (Drivers.Offer).
     */
    static void driverOffers(final MainActivity a) {
        Device.Info info = Device.info(a);
        LinearLayout p = panel(a, null, T.t("Download a driver"),
                T.t("Made by others, checked by us before it is used. Your chip: ") + (info.gpu.isEmpty() ? T.t("unknown") : info.gpu));
        LinearLayout list = Kit.column(a.ui);
        list.setClipChildren(false);
        View first = null;
        String have = Drivers.hasCustom(a) ? Drivers.customOffer(a) : "";
        boolean other = false, any = false;
        for (final Drivers.Offer f : Drivers.offers(a)) {
            boolean fits = f.fits(a);
            if (!fits && !other && any) {
                TextView h = Ui.text(a.ui, T.t("For other chips"), 12, Ui.MUTED);
                Kit.add(list, h, -1, -2, 14);
            }
            other |= !fits; any = true;
            String sub = (f.author.isEmpty() ? "" : f.author + "  ·  ") + Math.max(1, Math.round(f.size / 1048576f)) + " MB"
                    + (f.notes.isEmpty() ? "" : "  ·  " + f.notes);
            String mark = f.id.equals(have) ? T.t("Installed") : fits ? T.t("For this device") : null;
            View row = Kit.row(a.ui, null, f.name + (f.version.isEmpty() ? "" : " " + f.version), sub, mark, v -> {
                a.closeDialog();
                android.widget.Toast.makeText(a, T.t("Downloading the driver…"), android.widget.Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    String err = Drivers.download(a, f, (done, total) -> { });
                    a.runOnUiThread(() -> {
                        android.widget.Toast.makeText(a, err == null ? T.t("Driver downloaded and chosen. It is used from the next game start.") : err, android.widget.Toast.LENGTH_LONG).show();
                        a.refresh();
                    });
                }, "driver-download").start();
            });
            Kit.add(list, row, -1, -2, first == null ? 0 : 6);
            if (first == null) first = row;
        }
        listInto(a, p, list);
        a.dialog(p, first);
    }

    /** True while a driver is being downloaded: one at a time, wherever the press came from (they share one file). */
    static boolean gettingDriver;

    /**
     * One press on the driver the list recommends for this chip (the Settings banner, the walkthrough): fetch, check
     * and keep it. {@code percent} hears how far the download is, for the caller's own button; {@code after} runs
     * when it is over, whichever way it went.
     */
    static void getDriver(final MainActivity a, final Drivers.Offer f, final java.util.function.IntConsumer percent, final Runnable after) {
        if (gettingDriver) return;
        gettingDriver = true;
        android.widget.Toast.makeText(a, T.t("Downloading the driver…"), android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final int[] last = {-1};
            final String err = Drivers.download(a, f, (done, total) -> {
                final int pct = total > 0 ? (int) Math.min(99, done * 100 / total) : 0;
                if (pct == last[0]) return;
                last[0] = pct;
                if (percent != null) a.runOnUiThread(() -> percent.accept(pct));
            });
            a.runOnUiThread(() -> {
                gettingDriver = false;
                if (a.isFinishing()) return;
                driverGot(a, f, err);
                if (after != null) after.run();
            });
        }, "driver-download").start();
    }

    /**
     * A driver download is over: says how it went. The recommended driver does not take over from a driver the
     * player picked themselves (Drivers.add), so with such a choice standing it asks, once, right here.
     */
    static void driverGot(final MainActivity a, final Drivers.Offer f, String err) {
        a.refresh();
        if (err == null && Drivers.customRecommended(a) && f.id.equals(Drivers.customOffer(a)) && !Drivers.AUTO.equals(Drivers.chosen(a))) {
            LinearLayout p = panel(a, null, T.t("Use {0} now?").replace("{0}", f.name),
                    T.t("It is downloaded and ready. Your games still start with the driver you chose: {0}.").replace("{0}", Drivers.name(a, Drivers.chosen(a))));
            LinearLayout row = new LinearLayout(a.ui);
            row.setClipChildren(false);
            row.setGravity(Gravity.END);
            View keep = Kit.button(a.ui, T.t("Keep my choice"), Plate.SECONDARY, v -> a.closeDialog());
            View use = Kit.button(a.ui, T.t("Use it"), Plate.PRIMARY, v -> {
                // Recommended, not the driver by name: that is what it is, and it follows the list from here on.
                Prefs.get(a).edit().putString(Prefs.DRIVER, Drivers.AUTO).apply();
                a.closeDialog();
                a.refresh();
            });
            row.addView(keep);
            row.addView(use);
            Ui.margins(use, 10, 0, 0, 0);
            Kit.add(p, row, -1, -2, 20);
            a.dialog(p, use);
            return;
        }
        android.widget.Toast.makeText(a, err == null ? T.t("Driver downloaded and chosen. It is used from the next game start.") : err, android.widget.Toast.LENGTH_LONG).show();
    }

    /** Graphics quality as a list with what each level does, instead of a row that changes on every press. */
    static void qualityDialog(final MainActivity a) {
        final String now = Graphics.chosen(a);
        LinearLayout p = panel(a, null, T.t("Graphics quality"), T.t("One setting for every game. Used from the next game start."));
        LinearLayout list = Kit.column(a.ui);
        list.setClipChildren(false);
        View first = null;
        String[][] levels = {
                {Graphics.AUTO, T.t("Recommended"), T.t("Picks for this device: ") + Graphics.name(Graphics.recommended(a))},
                {Graphics.HIGH, T.t("High"), T.t("The full picture, as the games were tested")},
                {Graphics.MEDIUM, T.t("Medium"), T.t("Softer texture filtering, a lighter load")},
                {Graphics.LOW, T.t("Low"), T.t("The lightest load, for older chips")}};
        for (final String[] l : levels) {
            View row = Kit.row(a.ui, null, l[1], l[2], l[0].equals(now) ? T.t("In use") : null, v -> {
                Prefs.get(a).edit().putString(Prefs.GRAPHICS, l[0]).apply();
                a.closeDialog();
                a.refresh();
            });
            Kit.add(list, row, -1, -2, first == null ? 0 : 6);
            if (first == null || l[0].equals(now)) first = row;
        }
        listInto(a, p, list);
        a.dialog(p, first);
    }

    /** How smoothly the menus move, as a list. */
    static void rateDialog(final MainActivity a) {
        LinearLayout p = panel(a, null, T.t("Animation"), T.t("How smoothly the menus, scenes and embers move."));
        LinearLayout list = Kit.column(a.ui);
        list.setClipChildren(false);
        View first = null;
        int[] rates = {60, 120, 30, 15};
        String[] notes = {T.t("Smooth. Right for most screens"), T.t("For screens that can show 120"), T.t("Easier on the battery"), T.t("Easiest on the battery")};
        for (int i = 0; i < rates.length; i++) {
            final int r = rates[i];
            View row = Kit.row(a.ui, null, r + " fps", notes[i], r == Ui.fps ? T.t("In use") : null, v -> { a.closeDialog(); a.setRate(r); });
            Kit.add(list, row, -1, -2, first == null ? 0 : 6);
            if (first == null || r == Ui.fps) first = row;
        }
        listInto(a, p, list);
        a.dialog(p, first);
    }

    /**
     * The language list: every language Emergence Native speaks, plus any other an installed game has. Each
     * is shown in its own name. Choosing one restarts the app, which takes a moment and loses nothing.
     */
    static void languageDialog(final MainActivity a) {
        final String now = T.chosen(a);
        LinearLayout p = panel(a, null, T.t("Language"), T.t("Emergence Native restarts to change it. A game uses it the next time it starts, when its copy has that language."));
        LinearLayout list = Kit.column(a.ui);
        list.setClipChildren(false);
        View first = null;
        for (final String tag : Games.offered(a)) {
            if (tag.equals("es")) {   // two on the discs: Latin America's and Spain's (Spanish)
                for (final String which : new String[]{Spanish.LATIN, Spanish.SPAIN}) {
                    boolean on = tag.equals(now) && which.equals(Spanish.shown(a));
                    View row = Kit.row(a.ui, null, Spanish.name(which), T.t("A game with only one kind of Spanish uses that one"), on ? T.t("In use") : null, v -> {
                        a.closeDialog();
                        if (!tag.equals(now)) { a.restartForLanguage(tag, which); return; }
                        // Both are written: on a device in Spanish the language itself may never have been picked.
                        Prefs.get(a).edit().putString(Prefs.GAME_LANGUAGE, tag).putString(Prefs.SPANISH, which).commit();
                        Journal.note("spanish", which);
                        a.refresh();
                    });
                    Kit.add(list, row, -1, -2, first == null ? 0 : 6);
                    if (first == null || on) first = row;
                }
                continue;
            }
            String sub = tag.equals("en") || T.translated(tag) ? null : T.t("Games only. Emergence Native stays in English");
            View row = Kit.row(a.ui, null, Games.languageName(tag), sub, tag.equals(now) ? T.t("In use") : null, v -> {
                a.closeDialog();
                if (!tag.equals(now)) a.restartForLanguage(tag);
            });
            Kit.add(list, row, -1, -2, first == null ? 0 : 6);
            if (first == null || tag.equals(now)) first = row;
        }
        listInto(a, p, list);
        a.dialog(p, first);
    }

    /**
     * A dialog's list of choices, then Close. The list takes the height the screen has left (every row on a tall
     * screen, as many as fit on a phone held sideways) and fades at an edge that has more rows beyond it, so a
     * player can see there is more to scroll to.
     */
    /**
     * A scroll view inside a frame that clips it. Dialog panels draw unclipped, and a scroll view without padding does
     * not clip itself, so its rows showed over the dialog's title once scrolled (seen with GPU drawing, 2026-12-08).
     * The cursor ring is on its own layer above the dialogs, so nothing in the list needs to spill out.
     */
    static View clipped(MainActivity a, ScrollView scroll) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(a.ui);
        f.setClipChildren(true);
        f.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -2));
        return f;
    }

    /**
     * The height a dialog panel needs beside its scrolling part: its padding, its other children with their margins,
     * and 8 dp of air above and below the panel. Measured, not guessed, so the scrolling part gets every bit the
     * screen has (a guess left a line of the report dialog's note cut off on the Thor's lower screen, 2026-12-24).
     * The children above the scrolling part have been measured by the time it asks; one below has been from the
     * second pass on, and before that counts with its set height or a button's. Not in a panel yet: the guess.
     */
    static int around(LinearLayout p, View scroll, int guess) {
        if (!(scroll.getParent() instanceof View) || ((View) scroll.getParent()).getParent() != p) return guess;
        int n = p.getPaddingTop() + p.getPaddingBottom() + Ui.dp(16);
        for (int i = 0; i < p.getChildCount(); i++) {
            View k = p.getChildAt(i);
            if (k.getVisibility() == View.GONE) continue;
            android.view.ViewGroup.LayoutParams lp = k.getLayoutParams();
            if (lp instanceof LinearLayout.LayoutParams) n += ((LinearLayout.LayoutParams) lp).topMargin + ((LinearLayout.LayoutParams) lp).bottomMargin;
            if (k != scroll.getParent()) n += k.getMeasuredHeight() > 0 ? k.getMeasuredHeight() : lp != null && lp.height > 0 ? lp.height : Ui.dp(54);
        }
        return n;
    }

    static void listInto(MainActivity a, final LinearLayout p, final LinearLayout list) {
        final int guess = Ui.dp(262);   // the panel's title, a two-line note, Close and the margins round it
        ScrollView scroll = new ScrollView(a.ui) {
            @Override protected void onMeasure(int w, int h) {
                android.graphics.Rect seen = new android.graphics.Rect();
                getWindowVisibleDisplayFrame(seen);
                int cap = Math.max(Ui.dp(120), seen.height() - around(p, this, guess));
                if (View.MeasureSpec.getMode(h) != View.MeasureSpec.UNSPECIFIED) cap = Math.min(cap, View.MeasureSpec.getSize(h));
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
                // More rows than fit: the window ends part-way down a row, never in the gap between two. The language
                // list showed three whole rows of ten and nothing to say there were more (the fade had only the gap
                // to fade); a row cut in half under the fade says it at a glance.
                if (list.getMeasuredHeight() <= cap) return;
                int y = list.getPaddingTop(), best = -1;
                for (int i = 0; i < list.getChildCount(); i++) {
                    View k = list.getChildAt(i);
                    if (k.getVisibility() == View.GONE) continue;
                    android.view.ViewGroup.LayoutParams lp = k.getLayoutParams();
                    int top = y + (lp instanceof LinearLayout.LayoutParams ? ((LinearLayout.LayoutParams) lp).topMargin : 0), tall = k.getMeasuredHeight();
                    if (top + tall * 0.45f > cap) break;
                    if (top + tall * 0.8f >= cap) { best = -1; break; }   // cut well inside this row already
                    best = top + Math.round(tall * 0.6f);
                    y = top + tall + (lp instanceof LinearLayout.LayoutParams ? ((LinearLayout.LayoutParams) lp).bottomMargin : 0);
                }
                if (best >= Ui.dp(90) && best < cap) super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(best, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(true);   // the visible window clips the rows; the cursor ring has its own layer
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(28));
        scroll.addView(list, new android.widget.FrameLayout.LayoutParams(-1, -2));
        Kit.add(p, clipped(a, scroll), -1, -2, 14);
        Kit.add(p, Kit.button(a.ui, T.t("Close"), Plate.SECONDARY, v -> a.closeDialog()), -1, Ui.dp(50), 10);
    }

    /** Removing a game: say exactly what goes and what stays, keep the safe choice under the cursor. */
    // ---- Shader cache: what the graphics driver compiled for this device, kept between starts ----
    // Per game under <home>/cache/shaders/: shareable/ is the list of what the game needs (the same on every
    // device, it ships with the game and must never be cleared from here); local/ is the driver's compiled
    // result for this device, rebuilt from the list at the next start. Only local/ is cleared, and only while
    // no game is running.

    private static java.io.File shaderCache(android.content.Context c, Games.Game g) {
        java.io.File home = Games.home(c, g);
        return home == null ? null : new java.io.File(home, "cache/shaders/local");
    }

    static long shaderBytes(android.content.Context c, Games.Game g) { return bytes(shaderCache(c, g)); }

    private static long bytes(java.io.File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long n = 0;
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) n += bytes(k);
        return n;
    }

    private static long delete(java.io.File f) {
        if (f == null || !f.exists()) return 0;
        long n = 0;
        java.io.File[] kids = f.isDirectory() ? f.listFiles() : null;
        if (kids != null) for (java.io.File k : kids) n += delete(k);
        long len = f.isFile() ? f.length() : 0;
        if (f.delete()) n += len;
        return n;
    }

    private static boolean gameRunning(android.content.Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(android.content.Context.ACTIVITY_SERVICE);
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> all = am == null ? null : am.getRunningAppProcesses();
        if (all != null) for (android.app.ActivityManager.RunningAppProcessInfo p : all)
            if (p.processName != null && p.processName.endsWith(":game")) return true;
        return false;
    }

    /** Asks, then clears the compiled shaders of one game (g) or of every game (g null). */
    static void clearShadersDialog(final MainActivity a, final Games.Game g) {
        long total = 0;
        for (Games.Game x : Games.ALL) if (g == null || x == g) total += shaderBytes(a, x);
        LinearLayout p = panel(a, g == null ? T.t("All games") : g.title.replace(":", ""), T.t("Clear shader cache"),
                T.t("The shaders prepared for this device are deleted") + " (" + Games.size(total) + T.t("). The next start prepares them again, which takes longer once. Saves, settings and the game's list of shaders are kept."));
        LinearLayout row = Kit.column(a.ui);
        row.setClipChildren(false);
        View keep = Kit.button(a.ui, T.t("Keep it"), Plate.PRIMARY, v -> a.closeDialog());
        Kit.add(row, Kit.button(a.ui, T.t("Clear shader cache"), Plate.DANGER, v -> {
            a.closeDialog();
            if (gameRunning(a)) {
                android.widget.Toast.makeText(a, T.t("End the game's session first, then clear its shaders."), android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            long freed = 0;
            for (Games.Game x : Games.ALL) if (g == null || x == g) freed += delete(shaderCache(a, x));
            Journal.note("shader cache cleared", (g == null ? "all games" : g.id) + ", " + (freed >> 10) + " KB");
            android.widget.Toast.makeText(a, Games.size(freed) + T.t(" cleared. The next start prepares shaders again."), android.widget.Toast.LENGTH_LONG).show();
            a.refresh();
        }), -1, -2, 0);
        Kit.add(row, keep, -1, -2, 8);
        Kit.add(p, row, -1, -2, 18);
        a.dialog(p, keep);
    }

    static void removeDialog(final MainActivity a, final Games.Game g) {
        final boolean separate = Install.separate(a, g);
        LinearLayout p = panel(a, g.title.replace(":", ""), T.t("Remove this game"), separate
                ? T.t("This game still runs from its separate development build. Android will ask you to confirm; uninstalling it removes its copy of the game files, its saves and its settings.")
                : T.t("Its copy of the game files, the title update and its caches are deleted from this device")
                + (Addons.installedCount(a, g) > 0 ? T.t(", and so is the extra content you added") : "")
                + T.t(". The files you installed it from are yours and are not touched."));
        LinearLayout row = Kit.column(a.ui);
        row.setClipChildren(false);
        View keep = Kit.button(a.ui, T.t("Keep the game"), Plate.PRIMARY, v -> a.closeDialog());
        if (separate) {
            Kit.add(row, Kit.button(a.ui, T.t("Uninstall"), Plate.DANGER, v -> {
                a.closeDialog();
                try { a.startActivity(new android.content.Intent(android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:" + g.pkg()))); }
                catch (RuntimeException e) { android.widget.Toast.makeText(a, T.t("Android could not open the uninstall screen."), android.widget.Toast.LENGTH_LONG).show(); }
            }), -1, -2, 0);
        } else {
            Kit.add(row, Kit.button(a.ui, T.t("Remove and keep my saves"), Plate.DANGER, v -> removed(a, g, false)), -1, -2, 0);
            Kit.add(row, Kit.button(a.ui, T.t("Remove everything"), Plate.DANGER, v -> removed(a, g, true)), -1, -2, 8);
        }
        Kit.add(row, keep, -1, -2, 8);
        Kit.add(p, row, -1, -2, 18);
        a.dialog(p, keep);
    }

    private static void removed(MainActivity a, Games.Game g, boolean everything) {
        a.closeDialog();
        // Deleting several gigabytes of small files takes a while: off the main thread. Done on it, the launcher stopped
        // answering and Android offered to close it (two players' reports, 2026-12-11, both inside Install.wipe).
        final android.content.Context app = a.getApplicationContext();
        android.widget.Toast.makeText(a, T.t("Removing") + " " + g.title.replace(":", "") + "…", android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final long freed = Install.remove(app, g, everything);
            Journal.note("game removed", g.id + (everything ? ", everything" : ", saves kept") + ", " + (freed >> 20) + " MB freed");
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                Install.removed(app, g);
                MainActivity live = MainActivity.live;
                if (live != null && live.games != null) live.games.filesChanged(g);
                android.widget.Toast.makeText(app, Games.size(freed) + T.t(" freed") + (everything ? "" : T.t(". Your saves were kept")), android.widget.Toast.LENGTH_LONG).show();
                if (!a.isFinishing() && !a.isDestroyed()) a.refresh();
            });
        }, "remove-game").start();
    }

    /** Opens the lower-screen surface on the second display when there is one, otherwise on this one. */
    /** A second display the lower screen can show on (a dual-screen handheld, or one plugged in). */
    static boolean secondDisplay(MainActivity a) {
        return Displays.lower(a) != null;
    }

    static void previewLower(MainActivity a, Games.Game g, boolean panel) {
        android.content.Intent in = new android.content.Intent(a, LowerScreenActivity.class)
                .putExtra("game", g.id).putExtra("panel", panel).putExtra("preview", true);
        if (a.getIntent().hasExtra("soft")) in.putExtra("soft", "1");
        android.view.Display lower = Displays.lower(a);
        if (lower != null) {
            in.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
            o.setLaunchDisplayId(lower.getDisplayId());
            try { a.startActivity(in, o.toBundle()); return; } catch (RuntimeException ignored) {}
        }
        a.startActivity(in);
    }

    /** The in-game overlay, shown over this app as a stand-in for a running game. */
    static void previewOverlay(MainActivity a, Games.Game g) {
        android.content.Intent in = new android.content.Intent(a, OverlayActivity.class).putExtra("game", g.id).putExtra("preview", true);
        if (a.getIntent().hasExtra("soft")) in.putExtra("soft", "1");
        a.startActivity(in);
        a.overridePendingTransition(0, 0);
    }

    /** A heavy progress bar with a hot leading edge. */
    static final class Bar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float value;
        private float shown;
        private final android.animation.ValueAnimator an;
        /** Follows a running install or unpacking: MainActivity's install tick moves it with the percentage beside it. */
        boolean live;
        Bar(Context c, float value) {
            super(c);
            this.value = Math.max(0, Math.min(1, value));
            an = Ui.animator(0, this.value, 480, Ui.OUT);
            an.setStartDelay(Ui.ms(40));
            an.addUpdateListener(v -> { shown = (float) v.getAnimatedValue(); invalidate(); });
            if (Ui.still()) shown = this.value; else an.start();
        }
        Bar live() { live = true; return this; }
        /** The bar used to stay where it was first drawn while the figure beside it went on counting. */
        void set(float v) {
            v = Math.max(0, Math.min(1, v));
            if (Math.abs(v - value) < 0.002f) return;
            value = v;
            if (an.isStarted()) an.cancel();
            shown = v;
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setColor(0xFF0E0B0B); c.drawRect(0, 0, w, h, p);
            p.setColor(Ui.BLOOD); c.drawRect(0, 0, w * shown, h, p);
            p.setColor(Ui.EMBER); c.drawRect(Math.max(0, w * shown - Ui.dpf(3)), 0, w * shown, h, p);
        }
    }

    private Screens() {}
}
