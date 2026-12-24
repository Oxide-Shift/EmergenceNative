// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Random;

/**
 * How the touch controls look and move (owner, 2026-12-22: "translucent bloody cogs", "Horror Gothic bloody
 * crimson omen feel", "make sure it looks CRISP and is animated beautifully (doesn't have to be over the top,
 * just look and feel amazing)"). Our own drawing throughout; nothing here is game art.
 *
 * A button is a cog: eight broad teeth, no clean outline, crimson that is worn, chipped and mottled, a dark well
 * in the middle with a stencil-cut icon. Each cog is drawn once, at its exact size in pixels, into two pictures
 * (at rest and hot) and those are cross-faded, turned and scaled, so every frame is sharp and costs two bitmap
 * draws. The icon and the small pad letter are vectors on top.
 *
 * Motion, all of it short: a press sinks the cog a little and springs it back, lights it, and lets one drop of
 * blood fall; Fire turns while it is held; Reload snaps round one tooth; the saw's teeth run while Melee is
 * held. Nothing moves while nothing is touched: {@link #animating} says when another frame is needed.
 *
 * Plain drawing code with no Android views, so the layer that owns the fingers decides everything else.
 */
final class TouchArt {
    // What a button shows. The same button changes icon with what a press will do right now.
    static final int FIRE_HIP = 0, FIRE_AIMED = 1, AIM_OFF = 2, AIM_ON = 3, COVER = 4, ROLL = 5, RUN = 6, USE = 7,
            MELEE = 8, MELEE_ON = 9, RELOAD = 10, EYE = 11, WEAPONS = 12, TACCOM = 13, ZOOM = 14, STICK = 15,
            GRENADE = 16, PISTOL = 17, RIFLE = 18, SHOTGUN = 19, PAUSE = 20, SCORES = 21, PANEL = 22,
            LETTER_A = 23, LETTER_B = 24, LETTER_X = 25, LETTER_Y = 26,   // a menu's button: the pad's letter alone
            TAG_LT = 27, TAG_LB = 28, TAG_RB = 29, TAG_RT = 30,             // a menu's tags: what the pad calls them
            ARROW_UP = 31, ARROW_DOWN = 32, ARROW_LEFT = 33, ARROW_RIGHT = 34;   // a menu's steps (see chevron)

    static final int BONE = 0xFFF3E9D8, HOT = 0xFFE0353F, DRIED = 0xFF1C0305, WELL = 0xFF0A0606;
    private static final int SLOTS = 28;   // buttons that can animate at once (ids 0..27, the caller's own)

    private final float dp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    // one pair of pictures per size and seed
    private final int[] cacheKey = new int[SLOTS];
    private final Bitmap[] rest = new Bitmap[SLOTS], hot = new Bitmap[SLOTS];

    // each button's motion
    private final boolean[] down = new boolean[SLOTS];
    private final float[] glow = new float[SLOTS];        // 0 at rest .. 1 lit
    private final float[] sink = new float[SLOTS];        // the press spring's position
    private final float[] sinkV = new float[SLOTS];       // and its speed
    private final float[] turn = new float[SLOTS];        // degrees turned so far
    private final float[] turnTo = new float[SLOTS];      // degrees it is easing to (Reload's snap)
    private final boolean[] spins = new boolean[SLOTS];   // turns for as long as it is held (Fire)
    private final float[] morph = new float[SLOTS];       // 0..1, an icon's own change (sights raised)

    // blood that has left a cog: a few drops, falling and fading
    private static final int DROPS = 14;
    private final float[] dx = new float[DROPS], dy = new float[DROPS], dvy = new float[DROPS], dr = new float[DROPS], dlife = new float[DROPS];
    private int nextDrop;
    private final Random rnd = new Random(360);
    private long last;
    private boolean moving;

    // The icons' cut shapes, in the icons' own box of about -30..30. Each is made into a Path once, so a frame
    // creates nothing and the renderer can keep what it worked out for a shape that never changes.
    private static final int SIGHTS = 0, ROLL_HEAD = 1, RUN_A = 2, RUN_B = 3, USE_ARROW = 4, SPARK_A = 5, SPARK_B = 6,
            SPARK_C = 7, RELOAD_BASE = 8, CROSS_UP = 9, CROSS_DOWN = 10, CROSS_LEFT = 11, CROSS_RIGHT = 12,
            PISTOL_CUT = 13, RIFLE_CUT = 14, SHOTGUN_CUT = 15, EYE_CUT = 16, ARROW_CUT = 17;
    private static final float[][] CUT = {
            {-28, 22, -28, -2, -14, -2, -14, 9, 14, 9, 14, -2, 28, -2, 28, 22},
            {9, 0, 32, -3, 24, 20},
            {-6, -24, 7, -24, 24, 0, 7, 24, -6, 24, 11, 0},
            {-28, -24, -15, -24, 2, 0, -15, 24, -28, 24, -11, 0},
            {-5, -30, 5, -30, 5, -16, 14, -16, 0, -2, -14, -16, -5, -16},
            {-22, -16, -29, -25, -23, -25},
            {-2, -18, -5, -29, 1, -29},
            {16, -18, 20, -29, 25, -29},
            {-22, 14, 22, 14, 17, 24, -17, 24},
            {-9, -30, 9, -30, 9, -13, 0, -5, -9, -13},
            {-9, 30, 9, 30, 9, 13, 0, 5, -9, 13},
            {-30, -9, -30, 9, -13, 9, -5, 0, -13, -9},
            {30, -9, 30, 9, 13, 9, 5, 0, 13, -9},
            {-22, -12, 20, -12, 20, -1, -4, -1, -9, 20, -20, 20, -15, -1, -22, -1},
            {-30, -8, 16, -8, 28, -3, 28, 3, -4, 3, -9, 18, -18, 18, -15, 3, -30, 3},
            {-30, -6, 28, -6, 28, 1, -8, 1, -16, 14, -26, 14, -21, 1, -30, 1},
            {-27, 0, -13, -12, 13, -12, 27, 0, 13, 12, -13, 12},
            {0, -24, 23, 15, -23, 15}};
    private final Path[] cut = new Path[CUT.length];
    // the saw's teeth in a row, slid along while it runs; the stick's ring and a tag's outline, kept per size
    // (two rings: the left stick's and the look stick's are different sizes and both may be in one frame)
    private final Path teeth = new Path(), tagPath = new Path();
    private final Path[] ringPath = {new Path(), new Path()};
    private final float[] ringFor = new float[2];
    private int ringNext;
    private float tagW, tagH;

    TouchArt(float density) {
        dp = density;
        ink.setColor(BONE);
        for (int i = 0; i < SLOTS; i++) cacheKey[i] = -1;
        for (int i = 0; i < CUT.length; i++) {
            float[] xy = CUT[i];
            Path q = cut[i] = new Path();
            q.moveTo(xy[0], xy[1]);
            for (int k = 2; k < xy.length; k += 2) q.lineTo(xy[k], xy[k + 1]);
            q.close();
        }
        for (float x = -25; x < 34; x += 11) { teeth.moveTo(x, 2.5f); teeth.lineTo(x + 5, -7); teeth.lineTo(x + 10, 2.5f); teeth.close(); }
    }

    /** Drops the pictures (the layout changed size, or the layer is going away). */
    void forget() {
        for (int i = 0; i < SLOTS; i++) {
            if (rest[i] != null) rest[i].recycle();
            if (hot[i] != null) hot[i].recycle();
            rest[i] = hot[i] = null;
            cacheKey[i] = -1;
        }
    }

    /** A finger went down on, or came off, the button with this id. cx, cy, radius: where it is, for the drop. */
    void press(int id, boolean isDown, float cx, float cy, float radius) {
        if (id < 0 || id >= SLOTS || down[id] == isDown) return;
        down[id] = isDown;
        if (isDown) {
            sinkV[id] -= 1.6f;                     // a push inwards; the spring brings it back past rest
            drop(cx, cy, radius);
        }
        moving = true;
    }

    /** This button turns for as long as it is held (Fire). */
    void spins(int id, boolean yes) { if (id >= 0 && id < SLOTS) spins[id] = yes; }

    /** One tooth round, eased (Reload: it lands with the press, so the eye gets its answer at once). */
    void snap(int id) { if (id >= 0 && id < SLOTS) { turnTo[id] += 45f; moving = true; } }

    /** Whether a toggle is on (Aim): the cog stays lit and its icon changes. */
    void lit(int id, boolean on) { if (id >= 0 && id < SLOTS && litOn[id] != on) { litOn[id] = on; moving = true; } }
    private final boolean[] litOn = new boolean[SLOTS];

    /** Everything back to rest at once (the layer was hidden, a controller took over). */
    void release() {
        for (int i = 0; i < SLOTS; i++) { down[i] = false; }
        moving = true;
    }

    /** True while something is still moving: the layer asks for another frame only then. */
    boolean animating() { return moving; }

    /** Moves everything on to now. Call once per frame, before drawing. */
    void frame(long nowMs) {
        float dt = last == 0 ? 0.016f : Math.min(0.05f, (nowMs - last) / 1000f);
        last = nowMs;
        boolean any = false;
        for (int i = 0; i < SLOTS; i++) {
            boolean on = down[i] || litOn[i];
            float target = on ? 1f : 0f;
            // lights quickly, cools slowly: a press is answered at once and lingers a moment
            float rate = on ? 22f : 5.5f;
            glow[i] += (target - glow[i]) * Math.min(1f, rate * dt);
            if (Math.abs(target - glow[i]) < 0.004f) glow[i] = target; else any = true;
            float mt = litOn[i] || down[i] ? 1f : 0f;
            morph[i] += (mt - morph[i]) * Math.min(1f, 16f * dt);
            if (Math.abs(mt - morph[i]) < 0.004f) morph[i] = mt; else any = true;
            // the press: a damped spring about rest, held a little in while the finger is down
            float home = down[i] ? -0.055f : 0f;
            float a = (home - sink[i]) * 420f - sinkV[i] * 22f;   // settles in about a fifth of a second, one small overshoot
            sinkV[i] += a * dt;
            sink[i] += sinkV[i] * dt;
            if (Math.abs(home - sink[i]) > 0.0012f || Math.abs(sinkV[i]) > 0.02f) any = true; else { sink[i] = home; sinkV[i] = 0; }
            if (spins[i] && down[i]) { turn[i] += 46f * dt; turnTo[i] = turn[i]; any = true; }
            else if (Math.abs(turnTo[i] - turn[i]) > 0.1f) { turn[i] += (turnTo[i] - turn[i]) * Math.min(1f, 20f * dt); any = true; }
            else turn[i] = turnTo[i];
            if (down[i] && i == sawId) any = true;   // the saw runs while Melee is held
        }
        for (int i = 0; i < DROPS; i++) {
            if (dlife[i] <= 0) continue;
            dvy[i] += 900f * dp * dt;
            dy[i] += dvy[i] * dt;
            dlife[i] -= dt * 1.5f;
            any = true;
        }
        sawPhase = (nowMs % 240) / 240f;
        moving = any;
    }
    private float sawPhase;
    private int sawId = -1;

    /** Which button is the saw, so its teeth run while it is held. */
    void saw(int id) { sawId = id; }

    private void drop(float cx, float cy, float radius) {
        int i = nextDrop;
        nextDrop = (nextDrop + 1) % DROPS;
        dx[i] = cx + (rnd.nextFloat() - 0.5f) * radius * 0.9f;
        dy[i] = cy + radius * 0.86f;
        dvy[i] = 40f * dp;
        dr[i] = Math.max(1.6f * dp, radius * (0.05f + rnd.nextFloat() * 0.03f));
        dlife[i] = 1f;
    }

    /** The drops in the air, under the buttons. alpha: the whole layer's. */
    void drops(Canvas c, float alpha) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < DROPS; i++) {
            if (dlife[i] <= 0) continue;
            p.setColor(0xFF8E141D);
            p.setAlpha(Math.round(220 * Math.max(0f, Math.min(1f, dlife[i])) * alpha));
            float stretch = 1f + Math.min(1.4f, dvy[i] / (520f * dp));
            r.set(dx[i] - dr[i], dy[i] - dr[i] * stretch, dx[i] + dr[i], dy[i] + dr[i]);
            c.drawOval(r, p);
        }
        p.setAlpha(255);
    }

    /**
     * One button: its cog, its icon, its pad letter (0 for none). id: the caller's own number for it, 0..23, the
     * same one given to {@link #press}. seed: any number, fixed per button, so no two cogs wear alike.
     */
    void button(Canvas c, int id, float cx, float cy, float radius, int seed, int icon, char pip, float alpha) {
        if (alpha <= 0.004f || radius < 4) return;
        prepare(id, radius, seed);   // made already when the layout was; only a size nobody announced is made here
        float g = glow[id], s = 1f + sink[id];
        // the run of blood under it, still: it does not turn with the cog
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(2f * dp, radius * 0.07f));
        p.setColor(0xFF7A1019);
        p.setAlpha(Math.round((150 + 80 * g) * alpha));
        float runX = cx + radius * (((seed * 37) % 100) / 100f - 0.5f) * 0.7f, runTop = cy + radius * 0.8f, runLen = radius * (0.34f + 0.16f * g);
        c.drawLine(runX, runTop, runX, runTop + runLen, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(runX, runTop + runLen, Math.max(2f * dp, radius * 0.06f), p);

        float half = rest[id].getWidth() / 2f;
        c.save();
        c.translate(cx, cy);
        c.scale(s, s);
        c.rotate(turn[id]);
        p.setAlpha(Math.round(255 * alpha * 0.9f * (1f - g)));
        if (g < 0.996f) c.drawBitmap(rest[id], -half, -half, p);
        p.setAlpha(Math.round(255 * alpha * 0.94f * g));
        if (g > 0.004f) c.drawBitmap(hot[id], -half, -half, p);
        p.setAlpha(255);
        c.restore();

        c.save();
        c.translate(cx, cy);
        float k = radius / 64f * s;
        c.scale(k, k);
        ink.setAlpha(Math.round(255 * alpha * (0.92f + 0.08f * g)));
        icon(c, icon, morph[id], id == sawId && down[id] ? sawPhase : -1f, Math.round(255 * alpha));
        c.restore();

        if (pip != 0) pip(c, cx + radius * 0.74f, cy - radius * 0.74f, Math.max(8.5f * dp, radius * 0.25f), pip, alpha);
    }

    /**
     * Makes a button's two pictures for this size, if they are not there already. The layer calls it when the
     * layout is known, so no frame (the first one, or the first with Zoom in it) has to stop and draw them.
     */
    void prepare(int id, float radius, int seed) {
        if (id < 0 || id >= SLOTS || radius < 4) return;
        int key = Math.round(radius) * 131 + seed;
        if (cacheKey[id] == key && rest[id] != null) return;
        if (rest[id] != null) rest[id].recycle();
        if (hot[id] != null) hot[id].recycle();
        rest[id] = cog(radius, seed, false);
        hot[id] = cog(radius, seed, true);
        cacheKey[id] = key;
    }

    /** The ring the stick moves in: a broken cog outline, faint. */
    void ring(Canvas c, float cx, float cy, float radius, float alpha) {
        int at = ringFor[0] == radius ? 0 : ringFor[1] == radius ? 1 : -1;
        if (at < 0) {   // made once per size, not once per frame
            at = ringNext; ringNext = 1 - at;
            cogPath(ringPath[at], radius, 10, 0.16f, 0.6f, 0.37f, 0.1f, null);
            dashLen[0] = radius * 0.2f; dashLen[1] = radius * 0.07f;
            dash[at] = new android.graphics.DashPathEffect(dashLen, 0);
            ringFor[at] = radius;
        }
        Path path = ringPath[at];
        c.save();
        c.translate(cx, cy);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF7A1019);
        p.setAlpha(Math.round(26 * alpha));
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f * dp);
        p.setColor(BONE);
        p.setAlpha(Math.round(52 * alpha));
        p.setPathEffect(dash[at]);
        c.drawPath(path, p);
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
        c.restore();
    }

    private final android.graphics.DashPathEffect[] dash = new android.graphics.DashPathEffect[2];
    private final float[] dashLen = new float[2];

    /**
     * A bare arrowhead, no cog: the mark a swipe leaves in a menu for each step it made. dir: 0 up, 1 down,
     * 2 left, 3 right. size: about its height in pixels.
     */
    void chevron(Canvas c, float x, float y, float size, int dir, float alpha) {
        if (alpha <= 0.004f || dir < 0 || dir > 3) return;
        c.save();
        c.translate(x, y);
        float k = size / 40f;
        c.scale(k, k);
        ink.setAlpha(Math.round(255 * Math.min(1f, alpha)));
        icon(c, ARROW_UP + dir, 0f, -1f, 255);
        c.restore();
    }

    /** A small stamped tag for the corners (PAUSE, SCORES, PANEL). */
    void tag(Canvas c, float left, float top, float w, float h, int icon, float alpha) {
        Path path = tagPath;
        if (tagW != w || tagH != h) {   // the three are one size unless the player made them otherwise
            float nick = h * 0.22f, x = w / 2f, y = h / 2f;
            path.reset();
            path.moveTo(nick - x, -y); path.lineTo(x - nick, -y); path.lineTo(x, nick - y); path.lineTo(x, y - nick);
            path.lineTo(x - nick, y); path.lineTo(nick - x, y); path.lineTo(-x, y - nick); path.lineTo(-x, nick - y); path.close();
            tagW = w; tagH = h;
        }
        c.save();
        c.translate(left + w / 2f, top + h / 2f);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(WELL); p.setAlpha(Math.round(120 * alpha)); c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f * dp); p.setColor(BONE); p.setAlpha(Math.round(110 * alpha)); c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL); p.setAlpha(255);
        float k = h / 78f;
        c.scale(k, k);
        ink.setAlpha(Math.round(210 * alpha));
        icon(c, icon, 0f, -1f, Math.round(255 * alpha));
        c.restore();
    }

    // kept, so a frame creates nothing
    private final Typeface pipFace = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final char[] pipLetter = new char[1], tagLetters = new char[2];

    private void pip(Canvas c, float x, float y, float rad, char letter, float alpha) {
        int col = letter == 'A' ? 0xFF7BC043 : letter == 'B' ? 0xFFE0353F : letter == 'X' ? 0xFF3B8EEA : letter == 'Y' ? 0xFFF2C230 : BONE;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(WELL); p.setAlpha(Math.round(235 * alpha)); c.drawCircle(x, y, rad, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(1.4f * dp, rad * 0.16f)); p.setColor(col); p.setAlpha(Math.round(235 * alpha)); c.drawCircle(x, y, rad, p);
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(pipFace);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(rad * 1.25f);
        pipLetter[0] = letter;
        c.drawText(pipLetter, 0, 1, x, y - (p.ascent() + p.descent()) / 2f, p);
        p.setTypeface(null); p.setTextAlign(Paint.Align.LEFT); p.setAlpha(255);
    }

    // ---- the cog, drawn once per size ----

    /** A cog outline about the origin; jitter (when given) moves each corner a little, as a hand-cut one would be. */
    private static void cogPath(Path out, float radius, int teeth, float depth, float top, float root, float rot, Random jitter) {
        out.reset();
        float inner = radius * (1f - depth);
        double step = 2 * Math.PI / teeth;
        boolean first = true;
        for (int i = 0; i < teeth; i++) {
            double a = rot + i * step;
            double wt = step * top / 2, wr = step * root;
            for (int k = 0; k < 4; k++) {
                // up one flank, across the top, down the other
                double ang = k == 0 ? a - wr : k == 1 ? a - wt : k == 2 ? a + wt : a + wr;
                float rad = k == 0 || k == 3 ? inner : radius;
                float j = jitter == null ? 0f : (jitter.nextFloat() - 0.5f) * radius * 0.035f;
                float x = (float) ((rad + j) * Math.cos(ang)), y = (float) ((rad + j) * Math.sin(ang));
                if (first) { out.moveTo(x, y); first = false; } else out.lineTo(x, y);
            }
        }
        out.close();
    }

    private Bitmap cog(float radius, int seed, boolean lit) {
        int size = (int) Math.ceil(radius * 2.2f) + 2;
        float mid = size / 2f;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Random rr = new Random(seed * 7919L + 11);
        Path body = new Path();
        cogPath(body, radius, 8, 0.17f, 0.6f, 0.37f, rr.nextFloat(), rr);
        c.translate(mid, mid);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        // a soft dark halo first: it lifts the cog off a bright or busy picture without an outline
        q.setShader(new RadialGradient(0, 0, radius * 1.1f, new int[]{0xB0000000, 0x70000000, 0x00000000}, new float[]{0.72f, 0.88f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(0, 0, radius * 1.1f, q);
        q.setShader(null);
        q.setPathEffect(new CornerPathEffect(radius * 0.075f));   // worn corners, not machined ones
        q.setShader(new RadialGradient(-radius * 0.28f, -radius * 0.36f, radius * 1.5f,
                lit ? new int[]{0xFFFF5A52, 0xFFD42A34, 0xFF6D1118} : new int[]{0xFFC62A35, 0xFF8E141D, 0xFF3A070C},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(body, q);
        q.setShader(null);
        // where it has dried darker: blotches, kept inside the body
        c.save();
        c.clipPath(body);
        q.setPathEffect(null);
        q.setColor(DRIED);
        for (int i = 0; i < 16; i++) {
            double a = rr.nextDouble() * Math.PI * 2;
            float d = radius * (0.5f + rr.nextFloat() * 0.5f), w = radius * (0.07f + rr.nextFloat() * 0.16f);
            q.setAlpha(lit ? 36 + rr.nextInt(40) : 44 + rr.nextInt(56));
            RectF o = new RectF((float) (d * Math.cos(a)) - w, (float) (d * Math.sin(a)) - w * (0.5f + rr.nextFloat() * 0.6f),
                    (float) (d * Math.cos(a)) + w, (float) (d * Math.sin(a)) + w * (0.5f + rr.nextFloat() * 0.6f));
            c.drawOval(o, q);
        }
        // fine grain, so it never looks like a flat fill
        for (int i = 0; i < 260; i++) {
            double a = rr.nextDouble() * Math.PI * 2;
            float d = radius * (float) Math.sqrt(rr.nextFloat());
            q.setColor(rr.nextBoolean() ? 0xFF000000 : 0xFFFF8A80);
            q.setAlpha(10 + rr.nextInt(22));
            c.drawCircle((float) (d * Math.cos(a)), (float) (d * Math.sin(a)), Math.max(0.6f, radius * 0.012f), q);
        }
        c.restore();
        // the wet edge, up and to the left
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeCap(Paint.Cap.ROUND);
        q.setStrokeWidth(radius * 0.05f);
        q.setColor(0xFFFFFFFF);
        q.setAlpha(lit ? 62 : 34);
        float hr = radius * 0.7f;
        c.drawArc(new RectF(-hr, -hr, hr, hr), 198, 62, false, q);
        // a thin dark rim holds the shape against a bright sky
        q.setStrokeWidth(Math.max(1f, 1.1f * dp));
        q.setColor(DRIED);
        q.setAlpha(150);
        q.setPathEffect(new CornerPathEffect(radius * 0.075f));
        c.drawPath(body, q);
        q.setPathEffect(null);
        // chips out of the rim
        q.setStyle(Paint.Style.FILL);
        q.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        for (int i = 0; i < 9; i++) {
            double a = rr.nextDouble() * Math.PI * 2;
            float d = radius * (0.84f + rr.nextFloat() * 0.18f);
            c.drawCircle((float) (d * Math.cos(a)), (float) (d * Math.sin(a)), radius * (0.014f + rr.nextFloat() * 0.03f), q);
        }
        q.setXfermode(null);
        // the well the icon sits in
        q.setColor(WELL);
        q.setAlpha(lit ? 205 : 196);
        c.drawCircle(0, 0, radius * 0.54f, q);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(Math.max(1.2f * dp, radius * 0.04f));
        q.setColor(lit ? HOT : DRIED);
        q.setAlpha(lit ? 215 : 235);
        c.drawCircle(0, 0, radius * 0.54f, q);
        return b;
    }

    // ---- the icons: stencil-cut, in a box of about -30..30, in bone ----

    private void rect(Canvas c, float l, float t, float rr, float b) { c.drawRect(l, t, rr, b, ink); }

    /** Four pieces of a ring, as a stencil would cut it. */
    private void brokenRing(Canvas c, float r0, float r1, float gapDeg, float rotDeg) {
        float mid = (r0 + r1) / 2f, w = r1 - r0;
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(w);
        ink.setStrokeCap(Paint.Cap.BUTT);
        r.set(-mid, -mid, mid, mid);
        for (int i = 0; i < 4; i++) c.drawArc(r, rotDeg + i * 90 + gapDeg / 2f, 90 - gapDeg, false, ink);
        ink.setStyle(Paint.Style.FILL);
    }

    private void poly(Canvas c, int shape) { c.drawPath(cut[shape], ink); }

    private void bag(Canvas c, float l, float t, float w) { r.set(l, t, l + w, t + 10); c.drawRoundRect(r, 4, 4, ink); }

    /** morph: 0..1 of the icon's own change. saw: the running saw's phase 0..1, or -1 when it is still. */
    private void icon(Canvas c, int which, float morph, float saw, int fullAlpha) {
        int a = ink.getAlpha();   // read first: setColor would put it back to full
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(BONE);
        ink.setAlpha(a);
        switch (which) {
            case FIRE_HIP: case FIRE_AIMED: {
                // from the hip the ring is wide; aimed, it closes in and its dot goes red
                boolean aimed = which == FIRE_AIMED;
                float t = aimed ? 1f : 0f, r0 = 15 - 7 * t, r1 = 22 - 8 * t, far = 32 - 6 * t, near = 23 - 6 * t;
                brokenRing(c, r0, r1, 24, 45);
                rect(c, -3.5f, -far, 3.5f, -near); rect(c, -3.5f, near, 3.5f, far); rect(c, -far, -3.5f, -near, 3.5f); rect(c, near, -3.5f, far, 3.5f);
                if (aimed) { ink.setColor(HOT); ink.setAlpha(a); }
                c.drawCircle(0, 0, 3.3f, ink);
                break;
            }
            case AIM_OFF: case AIM_ON: {
                // iron sights: the rear notch, and the front post that rises into it
                poly(c, SIGHTS);
                float m = which == AIM_ON ? Math.max(morph, 0.0001f) : 0f;
                if (which == AIM_ON) { ink.setColor(HOT); ink.setAlpha(a); } else ink.setAlpha(Math.round(a * 0.6f));
                float top = -28 + 14 * m;
                rect(c, -4.5f, top, 4.5f, top + 14 + 6 * m);
                break;
            }
            case COVER: {
                bag(c, -33, 8, 25); bag(c, -4, 8, 25); bag(c, 23, 8, 10);
                bag(c, -24, -5, 25); bag(c, 5, -5, 25);
                rect(c, -29, 21, 29, 26);
                ink.setAlpha(Math.round(a * 0.75f));
                r.set(-11, -21, 11, 3); c.drawArc(r, 180, 180, true, ink);
                break;
            }
            case ROLL: {
                ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(10); ink.setStrokeCap(Paint.Cap.BUTT);
                r.set(-19, -17, 19, 21); c.drawArc(r, 170, 200, false, ink);
                ink.setStyle(Paint.Style.FILL);
                poly(c, ROLL_HEAD);
                rect(c, -30, 22, 30, 27);
                break;
            }
            case RUN: {
                poly(c, RUN_A);
                poly(c, RUN_B);
                break;
            }
            case USE: {
                // an ammo crate, braced, and the way down to it
                ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(5.5f); ink.setStrokeJoin(Paint.Join.MITER);
                c.drawRect(-24, 4, 24, 24, ink);
                c.drawLine(-24, 4, -8, 24, ink); c.drawLine(24, 4, 8, 24, ink);
                ink.setStyle(Paint.Style.FILL);
                poly(c, USE_ARROW);
                break;
            }
            case MELEE: case MELEE_ON: {
                // the saw: its motor, its bar, its teeth (they run while it is held)
                rect(c, -30, -6, -16, 6);
                r.set(-14, 2, 34, 18); c.drawRoundRect(r, 8, 8, ink);
                boolean on = which == MELEE_ON || saw >= 0;
                if (on) { ink.setColor(HOT); ink.setAlpha(a); }
                float shift = saw >= 0 ? saw * 11f : 0f;
                c.save();
                c.clipRect(-14, -9, 31, 3);
                c.translate(shift, 0);
                c.drawPath(teeth, ink);
                c.restore();
                if (on) { poly(c, SPARK_A); poly(c, SPARK_B); poly(c, SPARK_C); }
                break;
            }
            case RELOAD: {
                // the reload bar: its frame, the sweet spot, the marker
                ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(4);
                c.drawRect(-29, -7, 29, 7, ink);
                ink.setStyle(Paint.Style.FILL);
                ink.setAlpha(Math.round(a * 0.55f)); rect(c, 4, -5, 18, 5);
                ink.setAlpha(a); rect(c, 4, -5, 9, 5);
                poly(c, RELOAD_BASE);
                ink.setColor(HOT); ink.setAlpha(a); rect(c, -13, -17, -7, 17);
                break;
            }
            case EYE: {
                ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(6); ink.setStrokeJoin(Paint.Join.MITER);
                poly(c, EYE_CUT);
                ink.setStyle(Paint.Style.FILL);
                rect(c, -3.5f, -8, 3.5f, 8);
                break;
            }
            case WEAPONS: {
                // the cross of the pad, each arm an arrowed slot
                poly(c, CROSS_UP); poly(c, CROSS_DOWN); poly(c, CROSS_LEFT); poly(c, CROSS_RIGHT);
                break;
            }
            case STICK: {
                // a plain hub: a thin ring and a sunk disc. No cross: only Weapons is the pad's cross.
                ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(3.5f);
                c.drawCircle(0, 0, 19, ink);
                ink.setStyle(Paint.Style.FILL);
                ink.setAlpha(Math.round(a * 0.5f));
                c.drawCircle(0, 0, 10, ink);
                break;
            }
            case TACCOM: {
                // a field radio and its aerial, and the signal
                ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(5);
                c.drawRect(-18, -2, 8, 22, ink);
                ink.setStyle(Paint.Style.FILL);
                rect(c, -12, 4, 2, 9); rect(c, -12, 13, -6, 17); rect(c, -3, 13, 3, 17);
                rect(c, 13, -28, 18, -2);
                ink.setStyle(Paint.Style.STROKE); ink.setStrokeWidth(5); ink.setStrokeCap(Paint.Cap.BUTT);
                r.set(-17, -22, 11, 6); c.drawArc(r, 222, 96, false, ink);
                ink.setAlpha(Math.round(a * 0.7f));
                r.set(-27, -32, 21, 16); c.drawArc(r, 228, 78, false, ink);
                ink.setStyle(Paint.Style.FILL);
                break;
            }
            case ZOOM: {
                brokenRing(c, 14, 22, 18, 0);
                rect(c, -1.5f, -14, 1.5f, 14); rect(c, -14, -1.5f, 14, 1.5f);
                break;
            }
            case GRENADE: {
                c.drawCircle(0, 6, 15, ink);
                rect(c, -6, -18, 6, -8); rect(c, 4, -22, 18, -17); rect(c, 14, -22, 18, -8);
                break;
            }
            case PISTOL: poly(c, PISTOL_CUT); break;
            case RIFLE: poly(c, RIFLE_CUT); break;
            case SHOTGUN: {
                poly(c, SHOTGUN_CUT);
                rect(c, -2, 5, 18, 10);
                break;
            }
            case PAUSE: rect(c, -11, -14, -3, 14); rect(c, 3, -14, 11, 14); break;
            case SCORES: rect(c, -16, -13, 16, -8); rect(c, -16, -2.5f, 16, 2.5f); rect(c, -16, 8, 5, 13); break;
            case PANEL: c.drawCircle(-14, 0, 4.5f, ink); c.drawCircle(0, 0, 4.5f, ink); c.drawCircle(14, 0, 4.5f, ink); break;
            case ARROW_UP: case ARROW_DOWN: case ARROW_LEFT: case ARROW_RIGHT: {
                // one solid arrowhead, cut once pointing up and turned to its way
                c.save();
                c.rotate(which == ARROW_UP ? 0 : which == ARROW_DOWN ? 180 : which == ARROW_LEFT ? 270 : 90);
                poly(c, ARROW_CUT);
                c.restore();
                break;
            }
            case TAG_LT: case TAG_LB: case TAG_RB: case TAG_RT: {
                ink.setTypeface(pipFace);
                ink.setTextAlign(Paint.Align.CENTER);
                ink.setTextSize(42);
                tagLetters[0] = which == TAG_LT || which == TAG_LB ? 'L' : 'R';
                tagLetters[1] = which == TAG_LT || which == TAG_RT ? 'T' : 'B';
                c.drawText(tagLetters, 0, 2, 0, -(ink.ascent() + ink.descent()) / 2f, ink);
                break;
            }
            case LETTER_A: case LETTER_B: case LETTER_X: case LETTER_Y: {
                // in a menu A chooses and B goes back: no picture of a fight, only what the game's prompts call it
                ink.setTypeface(pipFace);
                ink.setTextAlign(Paint.Align.CENTER);
                ink.setTextSize(40);
                pipLetter[0] = which == LETTER_A ? 'A' : which == LETTER_B ? 'B' : which == LETTER_X ? 'X' : 'Y';
                c.drawText(pipLetter, 0, 1, 0, -(ink.ascent() + ink.descent()) / 2f, ink);
                break;
            }
            default: break;
        }
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(BONE);
        ink.setAlpha(a);
    }
}
