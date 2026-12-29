// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** Each game's own question about the console, and the answer that gives the Spanish the player picked. */
public final class SpanishTextTest {
    private static int checks;
    private static void same(String expected, String got) { checks++; if (!String.valueOf(expected).equals(String.valueOf(got))) throw new AssertionError("expected " + expected + ", got " + got); }
    public static void main(String[] args) {
        for (String g : new String[]{"gow2", "gow3", "gowj"}) {
            same("--kernel.user_country=31", SpanishText.argument(g, "spain"));
            same(null, SpanishText.argument(g, "latin"));
            same(null, SpanishText.argument(g, null));
            same(null, SpanishText.region(g, "latin"));
        }
        same("0x00FF", SpanishText.region("gow1", "latin"));
        same(null, SpanishText.region("gow1", "spain"));
        same(null, SpanishText.region("gow1", null));
        same(null, SpanishText.argument("gow1", "spain"));
        System.out.println("SpanishText: " + checks + " checks passed");
    }
}
