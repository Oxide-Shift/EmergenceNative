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
    /**
     * Where a prepared game is handed to its install. Not `main`: start() and the version question clear `main` to
     * drop waiting looks, and a hand-over waiting there at that moment was dropped with them. The game then stayed
     * "being got ready" for good, nothing installed, and every other setup answered "Another install is running".
     */
    private static final Handler handOver = new Handler(Looper.getMainLooper());
    /** The game being got ready right now (its title update checked and copied), before its install starts. */
    static volatile Games.Game preparing;
    /** What getting it ready is doing ("Unpacking the disc image"), and how far, for the install board. */
    static volatile String prepStage;
    static volatile long prepDone, prepTotal;
    /** Games whose getting ready failed this run (an archive that would not unpack), with the reason. */
    static final java.util.concurrent.ConcurrentHashMap<String, String> failed = new java.util.concurrent.ConcurrentHashMap<>();

    static boolean running() { return on; }

    /** A status label that is the one of the game being got ready, so its percentage is kept moving (Kit.status). */
    static boolean isPrepLabel(String label) {
        if (preparing == null || label == null) return false;
        String s = prepStage;
        return label.startsWith(s == null ? T.t("Starting") : s.split("  ·  ")[0]);
    }

    /**
     * Found and waiting its turn: this is looking, the game has not been handed to an install yet, nothing stands in
     * its way (no version to pick, no stop), and another game is being got ready or installed right now. Its card
     * says "Next in line" instead of asking for files that are already here.
     */
    static boolean inLine(Games.Game g) {
        if (!on || preparing == g || tried.contains(g.id) || failed.containsKey(g.id)) return false;
        Install.Job j = Install.job;
        Addons.Job aj = Addons.job;
        boolean busy = preparing != null || (j != null && j.running()) || (aj != null && aj.running());
        return busy && disc(g) != null && !needsChoice(g);
    }

    /** Starts looking (again). Safe to call more than once. */
    static void start(MainActivity a) {
        // Made-up library states (design reviews, tests) never start a real install.
        if (a.games.demo != null) { Journal.note("auto setup", "not in demo mode"); return; }
        on = true;
        java.io.File base = Games.base(a);
        archiveFirst = base != null && new java.io.File(base, "debug-archive-first").exists();
        Journal.note("auto setup", "looking" + (archiveFirst ? " (archives first, testing)" : ""));
        main.removeCallbacksAndMessages(null);
        main.post(() -> look(a));
    }

    /**
     * What the found files allow: the disc image or folder this game installs from. With more than one version of
     * the disc found, the one the player picked (needsChoice until then; this returns the first meanwhile, for the
     * cards). Releases known not to work are never returned (unsupported).
     */
    static Finder.Found disc(Games.Game g) {
        Finder.Found picked = chosen.get(g.id);
        List<Finder.Found> d = choices(g);
        if (picked != null) for (Finder.Found f : d) if (same(f, picked)) return f;
        if (d.isEmpty()) return null;
        // Testing only: a file named debug-archive-first in the games' storage picks one from an archive first.
        if (archiveFirst) for (Finder.Found f : d) if (f.archived()) return f;
        return d.get(0);
    }
    static volatile boolean archiveFirst;

    /** The game's disc, picked by the player from several versions found (owner, 2026-12-09: "it should ask"). */
    static final java.util.concurrent.ConcurrentHashMap<String, Finder.Found> chosen = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The different discs found for a game, one entry per version: disc images first, then folders, plain files before
     * archives (Finder's order). The same version found twice (a disc image and its extracted folder, a copy on the
     * card) is offered once. A disc image inside an archive, whose version cannot be read before unpacking, counts as
     * its own version unless a plain file of the same name is there too.
     */
    static List<Finder.Found> choices(Games.Game g) {
        List<Finder.Found> all = Finder.found(g, Finder.DISC);
        all.addAll(Finder.found(g, Finder.FOLDER));
        java.util.ArrayList<Finder.Found> out = new java.util.ArrayList<>();
        HashSet<String> media = new HashSet<>(), names = new HashSet<>();
        for (Finder.Found f : all) if (!f.archived() && f.kind == Finder.DISC) names.add(stem(f.file.getName()));
        for (Finder.Found f : all) {
            if (f.unsupported()) continue;
            if (f.media != null) { if (media.add(f.media)) out.add(f); continue; }
            if (f.archived() && (names.contains(stem(f.file.getName())) || names.contains(stem(leaf(f.entry))))) continue;
            out.add(f);
        }
        return out;
    }

    /** Discs found for the game that are releases known not to work yet. */
    static List<Finder.Found> unsupported(Games.Game g) {
        List<Finder.Found> all = Finder.found(g, Finder.DISC);
        all.addAll(Finder.found(g, Finder.FOLDER));
        all.removeIf(f -> !f.unsupported());
        return all;
    }

    /** More than one version of the game's disc was found and the player has not picked one yet. */
    static boolean needsChoice(Games.Game g) {
        Finder.Found picked = chosen.get(g.id);
        List<Finder.Found> d = choices(g);
        if (picked != null) for (Finder.Found f : d) if (same(f, picked)) return false;
        return d.size() > 1;
    }

    static boolean same(Finder.Found a, Finder.Found b) {
        return a.kind == b.kind && a.file.equals(b.file) && java.util.Objects.equals(a.entry, b.entry);
    }

    private static String stem(String n) {
        String s = n.toLowerCase(java.util.Locale.ROOT);
        int dot = s.lastIndexOf('.');
        return dot > 0 ? s.substring(0, dot) : s;
    }

    private static String leaf(String e) {
        if (e == null) return "";
        String s = e.endsWith("/") ? e.substring(0, e.length() - 1) : e;
        return s.substring(s.lastIndexOf('/') + 1);
    }

    /** Title updates found for the game that belong to this disc version (all of them when it is not known). */
    static List<Finder.Found> updatesFor(Games.Game g, String media) {
        List<Finder.Found> tus = Finder.found(g, Finder.TU);
        if (media == null) return tus;
        tus.removeIf(t -> t.media == null || !t.media.equalsIgnoreCase(media));
        return tus;
    }

    /** Games whose "which version?" question has been put this run (asked once; the card asks again on Set up). */
    private static final HashSet<String> asked = new HashSet<>();

    private static void ask(MainActivity a, Games.Game g, Runnable after) {
        asked.add(g.id);
        Journal.note("auto setup", g.id + ": " + choices(g).size() + " versions found, asking which");
        TitleUpdateFlow.chooseVersion(a, g, picked -> { chosen.put(g.id, picked); after.run(); });
    }

    /**
     * The walkthrough's file step (owner, 2026-12-09: "the finder in the walk through... needs the same treatment"):
     * the next game not installed yet with more than one version found and none picked is asked about. False when
     * there is nothing to ask (or a dialog is up); after runs once the player has picked.
     */
    static boolean askNextVersion(MainActivity a, Runnable after) {
        if (a.dialogOpen() || Finder.scanning()) return false;
        for (Games.Game g : Games.ALL) {
            if (asked.contains(g.id) || !needsChoice(g)) continue;
            if (a.games.status(g).state != Games.State.NEEDS_SETUP) continue;
            ask(a, g, after);
            return true;
        }
        return false;
    }

    /** One short line on which version of the game was found, for the walkthrough's checklist; null when plain. */
    static String versionNote(Games.Game g) {
        if (needsChoice(g)) return choices(g).size() + T.t(" versions: pick one");
        Finder.Found d = disc(g);
        if (d != null) {
            Pressings.P p = Pressings.of(g, d.media);
            return choices(g).size() > 1 || (p != null && p.region != null) ? d.version() : null;
        }
        List<Finder.Found> no = unsupported(g);
        if (no.isEmpty()) return null;
        String v = no.get(0).version();
        return (v != null ? v + T.t(" version") : T.t("This version")) + T.t(": can't be installed yet");
    }

    /** A title update was found that goes with the game's disc (any one, while the disc's version is not known). */
    static boolean updateFound(Games.Game g) {
        Finder.Found d = disc(g);
        return !(d == null ? Finder.found(g, Finder.TU) : updatesFor(g, d.media)).isEmpty();
    }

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
        // A game's add-ons go straight after it, before the next game (owner, 2026-12-06: RAAM's Shadow said "after
        // Gears 3" and came after Judgment). addons() is true while one installs, which holds the next game back.
        if (!busy) busy = addons(a);
        // What was unpacked from archives for installs that have finished (or stopped) is not needed any more.
        if (!busy) Finder.cleanUnpacked(a, null);
        if (!busy) {
            for (Games.Game g : Games.ALL) {
                if (tried.contains(g.id)) continue;
                if (a.games.status(g).state != Games.State.NEEDS_SETUP) continue;
                Finder.Found f = disc(g);
                if (f == null) {
                    // Only a release that does not work yet was found: the installs card says so, nothing is started.
                    List<Finder.Found> no = unsupported(g);
                    if (!no.isEmpty() && failed.putIfAbsent(g.id, Pressings.notSupported(g, no.get(0).media)) == null) {
                        Journal.note("auto setup", g.id + ": only an unsupported version found (" + no.get(0).media + ")");
                        a.refreshSoon();
                    }
                    continue;
                }
                if (needsChoice(g)) {
                    // Two or more versions of the disc: the player says which, then this goes on (one question at a time).
                    waiting = true;
                    if (!asked.contains(g.id) && !a.dialogOpen())
                        ask(a, g, () -> { main.removeCallbacksAndMessages(null); main.post(() -> look(current(a))); });
                    continue;
                }
                Install.Worker w = Install.worker(g);
                if (w == null) { if (waitNoted.add(g.id)) Journal.note("auto setup", g.id + " waits for its install code"); waiting = true; continue; }   // its install code arrives with the game's download
                tried.add(g.id);
                begin(a, g, f, w);
                // Outside the walkthrough there is no install board to show that this started by itself: say so once
                // (owner, 2026-12-25: "if it's located the things and started on its own", the player needs to know).
                MainActivity now = current(a);
                if (!now.isFinishing() && !now.inTour())
                    android.widget.Toast.makeText(now, T.t("{0} was found on this device and is installing by itself.").replace("{0}", g.title.replace(":", "")),
                            android.widget.Toast.LENGTH_LONG).show();
                busy = true;
                break;
            }
        }
        if (busy || waiting || Finder.scanning()) main.postDelayed(() -> look(a), 3000);
    }

    private static final HashSet<String> waitNoted = new HashSet<>();
    /** Add-ons handed to an install this run ("gow3/raam"): never started twice by this. */
    private static final HashSet<String> addonTried = new HashSet<>();

    /**
     * After a look at the files once the walkthrough is over (a new start, an update, a pack copied to the card
     * since): add-ons that were found and are not installed are offered, never installed unasked (the launcher's
     * prompt, MainActivity.offerAddons). Nothing happens while a game installs.
     */
    static void raamNow(MainActivity a) {
        Install.Job j = Install.job;
        if (on || preparing != null || (j != null && j.running())) return;
        Finder.cleanUnpacked(a, null);   // left over from an install that has ended
        a.offerAddons();
    }

    /**
     * The add-ons that ride along with a game's install: the player said yes in the walkthrough, and a copy was
     * found (or it is installed already). One whose install stopped this run is left out; the board says so.
     */
    static List<Addons.Addon> riding(android.content.Context c, Games.Game g) {
        java.util.ArrayList<Addons.Addon> out = new java.util.ArrayList<>();
        if (!Prefs.get(c).getBoolean(Prefs.RAAM_LOOK, false)) return out;
        for (Addons.Addon x : Addons.list(g)) {
            if (Addons.stopped(g, x.id) != null) continue;
            if (Addons.installed(c, g, x.id) || !Finder.found(g, x.id).isEmpty()) out.add(x);
        }
        return out;
    }

    /**
     * Add-ons, when the player said yes in the walkthrough and they were found: each is installed once its game
     * is ready (it goes into that game's folder), one at a time, in the order the game lists them. True while one
     * is being installed, or is about to be.
     */
    private static boolean addons(MainActivity a) {
        Addons.Job aj = Addons.job;
        if (aj != null && aj.running()) return true;
        if (!Prefs.get(a).getBoolean(Prefs.RAAM_LOOK, false)) return false;
        for (Games.Game g : Games.ALL) {
            List<Finder.Found> found = Finder.addons(g);
            if (found.isEmpty()) continue;
            if (a.games.status(g).state != Games.State.READY) {
                // The game has just finished but its status has not caught up yet: hold the next game for a moment.
                Install.Job last = Install.job;
                if (last != null && last.game == g && last.done && android.os.SystemClock.elapsedRealtime() - last.endedAt() < 15_000) return true;
                continue;
            }
            for (Finder.Found f : found) {
                String k = g.id + "/" + f.addon;
                if (addonTried.contains(k)) continue;
                if (Addons.installed(a, g, f.addon)) { addonTried.add(k); continue; }
                for (Addons.Addon x : Addons.list(g)) if (x.id.equals(f.addon)) {
                    addonTried.add(k);
                    Journal.note("auto setup", "installing " + g.id + " add-on " + x.id + " from " + f.where);
                    Addons.start(a, g, x, f.uri());
                    a.refreshSoon();
                    return true;
                }
            }
        }
        return false;
    }

    /** The title update (when found and right) goes into the game's import folder first, then the install starts. */
    private static void begin(MainActivity a, Games.Game g, Finder.Found disc, Install.Worker w) {
        preparing = g;
        prepStage = T.t("Checking your title update");
        prepDone = prepTotal = 0;
        current(a).refreshSoon();   // its card says so from now on (Games.status), not "Needs your game files"
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            Uri from = disc.uri();
            String problem = null, media = disc.media;
            if (disc.archived()) {
                prepStage = (disc.file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".7z") ? T.t("Unpacking from the 7z") : T.t("Unzipping"))
                        + "  ·  " + (disc.kind == Finder.FOLDER ? T.t("game folder") : T.t("disc image"));
                prepDone = 0; prepTotal = disc.size;
                try {
                    java.io.File got = Finder.unpack(app, disc, progress());
                    from = Uri.fromFile(got);
                    if (media == null) media = Finder.mediaOf(got, disc.kind);   // now it can be read
                }
                catch (Exception e) {
                    problem = e instanceof Install.Problem ? e.getMessage() : T.t("It could not be unpacked: ") + e.getMessage();
                    Journal.note("auto setup", g.id + ": not unpacked from " + disc.file.getName() + ": " + e);
                }
            }
            Install.TitleUpdate tu = Install.titleUpdate(g);
            if (problem == null && tu != null) {
                prepStage = T.t("Checking your title update");
                prepDone = prepTotal = 0;
                // The update package made for this disc version, when it was found (the player may keep the whole set,
                // one package per version). Without it the game installs and waits for that exact file. Only when the
                // disc's version is not known is every package copied, and the install takes its own.
                List<Finder.Found> tus = updatesFor(g, media);
                // Copies of other versions' packages left in the import folder by an earlier setup would be taken
                // up by the install and stop it ("for a different pressing"): with the version known, they go.
                TitleUpdateFlow.keepOnly(app, g, Pressings.tuFile(g, media));
                Journal.note("auto setup", g.id + ": disc " + (media == null ? "version unknown" : media) + ", "
                        + tus.size() + " of " + Finder.found(g, Finder.TU).size() + " title update(s) found are for it");
                for (Finder.Found found : tus) {
                    try {
                        Uri file = Uri.fromFile(Finder.unpack(app, found, progress()));
                        String as = Install.packageName(app, file, tu);
                        if (as != null) TitleUpdateFlow.copy(app, file, TitleUpdateFlow.imports(app, g), as);
                    } catch (Exception e) { Journal.note("auto setup", g.id + ": title update not copied: " + e); }
                }
            }
            final Uri use = from;
            final String why = problem;
            handOver.post(() -> {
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
        final Games.Game prep = preparing;   // read once: the hand-over clears it from another moment on this thread's queue
        if (prep != null || (j != null && j.running())) {
            // The same game picked again while it is unpacked or installed: that is this install, not "another" one
            // (a player, 2026-12-25: "I keep getting an alert an install is already running yet I'm not").
            boolean same = prep == g || (j != null && j.running() && j.game == g);
            // Another game: name it, and say whether this one then starts by itself (it does while this is looking
            // and the game has not been handed to an install yet) or is the player's to set up again.
            Games.Game other = prep != null ? prep : j.game;
            boolean next = on && !tried.contains(g.id);
            String say = same ? T.t("Installing. You can look around; keep Emergence Native open.")
                    : (next ? T.t("{0} is installing. This one is next and starts by itself.") : T.t("{0} is installing. Set this one up when it finishes."))
                            .replace("{0}", other.title.replace(":", ""));
            android.widget.Toast.makeText(a, say, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        Install.Worker w = Install.worker(g);
        if (w == null) {
            android.widget.Toast.makeText(a, T.t("This game's install code is still downloading. Try again in a moment."), android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        failed.remove(g.id);
        tried.add(g.id);
        chosen.put(g.id, f);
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
