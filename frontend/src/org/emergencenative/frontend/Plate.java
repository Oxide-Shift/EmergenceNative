// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * A slab of iron: squared, with two cut corners, a lit top edge and a heavy bottom edge.
 * Every button, row, card and panel is one of these, so pressed, focused and selected always look the same.
 */
final class Plate extends Drawable {
    static final int PRIMARY = 0, SECONDARY = 1, CARD = 2, ROW = 3, DANGER = 4, PANEL = 5, FRAME = 6, GHOST = 7, NAV = 8;

    private final int style;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path(), sheenClip = new Path();
    private float cut = Ui.dpf(9);
    private int accent = Ui.BLOOD;
    private float press, select, focus, sheen = -1f;
    private boolean pressed, selected, focused;
    private ValueAnimator sweep;

    Plate(int style) {
        this.style = style;
        if (style == ROW || style == GHOST) cut = Ui.dpf(6);
        if (style == PANEL || style == FRAME) cut = Ui.dpf(16);
    }

    Plate accent(int color) { accent = color; return this; }
    Plate cut(float dp) { cut = Ui.dpf(dp); return this; }

    // A broken slab: the same plate with a bite out of the middle of one edge (1 right, 2 bottom, 3 top, 4 left), so
    // four cards together read as one cracked slab of concrete (owner, 2026-12-08: the library cards "a bit more
    // stylized... their shape"). The bite is mid-edge, clear of what sits in a card's corners.
    private int slab;
    Plate slab(int edge) { slab = edge; return this; }
    int slabEdge() { return slab; }

    /** This plate's own outline: the cut corners, and its bite when it is a broken slab. */
    void outlineOf(Path out, float l, float t, float r, float b, float cut) { outline(out, l, t, r, b, cut, slab); }

    static void outline(Path out, float l, float t, float r, float b, float cut, int slab) {
        if (slab == 0) { outline(out, l, t, r, b, cut); return; }
        float w = r - l, h = b - t;
        out.rewind();
        out.moveTo(l, t);
        if (slab == 3) { out.lineTo(l + w * 0.40f, t); out.lineTo(l + w * 0.455f, t + h * 0.075f); out.lineTo(l + w * 0.53f, t + h * 0.02f); out.lineTo(l + w * 0.60f, t + h * 0.095f); out.lineTo(l + w * 0.66f, t); }
        out.lineTo(r - cut, t); out.lineTo(r, t + cut);
        if (slab == 1) { out.lineTo(r, t + h * 0.36f); out.lineTo(r - w * 0.05f, t + h * 0.44f); out.lineTo(r - w * 0.012f, t + h * 0.53f); out.lineTo(r - w * 0.058f, t + h * 0.60f); out.lineTo(r, t + h * 0.67f); }
        out.lineTo(r, b);
        if (slab == 2) { out.lineTo(l + w * 0.64f, b); out.lineTo(l + w * 0.585f, b - h * 0.08f); out.lineTo(l + w * 0.51f, b - h * 0.02f); out.lineTo(l + w * 0.45f, b - h * 0.10f); out.lineTo(l + w * 0.38f, b); }
        out.lineTo(l + cut, b); out.lineTo(l, b - cut);
        if (slab == 4) { out.lineTo(l, t + h * 0.66f); out.lineTo(l + w * 0.05f, t + h * 0.58f); out.lineTo(l + w * 0.012f, t + h * 0.49f); out.lineTo(l + w * 0.058f, t + h * 0.42f); out.lineTo(l, t + h * 0.35f); }
        out.close();
    }

    /** The outline, shared with the focus ring so both follow the same cut corners. */
    static void outline(Path out, float l, float t, float r, float b, float cut) {
        out.rewind();
        out.moveTo(l, t); out.lineTo(r - cut, t); out.lineTo(r, t + cut);
        out.lineTo(r, b); out.lineTo(l + cut, b); out.lineTo(l, b - cut);
        out.close();
    }

    @Override public boolean isStateful() { return true; }

    @Override protected boolean onStateChange(int[] state) {
        boolean np = false, ns = false, nf = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) np = true;
            if (s == android.R.attr.state_selected || s == android.R.attr.state_activated) ns = true;
            if (s == android.R.attr.state_focused) nf = true;
        }
        if (np != pressed) { pressed = np; glide(0, np ? 1 : 0, np ? 60 : 180); }
        if (ns != selected) { selected = ns; glide(1, ns ? 1 : 0, 220); }
        if (nf != focused) {
            focused = nf; glide(2, nf ? 1 : 0, 160);
            if (style == PRIMARY) sweep(nf);
        }
        return true;
    }

    private void glide(int which, float to, long ms) {
        float from = which == 0 ? press : which == 1 ? select : focus;
        ValueAnimator a = Ui.animator(from, to, ms, Ui.OUT);
        a.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            if (which == 0) press = f; else if (which == 1) select = f; else focus = f;
            invalidateSelf();
        });
        a.start();
    }

    private static final android.os.Handler REST = new android.os.Handler(android.os.Looper.getMainLooper());

    /** A slow band of light crossing the focused primary action, like a blade catching the glow. */
    private void sweep(boolean on) {
        if (sweep != null) { sweep.cancel(); sweep = null; }
        sheen = -1f;
        if (!on || Ui.still()) { invalidateSelf(); return; }
        // One pass, then five quiet seconds: an endless animator would redraw the window every frame for as
        // long as the cursor rests on the button, which is most of the time the launcher is open.
        sweep = ValueAnimator.ofFloat(-0.4f, 1.6f);
        sweep.setDuration(1300);
        sweep.setInterpolator(Ui.INOUT);
        sweep.addUpdateListener(v -> { sheen = (float) v.getAnimatedValue(); invalidateSelf(); });
        final ValueAnimator mine = sweep;
        sweep.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                sheen = -1f; invalidateSelf();
                // Only while the button can be seen: behind a game, or on a hidden deck, the light stops for good.
                REST.postDelayed(() -> {
                    Callback cb = getCallback();
                    if (sweep == mine && focused && cb instanceof android.view.View && ((android.view.View) cb).isShown()
                            && ((android.view.View) cb).hasWindowFocus()) { mine.setStartDelay(0); mine.start(); }
                }, 5000);
            }
        });
        sweep.start();
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float l = b.left, t = b.top, r = b.right, bt = b.bottom, one = Ui.dpf(1);
        Plate.outline(shape, l, t, r, bt, cut, slab);
        int top, bottom, edge, lit;
        switch (style) {
            case PRIMARY:
                top = Ui.mix(0xFFB92C37, Ui.BLOOD_HOT, focus * 0.35f); bottom = Ui.BLOOD_DARK;
                edge = 0xFF5E131A; lit = 0x66FFB0A8; break;
            case SECONDARY:
                top = Ui.mix(0xFF3A302D, 0xFF4A3D39, focus); bottom = 0xFF2A2220; edge = 0xFF75635B; lit = 0x30F3E9D8; break;
            case DANGER:
                top = Ui.mix(0xFF2D1719, 0xFF4A1D22, focus); bottom = 0xFF231214; edge = 0xFF6B2A30; lit = 0x22FF9192; break;
            case ROW:
                top = Ui.mix(0xE6241E1D, 0xFF342A28, focus); bottom = Ui.mix(0xE61F1A19, 0xFF2C2422, focus);
                edge = 0x00000000; lit = 0x14F3E9D8; break;
            case PANEL:
                top = 0xF21E1918; bottom = 0xF2181413; edge = 0xFF4A3E39; lit = 0x26F3E9D8; break;
            case FRAME:
                top = 0x33100E0E; bottom = 0x00100E0E; edge = 0xFF4A3E39; lit = 0x40F3E9D8; break;
            case GHOST: case NAV:
                top = Ui.alpha(0xFF342A28, focus); bottom = top; edge = 0; lit = 0; break;
            default:
                top = Ui.mix(0xFF231D1C, 0xFF2E2523, focus); bottom = 0xFF1B1716; edge = 0xFF453A36; lit = 0x1FF3E9D8;
        }
        if (select > 0) {
            top = Ui.mix(top, Ui.mix(Ui.SELECTED, accent, 0.12f), select);
            bottom = Ui.mix(bottom, 0xFF2A1517, select);
            edge = Ui.mix(edge | 0xFF000000, Ui.mix(accent, 0xFF000000, 0.35f), select);
        }
        if (press > 0) { top = Ui.mix(top, 0xFF000000, 0.28f * press); bottom = Ui.mix(bottom, 0xFF000000, 0.2f * press); }

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setShader(new LinearGradient(0, t, 0, bt, top, bottom, Shader.TileMode.CLAMP));
        c.drawPath(shape, p);
        p.setShader(null);

        if (style != GHOST && style != FRAME && style != NAV) {
            p.setShader(Grit.scratches()); p.setAlpha(style == PRIMARY ? 150 : 110);
            c.drawPath(shape, p);
            p.setShader(null); p.setAlpha(255);
        }
        // Heavy bottom edge, lit top edge.
        if (style != GHOST && style != FRAME && style != ROW && style != NAV) {
            c.save(); c.clipPath(shape);
            p.setColor(0x59000000);
            c.drawRect(l, bt - Ui.dpf(style == PRIMARY ? 4 : 3), r, bt, p);
            c.restore();
        }
        if (lit != 0 && slab != 3) {
            p.setColor(lit); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(one);
            c.drawLine(l + one, t + one / 2, r - cut, t + one / 2, p);
        }
        if ((edge >>> 24) != 0) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(one); p.setColor(edge);
            float h = one / 2;
            Plate.outline(sheenClip, l + h, t + h, r - h, bt - h, cut, slab);
            c.drawPath(sheenClip, p);
        }
        // Selection: a thick edge in the title's own colour along the top.
        if (select > 0 && (style == CARD || style == ROW || style == NAV)) {
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.alpha(accent, select));
            if (style == CARD && slab != 0) { c.save(); c.clipPath(shape); c.drawRect(l, t, l + (r - cut - l) * select, t + Ui.dpf(3), p); c.restore(); }
            else if (style == CARD) c.drawRect(l, t, l + (r - cut - l) * select, t + Ui.dpf(3), p);
            else c.drawRect(l, t, l + Ui.dpf(4), bt - cut, p);
        }
        if (style == DANGER) {
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.BLOOD);
            c.drawRect(l, t, l + Ui.dpf(3), bt - cut, p);
        }
        if (style == PANEL) {
            p.setStyle(Paint.Style.FILL); p.setColor(accent);
            c.drawRect(l, t, r - cut, t + Ui.dpf(3), p);
        }
        if (sheen > -0.4f && sheen < 1.4f) {
            float w = r - l, x = l + w * sheen, band = w * 0.22f;
            c.save(); c.clipPath(shape);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(x - band, t, x + band, bt, new int[]{0, 0x38FFFFFF, 0}, null, Shader.TileMode.CLAMP));
            c.drawRect(x - band, t, x + band, bt, p);
            p.setShader(null);
            c.restore();
        }
    }

    float cutPx() { return cut; }
    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
