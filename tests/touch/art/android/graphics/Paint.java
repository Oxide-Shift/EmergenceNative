// SPDX-License-Identifier: GPL-3.0-only
package android.graphics;

/** Stand-in for the allocation test: remembers colour and alpha as Android's does, nothing else. Not Android's code. */
public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1, FILTER_BITMAP_FLAG = 2;
    public enum Style { FILL, STROKE, FILL_AND_STROKE }
    public enum Cap { BUTT, ROUND, SQUARE }
    public enum Join { MITER, ROUND, BEVEL }
    public enum Align { LEFT, CENTER, RIGHT }
    private int color = 0xFF000000;
    public Paint(int flags) {}
    public void setColor(int c) { color = c; }
    public void setAlpha(int a) { color = (color & 0xFFFFFF) | (a << 24); }
    public int getAlpha() { return color >>> 24; }
    public Shader setShader(Shader s) { return s; }
    public void setStyle(Style s) {}
    public void setStrokeCap(Cap c) {}
    public void setStrokeJoin(Join j) {}
    public void setStrokeWidth(float w) {}
    public PathEffect setPathEffect(PathEffect e) { return e; }
    public Xfermode setXfermode(Xfermode x) { return x; }
    public Typeface setTypeface(Typeface t) { return t; }
    public void setTextAlign(Align a) {}
    public void setTextSize(float s) {}
    public float ascent() { return -10; }
    public float descent() { return 3; }
}