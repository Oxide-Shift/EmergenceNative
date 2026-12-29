// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

/**
 * The four titles and what is true about each right now.
 *
 * Installed, Ready, Experimental and Running are separate facts. The primary action comes from the state and
 * is never a fixed "Play". Without a status provider from the game the honest answer is UNKNOWN.
 *
 * One install: the games are built into this app, and the player never installs anything else. A title whose
 * code is not in this version yet is COMING. A built-in title declares the activity
 * org.emergencenative.frontend.host.&lt;Id&gt;Activity (own process) in this manifest and {@link #launch} picks it up.
 * Development bridge only: while a title is still being merged, its separate development package
 * (org.emergencenative.gowN/.GameActivity) is opened when present, and the interface never calls it an app.
 */
final class Games {
    enum State { CHECKING, COMING, DISABLED, UNKNOWN, NEEDS_SETUP, IMPORTING, READY, RUNNING, ERROR }

    static final class Game {
        final String id, title, tagline;
        final int kind, tint;
        Game(String id, String title, int kind, int tint, String tagline) {
            this.id = id; this.title = title; this.kind = kind; this.tint = tint; this.tagline = tagline;
        }
        String pkg() { return "org.emergencenative." + id; }
    }

    static final class Status {
        State state = State.COMING;
        boolean experimental, embedded;
        /**
         * How far along this game is, from its own pack ("stage" in pack.json): "experimental" (also when absent),
         * "preview", or "release". Owner, 2026-12-06: the label goes game by game, with a game update, not a launcher one.
         */
        String stage = "experimental";
        /** The maturity chip's words, or null for none. */
        String badge() {
            if (!experimental) return null;
            switch (stage) {
                case "release": return null;
                case "preview": return T.t("Preview");
                default: return T.t("Experimental build");
            }
        }
        /** Installed without its title update, which can be added later; it cannot be played until then. */
        boolean needsUpdate;
        int installed;   // Walkthrough: 0 absent, 1 waiting for the update, 2 complete, even before the code arrives.
        final java.util.Set<String> addons = new java.util.HashSet<>();
        String note, version, problem;
        float progress = -1;
        long gameBytes = -1, saveBytes = -1, cacheBytes = -1;
        /** Size of this game's code when it is not on the device but can be fetched now (Updates); otherwise -1. */
        long download = -1;
        /** Its code (new, or an update) is being fetched by itself right now (AutoPacks). */
        boolean fetching, fetchUpdate;
        /** Its code is not on the device and cannot be fetched right now: no connection (offline), or no answer. */
        boolean noCode, offline;
        /**
         * Being got ready for its install (AutoSetup.preparing: its title update checked, or the game unpacked from an
         * archive first, which takes minutes). prepWord is what that is doing ("Unzipping"); prepKnown says the
         * progress is a real share of it.
         */
        boolean preparing, prepKnown;
        String prepWord;
        /** Found, and the launcher installs it by itself once the install before it is done (AutoSetup.inLine). */
        boolean queued;

        String label() {
            if (state == State.CHECKING) return T.t("Checking...");
            if (fetching) return fetchUpdate ? T.t("Downloading update") : T.t("Downloading");
            if (noCode) return offline ? T.t("Needs internet to download") : T.t("Download server not reachable");
            if (state == State.COMING && download >= 0) return T.t("Ready to download");
            switch (state) {
                case READY: return T.t("Ready to open");
                case RUNNING: return T.t("Running");
                case NEEDS_SETUP: return needsUpdate ? T.t("Needs its title update") : queued ? T.t("Next in line") : T.t("Needs your game files");
                case IMPORTING:
                    if (preparing) return prepKnown ? prepWord + " · " + Math.round(progress * 100) + "%" : prepWord;
                    return progress >= 0 ? T.t("Installing · ") + Math.round(progress * 100) + "%" : T.t("Installing");
                case ERROR: return T.t("Needs attention");
                case UNKNOWN: return T.t("Available");
                case DISABLED: return T.t("Turned off in Android");
                default: return T.t("Not in this version yet");
            }
        }
        int color() {
            if (noCode) return Ui.WARN;
            switch (state) {
                case READY: case RUNNING: return Ui.OK;
                case NEEDS_SETUP: case IMPORTING: return Ui.WARN;
                case ERROR: return Ui.ERR;
                case UNKNOWN: return Ui.INFO;
                default: return Ui.MUTED;
            }
        }
        boolean busy() { return fetching || state == State.RUNNING || state == State.IMPORTING; }
        String action() {
            if (state == State.CHECKING) return T.t("Checking...");
            if (fetching) return fetchUpdate ? T.t("Downloading update") : T.t("Downloading");
            if (noCode) return T.t("Try again");
            if (state == State.COMING && download >= 0) return T.t("Download");
            switch (state) {
                case READY: case UNKNOWN: return T.t("Play now");
                case RUNNING: return T.t("Return to game");
                case NEEDS_SETUP: return needsUpdate ? T.t("Add title update") : T.t("Set up");
                case IMPORTING: return T.t("View progress");
                case ERROR: return T.t("Fix problem");
                case DISABLED: return T.t("App settings");
                default: return T.t("Learn more");
            }
        }
    }

    static final String SOON = T.t("It arrives in an update to Emergence Native. There is nothing else to install.");

    static final Game[] ALL = {
            // Titles stay as the games are named everywhere; the taglines are in the player's language.
            new Game("gow1", "Gears of War", Art.I, 0xFFC5B6A0, T.t("Hope Runs Deep")),
            new Game("gow2", "Gears of War 2", Art.II, 0xFFC9AC77, T.t("Rendezvous with Death")),
            new Game("gow3", "Gears of War 3", Art.III, 0xFFE78F86, T.t("Brothers to the End")),
            new Game("gowj", "Gears of War: Judgment", Art.J, 0xFFB1B6B5, T.t("Orders Be Damned"))};

    static Game byId(String id) {
        for (Game g : ALL) if (g.id.equals(id)) return g;
        return ALL[2];
    }

    private final Context app;
    /** Name of the demo fixture, or null for real status. Demo data is always labelled on screen. */
    final String demo;

    Games(Context c, String demo) { app = c.getApplicationContext(); this.demo = demo; }

    // Only the main thread owns these snapshots. A slow card must never hold up a redraw or the progress clock.
    private final java.util.HashMap<Game, Status> recent = new java.util.HashMap<>();
    private long recentAt;
    private boolean reading, again;
    private int revision;

    boolean checking() { return demo == null && recent.isEmpty(); }

    /** A new storage choice (all games) or a finished install/removal supersedes a read already under way. */
    void filesChanged(Game g) {
        revision++;
        if (g == null) recent.clear(); else recent.remove(g);
        forget();
    }

    void forget() {
        if (demo != null) return;
        if (reading) { again = true; return; }
        reading = true;
        int at = revision;
        new Thread(() -> {
            Status[] next = new Status[ALL.length];
            for (int i = 0; i < ALL.length; i++) {
                Game g = ALL[i];
                if (Install.running(g) != null || AutoSetup.preparing == g) continue;
                next[i] = read(g);
            }
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> publish(next, at));
        }, "game-status").start();
    }

    private void publish(Status[] next, int at) {
        reading = false;
        MainActivity a = MainActivity.live;
        if (a == null || a.games != this || a.isFinishing()) return;
        if (at != revision) { again = false; forget(); return; }
        boolean changed = false;
        for (int i = 0; i < ALL.length; i++) {
            Game g = ALL[i];
            Status s = next[i];
            if (s == null || Install.running(g) != null || AutoSetup.preparing == g) continue;
            // These two queues belong to the interface thread.
            if (s.state == State.NEEDS_SETUP && !s.needsUpdate && AutoSetup.inLine(g)) {
                s.queued = true;
                s.note = T.t("Found on this device. It installs by itself when the one before it is done.");
            }
            s.fetching = s.state != State.RUNNING && AutoPacks.fetching(g.id);
            Status old = recent.put(g, s);
            if (old == null || old.state != s.state || old.needsUpdate != s.needsUpdate || old.queued != s.queued
                    || old.fetching != s.fetching || old.fetchUpdate != s.fetchUpdate || old.download != s.download
                    || old.offline != s.offline || old.noCode != s.noCode || !old.stage.equals(s.stage)
                    || old.gameBytes != s.gameBytes || old.saveBytes != s.saveBytes || old.cacheBytes != s.cacheBytes
                    || !java.util.Objects.equals(old.version, s.version)) changed = true;
        }
        recentAt = android.os.SystemClock.uptimeMillis();
        if (again) { again = false; forget(); }
        if (changed) { a.refreshSoon(); Shortcuts.publish(a); }
    }

    Status status(Game g) {
        if (demo != null) return fixture(g);
        Install.Job job = Install.running(g);
        if (job != null && !job.preview) {
            Status s = new Status();
            s.state = State.IMPORTING; s.progress = job.now.fraction();
            s.note = T.t("Installing. You can look around; keep Emergence Native open.");
            return s;
        }
        // Being got ready for its install: unpacked from a zip or 7z (minutes for a whole game), or its title update
        // checked. The card went on saying "Needs your game files" with a Set up button all that time, and setting
        // it up answered "Another install is running" (a player, 2026-12-25: "yet I'm not to my knowledge"). It
        // says what is being done and how far along it is.
        if (AutoSetup.preparing == g) {
            Status s = new Status();
            long d = AutoSetup.prepDone, t = AutoSetup.prepTotal;
            String stage = AutoSetup.prepStage;
            s.state = State.IMPORTING; s.preparing = true;
            s.prepKnown = t > 0;
            s.progress = t > 0 ? Math.max(0f, Math.min(1f, d / (float) t)) : 0f;
            s.prepWord = stage == null ? T.t("Starting") : stage.split("  ·  ")[0];
            s.note = T.t("Emergence Native is getting your copy ready. The install starts by itself when that is done. Keep the app open.");
            return s;
        }
        // The report worker can take its own reading without sharing the screen's cache.
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return read(g);
        Status had = recent.get(g);
        if (!reading && (had == null || android.os.SystemClock.uptimeMillis() - recentAt > 2000)) forget();
        if (had != null) return had;
        Status s = new Status();
        s.state = State.CHECKING;
        s.note = T.t("Checking...");
        return s;
    }

    private Status read(Game g) {
        try {
            Intent in = launch(g);
            Status s = status0(g, in);
            s.fetchUpdate = Packs.installed(app, "game", g.id) > 0;
            // The walkthrough checks these every half second, even during a card-to-card copy.
            if (s.installed > 0 && Prefs.get(app).getBoolean(Prefs.RAAM_LOOK, false)) {
                java.io.File root = home(app, g);
                for (Addons.Addon x : Addons.list(g)) if (Addons.installed(root, g, x.id)) s.addons.add(x.id);
            }
            return s;
        } catch (RuntimeException e) {
            Status s = new Status();
            s.state = State.ERROR;
            s.problem = s.note = T.t("The device's storage is not available right now. Try again in a moment.");
            return s;
        }
    }

    /** Worker only, also taken afresh for the exact intent we are about to start. */
    Status status0(Game g, Intent in) {
        Status s = new Status();
        boolean hosted = HOST.equals(in.getComponent().getClassName());
        boolean running = hosted && hostedRunning(app, g);
        java.io.File home = hosted ? new java.io.File(in.getStringExtra("game_root")) : home(app, g);
        if (home != null && new java.io.File(home, "game/default.xex").isFile()) {
            boolean waiting = waitsForUpdate(home) || (hosted && !running && updateGone(g, home));
            s.installed = waiting ? 1 : 2;
        }
        PackageManager pm = app.getPackageManager();
        if (in.getComponent().getPackageName().equals(app.getPackageName())) {
            s.embedded = true; s.experimental = true;
            if (hosted) {
                // Runs inside this app from its packs: what is known is known here, with nothing to ask anyone.
                s.stage = Packs.installedStage(app, "game", g.id);
                if (running) { s.state = State.RUNNING; s.note = T.t("In play. Progress is kept at each checkpoint."); }
                else if (s.installed == 1) {
                    s.state = State.NEEDS_SETUP; s.needsUpdate = true;
                    Install.TitleUpdate tu = Install.titleUpdate(g);
                    s.note = tu == null ? T.t("The game is installed. Add its title update to play.")
                            : T.t("Installed and ready. Add ") + tu.name + T.t(" to play.");
                } else if (s.installed == 2) {
                    s.state = State.READY;
                    s.note = "release".equals(s.stage) ? T.t("Ready to play.") : T.t("Ready to play. Campaign performance is still being improved.");
                } else { s.state = State.NEEDS_SETUP; s.note = T.t("Point Emergence Native at your own copy of the game to continue."); }
                if (s.state != State.NEEDS_SETUP || s.needsUpdate) measured(app, g, s);
                return s;
            }
            s.state = State.UNKNOWN;
            s.note = T.t("Part of this version. It will report its setup state here once it can.");
            return s;
        }
        try {
            ApplicationInfo info = pm.getApplicationInfo(g.pkg(), PackageManager.MATCH_DISABLED_COMPONENTS);
            if (!info.enabled) { s.state = State.DISABLED; s.note = T.t("The development build of this game is turned off in Android settings."); return s; }
            try { s.version = pm.getPackageInfo(g.pkg(), 0).versionName; } catch (PackageManager.NameNotFoundException ignored) {}
            if (pm.resolveActivity(in, 0) == null) {
                s.state = State.ERROR; s.problem = T.t("This game cannot be opened in this version.");
                s.note = T.t("Update Emergence Native.");
                return s;
            }
            // Development bridge, no status provider yet: present is all that is known. Not "ready", not "broken".
            s.state = State.UNKNOWN; s.experimental = true;
            s.note = T.t("Development build. It does not report its setup state here yet.");
        } catch (PackageManager.NameNotFoundException e) {
            s.note = SOON;
            // Its code is published and simply not on this device yet: that is a download, not a wait.
            Packs.Pack p = Packs.index == null ? null : Packs.index.find("game", g.id);
            if (p != null && p.installed == 0 && !p.needsLauncher()) {
                s.download = p.size; s.experimental = true;
                s.note = T.t("Emergence Native fetches this game's code first (") + size(p.size) + T.t("). After that you point it at your own copy of the game.");
            }
            // Not here, and no way to fetch it now: a first start with no connection, or one that dropped. Say that,
            // not "not in this version yet". It downloads by itself once the connection is back (Net.watch).
            boolean listed = p != null && p.installed == 0 && !p.needsLauncher();
            // Not while the first look is still under way, and not when the host simply has nothing yet (pre-release).
            boolean failed = Packs.index == null && !Packs.checking && !Packs.unpublished && (Packs.problem != null || !Net.online(app));
            if (!Packs.off && Packs.installed(app, "game", g.id) == 0 && (failed || (listed && !Net.online(app)))) {
                s.noCode = true; s.offline = !Net.online(app); s.experimental = true;
                s.note = s.offline
                        ? T.t("This game's code downloads once, the first time (about 30 MB). Connect to Wi-Fi or mobile data and it starts by itself.")
                        : T.t("The download server did not answer. Your connection is fine; try again in a moment.");
            }
        }
        return s;
    }

    /** The in-app host activity when this version contains one, otherwise the development package. */
    Intent launch(Game g) {
        Intent packed = hosted(app, g);
        if (packed != null) return packed;
        String host = app.getPackageName() + ".host." + Character.toUpperCase(g.id.charAt(0)) + g.id.substring(1) + "Activity";
        Intent own = new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(app.getPackageName(), host));
        String name = Prefs.cleanName(Prefs.get(app).getString(Prefs.PLAYER_NAME, ""));
        if (app.getPackageManager().resolveActivity(own, 0) != null) return name.isEmpty() ? own : own.putExtra(EXTRA_PLAYER, name);
        Intent other = new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(g.pkg(), g.pkg() + ".GameActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return name.isEmpty() ? other : other.putExtra(EXTRA_PLAYER, name);
    }

    static final String HOST = "org.emergencenative.host.GameHostActivity";

    // ---- Language: chosen once in Settings, handed to every game that carries it ----

    /** Tag (what the game is told), the language's own name, and the suffix of the text bundle a Gears disc has for it. */
    static final String[][] LANGUAGES = {{"en", "English", "INT"}, {"es", "Español", "ESN|ESM"}, {"pt", "Português (Brasil)", "PTB"},
            {"fr", "Français", "FRA"}, {"de", "Deutsch", "DEU"}, {"it", "Italiano", "ITA"}, {"pl", "Polski", "POL"},
            {"ru", "Русский", "RUS"}, {"ja", "日本語", "JPN"}, {"ko", "한국어", "KOR"}, {"zh", "繁體中文", "CHN"}};
    // Chinese here is Traditional: that is what the console's language number 8 and the discs' CHN text are.
    // Czech and Hungarian text is on some discs (CZE, HUN) but the console has no language number for them and
    // how the engine reports the console's country is not known yet: not offered until the host can ask for them.

    static String languageName(String tag) {
        for (String[] l : LANGUAGES) if (l[0].equals(tag)) return l[1];
        return LANGUAGES[0][1];
    }

    /** True when this game's installed copy has its text in that language. Regions differ: only what is there is offered. */
    static boolean speaks(Context c, Game g, String tag) {
        java.io.File home = home(c, g);
        if (home == null) return false;
        for (String[] l : LANGUAGES) if (l[0].equals(tag))
            for (String suffix : l[2].split("\\|"))
                if (new java.io.File(home, textBundle(g, suffix)).isFile()) return true;
        return false;
    }

    /**
     * Where a game keeps its text for one language, under its folder. Gears of War (2006) is an older engine:
     * WarGame/Localization/Coalesced.int and so on, and its Chinese bundle is named CHI rather than CHN.
     */
    private static String textBundle(Game g, String suffix) {
        if (g.id.equals("gow1"))
            return "game/WarGame/Localization/Coalesced." + (suffix.equals("CHN") ? "chi" : suffix.toLowerCase(java.util.Locale.ROOT));
        // Gears of War 2: CookedXenon, lower-case names, Chinese as CHT.
        if (g.id.equals("gow2"))
            return "game/GearGame/CookedXenon/Coalesced_" + (suffix.equals("CHN") ? "cht" : suffix.toLowerCase(java.util.Locale.ROOT)) + ".bin";
        return "game/GearGame/CookedXbox360/Coalesced_" + suffix + ".bin";
    }

    /** True once this game crashed while preparing its shaders and now starts the plainer way (host StartCrash writes the file). */
    static boolean plainStart(Context c, String id) {
        java.io.File base = base(c);
        return base != null && new java.io.File(new java.io.File(base, id), "plain_start.txt").isFile();
    }

    /** True when this game's installed copy has the text bundle with that suffix. */
    static boolean hasText(Context c, Game g, String suffix) {
        java.io.File home = home(c, g);
        return home != null && new java.io.File(home, textBundle(g, suffix)).isFile();
    }

    /** The chosen language by its own name; Spanish with its country once the player has picked one. */
    static String languageLabel(Context c) {
        String tag = T.chosen(c), spanish = "es".equals(tag) ? Spanish.chosen(c) : null;
        return spanish != null ? Spanish.name(spanish) : languageName(tag);
    }

    /** Every language Emergence Native itself speaks, plus any other that at least one installed game has. English first. */
    static java.util.List<String> offered(Context c) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (String[] l : LANGUAGES) {
            boolean any = T.translated(l[0]);
            for (Game g : ALL) if (!any && speaks(c, g, l[0])) any = true;
            if (any) out.add(l[0]);
        }
        return out;
    }

    /** What this game is started in: the player's choice when its copy has it, otherwise English. */
    static String language(Context c, Game g) {
        String want = T.chosen(c);
        return !"en".equals(want) && speaks(c, g, want) ? want : "en";
    }

    // ---- How much room a game takes: counted off the main thread, remembered, and counted again now and then ----

    private static final java.util.Set<String> measuring = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /** Fills in the remembered sizes and starts a fresh count when there is none or it is older than five minutes. */
    private static void measured(final Context c, final Game g, Status s) {
        final android.content.SharedPreferences p = Prefs.get(c);
        s.gameBytes = p.getLong("size." + g.id + ".game", -1);
        s.saveBytes = p.getLong("size." + g.id + ".saves", -1);
        s.cacheBytes = p.getLong("size." + g.id + ".cache", -1);
        long at = p.getLong("size." + g.id + ".at", 0), now = System.currentTimeMillis();
        if ((s.gameBytes >= 0 && now - at < 300_000 && now >= at) || !measuring.add(g.id)) return;
        final java.io.File home = home(c, g);
        Thread t = new Thread(() -> {
            try {
                if (home == null) return;
                // user/ holds the player's profile (saves) and, beside it, installed extra content, which can be
                // gigabytes: that counts as game files, and only the rest is saves.
                long extra = weigh(new java.io.File(home, "user/0000000000000000")), all = weigh(new java.io.File(home, "user"));
                long game = weigh(new java.io.File(home, "game")) + weigh(new java.io.File(home, "update")) + extra;
                p.edit().putLong("size." + g.id + ".game", game).putLong("size." + g.id + ".saves", Math.max(0, all - extra))
                        .putLong("size." + g.id + ".cache", weigh(new java.io.File(home, "cache")))
                        .putLong("size." + g.id + ".at", System.currentTimeMillis()).apply();
            } finally { measuring.remove(g.id); }
        }, "sizes-" + g.id);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Forgets the remembered sizes (after an install or a removal), so the next look counts again. */
    static void forgetSizes(Context c, Game g) {
        Prefs.get(c).edit().remove("size." + g.id + ".game").remove("size." + g.id + ".saves").remove("size." + g.id + ".cache")
                .remove("size." + g.id + ".at").apply();
    }

    private static long weigh(java.io.File f) {
        if (f.isFile()) return f.length();
        long n = 0;
        java.io.File[] kids = java.nio.file.Files.isSymbolicLink(f.toPath()) ? null : f.listFiles();
        if (kids != null) for (java.io.File k : kids) n += weigh(k);
        return n;
    }

    /** The game last started inside this app; with the ":game" process alive, that is the one in play. */
    static volatile String lastHosted;

    static boolean hostedRunning(Context c, Game g) {
        if (lastHosted != null && !lastHosted.equals(g.id)) return false;
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        java.util.List<android.app.ActivityManager.RunningAppProcessInfo> all = am == null ? null : am.getRunningAppProcesses();
        if (all != null) for (android.app.ActivityManager.RunningAppProcessInfo p : all)
            if (p.processName != null && p.processName.endsWith(":game")) return true;
        return false;
    }

    /**
     * An installed game whose title update patch has gone (deleted or cleaned away after the install): without it the
     * game runs the bare disc code, which this build is not made for, and crashes far from the cause (a Poco F3,
     * Gears of War, 2026-12-13: "no function registered" inside the update's code). Put back the install's own
     * waiting-for-update marker, so the card says Add title update and the update-only install puts the patch back.
     */
    private static boolean updateGone(Game g, java.io.File home) {
        if (Install.titleUpdate(g) == null || new java.io.File(home, "game/default.xexp").isFile()) return false;
        if (Install.running(g) != null) return false;
        try {
            if (new java.io.File(home, "needs_title_update").createNewFile())
                Journal.note("title update", g.id + ": game/default.xexp is missing; the game waits for its title update again");
        } catch (java.io.IOException | RuntimeException ignored) {}
        return true;   // Still unsafe to start if the card would not take the marker.
    }

    /** Worker only. InstallCore leaves this marker when the game went in without its title update. */
    static boolean waitsForUpdate(java.io.File home) { return new java.io.File(home, "needs_title_update").isFile(); }

    /** The update package file the installed game waits for, as its install code wrote it into the marker; or null. */
    static String neededUpdateFile(java.io.File home) {
        java.io.File m = new java.io.File(home, "needs_title_update");
        if (!m.isFile() || m.length() == 0 || m.length() > 200) return null;
        try {
            String s = new String(java.nio.file.Files.readAllBytes(m.toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim();
            return s.toUpperCase(java.util.Locale.ROOT).startsWith("TU_") ? s : null;
        } catch (java.io.IOException e) { return null; }
    }

    /**
     * The folder all game data lives under (each game's working copy, import/, logs, saves): this app's own folder
     * on the device, or on the microSD card when the player chose it (Prefs.GAME_STORAGE). Needs no permission
     * either way. A card that is out falls back to the device; the games on it come back when it is in again.
     */
    static java.io.File base(Context c) {
        int want = Prefs.get(c).getInt(Prefs.GAME_STORAGE, 0);
        if (want <= 0) return c.getExternalFilesDir(null);
        java.io.File[] all = c.getExternalFilesDirs(null);
        if (want < all.length && all[want] != null
                && android.os.Environment.MEDIA_MOUNTED.equals(android.os.Environment.getExternalStorageState(all[want]))) return all[want];
        return c.getExternalFilesDir(null);
    }

    /** The microSD card's folder for this app, or null when no card is in. */
    static java.io.File card(Context c) {
        java.io.File[] all = c.getExternalFilesDirs(null);
        return all.length > 1 && all[1] != null && android.os.Environment.MEDIA_MOUNTED.equals(android.os.Environment.getExternalStorageState(all[1])) ? all[1] : null;
    }

    /** Whether any game has been installed (in either place): the storage choice is fixed from then on. */
    static boolean anyInstalled(Context c) {
        for (java.io.File root : c.getExternalFilesDirs(null)) {
            if (root == null) continue;
            for (Game g : ALL) if (new java.io.File(root, g.id + "/game").isDirectory()) return true;
        }
        return false;
    }

    static java.io.File home(Context c, Game g) {
        java.io.File ext = base(c);
        return ext == null ? null : new java.io.File(ext, g.id);
    }

    /** True when the game runs inside this app from downloaded packs (its code and the runtime are both here). */
    static boolean packed(Context c, Game g) { return hosted(c, g) != null; }

    /** The pack of this kind that the game pack names in its "requires", or null when it names none or it is not here. */
    private static java.io.File needed(Context c, java.io.File game, String kind) {
        try {
            org.json.JSONArray req = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(
                    new java.io.File(game, "pack.json").toPath()), java.nio.charset.StandardCharsets.UTF_8)).optJSONArray("requires");
            for (int i = 0; req != null && i < req.length(); i++) {
                org.json.JSONObject o = req.getJSONObject(i);
                if (kind.equals(o.optString("kind"))) return Packs.current(c, kind, o.optString("id"));
            }
        } catch (java.io.IOException | org.json.JSONException | RuntimeException ignored) {}
        return null;
    }

    /**
     * The start of a game that runs inside this app, or null when its packs are not on the device. The host
     * (host/android, own process) loads the libraries from the pack folders; the driver pack is optional.
     */
    static Intent hosted(Context c, Game g) {
        java.io.File game = Packs.current(c, "game", g.id);
        if (game == null) return null;
        java.io.File home = home(c, g);
        if (home == null) return null;
        java.io.File runtime = needed(c, game, "runtime"), driver = needed(c, game, "driver");
        if (runtime == null) return null;
        Intent in = new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(c.getPackageName(), HOST));
        if (c.getPackageManager().resolveActivity(in, 0) == null) return null;
        in.putExtra("game", g.id).putExtra("game_pack", game.getPath()).putExtra("runtime_pack", runtime.getPath())
                .putExtra("game_root", home.getPath()).putExtra("files", home.getPath());
        // The player's driver (Drivers): ours, the device's own (no driver handed over), or theirs with our loader.
        String use = Drivers.effective(c);
        if (driver != null && Drivers.EMERGENCE.equals(use)) in.putExtra("driver_pack", driver.getPath());
        else if (driver != null && Drivers.CUSTOM.equals(use))
            in.putExtra("driver_pack", Drivers.customDir(c).getPath()).putExtra("driver_hooks", driver.getPath());
        in.putExtra("en.driver_choice", use);
        String spoken = language(c, g), spanish = "es".equals(spoken) ? Spanish.forGame(c, g) : null;
        in.putExtra(EXTRA_LANGUAGE, spoken);
        if (spanish != null) in.putExtra(Spanish.EXTRA, spanish);
        in.putExtra(Graphics.EXTRA, Graphics.effective(c));
        int frameRate = FrameRates.chosen(c, g.id);
        if (frameRate != 30) in.putExtra(org.emergencenative.host.FrameRate.EXTRA, String.valueOf(frameRate));
        // Motion blur in cutscenes, only when the player chose it (off everywhere by default, 2026-12-04).
        if (Prefs.get(c).getBoolean(Prefs.CINEMATIC_BLUR, false)) in.putExtra("en.cinematic_blur", "1");
        // Bot teammates in Horde, per game, only when the player chose them (Settings > In game).
        if (Prefs.get(c).getBoolean(Prefs.HORDE_BOTS + g.id, false)) in.putExtra("en.horde_bots", "1");
        // How the 16:9 picture meets a screen of another shape: fit, zoom or stretch (Settings > Picture).
        in.putExtra("en.screen_fit", Prefs.screenFit(c));
        // Every controller plays as player 1, unless the player turned on split-screen (Settings > Playing).
        in.putExtra("en.split_pads", Prefs.get(c).getBoolean(Prefs.SPLIT_PADS, false) ? "1" : "0");
        TouchSettings.launchExtras(c, in);
        // Gyro aim, only when the player switched it on (off by default) and the device has a gyroscope.
        String gyro = Prefs.gyroAim(c);
        if (!"off".equals(gyro) && org.libsdl.app.GyroAim.available(c))
            in.putExtra("en.gyro_aim", gyro).putExtra("en.gyro_gain", String.valueOf(Prefs.gyroGain(c)));
        // The player's own quick keys (Settings > In game > Quick keys); without the extra the game uses the standard ones.
        String quick = Prefs.get(c).getString(Prefs.QUICK_KEYS, null);
        if (quick != null) in.putExtra(org.emergencenative.host.QuickBinds.EXTRA, quick);
        // The player's own buttons (Settings > In game > Buttons), and the performance overlay, when chosen.
        String buttons = Prefs.get(c).getString(Prefs.PAD_MAP, null);
        if (buttons != null) in.putExtra(org.emergencenative.host.PadMap.EXTRA, buttons);
        int perf = Prefs.get(c).getInt(Prefs.PERF_HUD, 0);
        if (perf > 0) in.putExtra(org.emergencenative.host.PerfHud.EXTRA, String.valueOf(perf));
        // The "faster picture" setting was removed after 0.7.5 (it never worked); --en.render_scale in test options still does.
        String name = Prefs.cleanName(Prefs.get(c).getString(Prefs.PLAYER_NAME, ""));
        if (!name.isEmpty()) in.putExtra(EXTRA_PLAYER, name);
        return in;
    }

    /** Launch extra carrying the player's name (already cleaned: 1-15 letters, digits, spaces). The game uses it as its profile name. */
    static final String EXTRA_PLAYER = "en.player_name";
    /** Launch extra carrying the language the game should use: a lowercase tag from {@link #LANGUAGES}, "en" when in doubt. */
    static final String EXTRA_LANGUAGE = "en.language";

    // ---- Demo fixtures: synthetic values for design review only. Never used unless asked for by name. ----
    private Status fixture(Game g) {
        Status s = new Status();
        boolean three = g.id.equals("gow3");
        switch (demo) {
            case "empty": break;
            case "setup":   // every game waits to be set up: the found-files screens over real finds, installs untouched
                s.state = State.NEEDS_SETUP; s.experimental = !three; break;
            case "all":
                s.state = State.READY; s.experimental = !three; sizes(s, g); break;
            case "running":
                if (three) { s.state = State.RUNNING; s.experimental = true; sizes(s, g);
                    s.note = T.t("Act I · Anchored. Saved at the last checkpoint."); }
                break;
            case "importing":
                if (three) { s.state = State.IMPORTING; s.progress = 0.62f; s.note = T.t("Checking and copying your game files. You can leave this screen."); }
                break;
            case "error":
                if (three) { s.state = State.ERROR; s.problem = T.t("Title Update 6 is missing");
                    s.note = T.t("This build needs the matching Title Update 6. Add it in Set up."); sizes(s, g); }
                break;
            default: // "showcase"
                if (three) {
                    s.state = State.READY; s.experimental = true; sizes(s, g); s.version = "0.2 bring-up";
                    s.note = T.t("Your files are checked. Campaign performance is still being improved.");
                } else if (g.id.equals("gowj")) {
                    s.state = State.NEEDS_SETUP; s.experimental = true;
                    s.note = T.t("Point Emergence Native at your own copy of the game to continue.");
                }
        }
        if (s.state == State.COMING) s.note = SOON;
        return s;
    }

    private static void sizes(Status s, Game g) {
        long gb = 1L << 30;
        s.gameBytes = g.id.equals("gow3") ? 7 * gb + 412 * (gb >> 10) : g.id.equals("gow2") ? 6 * gb + gb / 2 : g.id.equals("gow1") ? 5 * gb + gb / 4 : 6 * gb;
        s.saveBytes = 3L << 20;
        s.cacheBytes = g.id.equals("gow3") ? 486L << 20 : 120L << 20;
    }

    static String size(long bytes) {
        if (bytes < 0) return T.t("Not reported");
        if (bytes >= 1L << 30) return String.format(java.util.Locale.ROOT, "%.1f GB", bytes / (double) (1L << 30));
        return Math.max(1, Math.round(bytes / (double) (1L << 20))) + " MB";   // rounded, not cut: 2.9 MB reads 3 MB
    }
}
