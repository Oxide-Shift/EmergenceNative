// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * The Breach mark and line glyphs, original artwork from docs/design (108-unit grid, centre 54,54).
 * A shattered six-piece rim around a black aperture. The mother app carries three rising talons;
 * each game carries its carved numeral: I, II, III, J.
 */
final class Art {
    static final int TALONS = 0, I = 1, II = 2, III = 3, J = 4;

    static final float[][] RIM = {
            {31, 32, 44, 24, 50, 26, 47, 34, 37, 39, 30, 39},
            {53, 23, 67, 26, 77, 34, 71, 40, 62, 34, 54, 33, 51, 29},
            {79, 38, 85, 51, 82, 59, 74, 55, 74, 46},
            {83, 63, 77, 75, 67, 81, 64, 73, 72, 67, 75, 60},
            {61, 83, 48, 85, 37, 80, 41, 72, 50, 76, 59, 75},
            {31, 75, 24, 63, 23, 52, 28, 43, 34, 47, 33, 57, 38, 66}};
    private static final float[][][] CORES = {
            {{37, 61, 40, 49, 45, 44, 49, 48, 46, 56, 46, 67, 40, 72},
                    {50, 61, 52, 42, 57, 37, 61, 42, 59, 58, 60, 68, 54, 74},
                    {63, 60, 67, 48, 71, 46, 74, 50, 71, 58, 69, 69, 64, 71}},
            {{48, 38, 60, 38, 60, 43, 57, 43, 57, 65, 61, 65, 61, 70, 47, 70, 47, 65, 51, 65, 51, 43, 48, 43}},
            {{40, 38, 52, 38, 52, 43, 49, 43, 49, 65, 52, 65, 52, 70, 40, 70, 40, 65, 43, 65, 43, 43, 40, 43},
                    {56, 38, 68, 38, 68, 43, 65, 43, 65, 65, 68, 65, 68, 70, 56, 70, 56, 65, 59, 65, 59, 43, 56, 43}},
            {{37, 40, 47, 40, 47, 45, 45, 45, 45, 64, 47, 64, 47, 69, 37, 69, 37, 64, 39, 64, 39, 45, 37, 45},
                    {49, 36, 59, 36, 59, 42, 57, 42, 57, 65, 59, 65, 59, 71, 49, 71, 49, 65, 51, 65, 51, 42, 49, 42},
                    {61, 40, 71, 40, 71, 45, 69, 45, 69, 64, 71, 64, 71, 69, 61, 69, 61, 64, 63, 64, 63, 45, 61, 45}},
            {{42, 38, 68, 38, 68, 44, 64, 44, 64, 63, 56, 72, 47, 72, 39, 64, 39, 57, 46, 57, 46, 61, 50, 65, 53, 65,
                    57, 61, 57, 44, 42, 44}}};

    private static final Path tmp = new Path();

    private static void poly(float[] p, float cx, float cy, float u, float dx, float dy, float rot) {
        // Fragment centroid, so a burst pushes each piece outward and tips it slightly.
        float mx = 0, my = 0;
        for (int i = 0; i < p.length; i += 2) { mx += p[i]; my += p[i + 1]; }
        mx = mx / (p.length / 2) - 54; my = my / (p.length / 2) - 54;
        float cos = (float) Math.cos(rot), sin = (float) Math.sin(rot);
        tmp.rewind();
        for (int i = 0; i < p.length; i += 2) {
            float x = p[i] - 54 - mx, y = p[i + 1] - 54 - my;
            float rx = x * cos - y * sin + mx + dx, ry = x * sin + y * cos + my + dy;
            if (i == 0) tmp.moveTo(cx + rx * u, cy + ry * u); else tmp.lineTo(cx + rx * u, cy + ry * u);
        }
        tmp.close();
    }

    /**
     * @param u      pixels per grid unit (the rim's outer radius is about 31 units)
     * @param burst  0 at rest; 1 throws the rim fragments outward
     * @param rise   1 at rest; 0 sinks the core into the aperture
     * @param depth  extrusion under each piece in units (0 for flat small icons)
     */
    static void seal(Canvas c, Paint p, float cx, float cy, float u, int kind, int rim, int core,
                     float burst, float rise, float depth) { seal(c, p, cx, cy, u, kind, rim, core, burst, rise, depth, 0); }

    /** @param lit colour of the light from inside the hole catching each fragment's inner edge, or 0 */
    static void seal(Canvas c, Paint p, float cx, float cy, float u, int kind, int rim, int core,
                     float burst, float rise, float depth, int lit) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        int rimAlpha = rim >>> 24, coreAlpha = Math.round((core >>> 24) * Math.min(1f, rise * 1.4f));
        for (int pass = depth > 0 ? 0 : 1; pass < 2; pass++) {
            for (int i = 0; i < RIM.length; i++) {
                float[] f = RIM[i];
                float mx = 0, my = 0;
                for (int k = 0; k < f.length; k += 2) { mx += f[k]; my += f[k + 1]; }
                mx = mx / (f.length / 2) - 54; my = my / (f.length / 2) - 54;
                float len = (float) Math.hypot(mx, my), push = burst * (7f + (i * 37 % 5));
                float rot = burst * ((i & 1) == 0 ? 0.16f : -0.2f);
                if (pass == 1 && lit != 0) {
                    poly(f, cx, cy, u, mx / len * (push - 1.5f), my / len * (push - 1.5f), rot);
                    p.setColor(lit);
                    c.drawPath(tmp, p);
                }
                poly(f, cx, cy, u, mx / len * push, my / len * push + (pass == 0 ? depth : 0), rot);
                p.setColor(pass == 0 ? Ui.mix(rim, 0xFF000000, 0.7f) : rim);
                p.setAlpha(rimAlpha);
                c.drawPath(tmp, p);
            }
            float sink = (1f - rise) * 16f;
            for (float[] f : CORES[kind]) {
                poly(f, cx, cy, u, 0, sink + (pass == 0 ? depth : 0), 0);
                p.setColor(pass == 0 ? Ui.mix(core, 0xFF000000, 0.55f) : core);
                p.setAlpha(coreAlpha);
                c.drawPath(tmp, p);
            }
        }
        p.setAlpha(255);
    }

    private static final android.graphics.RectF box = new android.graphics.RectF();
    /** Emblem artwork taken from the player's own game files on this device; null until a game provides it. */
    private static android.graphics.Bitmap deviceEmblem;
    static final String DEVICE_EMBLEM = "art/emblem.png";

    /**
     * Game artwork never ships with the app. When a game's setup has extracted its emblem from the player's
     * own files into this app's private storage (files/art/emblem.png, transparent PNG, square), it is used
     * everywhere the emblem appears. Until then the app's own Breach seal stands in.
     */
    static void loadDeviceArt(android.content.Context c) {
        if (deviceEmblem != null) return;
        java.io.File f = new java.io.File(c.getFilesDir(), DEVICE_EMBLEM);
        if (f.isFile() && f.length() < (8L << 20)) deviceEmblem = android.graphics.BitmapFactory.decodeFile(f.getPath());
    }

    /** The emblem, centred on cx,cy with radius r: the device's own game art if present, else the Breach seal. */
    static void omen(Canvas c, Paint p, float cx, float cy, float r, int color, int under, float depth) {
        int a = color >>> 24;
        boolean dim = (color >> 16 & 255) < 0x60;
        android.graphics.Bitmap big = r > Ui.dp(56) ? GameArt.omenBig() : null;
        android.graphics.Bitmap own = big != null ? big : GameArt.omen() != null ? GameArt.omen() : deviceEmblem;
        if (own != null) {
            // The large picture keeps the omen in the middle 60% with its shadow around it.
            float k = big != null ? 1.62f : 1.04f;
            box.set(cx - r * k, cy - r * k - (big != null ? r * 0.06f : 0), cx + r * k, cy + r * k - (big != null ? r * 0.06f : 0));
            p.setShader(null); p.setFilterBitmap(true); p.setAlpha(dim ? a * 2 / 5 : a);
            c.drawBitmap(own, null, box, p);
            p.setAlpha(255);
            return;
        }
        seal(c, p, cx, cy, r / 31f, TALONS, Ui.alpha(dim ? Ui.RAISED : Ui.TEXT, a / 255f), color, 0, 1,
                depth > 0 ? 2f : 0, 0);
    }

    // 24-unit line glyphs, square caps and miter joins.
    static final String LIBRARY = "M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z";
    static final String STORAGE = "M4 4h16v6H4z M4 14h16v6H4z M7 7h1 M7 17h1";
    static final String SETTINGS = "M4 6h16 M4 12h16 M4 18h16 M8 3v6 M16 9v6 M10 15v6";
    static final String CONTROLLER = "M7 8h10l4 8l-2 3l-5 -3h-4l-5 3l-2 -3z M7 10v4 M5 12h4 M16 11h1 M18 13h1";
    static final String BACK = "M14 5l-7 7l7 7";
    static final String CHEVRON = "M9 5l7 7l-7 7";
    static final String CHECK = "M5 12l5 5l9 -10";
    /** A COG tag on its chain: the collectibles' mark. */
    static final String TAG = "M10 6l8 2l-3 12l-8 -2z M11.5 9.5l2 0.5 M10 6l-5 -3";
    /** A map marker: where the player is. */
    static final String PIN = "M12 21l-6 -8V8l3 -4h6l3 4v5z M12 8v4";
    static final String TROPHY = "M7 4h10v5l-5 4l-5 -4z M12 13v5 M8 20h8 M7 6H4v2l3 2 M17 6h3v2l-3 2";
    static final String PERSON = "M12 4l3 3v3l-3 3l-3 -3V7z M5 20v-3l4 -3h6l4 3v3";
    static final String MUSIC_ON = "M4 9h4l5 -4v14l-5 -4H4z M17 9v6 M20 6v12";
    static final String MUSIC_OFF = "M4 9h4l5 -4v14l-5 -4H4z M16 9l5 6 M21 9l-5 6";
    static final String ALERT = "M12 4l9 16H3z M12 10v4 M12 17v1";
    static final String FOLDER = "M3 6h7l2 3h9v10H3z";
    static final String DISPLAY = "M3 5h18v11H3z M9 20h6";
    static final String SAVE = "M5 4h11l3 3v13H5z M8 4v5h7 M8 20v-6h8v6";
    static final String HELP = "M9 9v-2l3 -2l3 2v3l-3 2v2 M12 18v1";
    static final String PLUS = "M12 5v14 M5 12h14";
    static final String REFRESH = "M4 9h14 M14 5l4 4l-4 4 M20 15H6 M10 11l-4 4l4 4";
    static final String SHIELD = "M12 3l8 3v6l-3 6l-5 3l-5 -3l-3 -6V6z";
    static final String POWER = "M12 3v8 M7 6l-3 4v5l4 5h8l4 -5v-5l-3 -4";

    /** Minimal SVG path reader: M L H V Z and their relative forms. */
    static Path glyph(String d, float size) {
        Path path = new Path();
        float s = size / 24f, x = 0, y = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[MmLlHhVvZz]|-?\\d*\\.?\\d+").matcher(d);
        char cmd = 'M';
        java.util.ArrayList<Float> n = new java.util.ArrayList<>();
        java.util.ArrayList<Object> tokens = new java.util.ArrayList<>();
        while (m.find()) tokens.add(m.group());
        tokens.add("E");
        for (Object o : tokens) {
            String t = (String) o;
            if (Character.isLetter(t.charAt(0))) {
                int need = cmd == 'H' || cmd == 'h' || cmd == 'V' || cmd == 'v' ? 1 : 2;
                for (int i = 0; i + need <= n.size(); i += need) {
                    float a = n.get(i), b = need == 2 ? n.get(i + 1) : 0;
                    switch (cmd) {
                        case 'M': x = a; y = b; path.moveTo(x * s, y * s); cmd = 'L'; continue;
                        case 'm': x += a; y += b; path.moveTo(x * s, y * s); cmd = 'l'; continue;
                        case 'L': x = a; y = b; break;
                        case 'l': x += a; y += b; break;
                        case 'H': x = a; break;
                        case 'h': x += a; break;
                        case 'V': y = a; break;
                        case 'v': y += a; break;
                        default: break;
                    }
                    path.lineTo(x * s, y * s);
                }
                n.clear();
                cmd = t.charAt(0);
                if (cmd == 'Z' || cmd == 'z') path.close();
            } else n.add(Float.parseFloat(t));
        }
        return path;
    }

    private Art() {}
}
