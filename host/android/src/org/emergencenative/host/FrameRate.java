// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/**
 * Frame rates above the console's 30. The games show a frame every second refresh of the screen they are told about, so telling them
 * 80 Hz gives 40 fps and 120 Hz gives 60. Measured on the Odin 3 Portal (2026-12-23): Gears 2 and 3 hold 40 cool; 60 runs hot.
 */
public final class FrameRate {
    public static final String EXTRA = "en.frame_rate";

    private FrameRate() {}

    public static int requested(String game, String value) {
        // Judgment follows the cap too (Thor, 2026-12-23: game clock right at 40 and 60; its chip could not hold either).
        if (!"gow3".equals(game) && !"gow2".equals(game) && !"gowj".equals(game)) return 30;
        return "40".equals(value) ? 40 : "60".equals(value) ? 60 : 30;
    }

    public static int effective(String game, String value, int api, boolean panel120) {
        int fps = requested(game, value);
        if (api < 30 || (fps == 40 && !panel120)) return 30;
        return fps;
    }

    /** The first runtime build that knows "--gpu.xenos.fps_cap" (SDK 0210). An older one refuses to start with it. */
    public static final long CAP_FROM = 202612232133L;

    /**
     * The engine option for a frame rate. A runtime from CAP_FROM on has a cap of its own, which leaves the game
     * believing in its usual display; an older one is told of a faster display instead (80 Hz for 40, 120 for 60).
     */
    public static String argument(int fps, long runtimeBuild) {
        if (fps != 40 && fps != 60) return null;
        return runtimeBuild >= CAP_FROM ? "--gpu.xenos.fps_cap=" + fps : "--ui.video_mode_refresh_rate=" + fps * 2;
    }

    /** A runtime pack's build number: the name of its folder (yyyymmddHHMM); 0 when it is not one. */
    public static long build(String folderName) {
        try { return folderName == null ? 0 : Long.parseLong(folderName); } catch (NumberFormatException e) { return 0; }
    }
}
