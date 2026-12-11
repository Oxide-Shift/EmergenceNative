// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The collectibles readout the lower screen raises at a touch (owner, 2026-12-10: "totally reimagine the tab pop
 * up"). Not a card with a picture on it but an open readout on a cut iron panel: the count in the display face on
 * the left, where the player is on the right, the rail of every item in the game across the middle (crimson where
 * found, ember under the chapter in play), and along the bottom the next one to look for with its hint. A touch
 * anywhere on it opens the dossier. {@link #play} runs its arrival: the rail runs in from the left and the bottom
 * line slides in after it.
 */
final class CollectibleCard extends LinearLayout {
    private final CollectibleArt.Rail rail;
    private final View next;

    /** What the readout says, worked out from the list once. */
    static final class Facts {
        int found, total;
        String hereName = "";
        int hereAct, hereHave, hereAll;
        Collectibles.Item next;

        static Facts of(Collectibles.Set s) {
            Facts f = new Facts();
            f.found = s.found; f.total = s.items.size();
            for (Collectibles.Item it : s.items) {
                if (!s.here(it)) continue;
                if (f.hereName.isEmpty()) { f.hereName = it.chapterName; f.hereAct = it.act; }
                f.hereAll++;
                if (it.found) f.hereHave++;
                else if (f.next == null) f.next = it;
            }
            if (f.next == null) for (Collectibles.Item it : s.items) if (!it.found) { f.next = it; break; }
            if (s.hereChapter > 0 && f.hereName.isEmpty()) { f.hereName = T.t("Chapter ") + s.hereChapter; f.hereAct = s.hereAct; }
            return f;
        }
    }

    CollectibleCard(Context c, Collectibles.Set s, OnClickListener open) {
        super(c);
        Facts f = Facts.of(s);
        setOrientation(VERTICAL);
        setBackground(new CollectibleArt.Panel(Ui.BLOOD_HOT));
        setPadding(Ui.dp(18), Ui.dp(12), Ui.dp(16), Ui.dp(12));
        boolean here = !f.hereName.isEmpty();
        int left = f.total - f.found;

        // The count, large, and what it is out of; across from it, where the player is.
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.BOTTOM);
        TextView big = Ui.display(c, String.valueOf(f.found), Ui.locust ? 30 : 34, Ui.TEXT);
        big.setIncludeFontPadding(false);
        top.addView(big);
        LinearLayout of = Kit.column(c);
        of.setPadding(Ui.dp(10), 0, 0, Ui.dp(2));
        of.addView(Ui.medium(c, "/ " + f.total, 15, Ui.SECOND));
        TextView what = Ui.eyebrow(c, T.t("Collectibles"), Ui.MUTED);
        what.setSingleLine(true);
        what.setPadding(0, Ui.dp(2), 0, 0);
        of.addView(what);
        top.addView(of, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout at = Kit.column(c);
        at.setGravity(Gravity.END);
        LinearLayout eye = new LinearLayout(c);
        eye.setGravity(Gravity.CENTER_VERTICAL);
        if (here) eye.addView(new Kit.Glyph(c, Art.PIN, Ui.EMBER), new LinearLayout.LayoutParams(Ui.dp(12), Ui.dp(12)));
        TextView eyebrow = Ui.eyebrow(c, here ? T.t("You are here") + (f.hereAct > 0 ? "  ·  " + T.t("Act ") + f.hereAct : "")
                : left == 0 ? T.t("Complete") : T.t("Still to find"), here ? Ui.EMBER : Ui.ACCENT_TEXT);
        eyebrow.setPadding(here ? Ui.dp(6) : 0, 0, 0, 0);
        eye.addView(eyebrow);
        at.addView(eye, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout where = new LinearLayout(c);
        where.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.display(c, here ? f.hereName : left == 0 ? T.t("All found") : String.valueOf(left), Ui.locust ? 14 : 17, Ui.TEXT);
        name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END);
        where.addView(name);
        if (here && f.hereAll > 0) {
            TextView n = Ui.medium(c, f.hereHave + " / " + f.hereAll, 13.5f, f.hereHave == f.hereAll ? Ui.OK : Ui.EMBER);
            n.setPadding(Ui.dp(10), 0, 0, 0);
            where.addView(n);
        }
        Kit.add(at, where, -2, -2, 5);
        top.addView(at);
        addView(top);

        rail = new CollectibleArt.Rail(c, 20);
        rail.set(s);
        Kit.add(this, rail, -1, -2, 10);

        // Along the bottom: the next one to look for, and the way into the dossier.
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
        TextView openWord = Ui.eyebrow(c, T.t("Open"), Ui.SECOND);
        openWord.setPadding(Ui.dp(12), 0, Ui.dp(6), 0);
        nx.addView(openWord);
        nx.addView(new Kit.Glyph(c, Art.CHEVRON, Ui.SECOND), new LinearLayout.LayoutParams(Ui.dp(14), Ui.dp(14)));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, 0, 1);
        np.topMargin = Ui.dp(6);
        addView(nx, np);
        next = nx;

        Kit.pressable(this);
        setOnClickListener(open);
        setContentDescription(T.t("Collectibles") + ", " + f.found + T.t(" of ") + f.total + T.t(" found")
                + (here ? ", " + f.hereName : "") + (f.next != null ? ", " + T.t("next: ") + f.next.name : ""));
    }

    /** Its arrival, once the readout itself has started to rise. */
    void play(long delay) {
        rail.play(delay + 160);
        if (!Ui.still()) {
            next.animate().cancel();
            next.setAlpha(0f); next.setTranslationX(Ui.dpf(18));
            next.animate().alpha(1f).translationX(0).setStartDelay(Ui.ms(delay + 520)).setDuration(Ui.ms(420)).setInterpolator(Ui.OUT).start();
        }
    }
}
