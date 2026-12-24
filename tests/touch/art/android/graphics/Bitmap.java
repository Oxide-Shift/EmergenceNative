// SPDX-License-Identifier: GPL-3.0-only
package android.graphics;

/** Stand-in for the allocation test: the calls TouchArt makes, doing nothing. Not Android's code. */
public final class Bitmap {
    public enum Config { ARGB_8888 }
    private final int width;
    private Bitmap(int w) { width = w; }
    public static Bitmap createBitmap(int w, int h, Config c) { return new Bitmap(w); }
    public int getWidth() { return width; }
    public void recycle() {}
}