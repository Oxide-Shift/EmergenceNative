// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * A game that died while it prepared its shaders on a Mali starts the plainer way from then on.
 *
 * On a Mali-G610 with ARM's driver r54p1 Gears 3 crashed inside that driver's own shader compiler at every first
 * start (two player reports, 2026-12-28 UTC; docs/MALI_G610_START_CRASH.md): from r52 on the engine makes its whole
 * list of stored pipelines, and a few of them end that compiler. EN_ARM_DRIVER_CHECK=r44p1 makes the engine decide as
 * on an older driver, which makes far fewer at the start. The price is more short hitches, so it is used only after
 * such a crash, only for that game, and only until the next runtime.
 *
 * The engine writes cache/shaders/startup_progress.txt while it prepares and removes it when it is done. A player who
 * closes the game half way leaves it too, so Android's own record must say that this very run ended in a crash.
 */
final class StartCrash {
    private static final String SWITCH = "--en.env=EN_ARM_DRIVER_CHECK=r44p1";
    /** Gears 3 only: leaves out draws without a pixel shader, tried there with no change in picture or speed (2026-12-27). */
    private static final String FEWER_DRAWS = "--en.env=EN_SKIP_NULL_DRAWS=1";
    private static final String MARKER = "plain_start.txt";

    private StartCrash() {}

    /** The options of the plainer start for this game. */
    static String[] switches(String game) {
        return "gow3".equals(game) ? new String[]{SWITCH, FEWER_DRAWS} : new String[]{SWITCH};
    }

    /** Call before the leftover progress file is deleted. ownDriver: no driver pack, the device's own is used. */
    static boolean plainStart(Context context, File files, long runtimeBuild, boolean ownDriver) {
        try {
            boolean mali = new File("/dev/mali0").exists();
            android.util.Log.i("StartCrash", "Mali device file " + (mali ? "seen" : "not seen") + ", own driver " + ownDriver);
            if (!ownDriver || !mali) return false;
            File marker = new File(files, MARKER);
            if (marker.isFile()) {
                if (keeps(new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8), runtimeBuild)) return true;
                marker.delete();   // another runtime: it may have the cure, so it gets a normal start first
            }
            File progress = new File(files, "cache/shaders/startup_progress.txt");
            if (!progress.isFile() || !crashed(context, progress.lastModified())) return false;
            Files.write(marker.toPath(), Long.toString(runtimeBuild).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("StartCrash", "not known how the last start ended: " + e);
            return false;
        }
    }

    static boolean keeps(String marker, long runtimeBuild) { return marker.trim().equals(Long.toString(runtimeBuild)); }

    private static boolean crashed(Context context, long written) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || android.os.Build.VERSION.SDK_INT < 30) return false;
        java.util.List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 0);
        long[] ends = new long[list.size()];
        boolean[] crash = new boolean[list.size()];
        int n = 0;
        for (ApplicationExitInfo exit : list) {
            if (exit.getProcessName() == null || !exit.getProcessName().endsWith(":game")) continue;
            ends[n] = exit.getTimestamp();
            crash[n++] = exit.getReason() == ApplicationExitInfo.REASON_CRASH_NATIVE;
        }
        return endedInCrash(ends, crash, n, written);
    }

    /**
     * The games share one process name, so the run that wrote the file is the one with the FIRST end after the file's
     * last change; a later crash of another game says nothing about it. File times can be cut to whole seconds.
     */
    static boolean endedInCrash(long[] ends, boolean[] crash, int count, long written) {
        int first = -1;
        for (int i = 0; i < count; i++) if (ends[i] >= written - 1000 && (first < 0 || ends[i] < ends[first])) first = i;
        return first >= 0 && crash[first];
    }
}
