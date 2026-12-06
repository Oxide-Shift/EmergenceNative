// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.DocumentsContract;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * The player's saves, in and out.
 *
 * The games keep saves the way Xbox 360 emulators of the Xenia family do: a folder per title id holding
 * 00000001/&lt;save&gt;/... and Headers/00000001/&lt;save&gt;.header. That folder is the whole exchange format, so a
 * save taken out of here drops into another emulator's content/&lt;profile&gt;/&lt;TITLEID&gt;/ and the other way round.
 *
 * Three places on this device (all under this app's external files, saves/&lt;game&gt;/):
 *   current/&lt;TITLEID&gt;/...  what the game last handed over (it pushes every save as it is written)
 *   inbox/&lt;TITLEID&gt;/...    saves the player brought in, waiting for the game to collect them at its next start
 * and one place the player chooses (a folder picked once, kept as a permission):
 *   Emergence Native Backups/Saves/&lt;Game&gt;/Latest/&lt;TITLEID&gt;/...        always the newest
 *   Emergence Native Backups/Saves/&lt;Game&gt;/Earlier/&lt;date&gt;/&lt;TITLEID&gt;/... one copy a day, the last seven
 *   Emergence Native Backups/Profile/...                                 name, settings, achievement progress
 * The profile is kept apart on purpose: the Saves folders stay exactly what an emulator expects.
 *
 * Copying happens on one low-priority background thread, a few seconds after the last save arrived, so a
 * checkpoint in the middle of a fight costs the game nothing.
 */
final class Saves {
    static final String ROOT = "Emergence Native Backups";
    private static final String[][] TITLES = {{"gow1", "4D5307D5"}, {"gow2", "4D53082D"}, {"gow3", "4D5308AB"}, {"gowj", "4D530A26"}};
    private static final long FILE_MOST = 64L << 20, IMPORT_MOST = 512L << 20;
    private static final int EARLIER = 7;

    static String titleId(Games.Game g) {
        for (String[] t : TITLES) if (t[0].equals(g.id)) return t[1];
        return "";
    }

    static File dir(Context c, Games.Game g, String which) {
        File ext = c.getExternalFilesDir(null);
        // A game that runs inside this app: its live saves are read where it keeps them, and what is brought
        // in waits in its own inbox, which it empties at its next start. Same folder shapes as the mirror.
        if (ext != null && Games.packed(c, g))
            return new File(ext, g.id + ("current".equals(which) ? "/user/B13EBABEBABEBABE" : "/saves-in"));
        return ext == null ? null : new File(ext, "saves/" + g.id + "/" + which);
    }

    // ---- What is here ----

    static final class Info {
        int saves, waiting;
        long bytes, newest;
    }

    static Info info(Context c, Games.Game g) {
        Info i = new Info();
        File cur = dir(c, g, "current"), in = dir(c, g, "inbox");
        if (cur != null) {
            File[] titles = cur.listFiles(File::isDirectory);
            if (titles != null) for (File t : titles) {
                File[] packs = new File(t, "00000001").listFiles();
                if (packs != null) i.saves += packs.length;
                long[] sum = new long[2];
                measure(t, sum, 0);
                i.bytes += sum[0]; i.newest = Math.max(i.newest, sum[1]);
            }
        }
        if (in != null) {
            File[] titles = in.listFiles(File::isDirectory);
            if (titles != null) for (File t : titles) {
                File[] packs = new File(t, "00000001").listFiles();
                if (packs != null) i.waiting += packs.length;
            }
        }
        return i;
    }

    private static void measure(File f, long[] sum, int depth) {
        if (depth > 8) return;
        File[] kids = f.listFiles();
        if (kids == null) { sum[0] += f.length(); sum[1] = Math.max(sum[1], f.lastModified()); return; }
        for (File k : kids) measure(k, sum, depth + 1);
    }

    // ---- The backup folder ----

    static Uri tree(Context c) {
        String s = Prefs.get(c).getString(Prefs.BACKUP_TREE, null);
        if (s == null) return null;
        Uri u = Uri.parse(s);
        for (android.content.UriPermission p : c.getContentResolver().getPersistedUriPermissions())
            if (p.getUri().equals(u) && p.isWritePermission()) return u;
        return null;   // the folder was removed or the permission taken back
    }

    /** A name for the chosen folder that a person recognises ("Backups" on "SD card"), as far as it can be told. */
    static String treeName(Context c) {
        Uri u = tree(c);
        if (u == null) return null;
        String id = DocumentsContract.getTreeDocumentId(u);
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;
        String where = colon > 0 && !id.startsWith("primary") ? "SD card" : "This device";
        return path.isEmpty() ? where : where + " > " + path.replace("/", " > ");
    }

    static boolean auto(Context c) { return Prefs.get(c).getBoolean(Prefs.BACKUP_AUTO, true) && tree(c) != null; }

    private static HandlerThread thread;
    private static Handler worker;

    private static synchronized Handler worker() {
        if (worker == null) {
            thread = new HandlerThread("saves", android.os.Process.THREAD_PRIORITY_BACKGROUND + android.os.Process.THREAD_PRIORITY_LESS_FAVORABLE);
            thread.start();
            worker = new Handler(thread.getLooper());
        }
        return worker;
    }

    /** A save arrived from the game. A backup follows once things have been quiet for a few seconds. */
    static void changed(Context c, final Games.Game g) {
        final Context app = c.getApplicationContext();
        if (!auto(app)) return;
        Handler h = worker();
        h.removeCallbacksAndMessages(g);
        h.postAtTime(() -> { try { backup(app, g); } catch (RuntimeException | IOException e) { Journal.note("backup failed", g.id + ": " + e.getMessage()); } },
                g, android.os.SystemClock.uptimeMillis() + 8000);
    }

    /** Everything now, off the main thread; the result (files copied, or -1) comes back on the main thread. */
    static void backupAll(Context c, final java.util.function.IntConsumer done) {
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(android.os.Looper.getMainLooper());
        worker().post(() -> {
            int n = 0;
            try {
                for (Games.Game g : Games.ALL) n += backup(app, g);
                n += profileOut(app);
            } catch (RuntimeException | IOException e) { Journal.note("backup failed", String.valueOf(e.getMessage())); n = -1; }
            final int result = n;
            main.post(() -> done.accept(result));
        });
    }

    /** One game's saves into the backup folder: today's copy of what was there first, then the newest over Latest. */
    static int backup(Context c, Games.Game g) throws IOException {
        Uri tree = tree(c);
        File cur = dir(c, g, "current");
        if (tree == null || cur == null || !cur.isDirectory()) return 0;
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri game = folder(r, tree, folder(r, tree, folder(r, tree, top, ROOT), "Saves"), safe(g.title));
        // One dated copy a day, made from the device's own files the first time anything changes that day.
        Uri earlier = folder(r, tree, game, "Earlier");
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        if (child(r, tree, earlier, today) == null) {
            copyOut(r, tree, cur, folder(r, tree, earlier, today), 0);
            prune(r, tree, earlier);
        }
        int n = copyOut(r, tree, cur, folder(r, tree, game, "Latest"), Prefs.get(c).getLong(Prefs.BACKUP_LAST, 0));
        Prefs.get(c).edit().putLong(Prefs.BACKUP_LAST, System.currentTimeMillis()).apply();
        Journal.note("backup", g.id + ": " + n + " files");
        return n;
    }

    private static void prune(ContentResolver r, Uri tree, Uri earlier) {
        ArrayList<String[]> days = list(r, tree, earlier);
        days.sort((x, y) -> x[1].compareTo(y[1]));
        for (int i = 0; i < days.size() - EARLIER; i++) {
            try { DocumentsContract.deleteDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, days.get(i)[0])); }
            catch (Exception ignored) { /* the next backup tries again */ }
        }
    }

    // ---- Out to a folder of the player's choosing, in from one ----

    /** This game's saves into the chosen folder, laid out for an emulator. Returns files written. */
    static int export(Context c, Games.Game g, Uri tree) throws IOException {
        File cur = dir(c, g, "current");
        if (cur == null || !cur.isDirectory()) return 0;
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        return copyOut(r, tree, cur, folder(r, tree, top, safe(g.title) + " saves"), 0);
    }

    /**
     * Looks through the chosen folder for this game's saves and queues them for the game. It accepts whatever
     * the player points at: an emulator's content folder, a profile folder inside it, the title's own folder,
     * or a backup made here. Returns how many saves were queued (0 when none were found).
     */
    static int importFrom(Context c, Games.Game g, Uri tree) throws IOException {
        ContentResolver r = c.getContentResolver();
        String id = titleId(g);
        String top = DocumentsContract.getTreeDocumentId(tree);
        // Pointed straight at another game's title folder: those are not this game's saves.
        String last = top.substring(Math.max(top.lastIndexOf('/'), top.lastIndexOf(':')) + 1);
        if (last.matches("[0-9A-Fa-f]{8}") && !last.equalsIgnoreCase(id)) return 0;
        String title = find(r, tree, top, id, 0, new int[]{0});
        String packs = null, headers = null;
        if (title != null) for (String[] k : list(r, tree, DocumentsContract.buildDocumentUriUsingTree(tree, title))) {
            if (k[1].equals("00000001") && k[2] != null) packs = k[0];
            if (k[1].equalsIgnoreCase("Headers") && k[2] != null) headers = k[0];
        }
        File inbox = new File(dir(c, g, "inbox"), id);
        wipe(inbox);
        long[] budget = {IMPORT_MOST};
        if (packs != null) {
            copyIn(r, tree, packs, new File(inbox, "00000001"), budget, 0);
            if (headers != null) copyIn(r, tree, headers, new File(inbox, "Headers"), budget, 0);
        } else {
            // No emulator folders: saves straight off a console or a save site are single package files,
            // each saying inside which game it belongs to. Take the ones that are this game's.
            loose(r, tree, top, id, new File(inbox, "00000001"), budget, 0, new int[]{0});
        }
        File[] got = new File(inbox, "00000001").listFiles();
        int n = got == null ? 0 : got.length;
        if (n == 0) wipe(inbox);
        Journal.note("saves brought in", g.id + ": " + n);
        return n;
    }

    /**
     * Console save packages lying loose in a folder (up to three folders down). A package starts with "CON ",
     * "LIVE" or "PIRS"; its content type is at 0x344 (1 = saved game) and its title id at 0x360. They are passed
     * to the game as they are; the game unpacks them.
     */
    private static void loose(ContentResolver r, Uri tree, String doc, String id, File to, long[] budget, int depth, int[] seen) throws IOException {
        for (String[] k : list(r, tree, DocumentsContract.buildDocumentUriUsingTree(tree, doc))) {
            if (++seen[0] > 1500) return;
            if (k[2] != null) { if (depth < 3) loose(r, tree, k[0], id, to, budget, depth + 1, seen); continue; }
            long size = k[3] == null ? 0 : Long.parseLong(k[3]);
            if (size < 0x364 || size > FILE_MOST) continue;
            Uri u = DocumentsContract.buildDocumentUriUsingTree(tree, k[0]);
            byte[] head = new byte[0x364];
            try (InputStream in = r.openInputStream(u)) {
                int n = 0;
                for (int got; in != null && n < head.length && (got = in.read(head, n, head.length - n)) > 0; ) n += got;
                if (n < head.length) continue;
            } catch (IOException | RuntimeException e) { continue; }
            String magic = new String(head, 0, 4, StandardCharsets.ISO_8859_1);
            if (!(magic.equals("CON ") || magic.equals("LIVE") || magic.equals("PIRS"))) continue;
            if (word(head, 0x344) != 1 || !String.format(Locale.ROOT, "%08X", word(head, 0x360)).equals(id)) continue;
            String name = k[1].replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
            if (name.isEmpty() || name.startsWith(".") || (budget[0] -= size) < 0) continue;
            if (!to.isDirectory() && !to.mkdirs()) throw new IOException("no room");
            try (InputStream in = r.openInputStream(u); OutputStream out = new FileOutputStream(new File(to, name))) {
                if (in != null) pump(in, out);
            }
        }
    }

    private static int word(byte[] b, int at) {
        return (b[at] & 0xFF) << 24 | (b[at + 1] & 0xFF) << 16 | (b[at + 2] & 0xFF) << 8 | (b[at + 3] & 0xFF);
    }

    /** Depth-first for a folder named like the title id that has 00000001 inside. The picked folder may be it. */
    private static String find(ContentResolver r, Uri tree, String doc, String id, int depth, int[] seen) {
        ArrayList<String[]> kids = list(r, tree, DocumentsContract.buildDocumentUriUsingTree(tree, doc));
        for (String[] k : kids) if (k[2] != null && k[1].equals("00000001")) {
            // Its parent is a title folder. Whose? Trust the name when the search came down through one.
            return doc;
        }
        if (depth > 5) return null;
        // Prefer a child that carries the title id; other folders are searched after it.
        for (int pass = 0; pass < 2; pass++) for (String[] k : kids) {
            if (k[2] == null || ++seen[0] > 600) continue;
            boolean named = k[1].equalsIgnoreCase(id);
            if ((pass == 0) != named) continue;
            if (pass == 1 && k[1].matches("[0-9A-Fa-f]{8}")) continue;   // another game's title folder
            String hit = find(r, tree, k[0], id, depth + 1, seen);
            if (hit != null) return hit;
        }
        return null;
    }

    private static void copyIn(ContentResolver r, Uri tree, String doc, File to, long[] budget, int depth) throws IOException {
        if (depth > 6) return;
        for (String[] k : list(r, tree, DocumentsContract.buildDocumentUriUsingTree(tree, doc))) {
            String name = k[1].replaceAll("[\\\\/:*\"<>|\\x00-\\x1f]", "_");
            if (name.isEmpty() || name.equals(".") || name.equals("..")) continue;
            if (k[2] != null) { copyIn(r, tree, k[0], new File(to, name), budget, depth + 1); continue; }
            long size = k[3] == null ? 0 : Long.parseLong(k[3]);
            if (size > FILE_MOST || (budget[0] -= size) < 0) continue;
            if (!to.isDirectory() && !to.mkdirs()) throw new IOException("no room");
            try (InputStream in = r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, k[0]));
                 OutputStream out = new FileOutputStream(new File(to, name))) {
                if (in != null) pump(in, out);
            }
        }
    }

    // ---- The profile: name, settings, achievement progress ----

    private static final String[] KEPT = {Prefs.PLAYER_NAME, Prefs.MENU_MUSIC, Prefs.MUSIC_VOLUME, Prefs.ANIM_FPS, Prefs.REDUCE_MOTION, Prefs.SIMPLE_ART,
            Prefs.LOWER_BLACK, Prefs.LOWER_ALWAYS_CONTROLS, Prefs.OVERLAY_RIGHT, Prefs.BACKUP_AUTO, Prefs.LAST_GAME, Prefs.GAME_LANGUAGE};

    static int profileOut(Context c) throws IOException {
        Uri tree = tree(c);
        if (tree == null) return 0;
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri profile = folder(r, tree, folder(r, tree, top, ROOT), "Profile");
        JSONObject o = new JSONObject();
        try {
            o.put("format", 1);
            o.put("saved", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date()));
            JSONObject s = new JSONObject();
            java.util.Map<String, ?> all = Prefs.get(c).getAll();
            for (String k : KEPT) if (all.containsKey(k)) s.put(k, all.get(k));
            o.put("settings", s);
        } catch (JSONException e) { throw new IOException(e); }
        write(r, tree, profile, "profile.json", o.toString().getBytes(StandardCharsets.UTF_8));
        int n = 1;
        File ext = c.getExternalFilesDir(null);
        for (Games.Game g : Games.ALL) {
            File toml = new File(ext, "import/" + g.id + "/achievements/" + titleId(g) + ".toml");
            if (!toml.isFile() || toml.length() > (1 << 20)) continue;
            write(r, tree, folder(r, tree, profile, "Achievements"), g.id + "-" + titleId(g) + ".toml", java.nio.file.Files.readAllBytes(toml.toPath()));
            n++;
        }
        return n;
    }

    /** Name and settings back from the backup folder; achievement progress is queued for each game. -1: nothing there. */
    static int profileIn(Context c) throws IOException {
        Uri tree = tree(c);
        if (tree == null) return -1;
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri root = child(r, tree, top, ROOT);
        Uri profile = root == null ? null : child(r, tree, root, "Profile");
        Uri file = profile == null ? null : child(r, tree, profile, "profile.json");
        if (file == null) return -1;
        int n = 0;
        try (InputStream in = r.openInputStream(file)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            if (in != null) pump(in, b);
            JSONObject s = new JSONObject(new String(b.toByteArray(), StandardCharsets.UTF_8)).optJSONObject("settings");
            SharedPreferences.Editor e = Prefs.get(c).edit();
            if (s != null) for (String k : KEPT) {
                if (!s.has(k)) continue;
                Object v = s.get(k);
                if (k.equals(Prefs.PLAYER_NAME)) e.putString(k, Prefs.cleanName(String.valueOf(v)));
                else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) e.putInt(k, (Integer) v);
                else if (v instanceof String && k.equals(Prefs.LAST_GAME)) e.putString(k, (String) v);
                n++;
            }
            e.apply();
        } catch (JSONException e) { throw new IOException("the profile file is damaged"); }
        Uri ach = child(r, tree, profile, "Achievements");
        File ext = c.getExternalFilesDir(null);
        if (ach != null && ext != null) for (String[] k : list(r, tree, ach)) {
            for (Games.Game g : Games.ALL) {
                if (!k[1].equals(g.id + "-" + titleId(g) + ".toml") || k[3] == null || Long.parseLong(k[3]) > (1 << 20)) continue;
                // Shown by the launcher at once, and offered to the game beside its incoming saves.
                File[] to = {new File(ext, "import/" + g.id + "/achievements/" + titleId(g) + ".toml"), new File(dir(c, g, "inbox"), titleId(g) + ".toml")};
                for (File t : to) {
                    File p = t.getParentFile();
                    if (p == null || (!p.isDirectory() && !p.mkdirs())) continue;
                    try (InputStream in = r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, k[0])); OutputStream out = new FileOutputStream(t)) {
                        if (in != null) pump(in, out);
                    }
                }
                n++;
            }
        }
        return n;
    }

    // ---- Document folders, by hand (the framework's own helper class is not in the platform) ----

    /** Children of a folder: {document id, name, "dir" or null, size}. */
    private static ArrayList<String[]> list(ContentResolver r, Uri tree, Uri folder) {
        ArrayList<String[]> out = new ArrayList<>();
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(folder));
        try (Cursor c = r.query(kids, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE}, null, null, null)) {
            while (c != null && c.moveToNext() && out.size() < 4000)
                out.add(new String[]{c.getString(0), c.getString(1) == null ? "" : c.getString(1),
                        DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)) ? "dir" : null, c.getString(3)});
        } catch (RuntimeException ignored) { /* a folder that went away reads as empty */ }
        return out;
    }

    private static Uri child(ContentResolver r, Uri tree, Uri folder, String name) {
        for (String[] k : list(r, tree, folder)) if (k[1].equals(name)) return DocumentsContract.buildDocumentUriUsingTree(tree, k[0]);
        return null;
    }

    private static Uri folder(ContentResolver r, Uri tree, Uri parent, String name) throws IOException {
        Uri have = child(r, tree, parent, name);
        if (have != null) return have;
        Uri made = DocumentsContract.createDocument(r, parent, DocumentsContract.Document.MIME_TYPE_DIR, name);
        if (made == null) throw new IOException("the folder could not be made");
        return made;
    }

    private static void write(ContentResolver r, Uri tree, Uri folder, String name, byte[] data) throws IOException {
        try (OutputStream out = open(r, tree, folder, name)) { out.write(data); }
    }

    private static OutputStream open(ContentResolver r, Uri tree, Uri folder, String name) throws IOException {
        Uri doc = child(r, tree, folder, name);
        if (doc == null) doc = DocumentsContract.createDocument(r, folder, "application/octet-stream", name);
        OutputStream out = doc == null ? null : r.openOutputStream(doc, "wt");
        if (out == null) throw new IOException("the file could not be written");
        return out;
    }

    /** A device folder into a document folder, file by file; files of the same size not touched since "since" are left. */
    private static int copyOut(ContentResolver r, Uri tree, File from, Uri to, long since) throws IOException {
        File[] kids = from.listFiles();
        if (kids == null) return 0;
        ArrayList<String[]> there = list(r, tree, to);
        int n = 0;
        for (File k : kids) {
            if (k.getName().endsWith(".part")) continue;
            if (k.isDirectory()) { n += copyOut(r, tree, k, folder(r, tree, to, k.getName()), since); continue; }
            String size = null;
            for (String[] t : there) if (t[1].equals(k.getName())) size = t[3];
            if (size != null && Long.parseLong(size) == k.length() && k.lastModified() <= since) continue;
            try (InputStream in = new FileInputStream(k); OutputStream out = open(r, tree, to, k.getName())) { pump(in, out); }
            n++;
        }
        return n;
    }

    private static void pump(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 << 10];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    }

    static void wipe(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) wipe(k);
        f.delete();
    }

    private static String safe(String s) { return s.replaceAll("[\\\\/:*?\"<>|]", "").trim(); }

    private Saves() {}
}
