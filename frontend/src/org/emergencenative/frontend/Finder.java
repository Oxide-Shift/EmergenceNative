// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Finds the player's own files so setup can say "Emergence Native found your Gears of War disc image on the microSD
 * card, in Xbox 360. Is this the one you want to use?" instead of sending them into the system's file picker
 * (owner, 2026-12-06). It looks through the device and every microSD card for:
 *   - disc images (.iso), told apart by the size of the game's executable inside (DiscImage.xexSize, by name),
 *   - extracted disc folders (a default.xex of one of the four exact sizes),
 *   - title updates (the exact size and name each game wants; the fingerprint is checked when it is used),
 *   - add-ons: RAAM's Shadow and the map packs (Xbox content packages, told by the content id in their header),
 *   - any of these inside a .zip or .7z (Archive): unpacked into the games' storage when used (unpack), then deleted.
 *     A disc image in an archive is told by its name (the install checks the game's executable anyway); a .rar is
 *     only noted (rars), since it cannot be read here.
 * It only reads, it needs "All files access" switched on by the player, and nothing is used without asking.
 */
final class Finder {
    private Finder() {}

    static final int DISC = 0, FOLDER = 1, TU = 2, RAAM = 3, ADDON = 4;

    static final class Found {
        final Games.Game game;
        final int kind;
        final File file;
        final String where;
        final long size;
        /** Inside an archive (file): the entry's name, or a folder's path ending in '/' ("" at the top); else null. */
        final String entry;
        /**
         * Which disc version (Pressings): a disc's media ID from its executable, or the one a title update package is
         * for. Null when it cannot be read before unpacking (a disc image inside an archive).
         */
        final String media;
        /** Which add-on this is (Addons.Addon.id), for RAAM and ADDON; else null. */
        final String addon;
        Found(Games.Game game, int kind, File file, String where, long size, String entry, String media) {
            this(game, kind, file, where, size, entry, media, null);
        }
        Found(Games.Game game, int kind, File file, String where, long size, String entry, String media, String addon) {
            this.game = game; this.kind = kind; this.file = file; this.where = where; this.size = size; this.entry = entry; this.media = media;
            this.addon = addon;
        }
        /** A release known not to work yet (Pressings), found so the player can be told instead of left wondering. */
        boolean unsupported() {
            if (media != null) return !Pressings.supported(game, media);
            // A disc image in an archive: its name is all there is to go on before unpacking.
            return kind == DISC && archived() && unsupportedByName(game, file.getName() + " " + entry);
        }
        /** "Europe", "Japan", "media ID …": which version this disc is, as far as can be told. */
        String version() {
            if (media != null) return Pressings.label(game, media);
            String r = archived() ? Pressings.regionInName(entry + " " + file.getName()) : null;
            return r != null ? Pressings.regionName(r) : null;
        }
        /** The file itself (an archive's, when it is inside one: see unpack). */
        android.net.Uri uri() { return android.net.Uri.fromFile(file); }
        boolean archived() { return entry != null; }
    }

    /** Big .rar files seen on the last look: they may hold a game, but cannot be read here. */
    static volatile List<File> rars = Collections.emptyList();

    /** The size of each game's default.xex: the pressing this build is made for. */
    private static final String[] IDS = {"gow1", "gow2", "gow3", "gowj"};
    private static final long[] XEX = {4767744L, 18595840L, 21938176L, 22855680L};
    private static final byte[] RAAM_ID = hex("9BA6A0FD894515150B74027D026393740FAFD665");

    private static volatile List<Found> last;
    private static volatile boolean scanning;

    static boolean allowed() { return Environment.isExternalStorageManager(); }

    /** Android's page for "All files access", for this app. The player switches it on and comes back. */
    static void ask(Context c) {
        try { c.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                android.net.Uri.parse("package:" + c.getPackageName()))); }
        catch (RuntimeException e) {
            try { c.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); } catch (RuntimeException ignored) {}
        }
    }

    /** What the last look found (empty before the first). */
    static List<Found> found() { List<Found> l = last; return l == null ? Collections.emptyList() : l; }

    static List<Found> found(Games.Game g, int kind) {
        ArrayList<Found> out = new ArrayList<>();
        for (Found f : found()) if (f.game == g && f.kind == kind) out.add(f);
        return out;
    }

    /** Copies of one add-on of a game (RAAM's Shadow, a map pack), best place first. */
    static List<Found> found(Games.Game g, String addon) {
        ArrayList<Found> out = new ArrayList<>();
        for (Found f : found()) if (f.game == g && addon.equals(f.addon)) out.add(f);
        return out;
    }

    /** Every add-on copy found for a game, one per add-on (the best placed), in the order the game lists them. */
    static List<Found> addons(Games.Game g) {
        ArrayList<Found> out = new ArrayList<>();
        for (Addons.Addon a : Addons.list(g)) { List<Found> f = found(g, a.id); if (!f.isEmpty()) out.add(f.get(0)); }
        return out;
    }

    static boolean looked() { return last != null; }
    static boolean scanning() { return scanning; }

    /** Looks again, off the main thread; then runs on the main thread. */
    static void scan(Context c, Runnable then) {
        final Context app = c.getApplicationContext();
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        if (!allowed()) { if (then != null) main.post(then); return; }
        new Thread(() -> {
            synchronized (Finder.class) {
                if (!scanning) {
                    scanning = true;
                    try {
                        last = look(app);
                        // What was found, by kind only (no names or places): for "Report a problem".
                        StringBuilder s = new StringBuilder();
                        for (Found f : last) s.append(f.game.id).append(' ').append(new String[]{"disc", "folder", "tu", "raam", "addon"}[f.kind]).append(f.kind == ADDON ? ":" + f.addon : "")
                                .append(f.archived() ? (f.file.getName().toLowerCase(Locale.ROOT).endsWith(".7z") ? "(7z)" : "(zip)") : "")
                                .append(f.media != null ? " " + f.media : "").append(f.unsupported() ? " unsupported" : "").append(", ");
                        Journal.note("file finder", last.size() + " found: " + s + rars.size() + " rar");
                    }
                    catch (RuntimeException e) { Journal.note("file finder stopped", String.valueOf(e)); }
                    finally { scanning = false; }
                }
            }
            if (then != null) main.post(then);
        }, "finder").start();
    }

    // ---- The look ----

    private static final class Root { final File dir; final String name; Root(File d, String n) { dir = d; name = n; } }

    private static List<Root> roots(Context c) {
        ArrayList<Root> out = new ArrayList<>();
        StorageManager sm = c.getSystemService(StorageManager.class);
        if (sm != null) for (StorageVolume v : sm.getStorageVolumes()) {
            File d = v.getDirectory();
            if (d == null || !d.isDirectory()) continue;
            out.add(new Root(d, v.isPrimary() ? T.t("Internal storage") : v.isRemovable() ? T.t("microSD card") : v.getDescription(c)));
        }
        if (out.isEmpty()) out.add(new Root(Environment.getExternalStorageDirectory(), T.t("Internal storage")));
        return out;
    }

    private static int budget;
    private static List<File> seenRars;

    private static List<Found> look(Context c) {
        ArrayList<Found> out = new ArrayList<>();
        seenRars = new ArrayList<>();
        budget = 250_000;   // files and folders looked at, at most: a huge card cannot keep it busy for long
        for (Root r : roots(c)) walk(c, r, r.dir, r.name, 0, out);
        rars = Collections.unmodifiableList(seenRars);
        // Files in a folder named for the console first (where people keep them), then shallower ones.
        Collections.sort(out, (x, y) -> {
            int a = rank(x), b = rank(y);
            return a != b ? a - b : x.where.length() - y.where.length();
        });
        // (stable) a plain file before the same thing in an archive: no unpacking needed
        Collections.sort(out, (x, y) -> (x.archived() ? 1 : 0) - (y.archived() ? 1 : 0));
        return out;
    }

    private static int rank(Found f) {
        String w = f.where.toLowerCase(Locale.ROOT);
        return (w.contains("xbox") || w.contains("360") ? 0 : 1) + (f.where.startsWith(T.t("microSD card")) ? 0 : 1);
    }

    private static void walk(Context c, Root r, File dir, String where, int depth, List<Found> out) {
        if (depth > 7 || budget <= 0) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            if (--budget <= 0) return;
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth == 0 && (n.equals("Android") || n.equals("LOST.DIR"))) continue;   // app data and recovered fragments
                walk(c, r, f, where + "  ›  " + n, depth + 1, out);
                continue;
            }
            long size = f.length();
            String low = n.toLowerCase(Locale.ROOT);
            if (Archive.named(low) && size > ADDON_MIN) {
                inside(f, where, out);
            } else if (Archive.rar(low) && size > (500L << 20)) {
                seenRars.add(f);
            } else if (low.endsWith(".iso") && size > (500L << 20)) {
                Games.Game g = anyByXex(xexSize(f));
                if (g != null) out.add(new Found(g, DISC, f, where, size, null, Pressings.mediaOfXex(xexHead(f))));
            } else if (low.equals("default.xex")) {
                Games.Game g = anyByXex(size);
                if (g != null) out.add(new Found(g, FOLDER, dir, where.contains("  ›  ") ? where.substring(0, where.lastIndexOf("  ›  ")) : where, size,
                        null, Pressings.mediaOfXex(head(f, HEAD_XEX))));
            } else if (size > (3L << 20) / 2 && size < (8L << 20)) {
                String sha = null;
                boolean update = false;
                for (String id : IDS) {
                    Games.Game g = Games.byId(id);
                    Install.TitleUpdate tu = Install.titleUpdate(g);
                    // Same size is not enough: every pressing's update is the same size (Gears 2 has three, for
                    // media IDs 33FCE762, 51D281BE and 63AF211E). Only an exact package of a pressing this app
                    // installs, by its fingerprint, counts.
                    if (tu == null || size != tu.bytes) continue;
                    if (sha == null) sha = sha256(f);
                    if (tu.fileFor(sha) != null) { out.add(new Found(g, TU, f, where, size, null, Pressings.mediaOfPackage(head(f, HEAD_TU)))); update = true; }
                }
                if (!update && packageName(low)) addon(head(f, ZipPackage.HEAD), f, where, size, null, out);
            } else if (size > (1L << 30) && raam(f)) {
                out.add(new Found(Games.byId("gow3"), RAAM, f, where, size, null, null, "raam"));
            } else if (size > ADDON_MIN && packageName(low)) {
                addon(head(f, ZipPackage.HEAD), f, where, size, null, out);
            }
        }
    }

    /** The smallest add-on package there is (a key for content already on the disc) is a little over 1 MB. */
    private static final long ADDON_MIN = 256L << 10;

    /**
     * A name a content package may have. They come without an ending (forty-two hex digits, or whatever the player
     * renamed them to), so only such files have their header read: a card full of ROMs and videos is not opened file by file.
     */
    static boolean packageName(String lowLeaf) {
        return lowLeaf.indexOf('.') < 0 || lowLeaf.endsWith(".bin") || lowLeaf.endsWith(".live") || lowLeaf.endsWith(".pirs") || lowLeaf.endsWith(".dlc");
    }

    /** Adds the add-on a package header belongs to, when it is one a game lists (RAAM's Shadow is found by its own rule). */
    private static void addon(byte[] header, File f, String where, long size, String entry, List<Found> out) {
        Addons.Hit h = Addons.byHeader(header);
        if (h == null) return;
        out.add(new Found(h.game, h.addon.id.equals("raam") ? RAAM : ADDON, f, where, size, entry, null, h.addon.id));
    }

    /** What a .zip or .7z holds: disc images, game folders, title updates, add-ons. */
    private static void inside(File f, String where, List<Found> out) {
        if (Archive.tooBig(f)) { Journal.note("file finder", "skipped " + f.getName() + ": too many files inside to be a game"); return; }
        if (!Archive.worthOpening(f)) return;   // nothing a Gears game could be in it: not opened at all
        try (Archive z = Archive.open(f)) {
            for (Archive.Entry e : z.entries) {
                if (--budget <= 0) return;
                String leaf = e.leaf().toLowerCase(Locale.ROOT);
                if (leaf.endsWith(".iso") && e.size > (500L << 20)) {
                    Games.Game g = byName(e.name, f.getName());
                    if (g != null) out.add(new Found(g, DISC, f, where, e.size, e.name, null));
                } else if (leaf.equals("default.xex")) {
                    Games.Game g = anyByXex(e.size);
                    String media = null;
                    try { media = Pressings.mediaOfXex(z.head(e, HEAD_XEX)); } catch (IOException | RuntimeException ignored) {}
                    if (g != null) out.add(new Found(g, FOLDER, f, where, e.size, e.name.substring(0, e.name.length() - leaf.length()), media));
                } else if (e.size > (3L << 20) / 2 && e.size < (8L << 20)) {
                    // A title update: only by its fingerprint, as for a plain file. In a big 7z that could mean
                    // reading through a whole disc image first, so only zips and small archives are looked into.
                    if (!z.randomAccess() && f.length() > (1L << 30)) continue;
                    String sha = null;
                    boolean update = false;
                    for (String id : IDS) {
                        Games.Game g = Games.byId(id);
                        Install.TitleUpdate tu = Install.titleUpdate(g);
                        if (tu == null || e.size != tu.bytes) continue;
                        if (sha == null) sha = z.sha256(e);
                        if (tu.fileFor(sha) != null) { out.add(new Found(g, TU, f, where, e.size, e.name, Pressings.mediaOfPackage(z.head(e, HEAD_TU)))); update = true; }
                    }
                    if (!update && packageName(leaf)) addon(z.head(e, ZipPackage.HEAD), f, where, e.size, e.name, out);
                } else if (e.size > (1L << 30) && !leaf.endsWith(".iso")) {
                    if (isRaam(z.head(e, ZipPackage.HEAD))) out.add(new Found(Games.byId("gow3"), RAAM, f, where, e.size, e.name, null, "raam"));
                } else if (e.size > ADDON_MIN && packageName(leaf)) {
                    // As for a title update: a big 7z is not read through for the sake of one header.
                    if (!z.randomAccess() && f.length() > (1L << 30)) continue;
                    addon(z.head(e, ZipPackage.HEAD), f, where, e.size, e.name, out);
                }
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            Journal.note("file finder", "could not read " + f.getName() + ": " + e);
        } catch (OutOfMemoryError e) {
            // A directory the size check let through: its entries are garbage now that the archive is closed, so
            // the launcher carries on without it instead of crashing.
            Journal.note("file finder", "skipped " + f.getName() + ": too large to read");
        }
    }

    /**
     * Which game a disc image in an archive is, by its name (or the archive's): "Gears of War 2 (USA).iso" and the
     * like. Bracketed parts (region, version, "[!]") are left out first, so "(v1.2)" does not read as Gears 2.
     */
    static Games.Game byName(String... names) {
        for (String s : names) {
            String w = s.toLowerCase(Locale.ROOT);
            w = w.replaceAll("\\.(iso|zip|7z)$", "").replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}", " ");
            w = " " + w.replaceAll("xbox ?360|x360", " ").replaceAll("[^a-z0-9]+", " ").trim() + " ";
            boolean gears = w.contains(" gears ") || w.contains(" gow") || w.contains(" gearsofwar");
            if (!gears) continue;
            if (w.contains("judgment") || w.contains("judgement") || w.contains(" gowj")) return Games.byId("gowj");
            if (w.contains(" 3 ") || w.contains(" iii ") || w.contains(" gow3 ") || w.contains("war3 ")) return Games.byId("gow3");
            if (w.contains(" 2 ") || w.contains(" ii ") || w.contains(" gow2 ") || w.contains("war2 ")) return Games.byId("gow2");
            return Games.byId("gow1");
        }
        return null;
    }

    /** Where things found in archives may be unpacked to: the games' storage first, then the app's folder on any other. */
    private static List<File> unpackDirs(Context c) {
        ArrayList<File> out = new ArrayList<>();
        File base = Games.base(c);
        if (base != null) out.add(new File(base, "unpacked"));
        for (File d : c.getExternalFilesDirs(null)) {
            if (d == null || d.equals(base) || !Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(d))) continue;
            out.add(new File(d, "unpacked"));
        }
        return out;
    }

    /**
     * Where to unpack `total` bytes for something whose install will then need `install` bytes in the games' storage:
     * the games' storage when both fit there, else another storage with room for the unpacked copy (owner's Thor,
     * 2026-12-06: 12 GB free on the device, a game in a zip needed 15.6 GB). Null when nowhere fits.
     */
    private static File unpackDir(Context c, long total, long install) {
        List<File> dirs = unpackDirs(c);
        if (dirs.isEmpty()) return null;
        File first = dirs.get(0).getParentFile();
        long baseFree = first.getUsableSpace();
        if (baseFree >= total + install + (1L << 30)) return dirs.get(0);
        if (baseFree < install + (1L << 30)) return null;
        for (int i = 1; i < dirs.size(); i++) if (dirs.get(i).getParentFile().getUsableSpace() >= total + (512L << 20)) return dirs.get(i);
        return null;
    }

    /**
     * A file the installs can read for what was found: the file itself, or (inside an archive) what it holds,
     * unpacked into the games' storage first. Off the main thread. Throws Install.Problem with words for the player.
     */
    static File unpack(Context c, Found f, ZipPackage.Progress p) throws Exception {
        if (!f.archived()) return f.file;
        cleanUnpacked(c, null);
        File dir = null;
        try (Archive z = Archive.open(f.file)) {
            ArrayList<Archive.Entry> pick = new ArrayList<>();
            for (Archive.Entry e : z.entries) {
                if (f.kind == FOLDER ? e.name.startsWith(f.entry) : e.name.equals(f.entry)) pick.add(e);
            }
            if (pick.isEmpty()) throw new Install.Problem(f.file.getName() + T.t(" has changed since it was found. Look for files again."));
            long total = 0;
            for (Archive.Entry e : pick) total += Math.max(0, e.size);
            // the unpacked copy, then (for a game) the install, and some to spare
            long install = f.kind == DISC || f.kind == FOLDER ? total : 0;
            File root = unpackDir(c, total, install);
            if (root == null)
                throw new Install.Problem(T.t("Not enough free space to unpack ") + f.file.getName() + T.t(": it needs about ") + Games.size(total + install + (1L << 30))
                        + T.t(" free. Unpack it yourself on a computer, or free some space."));
            dir = new File(root, f.game.id + "-" + f.kind);
            Saves.wipe(dir);
            if (!dir.mkdirs()) throw new Install.Problem(T.t("Could not make room to unpack ") + f.file.getName() + ".");
            String canon = dir.getCanonicalPath() + File.separator;
            long done = 0;
            File last = null;
            for (Archive.Entry e : pick) {
                String rel = f.kind == FOLDER ? e.name.substring(f.entry.length()) : e.leaf();
                File out = new File(dir, rel);
                if (!out.getCanonicalPath().startsWith(canon)) continue;   // a name that climbs out of the folder
                z.copy(e, out, done, total, p);
                done += Math.max(0, e.size);
                last = out;
            }
            if (f.kind != FOLDER && last == null) throw new Install.Problem(T.t("Nothing could be unpacked from ") + f.file.getName() + ".");
            File got = f.kind == FOLDER ? dir : last;
            if (f.kind == DISC || f.kind == FOLDER) {
                // Named like the game, but is it, and a version that installs? The executable inside says for sure.
                String media = mediaOf(got, f.kind);
                Games.Game g = f.kind == DISC ? anyByXex(xexSize(got)) : f.game;
                if (g != f.game) {
                    Saves.wipe(dir);
                    throw new Install.Problem(T.t("The disc image in ") + f.file.getName() + T.t(" is not ") + f.game.title + T.t(" (the version this needs)."));
                }
                if ((f.kind == DISC && byXex(xexSize(got)) == null) || !Pressings.supported(g, media)) {
                    Saves.wipe(dir);
                    throw new Install.Problem(Pressings.notSupported(g, media));
                }
            }
            return got;
        } catch (Exception e) {
            if (dir != null) Saves.wipe(dir);
            throw e;
        }
    }

    /** Deletes what was unpacked for installs, except for the game named (null: all). */
    static void cleanUnpacked(Context c, Games.Game keep) {
        for (File d : unpackDirs(c)) {
            File[] kids = d.listFiles();
            if (kids == null) continue;
            for (File k : kids) if (keep == null || !k.getName().startsWith(keep.id + "-")) Saves.wipe(k);
        }
    }

    private static Games.Game byXex(long size) {
        for (int i = 0; i < XEX.length; i++) if (XEX[i] == size) return Games.byId(IDS[i]);
        return null;
    }

    /** As byXex, and also a release of the game known not to work yet (found so the player can be told). */
    private static Games.Game anyByXex(long size) {
        Games.Game g = byXex(size);
        if (g != null) return g;
        for (int i = 0; i < Pressings.UNSUPPORTED_XEX.length; i++) if (Pressings.UNSUPPORTED_XEX[i] == size) return Games.byId(Pressings.UNSUPPORTED_IDS[i]);
        return null;
    }

    /** A zipped disc image's name says it is a release known not to work yet (the Japanese Gears of War or Gears 2). */
    private static boolean unsupportedByName(Games.Game g, String name) {
        return (g.id.equals("gow1") || g.id.equals("gow2")) && "Japan".equals(Pressings.regionInName(name));
    }

    /** Enough of an executable for its header (the execution info sits in the first few kilobytes). */
    private static final int HEAD_XEX = 0x10000;
    /** Enough of a title update package for the media ID it is for (0x354). */
    private static final int HEAD_TU = 0x360;

    /** The media ID of an unpacked (or plain) disc image or game folder, or null. */
    static String mediaOf(File f, int kind) {
        return Pressings.mediaOfXex(kind == DISC ? xexHead(f) : head(new File(f, "default.xex"), HEAD_XEX));
    }

    /** The disc image reader comes with the game host: called by name, so the launcher builds without it. */
    private static long xexSize(File f) {
        try {
            Object r = Class.forName("org.emergencenative.host.DiscImage").getMethod("xexSize", File.class).invoke(null, f);
            return r instanceof Long ? (Long) r : -1;
        } catch (ReflectiveOperationException | LinkageError e) { return -1; }
    }

    /** The start of the executable inside a disc image (host DiscImage.xexHead, by name), or null. */
    private static byte[] xexHead(File f) {
        try {
            Object r = Class.forName("org.emergencenative.host.DiscImage").getMethod("xexHead", File.class, int.class).invoke(null, f, HEAD_XEX);
            return r instanceof byte[] ? (byte[]) r : null;
        } catch (ReflectiveOperationException | LinkageError e) { return null; }
    }

    /** The first n bytes of a file (fewer when it is shorter), or null. */
    private static byte[] head(File f, int n) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(n, Math.max(0, f.length()))];
            int got = 0;
            for (int k; got < b.length && (k = in.read(b, got, b.length - got)) > 0; ) got += k;
            return got == b.length ? b : java.util.Arrays.copyOf(b, got);
        } catch (IOException e) { return null; }
    }

    /** An Xbox content package ("CON ", "LIVE" or "PIRS") whose header names RAAM's Shadow. */
    private static boolean raam(File f) {
        byte[] h = new byte[0x340];
        try (FileInputStream in = new FileInputStream(f)) {
            int got = 0;
            for (int n; got < h.length && (n = in.read(h, got, h.length - got)) > 0; ) got += n;
            if (got < h.length) return false;
        } catch (IOException e) { return false; }
        return isRaam(h);
    }

    /** A content package header (its first 0x340 bytes) naming RAAM's Shadow. */
    static boolean isRaam(byte[] h) {
        if (h.length < 0x340 || !ZipPackage.isPackage(h)) return false;
        for (int i = 0; i < RAAM_ID.length; i++) if (h[0x32C + i] != RAAM_ID[i]) return false;
        return true;
    }

    /** SHA-256 of a small file (a title update, a few MB), as hex; "" when it cannot be read. */
    private static String sha256(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int k; (k = in.read(buf)) > 0; ) md.update(buf, 0, k);
            StringBuilder s = new StringBuilder();
            for (byte b : md.digest()) s.append(String.format(Locale.ROOT, "%02x", b));
            return s.toString();
        } catch (IOException | java.security.NoSuchAlgorithmException e) { return ""; }
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }

    /** "microSD card  ›  Xbox 360" and the file's name, as the player reads it. */
    static String place(Found f) {
        String s = f.where + "  ›  " + f.file.getName();
        if (f.archived()) {
            String in = f.entry.endsWith("/") ? f.entry.substring(0, f.entry.length() - 1) : f.entry;
            if (!in.isEmpty()) s += "  ›  " + in.substring(in.lastIndexOf('/') + 1);
        }
        return s;
    }

    /** "disc image", "game folder", "Title Update 5", "RAAM's Shadow". */
    static String what(Found f) {
        switch (f.kind) {
            case DISC: return T.t("disc image");
            case FOLDER: return T.t("game folder");
            case TU: { Install.TitleUpdate tu = Install.titleUpdate(f.game); return tu == null ? T.t("title update") : tu.name; }
            default: {
                for (Addons.Addon a : Addons.list(f.game)) if (a.id.equals(f.addon)) return a.title;
                return "RAAM's Shadow";
            }
        }
    }
}
