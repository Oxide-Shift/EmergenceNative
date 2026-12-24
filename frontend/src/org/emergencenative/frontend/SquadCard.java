// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * The Horde squad, for the walkthrough's bot teammates step (owner, 2026-12-23: the walkthrough is "our best
 * asset"; "a single cog at first and then ... the others come in to support. Make it SUPER pretty").
 *
 * One cog stands alone: the player. A moment later four smaller cogs roll in from both sides and mesh with it,
 * two a side, set a little back and lower, and from then on the five turn together as gears do, each against its
 * neighbour. While the switch is off the four are gunmetal, standing by; when it goes on (the step's own button)
 * they catch one after another, crimson like the player's, each with a ring going out from it.
 *
 * Drawn, no art: cogs with a rank mark on the hub (three chevrons for the player, one for a bot). Nothing is
 * allocated while it draws. With motion reduced it shows the finished squad, still.
 */
final class SquadCard extends View {
    private static final int BOTS = 4, TEETH_YOU = 10, TEETH_BOT = 7;
    private static final float BOT_SIZE = 0.66f, ROOT = 0.80f;
    // The show: the player's cog arrives, stands alone for a beat, then the bots roll in one after another.
    private static final long YOU_MS = 520, ALONE_MS = 900, ROLL_MS = 620, ROLL_GAP_MS = 150, SPARK_MS = 300,
            CATCH_MS = 420, CATCH_GAP_MS = 130;
    private static final float TURN = 14f;   // degrees a second, the player's cog; the others by their tooth count

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cogYou = cog(TEETH_YOU), cogBot = cog(TEETH_BOT), chevron = new Path();
    // All in the cog's own unit space (radius 1), so one set serves every size.
    private final Shader crimson = new RadialGradient(-0.25f, -0.30f, 1.25f, new int[]{0xFFE8454E, Ui.BLOOD, 0xFF5E141B},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final Shader steel = new RadialGradient(-0.25f, -0.30f, 1.25f, new int[]{0xFF6A5F5A, 0xFF3A3331, 0xFF1C1817},
            new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private final Shader hub = new RadialGradient(0f, -0.10f, 0.62f, new int[]{0xFF241C1B, 0xFF0E0A0A},
            null, Shader.TileMode.CLAMP);
    private final Shader glow = new RadialGradient(0f, 0f, 1f, new int[]{0x66E0353F, 0x22E0353F, 0x00E0353F},
            new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    private final String you, bot;

    private boolean on;       // the switch is on for at least one game
    private long shownAt;     // when the card came on screen (uptime)
    private long onAt;        // when the switch went on while it was showing; 0 when it was on already

    static View build(Context c) {
        SquadCard v = new SquadCard(c);
        v.setTag("wide");   // the walkthrough's upper screen gives it a wide card's width
        return v;
    }

    private SquadCard(Context c) {
        super(c);
        you = T.t("You").toUpperCase(java.util.Locale.ROOT);
        bot = T.t("Bot").toUpperCase(java.util.Locale.ROOT);
        // One chevron, point up, centred on the origin: drawn once, twice or three times down the hub.
        chevron.moveTo(-0.26f, 0.09f); chevron.lineTo(0f, -0.09f); chevron.lineTo(0.26f, 0.09f);
        chevron.lineTo(0.26f, 0.19f); chevron.lineTo(0f, 0.01f); chevron.lineTo(-0.26f, 0.19f);
        chevron.close();
        on = wanted();
        setContentDescription(T.t("Your Horde squad: you and four bot teammates"));
    }

    /** A cog of radius 1 with n broad, stubby teeth, their flanks sloped: the collection's cog. */
    private static Path cog(int n) {
        Path path = new Path();
        double pitch = Math.PI * 2 / n;
        for (int i = 0; i < n; i++) {
            double a = pitch * i - Math.PI / 2;
            // root, up the flank, across the top, down the flank
            double[] at = {a - pitch * 0.30, a - pitch * 0.20, a + pitch * 0.20, a + pitch * 0.30};
            float[] rad = {ROOT, 1f, 1f, ROOT};
            for (int k = 0; k < 4; k++) {
                float x = (float) Math.cos(at[k]) * rad[k], y = (float) Math.sin(at[k]) * rad[k];
                if (i == 0 && k == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
        }
        path.close();
        return path;
    }

    private boolean wanted() {
        for (String id : org.emergencenative.host.GameHostActivity.HORDE_BOTS.keySet())
            if (Prefs.get(getContext()).getBoolean(Prefs.HORDE_BOTS + id, false)) return true;
        return false;
    }

    // The switch is the step's own button: looked at a few times a second while on screen.
    private final Runnable look = new Runnable() {
        @Override public void run() {
            boolean now = wanted();
            if (now != on) { on = now; onAt = now ? SystemClock.uptimeMillis() : 0; invalidate(); }
            if (isAttachedToWindow()) postDelayed(this, 200);
        }
    };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        shownAt = SystemClock.uptimeMillis();
        on = wanted();
        onAt = 0;
        removeCallbacks(look);
        post(look);
        invalidate();
    }
    @Override protected void onDetachedFromWindow() { removeCallbacks(look); super.onDetachedFromWindow(); }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        // As tall as its width can use: five cogs in a row are as wide as SPAN player's cogs are across, so the
        // width sets how large they can be, and the height follows from that (the cogs, then their labels). A cap
        // at a third of the width, and at 240 dp, kept the cogs smaller than the row had room for, on the upper
        // screen and more so in the walkthrough's narrower column on one screen (owner, 2026-12-23).
        int height = Math.max(Ui.dp(120), Math.round(width / SPAN * TALL + Ui.dpf(LABEL) * 2.2f));
        setMeasuredDimension(width, resolveSize(height, h));
    }

    /** The view's width over the player's cog's radius, at its largest: the row of five is 6.9 radii across. */
    private static final float SPAN = 7.1f;
    /** The row's height in the same measure, without the labels: the glow's rim over it, the outer cogs set lower. */
    private static final float TALL = 2.25f;
    private static final float LABEL = 12.5f;

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    private static float smooth(float t) { return t * t * (3 - 2 * t); }
    /** Out, a little past, and back: something with weight arriving. */
    private static float settle(float t) { float u = t - 1; return 1 + u * u * (2.4f * u + 1.4f); }

    @Override protected void onDraw(Canvas c) {
        final float w = getWidth(), h = getHeight();
        final boolean still = Ui.still();
        final long now = SystemClock.uptimeMillis(), t = still ? Long.MAX_VALUE / 4 : now - shownAt;
        final float label = Ui.dpf(LABEL);
        // The player's cog as large as the height allows with its label under it, the whole squad within the width;
        // and the row in the middle of whatever height is left over, not at the top of it.
        float big = Math.min((h - label * 2.2f) / TALL, w / SPAN);
        if (big <= 0) return;
        final float small = big * BOT_SIZE, cx = w / 2f, cy = (h - big * TALL - label * 2.2f) / 2f + big * 1.12f;
        final float mesh = 0.93f;   // how far the teeth reach into each other
        final float turn = still ? 0 : (now % 3_600_000L) / 1000f * TURN;

        // ---- the player's cog: in from nothing, with its glow ----
        float in = still ? 1 : smooth(clamp(t / (float) YOU_MS));
        float breath = still ? 0.8f : 0.72f + 0.28f * (float) Math.sin(now / 900.0);
        c.save();
        c.translate(cx, cy);
        c.save();
        float g = big * 2.1f * (0.6f + 0.4f * in);
        c.scale(g, g);
        p.setStyle(Paint.Style.FILL);
        p.setShader(glow);
        p.setAlpha(Math.round(255 * in * breath));
        c.drawCircle(0, 0, 1f, p);
        p.setShader(null);
        c.restore();
        c.restore();

        // ---- the bots, outer pair first so the inner pair lies over their teeth ----
        boolean moving = !still;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < BOTS; i++) {
                boolean outer = i == 0 || i == 3;
                if (outer != (pass == 0)) continue;
                int side = i < 2 ? -1 : 1, order = outer ? 2 + (side < 0 ? 0 : 1) : (side < 0 ? 0 : 1);
                float tx = cx + side * (big + small) * mesh + (outer ? side * small * 2 * mesh : 0);
                float ty = cy + big * (outer ? 0.36f : 0.16f);
                float roll = still ? 1 : clamp((t - YOU_MS - ALONE_MS - order * ROLL_GAP_MS) / (float) ROLL_MS);
                if (roll <= 0) continue;
                float e = settle(roll), from = tx + side * w * 0.55f, x = from + (tx - from) * e;
                // It rolls: the turn it has made is the ground it has covered.
                float rolled = (float) Math.toDegrees((x - from) / small);
                float idle = turn * TEETH_YOU / TEETH_BOT * (outer ? 1 : -1) + (outer ? 0 : 180f / TEETH_BOT);
                // Standing by, or caught: gunmetal under, crimson over it by how far it has caught.
                float lit = !on ? 0 : onAt == 0 || still ? 1 : smooth(clamp((now - onAt - order * CATCH_GAP_MS) / (float) CATCH_MS));
                drawCog(c, cogBot, x, ty, small, rolled + idle, clamp(roll * 3f), lit, 1);
                if (on && onAt != 0 && !still) {
                    float ring = clamp((now - onAt - order * CATCH_GAP_MS) / (float) (CATCH_MS * 1.6f));
                    if (ring > 0 && ring < 1) {
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(Ui.dpf(2f) * (1 - ring) + 0.5f);
                        p.setColor(Ui.BLOOD_HOT);
                        p.setAlpha(Math.round(200 * (1 - ring)));
                        c.drawCircle(x, ty, small * (1.05f + 0.7f * ring), p);
                    }
                }
                // Sparks where its teeth meet its neighbour's, as it arrives.
                float spark = still ? 1 : clamp((t - YOU_MS - ALONE_MS - order * ROLL_GAP_MS - ROLL_MS * 0.62f) / (float) SPARK_MS);
                if (spark > 0 && spark < 1) {
                    float nx = outer ? tx - side * small * mesh : cx + side * big * mesh, ny = outer ? ty - big * 0.10f : (cy + ty) / 2f;
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    p.setStrokeWidth(Ui.dpf(1.6f));
                    p.setColor(0xFFFFC27A);
                    p.setAlpha(Math.round(255 * (1 - spark)));
                    for (int k = 0; k < 6; k++) {
                        double a = Math.PI * 2 * k / 6 + i * 0.9;
                        float r0 = small * (0.10f + 0.30f * spark), r1 = small * (0.22f + 0.55f * spark);
                        c.drawLine(nx + (float) Math.cos(a) * r0, ny + (float) Math.sin(a) * r0,
                                nx + (float) Math.cos(a) * r1, ny + (float) Math.sin(a) * r1, p);
                    }
                    p.setStrokeCap(Paint.Cap.BUTT);
                }
                float seen = clamp(roll * 1.4f - 0.4f);
                drawLabel(c, bot, x, ty + small + label * 1.25f, label * 0.9f, Ui.MUTED, seen * (0.55f + 0.45f * lit));
            }
        }

        // ---- the player's cog over them ----
        drawCog(c, cogYou, cx, cy, big * (0.7f + 0.3f * settle(in)), turn, in, 1, 3);
        drawLabel(c, you, cx, cy + big + label * 1.35f, label, Ui.TEXT, in);

        if (moving) postInvalidateOnAnimation();
    }

    /** One cog: its shadow, its body (gunmetal, with crimson over it by "lit"), a rim, the hub and its chevrons. */
    private void drawCog(Canvas c, Path body, float x, float y, float r, float degrees, float alpha, float lit, int rank) {
        if (alpha <= 0 || r <= 0) return;
        int a = Math.round(255 * alpha);
        c.save();
        c.translate(x, y);
        c.scale(r, r);
        p.setStyle(Paint.Style.FILL);
        // the shadow it casts, a little down
        c.save();
        c.translate(0, 0.09f);
        c.rotate(degrees);
        p.setColor(0xFF000000);
        p.setAlpha(Math.round(110 * alpha));
        c.drawPath(body, p);
        c.restore();
        // the body turns; the hub and its mark stay upright
        c.save();
        c.rotate(degrees);
        if (lit < 1) { p.setShader(steel); p.setAlpha(a); c.drawPath(body, p); }
        if (lit > 0) { p.setShader(crimson); p.setAlpha(Math.round(a * lit)); c.drawPath(body, p); }
        p.setShader(null);
        c.restore();
        // a worn inner rim, and light catching the top left of it
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(0.05f);
        p.setColor(0xFF000000);
        p.setAlpha(Math.round(90 * alpha));
        c.drawCircle(0, 0, 0.66f, p);
        p.setStrokeWidth(0.035f);
        p.setColor(0xFFFFFFFF);
        p.setAlpha(Math.round((28 + 40 * lit) * alpha));
        c.drawArc(-0.70f, -0.70f, 0.70f, 0.70f, 200, 80, false, p);
        // the hub
        p.setStyle(Paint.Style.FILL);
        p.setShader(hub);
        p.setAlpha(a);
        c.drawCircle(0, 0, 0.56f, p);
        p.setShader(null);
        // rank: chevrons stacked down the hub, bone on a lit cog, dull on one standing by
        p.setColor(Ui.TEXT);
        p.setAlpha(Math.round(a * (0.38f + 0.62f * lit)));
        float gap = 0.17f, top = -gap * (rank - 1) / 2f - 0.05f;
        for (int k = 0; k < rank; k++) {
            c.save();
            c.translate(0, top + gap * k);
            if (rank == 1) c.scale(1.15f, 1.15f);
            c.drawPath(chevron, p);
            c.restore();
        }
        c.restore();
    }

    private void drawLabel(Canvas c, String word, float x, float y, float size, int color, float alpha) {
        if (alpha <= 0) return;
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setTypeface(Ui.DISPLAY);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.CENTER);
        p.setLetterSpacing(0.14f);
        p.setColor(color);
        p.setAlpha(Math.round(255 * clamp(alpha)));
        c.drawText(word, x, y, p);
    }
}
