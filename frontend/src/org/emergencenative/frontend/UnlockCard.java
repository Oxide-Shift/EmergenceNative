// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayDeque;

/**
 * "Achievement unlocked": the console's pop-and-unroll, in iron and blood. Its own motion, not the music card's.
 *
 *   0?300 ms     the orb (the achievement's picture in a cog with two teeth broken off) pops in with a
 *                quarter turn, overshooting; at 180 ms a flash, two rings and a burst of embers, and the
 *                sound's strike
 *   300?640 ms   the plate unrolls out of the orb towards its full width; the cog rolls along to its seat,
 *                grinding sparks from its foot, the leading edge white-hot; it locks open with a flash
 *   620?940 ms   "Achievement unlocked" and the name burn in behind a hot edge
 *   820 ms       the gamerscore lands whole, punched in large and cooling from white-hot to ember, with the
 *                sound's two tones
 *   960?1240 ms  light runs once across the iron
 *   to 6100 ms   it holds; then the words go, the plate rolls back into the orb, and the orb swells and
 *                pops out (to 6650 ms), and a short gap before the next one
 *
 * The plate is opaque, so it reads over any picture. The orb pops where the card is anchored (the middle
 * when centred, as the games mostly ask) and the plate unrolls from there. Two unlocks in a row each get
 * their card; any more are gathered into one last card that counts them. With reduced motion the card
 * simply fades in and out. One sound (made here from arithmetic, nothing recorded or borrowed). The copy
 * on the lower screen beside a game is silent: the card over the game rings.
 */
final class UnlockCard extends View {
    private static final long POP = 180, POP_END = 300, UNFURL_END = 640, SCORE = 820, HOLD_END = 6100, END = 6650, GAP = 350;
    private static final int SPARKS = 44;

    private static final class Entry { String name, text, game; int score, more; Bitmap picture; }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG), eyebrow = new TextPaint(Paint.ANTI_ALIAS_FLAG), points = new TextPaint(Paint.ANTI_ALIAS_FLAG),
            about = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    /**
     * What it was for, under the name, in up to two lines (owner, 2026-12-05: "the achievement unlock should have like a
     * brief description of what it is ... I don't wanna have to open a menu to go 'what'd I just unlock'").
     */
    private String[] aboutLines = new String[0];
    private final Path slab = new Path(), cog = new Path(), notch = new Path();
    private final RectF dst = new RectF();
    private final float[] seed = new float[SPARKS * 3];
    private final ArrayDeque<Entry> waiting = new ArrayDeque<>();
    private Entry now;
    private String shown = "", head = "", score = "";
    private long since = -1;
    private float width;
    private Shader sheen, pocket;
    private boolean rang;

    private static final int BACK = 0xFF100E0E, IRON = 0xFF302725, HOT = 0xFFFFD0A2, SCORE_PLATE = 0xFF1A1514;

    UnlockCard(Context c) { this(c, 0.5f); }

    UnlockCard(Context c, float size) {
        super(c);
        K = size;
        Ui.init(c);
        eyebrow.setTypeface(Ui.MEDIUM); eyebrow.setTextSize(d(13.5f)); eyebrow.setColor(Ui.ACCENT_TEXT); eyebrow.setLetterSpacing(0.2f);
        points.setTypeface(Ui.MEDIUM); points.setTextSize(d(25f)); points.setTextAlign(Paint.Align.CENTER);
        about.setTypeface(Ui.MEDIUM); about.setTextSize(d(20.5f)); about.setColor(Ui.SECOND); about.setLetterSpacing(0.01f);
        java.util.Random r = new java.util.Random(29);
        for (int i = 0; i < seed.length; i++) seed[i] = r.nextFloat();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** The card's body is 96 high; the rest is room for the rings and embers thrown past it. */
    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(id(624), id(190)); }

    /** One unlock: its picture (null: the emblem stands in), its name, what it took, its gamerscore. Several in a row queue up. */
    void show(String name, String text, String game, int score, Bitmap picture) {
        Entry e = new Entry();
        e.name = name == null ? "" : name; e.text = text == null ? "" : text; e.game = game == null ? "" : game; e.score = Math.max(0, score); e.picture = picture;
        // One card on screen and one waiting is the most: anything after that is counted on a last card.
        Entry tail = waiting.peekLast();
        if (since >= 0 && tail != null) {
            if (tail.more > 0) { tail.more++; tail.score += e.score; return; }
            if (waiting.size() >= 1) { e.more = 1; e.picture = null; }
        }
        waiting.add(e);
        if (since < 0) next();
    }

    void show(Achievements.Item it, Games.Game g) {
        Bitmap pic = it.icon != null ? BitmapFactory.decodeFile(it.icon.getPath()) : null;
        show(it.label, it.text, g == null ? "" : g.title, it.score, pic);
    }

    /** Called each time a card starts (the lower screen uses it to wake itself). */
    Runnable onShow;
    /** No sound: the copy on the lower screen beside a game whose own card (over the game) already rings. */
    boolean silent;
    /** This card is on a second screen beside the game: the host then shows none over the game (one card per unlock). */
    boolean lower;
    private static java.lang.ref.WeakReference<UnlockCard> sink;

    /** The card that shows unlocks arriving from a running game (one at a time; the newest registration wins). */
    static void listen(UnlockCard card) { sink = card == null ? null : new java.lang.ref.WeakReference<>(card); }

    /**
     * The game has just handed over its unlock list. Whatever is unlocked now and was not the last time is
     * new: it is remembered, and shown if a card is listening. The first list ever seen is only remembered.
     */
    static void arrived(Context c, Games.Game g) {
        Achievements.Set s = Achievements.load(c, g);
        if (s == null) return;
        android.content.SharedPreferences sp = Prefs.get(c);
        String key = "unlocksSeen_" + g.id, seen = sp.getString(key, null);
        StringBuilder all = new StringBuilder(",");
        java.util.ArrayList<Achievements.Item> fresh = new java.util.ArrayList<>();
        // The first list ever seen for a game is only remembered, except unlocks from the last two minutes: those are
        // new right now (the first unlock of a game's first session came only as that first list, so the lower screen
        // stayed quiet and the card showed over the game instead; owner, 2026-12-04, Gears 2).
        long recent = System.currentTimeMillis() - 2 * 60 * 1000L;
        for (Achievements.Item it : s.items) {
            if (it.at == 0) continue;
            all.append(it.id).append(",");
            if (seen != null ? !seen.contains("," + it.id + ",") : it.at > recent) fresh.add(it);
        }
        sp.edit().putString(key, all.toString()).apply();
        UnlockCard card = sink == null ? null : sink.get();
        if (card == null || !card.isAttachedToWindow() || fresh.isEmpty()) return;
        for (Achievements.Item it : fresh) card.show(it, g);
        // Shown on the lower screen: tell the game's host, which holds back its own card over the game for a moment
        // waiting for exactly this (GameHostActivity.UNLOCK_SHOWN). Without it (no lower screen, the launcher gone) the
        // host shows the card over the game as before.
        if (card.lower) c.sendBroadcast(new android.content.Intent("org.emergencenative.host.UNLOCK_SHOWN").setPackage(c.getPackageName()).putExtra("game", g.id));
    }

    /** The overlay's test button: a sample unlock on the listening card, announced like a real one. */
    static void sample(Context c, Games.Game g) {
        UnlockCard card = sink == null ? null : sink.get();
        if (card == null || !card.isAttachedToWindow()) return;
        Achievements.Set s = Achievements.orPlaceholder(c, g);
        if (s == null || s.items.isEmpty()) card.show(T.t("Brothers to the End"), T.t("Finish what was started"), g.title, 50, null);
        else card.show(s.items.get(0), g);
        if (card.lower) c.sendBroadcast(new android.content.Intent("org.emergencenative.host.UNLOCK_SHOWN").setPackage(c.getPackageName()).putExtra("game", g.id));
    }

    private void next() {
        now = waiting.poll();
        if (now == null) { since = -1; return; }
        if (onShow != null) onShow.run();
        String name = now.more > 0 ? "+" + now.more + T.t(" more") : now.name;
        head = (now.more > 0 ? T.t("Achievements unlocked") : T.t("Achievement unlocked")).toUpperCase(java.util.Locale.getDefault());
        // The display face has letters and digits only. A name with an apostrophe or a comma in it is set in
        // the plain bold face instead, so nothing the game wrote goes missing.
        boolean plain = !name.matches("[A-Za-z0-9 ]*") || !Ui.locust;
        title.setTypeface(plain ? Ui.MEDIUM : Ui.DISPLAY);
        title.setTextSize(d(plain ? 23f : 19.5f));
        title.setLetterSpacing(plain ? 0.01f : 0.03f);
        title.setColor(Ui.TEXT);
        shown = TextUtils.ellipsize(plain ? name : name.toUpperCase(java.util.Locale.ROOT), title, d(360), TextUtils.TruncateAt.END).toString();
        score = now.score > 0 ? now.score + " G" : "";
        float text = Math.max(title.measureText(shown), eyebrow.measureText(head));
        String what = now.more > 0 ? "" : now.text.trim().replaceAll("\\s+", " ");
        float side = d(104) + d(now.score > 0 ? 112 : 28);
        if (!what.isEmpty()) text = Math.max(text, Math.min(about.measureText(what), d(592) - side));
        width = Math.max(d(420), Math.min(d(592), side + text));
        aboutLines = what.isEmpty() ? new String[0] : lines(what, width - side);
        since = SystemClock.uptimeMillis();
        rang = false;
        announceForAccessibility(now.more > 0 ? T.t("Achievements unlocked") + ", " + name
                : T.t("Achievement unlocked, ") + now.name + ". " + now.text + (now.score > 0 ? ", " + now.score + T.t(" gamerscore") : ""));
        invalidate();
    }

    /** The description in one line, or two broken at a space, the second shortened with an ellipsis if it must be. */
    private String[] lines(String s, float room) {
        if (about.measureText(s) <= room) return new String[]{s};
        int cut = about.breakText(s, true, room, null);
        int space = s.lastIndexOf(' ', cut);
        if (space > cut / 3) cut = space;
        String first = s.substring(0, cut).trim(), rest = s.substring(cut).trim();
        return new String[]{first, TextUtils.ellipsize(rest, about, room, TextUtils.TruncateAt.END).toString()};
    }

    /** Half the plate's height: taller for each line of description. */
    private float half() { return d(aboutLines.length == 0 ? 48 : aboutLines.length == 1 ? 64 : 80); }

    /**
     * The card's scale. 1 is the design size; the 360's own notice took about 9% of the picture's height and a
     * third of its width, and this card keeps to that (its lettering a little larger, to stay readable on a
     * handheld's screen).
     */
    /** Size against the 360's notice: 0.5 matches it on the main screen; the lower screen's copy is a little larger (a small screen). */
    private final float K;
    private float d(float v) { return Ui.dpf(v) * K; }
    private int id(float v) { return Math.round(d(v)); }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }
    private static float ease(float v) { return Ui.OUT.getInterpolation(clamp(v)); }
    private static int mix(int a, int b, float k) {
        k = clamp(k);
        int r = 0;
        for (int s = 0; s < 32; s += 8) {
            int x = (a >>> s) & 0xFF, y = (b >>> s) & 0xFF;
            r |= Math.round(x + (y - x) * k) << s;
        }
        return r;
    }

    /** Which side the card is anchored to, from where its parent placed it: 1 right, -1 left, 0 centred. */
    private int side() {
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (!(lp instanceof FrameLayout.LayoutParams)) return 1;
        int g = ((FrameLayout.LayoutParams) lp).gravity;
        if (g == -1) return -1;
        g = Gravity.getAbsoluteGravity(g, getLayoutDirection()) & Gravity.HORIZONTAL_GRAVITY_MASK;
        return g == Gravity.RIGHT ? 1 : g == Gravity.LEFT ? -1 : 0;
    }

    private static float backOut(float v, float k) { v = clamp(v) - 1f; return 1f + (k + 1f) * v * v * v + k * v * v; }

    @Override protected void onDraw(Canvas c) {
        if (since < 0 || now == null) return;
        long t = SystemClock.uptimeMillis() - since;
        if (t >= END + GAP) { next(); return; }
        if (t >= END) { postInvalidateDelayed(END + GAP - t); return; }
        boolean still = Ui.still(), leaving = t > HOLD_END;
        float o = leaving ? (t - HOLD_END) / (float) (END - HOLD_END) : 0f;

        int side = side();
        float pad = d(16), l, r;
        if (side > 0) { r = getWidth() - pad; l = r - width; }
        else if (side < 0) { l = pad; r = l + width; }
        else { l = (getWidth() - width) / 2f; r = l + width; }
        float cy = getHeight() / 2f, pw = d(52), medalR = d(33);
        float px = side > 0 ? r : side < 0 ? l : (l + r) / 2f;
        float o0 = Math.max(l + pw, Math.min(r - pw, px));   // where the orb pops

        // Every phase as a number from 0 to 1.
        float pop, unfurl, eyeK, nameK, textA;
        if (still) {
            pop = unfurl = eyeK = nameK = 1f;
            textA = t < 220 ? t / 220f : leaving ? 1f - clamp(o / 0.55f) : 1f;
        } else if (!leaving) {
            pop = backOut(t / 300f, 2.4f);
            unfurl = backOut((t - POP_END) / 340f, 1.1f);
            if (t < POP_END) unfurl = 0f;
            eyeK = ease((t - 620) / 220f);
            nameK = ease((t - 680) / 260f);
            textA = 1f;
        } else {
            eyeK = nameK = 1f;
            textA = 1f - ease(o / 0.25f);
            unfurl = 1f - ease((o - 0.15f) / 0.45f);
            float q = clamp((o - 0.6f) / 0.4f);
            pop = 1f - q * q * (2.6f * q - 1.6f);   // a small swell, then gone
        }
        if (!rang && !still && !leaving && t >= 40) { rang = true; if (!silent && !UiFeedback.unlocked(getContext())) Sound.play(getContext()); }

        float plateL = (o0 - pw) + (l - (o0 - pw)) * unfurl, plateR = (o0 + pw) + (r - (o0 + pw)) * unfurl;
        float orbX = plateL + pw;
        boolean popped = !still && !leaving && t >= POP;
        float sincePop = t - POP, sinceOpen = t - UNFURL_END;

        if (still) c.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * clamp(textA)));
        p.setShader(null); p.setStyle(Paint.Style.FILL);

        // The plate, unrolled out of the orb.
        if (unfurl > 0.001f) {
            float half = half() * ease(unfurl * 5f);
            float top = cy - half, bottom = cy + half, cut = d(13) * ease(unfurl * 5f);
            Plate.outline(slab, plateL, top, plateR, bottom, cut);
            p.setStyle(Paint.Style.STROKE);
            for (int k = 4; k >= 1; k--) { p.setStrokeWidth(d(3f) * k); p.setColor(Ui.alpha(0xFF000000, 0.11f)); c.drawPath(slab, p); }
            p.setStyle(Paint.Style.FILL); p.setColor(BACK);
            c.drawPath(slab, p);
            c.save();
            c.clipPath(slab);
            if (pocket == null) pocket = new LinearGradient(0, 0, d(150), 0, new int[]{0xFF3E1519, 0xFF24100F, BACK}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            c.save(); c.translate(plateL, 0); p.setShader(pocket); c.drawRect(0, top, d(150), bottom, p); p.setShader(null); c.restore();
            if (now.score > 0) {
                float sl = r - d(98);
                notch.rewind();
                notch.moveTo(sl + d(12), top); notch.lineTo(r, top); notch.lineTo(r, bottom); notch.lineTo(sl, bottom); notch.close();
                p.setColor(SCORE_PLATE); c.drawPath(notch, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d(1.4f)); p.setColor(Ui.alpha(Ui.BLOOD, 0.9f));
                c.drawLine(sl + d(12), top, sl, bottom, p);
                p.setStyle(Paint.Style.FILL);
            }
            // One run of light from the medal outward.
            if (sheen == null) sheen = new LinearGradient(0, 0, d(130), 0, new int[]{0, 0x40FFE0B0, 0}, null, Shader.TileMode.CLAMP);
            if (!still && !leaving && t > 960 && t < 1240) {
                float q = ease((t - 960) / 280f);
                float sx = l - d(130) + (width + d(260)) * q;
                c.save(); c.translate(sx, 0); c.skew(-0.35f, 0);
                p.setShader(sheen); p.setColor(0xFFFFFFFF);
                c.drawRect(0, top - d(60), d(130), bottom + d(60), p);
                p.setShader(null); c.restore();
            }
            p.setColor(Ui.alpha(Ui.BLOOD, 0.95f)); c.drawRect(plateL, bottom - d(2), plateR, bottom, p);
            // The leading edge runs hot while it unrolls, then cools to blood.
            float edgeHeat = still ? 0f : leaving ? 0.6f : 1f - clamp(sinceOpen / 500f);
            p.setColor(mix(Ui.BLOOD_HOT, HOT, edgeHeat)); c.drawRect(plateR - d(4), top, plateR, bottom, p);
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.09f)); c.drawRect(plateL, top, plateR, top + d(1), p);
            c.restore();
            // The clunk as it locks open: the outline flashes.
            float flash = !still && !leaving && sinceOpen >= 0 ? (float) Math.exp(-sinceOpen / 170.0) : 0f;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d(1.5f)); p.setColor(mix(IRON, HOT, flash * 0.8f));
            c.drawPath(slab, p);
            p.setStyle(Paint.Style.FILL);
        }

        // The pop's light, behind the orb.
        if (popped && sincePop < 380) {
            float q = sincePop / 380f;
            for (int k = 3; k >= 1; k--) { p.setColor(Ui.alpha(HOT, 0.22f * (1f - q))); c.drawCircle(o0, cy, medalR * (0.9f + 0.6f * k * (0.5f + q)), p); }
        }

        if (!still) embers(c, t, leaving, o, o0, orbX, cy, medalR, l + pw, pw, r);

        // The orb: pops in with a quarter turn, then rolls to its seat as the plate unrolls (only the cog turns;
        // the picture stays upright).
        if (pop > 0.01f) {
            float spin = still ? 0f : -90f * (1f - Math.min(1f, pop)) + (orbX - o0) / medalR * 57.3f;
            float heat = popped ? (float) Math.exp(-sincePop / 240.0) : 0f;
            if (!still && !leaving && sinceOpen >= 0) heat = Math.max(heat, 0.5f * (float) Math.exp(-sinceOpen / 200.0));
            c.save();
            c.scale(pop, pop, orbX, cy);
            medal(c, orbX, cy, medalR, clamp(pop * 3f), heat, spin);
            c.restore();
            if (popped) for (int k = 0; k < 2; k++) {
                float q = (sincePop - k * 90) / 460f;
                if (q <= 0f || q >= 1f) continue;
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d(k == 0 ? 3f : 1.6f) * (1f - q));
                p.setColor(Ui.alpha(k == 0 ? HOT : Ui.EMBER, 0.9f * (1f - q)));
                c.drawCircle(o0, cy, medalR + d(k == 0 ? 36 : 54) * ease(q), p);
                p.setStyle(Paint.Style.FILL);
            }
            if (leaving && o > 0.6f) {
                float q = clamp((o - 0.75f) / 0.25f);
                if (q > 0f && q < 1f) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d(2f) * (1f - q));
                    p.setColor(Ui.alpha(HOT, 0.8f * (1f - q)));
                    c.drawCircle(orbX, cy, medalR * (0.6f + 0.9f * q), p);
                    p.setStyle(Paint.Style.FILL);
                }
            }
        }

        // The words, burned in from the medal outward, clipped to the plate.
        if (unfurl > 0.85f && textA > 0.01f) {
            float tx = l + d(102), textRight = r - d(now.score > 0 ? 106 : 22);
            eyebrow.setAlpha(Math.round(255 * (still ? 1f : textA)));
            title.setAlpha(Math.round(255 * (still ? 1f : textA)));
            c.save(); c.clipRect(plateL, 0, plateR, getHeight());
            int n = aboutLines.length;
            float eb = cy - d(n == 0 ? 12 : n == 1 ? 30 : 45), nb = eb + d(31);
            words(c, head, eyebrow, tx, eb, textRight, eyeK, eb - d(18), eb + d(6));
            words(c, shown, title, tx, nb, textRight, nameK, nb - d(25), nb + d(n == 0 ? 11 : 7));
            if (n > 0) {
                about.setAlpha(Math.round(255 * (still ? 1f : textA)));
                for (int i = 0; i < n; i++) {
                    float ab = nb + d(33 + 26 * i);
                    words(c, aboutLines[i], about, tx, ab, textRight, still || leaving ? 1f : ease((t - 780 - 90 * i) / 300f), ab - d(22), ab + d(7));
                }
            }
            if (now.score > 0 && (still || leaving || t >= SCORE)) {
                float q = still || leaving ? 1f : (t - SCORE) / 200f;
                float punch = 1f + 0.22f * (1f - ease(q));
                float sx = r - d(50);
                if (!still && !leaving && q < 1.6f) {
                    p.setColor(Ui.alpha(Ui.EMBER, 0.3f * clamp(1f - q / 1.6f)));
                    c.drawCircle(sx, cy, d(30), p);
                }
                points.setColor(still || leaving ? Ui.EMBER : mix(0xFFFFFFFF, Ui.EMBER, (t - SCORE) / 420f));
                points.setAlpha(Math.round(255 * (still ? 1f : textA)));
                c.save(); c.scale(punch, punch, sx, cy);
                c.drawText(score, sx, cy + d(8), points);
                c.restore();
            }
            c.restore();
        }
        if (still) {
            c.restore();
            if (t < 220 || leaving) postInvalidateOnAnimation();
            else postInvalidateDelayed(HOLD_END - t + 1);
            return;
        }
        postInvalidateOnAnimation();
    }

    /** Embers: a burst from the pop, grinding sparks thrown back from under the rolling cog, a few as it goes. */
    private void embers(Canvas c, long t, boolean leaving, float o, float o0, float orbX, float cy, float medalR, float seat, float pw, float r) {
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < SPARKS; i++) {
            float a = seed[i * 3], b = seed[i * 3 + 1], s = seed[i * 3 + 2];
            int col = i % 4 == 0 ? 0xFFFFFFFF : i % 4 == 1 ? HOT : Ui.EMBER;
            float x, y, life, size;
            if (leaving) {
                if (i >= 14) continue;
                life = (o - 0.7f - a * 0.1f) / 0.3f;
                if (life <= 0f || life >= 1f) continue;
                double ang = Math.PI * 2 * b;
                float dist = d(18 + 34 * s) * ease(life);
                x = orbX + (float) Math.cos(ang) * dist; y = cy + (float) Math.sin(ang) * dist + d(16) * life * life;
                size = d(0.9f + 1.4f * s);
            } else if (i < 26) {
                if (t <= POP) continue;
                life = (t - POP) / (460f + 400f * a);
                if (life >= 1f) continue;
                double ang = Math.PI * 2 * b;
                float dist = d(30 + 70 * s) * ease(life);
                x = o0 + (float) Math.cos(ang) * dist; y = cy + (float) Math.sin(ang) * dist * 0.75f + d(28) * life * life;
                size = d(1f + 2f * a);
            } else {
                // Grinding: struck from the foot of the cog while it rolls, thrown back the way it came.
                float born = POP_END + a * 300f;
                life = (t - born) / (300f + 260f * s);
                if (life <= 0f || life >= 1f) continue;
                float ub = backOut((born - POP_END) / 340f, 1.1f), travel = seat - o0;
                if (Math.abs(travel) < d(4)) {
                    // Nowhere to roll (popped at its own seat): the sparks come off the unrolling edge instead.
                    x = (o0 + pw) + (r - (o0 + pw)) * ub + d(26) * life * (0.4f + b);
                } else {
                    x = o0 + travel * ub - Math.signum(travel) * d(30) * life * (0.5f + b);
                }
                y = cy + medalR * 0.85f - d(18) * life * (0.3f + s) + d(30) * life * life;
                size = d(0.8f + 1.4f * s);
            }
            p.setColor(Ui.alpha(col, (1f - life) * 0.95f));
            c.drawCircle(x, y, size * (1f - life * 0.5f), p);
        }
    }

    /** The achievement's picture in a cog with two teeth broken off; the emblem when the game gave no picture. */
    private void medal(Canvas c, float x, float y, float rad, float a, float heat, float spin) {
        cog.rewind();
        int teeth = 12;
        for (int i = 0; i < teeth * 2; i++) {
            double ang = Math.PI * i / teeth - Math.PI / 2 + Math.toRadians(spin);
            boolean tooth = i % 2 == 0 && i != 6 && i != 16;   // two teeth missing: a cog that has seen use
            float rr = tooth ? rad : rad * 0.87f;
            for (int k = 0; k < 2; k++) {
                double at = ang + (k == 0 ? -0.075 : 0.075);
                float px = x + (float) Math.cos(at) * rr, py = y + (float) Math.sin(at) * rr;
                if (i == 0 && k == 0) cog.moveTo(px, py); else cog.lineTo(px, py);
            }
        }
        cog.close();
        p.setStyle(Paint.Style.FILL); p.setShader(null);
        p.setColor(Ui.alpha(0xFF000000, 0.55f * a)); c.drawCircle(x, y + rad * 0.12f, rad * 1.04f, p);
        p.setColor(Ui.alpha(mix(0xFF5C4A42, HOT, heat), a)); c.drawPath(cog, p);
        p.setColor(Ui.alpha(0xFF241A18, a)); c.drawCircle(x, y, rad * 0.8f, p);
        float in = rad * 0.7f;
        if (now.picture != null && !now.picture.isRecycled()) {
            c.save();
            cog.rewind(); cog.addCircle(x, y, in, Path.Direction.CW);
            c.clipPath(cog);
            dst.set(x - in, y - in, x + in, y + in);
            p.setAlpha(Math.round(255 * a));
            c.drawBitmap(now.picture, (Rect) null, dst, p);
            p.setAlpha(255);
            c.restore();
        } else {
            p.setColor(Ui.alpha(0xFF1A0E0C, a)); c.drawCircle(x, y, in, p);
            Art.omen(c, p, x, y, in * 0.72f, Ui.alpha(0xFFE0353F, a), Ui.alpha(0xFF160405, a), 0);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d(2f)); p.setColor(Ui.alpha(mix(Ui.BLOOD_HOT, HOT, heat), a));
        c.drawCircle(x, y, in + d(1), p);
        p.setStyle(Paint.Style.FILL);
    }

    private void words(Canvas c, String s, TextPaint paint, float x, float baseline, float limit, float k, float clipTop, float clipBottom) {
        if (k <= 0.01f) return;
        float w = Math.min(paint.measureText(s), limit - x), edge = x + (w + d(6)) * k;
        c.save();
        c.clipRect(x - d(2), clipTop, edge, clipBottom);
        c.drawText(s, x, baseline, paint);
        c.restore();
        if (k < 0.995f) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.alpha(Ui.EMBER, 0.35f)); c.drawRect(edge - d(8), clipTop + d(3), edge, clipBottom - d(3), p);
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.9f)); c.drawRect(edge - d(1.5f), clipTop + d(3), edge, clipBottom - d(3), p);
        }
    }

    /**
     * The unlock sound, computed once and started 140 ms before the pop: a short rising intake, then on the
     * pop a low struck-iron thud with a burst of grit, then as the score lands two bell-like tones a fifth
     * apart, each with a slightly sharp overtone so it rings like metal rather than a chime. About 1.4 seconds,
     * kept under the game's own sound.
     */
    static final class Sound {
        private static short[] pcm;
        private static final int RATE = 44100;
        private static final double STRIKE = 0.14, TONES = 0.92;

        private static synchronized short[] make() {
            if (pcm != null) return pcm;
            int n = (int) (RATE * 2.0);
            short[] out = new short[n];
            java.util.Random noise = new java.util.Random(7);
            double[][] tones = {{TONES, 293.66, 0.46}, {TONES + 0.08, 440.00, 0.42}, {TONES + 0.08, 880.00, 0.12}};
            double lp = 0, phase = 0;
            for (int i = 0; i < n; i++) {
                double t = i / (double) RATE, v = 0;
                // The intake: filtered air and a rising whine that swell and stop dead at the strike.
                if (t < STRIKE + 0.02) {
                    double swell = Math.pow(Math.min(1, t / STRIKE), 2) * (t > STRIKE ? Math.max(0, 1 - (t - STRIKE) / 0.02) : 1);
                    lp += 0.12 * ((noise.nextDouble() * 2 - 1) - lp);
                    phase += 2 * Math.PI * (180 + 360 * t / STRIKE) / RATE;
                    v += swell * (0.5 * lp + 0.1 * Math.sin(phase));
                }
                double u = t - STRIKE;
                if (u >= 0) {
                    v += 0.85 * Math.exp(-u * 26) * Math.sin(2 * Math.PI * (92 - 30 * u) * u);            // the thud
                    v += 0.22 * Math.exp(-u * 70) * (noise.nextDouble() * 2 - 1);                          // grit of the hit
                }
                for (double[] k : tones) {
                    double w = t - k[0];
                    if (w < 0) continue;
                    double env = Math.min(1, w * 260) * Math.exp(-w * 4.6);
                    v += k[2] * env * (Math.sin(2 * Math.PI * k[1] * w) + 0.34 * Math.sin(2 * Math.PI * k[1] * 2.76 * w) * Math.exp(-w * 9)
                            + 0.18 * Math.sin(2 * Math.PI * k[1] * 5.4 * w) * Math.exp(-w * 16));
                }
                double fade = Math.min(1, (n - i) / (RATE * 0.08));
                out[i] = (short) Math.max(-32767, Math.min(32767, Math.round(Math.tanh(v * 0.9) * fade * 30000)));
            }
            return pcm = out;
        }

        static void play(Context c) {
            new Thread(() -> {
                try {
                    short[] s = make();
                    final AudioTrack tr = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                            .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(s.length * 2).build();
                    tr.write(s, 0, s.length);
                    tr.setVolume(0.7f);
                    tr.play();
                    Thread.sleep(2200);
                    tr.release();
                } catch (RuntimeException | InterruptedException ignored) { /* no sound is not worth a crash */ }
            }, "unlock-sound").start();
        }
    }
}
