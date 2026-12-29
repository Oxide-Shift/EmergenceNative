// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/**
 * What the performance overlay shows, read from the line the engine writes to the game's log every five seconds:
 * "EN frames 5 s: presented 151, median 33.3 ms, p95 34.2 ms, max 34.6 ms, ..., gpu busy 81%, clock 475 MHz, ...".
 * Read by hand, without a pattern: it runs once a second beside a game. No Android classes (tests/quickkeys).
 */
public final class PerfLine {
    private static final String MARK = "EN frames 5 s: presented ";

    /** Frames a second over the five seconds, the middle frame time, and the slow end of them (ms). */
    public float fps, median, p95;
    /** The graphics chip's load in percent and its clock in MHz; -1 where the device does not tell. */
    public int busy = -1, clock = -1;

    /** The slowest of the frames that came since the reading before (ms); -1 in a reading from the log. */
    public float worst = -1f;

    private PerfLine() {}

    /** How much of the newest play the rate is taken over, and the slowest frame (microseconds). */
    static final int RATE_US = 500_000, SLOW_US = 2_000_000;
    /** No new frame for this long is a standstill, not the space between two looks. */
    static final int STILL_US = 250_000;
    /** Longer than any frame: the game was paused, hidden or loading. */
    static final int PAUSE_US = 2_000_000;

    /**
     * A reading from the engine's own frame times. us: the newest frame times in microseconds, newest last, as many of
     * them as `total` (all frames so far) says are there; fresh: how many came since the reading before; still: how
     * long ago the newest came. The rate is frames divided by the time they took: nothing rounded, smoothed or guessed.
     * Null before there is a frame.
     */
    public static PerfLine live(int[] us, long total, long fresh, long still) {
        int all = (int) Math.min(us.length, total), have = 0;
        // Coming back from a pause the first time is the whole pause: no frame took that long. Count from after it.
        while (have < all && us[us.length - 1 - have] < PAUSE_US) have++;
        if (have <= 0) return null;
        PerfLine p = new PerfLine();
        long sum = still >= STILL_US ? still : 0;
        int n = 0;
        while (n < have && sum < RATE_US) sum += us[us.length - ++n];
        p.fps = sum > 0 ? n * 1e6f / sum : 0f;
        int[] sorted = java.util.Arrays.copyOfRange(us, us.length - Math.max(1, n), us.length);
        java.util.Arrays.sort(sorted);
        p.median = sorted[sorted.length / 2] / 1000f;
        long back = 0;
        int most = 0;
        for (int i = 1; i <= have && back < SLOW_US; i++) { back += us[us.length - i]; most = Math.max(most, us[us.length - i]); }
        p.p95 = most / 1000f;
        most = 0;
        for (int i = 1; i <= Math.min(have, fresh); i++) most = Math.max(most, us[us.length - i]);
        p.worst = Math.max(most, still >= STILL_US ? still : 0) / 1000f;
        return p;
    }

    /** A reading made by hand (the launcher's preview of the overlay). */
    public static PerfLine of(float fps, float median, float p95, int busy, int clock) {
        PerfLine p = new PerfLine();
        p.fps = fps; p.median = median; p.p95 = p95; p.busy = busy; p.clock = clock;
        return p;
    }

    /** The reading in this log line, or null when it is another line. */
    public static PerfLine parse(String line) {
        if (line == null) return null;
        int at = line.indexOf(MARK);
        if (at < 0) return null;
        PerfLine p = new PerfLine();
        float presented = number(line, at + MARK.length());
        p.median = after(line, "median ", at);
        p.p95 = after(line, "p95 ", at);
        if (presented < 0 || p.median < 0 || p.p95 < 0) return null;
        p.fps = presented / 5f;
        p.busy = Math.round(after(line, "gpu busy ", at));
        p.clock = Math.round(after(line, "clock ", at));
        if (p.busy > 100) p.busy = 100;
        return p;
    }

    private static float after(String s, String key, int from) {
        int at = s.indexOf(key, from);
        return at < 0 ? -1f : number(s, at + key.length());
    }

    /** The number that starts here ("151", "33.3", "-1"), or -1. */
    private static float number(String s, int at) {
        int end = at;
        if (end < s.length() && s.charAt(end) == '-') end++;
        while (end < s.length() && (Character.isDigit(s.charAt(end)) || s.charAt(end) == '.')) end++;
        if (end == at) return -1f;
        try { return Float.parseFloat(s.substring(at, end)); } catch (NumberFormatException e) { return -1f; }
    }

    /** The whole lines in a piece of the log, the newest reading among them; null when there is none. */
    public static PerfLine newest(String text) {
        if (text == null) return null;
        int end = text.length();
        while (end > 0) {
            int start = text.lastIndexOf('\n', end - 1);
            PerfLine p = parse(text.substring(start + 1, end));
            if (p != null) return p;
            end = start;
        }
        return null;
    }

    // ---- how it is written on the glass ----

    /** "30", "59", "0": a rate is a whole number. */
    public static String rate(float fps) { return String.valueOf(Math.round(fps)); }

    /** "33.3", "8.0", "112": one decimal while it has room. */
    public static String ms(float ms) {
        if (ms >= 99.95f) return String.valueOf(Math.round(ms));
        int tenths = Math.round(ms * 10f);
        return tenths / 10 + "." + tenths % 10;
    }

    /** 0 fine, 1 a little under the rate asked for, 2 well under. */
    public static int grade(float fps, int target) {
        return fps >= target * 0.93f ? 0 : fps >= target * 0.78f ? 1 : 2;
    }
}
