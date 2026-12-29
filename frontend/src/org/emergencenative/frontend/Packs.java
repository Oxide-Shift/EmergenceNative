// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Game packs: how a game's code reaches the one installed app, and how it is kept up to date.
 *
 * The launcher reads one signed list (index.json, on the project's own pack host) naming the newest launcher and
 * the newest pack of each kind: "game" (a game's own code), "runtime" (the engine libraries it was built
 * against) and "driver" (the graphics driver). A pack is a zip of libraries with a pack.json; the list and
 * every pack carry a detached signature (SHA256withECDSA) made with a key that never leaves its owner. The
 * matching public key ships inside this app (assets/packs.pub), so nothing unsigned is ever unpacked.
 *
 * On the device, in the app's private storage (code may only be loaded from there):
 *   files/packs/&lt;kind&gt;/&lt;id&gt;/&lt;build&gt;/...   an unpacked pack, files read-only
 *   files/packs/&lt;kind&gt;/&lt;id&gt;/current       the build number in use (written last, by rename)
 * The build before the current one is kept so a bad update can be undone ({@link #rollback}); older ones go.
 *
 * Installing a game's pack installs the runtime and driver it names first. A pack that needs a newer host
 * than this app has is not offered; the launcher's own update is ({@link SelfUpdate}).
 * Everything here runs on one background thread; listeners are called on the main thread.
 */
final class Packs {
    /** What the game host inside this app can load. A pack asking for more waits for a launcher update. */
    static final int HOST_API = 1;
    /**
     * Where the list lives. Not in the source: the project's own builds carry the pack host's address
     * (update-index.txt) and the certificate that host must present (packs-host.pem) as private assets, added
     * when the release is built (private/frontend-assets/, see tools/build_apks.py), the same way as the report
     * inbox. A build made without them never goes looking. "--es index <address>" points a test build elsewhere
     * (kept in Prefs; "--es index default" goes back to the built-in address).
     */
    static final String INDEX_ASSET = "update-index.txt", HOST_CERT_ASSET = "packs-host.pem";
    private static final long CHECK_EVERY = 12L * 3600 * 1000, PACK_MOST = 400L << 20;

    static final class Pack {
        String kind, id, version, url, notes;
        long build; int hostApi;
        long size, minFree;
        String sha256;
        /**
         * What the pack does, as one hash: its files and every manifest field the host acts on (arguments, load
         * order, title, requirements by content), never its build number or notes. Empty in lists made before it.
         */
        String content = "";
        /**
         * The same without what the pack requires ({@link #own(JSONObject)}): equal on the device and in the list
         * means only the runtime or driver it names is new, and that comes on its own. Empty in older lists.
         */
        String own = "";
        final ArrayList<String[]> requires = new ArrayList<>();   // {kind, id, build}
        long installed;   // build on this device, 0 when absent
        /** The build on this device does exactly what this one does: a newer number alone is nothing to fetch. */
        boolean same;
        boolean newer() { return build > installed && !same && hostApi <= HOST_API; }
        boolean needsLauncher() { return build > installed && !same && hostApi > HOST_API; }
        String key() { return kind + "/" + id; }
    }

    static final class Index {
        String generated = "";   // when the list was made (UTC)
        final ArrayList<Pack> packs = new ArrayList<>();
        final ArrayList<Drivers.Offer> drivers = new ArrayList<>();
        String launcherVersion, launcherUrl, launcherSha, launcherNotes = "";
        int launcherCode;
        /** A quiet launcher update (owner, 2026-12-09: "stealth ... no update pop up"): offered under Settings > Updates, never prompted. */
        boolean launcherQuiet;
        long launcherSize, fetched;
        /** News from the project to show once, or null (Notice). */
        Notice notice;
        Pack find(String kind, String id) {
            for (Pack p : packs) if (p.kind.equals(kind) && p.id.equals(id)) return p;
            return null;
        }
    }

    interface Progress { void at(String key, long done, long total, String stage); }

    static volatile Index index;
    /** The last look found the pack host empty (before the first release): not the player's connection. */
    static volatile boolean unpublished;
    static volatile String problem;
    /** True when this build has no update source at all: there is nothing to check, now or later. */
    static volatile boolean off;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Thread worker;
    private static final ArrayList<Runnable> queue = new ArrayList<>();

    private static synchronized void run(Runnable r) {
        queue.add(r);
        if (worker != null) return;
        worker = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            for (;;) {
                Runnable next;
                synchronized (Packs.class) {
                    if (queue.isEmpty()) { worker = null; return; }
                    next = queue.remove(0);
                }
                next.run();
            }
        }, "packs");
        worker.start();
    }

    // ---- Where things are ----

    static String indexUrl(Context c) {
        String own = builtIn(c);   // also sets up trust for the project's pack host
        String set = Prefs.get(c).getString(Prefs.UPDATE_INDEX, null);
        return set != null ? set : own;
    }

    /**
     * Every address to try for the list, in order. A build may carry several (one per line in update-index.txt), so
     * a server that is down or has moved does not cut players off. An address set for testing stands alone.
     */
    private static List<String> indexUrls(Context c) {
        String first = indexUrl(c);
        if (Prefs.get(c).getString(Prefs.UPDATE_INDEX, null) != null) return java.util.Collections.singletonList(first);
        return builtInAll;
    }

    private static String builtIn;
    private static volatile List<String> builtInAll = java.util.Collections.emptyList();

    /** The pack host's (first) index address this build carries, or "" when it carries none. */
    private static synchronized String builtIn(Context c) {
        if (builtIn != null) return builtIn;
        ArrayList<String> urls = new ArrayList<>();
        try (InputStream in = c.getAssets().open(INDEX_ASSET)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[512];
            for (int n; (n = in.read(buf)) > 0 && b.size() < 4096; ) b.write(buf, 0, n);
            for (String line : new String(b.toByteArray(), StandardCharsets.UTF_8).split("\\s+"))
                if (line.startsWith("https://")) urls.add(line);
        } catch (IOException ignored) {}
        if (!urls.isEmpty()) try (InputStream pem = c.getAssets().open(HOST_CERT_ASSET)) {
            java.security.KeyStore keys = java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());
            keys.load(null, null);
            int n = 0;   // one certificate per server, in one file
            for (java.security.cert.Certificate one : java.security.cert.CertificateFactory.getInstance("X.509").generateCertificates(pem))
                keys.setCertificateEntry("packs" + n++, one);
            javax.net.ssl.TrustManagerFactory trust = javax.net.ssl.TrustManagerFactory.getInstance(
                    javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
            trust.init(keys);
            javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, trust.getTrustManagers(), null);
            java.util.HashSet<String> hosts = new java.util.HashSet<>();
            for (String one : urls) hosts.add(hostPort(new URL(one)));
            hostTls = ctx.getSocketFactory();
            pinned = hosts;
        } catch (IOException | java.security.GeneralSecurityException e) {
            // Without its certificate the host can't be trusted: the check fails and says so, nothing else happens.
            Journal.note("pack host certificate unavailable", e.getClass().getSimpleName());
        }
        builtInAll = urls;
        return builtIn = urls.isEmpty() ? "" : urls.get(0);
    }

    /** The pack hosts ("host:port") and the only certificates trusted for them (set with the built-in addresses). */
    private static volatile java.util.Set<String> pinned = java.util.Collections.emptySet();
    private static volatile javax.net.ssl.SSLSocketFactory hostTls;

    private static String hostPort(URL u) {
        return u.getHost().toLowerCase(java.util.Locale.ROOT) + ":" + (u.getPort() >= 0 ? u.getPort() : u.getDefaultPort());
    }
    static File root(Context c) { return new File(c.getFilesDir(), "packs"); }
    static File home(Context c, String kind, String id) { return new File(root(c), kind + "/" + id); }

    static long installed(Context c, String kind, String id) {
        try {
            File cur = new File(home(c, kind, id), "current");
            return cur.isFile() ? Long.parseLong(new String(java.nio.file.Files.readAllBytes(cur.toPath()), StandardCharsets.UTF_8).trim()) : 0;
        } catch (IOException | NumberFormatException e) { return 0; }
    }

    /** The content hash of the build in use ("" when absent, or installed from a list made before content hashes). */
    static String installedContent(Context c, String kind, String id) {
        File dir = current(c, kind, id);
        if (dir == null) return "";
        try {
            return new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(dir, "pack.json").toPath()), StandardCharsets.UTF_8)).optString("content", "");
        } catch (IOException | JSONException e) { return ""; }
    }

    /** The "own" hash of the build in use, worked out from its pack.json ("" when absent or unreadable). */
    static String installedOwn(Context c, String kind, String id) {
        File dir = current(c, kind, id);
        if (dir == null) return "";
        try {
            return own(new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(dir, "pack.json").toPath()), StandardCharsets.UTF_8)));
        } catch (IOException | JSONException | RuntimeException e) { return ""; }
    }

    // Kept identical to own_hash in tools/build_pack.py: a difference only ever costs a download, never skips one
    // that is needed (the files are hashed one by one, so changed code always changes it).
    private static final java.util.Set<String> OWN_SKIP = new java.util.HashSet<>(java.util.Arrays.asList(
            "format", "version", "build", "content", "own", "notes", "requires", "files"));

    /** A pack's files and settings as one hash, leaving out what it requires (see build_pack.py). */
    static String own(JSONObject m) throws JSONException {
        StringBuilder t = new StringBuilder();
        JSONArray files = m.getJSONArray("files");
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            t.append(f.getString("path")).append('\n').append(f.getString("sha256")).append('\n');
        }
        ArrayList<String> keys = new ArrayList<>();
        for (java.util.Iterator<String> it = m.keys(); it.hasNext(); ) { String k = it.next(); if (!OWN_SKIP.contains(k)) keys.add(k); }
        java.util.Collections.sort(keys);
        for (String k : keys) t.append(k).append('=').append(canon(m.get(k))).append('\n');
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(t.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 8; i++) s.append(String.format("%02x", h[i] & 0xff));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static String canon(Object v) throws JSONException {
        if (v == null || v == JSONObject.NULL) return "null";
        if (v instanceof Boolean) return ((Boolean) v) ? "true" : "false";
        if (v instanceof Integer || v instanceof Long) return v.toString();
        if (v instanceof Number) return String.valueOf(((Number) v).doubleValue());
        if (v instanceof String) { String s = (String) v; return "s" + s.codePointCount(0, s.length()) + ":" + s; }
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v; StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < a.length(); i++) { if (i > 0) b.append(','); b.append(canon(a.get(i))); }
            return b.append(']').toString();
        }
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v; ArrayList<String> ks = new ArrayList<>();
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) ks.add(it.next());
            java.util.Collections.sort(ks);
            StringBuilder b = new StringBuilder("{");
            for (int i = 0; i < ks.size(); i++) { if (i > 0) b.append(','); b.append(ks.get(i)).append(':').append(canon(o.get(ks.get(i)))); }
            return b.append('}').toString();
        }
        throw new JSONException("unexpected value in pack.json");
    }

    /** The build in use's maturity ("stage" in pack.json): "experimental" when absent or unreadable, else as written. */
    static String installedStage(Context c, String kind, String id) {
        File dir = current(c, kind, id);
        if (dir == null) return "experimental";
        try {
            String s = new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(dir, "pack.json").toPath()), StandardCharsets.UTF_8)).optString("stage", "experimental");
            return s.equals("preview") || s.equals("release") ? s : "experimental";
        } catch (IOException | JSONException e) { return "experimental"; }
    }

    /** The folder the game host loads from, or null when the pack is not on this device. */
    static File current(Context c, String kind, String id) {
        long b = installed(c, kind, id);
        File dir = new File(home(c, kind, id), String.valueOf(b));
        return b > 0 && new File(dir, "pack.json").isFile() ? dir : null;
    }

    // ---- The list ----

    /** Fetches the list if the last look was long ago (or always, when asked). The result is in {@link #index}. */
    static void check(Context c, boolean now, final Runnable then) {
        final Context app = c.getApplicationContext();
        if (indexUrl(app).isEmpty()) { problem = T.t("Updates are not switched on in this build yet."); off = true; if (then != null) MAIN.post(then); return; }
        off = false;
        long last = Prefs.get(app).getLong(Prefs.UPDATE_CHECKED, 0);
        if (!now && index != null && System.currentTimeMillis() - last < CHECK_EVERY) { if (then != null) MAIN.post(then); return; }
        // A look already under way: wait for its answer rather than asking twice.
        synchronized (CHECK_WAITERS) {
            if (then != null) CHECK_WAITERS.add(then);
            if (checking) return;
            checking = true;
        }
        // Its own thread, not the install queue: a check pressed during a long download used to wait for the whole
        // download before it even started (owner, 2026-12-05: "I click it and don't see any visual feedback").
        new Thread(() -> {
            try {
                String url = null;
                Index ix = null;
                List<String> urls = indexUrls(app);
                boolean several = urls.size() > 1;
                String newest = Prefs.get(app).getString(Prefs.UPDATE_NEWEST, "");
                for (int i = 0; ix == null; i++) try {
                    url = urls.get(i);
                    byte[] body = fetch(url, 2 << 20), sig = fetch(url + ".sig", 4096);
                    if (!signed(app, body, sig)) throw new IOException("the update list is not signed by Emergence Native");
                    Index got = parse(new String(body, StandardCharsets.UTF_8));
                    // A server left behind still has a properly signed, older list, and taking it would offer older
                    // packs as updates. The dates are all written alike (UTC), so they compare as text.
                    if (several && got.generated.compareTo(newest) < 0) throw new IOException("this server's list is older than one already seen");
                    ix = got;
                } catch (IOException | JSONException | RuntimeException e) {
                    if (i + 1 >= urls.size()) throw e;
                    Journal.note("update server " + (i + 1) + " of " + urls.size() + " not usable", e.getClass().getSimpleName());
                }
                if (several) Prefs.get(app).edit().putString(Prefs.UPDATE_NEWEST, ix.generated).apply();
                // Addresses in the list may be bare file names: they sit beside the list itself.
                URL base = new URL(url);
                for (Pack p : ix.packs) {
                    p.installed = installed(app, p.kind, p.id);
                    p.same = p.installed > 0 && !p.content.isEmpty() && p.content.equalsIgnoreCase(installedContent(app, p.kind, p.id));
                    // A game whose own files and settings are unchanged, in a list where only the runtime it names
                    // is new: the game stays, the runtime is fetched by itself (8 MB instead of every game again).
                    if (!p.same && p.installed > 0 && !p.own.isEmpty() && p.own.equalsIgnoreCase(installedOwn(app, p.kind, p.id))) {
                        p.same = true;
                        Journal.note("pack unchanged", p.key() + " " + p.build + ": only what it requires is new");
                    }
                    p.url = new URL(base, p.url).toString();
                }
                if (ix.launcherUrl != null && !ix.launcherUrl.isEmpty()) ix.launcherUrl = new URL(base, ix.launcherUrl).toString();
                ix.fetched = System.currentTimeMillis();
                index = ix; problem = null; unpublished = false;
                Prefs.get(app).edit().putLong(Prefs.UPDATE_CHECKED, ix.fetched).apply();
            } catch (IOException | JSONException | RuntimeException e) {
                // The player gets one plain sentence whatever went wrong; the cause goes to the journal.
                // Nothing on the pack host yet (before the first release) is not a connection problem.
                unpublished = String.valueOf(e.getMessage()).contains("nothing has been published");
                problem = unpublished ? T.t("No game code has been published yet.") : T.t("No connection. Updates are checked again later.");
                Journal.note("update check failed", e.getClass().getSimpleName());
            }
            ArrayList<Runnable> done;
            synchronized (CHECK_WAITERS) { done = new ArrayList<>(CHECK_WAITERS); CHECK_WAITERS.clear(); checking = false; }
            for (Runnable r : done) MAIN.post(r);
        }, "packs-check").start();
    }

    /** True while the update list is being fetched. */
    static volatile boolean checking;
    private static final ArrayList<Runnable> CHECK_WAITERS = new ArrayList<>();

    private static Index parse(String text) throws JSONException {
        JSONObject o = new JSONObject(text);
        Index ix = new Index();
        ix.generated = o.optString("generated", "");
        JSONObject l = o.optJSONObject("launcher");
        if (l != null) {
            ix.launcherVersion = l.optString("version"); ix.launcherCode = l.optInt("versionCode");
            ix.launcherSize = l.optLong("size"); ix.launcherSha = l.optString("sha256"); ix.launcherUrl = l.optString("url");
            // "news" is for launchers whose update box scrolls (NewsPanel). "notes" is what older ones read; their box has no room for it.
            ix.launcherNotes = l.optString("news", l.optString("notes"));
            ix.launcherQuiet = l.optBoolean("quiet");
        }
        JSONArray a = o.optJSONArray("packs");
        for (int i = 0; a != null && i < a.length() && i < 64; i++) {
            JSONObject j = a.getJSONObject(i);
            Pack p = new Pack();
            p.kind = j.getString("kind"); p.id = j.getString("id");
            if (!p.kind.matches("game|runtime|driver") || !p.id.matches("[a-z0-9][a-z0-9._-]{0,40}")) continue;
            p.version = j.optString("version", ""); p.build = j.getLong("build"); p.hostApi = j.optInt("host_api", 1);
            p.size = j.optLong("size"); p.sha256 = j.getString("sha256"); p.url = j.getString("url");
            p.content = j.optString("content", "");
            p.own = j.optString("own", "");
            p.notes = j.optString("notes", ""); p.minFree = j.optLong("min_free_bytes", p.size * 4);
            JSONArray r = j.optJSONArray("requires");
            for (int k = 0; r != null && k < r.length(); k++) {
                JSONObject q = r.getJSONObject(k);
                p.requires.add(new String[]{q.getString("kind"), q.getString("id"), String.valueOf(q.getLong("build"))});
            }
            ix.packs.add(p);
        }
        // Drivers other people publish, offered for download (Drivers.Offer). Part of the signed list, so the address
        // and the SHA-256 of each file are ours to vouch for; the file itself comes from its author's own release.
        JSONArray d = o.optJSONArray("drivers");
        for (int i = 0; d != null && i < d.length() && i < 48; i++) {
            JSONObject j = d.optJSONObject(i);
            Drivers.Offer f = j == null ? null : Drivers.Offer.from(j);
            if (f != null) ix.drivers.add(f);
        }
        ix.notice = Notice.from(o.optJSONObject("notice"));
        return ix;
    }

    /** How many things could be updated right now (packs already on the device that have a newer build, plus the launcher). */
    static int waiting(Context c) {
        Index ix = index;
        if (ix == null) return 0;
        int n = SelfUpdate.newer(c, ix) ? 1 : 0;
        for (Pack p : ix.packs) if (p.installed > 0 && p.newer()) n++;
        return n;
    }

    // ---- Getting a pack ----

    /** Downloads, checks, unpacks and switches to a pack, with what it requires first. done gets null, or what went wrong. */
    static void install(Context c, final Pack want, final Progress progress, final java.util.function.Consumer<String> done) {
        final Context app = c.getApplicationContext();
        installing++;
        run(() -> {
            String err = null;
            try {
                Index ix = index;
                for (String[] r : want.requires) {
                    if (installed(app, r[0], r[1]) == Long.parseLong(r[2]) || new File(home(app, r[0], r[1]), r[2] + "/pack.json").isFile()) continue;
                    Pack dep = ix == null ? null : ix.find(r[0], r[1]);
                    // The part in use already does what the required build does (same content): nothing to fetch.
                    if (dep != null && dep.same && dep.build == Long.parseLong(r[2])) continue;
                    if (dep == null || dep.build != Long.parseLong(r[2])) throw new IOException("a part this needs (" + r[1] + ") is not in the update list");
                    one(app, dep, progress);
                }
                one(app, want, progress);
            } catch (IOException | JSONException | RuntimeException e) {
                err = e instanceof Stale ? "stale" : e.getMessage() == null ? T.t("the update could not be finished") : e.getMessage();
                Journal.note("pack failed", want.key() + " " + want.build + ": " + e.getClass().getSimpleName());
            }
            final String result = err;
            MAIN.post(() -> { installing--; if (installing == 0 && result == null) UiFeedback.done(app); done.accept(result); });
        });
    }

    /** Pack installs under way (main thread only). A screen showing one must not be rebuilt under it. */
    static int installing;

    private static void one(Context c, Pack p, Progress progress) throws IOException, JSONException {
        if (p.hostApi > HOST_API) throw new IOException("Emergence Native has to be updated first");
        if (p.size <= 0 || p.size > PACK_MOST) throw new IOException("the pack's size is not believable");
        File home = home(c, p.kind, p.id), dir = new File(home, String.valueOf(p.build));
        if (!home.isDirectory() && !home.mkdirs()) throw new IOException("no room on this device");
        // Already in use and whole (asked for twice, from two screens): unpacking again would empty the folder in use
        // first, and clear away the build to go back to. A damaged one is still fetched again.
        if (installed(c, p.kind, p.id) == p.build) {
            try { verify(dir, p); p.installed = p.build; return; }
            catch (IOException | JSONException | RuntimeException e) { Journal.note("pack damaged", p.key() + " " + p.build + ": fetched again"); }
        }
        if (new StatFs(c.getFilesDir().getPath()).getAvailableBytes() < Math.max(p.minFree, p.size * 3))
            throw new IOException("not enough free space: " + Games.size(Math.max(p.minFree, p.size * 3)) + " is needed");
        File zip = new File(c.getCacheDir(), "pack-" + p.kind + "-" + p.id + "-" + p.build + ".zip");
        download(p.url, zip, p.size, (d, t) -> tell(progress, p.key(), d, t, T.t("Downloading")));
        tell(progress, p.key(), p.size, p.size, T.t("Checking"));
        if (!hash(zip).equalsIgnoreCase(p.sha256)) { zip.delete(); throw new IOException("the download was damaged. Try again"); }
        if (!signed(c, zip, fetch(p.url + ".sig", 4096))) { zip.delete(); throw new IOException("the pack is not signed by Emergence Native"); }
        tell(progress, p.key(), 0, p.size, T.t("Unpacking"));
        Saves.wipe(dir);
        try {
            unpack(zip, dir);
            verify(dir, p);
        } catch (IOException | JSONException | RuntimeException e) { Saves.wipe(dir); throw e; }
        finally { zip.delete(); }
        // The switch: one small file, replaced by rename. Whatever was current becomes the one to go back to.
        long before = installed(c, p.kind, p.id);
        File tmp = new File(home, "current.part");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(String.valueOf(p.build).getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
        if (!tmp.renameTo(new File(home, "current"))) throw new IOException("the new version could not be switched on");
        if (before > 0 && before != p.build)
            try (FileOutputStream out = new FileOutputStream(new File(home, "previous"))) { out.write(String.valueOf(before).getBytes(StandardCharsets.UTF_8)); }
        File[] all = home.listFiles(File::isDirectory);
        if (all != null) for (File f : all) if (!f.getName().equals(String.valueOf(p.build)) && !f.getName().equals(String.valueOf(before))) Saves.wipe(f);
        p.installed = p.build;
        Journal.note("pack installed", p.key() + " build " + p.build + (before > 0 ? " (was " + before + ")" : ""));
    }

    /** Back to the build that was in use before the last update. False when there is none. */
    static boolean rollback(Context c, String kind, String id) {
        File home = home(c, kind, id), prev = new File(home, "previous");
        try {
            String b = new String(java.nio.file.Files.readAllBytes(prev.toPath()), StandardCharsets.UTF_8).trim();
            if (!new File(home, b + "/pack.json").isFile()) return false;
            File tmp = new File(home, "current.part");
            try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(b.getBytes(StandardCharsets.UTF_8)); }
            if (!tmp.renameTo(new File(home, "current"))) return false;
            prev.delete();
            Journal.note("pack rolled back", kind + "/" + id + " to build " + b);
            Index ix = index;
            Pack p = ix == null ? null : ix.find(kind, id);
            if (p != null) p.installed = Long.parseLong(b);
            return true;
        } catch (IOException | RuntimeException e) { return false; }
    }

    static boolean canRollback(Context c, String kind, String id) { return new File(home(c, kind, id), "previous").isFile(); }

    private static void tell(Progress p, String key, long done, long total, String stage) {
        if (p != null) MAIN.post(() -> p.at(key, done, total, stage));
    }

    // ---- Checking ----

    private static PublicKey key;

    private static synchronized PublicKey key(Context c) throws IOException {
        if (key != null) return key;
        try (InputStream in = c.getAssets().open("packs.pub")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            String pem = new String(b.toByteArray(), StandardCharsets.US_ASCII).replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
            key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.decode(pem, Base64.DEFAULT)));
            return key;
        } catch (java.security.GeneralSecurityException | IllegalArgumentException e) { throw new IOException("this app's update key is unreadable"); }
    }

    private static boolean signed(Context c, byte[] data, byte[] sig) throws IOException {
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(key(c));
            s.update(data);
            return s.verify(sig);
        } catch (java.security.GeneralSecurityException e) { return false; }
    }

    private static boolean signed(Context c, File f, byte[] sig) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(key(c));
            byte[] buf = new byte[256 << 10];
            for (int n; (n = in.read(buf)) > 0; ) s.update(buf, 0, n);
            return s.verify(sig);
        } catch (java.security.GeneralSecurityException e) { return false; }
    }

    static String hash(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[256 << 10];
            for (int n; (n = in.read(buf)) > 0; ) d.update(buf, 0, n);
            StringBuilder s = new StringBuilder();
            for (byte b : d.digest()) s.append(String.format("%02x", b));
            return s.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }

    /** Every file the pack's own list names is there, whole and unchanged; nothing else is in the folder. Then read-only. */
    private static void verify(File dir, Pack p) throws IOException, JSONException {
        JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(dir, "pack.json").toPath()), StandardCharsets.UTF_8));
        if (!p.kind.equals(o.optString("kind")) || !p.id.equals(o.optString("id")) || o.optLong("build") != p.build)
            throw new IOException("the pack is not the one the list promised");
        JSONArray files = o.getJSONArray("files");
        int found = 0;
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            File file = inside(dir, f.getString("path"));
            if (!file.isFile() || file.length() != f.getLong("size") || !hash(file).equalsIgnoreCase(f.getString("sha256")))
                throw new IOException("a file in the pack is damaged: " + f.getString("path"));
            file.setReadOnly();
            found++;
        }
        if (count(dir) != found + 1) throw new IOException("the pack holds files it does not list");
        new File(dir, "pack.json").setReadOnly();
    }

    private static int count(File d) {
        int n = 0;
        File[] kids = d.listFiles();
        if (kids != null) for (File k : kids) n += k.isDirectory() ? count(k) : 1;
        return n;
    }

    private static File inside(File dir, String path) throws IOException {
        if (!path.matches("[A-Za-z0-9._+-]+(/[A-Za-z0-9._+-]+){0,4}") || path.contains("..")) throw new IOException("a file name in the pack is not allowed");
        return new File(dir, path);
    }

    private static void unpack(File zip, File dir) throws IOException {
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
            byte[] buf = new byte[256 << 10];
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (e.isDirectory()) continue;
                File out = inside(dir, e.getName());
                File parent = out.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("no room on this device");
                try (FileOutputStream o = new FileOutputStream(out)) {
                    for (int n; (n = in.read(buf)) > 0; ) {
                        if ((total += n) > PACK_MOST * 3) throw new IOException("the pack unpacks to more than is believable");
                        o.write(buf, 0, n);
                    }
                }
            }
        }
    }

    // ---- The network ----

    private static HttpURLConnection open(String url) throws IOException {
        URL u = new URL(url);
        boolean local = "http".equals(u.getProtocol()) && (u.getHost().equals("10.0.2.2") || u.getHost().equals("127.0.0.1") || u.getHost().equals("localhost"));
        if (!"https".equals(u.getProtocol()) && !local) throw new IOException("updates only come over a secure connection");
        HttpURLConnection h = (HttpURLConnection) u.openConnection();
        // The project's pack hosts present their own certificates, and only those are trusted for them. Any
        // other https address (the launcher's download on the public release) goes through the system's trust.
        if (h instanceof javax.net.ssl.HttpsURLConnection && pinned.contains(hostPort(u))) {
            ((javax.net.ssl.HttpsURLConnection) h).setSSLSocketFactory(hostTls);
            h.setInstanceFollowRedirects(false);
        }
        h.setConnectTimeout(12000); h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", "EmergenceNative");
        return h;
    }

    private static byte[] fetch(String url, int most) throws IOException {
        HttpURLConnection h = open(url);
        try (InputStream in = h.getInputStream()) {
            if (h.getResponseCode() != 200) throw new IOException("the update server answered " + h.getResponseCode());
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16 << 10];
            for (int n; (n = in.read(buf)) > 0; ) { if (b.size() + n > most) throw new IOException("the update list is too large"); b.write(buf, 0, n); }
            return b.toByteArray();
        } catch (java.io.FileNotFoundException e) { throw new IOException("nothing has been published yet");
        } finally { h.disconnect(); }
    }

    interface Bytes { void at(long done, long total); }

    /** The list named a file that is no longer there: a newer list replaced it. The caller fetches the list again. */
    static final class Stale extends IOException { Stale() { super("stale"); } }

    /** A list older than this is looked at again when Updates opens. */
    static final long FRESH = 10L * 60 * 1000;

    /** To a file, picking up where an interrupted download stopped. */
    static void download(String url, File to, long size, Bytes progress) throws IOException {
        long have = to.isFile() ? to.length() : 0;
        if (have > size) { to.delete(); have = 0; }
        if (have == size) return;
        HttpURLConnection h = open(url);
        if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
        int first = h.getResponseCode();
        if (first == 404 || first == 410) { h.disconnect(); to.delete(); throw new Stale(); }
        try (InputStream in = h.getInputStream(); RandomAccessFile out = new RandomAccessFile(to, "rw")) {
            int code = first;
            if (code == 200) { have = 0; out.setLength(0); }
            else if (code != 206) throw new IOException("the update server answered " + code);
            out.seek(have);
            byte[] buf = new byte[256 << 10];
            long shown = 0;
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if ((have += n) > size) throw new IOException("the download is larger than the list said");
                if (have - shown > (512 << 10) || have == size) { shown = have; progress.at(have, size); }
            }
            if (have != size) throw new IOException("the connection dropped. Try again: it carries on from where it stopped");
        } finally { h.disconnect(); }
    }

    private Packs() {}
}
