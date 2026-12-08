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
 *   - RAAM's Shadow (an Xbox content package whose header carries its content id),
 *   - any of these inside a .zip or .7z (Archive): unpacked into the games' storage when used (unpack), then deleted.
 *     A disc image in an archive is told by its name (the install checks the game's executable anyway); a .rar is
 *     only noted (rars), since it cannot be read here.
 * It only reads, it needs "All files access" switched on by the player, and nothing is used without asking.
 */
final class Finder {
    private Finder() {}

    static final int DISC = 0, FOLDER = 1, TU = 2, RAAM = 3;

    static final class Found {
        final Games.Game game;
        final int kind;
        final File file;
        final String where;
        final long size;
        /** Inside an archive (file): the entry's name, or a folder's path ending in '/' ("" at the top); else null. */
        final String entry;
        Found(Games.Game game, int kind, File file, String where, long size) { this(game, kind, file, where, size, null); }
        Found(Games.Game game, int kind, File file, String where, long size, String entry) {
            this.game = game; this.kind = kind; this.file = file; this.where = where; this.size = size; this.entry = entry;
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
                        for (Found f : last) s.append(f.game.id).append(' ').append(new String[]{"disc", "folder", "tu", "raam"}[f.kind])
                                .append(f.archived() ? (f.file.getName().toLowerCase(Locale.ROOT).endsWith(".7z") ? "(7z)" : "(zip)") : "").append(", ");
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
            if (Archive.named(low) && size > (1L << 20)) {
                inside(f, where, out);
            } else if (Archive.rar(low) && size > (500L << 20)) {
                seenRars.add(f);
            } else if (low.endsWith(".iso") && size > (500L << 20)) {
                Games.Game g = byXex(xexSize(f));
                if (g != null) out.add(new Found(g, DISC, f, where, size));
            } else if (low.equals("default.xex")) {
                Games.Game g = byXex(size);
                if (g != null) out.add(new Found(g, FOLDER, dir, where.contains("  ›  ") ? where.substring(0, where.lastIndexOf("  ›  ")) : where, size));
            } else if (size > (3L << 20) / 2 && size < (8L << 20)) {
                for (String id : IDS) {
                    Games.Game g = Games.byId(id);
                    Install.TitleUpdate tu = Install.titleUpdate(g);
                    // Same size is not enough: every pressing's update is the same size (Gears 2 has three, for
                    // media IDs 33FCE762, 51D281BE and 63AF211E). Only the exact file, by its fingerprint, counts.
                    if (tu != null && size == tu.bytes && tu.sha256.equalsIgnoreCase(sha256(f))) out.add(new Found(g, TU, f, where, size));
                }
            } else if (size > (1L << 30) && raam(f)) {
                out.add(new Found(Games.byId("gow3"), RAAM, f, where, size));
            }
        }
    }

    /** What a .zip or .7z holds: disc images, game folders, title updates, RAAM's Shadow. */
    private static void inside(File f, String where, List<Found> out) {
        if (Archive.tooBig(f)) { Journal.note("file finder", "skipped " + f.getName() + ": too many files inside to be a game"); return; }
        try (Archive z = Archive.open(f)) {
            for (Archive.Entry e : z.entries) {
                if (--budget <= 0) return;
                String leaf = e.leaf().toLowerCase(Locale.ROOT);
                if (leaf.endsWith(".iso") && e.size > (500L << 20)) {
                    Games.Game g = byName(e.name, f.getName());
                    if (g != null) out.add(new Found(g, DISC, f, where, e.size, e.name));
                } else if (leaf.equals("default.xex")) {
                    Games.Game g = byXex(e.size);
                    if (g != null) out.add(new Found(g, FOLDER, f, where, e.size, e.name.substring(0, e.name.length() - leaf.length())));
                } else if (e.size > (3L << 20) / 2 && e.size < (8L << 20)) {
                    // A title update: only by its fingerprint, as for a plain file. In a big 7z that could mean
                    // reading through a whole disc image first, so only zips and small archives are looked into.
                    if (!z.randomAccess() && f.length() > (1L << 30)) continue;
                    String sha = null;
                    for (String id : IDS) {
                        Games.Game g = Games.byId(id);
                        Install.TitleUpdate tu = Install.titleUpdate(g);
                        if (tu == null || e.size != tu.bytes) continue;
                        if (sha == null) sha = z.sha256(e);
                        if (tu.sha256.equalsIgnoreCase(sha)) out.add(new Found(g, TU, f, where, e.size, e.name));
                    }
                } else if (e.size > (1L << 30) && !leaf.endsWith(".iso")) {
                    if (isRaam(z.head(e, ZipPackage.HEAD))) out.add(new Found(Games.byId("gow3"), RAAM, f, where, e.size, e.name));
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
            if (f.kind == DISC) {
                // Named like the game, but is it? The executable inside says for sure.
                Games.Game g = byXex(xexSize(got));
                if (g != f.game) {
                    Saves.wipe(dir);
                    throw new Install.Problem(T.t("The disc image in ") + f.file.getName() + T.t(" is not ") + f.game.title + T.t(" (the version this needs)."));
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

    /** The disc image reader comes with the game host: called by name, so the launcher builds without it. */
    private static long xexSize(File f) {
        try {
            Object r = Class.forName("org.emergencenative.host.DiscImage").getMethod("xexSize", File.class).invoke(null, f);
            return r instanceof Long ? (Long) r : -1;
        } catch (ReflectiveOperationException | LinkageError e) { return -1; }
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
            default: return "RAAM's Shadow";
        }
    }
}
