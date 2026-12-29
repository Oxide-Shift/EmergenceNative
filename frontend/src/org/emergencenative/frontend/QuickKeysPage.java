// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import org.emergencenative.host.QuickBinds;

/**
 * Settings > In game > Quick keys: which button is held, and which four go with it (owner, 2026-12-26: "we should
 * allow for rebinding ... We should allow them to use backpaddles if they have them"). Each row opens a dialog that
 * takes the next button pressed on the pad. The game gets the choice as a launch extra (Games.play).
 */
final class QuickKeysPage extends Screens.Screen {
    /** What the last change did to another key, shown until the page is left. */
    private String note;

    QuickKeysPage(MainActivity a) { super(a); }
    @Override Screens.Screen fresh() { QuickKeysPage p = new QuickKeysPage(a); p.note = note; return p; }
    @Override void scene(BreachView b) { b.scene(0.97f, 1.1f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

    static QuickBinds binds(Context c) { return QuickBinds.parse(Prefs.get(c).getString(Prefs.QUICK_KEYS, null)); }

    // ---- names ----

    static String title(int role) {
        switch (role) {
            case QuickBinds.HOLD: return T.t("Hold button");
            case QuickBinds.BRIGHT_UP: return T.t("Brightness up");
            case QuickBinds.BRIGHT_DOWN: return T.t("Brightness down");
            case QuickBinds.VOLUME_UP: return T.t("Volume up");
            default: return T.t("Volume down");
        }
    }

    private static final String[] WAYS = {"\u2191", "\u2193", "\u2190", "\u2192"};

    /**
     * The Odin 3's two back paddles come as C and Z. Its left one is C (owner's Odin 3, 2026-12-26); Z is the other.
     * -1 the left, 1 the right, 0 not a paddle we know by name.
     */
    private static int paddle(int id) {
        if (android.os.Build.MODEL == null || !android.os.Build.MODEL.startsWith("Odin3")) return 0;
        return id == KeyEvent.KEYCODE_BUTTON_C ? -1 : id == KeyEvent.KEYCODE_BUTTON_Z ? 1 : 0;
    }

    /** An input as words use it: "Select", "RB", "RS" and an arrow. A button without a name of its own shows its number. */
    static String name(int id) {
        int bit = QuickBinds.bit(id);
        if (bit >= 0 && bit < 12) return (bit < 4 ? "LS" : bit < 8 ? "RS" : T.t("D-pad")) + " " + WAYS[bit % 4];
        if (id == KeyEvent.KEYCODE_BUTTON_SELECT) return "Select";
        if (id == KeyEvent.KEYCODE_BUTTON_START) return "Start";
        if (paddle(id) != 0) return paddle(id) < 0 ? T.t("Left paddle") : T.t("Right paddle");
        String cap = cap(id);
        // C and Z are what some handhelds send for their back buttons; a letter alone says too little in a sentence.
        return cap.startsWith("#") || id == KeyEvent.KEYCODE_BUTTON_C || id == KeyEvent.KEYCODE_BUTTON_Z ? T.t("Button") + " " + cap : cap;
    }

    /** The letters on the drawn button. */
    static String cap(int id) {
        if (paddle(id) != 0) return paddle(id) < 0 ? "BACK L" : "BACK R";
        switch (id) {
            case KeyEvent.KEYCODE_BUTTON_L1: return "LB";
            case KeyEvent.KEYCODE_BUTTON_R1: return "RB";
            case KeyEvent.KEYCODE_BUTTON_L2: return "LT";
            case KeyEvent.KEYCODE_BUTTON_R2: return "RT";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "L3";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "R3";
        }
        if (id >= QuickBinds.SCAN) {
            int scan = id - QuickBinds.SCAN;
            return scan >= 183 && scan <= 194 ? "F" + (scan - 170) : "#" + scan;   // F13 to F24, which Android did not name before 16
        }
        if (id >= KeyEvent.KEYCODE_BUTTON_1 && id <= KeyEvent.KEYCODE_BUTTON_16) return "#" + (id - KeyEvent.KEYCODE_BUTTON_1 + 1);
        String s = KeyEvent.keyCodeToString(id);   // KEYCODE_BUTTON_SELECT, KEYCODE_F1; a bare number for one it does not know
        if (s.startsWith("KEYCODE_")) s = s.substring(8);
        if (s.startsWith("BUTTON_")) s = s.substring(7);
        s = s.replace('_', ' ');
        return s.length() > 8 ? s.substring(0, 8).trim() : s;
    }

    /** The settings row's line: what the quick keys are now. */
    static String line(Context c) {
        QuickBinds b = binds(c);
        if (b.isStandard()) return T.t("Hold Select in a game: right stick for brightness, bumpers for volume");
        return String.format(T.t("Hold %s in a game. Brightness: %s. Volume: %s"), name(b.get(QuickBinds.HOLD)),
                name(b.get(QuickBinds.BRIGHT_UP)) + " / " + name(b.get(QuickBinds.BRIGHT_DOWN)),
                name(b.get(QuickBinds.VOLUME_UP)) + " / " + name(b.get(QuickBinds.VOLUME_DOWN)));
    }

    // ---- the page ----

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        SettingsHub.measure(a, col);
        col.addView(header(T.t("In game"), T.t("Quick keys")));
        Kit.add(col, Ui.text(a.ui, T.t("Choose your own buttons. Used from the next start of a game."), 14.5f, Ui.SECOND), -1, -2, 14);
        if (note != null) Kit.add(col, Ui.medium(a.ui, note, 14.5f, Ui.EMBER), -1, -2, 8);
        QuickBinds b = binds(a);
        for (int i = 0; i < QuickBinds.ROLES; i++) {
            final int role = i;
            LinearLayout row = Kit.row(a.ui, null, title(role), role != QuickBinds.HOLD ? null
                    : T.t("Keep it pressed, then use one of the four below. A short press on its own still goes to the game"), null, v -> listen(role));
            View art = QuickKeysCard.key(a.ui, b.get(role), Ui.dp(24));
            row.addView(art, row.getChildCount() - 1);   // before the chevron
            Ui.margins(art, 14, 0, 12, 0);
            row.setContentDescription(title(role) + ", " + name(b.get(role)));
            Kit.add(col, row, -1, -2, role == 0 ? 14 : 7);
            if (role == 0) focus = row;
        }
        Kit.add(col, Ui.text(a.ui, T.t("Back paddles work when your device or controller sends them as buttons of their own. Some have a setting for that. A paddle set to copy another button, such as A, looks the same as that button here."),
                13.5f, Ui.MUTED), -1, -2, 12);
        if (!b.isStandard())
            Kit.add(col, Kit.row(a.ui, null, T.t("Back to standard"), T.t("Select, the right stick and the bumpers"), null, v -> {
                Prefs.get(a).edit().remove(Prefs.QUICK_KEYS).apply();
                note = null;
                a.refresh();
            }), -1, -2, 12);
        Ui.stagger(col, 30);
        return s[0];
    }

    private void listen(int role) {
        note = null;
        a.listen = new Listen(role);
        a.listen.open();
    }

    /** The dialog that takes the next button (PadListen), for one of the five. */
    private final class Listen extends PadListen {
        private final int role;
        Listen(int role) { super(QuickKeysPage.this.a); this.role = role; }

        @Override String title() { return QuickKeysPage.title(role); }
        @Override String hint() {
            return role == QuickBinds.HOLD ? T.t("A button or a back paddle.") : T.t("A button, a back paddle, the D-pad, a trigger or a stick push.");
        }

        /** True when it was one the player may have here. */
        @Override boolean answer(int id) {
            if (id == 0) return false;
            QuickBinds had = binds(a), next = had.with(role, id);
            if (next == null) {
                say(QuickBinds.reserved(id) ? T.t("Home and Back can't be used. Press another button.")
                        : !QuickBinds.allowed(role, id) ? T.t("This one has to be a button or a back paddle.")
                        : T.t("That is the hold button. Choose another hold button first."));
                return false;
            }
            int other = had.role(id);
            if (other >= 0 && other != role) note = String.format(T.t("%s was in use, so %s is now %s."), name(id), QuickKeysPage.title(other), name(next.get(other)));
            if (next.isStandard()) Prefs.get(a).edit().remove(Prefs.QUICK_KEYS).apply();
            else Prefs.get(a).edit().putString(Prefs.QUICK_KEYS, next.toString()).apply();
            a.closeDialog();
            a.refresh();
            return true;
        }
    }
}
