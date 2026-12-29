// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import org.emergencenative.host.PadMap;
import org.emergencenative.host.QuickBinds;

/**
 * Settings > In game > Buttons: which of the player's buttons presses each of the game's (owner, 2026-12-27). A row
 * for each of the twelve game buttons shows what presses it now; choosing a row takes the next button pressed. One of
 * the pad's own buttons changes places with the one that had the job, so nothing is ever left without a button; a
 * back paddle is added on top. The game gets the choice as a launch extra (Games.hosted) and translates
 * (host: PadMap, PadRemap). The launcher's own menus keep the pad as it is.
 */
final class ButtonsPage extends Screens.Screen {
    /** What the last change did, shown until the page is left. */
    private String note;

    ButtonsPage(MainActivity a) { super(a); }
    @Override Screens.Screen fresh() { ButtonsPage p = new ButtonsPage(a); p.note = note; return p; }
    @Override void scene(BreachView b) { b.scene(0.97f, 1.1f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

    static PadMap map(Context c) { return PadMap.parse(Prefs.get(c).getString(Prefs.PAD_MAP, null)); }

    private void save(PadMap m) {
        if (m.isStandard()) Prefs.get(a).edit().remove(Prefs.PAD_MAP).apply();
        else Prefs.get(a).edit().putString(Prefs.PAD_MAP, m.toString()).apply();
    }

    /** The settings row's line: how things stand. */
    static String line(Context c) {
        int n = map(c).changed();
        return n == 0 ? T.t("Put any of the games' buttons on another button, a trigger or a back paddle")
                : n == 1 ? T.t("1 button changed") : String.format(T.t("%d buttons changed"), n);
    }

    private static String name(int button) { return QuickKeysPage.name(PadMap.key(button)); }

    /** "B", "A and Left paddle". */
    private static String names(int[] ids) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < ids.length; i++) {
            if (i > 0) s.append(i == ids.length - 1 ? T.t(" and ") : ", ");
            s.append(QuickKeysPage.name(ids[i]));
        }
        return s.toString();
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        SettingsHub.measure(a, col);
        col.addView(header(T.t("In game"), T.t("Buttons")));
        Kit.add(col, Ui.text(a.ui, T.t("Each row is one of the games' buttons, with the button that presses it. Choose a row, then press the button you want there. Used from the next start of a game."), 14.5f, Ui.SECOND), -1, -2, 14);
        if (note != null) Kit.add(col, Ui.medium(a.ui, note, 14.5f, Ui.EMBER), -1, -2, 8);
        final PadMap m = map(a);
        for (int i = 0; i < PadMap.SIZE; i++) {
            final int button = i;
            int[] from = m.sources(button);
            boolean own = from.length == 1 && from[0] == PadMap.key(button);
            LinearLayout row = Kit.row(a.ui, null, name(button), own ? null : String.format(T.t("Pressed with %s"), names(from)), null, v -> listen(button));
            LinearLayout keys = new LinearLayout(a.ui);
            keys.setGravity(Gravity.CENTER_VERTICAL);
            for (int k = 0; k < from.length; k++) {
                View art = QuickKeysCard.key(a.ui, from[k], Ui.dp(24));
                keys.addView(art);
                if (k > 0) Ui.margins(art, 6, 0, 0, 0);
            }
            row.addView(keys, row.getChildCount() - 1);   // before the chevron
            Ui.margins(keys, 14, 0, 12, 0);
            row.setContentDescription(name(button) + ", " + String.format(T.t("Pressed with %s"), names(from)));
            Kit.add(col, row, -1, -2, i == 0 ? 14 : i % 4 == 0 || i == PadMap.START ? 14 : 7);
            if (i == 0) focus = row;
        }
        Kit.add(col, Kit.row(a.ui, null, T.t("Swap A with B, and X with Y"), T.t("For a pad whose letters sit the other way round"), null, v -> {
            save(m.facesSwapped());
            note = null;
            a.refresh();
        }), -1, -2, 16);
        if (!m.isStandard())
            Kit.add(col, Kit.row(a.ui, null, T.t("Back to standard"), T.t("Every button presses its own, and added buttons are taken off"), null, v -> {
                Prefs.get(a).edit().remove(Prefs.PAD_MAP).apply();
                note = null;
                a.refresh();
            }), -1, -2, 7);
        Kit.add(col, Ui.text(a.ui, T.t("The sticks and the D-pad stay as they are, and so do these menus. A back paddle is added to the button's own. It works when your device or controller sends it as a button of its own."),
                13.5f, Ui.MUTED), -1, -2, 12);
        Ui.stagger(col, 30);
        return s[0];
    }

    private void listen(int button) {
        note = null;
        a.listen = new Listen(button);
        a.listen.open();
    }

    private final class Listen extends PadListen {
        private final int button;
        Listen(int button) { super(ButtonsPage.this.a); this.button = button; }

        @Override String title() { return String.format(T.t("Button for %s"), name(button)); }
        @Override String hint() { return T.t("A button, a trigger or a back paddle."); }

        @Override boolean answer(int id) {
            if (id == 0) return false;
            PadMap had = map(a), next = had.with(button, id);
            if (next == null) {
                say(QuickBinds.reserved(id) ? T.t("Home and Back can't be used. Press another button.")
                        : !PadMap.allowed(id) ? T.t("The sticks and the D-pad stay as they are. Press a button, a trigger or a back paddle.")
                        : T.t("That is one added button too many. Go back to standard first."));
                return false;
            }
            int own = PadMap.index(id);
            if (next != had) {
                if (own < 0) note = String.format(T.t("%s now presses %s as well."), QuickKeysPage.name(id), name(button));
                else {
                    // The button that pressed this one until now took the newcomer's old job.
                    int moved = had.to(own);
                    int[] other = next.sources(moved);
                    note = String.format(T.t("%s now presses %s, and %s presses %s."), QuickKeysPage.name(id), name(button), QuickKeysPage.name(other[0]), name(moved));
                }
            }
            save(next);
            a.closeDialog();
            a.refresh();
            return true;
        }
    }
}
