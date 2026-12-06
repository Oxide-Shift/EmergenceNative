// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Setting a game up is two choices, made one after the other: the game folder, then the title update file.
 *
 *   Set up > Choose disc image or folder (the game) > "Now the title update" > Choose file (the update) > install
 *
 * The update file is checked the moment it is chosen (its fingerprint, in Install.mismatch) and copied into the
 * game's import folder, where the game's install code looks for it beside the folder. A player without the
 * update yet can install the game anyway: it is kept ready, the library says which update it waits for, and
 * "Add title update" asks for just that file later. Every step names the exact update and file.
 *
 * Wording rule: the player provides the update themselves; nothing here says or hints where it comes from.
 */
final class TitleUpdateFlow {
    private TitleUpdateFlow() {}

    /**
     * Step 1: the player's game. Most players keep the disc image (.iso) as it is, so that is the main choice;
     * an extracted folder still works (owner, 2026-12-05: "I can't attach it to my gears 1 iso").
     */
    static void chooseDisc(MainActivity a, Games.Game g) {
        // With file access: look (again, in case a card went in since), then offer what was found.
        if (Finder.allowed() && !Finder.scanning()) { Finder.scan(a, () -> { if (!a.isFinishing()) offerDisc(a, g, 0); }); return; }
        if (Finder.allowed()) { offerDisc(a, g, 0); return; }
        manualDisc(a, g, false);
    }

    /** Found disc images and folders for this game, one at a time: "Is this the one you want to use?" */
    private static void offerDisc(MainActivity a, Games.Game g, int at) {
        java.util.List<Finder.Found> discs = Finder.found(g, Finder.DISC);
        discs.addAll(Finder.found(g, Finder.FOLDER));
        if (at >= discs.size()) { manualDisc(a, g, true); return; }
        final Finder.Found f = discs.get(at);
        LinearLayout p = Screens.panel(a, T.t("Found it"), T.t("Is this your game?"),
                T.t("Emergence Native found the ") + name(g) + " " + Finder.what(f) + T.t(" in:"));
        Kit.add(p, place(a, f), -1, -2, 12);
        Kit.add(p, Ui.text(a.ui, T.t("Is this the one you want to use?") + (discs.size() > 1 ? "  (" + (at + 1) + T.t(" of ") + discs.size() + ")" : ""), 15f, Ui.SECOND), -1, -2, 12);
        LinearLayout row = row(a);
        View other = Kit.button(a.ui, at + 1 < discs.size() ? T.t("Next one") : T.t("Choose another"), Plate.SECONDARY, v -> { a.closeDialog(); offerDisc(a, g, at + 1); });
        View use = Kit.button(a.ui, T.t("Use this one"), Plate.PRIMARY, v -> {
            a.closeDialog();
            // In an archive: unpacked first, then installed with its title update when that was found too.
            if (f.archived()) AutoSetup.installOne(a, g, f); else afterFolder(a, g, f.uri());
        });
        add(row, other, use);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, use);
    }

    /** Choosing by hand: the disc image first, an extracted folder as the alternative, finding as the third. */
    private static void manualDisc(MainActivity a, Games.Game g, boolean looked) {
        LinearLayout p = Screens.panel(a, T.t("Step 1 of 2"), T.t("Your game disc"),
                (looked ? T.t("Nothing for ") + name(g) + T.t(" was found on this device or its microSD card. ") : "")
                        + T.t("Choose your own disc image of ") + name(g) + T.t(" (an .iso file). It is read where it is and never changed."));
        if (!Finder.allowed()) Kit.add(p, Kit.row(a.ui, Art.HELP, T.t("Find it for me"), T.t("Switch on file access once and Emergence Native looks for it"), null, v -> {
            a.closeDialog();
            a.afterFind = () -> chooseDisc(a, g);
            Finder.ask(a);
        }), -1, -2, 14);
        LinearLayout row = row(a);
        View folder = Kit.button(a.ui, T.t("Extracted folder"), Plate.SECONDARY, v -> { a.closeDialog(); a.pickFolder(g); });
        View image = Kit.button(a.ui, T.t("Choose disc image"), Plate.PRIMARY, v -> { a.closeDialog(); a.pickImage(g); });
        add(row, folder, image);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, image);
    }

    /** Where a found file is: the place in small type, the file's name in white. */
    private static View place(MainActivity a, Finder.Found f) {
        LinearLayout box = Kit.column(a.ui);
        box.setBackgroundColor(0xFF0E0B0B);
        box.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(12));
        box.addView(Ui.text(a.ui, f.where, 13, Ui.MUTED));
        String shown = Finder.place(f);
        TextView n = Ui.medium(a.ui, shown.substring(f.where.length()).replaceFirst("^  ›  ", ""), 15, Ui.TEXT);
        n.setPadding(0, Ui.dp(3), 0, 0);
        box.addView(n);
        box.addView(Ui.text(a.ui, Games.size(f.size), 13, Ui.MUTED));
        return box;
    }

    /** A title update was found for this game: offer it before asking for a file. */
    private static boolean offerUpdate(MainActivity a, Games.Game g, Uri folder) {
        java.util.List<Finder.Found> tus = Finder.found(g, Finder.TU);
        tus.removeIf(Finder.Found::archived);   // (one in an archive is used by the found-files setup, which unpacks it)
        if (tus.isEmpty()) return false;
        final Finder.Found f = tus.get(0);
        Install.TitleUpdate tu = Install.titleUpdate(g);
        LinearLayout p = Screens.panel(a, T.t("Step 2 of 2"), T.t("Found your title update"),
                T.t("Emergence Native also found ") + tu.name + T.t(" for ") + name(g) + T.t(" in:"));
        Kit.add(p, place(a, f), -1, -2, 12);
        Kit.add(p, Ui.text(a.ui, T.t("Use it? It is checked before anything is copied."), 15f, Ui.SECOND), -1, -2, 12);
        LinearLayout row = row(a);
        View other = Kit.button(a.ui, T.t("Choose another"), Plate.SECONDARY, v -> { a.closeDialog(); ask(a, g, folder); });
        View use = Kit.button(a.ui, T.t("Use this one"), Plate.PRIMARY, v -> { a.closeDialog(); use(a, g, folder, f.uri()); });
        add(row, other, use);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, use);
        return true;
    }

    /** The game folder was chosen: now the title update, before anything is copied. */
    static void afterFolder(MainActivity a, Games.Game g, Uri folder) {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        if (tu == null) { start(a, g, folder); return; }
        if (folder != null && offerUpdate(a, g, folder)) return;
        ask(a, g, folder);
    }

    /** Asking for the title update file. */
    private static void ask(MainActivity a, Games.Game g, Uri folder) {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        LinearLayout p = Screens.panel(a, T.t("Step 2 of 2"), T.t("Now the title update"),
                name(g) + T.t(" needs this exact title update to play. Choose your copy of the file."));
        Kit.add(p, facts(a, tu), -1, -2, 14);
        LinearLayout row = row(a);
        Kit.add(p, guide(a, g), -1, -2, 10);
        View later = Kit.button(a.ui, T.t("I don't have it yet"), Plate.SECONDARY, v -> { a.closeDialog(); withoutIt(a, g, folder); });
        View choose = Kit.button(a.ui, T.t("Choose file"), Plate.PRIMARY, v -> { a.closeDialog(); pick(a, g, folder); });
        add(row, later, choose);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, choose);
    }

    /** The game is installed and waits for its update: ask for just that file. */
    static void addLater(MainActivity a, Games.Game g) {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        if (tu == null) return;
        if (offerUpdate(a, g, null)) return;   // found on the device: offered first
        LinearLayout p = Screens.panel(a, name(g), T.t("Add ") + tu.name,
                T.t("Your game is installed and ready. Choose your copy of this file to play."));
        Kit.add(p, facts(a, tu), -1, -2, 14);
        LinearLayout row = row(a);
        Kit.add(p, guide(a, g), -1, -2, 10);
        View notNow = Kit.button(a.ui, T.t("Not now"), Plate.SECONDARY, v -> a.closeDialog());
        View choose = Kit.button(a.ui, T.t("Choose file"), Plate.PRIMARY, v -> { a.closeDialog(); pick(a, g, null); });
        add(row, notNow, choose);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, choose);
    }

    /** No update yet: say plainly what happens, and which update the game will wait for. */
    private static void withoutIt(MainActivity a, Games.Game g, Uri folder) {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        LinearLayout p = Screens.panel(a, name(g), T.t("Install the game now"),
                T.t("We'll install your game and keep it ready to go. To play, you'll need ") + tu.name
                        + T.t(". Locate and provide your own copy, then choose Add title update on the game."));
        Kit.add(p, facts(a, tu), -1, -2, 14);
        LinearLayout row = row(a);
        View back = Kit.button(a.ui, T.t("Back"), Plate.SECONDARY, v -> { a.closeDialog(); ask(a, g, folder); });
        View go = Kit.button(a.ui, T.t("Install game"), Plate.PRIMARY, v -> { a.closeDialog(); start(a, g, folder); });
        add(row, back, go);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, go);
    }

    /** The file picker, then the fingerprint check, then the copy into the import folder, then the install. */
    private static void pick(MainActivity a, Games.Game g, Uri folder) {
        a.pickFile(file -> use(a, g, folder, file));
    }

    /** A title update file, picked or found: the fingerprint check, the copy into the import folder, the install. */
    private static void use(MainActivity a, Games.Game g, Uri folder, Uri file) {
        final Install.TitleUpdate tu = Install.titleUpdate(g);
        {
            final android.content.Context app = a.getApplicationContext();
            new Thread(() -> {
                String wrong = Install.mismatch(app, file, tu);
                String failed = null;
                java.io.File imports = imports(app, g);
                if (wrong == null) {
                    try { copy(app, file, imports, tu.file); }
                    catch (java.io.IOException | RuntimeException e) { failed = T.t("The file could not be copied. Check free space and try again."); }
                }
                final String why = wrong != null ? wrong : failed;
                a.runOnUiThread(() -> {
                    if (a.isFinishing()) return;
                    if (why != null) { notThis(a, g, folder, why); return; }
                    // With a folder: the whole game, the update found in the import folder. Without: just the update.
                    start(a, g, folder != null ? folder : Uri.fromFile(imports));
                });
            }, "tu-pick").start();
        }
    }

    /** The chosen file is not the one: say why, and offer to choose again. */
    private static void notThis(MainActivity a, Games.Game g, Uri folder, String why) {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        LinearLayout p = Screens.panel(a, name(g), T.t("Not this file"), why);
        Kit.add(p, facts(a, tu), -1, -2, 14);
        LinearLayout row = row(a);
        View cancel = Kit.button(a.ui, T.t("Cancel"), Plate.SECONDARY, v -> a.closeDialog());
        View again = Kit.button(a.ui, T.t("Choose again"), Plate.PRIMARY, v -> { a.closeDialog(); pick(a, g, folder); });
        add(row, cancel, again);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, again);
    }

    private static void start(MainActivity a, Games.Game g, Uri source) {
        if (source == null) return;   // a design preview: no folder was chosen
        Install.Worker w = Install.worker(g);
        if (w == null) return;
        Install.start(a, g, source, w, false);
        a.go(new InstallScreen(a, g));
    }

    /** Where the game's install code also looks for its title update: beside the game's folder, import/<id>. */
    static java.io.File imports(android.content.Context app, Games.Game g) {
        java.io.File home = Games.home(app, g);
        java.io.File parent = home == null ? null : home.getParentFile();
        return parent == null ? new java.io.File(app.getFilesDir(), "import/" + g.id) : new java.io.File(parent, "import/" + g.id);
    }

    static void copy(android.content.Context app, Uri from, java.io.File dir, String name) throws java.io.IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("cannot create " + dir);
        java.io.File part = new java.io.File(dir, name + ".part"), out = new java.io.File(dir, name);
        try (java.io.InputStream in = app.getContentResolver().openInputStream(from);
             java.io.OutputStream o = new java.io.FileOutputStream(part)) {
            if (in == null) throw new java.io.IOException("unreadable");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
        }
        out.delete();
        if (!part.renameTo(out)) { part.delete(); throw new java.io.IOException("cannot place " + out); }
    }

    /** The update's name, its exact file name and size: what the player looks for. */
    private static View facts(MainActivity a, Install.TitleUpdate tu) {
        LinearLayout box = Kit.column(a.ui);
        box.setBackgroundColor(0xFF0E0B0B);
        box.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(12));
        box.addView(Ui.medium(a.ui, tu.name, 15, Ui.TEXT));
        TextView file = Ui.text(a.ui, tu.file, 13, Ui.SECOND);
        file.setTypeface(Ui.MONO);
        file.setPadding(0, Ui.dp(4), 0, 0);
        box.addView(file);
        box.addView(Ui.text(a.ui, String.format(java.util.Locale.US, "%,d", tu.bytes) + T.t(" bytes"), 13, Ui.MUTED));
        return box;
    }

    /** What a title update is, and a check for a file, one press away (the guide). */
    private static View guide(MainActivity a, Games.Game g) {
        return Kit.row(a.ui, Art.HELP, T.t("What's a title update?"), T.t("And a check for your file"), null, v -> { a.closeDialog(); a.go(new UpdateGuide(a, g)); });
    }

    private static LinearLayout row(MainActivity a) {
        LinearLayout row = new LinearLayout(a.ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        return row;
    }

    /** The first button sits at the leading edge, the rest at the trailing edge with the main one last. */
    private static void add(LinearLayout row, View first, View... rest) {
        row.addView(first);
        View grow = new View(row.getContext());
        row.addView(grow, new LinearLayout.LayoutParams(0, 1, 1));
        for (int i = 0; i < rest.length; i++) {
            row.addView(rest[i]);
            if (i > 0) Ui.margins(rest[i], 10, 0, 0, 0);
        }
    }

    private static String name(Games.Game g) { return g.title.replace(":", ""); }
}
