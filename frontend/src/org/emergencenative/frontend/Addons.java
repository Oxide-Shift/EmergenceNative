// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Extra content for a game (story add-ons, skin packs): always optional. A game is complete without any of
 * it, Set up never asks for it, and the game starts the same with none, some or all of it installed.
 *
 * What exists for a game, how a package is recognised and where it goes is the game's own knowledge and lives
 * with its host code: a class org.emergencenative.host.&lt;Id&gt;Addons with
 *   static String[][] list()                         rows of { id, title, one sentence, size as text }
 *   static boolean installed(File files, File gameRoot, String id)
 *   static void install(Context, Uri source, File files, File gameRoot, String id, InstallSink)
 *   static long remove(File files, File gameRoot, String id)
 *   static String[] contentIds()                     each row's content id (40 hex digits), in list() order
 * (contentIds is how the file finder tells one package from another; a host without it offers its add-ons by
 * the file picker only.)
 * Found by name, so the launcher builds and runs without it (the game then simply offers nothing extra).
 */
final class Addons {
    private Addons() {}

    static final class Addon {
        final String id, title, about, size;
        /** The content id in the package's header (40 hex digits, upper case), or "" when the game's code does not say. */
        final String contentId;
        /** What its tile shows: a number of maps ("5"), "story", "key", or "" for a plain one. */
        final String tile;
        Addon(String id, String title, String about, String size, String contentId, String tile) {
            this.id = id; this.title = title; this.about = about; this.size = size; this.contentId = contentId; this.tile = tile;
        }
    }

    /** A package that is one of a game's add-ons. */
    static final class Hit {
        final Games.Game game;
        final Addon addon;
        Hit(Games.Game g, Addon a) { game = g; addon = a; }
    }

    private static volatile java.util.Map<String, Hit> byContent;

    /** The content id in a package header (its first 0x340 bytes), as 40 upper-case hex digits; null when it is no package. */
    static String contentId(byte[] head) {
        if (head == null || head.length < ZipPackage.HEAD || !ZipPackage.isPackage(head)) return null;
        StringBuilder s = new StringBuilder(40);
        for (int i = 0; i < 20; i++) s.append(String.format(java.util.Locale.ROOT, "%02X", head[0x32C + i] & 0xff));
        return s.toString();
    }

    /** Which game's add-on a package is, by its header; null when it is none the games list. */
    static Hit byHeader(byte[] head) {
        String id = contentId(head);
        if (id == null) return null;
        java.util.Map<String, Hit> m = byContent;
        if (m == null) {
            m = new java.util.HashMap<>();
            for (Games.Game g : Games.ALL) for (Addon a : list(g)) if (!a.contentId.isEmpty()) m.put(a.contentId, new Hit(g, a));
            byContent = m;
        }
        return m.get(id);
    }

    /** One add-on install: running, or just ended. Survives screen changes, not the process. */
    static final class Job {
        final Games.Game game;
        final Addon addon;
        volatile long done, total;
        volatile String error;
        volatile boolean finished, cancel;
        /** Unpacking the package out of the player's zip, before the install itself. */
        volatile boolean unpacking;
        Job(Games.Game g, Addon a) { game = g; addon = a; }
        boolean running() { return !finished; }
        float fraction() { long t = total; return t <= 0 ? 0f : Math.max(0f, Math.min(1f, done / (float) t)); }
    }

    static volatile Job job;

    private static String key(Games.Game g, String id) { return g.id + "/" + id; }

    /** Add-ons whose install stopped this run, with the reason: "gow3/raam". Cleared when it is started again. */
    private static final java.util.concurrent.ConcurrentHashMap<String, String> stopped = new java.util.concurrent.ConcurrentHashMap<>();

    /** Why this add-on's install stopped this run, or null. */
    static String stopped(Games.Game g, String id) { return stopped.get(key(g, id)); }

    /** One add-on waiting its turn behind the one installing ("Add all", several found at once). */
    private static final class Waiting {
        final Games.Game game; final Addon addon; final Uri source;
        Waiting(Games.Game g, Addon a, Uri s) { game = g; addon = a; source = s; }
    }
    private static final java.util.ArrayDeque<Waiting> line = new java.util.ArrayDeque<>();

    /** Installs this add-on now, or after the ones already under way: they go one at a time. */
    static void queue(Context c, Games.Game g, Addon a, Uri source) {
        synchronized (line) {
            for (Waiting w : line) if (w.game == g && w.addon.id.equals(a.id)) return;
            Job j = job;
            if (j != null && j.running() && j.game == g && j.addon.id.equals(a.id)) return;
            line.add(new Waiting(g, a, source));
        }
        next(c.getApplicationContext());
    }

    /** How many are waiting behind the one installing. */
    static int waiting() { synchronized (line) { return line.size(); } }

    static boolean waiting(Games.Game g, String id) {
        synchronized (line) { for (Waiting w : line) if (w.game == g && w.addon.id.equals(id)) return true; }
        return false;
    }

    /** Stops the one installing and forgets the ones waiting. Nothing half-installed is kept. */
    static void stopAll() {
        synchronized (line) { line.clear(); }
        Job j = job;
        if (j != null && j.running()) j.cancel = true;
    }

    private static void next(Context app) {
        Waiting w;
        synchronized (line) {
            Job j = job;
            if (j != null && j.running()) return;
            w = line.poll();
        }
        if (w != null) start(app, w.game, w.addon, w.source);
    }

    private static Class<?> host(Games.Game g) {
        try { return Class.forName("org.emergencenative.host." + Character.toUpperCase(g.id.charAt(0)) + g.id.substring(1) + "Addons"); }
        catch (ReflectiveOperationException | LinkageError e) { return null; }
    }

    /** What this game offers beyond itself, most important first; empty when it offers nothing. */
    static List<Addon> list(Games.Game g) {
        ArrayList<Addon> out = new ArrayList<>();
        // Gears of War's two map packs are not offered (owner, 2026-12-23: "forego gears 1 maps - hidden"): its
        // Versus has no bots, so the maps need a second signed-in player the games here do not have. The host's
        // installer stays as it is; nothing lists, finds or offers the packs while this holds.
        if ("gow1".equals(g.id)) return out;
        Class<?> h = host(g);
        if (h == null) return out;
        try {
            String[][] rows = (String[][]) h.getMethod("list").invoke(null);
            String[] ids = null;
            try { ids = (String[]) h.getMethod("contentIds").invoke(null); } catch (ReflectiveOperationException | RuntimeException ignored) {}   // an older host
            if (rows != null) for (int i = 0; i < rows.length; i++) {
                String[] r = rows[i];
                if (r != null && r.length >= 2 && r[0] != null && r[1] != null)
                    out.add(new Addon(r[0], r[1], r.length > 2 && r[2] != null ? Problems.about(r[2]) : "", r.length > 3 && r[3] != null ? r[3] : "",
                            ids != null && i < ids.length && ids[i] != null ? ids[i].toUpperCase(java.util.Locale.ROOT) : "",
                            r.length > 4 && r[4] != null ? r[4] : ""));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        return out;
    }

    static boolean installed(Context c, Games.Game g, String id) {
        Class<?> h = host(g);
        File home = Games.home(c, g);
        if (h == null || home == null) return false;
        try { return Boolean.TRUE.equals(h.getMethod("installed", File.class, File.class, String.class).invoke(null, home, home, id)); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return false; }
    }

    static int installedCount(Context c, Games.Game g) {
        int n = 0;
        for (Addon a : list(g)) if (installed(c, g, a.id)) n++;
        return n;
    }

    /** Starts installing one add-on from the file the player picked. One at a time; a running one is returned as it is. */
    static Job start(Context c, final Games.Game g, final Addon a, final Uri source) {
        Job old = job;
        if (old != null && old.running()) return old;
        final Job j = new Job(g, a);
        final Context app = c.getApplicationContext();
        job = j;
        stopped.remove(key(g, a.id));
        Thread t = new Thread(() -> {
            File unpacked = null;
            Uri from = source;
            try {
                // A package kept in a zip: unpacked next to the games first, then installed from there.
                // (A .zip or .7z on a path, as the file finder gives them, is read with Archive: Deflate64, 7z.)
                File onPath = "file".equals(source.getScheme()) ? new File(source.getPath()) : null;
                boolean archive = onPath != null && Archive.named(onPath.getName().toLowerCase(java.util.Locale.ROOT));
                if (archive || ZipPackage.isZip(app, source)) {
                    unpacked = new File(Games.base(app), "addon-" + a.id + ".unpacking");
                    long zipSize = onPath != null ? onPath.length() : -1;
                    j.unpacking = true;
                    ZipPackage.Progress p = new ZipPackage.Progress() {
                        @Override public void at(long done, long total) { j.done = done; j.total = total; }
                        @Override public boolean cancelled() { return j.cancel; }
                    };
                    // An archive may hold several packages (all of a game's map packs in one zip): this add-on's own
                    // is the one taken out, by its content id.
                    ZipPackage.HeadTest mine = a.contentId.isEmpty() ? null : head -> a.contentId.equals(contentId(head));
                    if (archive) ZipPackage.unpack(onPath, unpacked, p, mine);
                    else ZipPackage.unpack(app, source, unpacked, zipSize, p, mine);
                    j.unpacking = false;
                    j.done = 0; j.total = 0;
                    from = Uri.fromFile(unpacked);
                    Journal.note("add-on unzipped", g.id + " " + a.id);
                }
                final Uri pkg = from;
                Class<?> h = host(g);
                File home = Games.home(app, g);
                if (h == null || home == null) throw new Install.Problem(T.t("The device's storage is not available right now. Try again in a moment."));
                Class<?> sinkType = Class.forName("org.emergencenative.host.InstallSink");
                Object sink = java.lang.reflect.Proxy.newProxyInstance(sinkType.getClassLoader(), new Class<?>[]{sinkType}, (proxy, m, args) -> {
                    if (m.getName().equals("cancelled")) return j.cancel;
                    if (m.getName().equals("report")) { j.done = (Long) args[1]; j.total = (Long) args[2]; return null; }
                    return m.getName().equals("hashCode") ? (Object) System.identityHashCode(proxy) : m.getName().equals("equals") ? (Object) (proxy == args[0]) : "add-on sink";
                });
                try {
                    h.getMethod("install", Context.class, Uri.class, File.class, File.class, String.class, sinkType).invoke(null, app, pkg, home, home, a.id, sink);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    Throwable cause = e.getCause();
                    if (cause != null && cause.getClass().getName().equals("org.emergencenative.host.InstallProblem")) throw new Install.Problem(Problems.of(cause, g));
                    if (cause instanceof Exception) throw (Exception) cause;
                    throw e;
                }
                Games.forgetSizes(app, g);
                Journal.note("add-on installed", g.id + " " + a.id);
                AddonIcon.keep(app, a.id, pkg);   // its own picture, from the player's package, for the walkthrough
            } catch (Install.Problem e) {
                j.error = e.getMessage();
            } catch (Exception e) {
                android.util.Log.w("EmergenceNative", "add-on " + a.id + " for " + g.id + " stopped", e);
                Journal.note("add-on stopped", g.id + " " + a.id + ": " + e);
                j.error = T.t("It stopped unexpectedly. Your file is unchanged and the game is as it was.");
            }
            if (unpacked != null && unpacked.exists() && !unpacked.delete()) unpacked.deleteOnExit();
            j.unpacking = false;
            if (j.error != null) stopped.put(key(g, a.id), j.error);
            else if (j.cancel) stopped.put(key(g, a.id), T.t("Stopped."));   // so nothing waits on it
            j.finished = true;
            if (j.cancel) synchronized (line) { line.clear(); }
            next(app);
        }, "addon-" + g.id + "-" + a.id);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
        return j;
    }

    /** Takes one add-on off the device. Returns the bytes freed; the game plays on without it. */
    static long remove(Context c, Games.Game g, String id) {
        Class<?> h = host(g);
        File home = Games.home(c, g);
        if (h == null || home == null) return 0;
        try {
            Object n = h.getMethod("remove", File.class, File.class, String.class).invoke(null, home, home, id);
            Games.forgetSizes(c, g);
            Journal.note("add-on removed", g.id + " " + id);
            return n instanceof Long ? (Long) n : 0;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return 0; }
    }
}
