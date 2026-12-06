// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;

/**
 * One achievement's own emblem: a toothed medal whose metal says what it is worth (bronze, steel, gold, and
 * blood-red for the biggest), with a device in the middle that belongs to that achievement alone.
 *
 * The device is the game's own picture for the achievement when the game has provided one, set into the
 * medal like a coin. Until then each achievement gets a sign of its own, chosen and turned by its number, with
 * pips around it, so no two medals on the wall are alike. Locked medals are dull iron; secret ones show a
 * keyhole.
 *
 * It only moves when its card is the one being looked at: the toothed ring turns slowly, light runs round
 * the rim, and the glow behind it breathes. The card drives that, so a wall of fifty costs nothing at rest.
 */
final class Medal extends View {
    private static final String[] SIGNS = {
            "M5 19l14 -14 M19 19l-14 -14 M4 16l4 4 M20 16l-4 4",                    // crossed blades
            "M5 9l7 -5l7 5 M5 14l7 -5l7 5 M5 19l7 -5l7 5",                          // three chevrons
            "M7 5l-2 14 M12 4v16 M17 5l2 14",                                       // talon marks
            "M12 3l8 3v6l-8 9l-8 -9V6z M12 8v8",                                    // shield
            "M12 3l3 6l6 1l-4 5l1 6l-6 -3l-6 3l1 -6l-4 -5l6 -1z",                   // star
            "M12 2v6 M12 16v6 M2 12h6 M16 12h6 M7 12l5 -5l5 5l-5 5z",               // sight
            "M12 3l4 6l-1 3l3 3l-2 5h-8l-2 -5l3 -3l-1 -3z",                         // flame
            "M13 2l-7 11h5l-2 9l9 -13h-6z",                                         // bolt
            "M4 18l-1 -10l5 4l4 -7l4 7l5 -4l-1 10z",                                // crown
            "M7 21V9l-2 -2V4h3v2h2V4h4v2h2V4h3v3l-2 2v12z M11 21v-5h2v5",           // tower
            "M4 7l8 -4l8 4l-8 4z M4 12l8 4l8 -4 M4 17l8 4l8 -4",                    // stacked plates
            "M12 3v18 M5 8l7 -5l7 5 M7 14h10 M9 18h6"};                             // standard
    private static final String KEYHOLE = "M12 5l4 4l-2 3l2 7h-8l2 -7l-2 -3z";

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path ring = new Path(), sign = new Path();
    private final Matrix m = new Matrix();
    private final int id, teeth, metal, deep;
    private final boolean got, secret;
    private final String glyph;
    private final Bitmap picture;
    private float lift, turn, time;
    private Shader coin, rim, glow;

    Medal(Context c, Achievements.Item it, Bitmap picture) {
        super(c);
        id = it.id;
        got = it.at != 0;
        secret = !got && it.secret();
        this.picture = secret ? null : picture;
        // Worth decides the metal.
        int base = it.score > 50 ? 0xFFD23A44 : it.score > 25 ? 0xFFE2B85C : it.score > 10 ? 0xFFC9CED4 : 0xFFC08656;
        metal = got ? base : 0xFF5E5650;
        deep = Ui.mix(metal, 0xFF000000, 0.62f);
        int h = id * 0x9E3779B1;
        teeth = 8 + ((h >>> 8) & 3) * 2;                       // 8, 10, 12 or 14
        glyph = secret ? KEYHOLE : SIGNS[((h >>> 16) & 0x7FFF) % SIGNS.length];
        turn = ((h >>> 4) & 15) * 4f;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** How far its card has lifted (0..1) and the seconds it has been lifted for. Only called while that changes. */
    void hover(float lift, float seconds) {
        if (Math.abs(lift - this.lift) < 0.004f && lift < 0.01f) return;
        this.lift = lift; time = seconds;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float r = Math.min(w, h) / 2f;
        // The toothed ring, built once around the origin.
        ring.rewind();
        float outer = r * 0.96f, inner = r * 0.8f;
        for (int i = 0; i < teeth; i++) {
            double a0 = (i - 0.27) / teeth * Math.PI * 2, a1 = (i + 0.27) / teeth * Math.PI * 2;
            double b0 = (i + 0.38) / teeth * Math.PI * 2, b1 = (i + 0.62) / teeth * Math.PI * 2;
            if (i == 0) ring.moveTo((float) Math.cos(a0) * outer, (float) Math.sin(a0) * outer);
            else ring.lineTo((float) Math.cos(a0) * outer, (float) Math.sin(a0) * outer);
            ring.lineTo((float) Math.cos(a1) * outer, (float) Math.sin(a1) * outer);
            ring.lineTo((float) Math.cos(b0) * inner, (float) Math.sin(b0) * inner);
            ring.lineTo((float) Math.cos(b1) * inner, (float) Math.sin(b1) * inner);
        }
        ring.close();
        sign.set(Art.glyph(glyph, r * 0.74f));
        sign.offset(-r * 0.37f, -r * 0.37f);
        rim = new SweepGradient(0, 0, new int[]{deep, metal, Ui.mix(metal, 0xFFFFFFFF, 0.55f), metal, deep, metal, deep},
                new float[]{0f, 0.16f, 0.24f, 0.34f, 0.55f, 0.8f, 1f});
        glow = new RadialGradient(0, 0, r * 1.45f, new int[]{Ui.alpha(metal, 0.55f), Ui.alpha(metal, 0.12f), 0}, new float[]{0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        if (picture != null) {
            BitmapShader s = new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float k = r * 1.3f / Math.min(picture.getWidth(), picture.getHeight());
            m.setScale(k, k);
            m.postTranslate(-picture.getWidth() * k / 2f, -picture.getHeight() * k / 2f);
            s.setLocalMatrix(m);
            coin = s;
        }
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
        c.save();
        c.translate(w / 2f, h / 2f);

        // The glow behind it, only for medals that are earned, and only while it is being looked at.
        if (got && lift > 0.01f) {
            p.setStyle(Paint.Style.FILL); p.setShader(glow);
            p.setAlpha(Math.round(255 * lift * (0.7f + 0.3f * (float) Math.sin(time * 2.1f))));
            c.drawCircle(0, 0, r * 1.45f, p);
            p.setAlpha(255);
        }

        // The toothed ring: dark underside dropped a little, then the metal, turning slowly when lifted.
        float angle = turn + (got ? time * 14f * lift : 0f);
        c.save();
        c.rotate(angle);
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0xD0000000);
        c.save(); c.translate(0, r * 0.06f); c.drawPath(ring, p); c.restore();
        p.setColor(0xFFFFFFFF); p.setShader(rim);
        c.drawPath(ring, p);
        c.restore();

        // The face: dark, dished, with a hairline of the metal round it.
        p.setShader(null); p.setColor(got ? 0xFF171112 : 0xFF141211);
        c.drawCircle(0, 0, r * 0.72f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.045f); p.setColor(Ui.alpha(metal, got ? 0.9f : 0.5f));
        c.drawCircle(0, 0, r * 0.72f, p);

        if (coin != null) {
            // The game's own picture, set into the medal like a coin.
            p.setStyle(Paint.Style.FILL); p.setShader(coin); p.setColor(0xFFFFFFFF);
            p.setAlpha(got ? 255 : 90);
            c.drawCircle(0, 0, r * 0.66f, p);
            p.setShader(null); p.setAlpha(255);
        } else {
            // The achievement's own sign, with pips round it that count out its number.
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.07f); p.setStrokeJoin(Paint.Join.MITER); p.setStrokeCap(Paint.Cap.SQUARE);
            p.setColor(0xB0000000);
            c.save(); c.translate(0, r * 0.035f); c.drawPath(sign, p); c.restore();
            p.setColor(got ? Ui.mix(metal, 0xFFFFFFFF, 0.25f) : 0xFF6A615A);
            c.drawPath(sign, p);
            p.setStyle(Paint.Style.FILL);
            int pips = 1 + Math.floorMod(id, 5);
            for (int i = 0; i < pips; i++) {
                double a = Math.PI / 2 + (i - (pips - 1) / 2.0) * 0.36;
                p.setColor(Ui.alpha(metal, got ? 0.95f : 0.45f));
                c.drawCircle((float) Math.cos(a) * r * 0.6f, (float) Math.sin(a) * r * 0.6f, r * 0.035f, p);
            }
        }

        // Light running round the rim while it is lifted.
        if (got && lift > 0.01f) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.05f); p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.75f * lift));
            float at = (time * 95f) % 360f;
            c.drawArc(-r * 0.88f, -r * 0.88f, r * 0.88f, r * 0.88f, at, 34f, false, p);
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.3f * lift));
            c.drawArc(-r * 0.88f, -r * 0.88f, r * 0.88f, r * 0.88f, at - 30f, 30f, false, p);
            p.setStrokeCap(Paint.Cap.BUTT);
        }
        c.restore();
    }
}
