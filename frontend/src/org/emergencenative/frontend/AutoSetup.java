// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.util.HashSet;
import java.util.List;

/**
 * First-run setup that runs by itself (owner, 2026-12-06: "if we detect any files we should begin the recompile"):
 * once the player has said where the games live, every game whose disc image was found is installed, one after
 * another, with its title update when that was found too (checked first, as when chosen by hand). Nothing is asked;
 * a game that was not found, or whose install stops, is left for the player to set up from its card as before.
 *
 * Installs run one at a time (Install keeps a single job). A game whose install code is not on the device yet waits
 * and is tried again on the next look, every few seconds while the launcher is open.
 */
final class AutoSetup {
    private AutoSetup() {}

    private static boolean on;
    /** Games handed to an install this run (done, running or stopped): never started twice by this. */
    private static final HashSet<String> tried = new HashSet<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** The game being got ready right now (its title update checked and copied), before its install starts. */
    static volatile Games.Game preparing;
    /** What getting it ready is doing ("Unpacking the disc image"), and how far, for the install board. */
    static volatile String prepStage;
    static volatile long prepDone, prepTotal;
    /** Games whose getting ready failed this run (an archive that would not unpack), with the reason. */
    static final java.util.concurrent.ConcurrentHashMap<String, String> failed = new java.util.concurrent.ConcurrentHashMap<>();

    static boolean running() { return on; }

    /** Starts looking (again). Safe to call more than once. */
    static void start(MainActivity a) {
        on = true;
        java.io.File base = Games.base(a);
        archiveFirst = base != null && new java.io.File(base, "debug-archive-first").exists();
        Journal.note("auto setup", "looking" + (archiveFirst ? " (archives first, testing)" : ""));
        main.removeCallbacksAndMessages(null);
        main.post(() -> look(a));
    }

    /** What the found files allow: a disc image or folder for the game. */
    static Finder.Found disc(Games.Game g) {
        List<Finder.Found> d = Finder.found(g, Finder.DISC);
        if (d.isEmpty()) d = Finder.found(g, Finder.FOLDER);
        if (d.isEmpty()) return null;
        // Testing only: a file named debug-archive-first in the games' storage picks one from an archive first.
        if (archiveFirst) for (Finder.Found f : d) if (f.archived()) return f;
        return d.get(0);
    }
    static volatile boolean archiveFirst;

    /** Games that will be (or are being) installed by this: found and not installed yet. */
    static int queued(MainActivity a) {
        int n = 0;
        for (Games.Game g : Games.ALL) if (wanted(a, g)) n++;
        return n;
    }

    private static boolean wanted(MainActivity a, Games.Game g) {
        if (disc(g) == null) return false;
        Games.Status st = a.games.status(g);
        return st.state == Games.State.NEEDS_SETUP || st.state == Games.State.IMPORTING || Install.running(g) != null || preparing == g;
    }

    private static void look(MainActivity a) {
        if (!on || a.isFinishing()) return;
        Install.Job j = Install.job;
        boolean busy = preparing != null || (j != null && j.running());
        boolean waiting = false;
        // RAAM's Shadow goes straight after Gears of War 3, before the next game (owner, 2026-12-06: it said "after
        // Gears 3" and came after Judgment). raam() is true while it installs, which holds the next game back.
        if (!busy) busy = raam(a);
        // What was unpacked from archives for installs that have finished (or stopped) is not needed any more.
        if (!busy) Finder.cleanUnpacked(a, null);
        if (!busy) {
            for (Games.Game g : Games.ALL) {
                if (tried.contains(g.id)) continue;
                Finder.Found f = disc(g);
                if (f == null) continue;
                if (a.games.status(g).state != Games.State.NEEDS_SETUP) continue;
                Install.Worker w = Install.worker(g);
                if (w == null) { if (waitNoted.add(g.id)) Journal.note("auto setup", g.id + " waits for its install code"); waiting = true; continue; }   // its install code arrives with the game's download
                tried.add(g.id);
                begin(a, g, f, w);
                busy = true;
                break;
            }
        }
        if (busy || waiting || Finder.scanning()) main.postDelayed(() -> look(a), 3000);
    }

    private static final HashSet<String> waitNoted = new HashSet<>();
    private static boolean raamTried;

    /**
     * After a look at the files (a new start, an update): RAAM's Shadow when the player said yes and it is still
     * not installed, without starting any game install. Nothing happens while a game installs; that loop picks it up.
     */
    static void raamNow(MainActivity a) {
        Install.Job j = Install.job;
        if (on || preparing != null || (j != null && j.running())) return;
        Finder.cleanUnpacked(a, null);   // left over from an install that has ended
        if (raam(a)) main.postDelayed(() -> raamWatch(a), 3000);
    }

    private static void raamWatch(MainActivity a) {
        Addons.Job aj = Addons.job;
        if (aj != null && aj.running() && !a.isFinishing()) main.postDelayed(() -> raamWatch(a), 3000);
        else a.refreshSoon();
    }

    /**
     * RAAM's Shadow, when the player said yes in the walkthrough and it was found: installed once Gears of War 3 is
     * ready (it goes into that game's folder), after every game install. True while it is being installed.
     */
    private static boolean raam(MainActivity a) {
        Addons.Job aj = Addons.job;
        if (aj != null && aj.running()) return true;
        if (raamTried || !Prefs.get(a).getBoolean(Prefs.RAAM_LOOK, false)) return false;
        Games.Game g3 = Games.byId("gow3");
        List<Finder.Found> f = Finder.found(g3, Finder.RAAM);
        if (f.isEmpty()) return false;
        if (a.games.status(g3).state != Games.State.READY) {
            // Gears 3 has just finished but its status has not caught up yet: hold the next game for a moment.
            Install.Job last = Install.job;
            return last != null && last.game == g3 && last.done && android.os.SystemClock.elapsedRealtime() - last.endedAt() < 15_000;
        }
        if (Addons.installed(a, g3, "raam")) { raamTried = true; return false; }
        for (Addons.Addon x : Addons.list(g3)) if (x.id.equals("raam")) {
            raamTried = true;
            Journal.note("auto setup", "installing RAAM's Shadow from " + f.get(0).where);
            Addons.start(a, g3, x, f.get(0).uri());
            a.refreshSoon();
            return true;
        }
        return false;
    }


    /** The title update (when found and right) goes into the game's import folder first, then the install starts. */
    private static void begin(MainActivity a, Games.Game g, Finder.Found disc, Install.Worker w) {
        preparing = g;
        prepStage = T.t("Checking your title update");
        prepDone = prepTotal = 0;
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            Install.TitleUpdate tu = Install.titleUpdate(g);
            List<Finder.Found> tus = Finder.found(g, Finder.TU);
            if (tu != null && !tus.isEmpty()) {
                try {
                    Uri file = Uri.fromFile(Finder.unpack(app, tus.get(0), progress()));
                    if (Install.mismatch(app, file, tu) == null) TitleUpdateFlow.copy(app, file, TitleUpdateFlow.imports(app, g), tu.file);
                } catch (Exception e) { Journal.note("auto setup", g.id + ": title update not copied: " + e); }
            }
            Uri from = disc.uri();
            String problem = null;
            if (disc.archived()) {
                prepStage = (disc.file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".7z") ? T.t("Unpacking from the 7z") : T.t("Unzipping"))
                        + "  ·  " + (disc.kind == Finder.FOLDER ? T.t("game folder") : T.t("disc image"));
                prepDone = 0; prepTotal = disc.size;
                try { from = Uri.fromFile(Finder.unpack(app, disc, progress())); }
                catch (Exception e) {
                    problem = e instanceof Install.Problem ? e.getMessage() : T.t("It could not be unpacked: ") + e.getMessage();
                    Journal.note("auto setup", g.id + ": not unpacked from " + disc.file.getName() + ": " + e);
                }
            }
            final Uri use = from;
            final String why = problem;
            main.post(() -> {
                preparing = null;
                prepStage = null;
                if (why != null) { failed.put(g.id, why); Finder.cleanUnpacked(app, null); a.refreshSoon(); return; }
                // Not tied to this activity: it may have been made again while the game was unpacked (minutes), and
                // the install must start all the same. The launcher's current screen picks it up as it refreshes.
                Journal.note("auto setup", "installing " + g.id + " from " + disc.where + (disc.archived() ? " (unpacked from " + disc.file.getName() + ")" : ""));
                Install.start(app, g, use, w, false);
                if (!a.isFinishing()) a.refreshSoon();
                if (on) { main.removeCallbacksAndMessages(null); main.postDelayed(() -> look(current(a)), 3000); }
            });
        }, "auto-setup-" + g.id).start();
    }

    /** One found game, chosen on its card: unpacked when it is in an archive, then installed. */
    static void installOne(MainActivity a, Games.Game g, Finder.Found f) {
        Install.Job j = Install.job;
        if (preparing != null || (j != null && j.running())) {
            android.widget.Toast.makeText(a, T.t("Another install is running. Set this one up when it finishes."), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        Install.Worker w = Install.worker(g);
        if (w == null) {
            android.widget.Toast.makeText(a, T.t("This game's install code is still downloading. Try again in a moment."), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        failed.remove(g.id);
        tried.add(g.id);
        begin(a, g, f, w);
        a.refreshSoon();
    }

    /** The launcher's live activity: the one given, or the newest one when that one was replaced. */
    private static MainActivity current(MainActivity a) {
        MainActivity now = MainActivity.live;
        return now != null && !now.isFinishing() ? now : a;
    }

    private static ZipPackage.Progress progress() {
        return new ZipPackage.Progress() {
            @Override public void at(long done, long total) { prepDone = done; prepTotal = total; }
            @Override public boolean cancelled() { return false; }
        };
    }
}
