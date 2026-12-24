// SPDX-License-Identifier: GPL-3.0-only
package android.graphics;

/** Stand-in for the allocation test. Not Android's code. */
public class Typeface {
    public static final int BOLD = 1;
    private static final Typeface ONE = new Typeface();
    public static Typeface create(String family, int style) { return ONE; }
}
