// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The quick keys as the pad's own buttons, for the walkthrough (owner, 2026-12-09: "a quick step in the walkthrough
 * that explains the quick keys (volume, brightness)"): hold Select, then the right stick for brightness or the
 * bumpers for volume. The keys themselves are GameHostActivity's.
 */
final class QuickKeysCard {
    private QuickKeysCard() {}

    static View build(Context c) {
        Col col = new Col(c);
        col.setTag("wide");   // the walkthrough's upper screen gives it a wide card's width, the title keeps its half
        // Each line a combination, the way a controls screen reads (owner, 2026-12-09): Select + stick, Select +
        // bumpers, Home. The keys sit in one column of equal width so the words line up.
        col.addView(row(c, new String[]{"SELECT", "+", "RS"}, T.t("To control\nbrightness")));
        Kit.add(col, col.second = row(c, new String[]{"SELECT", "+", "LB", "/", "RB"}, T.t("To control\nvolume")), -1, -2, 40);
        // The device's Home button reaches the game as the pad's Mode key and opens the overlay.
        Kit.add(col, col.third = row(c, new String[]{"HOME"}, T.t("To open\nthe overlay")), -1, -2, 48);
        return col;
    }

    /**
     * The card itself. On a short screen (the walkthrough on a 16:9 handheld) its three lines move closer together,
     * which keeps the walkthrough's card clear of the screen's edges; nothing gets smaller.
     */
    private static final class Col extends LinearLayout implements Tour.Squeezable {
        View second, third;
        private int level;
        Col(Context c) { super(c); setOrientation(VERTICAL); }
        @Override public void squeeze(int l) {
            if (l == level) return;
            level = l;
            Tour.top(second, l == 0 ? 40 : l == 1 ? 26 : 16);
            Tour.top(third, l == 0 ? 48 : l == 1 ? 30 : 18);
        }
    }

    private static final float KEY_H = 33, SELECT_W = 2.5f, PLUS_W = 0.75f, BUMP_W = 1.45f, SLASH_W = 0.55f, BUMPERS_W = BUMP_W * 2 + SLASH_W;

    private static View row(Context c, String[] keys, String label) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        int h = Ui.dp(KEY_H);
        LinearLayout k = new LinearLayout(c);
        k.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            if (key.equals("+") || key.equals("/")) {
                // Plus: pressed together. Slash: either one (left lower, right raise).
                TextView sign = Ui.text(c, key, 26, Ui.SECOND);
                sign.setGravity(Gravity.CENTER);
                k.addView(sign, new LinearLayout.LayoutParams(Math.round(h * (key.equals("+") ? PLUS_W : SLASH_W)), -2));
            } else if (key.equals("RS")) {
                // The right stick as a thumbstick, with the way to push it above and below (owner, 2026-12-09).
                k.addView(new Stick(c), new LinearLayout.LayoutParams(Math.round(h * 1.3f), Math.round(h * 2.3f)));
            } else {
                // Select and Home are words, not two letters: their lozenge is wider to hold them.
                int w = Math.round(h * (key.length() > 2 ? SELECT_W : BUMP_W));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
                if (i > 0 && keys[i - 1].length() > 1) lp.leftMargin = Math.round(h * 0.17f);
                k.addView(new PadButton(c, key), lp);
            }
        }
        l.addView(k, new LinearLayout.LayoutParams(Math.round(h * (SELECT_W + PLUS_W + BUMPERS_W)), -2));
        TextView t = Ui.display(c, label, Ui.locust ? 15 : 18, Ui.TEXT);
        t.setLetterSpacing(0.06f);
        t.setPadding(Ui.dp(18), 0, 0, 0);
        l.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));   // the rest of the row, wrapping when long
        return l;
    }

    /** A thumbstick seen from above, in PadButton's gunmetal, between an up and a down arrow. Drawn, no art. */
    private static final class Stick extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path tri = new android.graphics.Path();

        Stick(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            p.setTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD));
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
        }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
            float r = Math.min(w / 2f, h * 0.27f), a = r * 0.42f, gap = r * 0.22f;
            // The arrows, pointing the two ways the stick goes.
            p.setShader(null); p.setStyle(android.graphics.Paint.Style.FILL); p.setColor(Ui.TEXT);
            float top = cy - r - gap;
            tri.reset(); tri.moveTo(cx, top - a); tri.lineTo(cx + a, top); tri.lineTo(cx - a, top); tri.close();
            c.drawPath(tri, p);
            float bot = cy + r + gap;
            tri.reset(); tri.moveTo(cx, bot + a); tri.lineTo(cx + a, bot); tri.lineTo(cx - a, bot); tri.close();
            c.drawPath(tri, p);
            // The well the stick sits in, then the cap: lit from above, a grip ring, its letters pressed in.
            p.setColor(0xFF0E0B0A); c.drawCircle(cx, cy, r, p);
            p.setShader(new android.graphics.LinearGradient(0, cy - r, 0, cy + r,
                    new int[]{0xFF6B605A, 0xFF2A2421, 0xFF141110}, new float[]{0f, 0.55f, 1f}, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r * 0.86f, p);
            p.setShader(null); p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(r * 0.06f);
            p.setColor(0x40FFFFFF); c.drawCircle(cx, cy, r * 0.66f, p);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setTextSize(r * 0.62f);
            float ty = cy - (p.descent() + p.ascent()) / 2f;
            p.setColor(0x99000000); c.drawText("RS", cx, ty + r * 0.05f, p);
            p.setColor(Ui.TEXT); c.drawText("RS", cx, ty, p);
        }
    }
}
