// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Performance reports: after a play session, a short summary of how the game ran, made from that session's
 * engine log on this device. It holds counts and timings only: frames per minute, slow frames and their causes,
 * the worst moments, which place in the game (a map file name) and the device's chip. No saves, no names, no
 * game files, no account. On unless the player turns it off in Settings (Privacy).
 *
 * Each finished log is summarised once (the newest number done is remembered per game); the summary waits in
 * the report store until the inbox takes it. Logs beyond the newest KEEP_LOGS are deleted once summarised, so a
 * long-played game no longer fills storage with them.
 */
final class SessionReports {
    static final int KEEP_LOGS = 20;
    private static final int MAX_MINUTES = 240, MAX_WORST = 5, MAX_SHADERS = 400;

    // 2026-12-04 11:11:39.648 I gpu        t12419 HITCH 99 ms: pipelines 0 (0 ms, 0 queued), ...
    private static final Pattern LINE = Pattern.compile("^(\\d{4})-(\\d\\d)-(\\d\\d) (\\d\\d):(\\d\\d):(\\d\\d)\\.(\\d{3}) [IWEDV] (\\S+)\\s+t\\d+ (.*)$");
    private static final Pattern HITCH = Pattern.compile("^HITCH (\\d+) ms: (.*)$");
    // "pipelines 0 (0 ms, 0 queued)", "file reads 0 (0 KiB, 0 ms)", "command thread idle 33 ms", "render passes 91"
    // Capitals too: "waiting for the GPU 12 ms" never matched while this took lower case only, so the one part that
    // says a frame was GPU-bound was missing from every report until 0.6.3.
    private static final Pattern PART = Pattern.compile("([A-Za-z][A-Za-z -]*?) (\\d+)(?: \\((\\d+)(?: KiB, (\\d+))? ms[^)]*\\))?( ms)?$");
    // EN frames 5 s: presented N, median X ms, p95 Y ms, max Z ms, over 50 ms A, over 100 ms B, cinematic C, place "..."
    // SDK 0106, keys fixed: "... cinematic C, gpu busy P%, clock M MHz, place "<text>"" (busy and clock -1 when unreadable)
    private static final Pattern FRAMES = Pattern.compile("^EN frames 5 s: presented (\\d+), median (\\d+(?:\\.\\d+)?) ms, p95 (\\d+(?:\\.\\d+)?) ms, max (\\d+(?:\\.\\d+)?) ms, over 50 ms (\\d+), over 100 ms (\\d+), cinematic (\\d+)(?:, gpu busy (-?\\d+)%, clock (-?\\d+) MHz)?(?:, place \"([^\"]{0,64})\")?");
    private static final Pattern WAIT = Pattern.compile("^EN pipeline wait 5 s:.*?(\\d+) draws? left out");
    private static final Pattern STARTUP = Pattern.compile("^EN start-up: first scene frames presented (\\d+) ms");
    // SDK 0191-0193 (2026-12-11): the device once a minute, the GPU's own time per frame, where a draw's time goes.
    // EN device 60 s: cpu [0-2 1054/2016 MHz cap 0, 3-6 1651/2803 MHz cap 2803, 7 ...]; busiest "GPU Commands (0" 10%, ...;
    //   process 78%; thermal 0, headroom -, battery 31.0 C; output 1280x720, scale 1x1      ("-" = the system does not say)
    private static final Pattern DEVICE = Pattern.compile("^EN device 60 s: cpu \\[(.*?)\\]; busiest (.*?); process (-|\\d+)%?; thermal (-|\\d+), headroom (-|[\\d.]+), battery (-|[\\d.]+)(?: C)?; output (\\d+)x(\\d+), scale (\\d+)x(\\d+)");
    private static final Pattern CLUSTER = Pattern.compile("(\\S+) (\\d+)/(\\d+) MHz cap (-|\\d+)");
    private static final Pattern THREAD = Pattern.compile("\"([^\"]*)\" (\\d+)%");
    // EN gpu time 5 s: frames N (I incomplete), busy median a ms, p95 b ms, max c ms; span median ...
    private static final Pattern GPU_TIME = Pattern.compile("^EN gpu time 5 s: frames (\\d+) \\((\\d+) incomplete\\), busy median ([\\d.]+) ms, p95 ([\\d.]+) ms");
    // EN draw stages 5 s: sampled N draws (1 in 32), us per draw: setup a prim b ... | total t
    private static final Pattern STAGES = Pattern.compile("^EN draw stages 5 s: sampled (\\d+) draws.*\\| total ([\\d.]+)");
    // EN hitch draws <frame> ms: sampled S of D draws, estimated ms: setup x, prim x, ...   (follows its HITCH line)
    private static final Pattern HITCH_DRAWS = Pattern.compile("^EN hitch draws (\\d+) ms: sampled (\\d+) of (\\d+) draws(?:, estimated ms: (.*))?$");
    private static final Pattern STAGE = Pattern.compile("([a-z]+) ([\\d.]+)");
    private static final Pattern MISS = Pattern.compile("pixel_shader_not_found \\(vs=([0-9A-F]{16}), ps=([0-9A-F]{16}), topo=(\\d+)");
    private static final Pattern MAP = Pattern.compile("(?:CookedXenon|Maps)[\\\\/]([A-Za-z0-9_]{1,48})\\.(?:xxx|map)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLACE = Pattern.compile("^[A-Za-z0-9 ()._+-]{0,64}$");   // what the inbox takes

    private SessionReports() {}

    /** One minute of a session. */
    private static final class Minute {
        int hitches, over100, draws, passes, submitMs, fileKib, texturesCreated, pipelines, leftOut, presented, cinematic;
        int frames5;   // EN frames intervals seen in this minute
        double medianSum, p95Max;
        int gpuBusySum, gpuSamples, clockMax;
        boolean cinematicOn;   // a "cinematic on" line fell in this minute (game director hooks)
        int suspendAtS = -1;   // seconds into the session of the first suspend (shade, Home, sleep) in this minute
        int suspendedMs;       // how long the game was away for suspends that began in this minute
        String place = "";
        /** Time in each timed part of this minute's slow frames (the HITCH line's parts), in ms. */
        final java.util.TreeMap<String, Integer> partMs = new java.util.TreeMap<>();
        /** The device in this minute (SDK 0191): CPU clocks and caps, thread loads, heat. Whole numbers and tenths. */
        final java.util.LinkedHashMap<String, Number> device = new java.util.LinkedHashMap<>();
        double gpuMsSum, gpuP95, drawUsSum;
        int gpuMsN, drawUsN;
    }

    /** The game whose process is running now (it is writing the newest log), or null. */
    static String running(Context c) {
        android.app.ActivityManager am = c.getSystemService(android.app.ActivityManager.class);
        if (am == null || am.getRunningAppProcesses() == null) return null;
        for (android.app.ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses())
            if (p.processName != null && p.processName.endsWith(":game"))
                return Games.byId(Prefs.get(c).getString(Prefs.LAST_GAME, "gow3")).id;
        return null;
    }

    /** Summarises every finished log not yet done, for every game, and trims old logs. Runs off the main thread. */
    static void scan(Context c, SharedPreferences store, boolean send, String running) {
        File base = Games.base(c);
        if (base == null) return;
        for (Games.Game g : Games.ALL) {
            File logs = new File(new File(base, g.id), "logs");
            File[] all = logs.listFiles((d, n) -> n.startsWith(g.id + "_") && n.endsWith(".log"));
            if (all == null || all.length == 0) continue;
            Arrays.sort(all, (a, b) -> Integer.compare(number(a, g.id), number(b, g.id)));
            int done = store.getInt("sessionDone." + g.id, -1);
            int newest = number(all[all.length - 1], g.id);
            if (done < 0) {   // first look on this install: past logs are not reported, only what follows
                store.edit().putInt("sessionDone." + g.id, g.id.equals(running) ? newest - 1 : newest).apply();
                done = newest;
            }
            for (File f : all) {
                int n = number(f, g.id);
                if (n <= done) continue;
                if (g.id.equals(running) && n == newest) break;   // still being written
                if (send) try {
                    JSONObject body = summarise(c, g.id, f);
                    if (body != null) { body.put("shaders", newShaders(base, g.id, store)); queue(store, body); }
                } catch (IOException | JSONException | RuntimeException ignored) {}
                store.edit().putInt("sessionDone." + g.id, n).apply();
            }
            // Keep the newest logs only, and never the one a running game is writing.
            for (int i = 0; i < all.length - KEEP_LOGS; i++) {
                int n = number(all[i], g.id);
                if (n <= store.getInt("sessionDone." + g.id, -1) && !(g.id.equals(running) && n == newest)) all[i].delete();
            }
        }
    }

    private static final int MAX_PIPELINES = 1500, MAX_SHADER_HASHES = 2000, PIPELINE_BYTES = 68;

    /**
     * What the engine recorded since the last report in this game's shareable shader store
     * (cache/shaders/shareable/): the new shader-combination records (hashes and state only: 68 bytes each, sent
     * deflated) and the hashes of new shaders. The shaders' own code (the game's) is never read out or sent. Both
     * files only grow; a shrink means the store was cleared, and counting starts again from its header.
     */
    static JSONObject newShaders(File base, String game, SharedPreferences store) throws IOException, JSONException {
        File dir = new File(new File(base, game), "cache/shaders/shareable");
        File[] xpso = dir.listFiles((d, n) -> n.endsWith(".fbo.vk.xpso"));
        File[] xsh = dir.listFiles((d, n) -> n.endsWith(".xsh"));
        JSONObject out = new JSONObject().put("pipelines", "").put("pipeline_count", 0).put("shader_hashes", new JSONArray());
        SharedPreferences.Editor e = store.edit();
        if (xpso != null && xpso.length == 1) {
            File f = xpso[0];
            long from = store.getLong("xpsoAt." + game, -1), size = f.length();
            if (from < 12 || from > size) from = from < 0 ? size : 12;   // first look: only what comes after
            int n = (int) Math.min(MAX_PIPELINES, (size - from) / PIPELINE_BYTES);
            if (n > 0) {
                byte[] raw = new byte[n * PIPELINE_BYTES];
                try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) { r.seek(from); r.readFully(raw); }
                java.io.ByteArrayOutputStream z = new java.io.ByteArrayOutputStream();
                try (java.util.zip.DeflaterOutputStream d = new java.util.zip.DeflaterOutputStream(z,
                        new java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION))) { d.write(raw); }
                out.put("pipelines", android.util.Base64.encodeToString(z.toByteArray(), android.util.Base64.NO_WRAP)).put("pipeline_count", n);
                from += (long) n * PIPELINE_BYTES;
            }
            e.putLong("xpsoAt." + game, from);
        }
        if (xsh != null && xsh.length == 1) {
            File f = xsh[0];
            long from = store.getLong("xshAt." + game, -1), size = f.length();
            if (from < 8 || from > size) from = from < 0 ? size : 8;
            JSONArray hashes = out.getJSONArray("shader_hashes");
            try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
                byte[] head = new byte[12];
                while (hashes.length() < MAX_SHADER_HASHES && from + 12 <= size) {
                    r.seek(from);
                    r.readFully(head);
                    java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(head).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                    long hash = b.getLong();
                    long words = b.getInt() & 0x7FFFFFFFL;
                    long next = from + 12 + words * 4;
                    if (words == 0 || next > size) break;   // half-written entry: next time
                    hashes.put(String.format(Locale.ROOT, "%016X", hash));
                    from = next;
                }
            }
            e.putLong("xshAt." + game, from);
        }
        e.apply();
        return out;
    }

    private static int number(File f, String game) {
        String s = f.getName().substring(game.length() + 1, f.getName().length() - 4);
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return -1; }
    }

    private static void queue(SharedPreferences store, JSONObject body) throws JSONException {
        synchronized (store) {
            List<String> keys = new ArrayList<>();
            for (String k : store.getAll().keySet()) if (k.startsWith("session.")) keys.add(k);
            java.util.Collections.sort(keys);
            SharedPreferences.Editor e = store.edit();
            for (int i = 0; i < keys.size() - 29; i++) e.remove(keys.get(i));   // at most 30 waiting
            e.putString("session." + System.currentTimeMillis() + "." + body.getString("id"), body.toString()).commit();
        }
    }

    /** The summary of one session log, or null when the session was too short to say anything (under a minute). */
    static JSONObject summarise(Context c, String game, File log) throws IOException, JSONException {
        List<Minute> minutes = new ArrayList<>();
        long first = -1, last = -1;
        int startupMs = -1, deviceLost = 0, hitches = 0, cinematicSwitches = 0, suspends = 0;
        int outW = 0, outH = 0, scaleX = 0, scaleY = 0;
        java.util.TreeMap<String, Number> lastParts = null;   // the last slow frame's parts, for the draw stages that follow it
        String place = "";
        long suspendedSince = -1;   // time of a suspend not yet followed by "Presentation resumed"
        Minute suspendedIn = null;
        // Worst moments: {offset s, frame ms, draws, passes, cause, place, every timed part in ms}
        List<Object[]> worst = new ArrayList<>();
        java.util.LinkedHashSet<String> missing = new java.util.LinkedHashSet<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(log), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                Matcher m = LINE.matcher(line);
                if (!m.matches()) continue;
                long t = time(m);
                if (first < 0) first = t;
                last = t;
                int minute = (int) ((t - first) / 60000);
                if (minute >= MAX_MINUTES) continue;
                while (minutes.size() <= minute) minutes.add(new Minute());
                Minute mm = minutes.get(minute);
                String msg = m.group(9);
                Matcher x;
                if ((x = MAP.matcher(msg)).find() && !msg.contains("failed")) place = x.group(1);
                if ((x = HITCH.matcher(msg)).matches()) {
                    int ms = Integer.parseInt(x.group(1));
                    hitches++;
                    mm.hitches++;
                    if (ms >= 100) mm.over100++;
                    int draws = 0, passes = 0;
                    String cause = "";
                    int causeMs = -1;
                    // Every timed part, not only the largest: "draws" is the whole of the command thread's draw
                    // handling, so it won whenever nothing else stood out and the report could not say why a
                    // frame was slow (2026-12-10). With all of them, a slow frame reads as GPU wait, idle or work.
                    java.util.TreeMap<String, Number> parts = new java.util.TreeMap<>();
                    // Split at the commas between parts, not the ones inside a part's brackets: "pipelines 3 (12 ms,
                    // 1 queued)" and "file reads 4 (300 KiB, 7 ms)" were cut in two and never read (until 0.6.3).
                    for (String part : x.group(2).split(", (?![^(]*\\))")) {
                        Matcher p = PART.matcher(part.trim());
                        if (!p.matches()) continue;
                        String name = p.group(1).trim();
                        int count = Integer.parseInt(p.group(2));
                        int pms = p.group(5) != null ? count   // "presenting 0 ms": the number is the time
                                : p.group(4) != null ? Integer.parseInt(p.group(4)) : p.group(3) != null ? Integer.parseInt(p.group(3)) : -1;
                        switch (name) {
                            case "draws": draws = count; mm.draws = Math.max(mm.draws, count); break;
                            case "render passes": passes = count; mm.passes = Math.max(mm.passes, count); break;
                            case "submissions": if (pms >= 0) mm.submitMs = Math.max(mm.submitMs, pms); break;
                            case "file reads": if (p.group(3) != null) mm.fileKib += Integer.parseInt(p.group(3)); break;
                            case "textures created": mm.texturesCreated += count; break;
                            case "pipelines": mm.pipelines += count; break;
                            default: break;
                        }
                        // The cause is the named part that took the most time (idle and GPU wait count as causes too).
                        if (pms > causeMs && !name.equals("frames skipped") && !name.equals("transfers")) { causeMs = pms; cause = name; }
                        if (pms >= 0 && parts.size() < 24) {
                            String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", "_");
                            if (key.length() <= 28) {
                                parts.put(key, Math.min(pms, 10_000_000));
                                if (pms > 0) mm.partMs.merge(key, pms, (a, b) -> Math.min(10_000_000, a + b));
                            }
                        }
                    }
                    // "draws" is timed round the whole of a draw, so it holds the pipelines, textures and uploads made
                    // inside draws as well (Gears 3 session, SDK 0192): it is a container, not their sibling. What is
                    // left of it after those is the drawing itself ("draws_own"), and the cause is chosen among that
                    // and the others, so "draws" no longer wins just for being the sum.
                    Number all = parts.get("draws");
                    if (all != null) {
                        int own = all.intValue();
                        for (String held : new String[]{"pipelines", "textures", "memory_uploads", "textures_created"}) {
                            Number v = parts.get(held);
                            if (v != null) own -= v.intValue();
                        }
                        own = Math.max(0, own);
                        String best = "draws";
                        int bestMs = own;
                        for (java.util.Map.Entry<String, Number> e : parts.entrySet())
                            if (!e.getKey().equals("draws") && e.getValue().intValue() > bestMs) { bestMs = e.getValue().intValue(); best = e.getKey(); }
                        cause = best;
                        parts.put("draws_own", own);
                    }
                    lastParts = parts;
                    worst.add(new Object[]{(int) ((t - first) / 1000), ms, draws, passes, cause, place, parts});
                    worst.sort((a, b) -> Integer.compare((int) b[1], (int) a[1]));
                    if (worst.size() > MAX_WORST) worst.remove(worst.size() - 1);
                } else if ((x = FRAMES.matcher(msg)).find()) {
                    mm.frames5++;
                    mm.presented += Integer.parseInt(x.group(1));
                    mm.medianSum += Double.parseDouble(x.group(2));
                    mm.p95Max = Math.max(mm.p95Max, Double.parseDouble(x.group(3)));
                    mm.cinematic += Integer.parseInt(x.group(7));
                    // "<game's own text> / <last map package>" (SDK 0106), put into the signs the inbox takes:
                    // "GearGame_P chapter=2 / SP_Ravens2_02_Audio" is sent as "GearGame_P chapter-2 + SP_Ravens2_02_Audio".
                    if (x.group(10) != null && !x.group(10).isEmpty())
                        place = x.group(10).replace('/', '+').replace('=', '-').replaceAll("[^A-Za-z0-9 ()._+-]", "_");
                    if (x.group(8) != null && Integer.parseInt(x.group(8)) >= 0) {
                        mm.gpuBusySum += Integer.parseInt(x.group(8)); mm.gpuSamples++;
                        mm.clockMax = Math.max(mm.clockMax, Integer.parseInt(x.group(9)));
                    }
                } else if ((x = HITCH_DRAWS.matcher(msg)).find()) {
                    // Where the draws of the slow frame just read spent their time, by stage (estimated from 1 draw in 32).
                    if (lastParts != null && x.group(4) != null) {
                        Matcher st = STAGE.matcher(x.group(4));
                        while (st.find() && lastParts.size() < 40) {
                            double v = Double.parseDouble(st.group(2));
                            if (v >= 0.05) lastParts.put("draw_" + st.group(1), Math.round(Math.min(v, 1e6) * 10) / 10.0);
                        }
                    }
                    lastParts = null;
                } else if ((x = GPU_TIME.matcher(msg)).find()) {
                    if (Integer.parseInt(x.group(1)) > 0) {
                        mm.gpuMsSum += Double.parseDouble(x.group(3)); mm.gpuMsN++;
                        mm.gpuP95 = Math.max(mm.gpuP95, Double.parseDouble(x.group(4)));
                    }
                } else if ((x = STAGES.matcher(msg)).find()) {
                    if (Integer.parseInt(x.group(1)) > 0) { mm.drawUsSum += Double.parseDouble(x.group(2)); mm.drawUsN++; }
                } else if ((x = DEVICE.matcher(msg)).find()) {
                    // Each core cluster, slowest first: how fast it ran of what it can (cpuN_pct), and the system's cap on
                    // it where that is below its top speed (cpuN_cap_pct under 100 = throttled; 0 or "-" = not readable).
                    Matcher cl = CLUSTER.matcher(x.group(1));
                    for (int i = 0; cl.find() && i < 4; i++) {
                        int avg = Integer.parseInt(cl.group(2)), max = Integer.parseInt(cl.group(3));
                        if (max <= 0) continue;
                        mm.device.put("cpu" + i + "_pct", Math.min(100, avg * 100 / max));
                        if (!cl.group(4).equals("-") && Integer.parseInt(cl.group(4)) > 0)
                            mm.device.put("cpu" + i + "_cap_pct", Math.min(100, (int) (Integer.parseInt(cl.group(4)) * 100L / max)));
                    }
                    // The engine's threads by what they are (their names are cut at 15 characters): 100 = one full core.
                    Matcher th = THREAD.matcher(x.group(2));
                    int top = 0;
                    while (th.find()) {
                        int pct = Math.min(1600, Integer.parseInt(th.group(2)));
                        top = Math.max(top, pct);
                        if (th.group(1).startsWith("GPU Commands")) mm.device.put("gpu_thread_pct", pct);
                        else if (th.group(1).startsWith("Main XThread")) mm.device.put("main_thread_pct", pct);
                    }
                    if (top > 0) mm.device.put("top_thread_pct", top);
                    if (!x.group(3).equals("-")) mm.device.put("process_pct", Math.min(3200, Integer.parseInt(x.group(3))));
                    if (!x.group(4).equals("-")) mm.device.put("thermal", Math.min(9, Integer.parseInt(x.group(4))));
                    if (!x.group(5).equals("-")) mm.device.put("headroom_pct", (int) Math.min(1000, Math.round(Double.parseDouble(x.group(5)) * 100)));
                    if (!x.group(6).equals("-")) mm.device.put("battery_c", Math.round(Math.min(200, Double.parseDouble(x.group(6))) * 10) / 10.0);
                    outW = Integer.parseInt(x.group(7)); outH = Integer.parseInt(x.group(8));
                    scaleX = Integer.parseInt(x.group(9)); scaleY = Integer.parseInt(x.group(10));
                } else if ((x = WAIT.matcher(msg)).find()) {
                    mm.leftOut += Integer.parseInt(x.group(1));
                } else if ((x = STARTUP.matcher(msg)).find()) {
                    startupMs = Integer.parseInt(x.group(1));
                } else if (msg.contains("cinematic on")) {
                    cinematicSwitches++;
                    mm.cinematicOn = true;
                } else if (msg.contains("Presentation suspended") || msg.contains("Game hidden")) {
                    suspends++;
                    if (mm.suspendAtS < 0) mm.suspendAtS = (int) ((t - first) / 1000);
                    if (suspendedSince < 0) { suspendedSince = t; suspendedIn = mm; }
                } else if (msg.contains("Presentation resumed")) {
                    if (suspendedSince >= 0) {
                        suspendedIn.suspendedMs += (int) Math.min(t - suspendedSince, 10_000_000L);
                        suspendedSince = -1;
                    }
                } else if (msg.contains("Graphics device lost") || msg.contains("VK_ERROR_DEVICE_LOST")) {
                    deviceLost++;
                } else if (missing.size() < MAX_SHADERS && (x = MISS.matcher(msg)).find()) {
                    missing.add(x.group(1) + ":" + x.group(2) + ":" + x.group(3));
                }
                if (PLACE.matcher(place).matches()) mm.place = place;
            }
        }
        if (first < 0 || last - first < 60000) return null;
        // The player's choices for this game, read once (see the rows below). Each is guarded: a report must never
        // fail over a setting it could not read.
        boolean botsOn = false, touchOn = false;
        int frameRate = 30, dlcCount = 0;
        try {
            botsOn = org.emergencenative.host.GameHostActivity.HORDE_BOTS.containsKey(game)
                    && Prefs.get(c).getBoolean(Prefs.HORDE_BOTS + game, false);
            frameRate = FrameRates.chosen(c, game);
            touchOn = org.emergencenative.host.TouchConfig.load(c).available(c);
            Games.Game g = Games.byId(game);
            if (g != null && game.equals(g.id)) dlcCount = Addons.installedCount(c, g);
        } catch (RuntimeException ignored) { }
        JSONArray rows = new JSONArray();
        for (Minute mm : minutes) {
            JSONObject r = new JSONObject().put("slow", mm.hitches).put("very_slow", mm.over100);
            if (mm.frames5 > 0) {
                r.put("fps", Math.round(mm.presented / (mm.frames5 * 5.0) * 10) / 10.0)
                        .put("median_ms", Math.round(mm.medianSum / mm.frames5 * 10) / 10.0)
                        .put("p95_ms", Math.round(mm.p95Max * 10) / 10.0).put("cinematic", mm.cinematic);
            }
            if (mm.gpuSamples > 0) r.put("gpu_busy", mm.gpuBusySum / mm.gpuSamples).put("gpu_mhz", mm.clockMax);
            if (mm.hitches > 0) r.put("draws", mm.draws).put("passes", mm.passes).put("submit_ms", mm.submitMs);
            if (mm.fileKib > 0) r.put("file_kib", mm.fileKib);
            if (mm.texturesCreated > 0) r.put("textures_created", mm.texturesCreated);
            if (mm.pipelines > 0) r.put("pipelines", mm.pipelines);
            if (mm.leftOut > 0) r.put("left_out", mm.leftOut);
            if (mm.cinematicOn) r.put("cutscene_start", 1);
            if (!mm.place.isEmpty()) r.put("place", mm.place);
            if (mm.suspendAtS >= 0) r.put("suspend_at_s", mm.suspendAtS).put("suspended_ms", mm.suspendedMs);
            // The inbox takes at most 16 facts a minute: drop the least telling ones if a busy minute has more.
            // The device and the GPU in this minute (SDK 0191-0193): whether it was the GPU or the CPU side that set
            // the pace (gpu_ms beside median_ms), and whether the device was hot or held back.
            if (mm.gpuMsN > 0) r.put("gpu_ms", Math.round(mm.gpuMsSum / mm.gpuMsN * 10) / 10.0).put("gpu_p95_ms", Math.round(mm.gpuP95 * 10) / 10.0);
            if (mm.drawUsN > 0) r.put("draw_us", Math.round(mm.drawUsSum / mm.drawUsN * 10) / 10.0);
            for (java.util.Map.Entry<String, Number> e : mm.device.entrySet()) r.put(e.getKey(), e.getValue());
            // How the game was being played (owner, 2026-12-23: reports should say whether Horde bots were on and
            // tell of the added maps): the player's choices for this game as small numbers beside each minute, since
            // the inbox takes any short-named number there and a fixed list of facts for the session itself. The map
            // is the minute's "place" already, a DLC map's among them; "dlc" is how many add-ons are installed.
            if (botsOn) r.put("bots", 1);
            if (frameRate != 30) r.put("fps_cap", frameRate);
            if (touchOn) r.put("touch", 1);
            if (dlcCount > 0) r.put("dlc", dlcCount);
            // Where the minute's slow frames spent their time, largest first, as far as the inbox's 48 facts a minute allow.
            List<java.util.Map.Entry<String, Integer>> sums = new ArrayList<>(mm.partMs.entrySet());
            sums.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            for (java.util.Map.Entry<String, Integer> e : sums) if (r.length() < 46) r.put("ms_" + e.getKey(), e.getValue());
            for (String drop : new String[]{"cutscene_start", "left_out", "gpu_mhz", "pipelines", "textures_created", "file_kib"})
                if (r.length() > 48) r.remove(drop);
            rows.put(r);
        }
        JSONArray worstRows = new JSONArray();
        for (Object[] w : worst)
            worstRows.put(new JSONObject().put("at_s", w[0]).put("ms", w[1]).put("draws", w[2]).put("passes", w[3])
                    .put("cause", String.valueOf(w[4]).toLowerCase(Locale.ROOT).replaceAll("[^a-z]+", "_"))
                    .put("place", PLACE.matcher(String.valueOf(w[5])).matches() ? w[5] : "")
                    .put("parts", new JSONObject((java.util.Map<?, ?>) w[6])));
        Device.Info dev = Device.info(c);
        android.app.ActivityManager am = c.getSystemService(android.app.ActivityManager.class);
        android.app.ActivityManager.MemoryInfo mem = new android.app.ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mem);
        File args = new File(new File(Games.base(c), game), "en_args.txt");
        JSONObject session = new JSONObject()
                .put("minutes_played", (int) ((last - first) / 60000))
                .put("startup_ms", startupMs).put("slow_frames", hitches).put("device_lost", deviceLost)
                .put("set", Packs.installed(c, "game", game)).put("runtime", Packs.installed(c, "runtime", "rexglue"))
                // The driver rides in this text so the inbox (which takes a fixed set of facts) needs no change.
                .put("graphics", Prefs.get(c).getString(Prefs.GRAPHICS, "auto") + " driver " + Drivers.sign(c))
                .put("test_options", args.isFile() && args.length() > 0)
                .put("soc", Reports.sayable(dev.soc)).put("gpu", Reports.sayable(dev.gpu))
                .put("ram_mib", (int) (mem.totalMem >> 20)).put("android", android.os.Build.VERSION.SDK_INT);
        session.put("cinematic_switches", cinematicSwitches).put("suspends", suspends);
        // The size the game's picture is drawn at and its resolution scale (SDK 0191), when the runtime says.
        if (outW > 0) session.put("output_w", outW).put("output_h", outH).put("scale_x", scaleX).put("scale_y", scaleY);
        JSONArray absent = new JSONArray();
        for (String s : missing) absent.put(s);
        return new JSONObject().put("id", UUID.randomUUID().toString()).put("version", Reports.appVersion(c))
                .put("game", game).put("session", session).put("minutes", rows).put("worst", worstRows)
                .put("missing", absent).put("shaders", new JSONObject().put("pipelines", "").put("pipeline_count", 0)
                        .put("shader_hashes", new JSONArray()));
    }

    private static long time(Matcher m) {
        java.util.Calendar cal = java.util.Calendar.getInstance(Locale.ROOT);
        cal.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(3)),
                Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
        cal.set(java.util.Calendar.MILLISECOND, Integer.parseInt(m.group(7)));
        return cal.getTimeInMillis();
    }
}
