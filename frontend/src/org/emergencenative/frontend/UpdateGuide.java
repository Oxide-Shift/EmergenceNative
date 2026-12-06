// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The title update a game needs: what it is, where the player's own copy comes from, and a check that tells
 * them straight away whether the file they have is the right one. Nothing is downloaded and nothing is copied.
 */
final class UpdateGuide extends Screens.Screen {
    private final Games.Game g;
    private final Install.TitleUpdate tu;

    UpdateGuide(MainActivity a, Games.Game g) { super(a); this.g = g; tu = Install.titleUpdate(g); }

    @Override Screens.Screen fresh() { return new UpdateGuide(a, g); }
    @Override void scene(BreachView b) {
        if (a.wide) b.scene(0.3f, 1.06f, 150, 0.6f, 0.6f, g.kind, g.tint);
        else b.scene(0.5f, 1.05f, 120, 0.5f, 0f, g.kind, g.tint);
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        col.addView(header(g.title.replace(":", ""), tu == null ? T.t("Title update") : tu.name));
        if (tu == null) {
            Kit.add(col, Ui.text(a.ui, T.t("This game needs no title update in this version."), 16, Ui.SECOND), -2, -2, 22);
            return s[0];
        }

        LinearLayout left = Kit.column(a.ui);
        left.setPadding(0, Ui.dp(16), 0, 0);
        left.addView(Ui.eyebrow(a.ui, T.t("Version ") + tu.version.replace(".", " "), Ui.WARN));
        Kit.add(left, Ui.display(a.ui, T.t("The last patch"), Ui.locust ? 22 : 28, Ui.TEXT), -2, -2, 8);
        TextView body = Ui.text(a.ui, T.t("The game's final official update. Emergence Native is built for exactly this version of the game, so it needs this file and no other. Provide your own copy."), 15.5f, Ui.SECOND);
        Kit.add(left, body, -1, -2, 10);
        Kit.add(left, Ui.text(a.ui, T.t("It is not included, and Emergence Native does not download it."), 14, Ui.MUTED), -1, -2, 10);

        LinearLayout file = Kit.column(a.ui);
        file.setBackground(new Plate(Plate.ROW).accent(Ui.WARN));
        file.setSelected(true);
        file.setPadding(Ui.dp(18), Ui.dp(13), Ui.dp(16), Ui.dp(14));
        file.addView(Ui.eyebrow(a.ui, T.t("The file"), Ui.WARN));
        TextView name = Ui.medium(a.ui, tu.file, 14, Ui.TEXT);
        name.setTypeface(android.graphics.Typeface.MONOSPACE);
        name.setPadding(0, Ui.dp(6), 0, 0);
        file.addView(name);
        TextView facts = Ui.text(a.ui, String.format(java.util.Locale.US, T.t("%.1f MB   ·   fingerprint %s…%s"), tu.bytes / 1048576.0,
                tu.sha256.substring(0, 6), tu.sha256.substring(tu.sha256.length() - 6)), 13, Ui.MUTED);
        facts.setPadding(0, Ui.dp(4), 0, 0);
        file.addView(facts);
        Kit.add(left, file, -1, -2, 16);

        LinearLayout right = Kit.column(a.ui);
        right.setClipChildren(false);
        // Wording rule: the player provides this file themselves; nothing here says or hints where it comes from.
        String[][] steps = {
                {T.t("Provide your own copy"), T.t("This exact file, complete and unchanged. Check my file confirms it is the right one")},
                {T.t("Put it with your game files"), T.t("Same folder as your extracted game, with the file name unchanged")},
                {T.t("Choose that folder in Set up"), T.t("The file is checked before anything is copied")}};
        for (int i = 0; i < steps.length; i++) Kit.add(right, step(i, steps[i][0], steps[i][1]), -1, -2, i == 0 ? 0 : 6);
        View check = Kit.button(a.ui, T.t("Check my file"), Plate.PRIMARY, v -> a.pickFile(this::check));
        Kit.add(right, check, -1, -2, 12);
        focus = check;

        Kit.add(col, Kit.split(a.ui, a.wide, left, 1.1f, right, 1f, 44), -1, -2, 10);
        return s[0];
    }

    private void check(final android.net.Uri picked) {
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            final String wrong = Install.mismatch(app, picked, tu);
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (wrong == null) Screens.info(a, T.t("That is the one"), T.t("This file is ") + tu.name + T.t(" for ") + g.title.replace(":", "")
                        + T.t(", complete and unchanged. Keep it in the folder with your game files and choose that folder in Set up."));
                else Screens.info(a, T.t("Not this file"), wrong);
            });
        }, "tu-check").start();
    }

    private View step(int i, String title, String sub) {
        LinearLayout r = new LinearLayout(a.ui);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(new Plate(Plate.ROW));
        r.setPadding(Ui.dp(18), Ui.dp(9), Ui.dp(16), Ui.dp(10));
        r.addView(Ui.display(a.ui, "0" + (i + 1), 15, Ui.ACCENT_TEXT), new LinearLayout.LayoutParams(Ui.dp(40), -2));
        LinearLayout c = Kit.column(a.ui);
        c.addView(Ui.medium(a.ui, title, 15.5f, Ui.TEXT));
        TextView s = Ui.text(a.ui, sub, 13, Ui.MUTED);
        s.setPadding(0, Ui.dp(2), 0, 0);
        c.addView(s);
        r.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }
}
