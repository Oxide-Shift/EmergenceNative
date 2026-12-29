// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * The performance overlay in the game's top left corner (owner, 2026-12-27: "VERY important ... looks super clean when
 * it's open. Non intrusive, but gorgeous"), at three levels:
 *
 *   RATE  the frame rate, and nothing else;
 *   LITE  one line: the rate, a trace of the last seconds, frame time, graphics chip load and clock, heat;
 *   FULL  a panel: the rate with a graph, a strip of the slowest frames, and a small live graph for each of the chip's
 *         load and clock, the processor, memory, power and heat ("lots of small graphs/movement in the full one").
 *
 * No box: a soft shade that is dark behind the numbers and fades out before its end, a slanted red mark, light type.
 *
 * Where the numbers come from. Frame rate and frame times are the engine's own time of every frame (EnSurface, SDK
 * 0338), read four times a second (owner, 2026-12-28: "VERY responsive"). The graphics chip is from the line the engine
 * writes to the game's log every five seconds (PerfLine); with a runtime from before 0338 the rate is too. Processor,
 * memory, power and heat are read here once a second (this process is the game). One thread does all of it.
 *
 * What it costs. RATE draws only when its number changes, LITE eight times a second.
 * FULL keeps its small graphs gliding, drawn about 20 times a second while it is open. Nothing here takes a touch.
 */
public final class PerfHud extends View {
    public static final String EXTRA = "en.perf_hud";
    public static final int OFF = 0, RATE = 1, LITE = 2, FULL = 3;

    /** The setting as the launcher sends it: "1" the rate, "2" lite, "3" full, anything else off. */
    public static int mode(String value) { return "1".equals(value) ? RATE : "2".equals(value) ? LITE : "3".equals(value) ? FULL : OFF; }

    private static final int TEXT = 0xFFF6EEE0, MUTED = 0xB8D6C8BA, EMBER = 0xFFFFB36B, HOT = 0xFFFF7A7C, BLOOD = 0xFFE0353F, SHADE = 0xC70B0707;

    /** The last readings of one thing, oldest first. */
    private static final class Series {
        final float[] v;
        final float lo, hi, least;   // a fixed range (lo < hi), or the least span an automatic one may have
        int n;
        Shader fade, under;
        float fadeX, fadeW, underY, underH;
        int fadeColour, underColour;
        Series(int keep, float lo, float hi, float least) { v = new float[keep]; this.lo = lo; this.hi = hi; this.least = least; }
        void push(float x) {
            if (n == v.length) System.arraycopy(v, 1, v, 0, --n);
            v[n++] = x;
        }
        void clear() { n = 0; }
    }

    private final float d;
    private float u;   // one unit of the drawing: a dp, smaller where the screen is too low for the full panel
    private final int target;
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG), flat = new Paint(Paint.ANTI_ALIAS_FLAG), number = new Paint(Paint.ANTI_ALIAS_FLAG),
            label = new Paint(Paint.ANTI_ALIAS_FLAG), value = new Paint(Paint.ANTI_ALIAS_FLAG), unit = new Paint(Paint.ANTI_ALIAS_FLAG),
            line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(), area = new Path();
    private final Series fps, slow = new Series(59, 0, 0, 0), gpu = new Series(23, 0, 0, 14), clock = new Series(23, 0, 0, 140),
            cpu = new Series(23, 0, 0, 14), memory = new Series(23, 0, 0, 0.25f), power = new Series(23, 0, 0, 1.2f), heat = new Series(23, 0, 0, 2.5f);
    private int mode = OFF;
    private String shown = "", before = "";
    private int grade, gradeBefore;
    private PerfLine now;
    private float cpuNow = Float.NaN, memoryNow = Float.NaN, powerNow = Float.NaN, heatNow = Float.NaN;
    private int battery = -1, thermal;   // thermal: Android's own word on the device's heat, 0 none to 6 shutdown
    private float step = 1f, glide = 1f;   // 0 as an engine reading arrives, 1 once settled; the same for the once-a-second readings
    private ValueAnimator stepper, glider;
    private static final int DRAW_MS = 48, LIVE_MS = 250;
    private boolean live;       // the rate comes from the engine's frame times, not from its log
    private long liveAt, chipAt;
    private long drawnAt;

    /** target: the frame rate the player asked for (30, 40 or 60); readings are judged against it. */
    public PerfHud(Context c, int target) {
        super(c);
        this.target = target > 0 ? target : 30;
        fps = new Series(41, this.target * 0.55f, this.target * 1.06f, 0);
        d = u = c.getResources().getDisplayMetrics().density;
        Typeface narrow = Typeface.create("sans-serif-condensed", Typeface.BOLD), medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        number.setTypeface(narrow); number.setFontFeatureSettings("tnum"); number.setTextAlign(Paint.Align.RIGHT);
        label.setTypeface(narrow); label.setColor(MUTED); label.setLetterSpacing(0.15f);
        value.setTypeface(medium); value.setColor(TEXT); value.setFontFeatureSettings("tnum");
        unit.setTypeface(medium); unit.setColor(MUTED);
        line.setStyle(Paint.Style.STROKE); line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(GONE);
        sizes();
    }

    // ---- what it shows ----

    public int mode() { return mode; }

    /** Off, or one of the three levels. It comes in from the edge and goes back to it. */
    public void setMode(int to) {
        if (to == mode) return;
        boolean was = mode != OFF;
        mode = to;
        animate().cancel();
        if (to == OFF) {
            animate().alpha(0f).translationX(-14 * d).setDuration(180).withEndAction(() -> setVisibility(GONE)).start();
            return;
        }
        sizes();
        requestLayout();
        invalidate();
        if (was) { setAlpha(1f); setTranslationX(0f); return; }
        setVisibility(VISIBLE);
        setAlpha(0f);
        setTranslationX(-18 * d);
        animate().alpha(1f).translationX(0f).setDuration(380).setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
    }

    /** The unit and the type sizes for this level on this screen. */
    private void sizes() {
        // The full panel is 372 units high: on a low screen (a phone on its side) everything in it shrinks to fit.
        float room = getResources().getDisplayMetrics().heightPixels * 0.78f;
        u = mode == FULL ? Math.min(d, room / 372f) : d;
        number.setTextSize((mode == FULL ? 38 : 25) * u);
        number.setShadowLayer(2 * u, 0, u, 0x80000000);
        label.setTextSize(10 * u); label.setShadowLayer(2 * u, 0, u, 0x80000000);
        value.setTextSize(13 * u); value.setShadowLayer(2 * u, 0, u, 0x80000000);
        unit.setTextSize(10 * u); unit.setShadowLayer(2 * u, 0, u, 0x80000000);
        for (Series s : new Series[]{fps, gpu, clock, cpu, memory, power, heat}) { s.fade = null; s.under = null; }
        shadeFor = 0;
    }

    /**
     * A second has passed, on the main thread. line: the engine's new reading, or null when it wrote none in this
     * second. The rest are this second's own readings; NaN (or -1) for one this device does not give.
     */
    public void tick(PerfLine line, float cpuShare, float memoryGb, float watts, float degrees, int batteryPercent, int thermalStatus) {
        thermal = thermalStatus;
        float wide = wanted(), high = tall();
        if (line != null && live) {
            // The rate is known better already: only the chip's load and clock are news here.
            chipAt = SystemClock.uptimeMillis();
            if (now != null) { now.busy = line.busy; now.clock = line.clock; }
            if (line.busy >= 0) gpu.push(line.busy);
            if (line.clock > 0) clock.push(line.clock);
            line = null;
        }
        if (line != null) {
            now = line;
            fps.push(line.fps);
            slow.push(line.p95);
            if (line.busy >= 0) gpu.push(line.busy);
            if (line.clock > 0) clock.push(line.clock);
            before = shown;
            gradeBefore = grade;
            shown = PerfLine.rate(line.fps);
            grade = PerfLine.grade(line.fps, target);
        }
        cpuNow = cpuShare; memoryNow = memoryGb; powerNow = watts; heatNow = degrees; battery = batteryPercent;
        if (!Float.isNaN(cpuShare)) cpu.push(cpuShare);
        if (!Float.isNaN(memoryGb)) memory.push(memoryGb);
        if (!Float.isNaN(watts)) power.push(watts);
        if (!Float.isNaN(degrees)) heat.push(degrees);
        if (wide != wanted() || high != tall()) requestLayout();
        if (mode == OFF || !isAttachedToWindow()) { step = glide = 1f; return; }
        if (line != null) {
            if (stepper != null) stepper.cancel();
            stepper = ValueAnimator.ofFloat(0f, 1f);
            stepper.setDuration(520);
            stepper.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
            stepper.addUpdateListener(a -> { step = (Float) a.getAnimatedValue(); invalidate(); });
            stepper.start();
        }
        if (mode == FULL) {
            if (glider != null) glider.cancel();
            glider = ValueAnimator.ofFloat(0f, 1f);
            glider.setDuration(1000);
            glider.setInterpolator(new android.view.animation.LinearInterpolator());
            glider.addUpdateListener(a -> {
                // The graphs move about five units a second: 20 pictures a second show that as well as the screen's own
                // 120, which cost a game 2 fps on a tablet (2026-12-27).
                glide = (Float) a.getAnimatedValue();
                long at = SystemClock.uptimeMillis();
                if (glide >= 1f || at - drawnAt >= DRAW_MS) { drawnAt = at; invalidate(); }
            });
            glider.start();
        } else if (mode == LITE && line == null && (Math.round(degrees) != shownHeat || thermal != shownThermal)) invalidate();
    }
    private int shownHeat = Integer.MIN_VALUE, shownThermal;

    /** A reading from the engine's frame times, four times a second, on the main thread. The number changes at once: it does not roll. */
    public void live(PerfLine p) {
        if (p == null) return;
        float wide = wanted();
        if (!live) { live = true; fps.clear(); slow.clear(); }
        if (now != null) { p.busy = now.busy; p.clock = now.clock; }
        boolean news = !PerfLine.rate(p.fps).equals(shown) || PerfLine.grade(p.fps, target) != grade;
        now = p;
        fps.push(p.fps);
        slow.push(p.worst);
        shown = before = PerfLine.rate(p.fps);
        grade = gradeBefore = PerfLine.grade(p.fps, target);
        liveAt = SystemClock.uptimeMillis();
        if (stepper != null) { stepper.cancel(); stepper = null; }
        step = 1f;
        if (mode == OFF || !isAttachedToWindow()) return;
        if (wide != wanted()) requestLayout();
        if (mode != RATE || news) invalidate();
    }

    /** How far the engine's graphs have glided to their newest reading, and the same for the chip's own two. */
    private float liveStep() { return live ? Math.min(1f, (SystemClock.uptimeMillis() - liveAt) / (float) LIVE_MS) : step; }
    private float chipStep() { return live ? Math.min(1f, (SystemClock.uptimeMillis() - chipAt) / 520f) : step; }

    // ---- its size ----

    private float numberWide() { return Math.max(number.measureText("88"), number.measureText(shown)); }

    /** The pieces of the lite line after the trace: a label (or none), a value, a small unit (or none). */
    private final String[] lite = new String[12];
    private int liteCount;
    private void litePieces() {
        liteCount = 0;
        if (now == null) return;
        lite(TR_FRAME, PerfLine.ms(now.median), "ms");
        if (now.busy >= 0) lite("GPU", now.busy + "%", "");
        if (now.clock > 0) lite("", String.valueOf(now.clock), "MHz");
        if (!Float.isNaN(heatNow)) lite("", Math.round(heatNow) + "\u00b0C", "batt");
    }
    private void lite(String l, String v, String s) { lite[liteCount++] = l; lite[liteCount++] = v; lite[liteCount++] = s; }

    // The few words on the plate. Short, and the same in every language the games have: these are units and names of parts.
    private static final String TR_FRAME = "FRAME", TR_SLOWEST = "slowest", TR_OF = "OF ";

    /** Android's own warning on the device's heat, as the battery figure's colour. */
    private int heatTint() { return thermal >= 3 ? HOT : thermal >= 2 ? EMBER : TEXT; }

    /** The full panel's height: a line this device gives no reading for takes no room. */
    private float tall() {
        if (mode != FULL) return 40 * u;
        int gone = 0;
        if (now == null || now.busy < 0) gone++;
        if (now == null || now.clock <= 0) gone++;
        if (Float.isNaN(cpuNow)) gone++;
        if (Float.isNaN(memoryNow)) gone++;
        if (Float.isNaN(powerNow)) gone++;
        if (Float.isNaN(heatNow)) gone++;
        if (battery < 0) gone++;
        return (372 - 25 * gone) * u;
    }

    private float wanted() {
        if (mode == FULL) return 262 * u;
        float w = 12 * u + 3 * u + 7 * u + numberWide() + 6 * u + label.measureText("FPS");
        if (mode == LITE) {
            w += 16 * u + 70 * u;
            litePieces();
            for (int i = 0; i < liteCount; i += 3) {
                w += 16 * u;
                if (!lite[i].isEmpty()) w += label.measureText(lite[i]) + 6 * u;
                w += value.measureText(lite[i + 1]);
                if (!lite[i + 2].isEmpty()) w += 3 * u + unit.measureText(lite[i + 2]);
            }
        }
        return w + 44 * u;
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension((int) Math.ceil(wanted()), Math.round(tall()));
    }

    // ---- drawing ----

    private static int tint(int grade) { return grade == 0 ? TEXT : grade == 1 ? EMBER : HOT; }

    private static int mix(int a, int b, float t) {
        int r = 0;
        for (int s = 0; s <= 24; s += 8) r |= Math.round(((a >> s) & 255) + (((b >> s) & 255) - ((a >> s) & 255)) * t) << s;
        return r;
    }

    private static int faded(int colour, float alpha) { return (colour & 0xFFFFFF) | Math.round(((colour >>> 24) & 255) * Math.max(0f, Math.min(1f, alpha))) << 24; }

    private int shadeFor;   // the size the shade's fade was made for

    /** The shade: dark behind the numbers, fading out at its right end (or its foot, for the panel), with one fine light line on top. */
    private void shade(Canvas c, float w, float h) {
        int key = Math.round(w) * 4099 + Math.round(h) + mode;
        if (key != shadeFor) {
            shadeFor = key;
            shade.setShader(mode == FULL
                    ? new LinearGradient(0, 0, 0, h, new int[]{SHADE, SHADE, 0x000B0707}, new float[]{0f, 1f - 38 * u / h, 1f}, Shader.TileMode.CLAMP)
                    : new LinearGradient(0, 0, w, 0, new int[]{SHADE, SHADE, 0x000B0707}, new float[]{0f, 1f - 46 * u / w, 1f}, Shader.TileMode.CLAMP));
            topLine = new LinearGradient(0, 0, mode == FULL ? w : w - 46 * u, 0, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
        }
        c.drawRect(0, 0, w, h, shade);
        flat.setShader(topLine);
        c.drawRect(0, 0, w, Math.max(1f, u * 0.75f), flat);
        flat.setShader(null);
    }
    private Shader topLine;

    /** The slanted red mark before the number, with a faint glow. */
    private void mark(Canvas c, float x, float mid, float high) {
        float lean = high * 0.29f, half = high / 2f;
        for (int pass = 0; pass < 2; pass++) {
            float wide = pass == 0 ? 7 * u : 3 * u, off = pass == 0 ? -2 * u : 0;
            path.rewind();
            path.moveTo(x + off + lean, mid - half); path.lineTo(x + off + lean + wide, mid - half);
            path.lineTo(x + off + wide, mid + half); path.lineTo(x + off, mid + half); path.close();
            flat.setColor(pass == 0 ? 0x30E0353F : BLOOD);
            c.drawPath(path, flat);
        }
    }

    /** The rate, right-aligned at x. When it changes, the old number rolls up and out and the new one rolls in under it. */
    private void rate(Canvas c, float right, float mid) {
        float base = mid + number.getTextSize() * 0.36f, roll = number.getTextSize() * 0.9f;
        int colour = mix(tint(gradeBefore), tint(grade), step);
        if (shown.isEmpty()) {
            number.setColor(faded(MUTED, 0.8f));
            c.drawText("\u2013", right, base, number);
        } else if (step >= 1f || before.isEmpty() || before.equals(shown)) {
            number.setColor(colour);
            c.drawText(shown, right, base, number);
        } else {
            c.save();
            c.clipRect(0, mid - roll * 0.6f, right + 2 * u, mid + roll * 0.6f);
            number.setColor(faded(colour, 1f - step));
            c.drawText(before, right, base - roll * step, number);
            number.setColor(faded(colour, step));
            c.drawText(shown, right, base + roll * (1f - step), number);
            c.restore();
        }
    }

    /**
     * A small graph: the last `points` readings, newest at the right. A new reading starts one step past the right
     * edge and the whole line glides in (progress 0 to 1); older readings fade out to the left; a dot rides the newest.
     */
    private void graph(Canvas c, Series s, float x, float y, float w, float h, int points, int colour, boolean filled, boolean stepped, float progress, float stroke) {
        if (s.n == 0) return;
        int count = Math.min(s.n, points + 1), first = s.n - count;
        float lo = s.lo, hi = s.hi;
        if (hi <= lo) {
            float least = Float.MAX_VALUE, most = -Float.MAX_VALUE;
            for (int i = first; i < s.n; i++) { least = Math.min(least, s.v[i]); most = Math.max(most, s.v[i]); }
            float span = Math.max(most - least, s.least);
            lo = least - span * 0.25f; hi = least + span * 1.25f;
        }
        float sx = w / (points - 1), end = x + w - 2.5f * u, x0 = end - (count - 1) * sx + (1f - progress) * sx, top = y + 1.5f * u, room = h - 3 * u;
        path.rewind();
        float py = 0, px = 0;
        for (int i = 0; i < count; i++) {
            float v = Math.max(lo, Math.min(hi, s.v[first + i]));
            float ny = top + room - (v - lo) / (hi - lo) * room;
            px = x0 + i * sx;
            if (i == 0) path.moveTo(px, ny);
            else if (stepped) { path.lineTo(px, py); path.lineTo(px, ny); }
            else path.lineTo(px, ny);
            py = ny;
        }
        if (s.fade == null || s.fadeX != x || s.fadeW != w || s.fadeColour != colour) {
            s.fade = new LinearGradient(x, 0, x + w * 0.5f, 0, colour & 0xFFFFFF, colour, Shader.TileMode.CLAMP);
            s.fadeX = x; s.fadeW = w; s.fadeColour = colour;
        }
        c.save();
        c.clipRect(x, y - 4 * u, x + w, y + h + 4 * u);
        if (filled && count > 1) {
            if (s.under == null || s.underY != y || s.underH != h || s.underColour != colour) {
                s.under = new ComposeShader(new LinearGradient(0, y, 0, y + h, faded(colour, 0.26f), colour & 0xFFFFFF, Shader.TileMode.CLAMP),
                        new LinearGradient(x, 0, x + w * 0.5f, 0, 0x00FFFFFF, 0xFFFFFFFF, Shader.TileMode.CLAMP), PorterDuff.Mode.DST_IN);
                s.underY = y; s.underH = h; s.underColour = colour;
            }
            area.set(path);
            area.lineTo(px, y + h); area.lineTo(x0, y + h); area.close();
            fill.setShader(s.under);
            c.drawPath(area, fill);
            // where the player's own rate is: a row of fine dots
            float aim = top + room - (target - lo) / (hi - lo) * room;
            flat.setColor(0x38F6EEE0);
            for (float gx = x; gx < x + w; gx += 5 * u) c.drawRect(gx, aim, gx + 1.5f * u, aim + Math.max(1f, u * 0.6f), flat);
        }
        if (count > 1) {
            line.setStrokeWidth(stroke * u);
            line.setShader(s.fade);
            c.drawPath(path, line);
        }
        c.restore();
        // The dot: where the line meets the right end just now.
        float newest = Math.max(lo, Math.min(hi, s.v[s.n - 1])), older = count > 1 ? Math.max(lo, Math.min(hi, s.v[s.n - 2])) : newest;
        float dy = top + room - ((older + (newest - older) * progress) - lo) / (hi - lo) * room;
        flat.setColor(faded(colour, 0.14f));
        c.drawCircle(end, dy, 4.2f * u, flat);
        flat.setColor(colour);
        c.drawCircle(end, dy, 2.1f * u, flat);
    }

    /** The slowest frames, a thin bar for each engine reading (a quarter second each): taller is slower, amber and red stand out. */
    private void bars(Canvas c, float x, float y, float w, float h, float step) {
        int keep = slow.v.length - 1;
        float sx = w / keep, frame = 1000f / target, x0 = x + w - (slow.n - 1) * sx - sx * step;
        for (int i = 0; i < slow.n; i++) {
            float v = slow.v[i], left = x0 + i * sx;
            if (left < x - sx || left > x + w) continue;
            float tall = Math.max(3 * u, Math.min(h, (v - frame * 0.78f) / (frame * 0.66f) * h));
            int colour = v > frame * 1.3f ? HOT : v > frame * 1.09f ? EMBER : 0xD1F6EEE0;
            flat.setColor(faded(colour, (left - x) / (w * 0.45f)));
            c.drawRect(left, y + h - tall, left + Math.max(1.4f * u, sx - 1.6f * u), y + h, flat);
        }
    }

    /** Slanted segments, as on the launcher's own bars. */
    private void segments(Canvas c, float x, float y, float w, float h, int of, int on) {
        float gap = 2 * u, each = (w - gap * (of - 1)) / of, lean = h * 0.4f;
        for (int i = 0; i < of; i++) {
            float left = x + i * (each + gap);
            path.rewind();
            path.moveTo(left + lean, y); path.lineTo(left + each + lean, y); path.lineTo(left + each, y + h); path.lineTo(left, y + h); path.close();
            flat.setColor(i < on ? TEXT : 0x21F6EEE0);
            c.drawPath(path, flat);
        }
    }

    private float pair(Canvas c, float x, float base, String v, String small) {
        c.drawText(v, x, base, value);
        x += value.measureText(v);
        if (!small.isEmpty()) { c.drawText(small, x + 3 * u, base, unit); x += 3 * u + unit.measureText(small); }
        return x;
    }

    /** A value and its small unit, ending at right. */
    private void pairRight(Canvas c, float right, float base, String v, String small) {
        float w = value.measureText(v) + (small.isEmpty() ? 0 : 3 * u + unit.measureText(small));
        pair(c, right - w, base, v, small);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        shade(c, w, h);
        if (mode == FULL) { full(c, w); return; }
        float mid = h / 2f, x = 12 * u, base = mid + value.getTextSize() * 0.36f;
        mark(c, x, mid, 18 * u);
        x += 3 * u + 7 * u + numberWide();
        rate(c, x, mid);
        c.drawText("FPS", x + 6 * u, mid + number.getTextSize() * 0.36f - u, label);
        if (mode != LITE) return;
        x += 6 * u + label.measureText("FPS") + 16 * u;
        graph(c, fps, x, mid - 9 * u, 70 * u, 18 * u, 24, mix(tint(gradeBefore), tint(grade), step), false, false, liveStep(), 1.3f);
        x += 70 * u;
        litePieces();
        for (int i = 0; i < liteCount; i += 3) {
            x += 16 * u;
            if (!lite[i].isEmpty()) { c.drawText(lite[i], x, base - 0.5f * u, label); x += label.measureText(lite[i]) + 6 * u; }
            value.setColor("batt".equals(lite[i + 2]) ? heatTint() : TEXT);
            x = pair(c, x, base, lite[i + 1], lite[i + 2]);
            value.setColor(TEXT);
        }
        if (live && SystemClock.uptimeMillis() - liveAt < LIVE_MS / 2) postInvalidateDelayed(LIVE_MS / 2);   // twice for each reading: 20 a second cost about 1 fps on a tablet
        shownThermal = thermal;
        shownHeat = Float.isNaN(heatNow) ? Integer.MIN_VALUE : Math.round(heatNow);
    }

    private void full(Canvas c, float w) {
        float left = 14 * u, right = w - 16 * u, inner = right - left, y = 9 * u, mid = y + 19 * u;
        mark(c, left, mid, 27 * u);
        float nx = left + 3 * u + 10 * u + numberWide();
        rate(c, nx, mid);
        c.drawText("FPS", nx + 6 * u, mid + number.getTextSize() * 0.36f - 2 * u, label);
        String of = TR_OF + target;
        c.drawText(of, right - label.measureText(of), mid + label.getTextSize() * 0.36f, label);
        y += 38 * u + 6 * u;
        graph(c, fps, left, y, inner, 40 * u, 40, mix(tint(gradeBefore), tint(grade), step), true, false, liveStep(), 1.4f);
        y += 40 * u + 10 * u;
        float base = y + 13 * u;
        c.drawText(TR_FRAME, left, base - 0.5f * u, label);
        if (now != null) {
            float sw = value.measureText(PerfLine.ms(now.p95));
            c.drawText(PerfLine.ms(now.p95), right - sw, base, value);
            float tw = unit.measureText(TR_SLOWEST);
            c.drawText(TR_SLOWEST, right - sw - 5 * u - tw, base, unit);
            pairRight(c, right - sw - 5 * u - tw - 10 * u, base, PerfLine.ms(now.median), "ms");
        }
        y += 18 * u + 5 * u;
        bars(c, left, y, inner, 22 * u, liveStep());
        y += 22 * u + 14 * u;
        y = row(c, "GPU", gpu, false, now != null && now.busy >= 0 ? now.busy + "%" : null, "", left, right, y, chipStep());
        y = row(c, "CLOCK", clock, true, now != null && now.clock > 0 ? String.valueOf(now.clock) : null, "MHz", left, right, y, chipStep());
        y = row(c, "CPU", cpu, false, Float.isNaN(cpuNow) ? null : Math.round(cpuNow) + "%", "", left, right, y, glide);
        y = row(c, "MEMORY", memory, false, Float.isNaN(memoryNow) ? null : PerfLine.ms(memoryNow), "GB", left, right, y, glide);
        y = row(c, "POWER", power, false, Float.isNaN(powerNow) ? null : PerfLine.ms(powerNow), "W", left, right, y, glide);
        // The battery's temperature is the one an app may read; the device's skin can be much warmer (a tablet at 26 C
        // battery and 38 C skin, 2026-12-27). So the row says what it is, and turns amber or red on Android's own warning.
        value.setColor(heatTint());
        y = row(c, "BATT TEMP", heat, false, Float.isNaN(heatNow) ? null : Math.round(heatNow) + "\u00b0C", "", left, right, y, glide);
        value.setColor(TEXT);
        if (battery >= 0) {
            c.drawText("BATTERY", left, y + 12 * u, label);
            segments(c, left + 68 * u + 2 * u, y + 5 * u, 92 * u, 6 * u, 14, Math.round(battery / 100f * 14));
            pairRight(c, right, y + 12.5f * u, battery + "%", "");
        }
    }

    /** One line of the panel: a name, its small graph, its value. A reading this device does not give leaves the line out. */
    private float row(Canvas c, String name, Series s, boolean stepped, String v, String small, float left, float right, float y, float progress) {
        if (v == null) return y;
        c.drawText(name, left, y + 12 * u, label);
        graph(c, s, left + 68 * u, y, 96 * u, 16 * u, 22, TEXT, false, stepped, progress, 1.15f);
        pairRight(c, right, y + 12.5f * u, v, small);
        return y + 25 * u;
    }

    // ---- reading the game's log and the device ----

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Thread reader;

    /**
     * Starts looking: the newest log of this game in this folder, written to since the game started, and the device's
     * own readings. Looks at the frames four times a second, at the rest once, and reads only what was added to the log. Safe to call again; stop() ends it.
     */
    public void watch(final File logs, final String game, final long since) {
        if (reader != null) return;
        final Context app = getContext().getApplicationContext();
        Thread t = new Thread(() -> {
            final Thread me = Thread.currentThread();
            File log = null;
            long at = -1, cpuWas = android.os.Process.getElapsedCpuTime(), wallWas = SystemClock.elapsedRealtime();
            String carry = "";
            int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            BatteryManager bm = (BatteryManager) app.getSystemService(Context.BATTERY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            int[] us = new int[256];
            long total = -1, came = 0, base = 0;
            int round = 0;
            while (reader == Thread.currentThread()) {
                try {
                    Thread.sleep(LIVE_MS);
                    // What reached the screen is what the player sees; an engine that only counts finished pictures gives those.
                    long is = EnSurface.shownTimes(us);
                    if (is < 0) is = EnSurface.frameTimes(us);
                    if (is >= 0) {
                        long at0 = SystemClock.elapsedRealtimeNanos() / 1000;
                        if (is != total) came = at0;
                        // Only frames since this began to look, without the first: that one may hold the time the game was away.
                        if (total < 0) base = is + 1;
                        final PerfLine l = PerfLine.live(us, is - base, total < 0 ? 0 : is - total, at0 - came);
                        total = is;
                        // For checking against Android's own count: setprop log.tag.EnPerf DEBUG.
                        if (l != null && android.util.Log.isLoggable("EnPerf", android.util.Log.DEBUG))
                            android.util.Log.d("EnPerf", "at " + at0 + " shown " + is + " finished " + EnSurface.frameTimes(new int[1]) + " fps " + l.fps + " median " + l.median + " slowest " + l.p95 + " worst " + l.worst);
                        if (l != null) main.post(() -> { if (reader == me) live(l); });
                    }
                    if (++round % 4 != 0) continue;
                    PerfLine found = null;
                    try {
                        if (log == null) log = newest(logs, game, since);
                        if (log != null) {
                            long size = log.length();
                            if (at < 0 || size < at) { at = Math.max(0, size - 4096); carry = ""; }
                            if (size > at) {
                                byte[] data = new byte[(int) Math.min(size - at, 65536)];
                                try (RandomAccessFile f = new RandomAccessFile(log, "r")) {
                                    f.seek(size - data.length);
                                    f.readFully(data);
                                }
                                at = size;
                                String text = carry + new String(data, StandardCharsets.UTF_8);
                                int whole = text.lastIndexOf('\n');
                                carry = whole < 0 ? text : text.substring(whole + 1);
                                if (carry.length() > 4096) carry = "";
                                if (whole >= 0) found = PerfLine.newest(text.substring(0, whole));
                            }
                        }
                    } catch (java.io.IOException | RuntimeException e) {
                        log = null;   // the file went away or cannot be read just now: look again
                        at = -1;
                    }
                    // This process is the game: its share of all the cores over the last second.
                    long cpuIs = android.os.Process.getElapsedCpuTime(), wallIs = SystemClock.elapsedRealtime();
                    final float share = wallIs > wallWas ? Math.min(100f, (cpuIs - cpuWas) * 100f / ((wallIs - wallWas) * cores)) : Float.NaN;
                    cpuWas = cpuIs; wallWas = wallIs;
                    float used = Float.NaN, watts = Float.NaN, degrees = Float.NaN;
                    int percent = -1, status = 0;
                    try {
                        am.getMemoryInfo(mi);
                        used = (mi.totalMem - mi.availMem) / 1e9f;
                        Intent b = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                        if (b != null) {
                            int tenths = b.getIntExtra("temperature", Integer.MIN_VALUE), level = b.getIntExtra("level", -1), scale = b.getIntExtra("scale", 100);
                            int millivolts = b.getIntExtra("voltage", 0), flow = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                            if (tenths != Integer.MIN_VALUE) degrees = tenths / 10f;
                            if (level >= 0 && scale > 0) percent = Math.round(level * 100f / scale);
                            // On a charger the current is what flows into the battery, not what the game draws: no figure then.
                            if (b.getIntExtra("plugged", 0) == 0) watts = watts(flow, millivolts);
                        }
                        if (android.os.Build.VERSION.SDK_INT >= 29) status = ((android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE)).getCurrentThermalStatus();
                    } catch (RuntimeException ignored) {}
                    final PerfLine p = found;
                    final float m = used, wt = watts, deg = degrees;
                    final int pc = percent, st = status;
                    main.post(() -> { if (reader == me) tick(p, share, m, wt, deg, pc, st); });
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "en-perf");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        reader = t;
        t.start();
    }

    /**
     * The battery's flow in watts. Android gives the current in microamps, but some devices give milliamps: a figure
     * too small for microamps is taken as milliamps. NaN when the device gives none.
     */
    static float watts(int flow, int millivolts) {
        if (flow == Integer.MIN_VALUE || flow == 0 || millivolts <= 0) return Float.NaN;
        float amps = Math.abs(flow) < 20000 ? Math.abs(flow) / 1000f : Math.abs(flow) / 1e6f;
        float w = amps * millivolts / 1000f;
        return w > 60f ? Float.NaN : w;
    }

    /** Ends the reading: switched off, or the game is not on the screen. watch() starts it again. */
    public void stop() {
        Thread t = reader;
        reader = null;
        if (t != null) t.interrupt();
        main.removeCallbacksAndMessages(null);
        if (stepper != null) { stepper.cancel(); stepper = null; }
        if (glider != null) { glider.cancel(); glider = null; }
        step = glide = 1f;
    }

    private static File newest(File logs, final String game, long since) {
        File[] all = logs.listFiles((dir, name) -> name.startsWith(game + "_") && name.endsWith(".log"));
        File best = null;
        if (all != null) for (File f : all) if (f.lastModified() >= since - 3000 && (best == null || f.lastModified() > best.lastModified())) best = f;
        return best;
    }

    // ---- for the launcher's settings page: the overlay with made-up readings, so the player sees what they choose ----

    private long seed = 7;
    private int demoAt, dip;
    private float dCpu = 61, dMem = 5.1f, dHeat = 38, dClock = 680, dFps;
    private int demoRound;
    private float random() { seed = seed * 16807 % 2147483647; return seed / 2147483647f; }

    /** A made-up quarter second of frames around the rate of the moment. */
    private void demoLive() {
        float f = Math.max(1f, dFps + (random() - 0.5f) * (dip > 0 ? 3f : 0.6f)), ms = 1000f / f;
        PerfLine p = PerfLine.of(f, ms, ms * (dip > 0 ? 1.4f : 1.05f), -1, -1);
        p.worst = ms * (random() < (dip > 0 ? 0.4f : 0.04f) ? 1.2f + random() * 0.3f : 1f + random() * 0.05f);
        live(p);
    }

    /** One made-up second. An engine reading comes with every fifth, as in a game. */
    private void demoTick() {
        demoAt++;
        PerfLine p = null;
        if (demoAt % 5 == 0 || now == null) {
            if (dip > 0) dip--; else if (random() < 0.3f) dip = 1 + (int) (random() * 2);
            dFps = (dip > 0 ? 30.1f - 2.5f - random() * 5f : 29.8f + random() * 0.5f) * target / 30f;
            if (demoAt % 15 == 0) dClock = new float[]{585, 680, 680, 770}[(int) (random() * 4)];
            float ms = 1000f / dFps;
            p = PerfLine.of(dFps, ms, ms * (dip > 0 ? 1.12f + random() * 0.25f : 1.02f + random() * 0.05f), Math.round(Math.max(35, Math.min(99, 56 + (30.2f * target / 30f - dFps) * 6 + (random() - 0.5f) * 9))), Math.round(dClock));
        }
        dCpu = Math.max(30, Math.min(96, dCpu + (random() - 0.5f) * 12 + (62 - dCpu) * 0.2f));
        dMem = Math.max(4.8f, Math.min(5.4f, dMem + (random() - 0.48f) * 0.03f));
        dHeat = Math.max(34, Math.min(46, dHeat + (random() - 0.46f) * 0.25f));
        tick(p, dCpu, dMem, 6.2f + dCpu / 45f + (random() - 0.5f) * 0.7f, dHeat, 82, 0);
    }

    private final Runnable demo = new Runnable() {
        @Override public void run() {
            demoLive();
            if (++demoRound % 4 == 0) demoTick();
            main.postDelayed(this, LIVE_MS);
        }
    };

    /** Shows made-up readings, moving as in a game, until the view leaves its window. */
    public void demo() {
        demoStill();
        main.postDelayed(demo, 600);
    }

    /** The same with a moment of made-up readings, standing still (the launcher with its effects set to Still). */
    public void demoStill() {
        main.removeCallbacks(demo);
        for (Series s : new Series[]{fps, slow, gpu, clock, cpu, memory, power, heat}) s.clear();
        now = null; seed = 7; demoAt = 0; dip = 0;
        int was = mode;
        mode = OFF;   // filling the graphs is not a show
        live = false;
        for (int i = 0; i < 300; i++) demoTick();
        for (int i = 0; i < 60; i++) demoLive();
        liveAt = 0;
        mode = was;
        before = shown; gradeBefore = grade; step = glide = 1f;
        requestLayout();
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        main.removeCallbacks(demo);
        if (stepper != null) stepper.cancel();
        if (glider != null) glider.cancel();
        super.onDetachedFromWindow();
    }
}
