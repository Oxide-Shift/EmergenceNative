// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;

/**
 * Installing a game = turning the player's own files into this app's working copy. This class is the hook
 * between the interface and the code that does the work; the work itself arrives with each game.
 *
 * What a game provides: a class org.emergencenative.frontend.host.&lt;Id&gt;Install (for example host.Gow3Install)
 * with a public no-argument constructor that implements {@link Worker}. Nothing else has to be registered:
 * {@link #worker} finds it by name, the same way {@link Games#launch} finds host.&lt;Id&gt;Activity.
 *
 * What the worker does (Gears 3, as the development build lays it out today): read the folder the player
 * chose, copy the extracted disc files to &lt;files&gt;/game, put the title update's default.xexp next to them and
 * the rest of the update in &lt;files&gt;/update, then check the copy. It reports through {@link Sink} and never
 * touches the interface. Shader preparation is not part of the install; the game does it when it starts.
 */
final class Install {
    /** The stages every game's install is shown as. A worker may skip one; it may not invent another. */
    enum Stage {
        INSPECT(T.t("Inspecting your files"), T.t("Looking at the folder you chose"), 0.02f),
        COPY(T.t("Copying game files"), T.t("Your originals are not changed"), 0.66f),
        UPDATE(T.t("Applying the title update"), T.t("Matching the game to this version"), 0.02f),
        VERIFY(T.t("Checking every file"), T.t("Making sure the copy is complete"), 0.28f),
        FINISH(T.t("Finishing"), T.t("Putting everything in place"), 0.02f);

        final String title, sub;
        /** Share of the whole bar. A guess at relative duration; the time estimate corrects itself as it runs. */
        final float weight;
        Stage(String title, String sub, float weight) { this.title = title; this.sub = sub; this.weight = weight; }
        float before() {
            float f = 0;
            for (Stage s : values()) { if (s == this) break; f += s.weight; }
            return f;
        }
    }

    /** One moment of an install. Immutable, so the interface can read it from any thread. */
    static final class Progress {
        final Stage stage;
        final long bytesDone, bytesTotal;
        final int filesDone, filesTotal;
        final String item;
        Progress(Stage stage, long bytesDone, long bytesTotal, int filesDone, int filesTotal, String item) {
            this.stage = stage; this.bytesDone = bytesDone; this.bytesTotal = bytesTotal;
            this.filesDone = filesDone; this.filesTotal = filesTotal; this.item = item;
        }
        float fraction() {
            float in = bytesTotal > 0 ? Math.max(0f, Math.min(1f, bytesDone / (float) bytesTotal)) : 0f;
            return stage.before() + stage.weight * in;
        }
    }

    /** Where a worker reports. Totals may be 0 while they are not known; the bar then waits at the stage's start. */
    interface Sink {
        void report(Stage stage, long bytesDone, long bytesTotal, int filesDone, int filesTotal, String item);
        /** True once the player asked to stop. Check it between files; remove your own staging files and return. */
        boolean cancelled();
    }

    /** A failure the player can act on. The message is shown as written, so write it for the player. */
    static final class Problem extends Exception {
        Problem(String message) { super(message); }
    }

    /**
     * The work. Runs on its own thread. Returns when everything is in place; throws {@link Problem} for anything
     * the player should read (wrong folder, title update missing, not enough space). The previous working copy
     * must stay usable until the new one is complete.
     */
    interface Worker {
        void run(Context app, Games.Game game, Uri source, Sink sink) throws Exception;
    }

    static final class Job implements Sink {
        final Games.Game game;
        /** A pretend install for looking at the screen. Always labelled; nothing is read or written. */
        final boolean preview;
        final long startedAt = SystemClock.elapsedRealtime();
        volatile Progress now = new Progress(Stage.INSPECT, 0, 0, 0, 0, null);
        volatile String error;
        volatile boolean done, stopped, needsUpdate;
        private volatile boolean cancel;
        private volatile long endedAt;

        // Estimate, kept by the interface thread only.
        private long markAt, rateAt, rateBytes = -1;
        private float markFraction = -1, left = -1, speed = -1;
        private Stage rateStage;

        Job(Games.Game game, boolean preview) { this.game = game; this.preview = preview; }

        @Override public void report(Stage stage, long bytesDone, long bytesTotal, int filesDone, int filesTotal, String item) {
            now = new Progress(stage, bytesDone, bytesTotal, filesDone, filesTotal, item);
        }
        @Override public boolean cancelled() { return cancel; }

        void cancel() { cancel = true; }
        boolean running() { return !done && !stopped && error == null; }
        long elapsedMs() { return (running() ? SystemClock.elapsedRealtime() : endedAt) - startedAt; }
        /** When it ended (elapsed-realtime clock), or 0 while it runs. */
        long endedAt() { return endedAt; }

        /** Call a few times a second while the screen is up: keeps the estimate and the speed current. */
        void tick() {
            if (!running()) return;
            Progress p = now;
            long t = SystemClock.elapsedRealtime();
            float f = p.fraction();
            if (markFraction < 0) { if (f > 0) { markFraction = f; markAt = t; } }
            else if (f - markFraction >= 0.012f && t - markAt >= 4000) {
                // Only spoken once throughput has had time to settle; then eased so it does not jump about.
                float raw = (t - markAt) / 1000f * (1f - f) / (f - markFraction);
                left = left < 0 ? raw : left + (raw - left) * 0.06f;
            }
            if (p.stage != rateStage || rateBytes < 0) { rateStage = p.stage; rateBytes = p.bytesDone; rateAt = t; }
            else if (t - rateAt >= 1000) {
                float raw = (p.bytesDone - rateBytes) * 1000f / (t - rateAt);
                speed = speed < 0 ? raw : speed + (raw - speed) * 0.35f;
                rateBytes = p.bytesDone; rateAt = t;
            }
        }
        /** Seconds left, or -1 while it cannot be said honestly yet. */
        float secondsLeft() { return left; }
        /** Bytes per second in the current stage, or -1. */
        float speed() { return speed; }

        private void end() { endedAt = SystemClock.elapsedRealtime(); }
    }

    /** The one install that is running or has just ended. Survives screen changes; not the process. */
    static volatile Job job;

    static Job running(Games.Game g) {
        Job j = job;
        return j != null && j.game == g && j.running() ? j : null;
    }

    /** The game's own install code when this version contains it, otherwise null. */
    static Worker worker(Games.Game g) {
        String name = Install.class.getPackage().getName() + ".host."
                + Character.toUpperCase(g.id.charAt(0)) + g.id.substring(1) + "Install";
        try { return (Worker) Class.forName(name).getDeclaredConstructor().newInstance(); }
        catch (ReflectiveOperationException | ClassCastException e) { return hosted(g); }
    }

    /**
     * The install code that comes with the game host (host/android): org.emergencenative.host.&lt;Id&gt;Install with
     * a static run(Context, Uri, File root, InstallSink). Found by name, so the launcher builds without it.
     */
    private static Worker hosted(Games.Game g) {
        final java.lang.reflect.Method run;
        final Class<?> sinkType;
        try {
            sinkType = Class.forName("org.emergencenative.host.InstallSink");
            run = Class.forName("org.emergencenative.host." + Character.toUpperCase(g.id.charAt(0)) + g.id.substring(1) + "Install")
                    .getMethod("run", Context.class, Uri.class, java.io.File.class, sinkType);
        } catch (ReflectiveOperationException | LinkageError e) { return null; }
        return (app, game, source, sink) -> {
            java.io.File root = Games.home(app, game);
            if (root == null) throw new Problem(T.t("The device's storage is not available right now. Try again in a moment."));
            final Stage[] stages = Stage.values();
            // Time spent in each stage, for the journal: where an install's minutes go (owner, 2026-12-06: faster
            // installs, above all to microSD cards).
            final long[] spent = new long[stages.length];
            final long[] mark = {SystemClock.elapsedRealtime(), -1};
            Object theirs = java.lang.reflect.Proxy.newProxyInstance(sinkType.getClassLoader(), new Class<?>[]{sinkType}, (proxy, m, args) -> {
                if (m.getName().equals("cancelled")) return sink.cancelled();
                if (m.getName().equals("note")) { Journal.note((String) args[0], (String) args[1]); return null; }
                if (m.getName().equals("warn")) {
                    Prefs.get(app).edit().putString(WARNING, Problems.of((String) args[0], (String) args[1], (String[]) args[2], game)).apply();
                    tellWarning(app, 1500);
                    return null;
                }
                if (m.getName().equals("report")) {
                    int s = Math.max(0, Math.min(stages.length - 1, (Integer) args[0]));
                    long now = SystemClock.elapsedRealtime();
                    if (s != mark[1]) { if (mark[1] >= 0) spent[(int) mark[1]] += now - mark[0]; mark[0] = now; mark[1] = s; }
                    sink.report(stages[s], (Long) args[1], (Long) args[2], (Integer) args[3], (Integer) args[4], (String) args[5]);
                    return null;
                }
                return m.getName().equals("hashCode") ? (Object) System.identityHashCode(proxy) : m.getName().equals("equals") ? (Object) (proxy == args[0]) : "install sink";
            });
            try {
                run.invoke(null, app, source, root, theirs);
                if (mark[1] >= 0) spent[(int) mark[1]] += SystemClock.elapsedRealtime() - mark[0];
                StringBuilder st = new StringBuilder();
                for (int i = 0; i < stages.length; i++) st.append(stages[i].name().toLowerCase(java.util.Locale.ROOT)).append(' ')
                        .append(String.format(java.util.Locale.ROOT, "%.1f", spent[i] / 1000f)).append("s, ");
                boolean fromCard = source.getPath() != null && !source.getPath().startsWith("/storage/emulated/");
                boolean toCard = !root.getPath().startsWith("/storage/emulated/");
                Journal.note("install timing", game.id + ": " + st + "from " + (fromCard ? "card" : "device") + " to " + (toCard ? "card" : "device"));
                // The game's own pictures for the library, from the files just installed.
                GameArt.harvestAll(app, game, new java.io.File(root, "game"));
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { GameArt.trim(); GameArt.load(app); });
            }
            catch (java.lang.reflect.InvocationTargetException e) {
                Throwable t = e.getCause();
                // Their InstallProblem is written for the player; anything else is ours to word.
                if (t != null && t.getClass().getName().equals("org.emergencenative.host.InstallProblem")) throw new Problem(Problems.of(t, game));
                if (t instanceof Exception) throw (Exception) t;
                throw e;
            }
        };
    }

    static Job start(Context c, final Games.Game g, final Uri source, final Worker w, boolean preview) {
        Job old = job;
        if (old != null && old.running()) return old;
        final Job j = new Job(g, preview);
        final Context app = c.getApplicationContext();
        job = j;
        Thread t = new Thread(() -> {
            try {
                w.run(app, g, source, j);
                if (!preview) {
                    // Publish this with done. The finish screen must not wait for a card read or an old status.
                    java.io.File home = Games.home(app, g);
                    j.needsUpdate = home != null && Games.waitsForUpdate(home);
                    Games.forgetSizes(app, g);
                    fillAchievementLists(app);
                }
                if (j.cancel) j.stopped = true; else j.done = true;
            } catch (Problem e) {
                j.error = e.getMessage();
            } catch (Exception e) {
                // The player gets a plain sentence; the cause goes where a developer or a crash report can find it.
                android.util.Log.w("EmergenceNative", "install of " + g.id + " stopped", e);
                Journal.note("install stopped", g.id + ": " + e.getClass().getSimpleName());
                j.error =T.t("The install stopped unexpectedly. Your original files are unchanged.");
            }
            j.end();
            if (!preview) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                MainActivity a = MainActivity.live;
                if (a != null && a.games != null) { a.games.filesChanged(g); a.refreshSoon(); }
            });
        }, "install-" + g.id);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
        return j;
    }

    /** An install's warning the player has not seen yet: kept, so that closing the launcher first does not lose it. */
    private static final String WARNING = "installWarning";

    /**
     * Shows the stored {@link #WARNING} once: when no install runs and the launcher is on screen with nothing else to
     * answer (not over the walkthrough, a dialog or a game). Asked after an install that left one and at each start.
     */
    private static void tellWarning(Context app, long wait) {
        if (!Prefs.get(app).contains(WARNING)) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            String text = Prefs.get(app).getString(WARNING, null);
            Job j = job;
            MainActivity a = MainActivity.live;
            if (text == null) return;
            if (j != null && j.running() || a == null || a.isFinishing() || a.isDestroyed() || a.getWindow().getDecorView().getWindowVisibility() != android.view.View.VISIBLE
                    || a.dialogOpen() || a.inTour() || MainActivity.hostedRunning(a)) { tellWarning(app, 1500); return; }
            Prefs.get(app).edit().remove(WARNING).apply();
            Screens.info(a, T.t("Installed, but some files differ"), text);
        }, wait);
    }

    /** Pretend install with Gears 3-sized numbers, about 45 seconds. For Settings and design review only. */
    static final Worker PREVIEW = (app, game, source, sink) -> {
        final long total = 7_930_000_000L;
        final int files = 2592;
        float[] seconds = {2.2f, 27f, 1.6f, 11f, 1.8f};
        Stage[] all = Stage.values();
        for (int s = 0; s < all.length; s++) {
            boolean counted = all[s] == Stage.COPY || all[s] == Stage.VERIFY;
            long begin = SystemClock.elapsedRealtime();
            while (true) {
                if (sink.cancelled()) return;
                float f = Math.min(1f, (SystemClock.elapsedRealtime() - begin) / (seconds[s] * 1000f));
                // Uneven on purpose, like real storage: a slow start and a dip in the middle.
                float eased = counted ? (float) (f - 0.035 * Math.sin(f * Math.PI * 6)) : f;
                eased = Math.max(0f, Math.min(1f, eased));
                int n = Math.round(eased * files);
                sink.report(all[s], (long) (eased * total), total, counted ? n : 0, counted ? files : 0,
                        counted ? "GearGame/CookedXenon/package_" + String.format(java.util.Locale.ROOT, "%04d", Math.max(1, n)) : null);
                if (f >= 1f) break;
                Thread.sleep(60);
            }
        }
    };

    // ---- Removing a game ----

    /**
     * Takes a game off the device: its working copy of the game files, the title update and the caches, and
     * the pictures taken from it. Saves and settings stay unless the player asked for everything.
     * Returns the bytes freed. The player's original files, wherever they keep them, are never touched.
     */
    static long remove(Context app, Games.Game g, boolean everything) {
        java.io.File ext = Games.base(app);
        long freed = 0;
        if (ext != null) {
            for (String part : everything ? new String[]{"game", "update", "cache", "logs", "achievements", "user"}
                    // Extra content the player added sits beside the profile in user/: it is game content, large,
                    // and can be added again from the player's own file, so it goes with the game either way.
                    : new String[]{"game", "update", "cache", "logs", "user/0000000000000000"})
                freed += wipe(new java.io.File(ext, g.id + "/" + part));
            freed += wipe(new java.io.File(ext, g.id + "/en_hashes.txt"));   // belongs to the game files (edited config bundles)
            freed += wipe(new java.io.File(ext, "import/" + g.id));
        }
        freed += wipe(new java.io.File(app.getFilesDir(), "art/" + g.id));
        return freed;
    }

    /** After {@link #remove}, on the main thread: the pictures and sizes the launcher holds for the game are let go. */
    static void removed(Context app, Games.Game g) {
        GameArt.trim();
        GameArt.load(app);
        Games.forgetSizes(app, g);
    }

    // ---- Achievement lists ----

    /**
     * Every installed game's achievement list (names, texts, icons) read from its own default.xex when it has none
     * yet, on a background thread: on each start and after each install. Until 2026-12-06 only the Gears 3 install
     * wrote it, so the other games' walls (and the lower screen with them) stayed empty until each game first ran
     * (owner: "That menu needs to be full when we first look in"). The game's engine replaces it with the title
     * update's list later, as before. Nothing is written for a game that already has one.
     */
    static void fillAchievementLists(Context c) {
        final Context app = c.getApplicationContext();
        synchronized (Install.class) {
            if (filling) { fillAgain = true; return; }   // a game installed meanwhile gets its turn right after
            filling = true;
        }
        new Thread(() -> {
            try { do { fillAgain = false; fillLists(app); } while (fillAgain); }
            finally { synchronized (Install.class) { filling = false; } }
        }, "achievement-lists").start();
    }

    private static volatile boolean filling, fillAgain;
    /** Games whose list could not be read in this run of the app: said on their pages, not tried again and again. */
    private static final java.util.Set<String> UNREAD = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static boolean listUnread(Games.Game g) { return UNREAD.contains(g.id); }

    private static void fillLists(Context app) {
        {
            int filled = 0;
            for (Games.Game g : Games.ALL) {
                java.io.File root = Games.home(app, g);
                java.io.File xex = root == null ? null : new java.io.File(root, "game/default.xex");
                if (xex == null || !xex.isFile()) continue;
                try {
                    int n = org.emergencenative.host.AchievementCatalog.write(xex, Saves.titleId(g), new java.io.File(root, "achievements"), 1);
                    if (n > 0) { filled++; UNREAD.remove(g.id); Journal.note("achievements", g.id + ": " + n + " read from the game's files"); }
                    else if (Achievements.load(app, g) == null && UNREAD.add(g.id)) { filled++; Journal.note("achievements", g.id + ": no list found in the game's files"); }
                } catch (Exception | LinkageError | OutOfMemoryError e) {
                    if (UNREAD.add(g.id)) filled++;   // the page says so instead of waiting
                    Journal.note("achievements", g.id + ": list not read: " + e.getClass().getSimpleName() + (e instanceof java.io.FileNotFoundException || e.getMessage() == null ? "" : ", " + e.getMessage()));
                }
            }
            if (filled > 0) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                MainActivity a = MainActivity.live;
                if (a != null && !a.isFinishing()) a.refreshSoon();
            });
        }
    }

    // ---- After the process was killed mid-install ----

    private static boolean swept;

    /**
     * Once per process, before any install can start: an install whose process was killed (Android's low-memory
     * killer, 2026-12-06, mid-copy from a microSD card) never ran its own clean-up, so its staging folders (up to a
     * whole game) stay on storage. They are renamed aside here at once (fast, so a new install cannot trip over
     * them) and deleted on a background thread. A swap cut off halfway (old folder moved aside, new one not yet in
     * place) is put back. Both storage places are looked at, device and microSD card.
     */
    static void sweepLeftovers(Context c) {
        if (swept) return;
        swept = true;
        tellWarning(c.getApplicationContext(), 8000);   // after the opening
        Job j = job;
        if (j != null && j.running()) return;
        final java.util.List<java.io.File> trash = new java.util.ArrayList<>();
        for (java.io.File ext : c.getExternalFilesDirs(null)) {
            if (ext == null) continue;
            for (Games.Game g : Games.ALL) {
                java.io.File root = new java.io.File(ext, g.id);
                if (!root.isDirectory()) continue;
                for (String name : new String[]{"game", "update"}) {
                    java.io.File now = new java.io.File(root, name), old = new java.io.File(root, name + ".previous");
                    if (!old.exists()) continue;
                    if (!now.exists() && old.renameTo(now)) Journal.note("install clean-up", g.id + ": put back " + name + " from an install cut off while swapping");
                    else aside(old, trash);
                }
                aside(new java.io.File(root, "game.installing"), trash);
                aside(new java.io.File(root, "update.installing"), trash);
                aside(new java.io.File(root, "en_hashes.txt.installing"), trash);
                aside(new java.io.File(root, "game/default.xexp.installing"), trash);
                java.io.File[] kids = root.listFiles();   // left by a clean-up that was itself cut off
                if (kids != null) for (java.io.File k : kids) if (k.getName().endsWith(".stale")) trash.add(k);
                stagedAddons(new java.io.File(root, "user"), trash, 0);   // an add-on (RAAM's Shadow) cut off mid-install
            }
            java.io.File[] top = ext.listFiles();   // an add-on's zip cut off while unpacking (Addons)
            if (top != null) for (java.io.File k : top)
                if (k.getName().startsWith("addon-") && (k.getName().endsWith(".unpacking") || k.getName().endsWith(".stale"))) aside(k, trash);
        }
        if (trash.isEmpty()) return;
        new Thread(() -> {
            long freed = 0;
            for (java.io.File f : trash) freed += wipe(f);
            Journal.note("install clean-up", "removed what an interrupted install left: " + trash.size() + " item(s), " + (freed >> 20) + " MB");
        }, "install-clean-up").start();
    }

    /** Add-on staging folders (Gow3Addons: user/.../00000002/&lt;id&gt;.installing), a few levels down. */
    private static void stagedAddons(java.io.File dir, java.util.List<java.io.File> trash, int depth) {
        if (depth > 5) return;
        java.io.File[] kids = dir.listFiles();
        if (kids == null) return;
        for (java.io.File k : kids) {
            if (!k.isDirectory() || java.nio.file.Files.isSymbolicLink(k.toPath())) continue;
            if (k.getName().endsWith(".installing")) aside(k, trash);
            else if (k.getName().endsWith(".stale")) trash.add(k);
            else stagedAddons(k, trash, depth + 1);
        }
    }

    private static void aside(java.io.File f, java.util.List<java.io.File> trash) {
        if (f.getName().endsWith(".stale")) { trash.add(f); return; }
        if (!f.exists()) return;
        java.io.File to = new java.io.File(f.getParentFile(), f.getName() + "." + System.currentTimeMillis() + ".stale");
        trash.add(f.renameTo(to) ? to : f);
    }

    private static long wipe(java.io.File f) {
        if (!f.exists()) return 0;
        long n = 0;
        java.io.File[] kids = f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath()) ? f.listFiles() : null;
        if (kids != null) for (java.io.File k : kids) n += wipe(k);
        long size = f.isFile() ? f.length() : 0;
        return f.delete() ? n + size : n;
    }

    /** True when this game still runs from its separate development build (its own Android package). */
    static boolean separate(Context app, Games.Game g) {
        try { app.getPackageManager().getApplicationInfo(g.pkg(), 0); return true; }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { return false; }
    }

    // ---- Title updates ----

    /**
     * The one update a game's code in this app was built against. The player brings the file; it is recognised
     * by its fingerprint, never by its name alone. The values are facts about the file, not the file.
     */
    static final class TitleUpdate {
        final String name, version, file, sha256;
        final long bytes;
        /**
         * The same update for the other disc pressings this app installs (file name, SHA-256), one package per
         * pressing and all the same size. Each pressing with its own package is the same game code (compared
         * 2026-12-09); the install code checks that the package found belongs to the disc it installs.
         */
        final String[][] others;
        TitleUpdate(String name, String version, String file, long bytes, String sha256, String[]... others) {
            this.name = name; this.version = version; this.file = file; this.bytes = bytes; this.sha256 = sha256; this.others = others;
        }

        /** The package file name of the pressing whose update has this SHA-256, or null when it is none of them. */
        String fileFor(String sha) {
            if (sha256.equalsIgnoreCase(sha)) return file;
            for (String[] o : others) if (o[1].equalsIgnoreCase(sha)) return o[0];
            return null;
        }
    }

    private static final TitleUpdate GOW3 = new TitleUpdate(T.t("Title Update 6"), "0.0.6.11",
            "TU_16L625B_000001C000000.00000000001GB", 3399680L,
            "E77418E083A300F5684BA130948CA6F2B2A964A53C77C1DD1B83DFCF4DD0A204",
            new String[]{"TU_16L625B_000000O000000.00000000001G6", "1DA8BA248E9153500C56313312D55C68C6D22E924460CC8FB912D53B1CECEFAD"},
            new String[]{"TU_16L625B_000000K000000.00000000001G5", "38D4F03FC08555C890D6F351112D2674978BC1A968E7A051B58A48990B200C26"},
            new String[]{"TU_16L625B_0000018000000.00000000001GA", "DB73FCA5EF0CF7DCAFE01E25D40466F26CC23FBBCE60BC888FF86985EF3BB044"},
            new String[]{"TU_16L625B_0000014000000.00000000001G9", "197283841B23C9A0515253917C7D34176EACDECA091A036DA307091A3D01899C"},
            new String[]{"TU_16L625B_000000S000000.00000000001G7", "4EE44EC628071D0778C6F470419548DEDBCD474B1AC70D7C2F12B42E462D1CE7"});

    /** The update this version needs for a game, or null when it needs none (or the game is not here yet). */
    static TitleUpdate titleUpdate(Games.Game g) {
        return "gow3".equals(g.id) ? GOW3 : "gowj".equals(g.id) ? GOWJ : "gow1".equals(g.id) ? GOW1 : "gow2".equals(g.id) ? GOW2 : null;
    }

    // Gears of War 2's last update. One package per pressing; the first is the one for media ID 63AF211E, the pressing
    // this version was built from, then the two European pressings'.
    private static final TitleUpdate GOW2 = new TitleUpdate("Title Update 6", "0.0.6.5",
            "TU_16L621D_000000K000000.00000000001G5", 2846720L,
            "167895B1778B24A2D3824FEB260E338492E1A6C366D4644D15C74D24B82EFBA0",
            new String[]{"TU_16L621D_000000O000000.00000000001G6", "F893633F3E1BEB9DBDB16790DA99AE31E487040998B3D3DEB5C6F96D7D71FA1B"},
            new String[]{"TU_16L621D_000000S000000.00000000001G7", "6DF5CF08AF5620AB3CF3462F2E9C4EBBE74A78150CDFA3D8B6E9F7233B1E57C4"});

    // Gears of War's last update: one package, for the pressing with media ID 76E9DF5B.
    private static final TitleUpdate GOW1 = new TitleUpdate("Title Update 5", "0.0.5.1",
            "TU_16L61UL_0000004000000.0000000000181", 3723264L,
            "F1AB23EC7044607FCBDAD95FF75BD9CD610A55B1865E68E638390CD2D18C57FE");

    // Judgment's last update. A console hands out a different package per disc pressing; the first is the one for
    // the pressing this version was built from (media ID 3528321A), then the four other pressings it installs.
    private static final TitleUpdate GOWJ = new TitleUpdate("Title Update 4", "0.0.4.3",
            "TU_16L62H6_000000C000000.0000000000103", 3264512L,
            "FA0191DF091D48D296F101F5245A1D71E3BBCF5CE1738E129D736DA055E305C2",
            new String[]{"TU_16L62H6_0000014000000.0000000000109", "654E1E92C532AD86A5359D0D83EF2BEDACA21AE0EB113850A02D370364603142"},
            new String[]{"TU_16L62H6_000001C000000.000000000010B", "B837B8611068D56BD5E484C9CF82DCADD1117BAF891BC16EA991F128868E47DD"},
            new String[]{"TU_16L62H6_000000S000000.0000000000107", "93C413B2BF51C84BE515E68C43AF30EB5066FA89AF707E7AB9B81473B59B1DE3"},
            new String[]{"TU_16L62H6_000000K000000.0000000000105", "184C6F8B370A69B0B311BF63DA2F08717BA8E903DC1360854A21617CF5441780"});

    /**
     * Checks a file the player picked. Returns null when it is exactly the expected update, otherwise a sentence
     * for the player. Reads the whole file; call it off the interface thread. Install workers use the same check.
     */
    static String mismatch(Context c, Uri file, TitleUpdate tu) {
        return check(c, file, tu)[0];
    }

    /** The package file name the picked file is (one pressing's update), or null when it is not one of them. */
    static String packageName(Context c, Uri file, TitleUpdate tu) {
        return check(c, file, tu)[1];
    }

    /** {sentence for the player or null, package file name or null}: both answers from one read of the file. */
    static String[] check(Context c, Uri file, TitleUpdate tu) {
        String[] r = new String[2];
        r[0] = checkInto(c, file, tu, r);
        return r;
    }

    private static String checkInto(Context c, Uri file, TitleUpdate tu, String[] r) {
        try (java.io.InputStream in = c.getContentResolver().openInputStream(file)) {
            if (in == null) return T.t("The file could not be opened.");
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            long total = 0;
            for (int n; (n = in.read(buf)) > 0; ) {
                md.update(buf, 0, n);
                total += n;
                if (total > tu.bytes) break;   // already too large to be it; no need to read a whole disc image
            }
            if (total != tu.bytes)
                return T.t("This is a different file. ") + tu.name + T.t(" is ") + String.format(java.util.Locale.US, "%,d", tu.bytes)
                        + T.t(" bytes; this one is ") + (total > tu.bytes ? "larger" : String.format(java.util.Locale.US, "%,d", total) + T.t(" bytes"))
                        + T.t(". Updates for another region or an older update will not work.");
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02X", b));
            r[1] = tu.fileFor(hex.toString());
            return r[1] != null ? null
                    : T.t("The size is right but the contents differ, so the file is damaged or has been changed. Provide a complete, unchanged copy.");
        } catch (java.io.IOException | RuntimeException | java.security.NoSuchAlgorithmException e) {
            // RuntimeException, not only SecurityException: the system's file store refuses a download still under
            // way or a file in its bin with an IllegalStateException ("Only owner is able to interact with
            // pending/trashed item"). Uncaught on the checking thread, that closed the launcher (a phone on 0.7.2,
            // twice on 2026-12-25, from both places that check a picked title update).
            Journal.note("title update check", "picked file not readable: " + e.getClass().getSimpleName());
            return T.t("The file could not be read.");
        }
    }

    private Install() {}
}
