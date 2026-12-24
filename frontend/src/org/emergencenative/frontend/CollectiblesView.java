// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * One game's collectibles as a dossier (owner, 2026-12-10: "totally reimagine ... the card that opens up").
 *
 * From the top: the count in the display face with what is left beside it, over the rail of every item in the game;
 * the chapter the player is in, pinned open with all it holds, when the game says where that is; a strip of the
 * game's acts, each with its own count, to turn to one; and that act's chapters, each one panel with its items
 * inside. It shows what is still missing unless asked for everything.
 *
 * Pressing an item ticks it (or unticks it); one the game itself reported stays ticked. A found one whose game has
 * text for it (CollectibleLore) opens a page with what it says (CollectiblePage, or the upper screen); holding one
 * the player ticked unticks it, with or without text. The same view is the page in
 * the launcher (CollectiblesScreen) and the dossier on the lower screen beside a running game (LowerScreenView).
 */
final class CollectiblesView extends LinearLayout {
    private static final int EVERY_ACT = -1;

    private final Games.Game game;
    private final boolean lower;
    private Collectibles.Set set;
    private boolean missingOnly = true;
    private int act = EVERY_ACT;
    private final ArrayList<View> rows = new ArrayList<>();
    private CollectibleArt.Rail rail;
    /** The first thing a controller's cursor should land on, and the panel of the chapter the player is in. */
    View first, here;

    CollectiblesView(Context c, Games.Game g, boolean lower) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false); setClipToPadding(false);
        game = g;
        this.lower = lower;
        set = Collectibles.load(c, g);
        if (set != null) {
            if (set.found == set.items.size()) missingOnly = false;
            // Beside a running game it opens on the act being played.
            if (lower && set.hereChapter > 0 && set.hereAct > 0) act = set.hereAct;
        }
        build(-1);
    }

    /** How many are found, for whoever shows this view a heading. */
    Collectibles.Set set() { return set; }

    /** The dossier has arrived: the rail runs in. */
    void play(long delay) { if (rail != null) rail.play(delay); }

    private static boolean same(Collectibles.Item a, Collectibles.Item b) {
        return a.act == b.act && a.chapter == b.chapter && a.chapterName.equals(b.chapterName);
    }

    /** focus: a row's place to keep the cursor on after a tick, -1 for none, -2 the act strip, -3 the filter. */
    private void build(int focus) {
        Context c = getContext();
        removeAllViews();
        rows.clear();
        first = null; here = null; rail = null;
        if (set == null || set.items.isEmpty()) {
            addView(Ui.text(c, T.t("No collectible list for this game yet."), 15, Ui.SECOND));
            return;
        }
        int total = set.items.size(), left = total - set.found;

        // ---- The head: the count, what is left, the rail ----
        LinearLayout head = Kit.column(c);
        head.setBackground(new CollectibleArt.Panel(Ui.BLOOD_HOT));
        head.setPadding(Ui.dp(18), Ui.dp(14), Ui.dp(18), Ui.dp(14));
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.BOTTOM);
        TextView big = Ui.display(c, String.valueOf(set.found), Ui.locust ? 36 : 42, Ui.TEXT);
        big.setIncludeFontPadding(false);
        top.addView(big);
        LinearLayout of = Kit.column(c);
        of.setPadding(Ui.dp(12), 0, 0, Ui.dp(3));
        of.addView(Ui.medium(c, "/ " + total + T.t(" found"), 16, Ui.SECOND));
        TextView how = Ui.eyebrow(c, set.tracked ? T.t("Tracked by the game") : T.t("Tick them off as you go"), set.tracked ? Ui.OK : Ui.MUTED);
        how.setPadding(0, Ui.dp(3), 0, 0);
        of.addView(how);
        top.addView(of, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout share = Kit.column(c);
        share.setGravity(Gravity.END);
        share.addView(Ui.eyebrow(c, left == 0 ? T.t("Complete") : T.t("Still to find"), Ui.ACCENT_TEXT));
        TextView leftBig = Ui.display(c, left == 0 ? "100%" : String.valueOf(left), Ui.locust ? 20 : 24, left == 0 ? Ui.OK : Ui.TEXT);
        leftBig.setPadding(0, Ui.dp(4), 0, 0);
        share.addView(leftBig);
        top.addView(share);
        head.addView(top);
        rail = new CollectibleArt.Rail(c, lower ? 24 : 26);
        rail.set(set);
        Kit.add(head, rail, -1, -2, 12);
        int tagsAll = 0, tagsHave = 0;
        for (Collectibles.Item it : set.items) if (it.key.startsWith("T")) { tagsAll++; if (it.found) tagsHave++; }
        if (tagsAll > 0 && tagsAll < total) {
            Kit.add(head, Ui.text(c, T.t("Collectibles ") + (set.found - tagsHave) + " / " + (total - tagsAll)
                    + "    ·    " + T.t("COG tags ") + tagsHave + " / " + tagsAll, 13, Ui.MUTED), -1, -2, 6);
        }
        addView(head);

        // ---- Where the player is, pinned open: everything that chapter holds, found or not ----
        Collectibles.Item at = null;
        for (Collectibles.Item it : set.items) if (set.here(it)) { at = it; break; }
        if (at != null) {
            here = chapter(c, at, true);
            Kit.add(this, here, -1, -2, 12);
        }

        // ---- The acts: turn to one, or to all of them ----
        ArrayList<Integer> acts = new ArrayList<>();
        for (Collectibles.Item it : set.items) if (it.act > 0 && !acts.contains(it.act)) acts.add(it.act);
        if (act != EVERY_ACT && !acts.contains(act)) act = EVERY_ACT;
        View chosenAct = null;
        if (acts.size() > 1) {
            LinearLayout strip = new LinearLayout(c);
            strip.setClipChildren(false);
            for (int i = -1; i < acts.size(); i++) {
                final int a = i < 0 ? EVERY_ACT : acts.get(i);
                int have = 0, all = 0;
                for (Collectibles.Item it : set.items) if (a == EVERY_ACT || it.act == a) { all++; if (it.found) have++; }
                boolean on = a == act;
                LinearLayout cell = Kit.column(c);
                cell.setGravity(Gravity.CENTER);
                cell.setBackground(new Plate(on ? Plate.PRIMARY : Plate.SECONDARY).cut(6));
                cell.setPadding(Ui.dp(4), Ui.dp(7), Ui.dp(4), Ui.dp(8));
                TextView name = a == EVERY_ACT ? Ui.eyebrow(c, T.t("All"), on ? 0xFFFFFFFF : Ui.TEXT)
                        : Ui.display(c, String.valueOf(a), Ui.locust ? 13 : 16, on ? 0xFFFFFFFF : Ui.TEXT);
                name.setGravity(Gravity.CENTER);
                name.setMinHeight(Ui.dp(20));
                cell.addView(name);
                TextView n = Ui.medium(c, have + "/" + all, 11.5f, on ? 0xFFFFE2E2 : have == all ? Ui.OK : Ui.MUTED);
                n.setGravity(Gravity.CENTER);
                n.setPadding(0, Ui.dp(2), 0, 0);
                cell.addView(n);
                if (a != EVERY_ACT && a == set.hereAct && set.hereChapter > 0) {
                    // The act being played carries an ember line under its count.
                    View dot = new View(c);
                    dot.setBackgroundColor(Ui.EMBER);
                    LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(Ui.dp(14), Ui.dp(2));
                    dp.topMargin = Ui.dp(3);
                    cell.addView(dot, dp);
                }
                cell.setContentDescription((a == EVERY_ACT ? T.t("All acts") : T.t("Act ") + a) + ", " + have + T.t(" of ") + all + T.t(" found"));
                Kit.pressable(cell);
                cell.setOnClickListener(v -> { if (act != a) { act = a; build(-2); } });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                if (strip.getChildCount() > 0) lp.leftMargin = Ui.dp(6);
                strip.addView(cell, lp);
                if (on) chosenAct = cell;
            }
            LinearLayout label = new LinearLayout(c);
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.addView(Ui.eyebrow(c, T.t("Acts"), Ui.MUTED));
            View line = new View(c);
            line.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0x66A52630, 0x00A52630}));
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, Ui.dp(1), 1);
            ll.leftMargin = Ui.dp(12);
            label.addView(line, ll);
            Kit.add(this, label, -1, -2, 18);
            Kit.add(this, strip, -1, -2, 8);
        }

        // ---- What to show: what is missing, or everything ----
        int inAct = 0, inActLeft = 0;
        for (Collectibles.Item it : set.items) if (act == EVERY_ACT || it.act == act) { inAct++; if (!it.found) inActLeft++; }
        LinearLayout pick = new LinearLayout(c);
        pick.setClipChildren(false);
        View chosenFilter = null;
        String[] names = {T.t("Missing") + "  " + inActLeft, T.t("Everything") + "  " + inAct};
        for (int i = 0; i < 2; i++) {
            final boolean missing = i == 0;
            boolean on = missing == missingOnly;
            TextView t = Ui.medium(c, names[i], 13.5f, on ? Ui.TEXT : Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setBackground(on ? new Plate(Plate.ROW).cut(5).accent(Ui.BLOOD_HOT) : new Plate(Plate.GHOST).cut(5));
            t.setMinHeight(Ui.dp(lower ? 40 : 36));
            t.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(16), Ui.dp(5));
            Kit.pressable(t);
            t.setOnClickListener(v -> { if (missingOnly != missing) { missingOnly = missing; build(-3); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) lp.leftMargin = Ui.dp(8);
            pick.addView(t, lp);
            if (on) chosenFilter = t;
        }
        Kit.add(this, pick, -1, -2, 12);
        first = chosenAct != null ? chosenAct : chosenFilter;

        // ---- The chapters of the act shown, one panel each ----
        int lastAct = -1, shown = 0;
        Collectibles.Item prev = null;
        for (Collectibles.Item it : set.items) {
            if (prev != null && same(prev, it)) continue;
            prev = it;
            if (act != EVERY_ACT && it.act != act) continue;
            if (at != null && same(at, it)) continue;   // pinned above
            if (missingOnly) {
                boolean any = false;
                for (Collectibles.Item x : set.items) if (same(x, it) && !x.found) { any = true; break; }
                if (!any) continue;
            }
            if (act == EVERY_ACT && it.act != lastAct && it.act > 0) {
                LinearLayout a = new LinearLayout(c);
                a.setGravity(Gravity.CENTER_VERTICAL);
                a.addView(Ui.display(c, T.t("Act ") + it.act, Ui.locust ? 14 : 17, Ui.ACCENT_TEXT));
                if (!it.actName.isEmpty()) {
                    TextView an = Ui.eyebrow(c, it.actName, Ui.SECOND);
                    an.setPadding(Ui.dp(12), 0, 0, 0);
                    a.addView(an);
                }
                View r = new View(c);
                r.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xCCA52630, 0x00A52630}));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, Ui.dp(2), 1);
                rp.leftMargin = Ui.dp(14);
                a.addView(r, rp);
                Kit.add(this, a, -1, -2, 22);
                lastAct = it.act;
            }
            Kit.add(this, chapter(c, it, false), -1, -2, 10);
            shown++;
        }
        if (shown == 0 && missingOnly) {
            Kit.add(this, Ui.text(c, inActLeft > 0 ? T.t("What is left here is in the chapter above.")
                    : act == EVERY_ACT ? T.t("Nothing left to find.") : T.t("Nothing left to find in this act."), 14, inActLeft > 0 ? Ui.SECOND : Ui.OK), -1, -2, 16);
        }

        Kit.add(this, Ui.text(c, set.tracked
                ? T.t("The game ticks these as you pick them up. Press one to tick it yourself.")
                : T.t("Press one to tick it off when you pick it up."), 12.5f, Ui.MUTED), -1, -2, 18);
        // Said only while there is one to untick: holding is the one thing here the page does not show by itself.
        boolean byHand = false;
        for (Collectibles.Item it : set.items) if (it.found && !it.auto) { byHand = true; break; }
        if (byHand) Kit.add(this, Ui.text(c, T.t("Hold one you ticked yourself to untick it."), 12.5f, Ui.MUTED), -1, -2, 4);
        if (!set.source.isEmpty()) {
            Kit.add(this, Ui.text(c, T.t("Names and places after: ") + set.source + T.t(". Hints in our own words."), 12, Ui.MUTED), -1, -2, 6);
        }
        if (first == null && !rows.isEmpty()) first = rows.get(0);
        // After a tick the cursor stays where it was; after turning to an act or a filter it stays on that.
        if (focus >= 0 && !rows.isEmpty()) rows.get(Math.min(focus, rows.size() - 1)).requestFocus();
        else if (focus == -2 && chosenAct != null) chosenAct.requestFocus();
        else if (focus == -3 && chosenFilter != null) chosenFilter.requestFocus();
    }

    /**
     * One chapter as a panel: its name, its items as tags and the count across the top, then each item on a line of
     * its own. The pinned one (where the player is) has an ember edge and shows everything it holds; the others
     * follow the filter.
     */
    private View chapter(Context c, Collectibles.Item of, boolean pinned) {
        LinearLayout panel = Kit.column(c);
        panel.setBackground(pinned ? new CollectibleArt.Panel(Ui.EMBER) : new Plate(Plate.ROW));
        panel.setPadding(Ui.dp(14), Ui.dp(11), Ui.dp(14), Ui.dp(6));
        int have = 0, all = 0;
        for (Collectibles.Item x : set.items) if (same(x, of)) { all++; if (x.found) have++; }
        boolean[] dots = new boolean[all];
        int k = 0;
        for (Collectibles.Item x : set.items) if (same(x, of)) dots[k++] = x.found;

        if (pinned) {
            LinearLayout eye = new LinearLayout(c);
            eye.setGravity(Gravity.CENTER_VERTICAL);
            eye.addView(new Kit.Glyph(c, Art.PIN, Ui.EMBER), new LinearLayout.LayoutParams(Ui.dp(12), Ui.dp(12)));
            TextView where = Ui.eyebrow(c, T.t("You are here") + (of.act > 0 ? "  ·  " + T.t("Act ") + of.act : ""), Ui.EMBER);
            where.setPadding(Ui.dp(6), 0, 0, 0);
            eye.addView(where);
            panel.addView(eye);
        }
        LinearLayout h = new LinearLayout(c);
        h.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = pinned ? Ui.display(c, of.chapterName, Ui.locust ? 15 : 18, Ui.TEXT) : Ui.medium(c, of.chapterName, 15.5f, Ui.TEXT);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
        h.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        CollectibleArt.Pips pp = new CollectibleArt.Pips(c);
        pp.set(dots);
        h.addView(pp, new LinearLayout.LayoutParams(-2, Ui.dp(pinned ? 15 : 13)));
        TextView n = Ui.medium(c, have + " / " + all, 13.5f, have == all ? Ui.OK : pinned ? Ui.EMBER : Ui.SECOND);
        n.setPadding(Ui.dp(10), 0, 0, 0);
        h.addView(n);
        Kit.add(panel, h, -1, -2, pinned ? 6 : 0);

        boolean any = false;
        for (Collectibles.Item it : set.items) {
            if (!same(it, of)) continue;
            if (!pinned && missingOnly && it.found) continue;
            View line = new View(c);
            line.setBackgroundColor(0x1FFFFFFF);
            Kit.add(panel, line, -1, Math.max(1, Ui.dp(1) / 2), any ? 0 : 9);
            View row = row(c, it);
            panel.addView(row);
            rows.add(row);
            any = true;
        }
        return panel;
    }

    /** Where a found item's text is shown. The launcher sets one (upper screen or a dialog); without, a page over this window. */
    interface Reader {
        /** Shows it. True when it stays up somewhere else (the upper screen) and the row should offer Close. */
        boolean open(Collectibles.Item it, CollectibleLore.Entry e);
        void close();
    }
    Reader reader;
    /** The item whose text is up on the upper screen (its key), or null. */
    private String reading;

    private View row(Context c, final Collectibles.Item it) {
        // What the game's War Journal says about it, read from the player's own game files; only once it is found.
        final CollectibleLore.Entry lore = CollectibleLore.of(c, game, it);
        final LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(2), Ui.dp(9), Ui.dp(2), Ui.dp(9));
        row.setMinimumHeight(Ui.dp(52));
        row.addView(new CollectibleArt.Tick(c, it.found), new LinearLayout.LayoutParams(Ui.dp(26), Ui.dp(28)));

        LinearLayout words = Kit.column(c);
        words.setPadding(Ui.dp(12), 0, Ui.dp(8), 0);
        words.addView(Ui.medium(c, it.name, 15, it.found && lore == null ? Ui.SECOND : Ui.TEXT));
        TextView area = Ui.text(c, it.area, 13.5f, it.found ? Ui.MUTED : Ui.SECOND);
        area.setPadding(0, Ui.dp(2), 0, 0);
        words.addView(area);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));

        final boolean open = lore != null && it.key.equals(reading);
        if (lore != null) {
            // A found one with something to read says so, as a small paper-coloured plate.
            TextView read = Ui.eyebrow(c, open ? T.t("Close") : T.t("Read"), open ? Ui.TEXT : CollectiblePage.INK);
            android.graphics.drawable.GradientDrawable plate = new android.graphics.drawable.GradientDrawable();
            plate.setColor(open ? 0x33FFFFFF : 0xFFDCCFAE); plate.setCornerRadius(Ui.dp(2));
            read.setBackground(plate);
            read.setPadding(Ui.dp(9), Ui.dp(5), Ui.dp(9), Ui.dp(5));
            row.addView(read);
            Ui.margins(read, 0, 0, 8, 0);
        }
        TextView badge = Ui.medium(c, (it.key.startsWith("T") ? T.t("Tag ") : "#") + it.num, 12.5f, it.found ? Ui.MUTED : Ui.SECOND);
        badge.setBackground(new Plate(Plate.SECONDARY).cut(4));
        badge.setPadding(Ui.dp(9), Ui.dp(4), Ui.dp(9), Ui.dp(5));
        row.addView(badge);
        row.setAlpha(it.found && lore == null ? 0.7f : 1f);
        row.setContentDescription(it.name + ", " + it.chapterName + ", " + it.area + ", " + (it.found ? T.t("found") : T.t("missing"))
                + (lore != null ? ", " + T.t("press to read it") : ""));
        Kit.pressable(row);
        row.setOnClickListener(v -> {
            // A found one with something to read opens it, whoever ticked it: the game or the player. One ticked by hand
            // is unticked by holding it (below).
            if (lore != null) {
                int at = rows.indexOf(row);
                if (open) { reading = null; if (reader != null) reader.close(); build(at); return; }
                if (reader == null) { CollectiblePage.over(this, it, lore); return; }
                boolean stays = reader.open(it, lore);
                reading = stays ? it.key : null;
                if (stays) build(at);
                return;
            }
            if (it.auto) {
                android.widget.Toast.makeText(c, T.t("The game recorded this one."), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            int at = rows.indexOf(row);
            Collectibles.mark(c, game, set, it, !it.found);
            build(at);
        });
        // Held (a finger, or A on a controller): one the player ticked is unticked again, whether or not it has text
        // to read. A stray touch ticked one with text, and its press then only ever opened the page (seen on a
        // device, 2026-12-22). One the game itself reported stays; one not found yet is left to the press.
        row.setOnLongClickListener(v -> {
            if (!it.found) return false;
            if (it.auto) {
                android.widget.Toast.makeText(c, T.t("The game recorded this one."), android.widget.Toast.LENGTH_SHORT).show();
                return true;
            }
            int at = rows.indexOf(row);
            if (open) { reading = null; if (reader != null) reader.close(); }
            Collectibles.mark(c, game, set, it, false);
            build(at);
            return true;
        });
        return row;
    }
}
