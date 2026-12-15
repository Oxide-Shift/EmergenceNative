// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Random;

/**
 * The collectibles that are things, drawn as those things (owner, 2026-12-11: "I want all the gears 3 art pushed
 * further. I don't want to feel like cheap AI"). Each is built the way the thing is made: a blade has a ground edge
 * and a fuller, a ring a faceted stone in a stepped bezel, a frame four mitred mouldings that each catch the lamp
 * differently. Metal is shaded, bevelled along its edges, pitted and scratched; everything throws a soft shadow on
 * the cloth it lies on, and a slow band of light crosses it so it reads as a solid thing under a lamp.
 *
 * All of it is drawn in a unit space (the object fits in -1..1) with the lamp at the upper left. No pictures.
 */
final class CollectibleObjects {
    private CollectibleObjects() {}

    private static final Path s1 = new Path(), s2 = new Path(), s3 = new Path(), cut = new Path(), arc = new Path();
    private static final RectF box = new RectF();
    private static Canvas c;
    private static Paint p, tx;
    private static float al, time;

    // Materials: light, mid, dark.
    private static final int[] GOLD = {0xFFF3DC9A, 0xFFB98D38, 0xFF553A12}, BRASS = {0xFFE2C98C, 0xFFA07C3A, 0xFF4A3414},
            STEEL = {0xFFE0DBD2, 0xFF8E8880, 0xFF34302C}, IRON = {0xFF8C8680, 0xFF4E4944, 0xFF1A1716},
            SILVER = {0xFFF0EEE8, 0xFFA8A49C, 0xFF4A4640}, WOOD = {0xFF7A5636, 0xFF4E3420, 0xFF22150C},
            LEATHER = {0xFF5E4230, 0xFF38261A, 0xFF160E09};

    private static int k(int color) { return ((Math.round((color >>> 24) * al)) << 24) | (color & 0x00FFFFFF); }

    private static void flat(int color) { p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(k(color)); }

    /** A lit fill across the path's own box: light at the upper left, dark at the lower right. */
    private static void lit(Path path, int[] m) {
        path.computeBounds(box, true);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom, new int[]{k(m[0]), k(m[1]), k(m[2])}, new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
    }

    /** The same, lit along one direction (for a moulding or a blade's ground face). */
    private static void lit(Path path, int[] m, float x0, float y0, float x1, float y1) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(x0, y0, x1, y1, new int[]{k(m[0]), k(m[1]), k(m[2])}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
    }

    /** A bevel along the path's edge: bright where it faces the lamp, dark where it turns away. */
    private static void bevel(Path path, float w) {
        path.computeBounds(box, true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom, new int[]{k(0xB3FFFFFF), k(0x00FFFFFF), k(0xA6000000)}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.save();
        c.clipPath(path);
        c.drawPath(path, p);
        c.restore();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
    }

    /** A soft shadow on the cloth: the outline laid several times, each a little further and fainter. */
    private static void shadow(Path path, float reach) {
        flat(0x1C000000);
        for (int i = 1; i <= 7; i++) {
            c.save();
            c.translate(reach * 0.55f * i / 7f, reach * i / 7f);
            c.drawPath(path, p);
            c.restore();
        }
    }

    /** Pits and scratches inside the path: what years in the field do to metal. */
    private static void wear(Path path, Random r, int pits, int scratches) {
        path.computeBounds(box, true);
        c.save();
        c.clipPath(path);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < pits; i++) {
            p.setColor(k(r.nextBoolean() ? 0x40000000 : 0x26FFFFFF));
            c.drawCircle(box.left + r.nextFloat() * box.width(), box.top + r.nextFloat() * box.height(), 0.003f + r.nextFloat() * 0.009f, p);
        }
        p.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < scratches; i++) {
            float x = box.left + r.nextFloat() * box.width(), y = box.top + r.nextFloat() * box.height(), len = 0.04f + r.nextFloat() * 0.3f, g = -0.9f + r.nextFloat() * 1.1f;
            p.setStrokeWidth(0.002f + r.nextFloat() * 0.004f);
            p.setColor(k(r.nextBoolean() ? 0x3DFFFFFF : 0x47000000));
            c.drawLine(x, y, x + (float) Math.cos(g) * len, y + (float) Math.sin(g) * len, p);
        }
        p.setStyle(Paint.Style.FILL);
        c.restore();
    }

    /** The lamp's light crossing the thing: a soft band that travels over it every few seconds. */
    private static void gloss(Path path, float strength) {
        path.computeBounds(box, true);
        float f = Ui.still() ? 0.35f : (time * 0.16f) % 1.6f - 0.3f;
        float x = box.left + box.width() * f;
        c.save();
        c.clipPath(path);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(x - 0.22f, box.top, x + 0.22f, box.bottom, new int[]{0x00FFFFFF, k(((int) (strength * 255) << 24) | 0xFFFFFF), 0x00FFFFFF}, new float[]{0.25f, 0.5f, 0.75f}, Shader.TileMode.CLAMP));
        c.drawRect(box, p);
        p.setShader(null);
        c.restore();
    }

    private static void line(float x0, float y0, float x1, float y1, float w, int color) {
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setColor(k(color));
        c.drawLine(x0, y0, x1, y1, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void ring(float x, float y, float r, float w, int color) {
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setColor(k(color));
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** A raised stud or rivet: a lit dome with its own small shadow. */
    private static void stud(float x, float y, float r, int[] m) {
        flat(0x66000000);
        c.drawCircle(x + r * 0.3f, y + r * 0.4f, r * 1.05f, p);
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.5f, new int[]{k(m[0]), k(m[1]), k(m[2])}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
        p.setShader(null);
    }

    /** An eight-toothed cog (the Coalition's mark) as a path about a point. */
    private static void cog(Path out, float x, float y, float r) {
        out.rewind();
        for (int i = 0; i < 8; i++) {
            double base = Math.toRadians(i * 45 - 90);
            double[] ang = {-22.5, -15.5, -13.0, 13.0, 15.5, 22.5};
            float[] rad = {0.80f, 0.80f, 1f, 1f, 0.80f, 0.80f};
            for (int j = 0; j < ang.length; j++) {
                double g = base + Math.toRadians(ang[j]);
                float px = x + (float) Math.cos(g) * rad[j] * r, py = y + (float) Math.sin(g) * rad[j] * r;
                if (i == 0 && j == 0) out.moveTo(px, py); else out.lineTo(px, py);
            }
        }
        out.close();
    }

    private static void star(Path out, float x, float y, float r, int points, float inner) {
        out.rewind();
        for (int i = 0; i < points * 2; i++) {
            double g = Math.toRadians(i * 180.0 / points - 90);
            float rr = i % 2 == 0 ? r : r * inner;
            float px = x + (float) Math.cos(g) * rr, py = y + (float) Math.sin(g) * rr;
            if (i == 0) out.moveTo(px, py); else out.lineTo(px, py);
        }
        out.close();
    }

    /** Draws one object. alpha fades it in; t is seconds, for the travelling light. */
    static void draw(Canvas canvas, Paint paint, Paint textPaint, String shape, float alpha, float t, long seed) {
        c = canvas; p = paint; tx = textPaint; al = alpha; time = t;
        Random r = new Random(seed);
        p.setPathEffect(null);
        switch (shape) {
            case "ring": ringOf(r); break;
            case "blade": blade(r); break;
            case "hammer": hammer(r); break;
            case "medal": medals(r); break;
            case "coins": tokens(r); break;
            case "notes": notes(r); break;
            default: painting(r); break;
        }
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setPathEffect(null);
    }

    // ---- A championship ring: a heavy band, shoulders, a stepped crest and a faceted stone ----

    private static void octagon(Path out, float x, float y, float hw, float hh, float chamfer) {
        out.rewind();
        out.moveTo(x - hw + chamfer, y - hh); out.lineTo(x + hw - chamfer, y - hh); out.lineTo(x + hw, y - hh + chamfer); out.lineTo(x + hw, y + hh - chamfer);
        out.lineTo(x + hw - chamfer, y + hh); out.lineTo(x - hw + chamfer, y + hh); out.lineTo(x - hw, y + hh - chamfer); out.lineTo(x - hw, y - hh + chamfer);
        out.close();
    }

    private static void ringOf(Random r) {
        // The band, seen a little from above: thicker toward the viewer.
        s1.rewind(); s1.addOval(-0.60f, -0.30f, 0.60f, 0.92f, Path.Direction.CW);
        cut.rewind(); cut.addOval(-0.40f, -0.20f, 0.40f, 0.66f, Path.Direction.CW);
        c.save(); c.clipOutPath(cut);
        shadow(s1, 0.11f);
        lit(s1, GOLD);
        // The inside of the band, in shade, showing at the far rim.
        flat(0x8C3A2608);
        c.drawOval(-0.47f, -0.27f, 0.47f, 0.60f, p);
        ring(0, 0.31f, 0.56f, 0.012f, 0x66FFF2C8);
        wear(s1, r, 60, 16);
        gloss(s1, 0.30f);
        c.restore();
        // The band's own lip round the hole.
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.018f); p.setShader(null); p.setColor(k(0xB3FFF2C8));
        c.drawArc(-0.40f, -0.20f, 0.40f, 0.66f, 20f, 140f, false, p);
        p.setColor(k(0x99301E06));
        c.drawArc(-0.40f, -0.20f, 0.40f, 0.66f, 200f, 140f, false, p);
        p.setStyle(Paint.Style.FILL);
        // Shoulders: where the band swells to carry the crest, each with a sunk panel and a star.
        for (int side = -1; side <= 1; side += 2) {
            s2.rewind();
            s2.moveTo(side * 0.36f, -0.36f); s2.lineTo(side * 0.64f, -0.16f); s2.lineTo(side * 0.60f, 0.20f); s2.lineTo(side * 0.40f, 0.10f); s2.lineTo(side * 0.30f, -0.20f); s2.close();
            lit(s2, side < 0 ? GOLD : BRASS);
            bevel(s2, 0.03f);
            s3.rewind();
            s3.moveTo(side * 0.40f, -0.24f); s3.lineTo(side * 0.57f, -0.12f); s3.lineTo(side * 0.54f, 0.08f); s3.lineTo(side * 0.44f, 0.02f); s3.lineTo(side * 0.37f, -0.15f); s3.close();
            flat(0x66301E06); c.drawPath(s3, p);
            star(cut, side * 0.47f, -0.07f, 0.055f, 5, 0.42f);
            flat(0xE6F3DC9A); c.drawPath(cut, p);
        }
        // The crest: three steps up to the stone, each catching the lamp on its own edge.
        float cy = -0.56f;
        octagon(s1, 0, cy, 0.56f, 0.36f, 0.13f);
        shadow(s1, 0.07f);
        lit(s1, GOLD); bevel(s1, 0.04f);
        // Beading round the crest.
        for (int i = 0; i < 30; i++) {
            double g = i / 30.0 * Math.PI * 2;
            stud((float) Math.cos(g) * 0.475f, cy + (float) Math.sin(g) * 0.285f, 0.016f, GOLD);
        }
        octagon(s2, 0, cy, 0.40f, 0.235f, 0.10f);
        lit(s2, BRASS, 0.4f, cy + 0.24f, -0.4f, cy - 0.24f); bevel(s2, 0.03f);
        // The stone: a table and eight facets, deep red, with a spark where the lamp strikes it.
        octagon(s3, 0, cy, 0.31f, 0.17f, 0.08f);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(-0.3f, cy - 0.17f, 0.3f, cy + 0.17f, new int[]{k(0xFFB01826), k(0xFF5E0A12), k(0xFF24040A)}, null, Shader.TileMode.CLAMP));
        c.drawPath(s3, p);
        p.setShader(null);
        float[][] corner = {{-0.23f, -0.17f}, {0.23f, -0.17f}, {0.31f, -0.09f}, {0.31f, 0.09f}, {0.23f, 0.17f}, {-0.23f, 0.17f}, {-0.31f, 0.09f}, {-0.31f, -0.09f}};
        float[][] table = {{-0.13f, -0.08f}, {0.13f, -0.08f}, {0.17f, -0.04f}, {0.17f, 0.04f}, {0.13f, 0.08f}, {-0.13f, 0.08f}, {-0.17f, 0.04f}, {-0.17f, -0.04f}};
        int[] facet = {0x59FF8A96, 0x33FF6070, 0x14000000, 0x40000000, 0x59000000, 0x33000000, 0x1AFF6070, 0x40FF8A96};
        for (int i = 0; i < 8; i++) {
            int j = (i + 1) % 8;
            cut.rewind();
            cut.moveTo(corner[i][0], cy + corner[i][1]); cut.lineTo(corner[j][0], cy + corner[j][1]); cut.lineTo(table[j][0], cy + table[j][1]); cut.lineTo(table[i][0], cy + table[i][1]); cut.close();
            flat(facet[i]); c.drawPath(cut, p);
            line(corner[i][0], cy + corner[i][1], table[i][0], cy + table[i][1], 0.004f, 0x40FFFFFF);
        }
        flat(0x26FFFFFF); c.drawRect(-0.13f, cy - 0.08f, 0.02f, cy - 0.02f, p);
        star(cut, -0.11f, cy - 0.07f, 0.07f, 4, 0.12f);
        flat(0xE6FFFFFF); c.drawPath(cut, p);
        gloss(s3, 0.35f);
        // Four claws holding it.
        for (int i = 0; i < 4; i++) stud((i % 2 == 0 ? -1 : 1) * 0.27f, cy + (i < 2 ? -1 : 1) * 0.135f, 0.028f, GOLD);
    }

    // ---- A bayonet: ground blade with a fuller and a sawback, cross-guard with muzzle ring, riveted grip ----

    private static void blade(Random r) {
        c.rotate(-36f);
        c.translate(-0.06f, 0f);
        // Whole outline first, for the shadow.
        s1.rewind();
        s1.moveTo(-0.22f, -0.085f); s1.lineTo(0.70f, -0.085f); s1.quadTo(0.92f, -0.07f, 1.06f, 0.035f); s1.lineTo(0.78f, 0.085f); s1.lineTo(-0.22f, 0.085f); s1.close();
        s2.rewind(); s2.addRoundRect(-0.98f, -0.085f, -0.26f, 0.085f, 0.04f, 0.04f, Path.Direction.CW);
        shadow(s1, 0.07f); shadow(s2, 0.07f);
        // The blade in two ground faces meeting on a ridge: the upper catches the lamp, the lower turns from it.
        s3.rewind(); s3.moveTo(-0.22f, -0.085f); s3.lineTo(0.70f, -0.085f); s3.quadTo(0.92f, -0.07f, 1.06f, 0.035f); s3.lineTo(-0.22f, 0.012f); s3.close();
        lit(s3, STEEL, 0, -0.09f, 0, 0.03f);
        cut.rewind(); cut.moveTo(-0.22f, 0.012f); cut.lineTo(1.06f, 0.035f); cut.lineTo(0.78f, 0.085f); cut.lineTo(-0.22f, 0.085f); cut.close();
        lit(cut, new int[]{0xFF8E8880, 0xFF5E5A54, 0xFF2A2724}, 0, 0.01f, 0, 0.09f);
        line(-0.22f, 0.012f, 1.06f, 0.035f, 0.006f, 0x80FFFFFF);                                   // the ridge
        line(0.40f, 0.085f, 0.78f, 0.085f, 0.005f, 0xB3FFFFFF);                                    // the honed edge
        // The fuller: a groove along the upper face, dark in its floor and bright on its far wall.
        cut.rewind(); cut.addRoundRect(-0.14f, -0.058f, 0.62f, -0.026f, 0.016f, 0.016f, Path.Direction.CW);
        flat(0x8C000000); c.drawPath(cut, p);
        line(-0.13f, -0.027f, 0.61f, -0.027f, 0.004f, 0x99FFFFFF);
        // A sawback near the guard.
        flat(0xFF1A1716);
        for (int i = 0; i < 9; i++) { float x = -0.16f + i * 0.045f; cut.rewind(); cut.moveTo(x, -0.085f); cut.lineTo(x + 0.022f, -0.058f); cut.lineTo(x + 0.045f, -0.085f); cut.close(); c.drawPath(cut, p); }
        // The maker's stamp on the ricasso, and the years on the steel.
        flat(0x66000000);
        c.drawRect(-0.18f, 0.030f, -0.08f, 0.038f, p); c.drawRect(-0.18f, 0.048f, -0.11f, 0.056f, p);
        wear(s1, r, 70, 30);
        // Dried blood toward the point.
        c.save(); c.clipPath(s1);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(0.80f, 0.02f, 0.26f, new int[]{k(0xB34A0C10), k(0x664A0C10), 0x004A0C10}, null, Shader.TileMode.CLAMP));
        c.drawCircle(0.80f, 0.02f, 0.26f, p); p.setShader(null);
        c.restore();
        gloss(s1, 0.42f);
        // The cross-guard, with its ring for the muzzle.
        s3.rewind(); s3.addRoundRect(-0.275f, -0.24f, -0.215f, 0.20f, 0.02f, 0.02f, Path.Direction.CW);
        shadow(s3, 0.05f); lit(s3, STEEL); bevel(s3, 0.016f);
        cut.rewind(); cut.addCircle(-0.245f, -0.31f, 0.055f, Path.Direction.CW);
        c.save(); c.clipOutPath(cut);
        s3.rewind(); s3.addCircle(-0.245f, -0.31f, 0.095f, Path.Direction.CW);
        shadow(s3, 0.05f); lit(s3, STEEL); bevel(s3, 0.02f);
        c.restore();
        ring(-0.245f, -0.31f, 0.055f, 0.01f, 0x80000000);
        // The grip: two wooden scales, grained, held by three rivets; a steel pommel with a latch.
        lit(s2, WOOD, 0, -0.09f, 0, 0.09f);
        c.save(); c.clipPath(s2);
        for (int i = 0; i < 26; i++) {
            float y = -0.085f + r.nextFloat() * 0.17f;
            line(-0.98f, y, -0.26f, y + (r.nextFloat() - 0.5f) * 0.03f, 0.003f + r.nextFloat() * 0.004f, r.nextBoolean() ? 0x33000000 : 0x1FFFD9A8);
        }
        c.restore();
        bevel(s2, 0.022f);
        for (float x : new float[]{-0.84f, -0.62f, -0.40f}) stud(x, 0f, 0.026f, BRASS);
        s3.rewind(); s3.addRoundRect(-1.08f, -0.10f, -0.95f, 0.10f, 0.03f, 0.03f, Path.Direction.CW);
        shadow(s3, 0.05f); lit(s3, STEEL); bevel(s3, 0.02f);
        flat(0xB3000000); c.drawRoundRect(-1.05f, -0.025f, -0.99f, 0.025f, 0.01f, 0.01f, p);
    }

    // ---- A Locust hammer: crude dark iron, a striking face and a beak, banded and spiked, on a bound haft ----

    private static void hammer(Random r) {
        c.rotate(26f);
        c.translate(0f, 0.04f);
        // The haft: bone-pale wood, lashed with hide for the grip, an iron spike at its foot.
        s2.rewind(); s2.moveTo(-0.055f, -0.50f); s2.lineTo(0.055f, -0.50f); s2.lineTo(0.07f, 0.92f); s2.lineTo(-0.07f, 0.92f); s2.close();
        shadow(s2, 0.08f);
        lit(s2, new int[]{0xFF8E7A5E, 0xFF5E4C36, 0xFF2A2016}, -0.07f, 0, 0.07f, 0);
        c.save(); c.clipPath(s2);
        for (int i = 0; i < 18; i++) { float x = -0.07f + r.nextFloat() * 0.14f; line(x, -0.5f, x + (r.nextFloat() - 0.5f) * 0.03f, 0.92f, 0.004f, 0x29000000); }
        // The lashing: hide strips crossing, each with a lit edge.
        for (int i = 0; i < 11; i++) {
            float y = 0.26f + i * 0.058f;
            cut.rewind(); cut.moveTo(-0.08f, y); cut.lineTo(0.08f, y + 0.03f); cut.lineTo(0.08f, y + 0.07f); cut.lineTo(-0.08f, y + 0.04f); cut.close();
            lit(cut, LEATHER, -0.08f, y, 0.08f, y + 0.07f);
            line(-0.08f, y, 0.08f, y + 0.03f, 0.005f, 0x40FFD9A8);
        }
        c.restore();
        bevel(s2, 0.02f);
        s3.rewind(); s3.moveTo(-0.075f, 0.90f); s3.lineTo(0.075f, 0.90f); s3.lineTo(0.05f, 0.98f); s3.lineTo(0f, 1.10f); s3.lineTo(-0.05f, 0.98f); s3.close();
        shadow(s3, 0.05f); lit(s3, IRON); bevel(s3, 0.018f);
        // The head: a block with a broad striking face on one side and a hooked beak on the other, spiked above.
        s1.rewind();
        s1.moveTo(-0.62f, -0.92f); s1.lineTo(-0.30f, -0.96f); s1.lineTo(-0.20f, -1.10f); s1.lineTo(-0.10f, -0.94f); s1.lineTo(0.10f, -0.94f); s1.lineTo(0.20f, -1.10f); s1.lineTo(0.30f, -0.92f);
        s1.lineTo(0.52f, -0.86f); s1.quadTo(0.86f, -0.76f, 0.98f, -0.40f); s1.quadTo(0.76f, -0.58f, 0.50f, -0.50f);
        s1.lineTo(0.30f, -0.36f); s1.lineTo(-0.34f, -0.36f); s1.lineTo(-0.62f, -0.30f); s1.lineTo(-0.72f, -0.46f); s1.lineTo(-0.70f, -0.78f); s1.close();
        shadow(s1, 0.11f);
        lit(s1, IRON);
        c.save(); c.clipPath(s1);
        // Forged faces: a lighter plane on top, a darker one beneath, and the dished striking face.
        cut.rewind(); cut.moveTo(-0.72f, -0.96f); cut.lineTo(0.98f, -0.96f); cut.lineTo(0.98f, -0.70f); cut.lineTo(-0.72f, -0.74f); cut.close();
        flat(0x26FFFFFF); c.drawPath(cut, p);
        cut.rewind(); cut.moveTo(-0.72f, -0.50f); cut.lineTo(0.98f, -0.54f); cut.lineTo(0.98f, -0.20f); cut.lineTo(-0.72f, -0.20f); cut.close();
        flat(0x40000000); c.drawPath(cut, p);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(-0.66f, -0.62f, 0.26f, new int[]{k(0x66000000), 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawCircle(-0.66f, -0.62f, 0.26f, p); p.setShader(null);
        // Rust, in blooms, where the scale has gone.
        for (int i = 0; i < 9; i++) {
            float x = -0.6f + r.nextFloat() * 1.4f, y = -0.95f + r.nextFloat() * 0.6f, rr = 0.06f + r.nextFloat() * 0.14f;
            p.setColor(0xFF000000); p.setShader(new RadialGradient(x, y, rr, new int[]{k(0x8C8A3E14), k(0x4D6E2E10), 0x006E2E10}, null, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, rr, p); p.setShader(null);
        }
        c.restore();
        wear(s1, r, 150, 26);
        bevel(s1, 0.035f);
        // Two iron bands shrunk onto the head, studded.
        for (float x : new float[]{-0.26f, 0.20f}) {
            s3.rewind(); s3.addRect(x, -0.955f, x + 0.085f, -0.355f, Path.Direction.CW);
            lit(s3, new int[]{0xFF6E6862, 0xFF3A3632, 0xFF12100F}, x, 0, x + 0.085f, 0);
            bevel(s3, 0.012f);
            for (float y = -0.88f; y < -0.40f; y += 0.15f) stud(x + 0.042f, y, 0.022f, IRON);
        }
        // The socket where the haft passes through, wedged.
        s3.rewind(); s3.addRoundRect(-0.11f, -0.70f, 0.11f, -0.52f, 0.03f, 0.03f, Path.Direction.CW);
        flat(0xCC0C0A09); c.drawPath(s3, p);
        flat(0xFF5E4C36); c.drawRoundRect(-0.075f, -0.68f, 0.075f, -0.54f, 0.02f, 0.02f, p);
        line(-0.02f, -0.68f, 0.02f, -0.54f, 0.012f, 0xFF2A2016);
        // Old blood on the beak.
        c.save(); c.clipPath(s1);
        p.setColor(0xFF000000); p.setShader(new RadialGradient(0.78f, -0.62f, 0.3f, new int[]{k(0xC24A0C10), k(0x664A0C10), 0x004A0C10}, null, Shader.TileMode.CLAMP));
        c.drawCircle(0.78f, -0.62f, 0.3f, p); p.setShader(null);
        c.restore();
        gloss(s1, 0.22f);
    }

    // ---- Medals in their case: a hinged box lined with velvet, ribbons with their bars, a cog and a cross ----

    private static void medals(Random r) {
        // The case: leather-covered, its lid thrown back out of view; a brass edge and a velvet bed.
        s1.rewind(); s1.addRoundRect(-0.92f, -0.98f, 0.92f, 0.98f, 0.06f, 0.06f, Path.Direction.CW);
        shadow(s1, 0.10f);
        lit(s1, LEATHER); bevel(s1, 0.03f);
        wear(s1, r, 120, 10);
        s2.rewind(); s2.addRoundRect(-0.84f, -0.90f, 0.84f, 0.90f, 0.04f, 0.04f, Path.Direction.CW);
        lit(s2, BRASS); bevel(s2, 0.014f);
        s3.rewind(); s3.addRoundRect(-0.80f, -0.86f, 0.80f, 0.86f, 0.03f, 0.03f, Path.Direction.CW);
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(-0.25f, -0.35f, 1.5f, new int[]{k(0xFF8A1A26), k(0xFF4E0C16), k(0xFF1E0408)}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(s3, p); p.setShader(null);
        // The nap of the velvet, and the shade the case's wall throws onto it.
        c.save(); c.clipPath(s3);
        for (int i = 0; i < 260; i++) {
            float x = -0.8f + r.nextFloat() * 1.6f, y = -0.86f + r.nextFloat() * 1.72f;
            line(x, y, x + 0.02f, y + 0.012f, 0.004f, r.nextBoolean() ? 0x1FFF8A96 : 0x26000000);
        }
        p.setColor(0xFF000000); p.setShader(new LinearGradient(-0.8f, -0.86f, -0.62f, -0.66f, k(0x8C000000), 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(-0.8f, -0.86f, 0.8f, 0.86f, p); p.setShader(null);
        c.restore();
        for (int i = 0; i < 2; i++) {
            float mx = i == 0 ? -0.38f : 0.38f;
            c.save();
            c.translate(mx, 0.02f); c.rotate(i == 0 ? -4f : 5f);
            // The bar it pins on by.
            s1.rewind(); s1.addRoundRect(-0.22f, -0.74f, 0.22f, -0.66f, 0.02f, 0.02f, Path.Direction.CW);
            shadow(s1, 0.04f); lit(s1, i == 0 ? GOLD : SILVER); bevel(s1, 0.012f);
            // The ribbon: folded to a point, striped, shaded across its drape.
            s2.rewind(); s2.moveTo(-0.19f, -0.68f); s2.lineTo(0.19f, -0.68f); s2.lineTo(0.19f, -0.16f); s2.lineTo(0f, -0.02f); s2.lineTo(-0.19f, -0.16f); s2.close();
            shadow(s2, 0.05f);
            flat(i == 0 ? 0xFF8A1A22 : 0xFF22386A); c.drawPath(s2, p);
            c.save(); c.clipPath(s2);
            if (i == 0) { flat(0xFFE6DCC4); c.drawRect(-0.055f, -0.7f, 0.055f, 0f, p); flat(0xFF1A1A1A); c.drawRect(-0.015f, -0.7f, 0.015f, 0f, p); }
            else { flat(0xFFE6DCC4); c.drawRect(-0.15f, -0.7f, -0.10f, 0f, p); c.drawRect(0.10f, -0.7f, 0.15f, 0f, p); flat(0xFFB98D38); c.drawRect(-0.025f, -0.7f, 0.025f, 0f, p); }
            for (float x = -0.19f; x < 0.19f; x += 0.012f) line(x, -0.68f, x, 0f, 0.003f, 0x1A000000);                 // the weave
            p.setColor(0xFF000000); p.setShader(new LinearGradient(-0.19f, 0, 0.19f, 0, new int[]{k(0x40FFFFFF), 0x00000000, k(0x59000000)}, null, Shader.TileMode.CLAMP));
            c.drawRect(-0.2f, -0.7f, 0.2f, 0f, p); p.setShader(null);
            c.restore();
            // The loop it hangs from.
            ring(0, 0.0f, 0.035f, 0.016f, i == 0 ? 0xFFB98D38 : 0xFFA8A49C);
            if (i == 0) {
                // A cog in gold, the Coalition's own shape, with a raised star on a sunk field.
                cog(s1, 0, 0.34f, 0.32f);
                shadow(s1, 0.07f); lit(s1, GOLD); bevel(s1, 0.03f); wear(s1, r, 40, 10);
                s3.rewind(); s3.addCircle(0, 0.34f, 0.205f, Path.Direction.CW);
                lit(s3, BRASS, 0.2f, 0.54f, -0.2f, 0.14f);
                ring(0, 0.34f, 0.205f, 0.012f, 0x99301E06);
                for (int k2 = 0; k2 < 24; k2++) { double g = k2 / 24.0 * Math.PI * 2; stud((float) Math.cos(g) * 0.175f, 0.34f + (float) Math.sin(g) * 0.175f, 0.009f, GOLD); }
                star(cut, 0.012f, 0.352f, 0.125f, 5, 0.42f); flat(0x8C301E06); c.drawPath(cut, p);
                star(cut, 0, 0.34f, 0.125f, 5, 0.42f); lit(cut, GOLD);
                gloss(s1, 0.34f);
            } else {
                // A cross in silver with flared arms, a wreathed disc at its heart.
                s1.rewind();
                float o = 0.34f;
                s1.moveTo(-0.07f, o - 0.07f); s1.lineTo(-0.13f, o - 0.33f); s1.lineTo(0.13f, o - 0.33f); s1.lineTo(0.07f, o - 0.07f);
                s1.lineTo(0.33f, o - 0.13f); s1.lineTo(0.33f, o + 0.13f); s1.lineTo(0.07f, o + 0.07f);
                s1.lineTo(0.13f, o + 0.33f); s1.lineTo(-0.13f, o + 0.33f); s1.lineTo(-0.07f, o + 0.07f);
                s1.lineTo(-0.33f, o + 0.13f); s1.lineTo(-0.33f, o - 0.13f); s1.close();
                shadow(s1, 0.07f); lit(s1, SILVER); bevel(s1, 0.028f); wear(s1, r, 40, 12);
                s3.rewind(); s3.addCircle(0, o, 0.135f, Path.Direction.CW);
                lit(s3, STEEL, 0.13f, o + 0.13f, -0.13f, o - 0.13f); bevel(s3, 0.014f);
                for (int k2 = 0; k2 < 18; k2++) { double g = k2 / 18.0 * Math.PI * 2; stud((float) Math.cos(g) * 0.105f, o + (float) Math.sin(g) * 0.105f, 0.011f, SILVER); }
                cog(cut, 0, o, 0.065f); lit(cut, SILVER);
                gloss(s1, 0.4f);
            }
            c.restore();
        }
    }

    // ---- Tollbooth tokens: brass, thick, pierced, lettered round the rim, spilled in a heap ----

    private static void tokens(Random r) {
        float[][] at = {{-0.50f, 0.34f, 12f}, {0.12f, 0.50f, -30f}, {0.56f, 0.10f, 70f}, {-0.10f, -0.06f, 160f}, {0.36f, -0.50f, -80f}, {-0.52f, -0.42f, 40f}, {-0.02f, -0.62f, 110f}};
        for (int i = 0; i < at.length; i++) {
            c.save();
            c.translate(at[i][0], at[i][1]);
            float rad = 0.27f;
            s1.rewind(); s1.addCircle(0, 0, rad, Path.Direction.CW);
            s2.rewind(); s2.addCircle(0, 0.035f, rad, Path.Direction.CW);                     // its thickness, seen below the face
            // Pierced with a three-sided hole: the cloth shows through.
            c.rotate(at[i][2]);
            cut.rewind(); cut.moveTo(0, -0.085f); cut.lineTo(0.074f, 0.043f); cut.lineTo(-0.074f, 0.043f); cut.close();
            c.rotate(-at[i][2]);
            c.save();
            c.rotate(at[i][2]); c.clipOutPath(cut); c.rotate(-at[i][2]);
            shadow(s2, 0.06f);
            lit(s2, new int[]{0xFF8A6A2C, 0xFF5E4418, 0xFF2A1C08});
            for (int k2 = 0; k2 < 40; k2++) { double g = Math.toRadians(20 + k2 * 3.5); line((float) Math.cos(g) * rad, 0.035f + (float) Math.sin(g) * rad - 0.03f, (float) Math.cos(g) * rad, 0.035f + (float) Math.sin(g) * rad, 0.006f, 0x40000000); }   // the milled edge
            lit(s1, BRASS);
            ring(0, 0, rad - 0.02f, 0.03f, 0x40FFF2C8);
            ring(0, 0, rad - 0.045f, 0.008f, 0x80301E06);
            ring(0, 0, 0.115f, 0.008f, 0x80301E06);
            // Lettered round the rim, struck in.
            c.rotate(at[i][2]);
            tx.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
            tx.setTextAlign(Paint.Align.LEFT);
            c.save(); c.scale(0.01f, 0.01f);
            arc.rewind(); arc.addArc(-17.5f, -17.5f, 17.5f, 17.5f, 200f, 140f);
            tx.setTextSize(6.2f); tx.setLetterSpacing(0.16f);
            float w1 = tx.measureText("TOLL"), len = (float) (140 / 360.0 * 2 * Math.PI * 17.5);
            tx.setColor(k(0x80FFF2C8)); c.drawTextOnPath("TOLL", arc, (len - w1) / 2f, 0.5f, tx);
            tx.setColor(k(0xE6301E06)); c.drawTextOnPath("TOLL", arc, (len - w1) / 2f, 0f, tx);
            arc.rewind(); arc.addArc(-22.5f, -22.5f, 22.5f, 22.5f, 160f, -140f);
            float w2 = tx.measureText("ONE FARE"), len2 = (float) (140 / 360.0 * 2 * Math.PI * 22.5);
            tx.setColor(k(0x80FFF2C8)); c.drawTextOnPath("ONE FARE", arc, (len2 - w2) / 2f, 0.5f, tx);
            tx.setColor(k(0xE6301E06)); c.drawTextOnPath("ONE FARE", arc, (len2 - w2) / 2f, 0f, tx);
            c.restore();
            c.rotate(-at[i][2]);
            wear(s1, r, 26, 9);
            bevel(s1, 0.028f);
            gloss(s1, 0.36f);
            c.restore();
            // The wall of the hole, in shade on its lamp-ward side.
            c.rotate(at[i][2]);
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.012f); p.setColor(k(0xB3000000));
            c.drawPath(cut, p);
            p.setStyle(Paint.Style.FILL);
            c.restore();
        }
    }

    // ---- A stack of banknotes: engraved borders, a cog where a portrait would be, banded in kraft paper ----

    private static void notes(Random r) {
        c.rotate(-8f);
        for (int i = 0; i < 5; i++) {
            boolean top = i == 4;
            c.save();
            c.translate(-0.07f + i * 0.028f + (top ? 0 : (r.nextFloat() - 0.5f) * 0.06f), 0.18f - i * 0.07f);
            c.rotate(top ? 0 : (r.nextFloat() - 0.5f) * 9f);
            s1.rewind(); s1.addRoundRect(-0.86f, -0.37f, 0.86f, 0.37f, 0.02f, 0.02f, Path.Direction.CW);
            shadow(s1, top ? 0.05f : 0.035f);
            lit(s1, new int[]{0xFFC9D2B8, 0xFF98A688, 0xFF5E6A52});
            if (!top) { bevel(s1, 0.01f); c.restore(); continue; }
            c.save(); c.clipPath(s1);
            // The engraved border: a band of fine lines, then a wave woven through it.
            p.setShader(null); p.setStyle(Paint.Style.STROKE);
            for (int j = 0; j < 5; j++) { p.setStrokeWidth(0.005f); p.setColor(k(0x8C3E4A36)); float in = 0.045f + j * 0.013f; c.drawRoundRect(-0.86f + in, -0.37f + in, 0.86f - in, 0.37f - in, 0.02f, 0.02f, p); }
            cut.rewind();
            for (int j = 0; j <= 160; j++) { float x = -0.78f + j * (1.56f / 160f), y = -0.285f + (float) Math.sin(j * 0.55f) * 0.012f; if (j == 0) cut.moveTo(x, y); else cut.lineTo(x, y); }
            p.setStrokeWidth(0.005f); p.setColor(k(0x993E4A36)); c.drawPath(cut, p);
            c.save(); c.translate(0, 0.57f); c.drawPath(cut, p); c.restore();
            p.setStyle(Paint.Style.FILL);
            // The medallion: rays, an oval, and the Coalition's cog where a face would be.
            for (int j = 0; j < 48; j++) { double g = j / 48.0 * Math.PI * 2; line((float) Math.cos(g) * 0.20f, (float) Math.sin(g) * 0.17f, (float) Math.cos(g) * 0.30f, (float) Math.sin(g) * 0.25f, 0.004f, 0x663E4A36); }
            flat(0xFFB4C0A4); c.drawOval(-0.21f, -0.18f, 0.21f, 0.18f, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.008f); p.setColor(k(0xCC3E4A36)); c.drawOval(-0.21f, -0.18f, 0.21f, 0.18f, p); c.drawOval(-0.185f, -0.155f, 0.185f, 0.155f, p);
            p.setStyle(Paint.Style.FILL);
            cog(cut, 0, 0, 0.115f); flat(0xE63E4A36); c.drawPath(cut, p);
            flat(0xFFB4C0A4); c.drawCircle(0, 0, 0.052f, p);
            // Value in the corners and guilloche rosettes either side.
            tx.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD)); tx.setTextAlign(Paint.Align.CENTER); tx.setLetterSpacing(0f);
            c.save(); c.scale(0.01f, 0.01f); tx.setTextSize(11f); tx.setColor(k(0xE63E4A36));
            for (float[] q : new float[][]{{-68f, -17f}, {68f, -17f}, {-68f, 27f}, {68f, 27f}}) c.drawText("100", q[0], q[1], tx);
            c.restore();
            for (int side = -1; side <= 1; side += 2) for (int j = 0; j < 9; j++) ring(side * 0.50f, 0, 0.03f + j * 0.012f, 0.003f, 0x593E4A36);
            // The paper has been folded and handled.
            for (int j = 0; j < 14; j++) { float x = -0.86f + r.nextFloat() * 1.72f; line(x, -0.37f, x + (r.nextFloat() - 0.5f) * 0.1f, 0.37f, 0.003f, 0x14000000); }
            p.setColor(0xFF000000); p.setShader(new LinearGradient(-0.86f, 0, 0.86f, 0, new int[]{k(0x33FFFFFF), 0x00000000, k(0x40000000)}, null, Shader.TileMode.CLAMP));
            c.drawRect(-0.86f, -0.37f, 0.86f, 0.37f, p); p.setShader(null);
            c.restore();
            bevel(s1, 0.01f);
            // The band round the stack: kraft paper, stamped.
            s2.rewind(); s2.addRect(-0.14f, -0.39f, 0.14f, 0.39f, Path.Direction.CW);
            c.save(); c.translate(0.42f, 0f);
            // Drawn as plain rectangles: the band is a strip of paper, flat, lighter on the side the lamp is on.
            flat(0x59000000); c.drawRect(-0.13f, -0.385f, 0.155f, 0.40f, p);
            flat(0xFFB8925A); c.drawRect(-0.14f, -0.39f, 0.14f, 0.39f, p);
            p.setColor(0xFF000000); p.setShader(new LinearGradient(-0.14f, 0, 0.14f, 0, new int[]{k(0x4DFFFFFF), 0x00000000, k(0x59000000)}, null, Shader.TileMode.CLAMP));
            c.drawRect(-0.14f, -0.39f, 0.14f, 0.39f, p); p.setShader(null);
            for (int j = 0; j < 30; j++) { float y = -0.39f + r.nextFloat() * 0.78f; line(-0.14f, y, 0.14f, y + (r.nextFloat() - 0.5f) * 0.01f, 0.003f, 0x1A000000); }   // the grain of kraft paper
            line(-0.10f, -0.39f, -0.10f, 0.39f, 0.006f, 0x66301E06); line(0.10f, -0.39f, 0.10f, 0.39f, 0.006f, 0x66301E06);
            c.save(); c.rotate(90f); c.scale(0.01f, 0.01f);
            tx.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD)); tx.setTextSize(7.5f); tx.setLetterSpacing(0.2f); tx.setColor(k(0xB37A1A20));
            c.drawText("COUNTED", 0, 3f, tx);
            c.restore();
            c.restore();
            c.restore();
        }
        // The edges of the notes beneath, counted by eye.
        for (int j = 0; j < 9; j++) line(-0.90f, 0.20f + j * 0.022f, -0.60f, 0.24f + j * 0.022f, 0.004f, 0x33000000);
    }

    // ---- A painting: a gilt frame of four mitred mouldings, beaded, round a small landscape in oils ----

    private static void painting(Random r) {
        float ow = 0.98f, oh = 0.78f, iw = 0.74f, ih = 0.54f;
        s1.rewind(); s1.addRect(-ow, -oh, ow, oh, Path.Direction.CW);
        shadow(s1, 0.12f);
        // Each moulding is its own plane: the top takes the lamp, the left a little less, the right and the foot turn away.
        float[][][] side = {
            {{-ow, -oh}, {ow, -oh}, {iw, -ih}, {-iw, -ih}}, {{-ow, -oh}, {-iw, -ih}, {-iw, ih}, {-ow, oh}},
            {{ow, -oh}, {ow, oh}, {iw, ih}, {iw, -ih}}, {{-ow, oh}, {-iw, ih}, {iw, ih}, {ow, oh}}};
        int[][] tone = {{0xFFFBE9B0, 0xFFD2A84C, 0xFF9A7426}, {0xFFE9CF8A, 0xFFB98D38, 0xFF7A5A1E}, {0xFFB08A3A, 0xFF7A5A1E, 0xFF45300E}, {0xFF9A7426, 0xFF5E4418, 0xFF2E1E08}};
        for (int i = 0; i < 4; i++) {
            s2.rewind(); s2.moveTo(side[i][0][0], side[i][0][1]);
            for (int j = 1; j < 4; j++) s2.lineTo(side[i][j][0], side[i][j][1]);
            s2.close();
            boolean horizontal = i == 0 || i == 3;
            if (horizontal) lit(s2, tone[i], 0, i == 0 ? -oh : ih, 0, i == 0 ? -ih : oh); else lit(s2, tone[i], i == 1 ? -ow : iw, 0, i == 1 ? -iw : ow, 0);
            // The moulding's profile: a hollow and a round, as lines along it.
            c.save(); c.clipPath(s2);
            for (int j = 0; j < 4; j++) {
                float f = 0.2f + j * 0.2f, x = ow - (ow - iw) * f, y = oh - (oh - ih) * f;
                int tint = j % 2 == 0 ? 0x4DFFFFFF : 0x59000000;
                p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.012f); p.setColor(k(tint));
                c.drawRect(-x, -y, x, y, p);
                p.setStyle(Paint.Style.FILL);
            }
            c.restore();
        }
        // The mitres, and gesso showing where the gilding has chipped at the corners.
        for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
            line(sx * ow, sy * oh, sx * iw, sy * ih, 0.006f, 0x80301E06);
            flat(0xCCE6DCC4); c.drawCircle(sx * (ow - 0.03f), sy * (oh - 0.03f), 0.018f + r.nextFloat() * 0.012f, p);
            // A carved leaf at each corner.
            c.save(); c.translate(sx * (ow + iw) / 2f, sy * (oh + ih) / 2f); c.rotate(sx * sy > 0 ? 45f : -45f);
            cut.rewind(); cut.moveTo(0, -0.10f); cut.quadTo(0.07f, 0f, 0, 0.10f); cut.quadTo(-0.07f, 0f, 0, -0.10f); cut.close();
            lit(cut, GOLD); bevel(cut, 0.012f); line(0, -0.08f, 0, 0.08f, 0.005f, 0x80301E06);
            c.restore();
        }
        // Beading along the sight edge.
        for (float x = -iw + 0.03f; x < iw; x += 0.055f) { stud(x, -ih - 0.028f, 0.014f, GOLD); stud(x, ih + 0.028f, 0.014f, BRASS); }
        for (float y = -ih + 0.03f; y < ih; y += 0.055f) { stud(-iw - 0.028f, y, 0.014f, GOLD); stud(iw + 0.028f, y, 0.014f, BRASS); }
        wear(s1, r, 90, 14);
        // The canvas: evening over a walled city on a plateau, as someone remembered it.
        s3.rewind(); s3.addRect(-iw, -ih, iw, ih, Path.Direction.CW);
        c.save(); c.clipPath(s3);
        p.setColor(0xFF000000);
        p.setShader(new LinearGradient(0, -ih, 0, ih * 0.3f, new int[]{k(0xFF2E3E5A), k(0xFF8A7A8A), k(0xFFE8B070), k(0xFFF2D49A)}, new float[]{0f, 0.45f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(-iw, -ih, iw, ih, p);
        p.setShader(new RadialGradient(0.22f, 0.10f, 0.5f, new int[]{k(0xE6FFF0C0), k(0x59FFC880), 0x00FFC880}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(0.22f, 0.10f, 0.5f, p); p.setShader(null);
        // Clouds, in long strokes.
        for (int i = 0; i < 9; i++) { float y = -ih + 0.06f + r.nextFloat() * 0.34f, x = -iw + r.nextFloat() * 1.3f; flat(i % 2 == 0 ? 0x33FFE2C0 : 0x2E2E3E5A); c.drawOval(x, y, x + 0.25f + r.nextFloat() * 0.3f, y + 0.03f + r.nextFloat() * 0.03f, p); }
        // Far mountains, the plateau and its city, nearer hills, and trees at the foot.
        cut.rewind(); cut.moveTo(-iw, 0.14f); cut.lineTo(-0.52f, -0.06f); cut.lineTo(-0.34f, 0.04f); cut.lineTo(-0.12f, -0.10f); cut.lineTo(0.10f, 0.06f); cut.lineTo(0.42f, -0.04f); cut.lineTo(iw, 0.12f); cut.lineTo(iw, ih); cut.lineTo(-iw, ih); cut.close();
        flat(0xFF6E6A82); c.drawPath(cut, p);
        cut.rewind(); cut.moveTo(-0.40f, 0.20f); cut.lineTo(-0.36f, 0.10f); cut.lineTo(0.30f, 0.10f); cut.lineTo(0.36f, 0.20f); cut.close();
        flat(0xFF4A4258); c.drawPath(cut, p);
        float[] tower = {-0.30f, 0.05f, -0.24f, 0.10f, -0.16f, 0.14f, -0.08f, 0.06f, 0.0f, 0.20f, 0.07f, 0.09f, 0.15f, 0.13f, 0.22f, 0.07f};
        for (int i = 0; i < tower.length; i += 2) { flat(0xFF3A3448); c.drawRect(tower[i], 0.10f - tower[i + 1], tower[i] + 0.045f, 0.11f, p); flat(0xB3F2D49A); c.drawRect(tower[i] + 0.012f, 0.10f - tower[i + 1] + 0.02f, tower[i] + 0.022f, 0.10f - tower[i + 1] + 0.035f, p); }
        cut.rewind(); cut.moveTo(-iw, 0.26f); cut.quadTo(-0.40f, 0.14f, -0.05f, 0.26f); cut.quadTo(0.34f, 0.36f, iw, 0.20f); cut.lineTo(iw, ih); cut.lineTo(-iw, ih); cut.close();
        flat(0xFF34402E); c.drawPath(cut, p);
        cut.rewind(); cut.moveTo(-iw, 0.40f); cut.quadTo(-0.20f, 0.30f, 0.20f, 0.42f); cut.quadTo(0.50f, 0.48f, iw, 0.38f); cut.lineTo(iw, ih); cut.lineTo(-iw, ih); cut.close();
        flat(0xFF1E2A1C); c.drawPath(cut, p);
        for (int i = 0; i < 7; i++) { float x = -iw + 0.06f + i * 0.045f + r.nextFloat() * 0.02f, hh = 0.10f + r.nextFloat() * 0.10f; cut.rewind(); cut.moveTo(x, 0.46f); cut.lineTo(x + 0.035f, 0.46f - hh); cut.lineTo(x + 0.07f, 0.46f); cut.close(); flat(0xFF121A12); c.drawPath(cut, p); }
        // Brushwork, the cracks of old oil paint, and varnish gone a little yellow.
        for (int i = 0; i < 90; i++) { float x = -iw + r.nextFloat() * iw * 2, y = -ih + r.nextFloat() * ih * 2; line(x, y, x + 0.05f + r.nextFloat() * 0.05f, y + (r.nextFloat() - 0.5f) * 0.02f, 0.006f, r.nextBoolean() ? 0x12FFFFFF : 0x12000000); }
        for (int i = 0; i < 46; i++) {
            float x = -iw + r.nextFloat() * iw * 2, y = -ih + r.nextFloat() * ih * 2;
            cut.rewind(); cut.moveTo(x, y);
            for (int j = 0; j < 4; j++) { x += (r.nextFloat() - 0.5f) * 0.09f; y += (r.nextFloat() - 0.3f) * 0.07f; cut.lineTo(x, y); }
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(0.0025f); p.setColor(k(0x40201810)); c.drawPath(cut, p); p.setStyle(Paint.Style.FILL);
        }
        flat(0x1FB98D38); c.drawRect(-iw, -ih, iw, ih, p);
        // The frame's shade on the canvas, top and left.
        p.setColor(0xFF000000); p.setShader(new LinearGradient(0, -ih, 0, -ih + 0.09f, k(0x8C000000), 0x00000000, Shader.TileMode.CLAMP)); c.drawRect(-iw, -ih, iw, -ih + 0.09f, p);
        p.setShader(new LinearGradient(-iw, 0, -iw + 0.07f, 0, k(0x73000000), 0x00000000, Shader.TileMode.CLAMP)); c.drawRect(-iw, -ih, -iw + 0.07f, ih, p);
        p.setShader(null);
        c.restore();
        gloss(s3, 0.16f);
    }
}
