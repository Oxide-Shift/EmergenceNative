// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.Date;

/**
 * Saves and backups, for every game in one place.
 *
 * Top: where backups go (one folder, chosen once), whether they happen by themselves, and Back up now.
 * Middle: a row per game: how many saves it has handed over, and Bring in / Take out.
 * Bottom: the profile (name, settings, achievement progress), backed up beside the saves but apart from them.
 *
 * Nothing here blocks: copying runs on the saves thread and reports back with a short message.
 */
final class SavesScreen extends Screens.Screen {
    SavesScreen(MainActivity a) { super(a); }

    @Override Screens.Screen fresh() { return new SavesScreen(a); }
    @Override void scene(BreachView b) { b.scene(0.6f, 1.14f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        col.addView(header(T.t("Storage"), T.t("Saves")));

        LinearLayout one = Kit.column(a.ui), two = Kit.column(a.ui);
        one.setClipChildren(false); two.setClipChildren(false);

        // ---- Backups ----
        one.addView(Ui.eyebrow(a.ui, T.t("Backups"), Ui.ACCENT_TEXT));
        final String where = Saves.treeName(a);
        View folder = Kit.row(a.ui, Art.STORAGE, T.t("Backup folder"), where == null
                        ? T.t("Pick a folder once. Every save and autosave is copied there, on this device or a card")
                        : T.t("Every save and autosave is copied here a few seconds after the game writes it"),
                where == null ? T.t("Choose") : where, v -> a.pickTree(this::chosen));
        folder.setTag("tour:backup");
        Kit.add(one, folder, -1, -2, 8);
        focus = folder;
        if (where != null) {
            // The line under the switch says what the switch is doing now (it used to read "Off: ..." while on).
            boolean auto = Prefs.get(a).getBoolean(Prefs.BACKUP_AUTO, true);
            Kit.add(one, Kit.toggle(a.ui, T.t("Back up automatically"), auto ? T.t("On: each save is copied a few seconds after the game writes it")
                    : T.t("Off: only when you press Back up now"), Prefs.BACKUP_AUTO, true, a::refresh), -1, -2, 6);
            long last = Prefs.get(a).getLong(Prefs.BACKUP_LAST, 0);
            Kit.add(one, Kit.row(a.ui, null, T.t("Back up now"), last == 0 ? T.t("Nothing has been backed up yet")
                            : T.t("Last backup ") + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(last)), null,
                    v -> { say(T.t("Backing up...")); Saves.backupAll(a, n -> { say(n < 0 ? T.t("The backup folder could not be written. Choose it again.")
                            : n == 0 ? T.t("Everything was already backed up.") : T.t("Backed up ") + n + (n == 1 ? " file." : " files.")); if (!a.isFinishing()) a.refresh(); }); }), -1, -2, 6);
            Kit.add(one, Ui.text(a.ui, T.t("In that folder: ") + Saves.ROOT + T.t(" > Saves holds each game's newest saves and one copy a day for the last week, laid out the way Xbox 360 emulators keep them. Profile sits beside it."), 13.5f, Ui.MUTED), -1, -2, 12);
        }

        // ---- Profile ----
        Kit.add(one, Ui.eyebrow(a.ui, T.t("Profile"), Ui.ACCENT_TEXT), -2, -2, 22);
        Kit.add(one, Kit.row(a.ui, Art.PERSON, T.t("Back up my profile"), T.t("Your name, settings and achievement progress. Kept apart from saves so saves stay emulator-ready"),
                null, v -> { if (needFolder()) return; say(T.t("Backing up...")); Saves.backupAll(a, n -> say(n < 0 ? T.t("The backup folder could not be written.") : T.t("Profile and saves backed up."))); }), -1, -2, 8);
        Kit.add(one, Kit.row(a.ui, null, T.t("Restore my profile"), T.t("Reads it back from the backup folder: a new device is yours again in one press"), null, v -> restore()), -1, -2, 6);

        // ---- Each game ----
        two.addView(Ui.eyebrow(a.ui, T.t("Your games"), Ui.ACCENT_TEXT));
        boolean firstGame = true;
        for (final Games.Game g : Games.ALL) {
            Saves.Info i = Saves.info(a, g);
            Games.Status st = a.games.status(g);
            boolean here = st.state != Games.State.COMING && st.state != Games.State.DISABLED;
            String sub = i.saves > 0 ? i.saves + (i.saves == 1 ? " save, " : " saves, ") + Games.size(i.bytes)
                    + (i.newest > 0 ? T.t(", newest ") + DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(i.newest)) : "")
                    : here ? T.t("No saves handed over yet. They appear after the game has been played") : T.t("Not in this version yet. Saves can already be brought in and wait for it");
            if (i.waiting > 0) sub += ". " + i.waiting + (i.waiting == 1 ? T.t(" save is") : T.t(" saves are")) + T.t(" waiting to go in at the next start");
            LinearLayout r = Kit.row(a.ui, null, g.title, sub, null, v -> options(g));
            Kit.add(two, r, -1, -2, firstGame ? 8 : 6);
            if (firstGame) r.setTag("tour:gamesaves");
            firstGame = false;
        }
        // On its own plate: on one screen this paragraph sits over the brightest part of the artwork.
        TextView how = Ui.text(a.ui, T.t("Bring in: point at another emulator's content folder, or any folder holding the game's saves (save files copied off a console count too), and they are found for you. Take out: a folder you can drop into another emulator's content > profile folder. It is made for emulators; a real console will not accept it. Your current saves are never deleted by either. Android does not let any app use the very top of storage or the Download folder itself: pick or make a folder inside."), 13.5f, Ui.SECOND);
        how.setBackground(new Plate(Plate.ROW));
        how.setPadding(Ui.dp(18), Ui.dp(14), Ui.dp(18), Ui.dp(14));
        Kit.add(two, how, -1, -2, 12);

        Kit.add(col, Kit.split(a.ui, a.columns, one, 1f, two, 1f, 28), -1, -2, 14);
        return s[0];
    }

    private void say(String text) { if (!a.isFinishing()) Toast.makeText(a, text, Toast.LENGTH_SHORT).show(); }

    private boolean needFolder() {
        if (Saves.tree(a) != null) return false;
        say(T.t("Choose a backup folder first."));
        a.pickTree(this::chosen);
        return true;
    }

    private void chosen(Uri tree) {
        a.backupFolderChosen(tree, () -> { if (!a.isFinishing()) a.refresh(); });
    }

    private void restore() {
        if (needFolder()) return;
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            int n;
            try { n = Saves.profileIn(app); } catch (java.io.IOException | RuntimeException e) { n = -2; }
            final int got = n;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (got == -1) { Screens.info(a, T.t("No profile there"), T.t("The backup folder has no profile in it yet. Back up from the device that has your name and progress, then choose the same folder here.")); return; }
                if (got < 0) { say(T.t("The profile could not be read.")); return; }
                say(T.t("Profile restored."));
                Ui.init(a.ui);
                a.recreate();
            });
        }, "profile-in").start();
    }

    /** One game: bring saves in, take them out. */
    private void options(final Games.Game g) {
        Saves.Info i = Saves.info(a, g);
        LinearLayout p = Screens.panel(a, g.title.replace(":", ""), T.t("Saves"),
                T.t("Bring saves in from another Xbox 360 emulator or a backup, or take this game's saves out to use elsewhere."));
        View in = Kit.button(a.ui, T.t("Bring saves in"), Plate.PRIMARY, v -> { a.closeDialog(); a.pickTree(tree -> bring(g, tree)); });
        Kit.add(p, in, -1, Ui.dp(58), 18);
        TextView out = Kit.button(a.ui, i.saves > 0 ? T.t("Take saves out") : T.t("Take saves out (none yet)"), Plate.SECONDARY, v -> {
            if (Saves.info(a, g).saves == 0) { say(T.t("This game has not handed over any saves yet.")); return; }
            a.closeDialog();
            a.pickTree(tree -> take(g, tree));
        });
        Kit.add(p, out, -1, Ui.dp(54), 10);
        View close = Kit.button(a.ui, T.t("Close"), Plate.GHOST, v -> a.closeDialog());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(12); lp.gravity = Gravity.END;
        p.addView(close, lp);
        a.dialog(p, in);
    }

    private void bring(final Games.Game g, final Uri tree) {
        say(T.t("Looking for saves..."));
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            int n;
            try { n = Saves.importFrom(app, g, tree); } catch (java.io.IOException | RuntimeException e) { n = -1; }
            final int got = n;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (got < 0) Screens.info(a, T.t("Could not read that folder"), T.t("Nothing was changed. Try again, or copy the saves to this device's own storage first."));
                else if (got == 0) Screens.info(a, T.t("No saves found"), T.t("That folder has no ") + g.title + T.t(" saves in it. Look for the emulator's content folder: inside it is a folder per profile, and inside that one named ") + Saves.titleId(g) + T.t(". Any of those three works."));
                else Screens.info(a, got + (got == 1 ? T.t(" save found") : T.t(" saves found")), T.t("They go into ") + g.title + T.t(" the next time it starts. The saves already in the game are kept beside them, and today's backup has them too."));
                a.refresh();
            });
        }, "saves-in").start();
    }

    private void take(final Games.Game g, final Uri tree) {
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            int n;
            try { n = Saves.export(app, g, tree); } catch (java.io.IOException | RuntimeException e) { n = -1; }
            final int got = n;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (got < 0) say(T.t("That folder cannot be written to."));
                else Screens.info(a, T.t("Saves taken out"), T.t("A folder named \"") + g.title.replace(":", "") + T.t(" saves\" is in the place you chose. In another emulator, copy the ") + Saves.titleId(g) + T.t(" folder inside it into content > your profile."));
            });
        }, "saves-out").start();
    }
}
