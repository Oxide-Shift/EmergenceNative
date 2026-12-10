// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * One game's collectibles as a finder: how many are found, then every item under its act and chapter with a
 * short hint to where it is. It opens on what is still missing, since that is what the player is looking for.
 *
 * Pressing a row ticks it (or unticks it); one the game itself reported stays ticked. The same view is the page in
 * the launcher (CollectiblesScreen) and the list on the lower screen beside a running game (LowerScreenView), where
 * the chapter the player is in comes first when the game says where they are.
 */
final class CollectiblesView extends LinearLayout {
    private static final int MISSING = 0, FOUND = 1, ALL = 2;

    private final Games.Game game;
    private final boolean lower;
    private Collectibles.Set set;
    private int filter = MISSING;
    private final ArrayList<View> rows = new ArrayList<>();
    /** The first thing a controller's cursor should land on, and the heading of the chapter the player is in. */
    View first, here;

    CollectiblesView(Context c, Games.Game g, boolean lower) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false); setClipToPadding(false);
        game = g;
        this.lower = lower;
        set = Collectibles.load(c, g);
        if (set != null && set.found == set.items.size()) filter = ALL;
        build(-1);
    }

    /** How many are found, for whoever shows this view a heading. */
    Collectibles.Set set() { return set; }

    private void build(int focusRow) {
        Context c = getContext();
        removeAllViews();
        rows.clear();
        first = null; here = null;
        if (set == null || set.items.isEmpty()) {
            addView(Ui.text(c, T.t("No collectible list for this game yet."), 15, Ui.SECOND));
            return;
        }
        int total = set.items.size();

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.BOTTOM);
        TextView count = Ui.medium(c, String.valueOf(set.found), lower ? 38 : 46, Ui.TEXT);
        count.setIncludeFontPadding(false);
        top.addView(count);
        TextView of = Ui.medium(c, T.t("of ") + total + T.t(" found"), 16, Ui.SECOND);
        of.setPadding(Ui.dp(10), 0, 0, Ui.dp(5));
        top.addView(of);
        addView(top);
        Kit.add(this, new Screens.Bar(c, set.found / (float) total), -1, Ui.dp(5), 8);

        String[] names = {T.t("Missing") + " " + (total - set.found), T.t("Found") + " " + set.found, T.t("All") + " " + total};
        boolean[] can = {set.found < total, set.found > 0, true};
        if (!can[filter]) filter = ALL;
        LinearLayout chips = new LinearLayout(c);
        chips.setClipChildren(false);
        View chosen = null;
        for (int i = 0; i < names.length; i++) {
            if (!can[i]) continue;
            final int at = i;
            final boolean on = i == filter;
            TextView t = Ui.medium(c, names[i], 14, on ? 0xFFFFFFFF : Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setBackground(new Plate(on ? Plate.PRIMARY : Plate.SECONDARY).cut(6));
            t.setMinHeight(Ui.dp(lower ? 44 : 40));
            t.setPadding(Ui.dp(10), Ui.dp(5), Ui.dp(10), Ui.dp(6));
            Kit.pressable(t);
            t.setOnClickListener(v -> { if (!on) { filter = at; build(-2); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (chips.getChildCount() > 0) lp.leftMargin = Ui.dp(8);
            chips.addView(t, lp);
            if (on) chosen = t;
        }
        Kit.add(this, chips, -1, -2, 12);
        first = chosen;

        Kit.add(this, Ui.text(c, set.tracked
                ? T.t("The game ticks these as you pick them up. Press one to tick it yourself.")
                : T.t("Press one to tick it off when you pick it up."), 13, Ui.MUTED), -1, -2, 10);

        int act = -1, chapter = -1;
        String chapterName = null;
        for (int i = 0; i < set.items.size(); i++) {
            Collectibles.Item it = set.items.get(i);
            if (filter == MISSING && it.found || filter == FOUND && !it.found) continue;
            if (it.act != act && it.act > 0) {
                TextView a = Ui.medium(c, T.t("Act ") + it.act + (it.actName.isEmpty() ? "" : "  ·  " + it.actName), 13.5f, Ui.ACCENT_TEXT);
                a.setLetterSpacing(0.08f);
                a.setAllCaps(true);
                Kit.add(this, a, -1, -2, 22);
            }
            if (it.act != act || it.chapter != chapter || !it.chapterName.equals(chapterName)) {
                int have = 0, all = 0;
                for (Collectibles.Item x : set.items)
                    if (x.act == it.act && x.chapter == it.chapter && x.chapterName.equals(it.chapterName)) { all++; if (x.found) have++; }
                LinearLayout h = new LinearLayout(c);
                h.setGravity(Gravity.CENTER_VERTICAL);
                TextView name = Ui.medium(c, it.chapterName, 15.5f, Ui.TEXT);
                h.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                if (set.here(it)) {
                    TextView you = Kit.chip(c, T.t("You are here"), Ui.EMBER);
                    h.addView(you);
                    Ui.margins(you, 8, 0, 10, 0);
                    if (here == null) here = h;
                }
                h.addView(Ui.medium(c, have + " / " + all, 13.5f, have == all ? Ui.OK : Ui.MUTED));
                Kit.add(this, h, -1, -2, it.act != act && it.act > 0 ? 8 : 16);
            }
            act = it.act; chapter = it.chapter; chapterName = it.chapterName;
            View row = row(c, it);
            Kit.add(this, row, -1, -2, 6);
            rows.add(row);
        }

        if (!set.source.isEmpty()) {
            Kit.add(this, Ui.text(c, T.t("Names and places after: ") + set.source + T.t(". Hints in our own words."), 12, Ui.MUTED), -1, -2, 22);
        }
        if (first == null && !rows.isEmpty()) first = rows.get(0);
        // After a tick the cursor stays where it was (the next row moves up under it); after a filter change it
        // stays on the filter.
        if (focusRow >= 0 && !rows.isEmpty()) rows.get(Math.min(focusRow, rows.size() - 1)).requestFocus();
        else if (focusRow == -2 && chosen != null) chosen.requestFocus();
    }

    private View row(Context c, final Collectibles.Item it) {
        final LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(new Plate(Plate.ROW));
        row.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(14), Ui.dp(10));
        row.setMinimumHeight(Ui.dp(56));

        FrameLayout tick = new FrameLayout(c);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        if (it.found) ring.setColor(Ui.BLOOD); else { ring.setColor(0x00000000); ring.setStroke(Ui.dp(2), Ui.DIVIDER); }
        tick.setBackground(ring);
        if (it.found) tick.addView(new Kit.Glyph(c, Art.CHECK, 0xFFFFFFFF), new FrameLayout.LayoutParams(Ui.dp(14), Ui.dp(14), Gravity.CENTER));
        row.addView(tick, new LinearLayout.LayoutParams(Ui.dp(26), Ui.dp(26)));

        LinearLayout words = Kit.column(c);
        words.setPadding(Ui.dp(12), 0, Ui.dp(8), 0);
        words.addView(Ui.medium(c, it.name, 15, it.found ? Ui.SECOND : Ui.TEXT));
        TextView area = Ui.text(c, it.area, 13.5f, it.found ? Ui.MUTED : Ui.SECOND);
        area.setPadding(0, Ui.dp(2), 0, 0);
        words.addView(area);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));

        row.addView(Ui.medium(c, (it.key.startsWith("T") ? T.t("Tag ") : "#") + it.num, 13, Ui.MUTED));
        row.setAlpha(it.found ? 0.72f : 1f);
        row.setContentDescription(it.name + ", " + it.chapterName + ", " + it.area + ", " + (it.found ? T.t("found") : T.t("missing")));
        Kit.pressable(row);
        row.setOnClickListener(v -> {
            if (it.auto) {
                android.widget.Toast.makeText(c, T.t("The game recorded this one."), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            int at = rows.indexOf(row);
            Collectibles.mark(c, game, set, it, !it.found);
            build(at);
        });
        return row;
    }
}
