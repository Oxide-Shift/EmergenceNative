// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Shader;

import java.util.Random;

/**
 * Blood and worn steel, generated on the device at start-up. Nothing here is taken from a game:
 * the splatter is thrown droplets merged through a blur-and-threshold pass, the steel is random scoring.
 */
final class Grit {
    private static Bitmap splatter, smear;
    private static BitmapShader scratches;

    /** A thrown splatter: heavy pool, rays of droplets, runs dripping down. Centre of the bitmap is the impact. */
    /** Frees the generated blood and steel; they are made again the next time something draws them. */
    static void trim() { splatter = null; smear = null; scratches = null; }

    static Bitmap splatter() {
        if (splatter == null) splatter = blood(720, 0x6EA25, false);
        return splatter;
    }

    /** A wide horizontal smear, used behind headings and under the selected item. */
    static Bitmap smear() {
        if (smear == null) smear = blood(512, 0xB100D, true);
        return smear;
    }

    private static Bitmap blood(int s, long seed, boolean wide) {
        Random r = new Random(seed);
        int low = s / 2;
        Bitmap a = Bitmap.createBitmap(low, wide ? low / 4 : low, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(a);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        float h = a.getHeight(), cx = low / 2f, cy = wide ? h / 2f : low * 0.42f;
        if (wide) {
            // Dragged fingers: long overlapping strokes that break up toward the right.
            for (int i = 0; i < 9; i++) {
                float y = h * (0.2f + 0.6f * r.nextFloat()), x = low * 0.04f * r.nextFloat(), w = h * (0.1f + 0.16f * r.nextFloat());
                float end = low * (0.55f + 0.42f * r.nextFloat());
                while (x < end) {
                    float len = low * (0.03f + 0.12f * r.nextFloat());
                    float fade = 1f - x / end;
                    p.setStrokeWidth(w * (0.35f + 0.65f * fade)); p.setStrokeCap(Paint.Cap.ROUND);
                    y += (r.nextFloat() - 0.5f) * h * 0.05f;
                    c.drawLine(x, y, x + len, y, p);
                    x += len + low * 0.035f * r.nextFloat() * (1.6f - fade);
                }
            }
            for (int i = 0; i < 70; i++)
                c.drawCircle(low * r.nextFloat(), h * r.nextFloat(), h * 0.02f * (0.3f + r.nextFloat()), p);
        } else {
            for (int i = 0; i < 22; i++) {
                double an = r.nextFloat() * Math.PI * 2;
                float d = (float) Math.abs(r.nextGaussian()) * low * 0.075f;
                c.drawCircle(cx + (float) Math.cos(an) * d, cy + (float) Math.sin(an) * d * 0.85f, low * (0.03f + 0.07f * r.nextFloat()), p);
            }
            for (int ray = 0; ray < 30; ray++) {
                double an = r.nextFloat() * Math.PI * 2;
                float reach = low * (0.2f + 0.3f * r.nextFloat() * r.nextFloat() + 0.06f * r.nextFloat());
                float d = low * 0.08f, size = low * (0.008f + 0.024f * r.nextFloat() * r.nextFloat());
                while (d < reach) {
                    float t = d / reach, rad = size * (1.15f - t) * (0.5f + r.nextFloat());
                    float x = cx + (float) Math.cos(an) * d, y = cy + (float) Math.sin(an) * d;
                    c.save(); c.rotate((float) Math.toDegrees(an), x, y);
                    c.drawOval(x - rad * (1.4f + 2.2f * t), y - rad, x + rad * (1.4f + 2.2f * t), y + rad, p);
                    c.restore();
                    d += rad * (2.2f + 5f * t * r.nextFloat()) + low * 0.008f;
                    an += (r.nextFloat() - 0.5f) * 0.05f;
                }
            }
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 7; i++) {
                float x = cx + (r.nextFloat() - 0.5f) * low * 0.36f, y = cy + low * 0.02f * r.nextFloat();
                float len = low * (0.12f + 0.4f * r.nextFloat() * r.nextFloat()), w = low * (0.012f + 0.014f * r.nextFloat());
                p.setStrokeWidth(w);
                c.drawLine(x, y, x + (r.nextFloat() - 0.5f) * 3, y + len, p);
                c.drawCircle(x, y + len, w * 0.95f, p);
            }
        }
        // Blur by shrinking and growing, then cut hard edges back out: droplets merge like liquid.
        Bitmap m = Bitmap.createScaledBitmap(a, Math.max(1, a.getWidth() / 3), Math.max(1, a.getHeight() / 3), true);
        Bitmap soft = Bitmap.createScaledBitmap(m, a.getWidth(), a.getHeight(), true);
        Canvas mix = new Canvas(soft);
        Paint half = new Paint(Paint.FILTER_BITMAP_FLAG);
        half.setAlpha(150);
        mix.drawBitmap(a, 0, 0, half); // keep some of the sharp original so thin runs survive the cut
        int ow = wide ? s : s, oh = wide ? s / 4 : s;
        Bitmap out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        Canvas o = new Canvas(out);
        Paint q = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        android.graphics.Rect src = new android.graphics.Rect(0, 0, soft.getWidth(), soft.getHeight());
        android.graphics.Rect dst = new android.graphics.Rect(0, 0, ow, oh);
        int[][] passes = {{0x1E, 0x04, 0x06, 95}, {0x4E, 0x0B, 0x10, 135}, {0x6A, 0x10, 0x17, 205}};
        for (int[] pass : passes) {
            q.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                    0, 0, 0, 0, pass[0], 0, 0, 0, 0, pass[1], 0, 0, 0, 0, pass[2], 0, 0, 0, 9f, -9f * pass[3]})));
            o.drawBitmap(soft, src, dst, q);
        }
        // Fine mist, too small to survive the blur.
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < (wide ? 60 : 420); i++) {
            double an = r.nextFloat() * Math.PI * 2;
            float d = (float) Math.abs(r.nextGaussian()) * s * 0.17f;
            float x = wide ? ow * r.nextFloat() : ow / 2f + (float) Math.cos(an) * d;
            float y = wide ? oh * r.nextFloat() : oh * 0.42f + (float) Math.sin(an) * d;
            dot.setColor(r.nextBoolean() ? 0xE05A0D13 : 0xD02A0608);
            o.drawCircle(x, y, s * (0.0012f + 0.004f * r.nextFloat() * r.nextFloat()), dot);
        }
        a.recycle(); m.recycle(); soft.recycle();
        return out;
    }

    /** Scored, rubbed steel as a repeating tile: mostly transparent, a few bright and dark scratches. */
    static BitmapShader scratches() {
        if (scratches != null) return scratches;
        int s = 384;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Random r = new Random(99);
        for (int i = 0; i < 150; i++) {
            double an = (r.nextFloat() < 0.75f ? -0.32 : 1.15) + (r.nextFloat() - 0.5) * 0.5;
            float x = r.nextFloat() * s, y = r.nextFloat() * s, len = 8 + r.nextFloat() * r.nextFloat() * 190;
            p.setStrokeWidth(0.6f + r.nextFloat() * r.nextFloat() * 1.6f);
            p.setColor(r.nextFloat() < 0.6f ? (int) (10 + r.nextFloat() * 44) << 24 | 0xF3E9D8 : (int) (30 + r.nextFloat() * 80) << 24);
            float ex = x + (float) Math.cos(an) * len, ey = y + (float) Math.sin(an) * len;
            for (int ox = -s; ox <= s; ox += s) for (int oy = -s; oy <= s; oy += s) c.drawLine(x + ox, y + oy, ex + ox, ey + oy, p);
        }
        for (int i = 0; i < 26; i++) { // dents and rubbed patches
            p.setColor((int) (8 + r.nextFloat() * 18) << 24 | (r.nextBoolean() ? 0xF3E9D8 : 0));
            c.drawCircle(r.nextFloat() * s, r.nextFloat() * s, 3 + r.nextFloat() * 22, p);
        }
        scratches = new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        return scratches;
    }

    private Grit() {}
}
