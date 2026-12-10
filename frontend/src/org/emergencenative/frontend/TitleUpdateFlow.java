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
        if (Finder.allowed() && !Finder.scanning()) { Finder.scan(a, () -> { if (!a.isFinishing()) offerDisc(a, g); }); return; }
        if (Finder.allowed()) { offerDisc(a, g); return; }
        manualDisc(a, g, false);
    }

    /**
     * What was found for this game: one disc, "Is this your game?"; several versions of it, "Which one?" (owner,
     * 2026-12-09); only a release that does not work yet, why not.
     */
    private static void offerDisc(MainActivity a, Games.Game g) {
        java.util.List<Finder.Found> discs = AutoSetup.choices(g);
        if (discs.isEmpty()) {
            java.util.List<Finder.Found> no = AutoSetup.unsupported(g);
            if (no.isEmpty()) manualDisc(a, g, true); else notSupported(a, g, no.get(0));
            return;
        }
        if (discs.size() > 1) { chooseVersion(a, g, f -> useDisc(a, g, f)); return; }
        final Finder.Found f = discs.get(0);
        LinearLayout p = Screens.panel(a, T.t("Found it"), T.t("Is this your game?"),
                T.t("Emergence Native found the ") + name(g) + " " + Finder.what(f) + T.t(" in:"));
        Kit.add(p, place(a, f), -1, -2, 12);
        String state = updateState(g, f);
        if (state != null) Kit.add(p, Ui.text(a.ui, state, 14f, Ui.SECOND), -1, -2, 10);
        Kit.add(p, Ui.text(a.ui, T.t("Is this the one you want to use?"), 15f, Ui.SECOND), -1, -2, 12);
        LinearLayout row = row(a);
        View other = Kit.button(a.ui, T.t("Choose another"), Plate.SECONDARY, v -> { a.closeDialog(); manualDisc(a, g, false); });
        View use = Kit.button(a.ui, T.t("Use this one"), Plate.PRIMARY, v -> { a.closeDialog(); useDisc(a, g, f); });
        add(row, other, use);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, use);
    }

    /**
     * Several versions of the game's disc were found (a European and a Japanese one, say): the player picks one. Each
     * row says which version it is, where it is, and whether its title update was found too. Releases that do not
     * work yet are listed below, greyed, so a player can see why they are not offered.
     */
    static void chooseVersion(MainActivity a, Games.Game g, java.util.function.Consumer<Finder.Found> picked) {
        java.util.List<Finder.Found> discs = AutoSetup.choices(g);
        LinearLayout p = Screens.panel(a, T.t("Found more than one"), T.t("Which version do you want?"),
                T.t("Emergence Native found ") + discs.size() + T.t(" versions of ") + name(g) + T.t(". Choose the one to install; its own title update goes with it."));
        View first = null;
        for (Finder.Found f : discs) {
            String v = f.version();
            String title = (v != null ? v + "  ·  " : "") + Finder.what(f);
            String state = updateState(g, f);
            View r = Kit.row(a.ui, Art.FOLDER, title, Finder.place(f) + (state != null ? "\n" + state : ""), null, x -> { a.closeDialog(); picked.accept(f); });
            Kit.add(p, r, -1, -2, 8);
            if (first == null) first = r;
        }
        for (Finder.Found f : AutoSetup.unsupported(g)) {
            String v = f.version();
            View r = Kit.row(a.ui, Art.FOLDER, (v != null ? v + "  ·  " : "") + T.t("can't be installed yet"), Finder.place(f), null, null);
            r.setAlpha(0.5f);
            Kit.add(p, r, -1, -2, 8);
        }
        LinearLayout row = row(a);
        View other = Kit.button(a.ui, T.t("Not now"), Plate.SECONDARY, v -> a.closeDialog());
        add(row, other);
        Kit.add(p, row, -1, -2, 16);
        a.dialog(p, first);
    }

    /** "Title update found" / which file it still needs, for a found disc whose version is known; else null. */
    private static String updateState(Games.Game g, Finder.Found f) {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        if (tu == null || f.media == null) return null;
        if (!AutoSetup.updatesFor(g, f.media).isEmpty()) return T.t("Its title update was found too: it will be used.");
        String file = Pressings.tuFile(g, f.media);
        return file == null ? null : T.t("Its title update was not found. This disc needs ") + tu.name + T.t(", file ") + file + ".";
    }

    /**
     * Demo data (design review, tests): what picking this disc would do, shown and written to the journal; nothing is
     * copied or installed, so the device's real games are never touched.
     */
    private static void demoPlan(MainActivity a, Games.Game g, Finder.Found f) {
        String tus;
        if (Install.titleUpdate(g) == null) tus = "none needed";
        else {
            StringBuilder b = new StringBuilder();
            for (Finder.Found t : AutoSetup.updatesFor(g, f.media)) b.append(b.length() == 0 ? "" : ", ").append(t.media);
            tus = b.length() == 0 ? "none found, asks for " + Pressings.tuFile(g, f.media) : b.toString();
        }
        String plan = g.id + " disc " + (f.media == null ? "?" : f.media) + (f.archived() ? " (unpacked first)" : "") + ", title update: " + tus;
        Journal.note("demo setup", plan);
        LinearLayout p = Screens.panel(a, T.t("Demo"), T.t("Nothing was installed"), plan);
        LinearLayout row = row(a);
        View ok = Kit.button(a.ui, T.t("OK"), Plate.PRIMARY, v -> a.closeDialog());
        add(row, ok);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, ok);
    }

    /** A found disc that cannot be installed yet: say which release it is and why, then let the player choose another. */
    private static void notSupported(MainActivity a, Games.Game g, Finder.Found f) {
        LinearLayout p = Screens.panel(a, name(g), T.t("This version can't be installed yet"), Pressings.notSupported(g, f.media));
        Kit.add(p, place(a, f), -1, -2, 12);
        LinearLayout row = row(a);
        View cancel = Kit.button(a.ui, T.t("Not now"), Plate.SECONDARY, v -> a.closeDialog());
        View other = Kit.button(a.ui, T.t("Choose another"), Plate.PRIMARY, v -> { a.closeDialog(); manualDisc(a, g, false); });
        add(row, cancel, other);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, other);
    }

    /**
     * The disc the player picked. In an archive: unpacked first, then installed with its title update. A plain file
     * whose version is known: its own update, when found, is used without asking (owner, 2026-12-09); when not found,
     * the player is asked for that exact file. A disc of unknown version goes the old way (any found update offered).
     */
    private static void useDisc(MainActivity a, Games.Game g, Finder.Found f) {
        if (a.games.demo != null) { demoPlan(a, g, f); return; }
        AutoSetup.chosen.put(g.id, f);
        if (f.archived()) { AutoSetup.installOne(a, g, f); return; }
        Install.TitleUpdate tu = Install.titleUpdate(g);
        if (tu == null || f.media == null) { afterFolder(a, g, f.uri()); return; }
        java.util.List<Finder.Found> mine = AutoSetup.updatesFor(g, f.media);
        if (mine.isEmpty()) { ask(a, g, f.uri()); return; }
        java.util.List<Finder.Found> plain = new java.util.ArrayList<>(mine);
        plain.removeIf(Finder.Found::archived);
        if (plain.isEmpty()) { AutoSetup.installOne(a, g, f); return; }   // its update is in an archive: unpacked there
        Journal.note("setup", g.id + ": disc " + f.media + ", its title update found, used without asking");
        use(a, g, f.uri(), java.util.Collections.singletonList(plain.get(0).uri()));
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
        // Several found (one per disc pressing, kept as a set): all are copied, and the install takes its own.
        final java.util.List<Uri> all = new java.util.ArrayList<>();
        for (Finder.Found t : tus) all.add(t.uri());
        Install.TitleUpdate tu = Install.titleUpdate(g);
        LinearLayout p = Screens.panel(a, T.t("Step 2 of 2"), T.t("Found your title update"),
                T.t("Emergence Native also found ") + tu.name + T.t(" for ") + name(g) + T.t(" in:"));
        Kit.add(p, place(a, f), -1, -2, 12);
        Kit.add(p, Ui.text(a.ui, T.t("Use it? It is checked before anything is copied."), 15f, Ui.SECOND), -1, -2, 12);
        LinearLayout row = row(a);
        View other = Kit.button(a.ui, T.t("Choose another"), Plate.SECONDARY, v -> { a.closeDialog(); ask(a, g, folder); });
        View use = Kit.button(a.ui, T.t("Use this one"), Plate.PRIMARY, v -> { a.closeDialog(); use(a, g, folder, all); });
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
        Kit.add(p, facts(a, g, tu), -1, -2, 14);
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
        // The package for the installed disc's version, when it was found: used without asking. Packages for other
        // versions are not offered (the install would refuse them).
        Pressings.P need = Pressings.byTuFile(g, neededFile(a, g));
        if (need != null) {
            java.util.List<Finder.Found> mine = AutoSetup.updatesFor(g, need.media);
            mine.removeIf(Finder.Found::archived);
            if (!mine.isEmpty()) { use(a, g, null, java.util.Collections.singletonList(mine.get(0).uri())); return; }
        } else if (offerUpdate(a, g, null)) return;   // found on the device: offered first
        LinearLayout p = Screens.panel(a, name(g), T.t("Add ") + tu.name,
                T.t("Your game is installed and ready. Choose your copy of this file to play."));
        Kit.add(p, facts(a, g, tu), -1, -2, 14);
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
        Kit.add(p, facts(a, g, tu), -1, -2, 14);
        LinearLayout row = row(a);
        View back = Kit.button(a.ui, T.t("Back"), Plate.SECONDARY, v -> { a.closeDialog(); ask(a, g, folder); });
        View go = Kit.button(a.ui, T.t("Install game"), Plate.PRIMARY, v -> { a.closeDialog(); start(a, g, folder); });
        add(row, back, go);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, go);
    }

    /** The file picker, then the fingerprint check, then the copy into the import folder, then the install. */
    private static void pick(MainActivity a, Games.Game g, Uri folder) {
        a.pickFile(file -> use(a, g, folder, java.util.Collections.singletonList(file)));
    }

    /**
     * Title update files, picked or found: the fingerprint check, the copy into the import folder (each under its
     * package's own name, one per disc pressing), the install, which takes the one for its disc.
     */
    private static void use(MainActivity a, Games.Game g, Uri folder, java.util.List<Uri> files) {
        final Install.TitleUpdate tu = Install.titleUpdate(g);
        {
            final android.content.Context app = a.getApplicationContext();
            new Thread(() -> {
                String wrong = null, failed = null;
                boolean copied = false;
                java.io.File imports = imports(app, g);
                String only = null;
                for (Uri file : files) {
                    String[] r = Install.check(app, file, tu);
                    if (r[0] != null) { if (wrong == null) wrong = r[0]; continue; }
                    try { copy(app, file, imports, r[1]); copied = true; only = files.size() == 1 ? r[1] : null; }
                    catch (java.io.IOException | RuntimeException e) { failed = T.t("The file could not be copied. Check free space and try again."); }
                }
                if (only != null) keepOnly(app, g, only);   // one package chosen: it is the one
                if (copied) wrong = failed = null;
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
        Kit.add(p, facts(a, g, tu), -1, -2, 14);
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

    /**
     * The update package file this game needs: the one for the disc version the player picked, else the one the
     * installed game waits for (the install code writes it into its marker), else this build's own.
     */
    static String neededFile(android.content.Context c, Games.Game g) {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        Finder.Found picked = AutoSetup.chosen.get(g.id);
        String f = picked == null ? null : Pressings.tuFile(g, picked.media);
        if (f == null) {
            java.io.File home = Games.home(c, g);
            if (home != null) f = Games.neededUpdateFile(home);
        }
        return f != null ? f : tu == null ? null : tu.file;
    }

    /**
     * Keeps only the given update package in the game's import folder: copies of other disc versions' packages left
     * by an earlier setup would be taken up by the install and stop it ("for a different pressing").
     */
    static void keepOnly(android.content.Context app, Games.Game g, String file) {
        if (file == null) return;
        java.io.File[] old = imports(app, g).listFiles();
        if (old != null) for (java.io.File o : old)
            if (o.getName().toUpperCase(java.util.Locale.ROOT).startsWith("TU_") && !o.getName().equalsIgnoreCase(file)) o.delete();
    }

    /** The update's name, its exact file name and size: what the player looks for. */
    private static View facts(MainActivity a, Games.Game g, Install.TitleUpdate tu) {
        LinearLayout box = Kit.column(a.ui);
        box.setBackgroundColor(0xFF0E0B0B);
        box.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(12));
        box.addView(Ui.medium(a.ui, tu.name, 15, Ui.TEXT));
        TextView file = Ui.text(a.ui, neededFile(a, g), 13, Ui.SECOND);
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
