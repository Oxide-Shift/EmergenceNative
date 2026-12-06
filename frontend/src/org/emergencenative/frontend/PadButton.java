// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * A controller face button as the player knows it from the console: a coloured jewel with its letter, set in a
 * gunmetal bezel so it sits in the launcher's steel-and-blood world instead of looking pasted in. A green,
 * B red, X blue, Y yellow, in the console's familiar order of colour, drawn here from scratch (no console art).
 *
 * Bumpers and triggers (LB, RB, LT, RT) are a dark steel lozenge with their letters instead.
 * Drawn once per size: every shader is built in onSizeChanged and nothing animates.
 */
final class PadButton extends View {
    private final String key;
    private final boolean face;
    private final int base, light, deep;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private Shader bezel, jewel, gloss, rim;

    private static final Typeface LETTER = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    PadButton(Context c, String key) {
        super(c);
        this.key = key;
        face = key.length() == 1;
        // The console's four colours, deepened a little so they belong under the launcher's warm dark light.
        switch (key) {
            case "A": base = 0xFF4E9A2A; light = 0xFF9BE05A; deep = 0xFF1F4A12; break;
            case "B": base = 0xFFC2242C; light = 0xFFFF6A6E; deep = 0xFF5A0E12; break;
            case "X": base = 0xFF2563B8; light = 0xFF73B4FF; deep = 0xFF0E2A55; break;
            case "Y": base = 0xFFD9A215; light = 0xFFFFE27A; deep = 0xFF6A4A05; break;
            default:  base = 0xFF3A3230; light = 0xFF6E625B; deep = 0xFF161211;
        }
        glyph.setTypeface(LETTER);
        glyph.setTextAlign(Paint.Align.CENTER);
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // the soft shadow below the jewel needs a blur mask
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Width for a given height: round for the face buttons, a wider lozenge for the bumpers. */
    static int widthFor(String key, int height) { return key.length() == 1 ? height : Math.round(height * 1.7f); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float cx = w / 2f, cy = h / 2f;
        // Bezel: brushed gunmetal, lit from above.
        bezel = new LinearGradient(0, 0, 0, h, new int[]{0xFF6B605A, 0xFF2A2421, 0xFF141110}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        rim = new LinearGradient(0, 0, 0, h, new int[]{0x40FFFFFF, 0x00FFFFFF, 0x30000000}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        // Jewel: lit from the top left, falling to its own dark below, like a translucent cap over a light.
        float jr = (face ? Math.min(w, h) : h) * 0.5f;
        jewel = new RadialGradient(cx - jr * 0.35f, cy - jr * 0.45f, jr * 1.55f, new int[]{light, base, deep}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        gloss = new LinearGradient(0, cy - jr, 0, cy + jr * 0.1f, new int[]{0x8CFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f, u = h / 40f;
        if (face) {
            float R = Math.min(w, h) / 2f - u * 1.5f;
            // Drop shadow under the whole button.
            p.setShader(null); p.setColor(0x99000000); p.setMaskFilter(new BlurMaskFilter(u * 3f, BlurMaskFilter.Blur.NORMAL));
            c.drawCircle(cx, cy + u * 1.6f, R, p);
            p.setMaskFilter(null);
            // Bezel ring and its lit edge.
            p.setShader(bezel); c.drawCircle(cx, cy, R, p);
            p.setShader(rim); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u); c.drawCircle(cx, cy, R - u * 0.5f, p);
            p.setStyle(Paint.Style.FILL);
            // The jewel, set a little into the bezel: a dark seat first, then the colour.
            float J = R * 0.80f;
            p.setShader(null); p.setColor(0xFF0A0808); c.drawCircle(cx, cy + u * 0.4f, J + u * 0.9f, p);
            p.setShader(jewel); c.drawCircle(cx, cy, J, p);
            // Gloss: a soft lens over the top half.
            p.setShader(gloss);
            r.set(cx - J * 0.78f, cy - J * 0.92f, cx + J * 0.78f, cy + J * 0.06f);
            c.drawOval(r, p);
            p.setShader(null);
            // The letter: white, pressed into the jewel (a dark edge below it, a faint light one above).
            glyph.setTextSize(J * 1.18f);
            float ty = cy - (glyph.descent() + glyph.ascent()) / 2f;
            glyph.setColor(0x80000000); c.drawText(key, cx, ty + u * 1.1f, glyph);
            glyph.setColor(0xFFFFFFFF); c.drawText(key, cx, ty, glyph);
        } else {
            // Bumper: a cut steel lozenge with its letters, no colour (they are not coloured on the pad either).
            float cut = h * 0.28f;
            p.setShader(null); p.setColor(0x99000000); p.setMaskFilter(new BlurMaskFilter(u * 3f, BlurMaskFilter.Blur.NORMAL));
            r.set(u * 2, u * 3.5f, w - u * 2, h - u * 0.5f); c.drawRoundRect(r, cut, cut, p);
            p.setMaskFilter(null);
            p.setShader(bezel); r.set(u * 1.5f, u * 1.5f, w - u * 1.5f, h - u * 2.5f); c.drawRoundRect(r, cut, cut, p);
            p.setShader(rim); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(u); c.drawRoundRect(r, cut, cut, p);
            p.setStyle(Paint.Style.FILL); p.setShader(null);
            glyph.setTextSize(h * 0.46f);
            float ty = (r.top + r.bottom) / 2f - (glyph.descent() + glyph.ascent()) / 2f;
            glyph.setColor(0x99000000); c.drawText(key, cx, ty + u, glyph);
            glyph.setColor(Ui.TEXT); c.drawText(key, cx, ty, glyph);
        }
    }
}
