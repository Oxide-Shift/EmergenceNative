// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** Plain Java, no Android test runner or dependencies. */
public final class PerfLineTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static void near(float a, float b, String message) { check(Math.abs(a - b) < 0.001f, message + ": " + a); }

    public static void main(String[] args) {
        String thor = "2026-12-26 22:08:03.585 I gpu        t32459 EN frames 5 s: presented 151, median 33.3 ms, p95 34.2 ms, max 34.6 ms, "
                + "over 50 ms 0, over 100 ms 0, cinematic 151, gpu busy 81%, clock 475 MHz, place \"A_B\"";
        PerfLine p = PerfLine.parse(thor);
        check(p != null, "a frames line");
        near(p.fps, 30.2f, "151 frames in five seconds");
        near(p.median, 33.3f, "median");
        near(p.p95, 34.2f, "p95");
        check(p.busy == 81 && p.clock == 475, "the chip's load and clock");

        // a device that does not tell, and an engine from before those two were written
        p = PerfLine.parse("EN frames 5 s: presented 300, median 16.6 ms, p95 17 ms, max 30 ms, over 50 ms 0, over 100 ms 0, cinematic 0, gpu busy -1%, clock -1 MHz, place \"x\"");
        check(p != null && p.busy == -1 && p.clock == -1, "unreadable stays -1");
        near(p.fps, 60f, "sixty");
        near(p.p95, 17f, "a whole number");
        p = PerfLine.parse("EN frames 5 s: presented 0, median 0 ms, p95 0 ms, max 0 ms, over 50 ms 0, over 100 ms 0, cinematic 0");
        check(p != null && p.fps == 0f && p.busy == -1 && p.clock == -1, "an old engine, and no frames at all");

        for (String other : new String[]{null, "", "EN gpu time 5 s: frames 151 (0 incomplete), busy median 25.6 ms, p95 26.1 ms",
                "EN frames 5 s: presented , median 1 ms, p95 1 ms", "EN frames 5 s: presented 12", "EN frames 5 s: presented 12, median 3 ms"})
            check(PerfLine.parse(other) == null, "not a reading: " + other);

        // the newest of several, and a last line that is not whole yet
        String a = "x EN frames 5 s: presented 100, median 50 ms, p95 60 ms, max 1 ms", b = "x EN frames 5 s: presented 150, median 33 ms, p95 34 ms, max 1 ms";
        near(PerfLine.newest(a + "\nsomething else\n" + b + "\nmore\n").fps, 30f, "the newest");
        near(PerfLine.newest(a + "\n" + b).fps, 30f, "without a line end");
        near(PerfLine.newest(a + "\nx EN frames 5 s: presented 15").fps, 20f, "a cut-off line is passed over");
        check(PerfLine.newest("nothing\nhere\n") == null && PerfLine.newest("") == null && PerfLine.newest(null) == null, "none");

        check(PerfLine.rate(30.2f).equals("30") && PerfLine.rate(59.6f).equals("60") && PerfLine.rate(0f).equals("0"), "a rate is whole");
        check(PerfLine.ms(33.3f).equals("33.3") && PerfLine.ms(8f).equals("8.0") && PerfLine.ms(16.66f).equals("16.7") && PerfLine.ms(112.4f).equals("112")
                && PerfLine.ms(99.96f).equals("100"), "milliseconds");
        check(PerfLine.grade(30.2f, 30) == 0 && PerfLine.grade(28f, 30) == 0 && PerfLine.grade(26f, 30) == 1 && PerfLine.grade(20f, 30) == 2
                && PerfLine.grade(57f, 60) == 0 && PerfLine.grade(50f, 60) == 1 && PerfLine.grade(40f, 60) == 2, "grades");
        // live frame times: newest last, unused places at the front
        int[] us = new int[256];
        check(PerfLine.live(us, 0, 0, 0) == null, "no frame yet");
        java.util.Arrays.fill(us, 16667);
        p = PerfLine.live(us, 5000, 15, 9000);
        check(Math.abs(p.fps - 59.9988f) < 0.01f && PerfLine.rate(p.fps).equals("60"), "sixty: " + p.fps);
        near(p.worst, 16.667f, "even frames");
        for (int f : new int[]{24, 25, 30, 37, 40, 41, 47, 59, 60, 90, 120}) {
            java.util.Arrays.fill(us, Math.round(1e6f / f));
            check(PerfLine.rate(PerfLine.live(us, 5000, 9, 0).fps).equals(String.valueOf(f)), "every rate reads as itself: " + f);
        }
        java.util.Arrays.fill(us, 16667);
        us[255] = 100000;   // one hitch, the newest frame
        p = PerfLine.live(us, 5000, 4, 0);
        check(p.fps < 55f && p.worst == 100f && p.p95 == 100f && Math.abs(p.median - 16.667f) < 0.001f, "a hitch shows at once: " + p.fps);
        us[255] = 16667; us[205] = 100000;
        p = PerfLine.live(us, 5050, 15, 0);
        check(p.fps > 59.9f && p.worst < 17f && p.p95 == 100f, "half a second later the rate is right again, the slowest still says so");
        p = PerfLine.live(us, 5050, 0, 400000);
        check(p.fps < 20f && p.worst == 400f, "a standstill pulls it down: " + p.fps);
        check(PerfLine.live(us, 5050, 0, 600000).fps == 0f, "and then it is nought");
        java.util.Arrays.fill(us, 16667); us[255] = 10_000_000;
        check(PerfLine.live(us, 5000, 1, 0) == null, "back from a pause: nothing to say yet");
        us[255] = 16667; us[253] = 10_000_000;
        p = PerfLine.live(us, 5002, 3, 0);
        check(PerfLine.rate(p.fps).equals("60") && p.worst < 17f && p.p95 < 17f, "and two frames later the rate is right: " + p.fps);
        java.util.Arrays.fill(us, 0); us[254] = 20000; us[255] = 20000;
        check(Math.abs(PerfLine.live(us, 2, 2, 0).fps - 50f) < 0.01f, "only the frames there are");
        System.out.println("PerfLineTest: " + checks + " checks passed");
    }
}
