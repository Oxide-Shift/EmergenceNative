// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

/**
 * Where the launcher's own Java fell over. Android keeps no trace of this kind of crash, so one reached the project
 * as "shell, crash, location unknown" and nothing else (a phone on 0.7.2, 2026-12-25). Before the process dies, the
 * exception's class and frames go to logs/launcher_crash.txt. The crash report offered at the next start carries
 * them (Reports.readOwnExits), the player reads them among that report's details, and they leave the device only
 * with that report's Send. The game's process keeps its own (GameHostActivity.keepJavaCrash).
 *
 * Code locations only: class, method and line. Never an exception's message, which can hold a file or folder name
 * from the player's device.
 */
final class CrashTrail {
    private static final String OURS = "org.emergencenative.";
    private static final String AT = " at ";
    private static final int MOST = 2000;

    /** Once per launcher process, before any screen. Android's own handler still runs after, so the crash is recorded as before. */
    static void keep(Context c) {
        final File out = file(c);
        final Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                Files.write(out.toPath(), text(t == null ? "" : t.getName(), e).getBytes(StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException | OutOfMemoryError ignored) { /* the crash itself still goes on */ }
            if (next != null) next.uncaughtException(t, e);
        });
    }

    /** What was kept for a crash at this time, or null when there is none (the file is older, from another crash). */
    static String read(Context c, long crashTime) {
        File f = file(c);
        if (!f.isFile() || f.length() > 16384 || Math.abs(f.lastModified() - crashTime) > 20000) return null;
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) { return null; }
    }

    /**
     * The trail as text. What failed comes first (the innermost cause) and what wrapped it follows, shorter, so a
     * cut keeps the part that matters.
     */
    static String text(String thread, Throwable e) {
        ArrayList<Throwable> chain = new ArrayList<>();
        for (Throwable x = e; x != null && chain.size() < 6 && !chain.contains(x); x = x.getCause()) chain.add(x);
        StringBuilder s = new StringBuilder();
        for (int i = chain.size() - 1; i >= 0 && s.length() < MOST; i--) {
            boolean root = i == chain.size() - 1;
            s.append(root ? "" : "wrapped by ").append(chain.get(i).getClass().getName()).append('\n');
            frames(s, chain.get(i).getStackTrace(), root ? 5 : 2, root ? 10 : 3);
        }
        s.append("thread ").append(thread == null ? "" : thread.replaceAll("[^A-Za-z0-9 _#.-]", "?"));
        return s.length() > MOST ? s.substring(0, MOST) : s.toString();
    }

    /** The first frames whatever they are, then only this project's own: the system's layers in between say little. */
    private static void frames(StringBuilder s, StackTraceElement[] st, int first, int own) {
        for (int i = 0, kept = 0; st != null && i < st.length; i++) {
            boolean ours = st[i].getClassName().startsWith(OURS);
            if (i >= first && (!ours || kept++ >= own)) continue;
            s.append(AT).append(st[i].getClassName()).append('.').append(st[i].getMethodName());
            if (st[i].getLineNumber() > 0) s.append(':').append(st[i].getLineNumber());
            s.append('\n');
        }
    }

    /** One short place for the report's "location": the first frame of this project's code, else the first frame; "" when there is none. */
    static String where(String trail) {
        String first = "";
        if (trail != null) for (String line : trail.split("\n")) {
            if (!line.startsWith(AT)) continue;
            String frame = line.substring(AT.length());
            if (frame.startsWith(OURS)) return frame.substring(OURS.length());
            if (first.isEmpty()) first = frame;
        }
        return first;
    }

    private static File file(Context c) {
        File dir = c.getExternalFilesDir("logs");
        return new File(dir != null ? dir : c.getFilesDir(), "launcher_crash.txt");
    }

    private CrashTrail() {}
}
