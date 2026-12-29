// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.StatFs;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

/**
 * Report a problem (owner, 2026-12-06): the player says what went wrong in their own words, and everything we would
 * need to find it goes with the note, so nobody has to ask a follow-up question. Opened from Settings > Help, a game's
 * Details, and the panel over a running game.
 *
 * What goes: the note and what kind of problem it is; the device (maker, model, chip, GPU, memory, displays, Android);
 * this app's settings (no names, keys or folders); which pack versions are installed; sound (output device, sample
 * rate, buffer, volumes); power (battery, temperature, thermal state); storage; each game's shader store counts; the
 * performance summary of the game's last session; and, compressed, the game's last two logs, the launcher's log and
 * this app's own Android log. The player name is replaced in every log. No saves, no game files, no account.
 *
 * The same attachments go with a crash report the player chose to send (kind "crash", with the crash's id and
 * Android's own trace of the crash), see {@link #forCrash}.
 *
 * Sent to the project's inbox (route v1/player-reports, kept 90 days); queued and retried when offline.
 */
final class PlayerReport {
    private PlayerReport() {}

    static final String[] KINDS = {"graphics", "sound", "performance", "crash", "controls", "other"};
    private static final String[] KIND_LABELS = {T.t("Graphics"), T.t("Sound"), T.t("Slow or stutters"), T.t("Crash or freeze"), T.t("Controls"), T.t("Something else")};
    static final int NOTE_MAX = 2000;
    /** Raw bytes read from the end of each log before compression; compressed they are about a tenth. */
    private static final int LOG_TAIL = 1_500_000, LOGCAT_LINES = 4000, TRACE_MAX = 512 << 10;

    // ------------------------------------------------------------------ The form

    static void open(final MainActivity a, final String gameId) {
        final Games.Game g = gameId == null || gameId.equals("shell") ? null : Games.byId(gameId);
        final String[] kind = {"other"};
        LinearLayout p = Screens.panel(a, g == null ? "Emergence Native" : g.title.replace(":", ""), T.t("Report a problem"),
                T.t("What went wrong? A sentence or two is plenty: what you were doing and what you saw or heard."));

        // The kinds, the note and what is sent scroll between the heading and the buttons, so Send stays on a short
        // phone screen (a player's could not reach it, 2026-12-07) and above the keyboard.
        // How much the rest of the panel takes is measured, not guessed: a guess of 250 dp left the list about a line
        // short on the Thor's lower screen, and the note of what is sent was cut mid-sentence above the buttons
        // (2026-12-24). The heading above has been measured by the time this is asked; the buttons below have been
        // from the second pass on (before that, their usual height).
        android.widget.ScrollView scroll = new android.widget.ScrollView(a.ui) {
            @Override protected void onMeasure(int w, int h) {
                android.graphics.Rect seen = new android.graphics.Rect();
                getWindowVisibleDisplayFrame(seen);
                int cap = Math.max(Ui.dp(110), seen.height() - Screens.around(p, this, Ui.dp(250)));
                if (View.MeasureSpec.getMode(h) != View.MeasureSpec.UNSPECIFIED) cap = Math.min(cap, View.MeasureSpec.getSize(h));
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(24));
        final LinearLayout form = Kit.column(a.ui);
        form.setClipChildren(false);
        // Anything under about 520 dp tall (a phone on its side, the Thor's lower screen) gets the lower chips and the
        // tighter gaps, so the whole form, the note of what is sent included, is in view without scrolling.
        final boolean shortScreen = a.getResources().getConfiguration().screenHeightDp < 420
                || a.ui.getResources().getDisplayMetrics().heightPixels < Ui.dp(520);

        // What kind: one press, shown lit. Two rows of three, so it fits the short lower screen.
        final View[] chips = new View[KINDS.length];
        LinearLayout grid = Kit.column(a.ui);
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(a.ui);
            row.setClipChildren(false);
            row.setBaselineAligned(false);   // shrunk labels must not push their chip down
            for (int k = 0; k < 3; k++) {
                final int i = r * 3 + k;
                View chip = Kit.button(a.ui, KIND_LABELS[i], Plate.SECONDARY, v -> {
                    kind[0] = KINDS[i];
                    for (int j = 0; j < chips.length; j++) chips[j].setBackground(new Plate(j == i ? Plate.PRIMARY : Plate.SECONDARY));
                });
                if (chip instanceof TextView) {
                    // Long kinds ("Slow or stutter", other languages) take a second line before they shrink, so the
                    // six read at one size (on one line each they shrank one by one to three different sizes).
                    TextView t = (TextView) chip;
                    t.setMaxLines(2); t.setHorizontallyScrolling(false); t.setEllipsize(null);
                    t.setLineSpacing(0, 0.92f);
                    t.setPadding(Ui.dp(6), 0, Ui.dp(6), 0);
                    t.setTextSize(13.5f);
                    t.setAutoSizeTextTypeUniformWithConfiguration(8, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                }
                chips[i] = chip;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(shortScreen ? 40 : 46), 1);
                if (k > 0) lp.leftMargin = Ui.dp(8);
                row.addView(chip, lp);
            }
            Kit.add(grid, row, -1, -2, r == 0 ? 0 : 8);
        }
        Kit.add(form, grid, -1, -2, 0);

        final EditText box = new EditText(a.ui);
        box.setHint(T.t("For example: the textures on the bridge in Act 2 flicker when I turn the camera."));
        box.setHintTextColor(Ui.MUTED); box.setTextColor(Ui.TEXT); box.setTextSize(15.5f);
        box.setBackground(new Plate(Plate.FRAME).cut(6));
        box.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
        box.setMinLines(2); box.setMaxLines(4);
        box.setGravity(Gravity.TOP | Gravity.START);
        box.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(NOTE_MAX)});
        Kit.add(form, box, -1, -2, shortScreen ? 10 : 12);

        TextView what = Ui.text(a.ui, T.t("Sent with your note: this device's details, Emergence Native's settings, sound and graphics details, and the game's recent logs. No saves, no game files, no account; your player name is taken out of the logs."), 12.5f, Ui.MUTED);
        Kit.add(form, what, -1, -2, shortScreen ? 8 : 10);
        scroll.addView(form, new android.widget.FrameLayout.LayoutParams(-1, -2));
        Kit.add(p, Screens.clipped(a, scroll), -1, -2, 14);

        LinearLayout row = new LinearLayout(a.ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.END);
        View cancel = Kit.button(a.ui, T.t("Cancel"), Plate.SECONDARY, v -> { a.keyboard(box, false); a.closeDialog(); });
        View send = Kit.button(a.ui, T.t("Send report"), Plate.PRIMARY, v -> {
            final String note = box.getText().toString().trim();
            a.keyboard(box, false);
            a.closeDialog();
            Toast.makeText(a, T.t("Gathering the details..."), Toast.LENGTH_SHORT).show();
            final Context app = a.getApplicationContext();
            new Thread(() -> {
                String body;
                try { body = build(app, a.reports, g == null ? "shell" : g.id, kind[0], note, null, null).toString(); }
                catch (Exception e) { body = null; Journal.note("report not made", e.getClass().getSimpleName()); }
                final String made = body;
                if (made == null) { a.runOnUiThread(() -> Toast.makeText(a, T.t("The report could not be made."), Toast.LENGTH_LONG).show()); return; }
                a.reports.sendPlayerReport(made, ok -> a.runOnUiThread(() -> {
                    if (a.isFinishing()) return;
                    if (ok) { UiFeedback.done(a); Toast.makeText(a, T.t("Report sent. Thank you, it helps."), Toast.LENGTH_LONG).show(); }
                    else Toast.makeText(a, T.t("Saved. It sends by itself when you're online."), Toast.LENGTH_LONG).show();
                }));
            }, "player-report").start();
        });
        row.addView(cancel);
        row.addView(send);
        Ui.margins(send, 10, 0, 0, 0);
        Kit.add(p, row, -1, -2, 14);
        UiFeedback.dialog(a);
        a.dialog(p, chips[0]);
    }

    // ------------------------------------------------------------------ What it carries

    /**
     * The whole report. {@code crashId} and {@code trace} only for the attachments of a crash report.
     * Runs off the main thread: it reads logs and runs logcat.
     */
    static JSONObject build(Context c, Reports reports, String game, String kind, String note, String crashId, byte[] trace)
            throws JSONException {
        String player = Prefs.cleanName(Prefs.get(c).getString(Prefs.PLAYER_NAME, ""));
        JSONObject facts = new JSONObject()
                .put("device", device(c, reports)).put("display", display(c)).put("app", settings(c))
                .put("packs", packs(c)).put("audio", audio(c)).put("power", power(c)).put("storage", storage(c))
                .put("shaders", shaders(c));
        JSONObject files = new JSONObject();
        File base = Games.base(c);
        Games.Game g = game.equals("shell") ? null : Games.byId(game);
        JSONObject session = null;
        if (g != null && base != null) {
            File[] logs = new File(new File(base, g.id), "logs").listFiles((d, n) -> n.startsWith(g.id + "_") && n.endsWith(".log"));
            if (logs != null && logs.length > 0) {
                Arrays.sort(logs, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
                attach(files, "game_log", tail(logs[0], LOG_TAIL), player);
                files.put("game_log_name", logs[0].getName());
                if (logs.length > 1) attach(files, "previous_log", tail(logs[1], LOG_TAIL / 2), player);
                // The last session's numbers, as the performance report would send them: the newest log that is
                // not still being written by a running game.
                String running = SessionReports.running(c);
                for (File f : logs) {
                    if (g.id.equals(running) && f == logs[0]) continue;
                    try { session = SessionReports.summarise(c, g.id, f); } catch (Exception ignored) {}
                    break;
                }
            }
        }
        File launcher = c.getExternalFilesDir("logs");
        if (launcher != null) attach(files, "launcher_log", tail(new File(launcher, "launcher.log"), 256 << 10), player);
        attach(files, "logcat", logcat(), player);
        if (trace != null && trace.length > 0) attach(files, "trace", trace, player, true);

        JSONObject body = new JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("version", Reports.appVersion(c))
                .put("game", game)
                .put("kind", kind)
                .put("crash_id", crashId == null ? JSONObject.NULL : crashId)
                .put("note", note == null ? "" : clean(note))
                .put("at", System.currentTimeMillis() / 1000)
                .put("facts", facts)
                .put("session", session == null ? JSONObject.NULL : session)
                .put("files", files);
        return body;
    }

    /** The attachments of a crash report the player chose to send, with Android's own trace of it when there is one. */
    static JSONObject forCrash(Context c, Reports reports, String game, String crashId) throws JSONException {
        byte[] trace = null;
        File f = traceFile(c, crashId);
        // Whole, never cut at a line break like a log: keepTrace already caps it, and a cut protobuf can't be read.
        if (f.isFile()) try { trace = java.nio.file.Files.readAllBytes(f.toPath()); } catch (IOException ignored) {}
        return build(c, reports, game, "crash", "", crashId, trace);
    }

    static File traceFile(Context c, String crashId) { return new File(new File(c.getFilesDir(), "crash-traces"), crashId + ".trace"); }

    /** Keeps Android's trace of a crash (native tombstone or ANR dump) beside the waiting report. */
    static void keepTrace(Context c, String crashId, InputStream in) {
        if (in == null) return;
        try (InputStream src = in) {
            File f = traceFile(c, crashId);
            //noinspection ResultOfMethodCallIgnored
            f.getParentFile().mkdirs();
            byte[] buf = new byte[16 << 10];
            long total = 0;
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                for (int n; (n = src.read(buf)) > 0 && total < TRACE_MAX; total += n) out.write(buf, 0, (int) Math.min(n, TRACE_MAX - total));
            }
            // Only the newest few are kept.
            File[] all = f.getParentFile().listFiles();
            if (all != null && all.length > 10) {
                Arrays.sort(all, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
                for (int i = 0; i < all.length - 10; i++) //noinspection ResultOfMethodCallIgnored
                    all[i].delete();
            }
        } catch (IOException | RuntimeException ignored) {}
    }

    private static JSONObject device(Context c, Reports reports) throws JSONException {
        ActivityManager am = c.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mem);
        Device.Info d = Device.info(c);
        JSONObject out = new JSONObject();
        // Every controller Android sees: a built-in pad the game ignored ("not recognizing my controller", a Konkr
        // Pocket FIT, 2026-12-14) showed only "two controllers connected" in the game log, with no names to go on.
        int pads = 0;
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice in = android.view.InputDevice.getDevice(id);
            if (in == null || pads >= 6) continue;
            int s = in.getSources();
            boolean pad = (s & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD;
            boolean stick = (s & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK;
            boolean dpad = (s & android.view.InputDevice.SOURCE_DPAD) == android.view.InputDevice.SOURCE_DPAD;
            if (!pad && !stick && !dpad) continue;
            out.put("pad" + pads++, clip(in.getName(), 60) + String.format(Locale.ROOT, " %04x:%04x", in.getVendorId(), in.getProductId())
                    + (in.isExternal() ? " external" : " built-in") + (pad ? " gamepad" : "") + (stick ? " joystick" : "")
                    + (dpad ? " dpad" : "") + (in.isVirtual() ? " virtual" : "") + " src 0x" + Integer.toHexString(s));
        }
        return out.put("maker", Reports.sayable(Build.MANUFACTURER)).put("model", Reports.sayable(Build.MODEL))
                .put("product", Reports.sayable(Build.PRODUCT)).put("soc", Reports.sayable(d.soc)).put("gpu", Reports.sayable(d.gpu))
                .put("abi", Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "")
                .put("android", Build.VERSION.SDK_INT).put("android_release", clip(Build.VERSION.RELEASE, 16))
                .put("security_patch", clip(Build.VERSION.SECURITY_PATCH, 16)).put("build", clip(Build.DISPLAY, 80))
                .put("ram_mib", mem.totalMem >> 20).put("ram_free_mib", mem.availMem >> 20).put("low_memory", mem.lowMemory)
                .put("memory_class_mib", am == null ? 0 : am.getLargeMemoryClass())
                .put("device_type", reports.deviceType()).put("displays", reports.displays())
                .put("driver", Drivers.sign(c)).put("driver_name", Drivers.CUSTOM.equals(Drivers.effective(c)) ? Drivers.customName(c) : "")   // the name also when the sign is "hollow"
                .put("language", T.tag).put("locale", Locale.getDefault().toLanguageTag())
                .put("uptime_min", android.os.SystemClock.elapsedRealtime() / 60000)
                .put("app_version_code", versionCode(c)).put("online", Net.online(c));
    }

    private static JSONObject display(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        android.hardware.display.DisplayManager dm = c.getSystemService(android.hardware.display.DisplayManager.class);
        if (dm == null) return o;
        Display[] all = dm.getDisplays();
        for (int i = 0; i < all.length && i < 4; i++) {
            android.graphics.Point s = new android.graphics.Point();
            all[i].getRealSize(s);
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            all[i].getRealMetrics(m);
            o.put("display" + i, s.x + "x" + s.y + " @" + Math.round(all[i].getRefreshRate()) + "Hz " + m.densityDpi + "dpi"
                    + (all[i].getHdrCapabilities() != null && all[i].getHdrCapabilities().getSupportedHdrTypes().length > 0 ? " hdr" : ""));
        }
        android.content.res.Configuration conf = c.getResources().getConfiguration();
        o.put("font_scale", String.valueOf(conf.fontScale)).put("night", (conf.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_YES) != 0);
        return o;
    }

    /** This app's settings, as stored: no names, keys, folders or addresses. */
    private static JSONObject settings(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        int n = 0;
        for (Map.Entry<String, ?> e : Prefs.get(c).getAll().entrySet()) {
            String k = e.getKey().toLowerCase(Locale.ROOT);
            if (k.contains("name") || k.contains("key") || k.contains("token") || k.contains("uri") || k.contains("folder")
                    || k.contains("path") || k.contains("url") || k.contains("email") || k.contains("account") || k.contains("tree")
                    || k.contains("index") || k.contains("sgdb")) continue;
            Object v = e.getValue();
            // Anything that looks like an address or a place on the device stays out, whatever its key is called.
            if (v instanceof String && (((String) v).contains("://") || ((String) v).startsWith("/") || ((String) v).contains("@"))) continue;
            String key = k.replaceAll("[^a-z0-9_]", "_");
            if (!key.matches("[a-z].*")) key = "p_" + key;
            if (key.length() > 32) key = key.substring(0, 32);
            if (v instanceof Boolean) o.put(key, v);
            else if (v instanceof Integer || v instanceof Long) o.put(key, ((Number) v).longValue());
            else if (v instanceof Float) o.put(key, v.toString());
            else if (v instanceof String) o.put(key, clip(clean((String) v), 160));
            else continue;
            if (++n >= 80) break;
        }
        return o;
    }

    private static JSONObject packs(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        for (Games.Game g : Games.ALL) o.put("game_" + g.id, Packs.installed(c, "game", g.id));
        Packs.Index ix = Packs.index;
        if (ix != null) for (Packs.Pack p : ix.packs) {
            String key = (p.kind + "_" + p.id).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
            if (key.length() > 32) key = key.substring(0, 32);
            o.put(key, p.installed);
            if (p.newer()) o.put(key.length() > 26 ? key.substring(0, 26) + "_newer" : key + "_newer", true);
        }
        o.put("list_checked", ix != null);
        return o;
    }

    private static JSONObject audio(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        AudioManager am = c.getSystemService(AudioManager.class);
        if (am == null) return o;
        o.put("sample_rate", clip(String.valueOf(am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)), 16))
                .put("frames_per_buffer", clip(String.valueOf(am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)), 16))
                .put("music_volume", am.getStreamVolume(AudioManager.STREAM_MUSIC))
                .put("music_volume_max", am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                .put("mode", am.getMode()).put("ringer", am.getRingerMode())
                .put("music_active", am.isMusicActive()).put("low_latency", c.getPackageManager().hasSystemFeature("android.hardware.audio.low_latency"))
                .put("pro_audio", c.getPackageManager().hasSystemFeature("android.hardware.audio.pro"));
        StringBuilder outs = new StringBuilder();
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (outs.length() > 120) break;
            outs.append(outs.length() == 0 ? "" : ",").append(d.getType());
        }
        o.put("outputs", outs.toString());
        SharedPreferences p = Prefs.get(c);
        o.put("ui_sounds", p.getBoolean(Prefs.UI_SOUNDS, true)).put("ui_rumble", p.getBoolean(Prefs.UI_RUMBLE, true));
        return o;
    }

    private static JSONObject power(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        BatteryManager bm = c.getSystemService(BatteryManager.class);
        if (bm != null) o.put("battery_pct", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).put("charging", bm.isCharging());
        android.content.Intent b = c.registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if (b != null) o.put("battery_temp_c10", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1))
                .put("plugged", b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0));
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (pm != null) {
            o.put("thermal_status", pm.getCurrentThermalStatus()).put("power_save", pm.isPowerSaveMode())
                    .put("sustained_perf", pm.isSustainedPerformanceModeSupported());
            if (Build.VERSION.SDK_INT >= 30) o.put("thermal_headroom_10s", String.valueOf(pm.getThermalHeadroom(10)));
        }
        return o;
    }

    private static JSONObject storage(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        File ext = Games.base(c);
        try {
            if (ext != null) { StatFs s = new StatFs(ext.getPath()); o.put("free_mib", s.getAvailableBytes() >> 20).put("total_mib", s.getTotalBytes() >> 20); }
            StatFs in = new StatFs(c.getFilesDir().getPath());
            o.put("internal_free_mib", in.getAvailableBytes() >> 20);
        } catch (IllegalArgumentException ignored) {}
        return o;
    }

    /** Per game: how big its shader store is (combination records, shaders), never what is in it. */
    private static JSONObject shaders(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        File base = Games.base(c);
        if (base == null) return o;
        for (Games.Game g : Games.ALL) {
            File dir = new File(new File(base, g.id), "cache/shaders/shareable");
            File[] xpso = dir.listFiles((d, n) -> n.endsWith(".xpso")), xsh = dir.listFiles((d, n) -> n.endsWith(".xsh"));
            long pso = 0, sh = 0;
            if (xpso != null) for (File f : xpso) pso += Math.max(0, f.length() - 12) / 68;
            if (xsh != null) for (File f : xsh) sh += f.length();
            o.put(g.id + "_pipelines", pso).put(g.id + "_shader_kib", sh >> 10);
            if (Games.plainStart(c, g.id)) o.put(g.id + "_plain_start", true);
            o.put(g.id + "_cache_mib", size(new File(new File(base, g.id), "cache")) >> 20);
        }
        return o;
    }

    // ------------------------------------------------------------------ Helpers

    private static long size(File f) {
        if (f.isFile()) return f.length();
        File[] all = f.listFiles();
        long n = 0;
        if (all != null) for (File x : all) n += size(x);
        return n;
    }

    /** The last {@code max} bytes of a file (from the start of a line), or null. */
    static byte[] tail(File f, int max) {
        if (f == null || !f.isFile()) return null;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length(), from = Math.max(0, len - max);
            byte[] b = new byte[(int) (len - from)];
            r.seek(from);
            r.readFully(b);
            if (from > 0) for (int i = 0; i < b.length && i < 4096; i++) if (b[i] == '\n') return Arrays.copyOfRange(b, i + 1, b.length);
            return b;
        } catch (IOException e) { return null; }
    }

    /** The first {@code max} bytes of a file, or an empty array. */
    static byte[] head(File f, int max) {
        if (f == null || !f.isFile()) return new byte[0];
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) Math.min(max, r.length())];
            r.readFully(b);
            return b;
        } catch (IOException e) { return new byte[0]; }
    }

    /** This app's own Android log (both processes: the launcher and the game). Apps can read only their own lines. */
    private static byte[] logcat() {
        try {
            Process p = new ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", String.valueOf(LOGCAT_LINES)).redirectErrorStream(true).start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[16 << 10];
                for (int n; (n = in.read(buf)) > 0 && out.size() < LOG_TAIL; ) out.write(buf, 0, n);
            }
            p.destroy();
            return out.toByteArray();
        } catch (IOException | RuntimeException e) { return null; }
    }

    /** gzip, then base64, with the player's name taken out first. */
    private static void attach(JSONObject files, String name, byte[] raw, String player) throws JSONException {
        attach(files, name, raw, player, false);
    }

    /**
     * {@code binary}: Android's native tombstone is a protobuf, not text. Turning it into a String replaced every
     * byte that is not UTF-8 with U+FFFD, and only its strings could still be read (a POCO report, 2026-12-08). For
     * binary data the player's name is masked byte for byte with the same number of '*', so every length in it stays right.
     */
    private static void attach(JSONObject files, String name, byte[] raw, String player, boolean binary) throws JSONException {
        if (raw == null || raw.length == 0) return;
        if (player != null && player.length() >= 3) {
            if (binary) raw = mask(raw, player.getBytes(StandardCharsets.UTF_8));
            else raw = new String(raw, StandardCharsets.UTF_8).replace(player, "<player>").getBytes(StandardCharsets.UTF_8);
        }
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try (GZIPOutputStream g = new GZIPOutputStream(z)) { g.write(raw); } catch (IOException e) { return; }
        files.put(name, android.util.Base64.encodeToString(z.toByteArray(), android.util.Base64.NO_WRAP));
        files.put(name + "_bytes", raw.length);
    }

    /** A copy of {@code b} with every occurrence of {@code what} overwritten by as many '*'. */
    static byte[] mask(byte[] b, byte[] what) {
        byte[] out = b.clone();
        outer:
        for (int i = 0; i + what.length <= out.length; i++) {
            for (int j = 0; j < what.length; j++) if (out[i + j] != what[j]) continue outer;
            Arrays.fill(out, i, i + what.length, (byte) '*');
            i += what.length - 1;
        }
        return out;
    }

    /** Free text kept readable in any language; only control characters (other than line breaks) are removed. */
    static String clean(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < NOTE_MAX; i++) {
            char ch = s.charAt(i);
            if (ch == '\n' || ch == '\t' || ch >= 0x20 && ch != 0x7F) b.append(ch);
        }
        return b.toString();
    }

    private static String clip(String s, int max) {
        String t = s == null ? "" : s.replaceAll("[^\\x20-\\x7e]", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static int versionCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { return 0; }
    }
}
