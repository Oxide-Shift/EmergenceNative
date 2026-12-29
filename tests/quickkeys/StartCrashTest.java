// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** Plain Java, no Android test runner: which end belongs to the run that left the progress file. */
public final class StartCrashTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static boolean ended(long written, Object... pairs) {
        long[] e = new long[pairs.length / 2]; boolean[] c = new boolean[e.length];
        for (int i = 0; i < e.length; i++) { e[i] = (Integer) pairs[2 * i]; c[i] = (Boolean) pairs[2 * i + 1]; }
        return StartCrash.endedInCrash(e, c, e.length, written);
    }
    public static void main(String[] args) {
        check(!ended(50000), "no ends known");
        check(ended(50000, 58000, true), "the crash right after the file");
        check(!ended(50000, 58000, false), "closed by the player");
        check(!ended(50000, 40000, true), "an older crash");
        check(!ended(50000, 90000, true, 58000, false), "another game crashed later");
        check(ended(50000, 90000, false, 58000, true, 20000, false), "another game closed later");
        check(ended(50900, 50000, true), "times cut to whole seconds");
        check(!ended(52000, 50000, true), "a crash well before the file");
        check(StartCrash.keeps("202612270429\n", 202612270429L), "same runtime");
        check(!StartCrash.keeps("202612270429", 202612280100L), "next runtime");
        check(!StartCrash.keeps("", 202612270429L), "empty marker");
        check(StartCrash.switches("gow3").length == 2 && StartCrash.switches("gow1").length == 1, "the extra switch is for Gears 3 only");
        for (String s : StartCrash.switches("gow3")) check(s.startsWith("--en.env=EN_"), "an engine switch: " + s);
        System.out.println("StartCrash: " + checks + " checks passed");
    }
}
