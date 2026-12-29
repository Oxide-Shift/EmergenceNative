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
        File ext = Games.base(c);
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
        // In the player's language (the walkthrough's backup step read "This device > Backups" in a Russian launcher).
        // Both are texts the launcher already has; the folder's own name stays as it is on disk.
        String where = colon > 0 && !id.startsWith("primary") ? T.t("microSD card") : T.t("This device");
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
        h.postAtTime(() -> { try { backup(app, g); } catch (RuntimeException | IOException e) { Journal.note("backup failed", g.id + ": " + e.getClass().getSimpleName()); } },
                g, android.os.SystemClock.uptimeMillis() + 8000);
        profileChanged(app);   // a save often comes with progress on an achievement
    }

    private static final Object PROFILE = new Object();

    /**
     * Something the profile holds changed (a setting, an unlock): the profile file and the achievement unlocks are
     * written again once things are quiet (owner, 2026-12-06: backups should "auto update all the time, so players
     * have their latest and greatest").
     */
    static void profileChanged(Context c) {
        final Context app = c.getApplicationContext();
        if (!auto(app)) return;
        Handler h = worker();
        h.removeCallbacksAndMessages(PROFILE);
        h.postAtTime(() -> { try { profileOut(app); } catch (RuntimeException | IOException e) { Journal.note("profile backup failed", e.getClass().getSimpleName()); } },
                PROFILE, android.os.SystemClock.uptimeMillis() + 5000);
    }

    private static long caughtUp;

    /**
     * When the launcher comes back to the front (after a game, or after a while away): everything once more, so a
     * save made while the launcher was not there to hear of it is not left out. At most every two minutes; files
     * that have not changed are skipped, so a pass with nothing new costs a few folder listings.
     */
    static void catchUp(Context c) {
        final Context app = c.getApplicationContext();
        long now = android.os.SystemClock.uptimeMillis();
        if (!auto(app) || (caughtUp != 0 && now - caughtUp < 120_000)) return;
        caughtUp = now;
        worker().postAtTime(() -> {
            try { for (Games.Game g : Games.ALL) backup(app, g); profileOut(app); }
            catch (RuntimeException | IOException e) { Journal.note("backup failed", e.getClass().getSimpleName()); }
        }, PROFILE, now + 3000);
    }

    /** Settings that are the profile's: a change to one of them is backed up by itself. Kept so it is not collected. */
    private static SharedPreferences.OnSharedPreferenceChangeListener watching;

    static void watchSettings(Context c) {
        if (watching != null) return;
        final Context app = c.getApplicationContext();
        final java.util.HashSet<String> kept = new java.util.HashSet<>(java.util.Arrays.asList(KEPT));
        watching = (p, key) -> { if (key != null && kept.contains(key)) profileChanged(app); };
        Prefs.get(app).registerOnSharedPreferenceChangeListener(watching);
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
            } catch (RuntimeException | IOException e) { Journal.note("backup failed", e.getClass().getSimpleName()); n = -1; }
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
        Uri game = folder(r, tree, folder(r, tree, root(r, tree, top, true), "Saves"), safe(g.title));
        // One dated copy a day, made from the device's own files the first time anything changes that day.
        Uri earlier = folder(r, tree, game, "Earlier");
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        if (child(r, tree, earlier, today) == null) {
            copyOut(r, tree, cur, folder(r, tree, earlier, today), 0);
            prune(r, tree, earlier);
        }
        // Each game keeps its own "last backed up" time. One shared time let a backup of one game make another
        // game's changed saves look already done (save files often keep their size), so they were skipped.
        // The time counts only for the folder it was made in: after a change of folder, another device's save of the
        // same size there looked already done and stayed as the newest backup.
        String mine = Prefs.BACKUP_LAST + "." + g.id, where = mine + ".tree";
        long since = tree.toString().equals(Prefs.get(c).getString(where, null)) ? Prefs.get(c).getLong(mine, 0) : 0;
        long started = System.currentTimeMillis();
        int n = copyOut(r, tree, cur, folder(r, tree, game, "Latest"), since);
        Prefs.get(c).edit().putLong(mine, started).putString(where, tree.toString()).putLong(Prefs.BACKUP_LAST, System.currentTimeMillis()).apply();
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
     * What is being brought in for a game gathers beside its queue and takes the queue's place only when it is whole
     * and holds something. An empty or failed pick used to throw away saves already waiting for the game.
     */
    private static File staging(File queue) throws IOException {
        if (queue == null) throw new IOException("storage is away");
        File part = new File(queue.getParentFile(), "saves-bring.part"), old = new File(queue.getParentFile(), "saves-bring.old");
        // The app was stopped between the two renames below: what was waiting goes back first.
        File[] left = old.listFiles();
        if (left != null) for (File f : left) {
            File back = new File(queue, f.getName());
            if (!back.exists() && !((queue.isDirectory() || queue.mkdirs()) && f.renameTo(back))) throw new IOException("saves waiting could not be kept");
        }
        wipe(old);
        wipe(part);
        return part;
    }

    /** Puts what staging() gathered in the queue. Returns how many saves it holds; 0 leaves the queue as it was. */
    private static int queue(File part, File queue, String id) throws IOException {
        File[] got = new File(part, "00000001").listFiles();
        if (got == null || got.length == 0) { wipe(part); return 0; }
        File to = new File(queue, id), old = new File(new File(queue.getParentFile(), "saves-bring.old"), id);
        if (!queue.isDirectory() && !queue.mkdirs()) throw new IOException("no room");
        if (to.exists() && !((old.getParentFile().isDirectory() || old.getParentFile().mkdirs()) && to.renameTo(old)))
            throw new IOException("saves waiting could not be kept");
        if (!part.renameTo(to)) {
            if (old.exists()) old.renameTo(to);
            throw new IOException("the saves could not be queued");
        }
        wipe(old.getParentFile());
        return got.length;
    }

    /**
     * Looks through the chosen folder for this game's saves and queues them for the game. It accepts whatever
     * the player points at: an emulator's content folder, a profile folder inside it, the title's own folder,
     * or a backup made here. Returns how many saves were queued (0 when none were found).
     */
    static synchronized int importFrom(Context c, Games.Game g, Uri tree) throws IOException {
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
        File queue = dir(c, g, "inbox"), inbox = staging(queue);
        long[] budget = {IMPORT_MOST};
        if (packs != null) {
            copyIn(r, tree, packs, new File(inbox, "00000001"), budget, 0);
            if (headers != null) copyIn(r, tree, headers, new File(inbox, "Headers"), budget, 0);
        } else {
            // No emulator folders: saves straight off a console or a save site are single package files,
            // each saying inside which game it belongs to. Take the ones that are this game's.
            loose(r, tree, top, id, new File(inbox, "00000001"), budget, 0, new int[]{0});
        }
        int n = queue(inbox, queue, id);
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

    /**
     * Every setting the player chooses in the launcher (owner, 2026-12-06: "store app settings, like muted music").
     * Left out on purpose: where this device keeps its games, the backup folder itself, and what is only this
     * device's state (update checks, notices seen). The games' own control and option settings live in each game's
     * profile folder with its saves, so they travel with the saves.
     */
    private static final String[] KEPT = {Prefs.PLAYER_NAME, Prefs.MENU_MUSIC, Prefs.MUSIC_VOLUME, Prefs.ANIM_FPS, Prefs.REDUCE_MOTION, Prefs.SIMPLE_ART,
            Prefs.LOWER_BLACK, Prefs.LOWER_ALWAYS_CONTROLS, Prefs.OVERLAY_RIGHT, Prefs.BACKUP_AUTO, Prefs.LAST_GAME, Prefs.GAME_LANGUAGE, Prefs.SPANISH,
            Prefs.UI_SOUNDS, Prefs.UI_RUMBLE, Prefs.GRAPHICS, Prefs.CINEMATIC_BLUR, Prefs.SCREEN_FIT, Prefs.SPLIT_PADS, Prefs.USAGE_COUNT, Prefs.PERF_REPORTS,
            Prefs.ONLINE_ART, Prefs.RAAM_LOOK};

    /** Where a game keeps its achievement unlocks: in its own folder once it runs inside this app, else the import copy. */
    private static File unlocks(Context c, Games.Game g) {
        File ext = Games.base(c);
        if (ext == null) return null;
        File own = new File(ext, g.id + "/user/achievements/" + titleId(g) + ".toml");
        return own.isFile() || Games.packed(c, g) ? own : new File(ext, "import/" + g.id + "/achievements/" + titleId(g) + ".toml");
    }

    private static final java.util.regex.Pattern UNLOCK = java.util.regex.Pattern.compile("\\[unlocked\\.(\\d+)\\]\\s*filetime\\s*=\\s*(\\d+)");

    /** The unlocks in an SDK unlock file: achievement id to its Windows file time. */
    private static java.util.TreeMap<Integer, Long> unlocksIn(String toml) {
        java.util.TreeMap<Integer, Long> m = new java.util.TreeMap<>();
        java.util.regex.Matcher x = UNLOCK.matcher(toml);
        while (x.find()) try { m.put(Integer.parseInt(x.group(1)), Long.parseLong(x.group(2))); } catch (NumberFormatException ignored) {}
        return m;
    }

    /**
     * Brings backed-up unlocks into a game's own file without losing any it has: the two lists together, each
     * achievement at the earlier of its two times. Never while the game runs (it owns the file then); the copy
     * then waits beside its incoming saves. Returns how many unlocks were added.
     */
    private static int mergeUnlocks(Context c, Games.Game g, byte[] backed) throws IOException {
        java.util.TreeMap<Integer, Long> add = unlocksIn(new String(backed, StandardCharsets.UTF_8));
        if (add.isEmpty()) return 0;
        File own = unlocks(c, g);
        if (own == null) return 0;
        if (Games.hostedRunning(c, g)) {
            File wait = new File(dir(c, g, "inbox"), titleId(g) + ".toml");
            File p = wait.getParentFile();
            if (p != null && (p.isDirectory() || p.mkdirs())) java.nio.file.Files.write(wait.toPath(), backed);
            return add.size();
        }
        java.util.TreeMap<Integer, Long> have = own.isFile() && own.length() < (1 << 20)
                ? unlocksIn(new String(java.nio.file.Files.readAllBytes(own.toPath()), StandardCharsets.UTF_8)) : new java.util.TreeMap<>();
        int added = 0;
        for (java.util.Map.Entry<Integer, Long> e : add.entrySet()) {
            Long was = have.get(e.getKey());
            if (was == null) { have.put(e.getKey(), e.getValue()); added++; }
            else if (e.getValue() > 0 && e.getValue() < was) have.put(e.getKey(), e.getValue());
        }
        if (added == 0) return 0;
        StringBuilder out = new StringBuilder();
        for (java.util.Map.Entry<Integer, Long> e : have.entrySet())
            out.append("[unlocked.").append(e.getKey()).append("]\nfiletime = ").append(e.getValue()).append("\n\n");
        File p = own.getParentFile();
        if (p == null || (!p.isDirectory() && !p.mkdirs())) throw new IOException("no room");
        File part = new File(p, own.getName() + ".part");
        java.nio.file.Files.write(part.toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
        if (!part.renameTo(own)) { own.delete(); if (!part.renameTo(own)) throw new IOException("the unlocks could not be written"); }
        return added;
    }

    /**
     * A game's own options (sensitivity, invert, brightness...): the SDK keeps a title's profile settings as files named
     * after their setting ids in user/&lt;TITLEID&gt;/profile/User/ (sdk storage-paths; the folder name is fixed). The games
     * keep their options block in these three; put back in this order, 63E83FFF last, as Gow1Profile does, so a start
     * that sees it sees all three. Owner, 2026-12-06: back up "in game settings like sensitivity, brightness".
     */
    private static final String[] OPTION_FILES = {"63E83FFE", "63E83FFD", "63E83FFF"};

    private static File options(Context c, Games.Game g) {
        File ext = Games.base(c);
        return ext == null ? null : new File(ext, g.id + "/user/" + titleId(g) + "/profile/User");
    }

    private static byte[] readBytes(ContentResolver r, Uri doc) throws IOException {
        try (InputStream in = r.openInputStream(doc)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            if (in != null) pump(in, b);
            return b.toByteArray();
        }
    }

    /** Copies each game's options into Profile/Options/&lt;game&gt;-&lt;TITLEID&gt;/ when they differ from the copy there. */
    private static int optionsOut(Context c, ContentResolver r, Uri tree, Uri profile) throws IOException {
        int n = 0;
        for (Games.Game g : Games.ALL) {
            File dir = options(c, g);
            if (dir == null || !new File(dir, "63E83FFF").isFile()) continue;
            Uri mine = null;
            for (String name : OPTION_FILES) {
                File f = new File(dir, name);
                if (!f.isFile() || f.length() > (64 << 10)) continue;
                byte[] now = java.nio.file.Files.readAllBytes(f.toPath());
                if (mine == null) mine = folder(r, tree, folder(r, tree, profile, "Options"), g.id + "-" + titleId(g));
                Uri old = child(r, tree, mine, name);
                if (old != null && java.util.Arrays.equals(now, readBytes(r, old))) continue;
                write(r, tree, mine, name, now);
                n++;
            }
        }
        return n;
    }

    /** Puts backed-up options back into each game that is not running. Returns how many games got theirs. */
    private static int optionsIn(Context c, ContentResolver r, Uri tree, Uri profile) throws IOException {
        Uri all = child(r, tree, profile, "Options");
        if (all == null) return 0;
        int n = 0;
        for (Games.Game g : Games.ALL) {
            Uri from = child(r, tree, all, g.id + "-" + titleId(g));
            File dir = options(c, g);
            if (from == null || dir == null || Games.hostedRunning(c, g)) continue;   // a running game owns its options
            java.util.HashMap<String, byte[]> got = new java.util.HashMap<>();
            for (String[] k : list(r, tree, from))
                for (String name : OPTION_FILES)
                    if (k[1].equals(name) && k[2] == null && (k[3] == null || Long.parseLong(k[3]) <= (64 << 10)))
                        got.put(name, readBytes(r, DocumentsContract.buildDocumentUriUsingTree(tree, k[0])));
            if (!got.containsKey("63E83FFF") || (!dir.isDirectory() && !dir.mkdirs())) continue;
            for (String name : OPTION_FILES) {   // every one written aside first, then each put in place, 63E83FFF last
                byte[] b = got.get(name);
                if (b != null) java.nio.file.Files.write(new File(dir, name + ".part").toPath(), b);
            }
            for (String name : OPTION_FILES) {
                File part = new File(dir, name + ".part"), to = new File(dir, name);
                if (!part.isFile()) continue;
                if (!part.renameTo(to)) { to.delete(); if (!part.renameTo(to)) throw new IOException("the options could not be written"); }
            }
            n++;
        }
        return n;
    }

    static int profileOut(Context c) throws IOException {
        Uri tree = tree(c);
        if (tree == null) return 0;
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri profile = folder(r, tree, root(r, tree, top, true), "Profile");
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
        // Achievements: each game's unlock file, from where the game really keeps it. A copy is never made smaller
        // here: unlocks already in the backup that this device lacks (a fresh install) are kept in it.
        for (Games.Game g : Games.ALL) {
            File toml = unlocks(c, g);
            if (toml == null || !toml.isFile() || toml.length() > (1 << 20)) continue;
            byte[] mine = java.nio.file.Files.readAllBytes(toml.toPath());
            Uri ach = folder(r, tree, profile, "Achievements");
            String name = g.id + "-" + titleId(g) + ".toml";
            Uri old = child(r, tree, ach, name);
            if (old != null) {
                java.util.TreeMap<Integer, Long> have = unlocksIn(new String(mine, StandardCharsets.UTF_8)), there = unlocksIn(read(r, old));
                if (have.keySet().containsAll(there.keySet()) && have.size() == there.size()) continue;   // nothing new
                if (!have.keySet().containsAll(there.keySet())) {
                    there.putAll(have);
                    StringBuilder out = new StringBuilder();
                    for (java.util.Map.Entry<Integer, Long> e : there.entrySet())
                        out.append("[unlocked.").append(e.getKey()).append("]\nfiletime = ").append(e.getValue()).append("\n\n");
                    mine = out.toString().getBytes(StandardCharsets.UTF_8);
                }
            }
            write(r, tree, ach, name, mine);
            n++;
        }
        return n + optionsOut(c, r, tree, profile);
    }

    /** Name and settings back from the backup folder; achievement progress is queued for each game. -1: nothing there. */
    static int profileIn(Context c) throws IOException {
        Uri tree = tree(c);
        if (tree == null) return -1;
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri root = root(r, tree, top, false);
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
                if ((k.equals(Prefs.SPANISH) || k.equals(Prefs.GAME_LANGUAGE)) && !(v instanceof String)) continue;
                if (k.equals(Prefs.PLAYER_NAME)) e.putString(k, Prefs.cleanName(String.valueOf(v)));
                else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) e.putInt(k, (Integer) v);
                // Language, graphics and last game are words; each is checked again by whatever reads it.
                else if (v instanceof String && ((String) v).length() <= 32) e.putString(k, (String) v);
                else continue;
                n++;
            }
            e.apply();
        } catch (JSONException e) { throw new IOException("the profile file is damaged"); }
        Uri ach = child(r, tree, profile, "Achievements");
        if (ach != null) for (String[] k : list(r, tree, ach)) {
            for (Games.Game g : Games.ALL) {
                if (!k[1].equals(g.id + "-" + titleId(g) + ".toml") || k[3] == null || Long.parseLong(k[3]) > (1 << 20)) continue;
                // Into the game's own unlock file, added to what it has: a lost device's achievements are earned again.
                mergeUnlocks(c, g, read(r, DocumentsContract.buildDocumentUriUsingTree(tree, k[0])).getBytes(StandardCharsets.UTF_8));
                n++;
            }
        }
        return n + optionsIn(c, r, tree, profile);
    }

    private static String read(ContentResolver r, Uri doc) throws IOException {
        try (InputStream in = r.openInputStream(doc)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            if (in != null) pump(in, b);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ---- A backup already in a chosen folder ----

    /** What a backup made by this app holds, found in a folder the player just chose. */
    static final class Found {
        String saved = "";                                  // when its profile was last written, as written there
        final ArrayList<Games.Game> games = new ArrayList<>();   // the games it has saves for
        boolean profile, achievements;
    }

    /** Looks in the chosen folder for a backup from this app (on another device, or before a reset). Null: none. */
    static Found detect(Context c, Uri tree) {
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        // The player may pick the folder above the backup or the backup folder itself.
        Uri root;
        try { root = root(r, tree, top, false); } catch (IOException e) { return null; }
        if (root == null) return null;
        Found f = new Found();
        Uri saves = child(r, tree, root, "Saves");
        if (saves != null) for (Games.Game g : Games.ALL) {
            Uri game = child(r, tree, saves, safe(g.title));
            Uri latest = game == null ? null : child(r, tree, game, "Latest");
            Uri title = latest == null ? null : child(r, tree, latest, titleId(g));
            Uri packs = title == null ? null : child(r, tree, title, "00000001");
            if (packs != null && holdsFile(r, tree, packs, 0)) f.games.add(g);   // an empty save folder is no save
        }
        Uri profile = child(r, tree, root, "Profile");
        Uri file = profile == null ? null : child(r, tree, profile, "profile.json");
        if (file != null) {
            f.profile = true;
            try { f.saved = new JSONObject(read(r, file)).optString("saved", ""); } catch (IOException | JSONException | RuntimeException ignored) {}
        }
        Uri ach = profile == null ? null : child(r, tree, profile, "Achievements");
        f.achievements = ach != null && !list(r, tree, ach).isEmpty();
        return f.games.isEmpty() && !f.profile ? null : f;
    }

    /**
     * Everything in a backup back onto this device: name, settings, achievements, and each game's newest saves,
     * which go into the game the next time it starts (beside any it already has). The folder must already be the
     * chosen one. Returns how many games' saves were queued.
     */
    static synchronized int restoreAll(Context c, Uri tree) throws IOException {
        try { profileIn(c); } catch (IOException e) { Journal.note("profile restore failed", e.getClass().getSimpleName()); }
        ContentResolver r = c.getContentResolver();
        Uri top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri root = root(r, tree, top, false);
        if (root == null) return 0;
        Uri saves = child(r, tree, root, "Saves");
        int games = 0;
        if (saves != null) for (Games.Game g : Games.ALL) {
            Uri game = child(r, tree, saves, safe(g.title));
            Uri latest = game == null ? null : child(r, tree, game, "Latest");
            Uri title = latest == null ? null : child(r, tree, latest, titleId(g));
            if (title == null) continue;
            File queue = dir(c, g, "inbox"), inbox = staging(queue);
            long[] budget = {IMPORT_MOST};
            for (String[] k : list(r, tree, title))
                if (k[2] != null && (k[1].equals("00000001") || k[1].equalsIgnoreCase("Headers")))
                    copyIn(r, tree, k[0], new File(inbox, k[1]), budget, 0);
            if (queue(inbox, queue, titleId(g)) > 0) games++;
        }
        Journal.note("backup restored", games + " games' saves queued");
        return games;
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

    /**
     * The backup's own folder: "Emergence Native Backups" inside the chosen one, or the chosen one itself when the
     * player picked that folder directly (so a backup is never made inside a backup). Null when absent and not made.
     */
    private static Uri root(ContentResolver r, Uri tree, Uri top, boolean make) throws IOException {
        String id = DocumentsContract.getTreeDocumentId(tree);
        if (id.endsWith("/" + ROOT) || id.endsWith(":" + ROOT)) return top;
        return make ? folder(r, tree, top, ROOT) : child(r, tree, top, ROOT);
    }

    /** True when a file sits anywhere under the folder (save packages are folders, and a game may leave them empty). */
    private static boolean holdsFile(ContentResolver r, Uri tree, Uri folder, int depth) {
        for (String[] k : list(r, tree, folder)) {
            if (k[2] == null) return true;
            if (depth < 6 && holdsFile(r, tree, DocumentsContract.buildDocumentUriUsingTree(tree, k[0]), depth + 1)) return true;
        }
        return false;
    }

    private static Uri child(ContentResolver r, Uri tree, Uri folder, String name) {
        ArrayList<String[]> kids = list(r, tree, folder);
        for (String[] k : kids) if (k[1].equals(name)) return DocumentsContract.buildDocumentUriUsingTree(tree, k[0]);
        // A memory card does not tell "MrL" from "MRL": asking it for a new file beside the old one makes "MrL (1)",
        // "MrL (2)" and so on, and after 32 of them every backup fails (seen on an Odin 3, 2026-12-23). The file
        // that differs only in capitals is the same file there, so it is the one written over.
        for (String[] k : kids) if (k[1].equalsIgnoreCase(name)) return DocumentsContract.buildDocumentUriUsingTree(tree, k[0]);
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
            if (size == null) for (String[] t : there) if (t[1].equalsIgnoreCase(k.getName())) size = t[3];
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
