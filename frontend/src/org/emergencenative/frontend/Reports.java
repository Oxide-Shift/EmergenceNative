// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;

/**
 * Everything this app ever sends, to the project's own inbox (tools/reporting/inbox.py) and nowhere else.
 *
 * Player count: while the app is open or one of its games is played, every five minutes, a random install ID made
 * on first use (not tied to an account or a person), the app version, Android API level, a coarse device type, the
 * device's maker and model, chip and GPU, the display count, which games are set up and which one is being played.
 * No location, no saves, no names.
 * Players turn it off in Settings. Demo data never sends.
 *
 * Crash reports: kept on the device until the player answers that one report: Send, Skip or Copy details.
 * The preview shows exactly what would be sent. Each record names its game ("shell" for this app itself).
 *
 * The connection trusts only the inbox's own certificate shipped in assets.
 */
final class Reports {
    /**
     * Where reports go. Not in the source: the address and the certificate it must present are added to the
     * app when the project's own release is built (private/frontend-assets/, see tools/build_apks.py). A build
     * made without them has no inbox and sends nothing.
     */
    private String[] bases;

    /** The inbox's addresses, in the order to try them (one per line in the file). */
    private synchronized String[] bases() throws IOException {
        if (bases == null) try (InputStream in = app.getAssets().open("report-inbox.txt")) {
            byte[] b = new byte[512];
            int n = Math.max(0, in.read(b));
            java.util.ArrayList<String> all = new java.util.ArrayList<>();
            for (String s : new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8).split("\\s+"))
                if (s.startsWith("https://")) all.add(s.endsWith("/") ? s : s + "/");
            if (all.isEmpty()) throw new IOException("No report inbox in this build");
            bases = all.toArray(new String[0]);
        } catch (java.io.FileNotFoundException e) { throw new IOException("No report inbox in this build"); }
        return bases;
    }
    private static final long BEAT_MS = 5 * 60 * 1000L;   // was 10 until 2026-12-04; the inbox's "open now" window follows it
    private static javax.net.ssl.SSLSocketFactory tls;

    private final Context app;
    private final SharedPreferences store;
    private final Games games;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String version = "";
    private int versionCode;
    /** The launcher is on screen (onStart to onStop). */
    private boolean running;
    /** The check-in beat is scheduled: while the launcher is on screen, and on through a game started from it. */
    private boolean beating;
    private volatile boolean sending;

    /**
     * Every five minutes while the launcher is on screen or one of its games is being played. A game runs in this
     * app's own ":game" process, in front of the launcher, so the launcher is stopped then; the beat goes on from
     * here and names the game, so the count can say who is playing what (owner, 2026-12-04: "5 active players, 2 in
     * gears 3, 1 in gears 1..."). It ends once neither is true.
     */
    private final Runnable beat = new Runnable() {
        @Override public void run() {
            String game = SessionReports.running(app);
            if (!running && game == null) { beating = false; return; }
            checkin(game);
            main.postDelayed(this, BEAT_MS);
        }
    };

    /** A game has just been started: say so soon instead of at the next beat (it is then in front of the launcher). */
    void playingSoon() {
        if (games.demo != null) return;
        main.removeCallbacks(beat);
        beating = true;
        main.postDelayed(beat, 30 * 1000L);
    }

    Reports(Context c, Games games) {
        app = c.getApplicationContext();
        this.games = games;
        store = app.getSharedPreferences("reports", Context.MODE_PRIVATE);
        try {
            PackageInfo info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
            version = info.versionName;
            versionCode = info.versionCode;
            installedAt = info.lastUpdateTime;
            lookForExits();
        } catch (PackageManager.NameNotFoundException ignored) {}
    }

    private long installedAt;

    /**
     * Looks at Android's exit history again. At the launcher's own start, and each time it comes back to the front:
     * a game that crashes leaves the launcher running, so a look at start alone never saw that crash until the
     * launcher itself was restarted (found on the Thor, 2026-12-10: the graphics-driver notice says a report helps,
     * and no report was offered).
     */
    void lookForExits() {
        if (installedAt <= 0) return;
        new Thread(() -> { try { readOwnExits(installedAt); } catch (RuntimeException ignored) {} }, "own-exits").start();
    }

    /** Foreground only: started in onStart, stopped in onStop. */
    void start() {
        if (running || games.demo != null) return;
        running = true;
        main.removeCallbacks(beat); beating = true; main.post(beat);   // back from a game: say so now
        retry(); sessions(); retryPlayerReports();
    }

    /** This app's version name ("" when unknown), as reports carry it. */
    static String appVersion(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return ""; }
    }

    // ---- Performance reports (SessionReports) ----

    private volatile boolean summarising;

    /**
     * Summarises play sessions that have finished since the last look and sends the waiting summaries. Sent without
     * asking, unless the player turned "Performance reports" off; with it off, logs are still marked done and old
     * ones trimmed, and nothing is made or sent.
     */
    private void sessions() {
        if (summarising || emulator()) return;
        summarising = true;
        new Thread(() -> {
            try {
                boolean on = Prefs.get(app).getBoolean(Prefs.PERF_REPORTS, true);
                SessionReports.scan(app, store, on, SessionReports.running(app));
                if (!on) { dropSessions(); return; }
                for (String key : new ArrayList<>(store.getAll().keySet())) {
                    if (!key.startsWith("session.") || store.getLong("retry." + key, 0) > System.currentTimeMillis()) continue;
                    String body = store.getString(key, null);
                    if (body == null) continue;
                    int status;
                    try { status = post("v1/sessions", body); } catch (IOException e) { status = -1; }
                    SharedPreferences.Editor e = store.edit();
                    // 201 taken; 400/413 never deliverable; 404 an inbox from before this route: keep it for later.
                    if (status == 201 || status == 400 || status == 413) e.remove(key).remove("retry." + key);
                    else e.putLong("retry." + key, System.currentTimeMillis() + 60 * 60 * 1000L);
                    e.commit();
                    if (status != 201 && status != 400 && status != 413) break;   // offline or away: try again later
                }
            } catch (RuntimeException ignored) {
            } finally { summarising = false; }
        }, "sessions").start();
    }

    /** The player turned performance reports off: summaries still waiting are not sent. */
    void dropSessions() {
        SharedPreferences.Editor e = store.edit();
        for (String key : store.getAll().keySet()) if (key.startsWith("session.") || key.startsWith("retry.session.")) e.remove(key);
        e.apply();
    }
    /** The launcher left the screen. The beat carries on only while one of its games is being played (see beat). */
    void stop() { running = false; }

    // ---- Player count ----

    /**
     * An Android emulator is a development preview, never a player. Each fresh emulator would otherwise count as a
     * new install (the preview AVD is Thor-shaped, so two previews showed up as two extra Thor players).
     */
    static boolean emulator() {
        String hardware = String.valueOf(Build.HARDWARE), product = String.valueOf(Build.PRODUCT),
                print = String.valueOf(Build.FINGERPRINT);
        return hardware.contains("ranchu") || hardware.contains("goldfish") || product.startsWith("sdk_")
                || product.contains("emulator") || print.startsWith("generic") || print.contains("/sdk_gphone");
    }

    /** @param now the game being played (its process is running), or null in the launcher */
    private void checkin(final String now) {
        if (!Prefs.get(app).getBoolean(Prefs.USAGE_COUNT, true) || sending || versionCode <= 0 || emulator()) return;
        new Thread(() -> {
            try {
                String id = store.getString("id", null);
                if (id == null) { id = UUID.randomUUID().toString(); store.edit().putString("id", id).apply(); }
                JSONArray have = new JSONArray();
                for (Games.Game g : Games.ALL) {
                    Games.State s = games.status(g).state;
                    if (s == Games.State.READY || s == Games.State.RUNNING || s == Games.State.UNKNOWN) have.put(g.id);
                }
                JSONObject body = new JSONObject().put("id", id).put("version", version).put("version_code", versionCode)
                        .put("android", Build.VERSION.SDK_INT).put("device", deviceType()).put("displays", displays())
                        .put("playing", now != null).put("game", now == null ? JSONObject.NULL : now).put("games", have);
                // The language the app runs in. An inbox from before this field refuses the whole check-in (400);
                // it is then sent again without it, so the count never depends on the inbox being updated first.
                // The chip and GPU came later still (which devices people run, for the support list): same rule,
                // newest form first, then the one before it, then the first.
                Device.Info dev = Device.info(app);
                JSONObject spoken = new JSONObject(body.toString()).put("language", T.tag);
                JSONObject full = new JSONObject(spoken.toString());
                if (!sayable(dev.soc).isEmpty()) full.put("soc", sayable(dev.soc));
                if (!sayable(dev.gpu).isEmpty()) full.put("gpu", sayable(dev.gpu));
                // The maker and model came last (owner, 2026-12-04: which devices people play on, by name).
                JSONObject named = new JSONObject(full.toString());
                if (!sayable(Build.MANUFACTURER).isEmpty()) named.put("maker", sayable(Build.MANUFACTURER));
                if (!sayable(Build.MODEL).isEmpty()) named.put("model", sayable(Build.MODEL));
                if (post("v1/checkin", named.toString()) == 400 && post("v1/checkin", full.toString()) == 400
                        && post("v1/checkin", spoken.toString()) == 400)
                    post("v1/checkin", body.toString());
            } catch (IOException | JSONException | RuntimeException ignored) {
                // Silent by design: offline, or the server is away. The next beat tries again.
            }
        }, "checkin").start();
    }

    /** A chip or GPU name cut down to what the inbox takes: plain letters, digits and a few signs, 64 at most. */
    static String sayable(String s) {
        String t = s == null ? "" : s.replaceAll("[^A-Za-z0-9 ()._+-]", "").trim();
        return t.length() > 64 ? t.substring(0, 64) : t;
    }

    int displays() {
        DisplayManager dm = app.getSystemService(DisplayManager.class);
        return dm == null ? 1 : Math.max(1, Math.min(16, dm.getDisplays().length));
    }

    /** Coarse type from capabilities, never from the model name: second-screen shape, pad, screen size. */
    String deviceType() {
        DisplayManager dm = app.getSystemService(DisplayManager.class);
        Display[] second = dm == null ? new Display[0] : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if (second.length > 0) {
            android.graphics.Point size = new android.graphics.Point();
            second[0].getRealSize(size);
            float aspect = Math.max(size.x, size.y) / (float) Math.max(1, Math.min(size.x, size.y));
            return aspect < 1.24f ? "thor" : aspect < 1.45f ? "duo" : "other";
        }
        boolean pad = false;
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (d != null && !d.isExternal() && (d.getSources() & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD) pad = true;
        }
        if (pad) return "handheld";
        return app.getResources().getConfiguration().smallestScreenWidthDp >= 600 ? "tablet" : "phone";
    }

    // ---- Crash reports ----

    /**
     * Which game was started when, the last few starts ("<wall ms>:<game id>;..."): a crash found later is put down to
     * the game that was running at that moment. Going by the game started last named the wrong one whenever another
     * game had been started between the crash and the look (a Gears 2 crash reported as Gears 3, 2026-12-02).
     */
    static void noteStart(android.content.Context c, String gameId) {
        android.content.SharedPreferences p = Prefs.get(c);
        String list = p.getString(Prefs.GAME_STARTS, "");
        String entry = System.currentTimeMillis() + ":" + gameId;
        String[] old = list.isEmpty() ? new String[0] : list.split(";");
        StringBuilder b = new StringBuilder(entry);
        for (int i = 0; i < old.length && i < 15; i++) b.append(';').append(old[i]);
        p.edit().putString(Prefs.GAME_STARTS, b.toString()).apply();
    }

    /** The game last started at or before this wall-clock time, or null when the record doesn't go back that far. */
    private String gameRunningAt(long time) {
        String list = Prefs.get(app).getString(Prefs.GAME_STARTS, "");
        if (list.isEmpty()) return null;
        for (String e : list.split(";")) {   // newest first
            int colon = e.indexOf(':');
            if (colon <= 0) continue;
            try {
                if (Long.parseLong(e.substring(0, colon)) <= time) return e.substring(colon + 1);
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    /** This app's own crashes since the last look, from Android's exit history. Nothing is sent from here. */
    private synchronized void readOwnExits(long installedAt) {
        ActivityManager am = app.getSystemService(ActivityManager.class);
        if (am == null) return;
        long since = Math.max(installedAt, store.getLong("lastExit", 0)), latest = since;
        for (ApplicationExitInfo exit : am.getHistoricalProcessExitReasons(app.getPackageName(), 0, 8)) {
            long time = exit.getTimestamp();
            if (time <= since) continue;
            latest = Math.max(latest, time);
            int reason = exit.getReason();
            if (reason != ApplicationExitInfo.REASON_CRASH && reason != ApplicationExitInfo.REASON_CRASH_NATIVE
                    && reason != ApplicationExitInfo.REASON_ANR) continue;
            // The player chose End session: the game is closed on purpose, and an engine that falls over while it
            // is being closed has lost nothing. Not a crash to anyone.
            long ended = Prefs.get(app).getLong(Prefs.SESSION_ENDED, 0);
            if (exit.getProcessName() != null && exit.getProcessName().endsWith(":game") && time >= ended - 2000 && time <= ended + 15000) continue;
            // "Not responding" while in the background with no window to answer for (the device asleep, another app
            // in front): Android gives up on it, the player saw nothing go wrong, and the next start offered a crash
            // report for it (a Thor, 2026-12-11: "bg anr ... Application does not have a focused window").
            if (reason == ApplicationExitInfo.REASON_ANR && exit.getImportance() > ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
                    && String.valueOf(exit.getDescription()).contains("bg anr")) continue;
            try {
                JSONObject failure = new JSONObject().put("android_exit_reason", reason).put("importance", exit.getImportance());
                if (exit.getPss() > 0) failure.put("process_pss_kib", exit.getPss());
                if (exit.getRss() > 0) failure.put("process_rss_kib", exit.getRss());
                String process = exit.getProcessName() == null ? "" : exit.getProcessName();
                // A game hosted in this app runs in its own process, <package>:game; which game it was is the
                // one started last before the crash (noteStart), else the one started last at all. (An older layout
                // named the process after the game: <package>:<game id>.)
                String game = "shell";
                if (process.endsWith(":game")) {
                    String atCrash = gameRunningAt(time);
                    game = Games.byId(atCrash != null ? atCrash : Prefs.get(app).getString(Prefs.LAST_GAME, "gow3")).id;
                }
                for (Games.Game g : Games.ALL) if (process.endsWith(":" + g.id)) game = g.id;
                // More of what Android knows about it, for the attachments (sent only with the player's Send).
                String why = exit.getDescription();
                if (why != null && !why.isEmpty()) failure.put("description", clean(why, 160));
                failure.put("process", clean(process, 64)).put("pid", exit.getPid()).put("crash_time", time / 1000);
                // A crash in the game process's Java leaves its exception behind (GameHostActivity.keepJavaCrash):
                // the class, message and top frames, when the file is from this crash.
                if (reason == ApplicationExitInfo.REASON_CRASH && !game.equals("shell")) {
                    java.io.File base = Games.base(app);
                    java.io.File jc = base == null ? null : new java.io.File(base, game + "/logs/java_crash.txt");
                    if (jc != null && jc.isFile() && Math.abs(jc.lastModified() - time) < 20000 && jc.length() < 16384) {
                        try {
                            failure.put("java", clean(new String(java.nio.file.Files.readAllBytes(jc.toPath()),
                                    java.nio.charset.StandardCharsets.UTF_8).replace('\n', '|'), 1200));
                        } catch (IOException ignored) {}
                    }
                }
                // The launcher's own Java: the classes and code lines CrashTrail kept as it fell over (no message
                // text), when its file is from this crash. The first of our own lines is the report's location.
                String shellAt = "";
                if (reason == ApplicationExitInfo.REASON_CRASH && game.equals("shell")) {
                    String trail = CrashTrail.read(app, time);
                    if (trail != null) {
                        failure.put("java", clean(trail.replace("\n", " | "), 1200));
                        shellAt = CrashTrail.where(trail);
                    }
                }
                // Android's own trace of it (native tombstone or ANR dump), read once: kept beside the report, and
                // its signal and abort message go into the report itself.
                byte[] trace = null;
                try { trace = readCapped(exit.getTraceInputStream()); } catch (IOException | RuntimeException ignored) {}
                traceFacts(trace, failure);
                // Where it stopped, the renderer and the engine build: from the game's own log of that session.
                String[] where = game.equals("shell") ? null : fromGameLog(game, time, failure);
                String id = record(game, game.equals("shell") ? "shell" : "game", exit.getStatus(),
                        where != null && !where[0].isEmpty() ? where[0] : !shellAt.isEmpty() ? shellAt : "unknown",
                        reason == ApplicationExitInfo.REASON_ANR ? "not responding" : "crash",
                        where != null && !where[1].isEmpty() ? where[1] : "none", where != null ? where[2] : "", failure);
                if (trace != null) PlayerReport.keepTrace(app, id, new java.io.ByteArrayInputStream(trace));
            } catch (JSONException ignored) {}
        }
        if (latest > since) store.edit().putLong("lastExit", latest).apply();
    }

    private static byte[] readCapped(java.io.InputStream in) throws IOException {
        if (in == null) return null;
        try (java.io.InputStream src = in) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16 << 10];
            for (int n; (n = src.read(buf)) > 0 && out.size() < (512 << 10); ) out.write(buf, 0, n);
            return out.size() == 0 ? null : out.toByteArray();
        }
    }

    /**
     * The signal, the thread and Android's abort message, picked out of the trace's readable text (a native tombstone
     * is a protobuf, but these are plain strings inside it). Crash reports used to arrive with no hint of what failed.
     */
    static void traceFacts(byte[] trace, JSONObject failure) {
        if (trace == null) return;
        try {
            java.util.List<String> runs = new java.util.ArrayList<>();
            StringBuilder b = new StringBuilder();
            for (int i = 0; i <= Math.min(trace.length, 64 << 10); i++) {
                int c = i < trace.length ? trace[i] & 0xff : 0;
                if (c >= 0x20 && c < 0x7f) { b.append((char) c); continue; }
                if (b.length() >= 6) runs.add(b.toString());
                b.setLength(0);
            }
            for (int i = 0; i < runs.size(); i++) {
                String r = runs.get(i);
                if (!failure.has("signal") && r.matches(".*\\bSIG[A-Z]{3,6}\\b.*")) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("SIG[A-Z]{3,6}").matcher(r);
                    if (m.find()) failure.put("signal", m.group());
                }
                if (!failure.has("abort") && r.matches("(?i).*(scudo error|terminating|abort message|check failed|assert|bad_alloc|out of memory).*"))
                    failure.put("abort", clean(r, 160));
            }
        } catch (JSONException | RuntimeException ignored) {}
    }

    /**
     * {location, renderer, engine} for a game crash at this time, from the game's log of that session (the newest log
     * written no later than a minute after the crash). The location is the last critical line (else the last error),
     * the renderer the Vulkan device and driver, the engine the runtime pack it ran. The map it was on goes into the
     * failure facts as "place", the last error in full as "last_error". Null when there is no such log.
     */
    private String[] fromGameLog(String game, long time, JSONObject failure) {
        java.io.File base = Games.base(app);
        java.io.File[] logs = base == null ? null : new java.io.File(new java.io.File(base, game), "logs")
                .listFiles((d, n) -> n.startsWith(game + "_") && n.endsWith(".log"));
        if (logs == null) return null;
        java.io.File best = null;
        for (java.io.File f : logs)
            if (f.lastModified() <= time + 60000 && f.lastModified() >= time - 6 * 3600_000L
                    && (best == null || f.lastModified() > best.lastModified())) best = f;
        if (best == null) return null;
        String head = new String(PlayerReport.head(best, 64 << 10), java.nio.charset.StandardCharsets.UTF_8);
        byte[] t = PlayerReport.tail(best, 256 << 10);
        String tail = t == null ? "" : new String(t, java.nio.charset.StandardCharsets.UTF_8);
        // The player's name never leaves in a report field (the logs attached to a sent report are masked the same way).
        String player = Prefs.cleanName(Prefs.get(app).getString(Prefs.PLAYER_NAME, ""));
        if (player.length() >= 2) { head = head.replace(player, "<player>"); tail = tail.replace(player, "<player>"); }
        String renderer = "", engine = "", critical = "", error = "", place = "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Vulkan device '([^']+)'.*?driver version (0x[0-9a-fA-F]+)").matcher(head);
        if (m.find()) renderer = m.group(1).replace("(TM) ", "") + " " + m.group(2);
        m = java.util.regex.Pattern.compile("packs/runtime/([a-z0-9_-]+)/(\\d+)/").matcher(head);
        if (m.find()) engine = m.group(1) + " " + m.group(2);
        for (String line : tail.split("\n")) {
            java.util.regex.Matcher l = LOG_LINE.matcher(line);
            if (l.find()) {
                String what = l.group(2) + ": " + l.group(3).trim();
                if (l.group(1).equals("C")) critical = what;
                else if (l.group(1).equals("E") && !what.contains("pixel_shader_not_found") && !what.contains("no mount covers")) error = what;
            }
            java.util.regex.Matcher p = PLACE.matcher(line);
            if (p.find()) place = p.group(1);
        }
        try {
            if (!place.isEmpty()) failure.put("place", clean(place, 80));
            if (!error.isEmpty()) failure.put("last_error", clean(error, 160));
            if (!critical.isEmpty()) failure.put("critical", clean(critical, 160));
        } catch (JSONException ignored) {}
        // No error before it (Android ended the process, or the game fell over without a word): at least the map.
        String where = !critical.isEmpty() ? critical : !error.isEmpty() ? error : place.isEmpty() ? "" : "in " + place;
        return new String[]{clean(where, 64), clean(renderer, 40), clean(engine, 40)};
    }

    private static final java.util.regex.Pattern LOG_LINE = java.util.regex.Pattern.compile("^\\S+ \\S+ ([CE]) (\\S+)\\s+t\\w+ (.*)$");
    private static final java.util.regex.Pattern PLACE = java.util.regex.Pattern.compile("place \"([^\"]+)\"");

    private static String clean(String s, int max) {
        String c = s == null ? "" : s.replaceAll("[^\\x20-\\x7e]", " ").trim();
        return c.substring(0, Math.min(max, c.length()));
    }

    /**
     * Keeps one report on this device, waiting for the player's answer. Game hosts call this when their game
     * process dies, with what they know: where it stopped, what it was doing, which renderer, engine build.
     */
    String record(String game, String component, int exit, String pc, String event, String renderer, String engine,
                JSONObject failure) throws JSONException {
        ActivityManager am = app.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mem);
        JSONObject context = new JSONObject().put("manufacturer", clean(Build.MANUFACTURER, 64))
                .put("model", clean(Build.MODEL, 64))
                .put("abi", clean(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "", 64));
        JSONObject device = new JSONObject().put("android_release", clean(Build.VERSION.RELEASE, 16))
                .put("display_count", displays()).put("device_type", deviceType()).put("driver", Drivers.sign(app))
                .put("total_ram_mib", mem.totalMem >> 20).put("available_ram_mib", mem.availMem >> 20)
                .put("low_memory", mem.lowMemory).put("plain_start", Games.plainStart(app, game)).put("app_version_code", versionCode).put("language", T.tag)
                .put("soc", sayable(Device.info(app).soc)).put("gpu", sayable(Device.info(app).gpu));
        JSONObject body = new JSONObject().put("id", UUID.randomUUID().toString()).put("version", version)
                .put("android", Build.VERSION.SDK_INT).put("game", game).put("component", component)
                .put("exit", Math.max(-255, Math.min(255, exit))).put("pc", clean(pc, 64)).put("event", clean(event, 64))
                .put("renderer", clean(renderer, 40)).put("engine", clean(engine, 40)).put("context", context)
                .put("details", new JSONObject().put("device", device).put("failure", failure == null ? new JSONObject() : failure));
        synchronized (store) {
            String oldest = null;
            int count = 0;
            for (String key : store.getAll().keySet()) if (key.startsWith("pending.")) {
                count++;
                if (oldest == null || key.compareTo(oldest) < 0) oldest = key;
            }
            SharedPreferences.Editor e = store.edit();
            if (count >= 8) e.remove(oldest);
            e.putString("pending." + System.currentTimeMillis() + "." + body.getString("id"), body.toString()).commit();
        }
        return body.getString("id");
    }

    /** The oldest report waiting for an answer, as {key, body}; null when there is none. */
    String[] pending() {
        String first = null;
        for (String key : store.getAll().keySet())
            if (key.startsWith("pending.") && (first == null || key.compareTo(first) < 0)) first = key;
        return first == null ? null : new String[]{first, store.getString(first, "")};
    }

    /** What the player reads before deciding, and what Copy details copies: every field that would be sent. */
    static String preview(String body) {
        try {
            JSONObject d = new JSONObject(body), c = d.getJSONObject("context"), det = d.getJSONObject("details");
            StringBuilder out = new StringBuilder();
            out.append("Build ").append(d.getString("version")).append(" · Android API ").append(d.getInt("android"));
            out.append("\n").append(d.getString("game")).append(" · ").append(d.getString("component")).append(" · exit ")
                    .append(d.getInt("exit")).append(" · location ").append(d.getString("pc"));
            out.append("\nLast event: ").append(d.getString("event"));
            if (!d.getString("renderer").equals("none")) out.append(" · renderer ").append(d.getString("renderer"));
            if (!d.getString("engine").isEmpty()) out.append(" · engine ").append(d.getString("engine"));
            out.append("\nDevice ").append(c.getString("manufacturer")).append(" ").append(c.getString("model"))
                    .append(" · ").append(c.getString("abi"));
            for (String section : new String[]{"device", "failure"}) {
                JSONObject s = det.optJSONObject(section);
                if (s == null || s.length() == 0) continue;
                out.append("\n");
                java.util.Iterator<String> keys = s.keys();
                for (int i = 0; keys.hasNext(); i++) {
                    String k = keys.next();
                    out.append(i == 0 ? "" : i % 3 == 0 ? "\n" : " · ").append(k.replace('_', ' ')).append(' ').append(s.get(k));
                }
            }
            return out.toString();
        } catch (JSONException e) { return body; }
    }

    static String gameOf(String body) {
        try { return new JSONObject(body).getString("game"); } catch (JSONException e) { return "shell"; }
    }

    void skip(String key) { store.edit().remove(key).apply(); }

    /** The player chose Send: the report is queued and delivered now, or on a later start if offline. */
    void send(String key, Runnable delivered) {
        String body = store.getString(key, null);
        if (body == null) return;
        String queued = "send." + key.substring(key.lastIndexOf('.') + 1);
        store.edit().remove(key).putString(queued, body).commit();
        deliver(queued, delivered);
        // With it, the same Send: the logs, settings, sound and shader details and Android's trace of the crash, as a
        // player report of kind "crash" carrying this crash's id (owner, 2026-12-06: "all the info we could ever need
        // on crash reports too"). The crash record itself stays small and searchable.
        final String crashId = key.substring(key.lastIndexOf('.') + 1), game = gameOf(body);
        new Thread(() -> {
            try {
                String more = PlayerReport.forCrash(app, this, game, crashId).toString();
                sendPlayerReport(more, null);
                //noinspection ResultOfMethodCallIgnored
                PlayerReport.traceFile(app, crashId).delete();
            } catch (JSONException | RuntimeException e) { Journal.note("crash attachments not made", e.getClass().getSimpleName()); }
        }, "crash-attachments").start();
    }

    // ---- Player reports (PlayerReport) ----

    /**
     * A report the player asked to send (Report a problem, or the attachments of a crash report they chose to send).
     * Sent now; kept and tried again on later starts while offline or the inbox is away. At most six wait.
     */
    void sendPlayerReport(final String body, final java.util.function.Consumer<Boolean> done) {
        final String key = "preport." + System.currentTimeMillis() + "." + UUID.randomUUID().toString().substring(0, 8);
        synchronized (store) {
            java.util.List<String> keys = new ArrayList<>();
            for (String k : store.getAll().keySet()) if (k.startsWith("preport.")) keys.add(k);
            java.util.Collections.sort(keys);
            SharedPreferences.Editor e = store.edit();
            for (int i = 0; i < keys.size() - 5; i++) e.remove(keys.get(i)).remove("retry." + keys.get(i));
            e.putString(key, body).commit();
        }
        new Thread(() -> {
            boolean ok = deliverPlayer(key);
            if (done != null) done.accept(ok);
        }, "send-player-report").start();
    }

    /** The feedback form (Feedback): sent now, kept and tried again on later starts like a player report. At most three wait. */
    void sendFeedback(final String body, final java.util.function.Consumer<Boolean> done) {
        final String key = "feedback." + System.currentTimeMillis();
        synchronized (store) {
            java.util.List<String> keys = new ArrayList<>();
            for (String k : store.getAll().keySet()) if (k.startsWith("feedback.")) keys.add(k);
            java.util.Collections.sort(keys);
            SharedPreferences.Editor e = store.edit();
            for (int i = 0; i < keys.size() - 2; i++) e.remove(keys.get(i)).remove("retry." + keys.get(i));
            e.putString(key, body).commit();
        }
        new Thread(() -> {
            boolean ok = deliverPlayer(key);
            if (done != null) done.accept(ok);
        }, "send-feedback").start();
    }

    /** One waiting player report or feedback form; true when the inbox took it. Off the main thread. */
    private boolean deliverPlayer(String key) {
        String body = store.getString(key, null);
        if (body == null) return false;
        int status;
        try { status = post(key.startsWith("feedback.") ? "v1/feedback" : "v1/player-reports", body); } catch (IOException | RuntimeException e) { status = -1; }
        SharedPreferences.Editor e = store.edit();
        if (status == 201 || status == 400 || status == 413) e.remove(key).remove("retry." + key);
        else e.putLong("retry." + key, System.currentTimeMillis() + 30 * 60 * 1000L);
        e.commit();
        if (status == 400 || status == 413) Journal.note(key.startsWith("feedback.") ? "feedback refused" : "player report refused", "status " + status);
        return status == 201;
    }

    private void retryPlayerReports() {
        final long now = System.currentTimeMillis();
        final java.util.List<String> due = new ArrayList<>();
        for (String k : store.getAll().keySet()) if ((k.startsWith("preport.") || k.startsWith("feedback.")) && store.getLong("retry." + k, 0) <= now) due.add(k);
        if (due.isEmpty()) return;
        new Thread(() -> { for (String k : due) if (!deliverPlayer(k)) break; }, "retry-player-reports").start();
    }

    private void retry() {
        long now = System.currentTimeMillis();
        for (String key : store.getAll().keySet())
            if (key.startsWith("send.") && store.getLong("retry." + key, 0) <= now) { deliver(key, null); return; }
    }

    private void deliver(final String key, final Runnable delivered) {
        final String body = store.getString(key, null);
        if (body == null || sending) return;
        sending = true;
        new Thread(() -> {
            boolean ok = false, refused = false;
            try {
                int status = post("v1/crashes", body);
                ok = status == 201;
                refused = status == 400 || status == 413;   // never deliverable: do not retry for ever
            } catch (IOException | RuntimeException ignored) {
            } finally {
                SharedPreferences.Editor e = store.edit();
                if (ok || refused) e.remove(key).remove("retry." + key);
                else e.putLong("retry." + key, System.currentTimeMillis() + 60 * 60 * 1000L);
                e.commit();
                sending = false;
            }
            if (ok && delivered != null) main.post(delivered);
        }, "send-report").start();
    }

    // ---- Transport ----

    /** To the first inbox that answers as one. A report carries its own id, so one that arrives twice counts once. */
    private int post(String path, String body) throws IOException {
        IOException failed = null;
        for (String base : bases()) try {
            int status = postTo(base + path, body);
            if (status != -1) return status;
        } catch (IOException e) { failed = e; }
        if (failed != null) throw failed;
        return -1;
    }

    private int postTo(String address, String body) throws IOException {
        HttpURLConnection c = open(address);
        try {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
            int status = c.getResponseCode();
            return "1".equals(c.getHeaderField("X-Emergence-Inbox")) ? status : -1;
        } finally { c.disconnect(); }
    }

    private synchronized HttpURLConnection open(String address) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        if (tls == null) try (InputStream pem = app.getAssets().open("report-inbox.pem")) {
            java.security.KeyStore keys = java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType());
            keys.load(null, null);
            int n = 0;   // one certificate per server, in one file
            for (java.security.cert.Certificate one : java.security.cert.CertificateFactory.getInstance("X.509").generateCertificates(pem))
                keys.setCertificateEntry("inbox" + n++, one);
            javax.net.ssl.TrustManagerFactory trust = javax.net.ssl.TrustManagerFactory.getInstance(
                    javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
            trust.init(keys);
            javax.net.ssl.SSLContext ctx = javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null, trust.getTrustManagers(), null);
            tls = ctx.getSocketFactory();
        } catch (java.security.GeneralSecurityException e) { throw new IOException("Inbox certificate unavailable", e); }
        ((javax.net.ssl.HttpsURLConnection) c).setSSLSocketFactory(tls);
        c.setConnectTimeout(5000);
        c.setReadTimeout(6000);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        return c;
    }
}
