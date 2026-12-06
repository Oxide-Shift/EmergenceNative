// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The walkthrough's install board (owner, 2026-12-06: "make it say ETA/progress/timers... we wanna know what's going
 * on"). At the top: how many games are ready, the time left for everything, and one bar in four segments. Below,
 * each game with its cover: the one installing gets its stage, a live bar, gigabytes copied, speed, time elapsed and
 * time left, and the file being copied; the others say ready, next in line (with their size), or set up by hand.
 *
 * Read from Install and AutoSetup; it never starts anything itself. The time for games still in line is their size
 * over the speed seen so far, so it firms up once the first game has been copying for a little while.
 */
final class InstallsCard extends LinearLayout {
    private final MainActivity a;
    private final TextView head, summary, addon;
    private final Segments segments;
    private final LinearLayout rows;
    private String drawn = "";
    /**
     * A slow average of the copying speed (bytes a second), for the games still in line. The second-by-second speed
     * swings a lot (more on a microSD card), and the time for everything swung with it: 17 minutes, then 50 (owner,
     * 2026-12-06: "could we average it out"). The time shown also counts down by itself between looks and only
     * eases toward each new estimate.
     */
    private static float avgSpeed = -1, shownTotal = -1;
    private static long shownAt;
    /** Bytes of disc image per second for a whole install (copy and check), from the last game that finished. */
    private static float gameRate = -1;
    private static Install.Job counted;

    InstallsCard(MainActivity a) { this(a, a); }

    /** Built in the context it is shown in (the upper screen has its own). */
    InstallsCard(MainActivity a, Context c) {
        super(c);
        this.a = a;
        setOrientation(VERTICAL);
        setBackground(new Plate(Plate.PANEL).accent(Ui.BLOOD));
        setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(14));
        head = Ui.display(c, "", Ui.locust ? 17 : 19, Ui.TEXT);
        addView(head);
        summary = Ui.text(c, "", 14f, Ui.SECOND);
        Kit.add(this, summary, -1, -2, 4);
        segments = new Segments(c);
        Kit.add(this, segments, -1, Ui.dp(8), 10);
        rows = Kit.column(c);
        Kit.add(this, rows, -1, -2, 8);
        addon = Ui.text(c, "", 13.5f, Ui.SECOND);
        Kit.add(this, addon, -1, -2, 6);
        tick();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); tick(); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(again); super.onDetachedFromWindow(); }
    private final Runnable again = this::tick;

    private enum Kind { ACTIVE, PREPARING, ADDON, READY, NEEDS_TU, QUEUED, WAITING, STOPPED, MISSING }

    /**
     * RAAM's Shadow rides on Gears of War 3's row (owner, 2026-12-06: "+ RAAMS Shadow" under Gears 3, and "the single
     * loading bar should also just include RAAMs Shadow"): when the player asked for it and it was found, Gears 3
     * is not ready until it is in, and its one bar covers both.
     */
    private boolean withRaam() {
        Games.Game g3 = Games.byId("gow3");
        if (!Prefs.get(getContext()).getBoolean(Prefs.RAAM_LOOK, false)) return false;
        Addons.Job aj = raamJob();
        if (aj != null && aj.error != null) return false;
        return !Finder.found(g3, Finder.RAAM).isEmpty() || raamIn();
    }
    private boolean raamIn() { return Addons.installed(getContext(), Games.byId("gow3"), "raam"); }
    private static Addons.Job raamJob() {
        Addons.Job aj = Addons.job;
        return aj != null && aj.addon.id.equals("raam") ? aj : null;
    }
    private static long raamBytes() {
        java.util.List<Finder.Found> f = Finder.found(Games.byId("gow3"), Finder.RAAM);
        return f.isEmpty() ? 2L << 30 : f.get(0).size;
    }
    /** How much of Gears 3's bar is the game itself (the rest is RAAM's Shadow). */
    private static float gameShare(Games.Game g) { long b = bytes(g); return b / (float) (b + raamBytes()); }
    private boolean raam, raamDone;

    private Kind kind(Games.Game g) {
        if (Install.running(g) != null) return Kind.ACTIVE;
        if (AutoSetup.preparing == g) return Kind.PREPARING;
        Install.Job last = Install.job;
        if (last != null && last.game == g && last.error != null) return Kind.STOPPED;
        Games.Status st = a.games.status(g);
        if (AutoSetup.failed.containsKey(g.id) && st.state == Games.State.NEEDS_SETUP) return Kind.STOPPED;
        if (st.state == Games.State.READY || st.state == Games.State.RUNNING) {
            if (g.id.equals("gow3") && raam && !raamDone) return Kind.ADDON;
            return st.needsUpdate ? Kind.NEEDS_TU : Kind.READY;
        }
        if (AutoSetup.disc(g) != null) return AutoSetup.running() ? Kind.QUEUED : Kind.WAITING;
        return Kind.MISSING;
    }

    /** About how many bytes a found game will copy: its disc image's size, or a typical game. */
    private static long bytes(Games.Game g) {
        Finder.Found f = AutoSetup.disc(g);
        return f != null && f.kind == Finder.DISC && f.size > (1L << 30) ? f.size : 8L << 30;
    }

    private void tick() {
        raam = withRaam();
        raamDone = raam && raamIn();
        Kind[] k = new Kind[Games.ALL.length];
        int ready = 0, active = -1;
        long queuedBytes = 0;
        Addons.Job rj = raamJob();
        for (int i = 0; i < k.length; i++) {
            Games.Game g = Games.ALL[i];
            k[i] = kind(g);
            if (k[i] == Kind.READY || k[i] == Kind.NEEDS_TU) ready++;
            if (k[i] == Kind.ACTIVE || k[i] == Kind.PREPARING || (k[i] == Kind.ADDON && active < 0)) active = i;
            if (k[i] == Kind.QUEUED) queuedBytes += bytes(g);
            if (g.id.equals("gow3") && raam && !raamDone) {
                if (k[i] == Kind.QUEUED || k[i] == Kind.ACTIVE || k[i] == Kind.PREPARING) queuedBytes += raamBytes();
                else if (k[i] == Kind.ADDON) queuedBytes += rj != null && rj.total > 0 ? Math.max(0, rj.total - rj.done) : raamBytes();
            }
        }
        Install.Job job = active >= 0 ? Install.running(Games.ALL[active]) : null;
        Install.Job last = Install.job;
        if (last != null && last.done && last != counted && last.elapsedMs() > 10_000) {
            counted = last;
            gameRate = bytes(last.game) * 1000f / last.elapsedMs();
        }
        if (job != null) {
            job.tick();
            float sp = job.speed();
            if (sp > 0 && job.now.stage == Install.Stage.COPY) avgSpeed = avgSpeed < 0 ? sp : avgSpeed + (sp - avgSpeed) * 0.03f;
        }

        // Head and summary: what is going on, and how long for all of it.
        String h, s;
        if (active >= 0) {
            h = T.t("Installing your games");
            float left = job != null ? job.secondsLeft() : k[active] == Kind.ADDON ? 0f : -1;
            // Each game is copied, then every file is checked: a whole install runs slower than its copy alone.
            float rate = gameRate > 0 ? gameRate : avgSpeed > 0 ? avgSpeed * 0.6f : -1;
            float more = rate > 0 ? queuedBytes / rate : -1;
            long now = SystemClock.elapsedRealtime();
            if (left >= 0 && (queuedBytes == 0 || more >= 0)) {
                float target = left + Math.max(0, more);
                if (shownTotal < 0) shownTotal = target;
                else {
                    shownTotal = Math.max(0, shownTotal - (now - shownAt) / 1000f);
                    shownTotal += (target - shownTotal) * 0.03f;
                }
            }
            shownAt = now;
            String eta = shownTotal >= 0 ? T.t("about ") + span(shownTotal) + T.t(" left for everything") : T.t("working out the time...");
            s = ready + T.t(" of 4 ready") + "  ·  " + eta;
        } else if (ready == Games.ALL.length) { h = T.t("All four games are ready"); s = T.t("Pick one on the library and play."); }
        else if (ready > 0) { h = ready + T.t(" of 4 games ready"); s = T.t("Set the rest up from their cards whenever you like."); }
        else { h = T.t("Your games"); s = AutoSetup.running() ? T.t("Getting ready...") : T.t("They install as soon as you choose where they live."); }
        head.setText(h);
        summary.setText(s);
        float[] parts = new float[k.length];
        for (int i = 0; i < k.length; i++)
            parts[i] = k[i] == Kind.READY || k[i] == Kind.NEEDS_TU ? 1f : k[i] == Kind.MISSING || k[i] == Kind.STOPPED ? -1f : share(Games.ALL[i], k[i], job, rj);
        segments.set(parts, active);

        StringBuilder key = new StringBuilder();
        for (Kind x : k) key.append(x).append('|');
        key.append(raam).append(raamDone);
        if (!key.toString().equals(drawn)) {
            drawn = key.toString();
            rows.removeAllViews();
            for (int i = 0; i < k.length; i++) rows.addView(row(Games.ALL[i], k[i]), new LayoutParams(-1, -2));
        }
        // RAAM's Shadow, when the player asked for it: after Gears of War 3, with its own progress.
        String ad = addonLine();
        addon.setText(ad);
        addon.setVisibility(ad.isEmpty() ? GONE : VISIBLE);
        Addons.Job aj = Addons.job;
        boolean addonBusy = aj != null && aj.running();
        // The live parts of the game installing, every tick.
        if (active >= 0 && active < rows.getChildCount()) live(rows.getChildAt(active), k[active], job, k[active] == Kind.ADDON ? rj : null, share(Games.ALL[active], k[active], job, rj));
        removeCallbacks(again);
        if (isAttachedToWindow()) postDelayed(again, active >= 0 || addonBusy ? 500 : 1500);
    }

    /** How far along one game's bar is: Gears 3's covers RAAM's Shadow too when it rides along. */
    private float share(Games.Game g, Kind k, Install.Job job, Addons.Job rj) {
        boolean both = g.id.equals("gow3") && raam && !raamDone;
        float w = both ? gameShare(g) : 1f;
        if (k == Kind.ACTIVE && job != null && job.game == g) return job.now.fraction() * w;
        if (k == Kind.ADDON) return w + (1f - w) * (rj != null ? rj.fraction() : 0f);
        return 0f;
    }

    /** Only what the row cannot say: RAAM's Shadow stopped, or asked for and not found. */
    private String addonLine() {
        Games.Game g3 = Games.byId("gow3");
        Addons.Job aj = raamJob();
        if (aj != null && aj.error != null) return T.t("RAAM's Shadow stopped  ·  add it from Gears of War 3's add-ons");
        if (!Prefs.get(getContext()).getBoolean(Prefs.RAAM_LOOK, false) || raam) return "";
        return Finder.found(g3, Finder.RAAM).isEmpty() ? T.t("RAAM's Shadow not found  ·  add it from Gears of War 3's add-ons any time") : "";
    }

    private static String span(float sec) {
        int s = Math.round(sec);
        if (s < 60) return T.t("a minute");
        int m = (s + 30) / 60;
        if (m < 10) return m + T.t(" min");
        m = (m + 2) / 5 * 5;   // past ten minutes, in fives: steadier to read
        if (m < 60) return m + T.t(" min");
        return (m / 60) + T.t(" h ") + (m % 60 == 0 ? "" : (m % 60) + T.t(" min"));
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private View row(Games.Game g, Kind k) {
        Context c = getContext();
        boolean big = k == Kind.ACTIVE || k == Kind.PREPARING || k == Kind.ADDON;
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(big ? 10 : 2), Ui.dp(big ? 10 : 6), Ui.dp(big ? 10 : 2), Ui.dp(big ? 10 : 6));
        if (big) r.setBackgroundColor(0x40000000);
        // the cover, or the game's own emblem colour when there is none yet
        Cover cover = new Cover(c, GameArt.slot(g), k == Kind.READY || k == Kind.NEEDS_TU, k == Kind.MISSING || k == Kind.STOPPED);   // ADDON: no check until RAAM is in
        int ch = Ui.dp(big ? 64 : 38);
        r.addView(cover, new LayoutParams(Math.round(ch * 1.31f), ch));
        LinearLayout col = Kit.column(c);
        LayoutParams cp = new LayoutParams(0, -2, 1);
        cp.leftMargin = Ui.dp(12);
        r.addView(col, cp);
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = Ui.medium(c, g.title.replace("Gears of War", "Gears").replace(": ", " "), big ? 16.5f : 15f, Ui.TEXT);
        n.setSingleLine(true);
        top.addView(n, new LayoutParams(0, -2, 1));
        TextView badge = Ui.text(c, word(g, k), 13.5f, k == Kind.READY ? Ui.TEXT : big ? Ui.ACCENT_TEXT : Ui.MUTED);
        badge.setSingleLine(true);
        badge.setMaxWidth(Ui.dp(420));
        badge.setEllipsize(android.text.TextUtils.TruncateAt.END);
        badge.setTag("badge");
        top.addView(badge, new LayoutParams(-2, -2));
        col.addView(top);
        if (g.id.equals("gow3") && raam) {
            TextView plus = Ui.text(c, "+ " + T.t("RAAM's Shadow") + (raamDone ? "  ✓" : ""), big ? 14f : 13f, raamDone ? Ui.SECOND : Ui.ACCENT_TEXT);
            plus.setSingleLine(true);
            Kit.add(col, plus, -2, -2, 1);
        }
        if (big) {
            TextView stage = Ui.text(c, k == Kind.PREPARING ? T.t("Checking your title update") : "", 13.5f, Ui.SECOND);
            stage.setTag("stage");
            Kit.add(col, stage, -1, -2, 2);
            Bar bar = new Bar(c);
            bar.setTag("bar");
            Kit.add(col, bar, -1, Ui.dp(10), 6);
            TextView facts = Ui.text(c, "", 12.5f, Ui.MUTED);
            facts.setTag("facts");
            facts.setSingleLine(true);
            Kit.add(col, facts, -1, -2, 5);
            TextView file = Ui.text(c, "", 11.5f, 0x88FFFFFF);
            file.setTypeface(Ui.MONO);
            file.setSingleLine(true);
            file.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            file.setTag("file");
            Kit.add(col, file, -1, -2, 2);
        }
        return r;
    }

    private String word(Games.Game g, Kind k) {
        switch (k) {
            case ACTIVE: return "";
            case ADDON: return "";
            case PREPARING: return T.t("Starting");
            case READY: return "✓  " + T.t("Ready");
            case NEEDS_TU: return T.t("Installed  ·  needs title update");
            case QUEUED: return T.t("Next in line  ·  ") + Games.size(bytes(g));
            case WAITING: return T.t("Found  ·  ready to install");
            case STOPPED: { String why = AutoSetup.failed.get(g.id); return why != null ? T.t("Stopped  ·  ") + why : T.t("Stopped  ·  set up from its card"); }
            default: return T.t("Not found  ·  set up from its card");
        }
    }

    /** The installing game's stage, bar, numbers and current file. */
    private static void live(View row, Kind k, Install.Job j, Addons.Job rj, float fraction) {
        TextView badge = row.findViewWithTag("badge"), stage = row.findViewWithTag("stage"), facts = row.findViewWithTag("facts"), file = row.findViewWithTag("file");
        Bar bar = row.findViewWithTag("bar");
        if (k == Kind.PREPARING) {
            // Getting it ready: its title update checked, or the game unpacked from an archive first.
            String s = AutoSetup.prepStage;
            long d = AutoSetup.prepDone, t = AutoSetup.prepTotal;
            float f = t > 0 ? Math.min(1f, d / (float) t) : 0f;
            if (stage != null) stage.setText(s != null ? s : T.t("Starting"));
            if (badge != null) badge.setText(t > 0 ? Math.round(f * 100) + "%" : T.t("Starting"));
            if (bar != null) bar.set(f);
            if (facts != null) facts.setText(t > 0 ? Games.size(d) + T.t(" of ") + Games.size(t) + T.t("  ·  then the install") : "");
            if (file != null) file.setText("");
            return;
        }
        if (badge != null) badge.setText(Math.round(fraction * 100) + "%");
        if (bar != null) bar.set(fraction);
        if (j == null) {
            // RAAM's Shadow, on Gears 3's bar
            if (stage != null) stage.setText(rj != null && rj.unpacking ? T.t("Unzipping RAAM's Shadow") : T.t("Adding RAAM's Shadow"));
            if (facts != null) facts.setText(rj != null && rj.total > 0 ? Games.size(rj.done) + T.t(" of ") + Games.size(rj.total) : T.t("Starting..."));
            if (file != null) file.setText("");
            return;
        }
        Install.Progress p = j.now;
        if (stage != null) stage.setText(p.stage.title);
        if (facts != null) {
            StringBuilder s = new StringBuilder();
            if (p.bytesTotal > 0) s.append(Games.size(p.bytesDone)).append(T.t(" of ")).append(Games.size(p.bytesTotal));
            else if (p.filesTotal > 0) s.append(p.filesDone).append(T.t(" of ")).append(p.filesTotal).append(T.t(" files"));
            float sp = j.speed();
            if (sp > 0) s.append(s.length() > 0 ? "  ·  " : "").append(Games.size((long) sp)).append("/s");
            s.append(s.length() > 0 ? "  ·  " : "").append(clock(j.elapsedMs())).append(T.t(" elapsed"));
            float left = j.secondsLeft();
            s.append("  ·  ").append(left >= 0 ? T.t("about ") + span(left) + T.t(" left") : T.t("estimating..."));
            facts.setText(s);
        }
        if (file != null) file.setText(p.item == null ? "" : p.item);
    }

    /** A cover with cut corners; a check on it when the game is ready; faded when it was not found. */
    private static final class Cover extends View {
        private final Bitmap b;
        private final boolean ready, faded;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path clip = new Path();
        Cover(Context c, Bitmap b, boolean ready, boolean faded) { super(c); this.b = b; this.ready = ready; this.faded = faded; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cut = Math.min(w, h) * 0.18f;
            clip.reset();
            clip.moveTo(cut, 0); clip.lineTo(w, 0); clip.lineTo(w, h - cut); clip.lineTo(w - cut, h); clip.lineTo(0, h); clip.lineTo(0, cut); clip.close();
            c.save();
            c.clipPath(clip);
            if (b != null) {
                float s = Math.max(w / b.getWidth(), h / b.getHeight());
                c.translate((w - b.getWidth() * s) / 2f, (h - b.getHeight() * s) / 2f);
                c.scale(s, s);
                p.setAlpha(faded ? 90 : 255);
                c.drawBitmap(b, 0, 0, p);
            } else {
                p.setShader(new LinearGradient(0, 0, w, h, 0xFF3A1512, 0xFF120909, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                p.setShader(null);
            }
            c.restore();
            if (ready) {
                float r = h * 0.24f, cx = w - r * 0.9f, cy = h - r * 0.9f;
                p.setStyle(Paint.Style.FILL); p.setColor(Ui.BLOOD); c.drawCircle(cx, cy, r, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Math.max(2f, r * 0.22f)); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(0xFFFFFFFF);
                Path t = new Path();
                t.moveTo(cx - r * 0.45f, cy + r * 0.02f); t.lineTo(cx - r * 0.1f, cy + r * 0.36f); t.lineTo(cx + r * 0.48f, cy - r * 0.32f);
                c.drawPath(t, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
    }

    /** The installing game's bar: a hot fill with a light running through it, so it visibly moves. */
    private static final class Bar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float f, shown = -1;
        Bar(Context c) { super(c); }
        void set(float v) { f = v; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = h / 2f;
            if (shown < 0) shown = f;
            shown += (f - shown) * 0.2f;
            r.set(0, 0, w, h);
            p.setShader(null); p.setColor(0xFF1B1615); c.drawRoundRect(r, rad, rad, p);
            float fw = Math.max(h, w * Math.max(0f, Math.min(1f, shown)));
            r.set(0, 0, fw, h);
            p.setShader(new LinearGradient(0, 0, fw, 0, 0xFF8E1712, Ui.BLOOD_HOT, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, rad, rad, p);
            if (!Ui.still()) {
                float k = (SystemClock.uptimeMillis() % 1600) / 1600f, x = -fw * 0.3f + k * fw * 1.6f;
                p.setShader(new LinearGradient(x - h * 4, 0, x + h * 4, 0, new int[]{0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                c.save(); c.clipRect(0, 0, fw, h); c.drawRoundRect(r, rad, rad, p); c.restore();
                postInvalidateOnAnimation();
            }
            p.setShader(null);
        }
    }

    /** One bar for all four games: full segments for ready games, the installing one filling, missing ones hatched. */
    private static final class Segments extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private float[] parts = new float[0];
        private int active = -1;
        Segments(Context c) { super(c); }
        void set(float[] parts, int active) { this.parts = parts; this.active = active; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            int n = Math.max(1, parts.length);
            float w = getWidth(), h = getHeight(), gap = Ui.dpf(6), slant = h * 0.8f, cell = (w - slant - gap * (n - 1)) / n;
            for (int i = 0; i < parts.length; i++) {
                float x = i * (cell + gap);
                path.reset();
                path.moveTo(x + slant, 0); path.lineTo(x + slant + cell, 0); path.lineTo(x + cell, h); path.lineTo(x, h); path.close();
                p.setStyle(Paint.Style.FILL); p.setColor(parts[i] < 0 ? 0x22FFFFFF : 0xFF1B1615); c.drawPath(path, p);
                if (parts[i] > 0) {
                    c.save(); c.clipPath(path);
                    float pulse = i == active && !Ui.still() ? 0.75f + 0.25f * (float) Math.sin(SystemClock.uptimeMillis() / 220.0) : 1f;
                    p.setColor(i == active ? Ui.alpha(Ui.BLOOD_HOT, pulse) : 0xFFB3261C);
                    c.drawRect(0, 0, x + (cell + slant) * Math.min(1f, parts[i]), h, p);
                    c.restore();
                }
            }
            if (active >= 0 && !Ui.still()) postInvalidateDelayed(50);
        }
    }
}
