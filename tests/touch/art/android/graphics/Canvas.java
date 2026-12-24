// SPDX-License-Identifier: GPL-3.0-only
package android.graphics;

/** Stand-in for the allocation test: counts what is drawn and keeps nothing. Not Android's code. */
public class Canvas {
    public static int draws;
    public Canvas() {}
    public Canvas(Bitmap b) {}
    public int save() { return 1; }
    public void restore() {}
    public void translate(float x, float y) {}
    public void scale(float x, float y) {}
    public void rotate(float degrees) {}
    public boolean clipPath(Path p) { return true; }
    public boolean clipRect(float l, float t, float r, float b) { return true; }
    public void drawCircle(float x, float y, float r, Paint p) { draws++; }
    public void drawLine(float x0, float y0, float x1, float y1, Paint p) { draws++; }
    public void drawBitmap(Bitmap b, float l, float t, Paint p) { draws++; }
    public void drawPath(Path path, Paint p) { draws++; }
    public void drawOval(RectF r, Paint p) { draws++; }
    public void drawArc(RectF r, float start, float sweep, boolean centre, Paint p) { draws++; }
    public void drawRect(float l, float t, float r, float b, Paint p) { draws++; }
    public void drawRoundRect(RectF r, float rx, float ry, Paint p) { draws++; }
    public void drawText(char[] text, int index, int count, float x, float y, Paint p) { draws++; }
}