// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Debug;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * A plain text diary of what happened to the launcher's process: when it started, why the previous one ended
 * (the system's own record: low memory, crash, force stop, and how much memory it held), every memory warning
 * the system sent, and what the launcher freed and took back around a game.
 *
 * It stays on the device: &lt;external files&gt;/logs/launcher.log, kept under 256 KB (the older half is dropped).
 * Read it with a file manager or adb. Nothing in it is sent anywhere; it holds no personal data.
 * The same lines go to logcat under the tag EmergenceNative.
 */
final class Journal {
    private static final String TAG = "EmergenceNative";
    private static final long LIMIT = 256 << 10;
    private static File file;
    private static Context app;

    static synchronized void open(Context c) {
        if (app != null) return;
        app = c.getApplicationContext();
        File dir = app.getExternalFilesDir("logs");
        if (dir != null) file = new File(dir, "launcher.log");
        note("start", "version " + version() + ", android " + android.os.Build.VERSION.RELEASE + ", " + memory());
        exits();
    }

    /** One line: time, what happened, detail. */
    private static boolean watching;

    /**
     * Watches the launcher's main thread: when it has not answered for 4 seconds, what it was doing goes in the journal
     * (once per stall), so a frozen screen in a player's report says where it froze.
     */
    static synchronized void watchMain() {
        if (watching) return;
        watching = true;
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        Thread w = new Thread(() -> {
            final long[] answered = {android.os.SystemClock.uptimeMillis()};
            boolean told = false;
            while (true) {
                main.post(() -> answered[0] = android.os.SystemClock.uptimeMillis());
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                long late = android.os.SystemClock.uptimeMillis() - answered[0];
                if (late > 4000 && !told) {
                    told = true;
                    StringBuilder s = new StringBuilder("main thread stuck ").append(late / 1000).append(" s at");
                    StackTraceElement[] st = android.os.Looper.getMainLooper().getThread().getStackTrace();
                    for (int i = 0; i < Math.min(14, st.length); i++) s.append(" | ").append(st[i]);
                    note("stall", s.toString());
                } else if (late < 2500) told = false;
            }
        }, "main-watch");
        w.setDaemon(true);
        w.start();
    }

    static synchronized void note(String what, String detail) {
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()) + "  " + what
                + (detail == null || detail.isEmpty() ? "" : "  " + detail);
        android.util.Log.i(TAG, what + (detail == null ? "" : " " + detail));
        if (file == null) return;
        try {
            if (file.length() > LIMIT) halve();
            try (FileWriter w = new FileWriter(file, true)) { w.write(line + "\n"); }
        } catch (IOException ignored) { /* storage away: logcat still has it */ }
    }

    /** The launcher's own memory and the device's, in megabytes. */
    static String memory() {
        if (app == null) return "";
        ActivityManager am = app.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        Runtime rt = Runtime.getRuntime();
        // Not the full figure (that takes a noticeable pause to work out, and this runs as a game starts): the
        // two heaps the launcher controls.
        return "launcher heaps (java " + ((rt.totalMemory() - rt.freeMemory()) >> 20) + ", native "
                + (Debug.getNativeHeapAllocatedSize() >> 20) + ") MB, device free " + (mi.availMem >> 20) + " of " + (mi.totalMem >> 20)
                + " MB" + (mi.lowMemory ? ", LOW" : "") + ", low line " + (mi.threshold >> 20) + " MB";
    }

    static String trimLevel(int level) {
        switch (level) {
            case android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN: return "interface hidden";
            case android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE: return "running, memory getting low";
            case android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW: return "running, memory low";
            case android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL: return "running, memory critical";
            case android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND: return "in background, on the kill list";
            case android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE: return "in background, middle of the kill list";
            case android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE: return "in background, next to be killed";
            default: return "level " + level;
        }
    }

    /** Why earlier launcher processes ended, as the system recorded it. Each ending is written once. */
    private static void exits() {
        ActivityManager am = app.getSystemService(ActivityManager.class);
        if (am == null) return;
        SharedPreferences store = app.getSharedPreferences("journal", Context.MODE_PRIVATE);
        long seen = store.getLong("exit", 0), newest = seen;
        try {
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(app.getPackageName(), 0, 8);
            for (int i = list.size() - 1; i >= 0; i--) {
                ApplicationExitInfo x = list.get(i);
                if (x.getTimestamp() <= seen) continue;
                newest = Math.max(newest, x.getTimestamp());
                note("previous exit", new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(x.getTimestamp())) + "  "
                        + reason(x.getReason()) + (x.getDescription() == null ? "" : " (" + x.getDescription() + ")")
                        + ", was " + importance(x.getImportance()) + ", held " + (x.getPss() >> 10) + " MB (rss " + (x.getRss() >> 10) + " MB)");
            }
        } catch (RuntimeException ignored) { return; }
        if (newest != seen) store.edit().putLong("exit", newest).apply();
    }

    private static String reason(int r) {
        switch (r) {
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "KILLED FOR MEMORY";
            case ApplicationExitInfo.REASON_CRASH: return "CRASH (Java)";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH (native)";
            case ApplicationExitInfo.REASON_ANR: return "NOT RESPONDING";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "killed for resource use";
            case ApplicationExitInfo.REASON_SIGNALED: return "killed by a signal";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "stopped on request (force stop or reinstall)";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "user stopped";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "a dependency died";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "exited by itself";
            case ApplicationExitInfo.REASON_OTHER: return "killed by the system (other)";
            default: return "reason " + r;
        }
    }

    private static String importance(int i) {
        if (i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return "in front";
        if (i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) return "visible";
        if (i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE) return "perceptible";
        if (i <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE) return "a service";
        return "in the background (" + i + ")";
    }

    private static String version() {
        try { return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException e) { return "?"; }
    }

    private static void halve() throws IOException {
        byte[] all = java.nio.file.Files.readAllBytes(file.toPath());
        int from = all.length / 2;
        while (from < all.length && all[from] != '\n') from++;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
            out.write(all, Math.min(all.length, from + 1), Math.max(0, all.length - from - 1));
        }
    }

    private Journal() {}
}
