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
final class InstallsCard extends LinearLayout implements Tour.Squeezable {
    private final MainActivity a;
    private final TextView head, summary, addon;
    private final Segments segments;
    private final LinearLayout rows;
    private String drawn = "";
    /** How much height it has given up on a short screen (Tour.Squeezable): 0 none, 1 less air, 2 its smallest. */
    private int squeeze;
    private int shownActive = -1;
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

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); shownActive = -1; tick(); }

    /**
     * A short screen (the walkthrough on a 16:9 handheld: about 270 dp for this board): first the air goes, then
     * the covers get smaller and a game's add-ons move up beside its name. No words get smaller.
     */
    @Override public void squeeze(int level) {
        if (level == squeeze) return;
        squeeze = level;
        boolean on = level > 0;
        setPadding(Ui.dp(18), Ui.dp(on ? 10 : 16), Ui.dp(18), Ui.dp(on ? 10 : 14));
        Tour.top(summary, on ? 2 : 4);
        Tour.top(segments, on ? 6 : 10);
        Tour.top(rows, on ? 4 : 8);
        Tour.top(addon, on ? 4 : 6);
        drawn = "";   // the rows are made again in the new shape
        tick();
    }

    /**
     * In the walkthrough's scrolling window (the board taller than the room it has): the game installing is brought
     * into view when its turn comes, so the live row is never the one out of sight.
     */
    private void reveal(int index) {
        if (index < 0 || index >= rows.getChildCount()) return;
        if (!(getParent() instanceof android.widget.ScrollView)) return;
        android.widget.ScrollView sv = (android.widget.ScrollView) getParent();
        View r = rows.getChildAt(index);
        int top = rows.getTop() + r.getTop(), bottom = top + r.getHeight(), y = sv.getScrollY();
        if (bottom + Ui.dp(8) > y + sv.getHeight()) y = bottom + Ui.dp(8) - sv.getHeight();
        if (top - Ui.dp(8) < y) y = Math.max(0, top - Ui.dp(8));
        if (y != sv.getScrollY()) sv.smoothScrollTo(0, y);
    }
    @Override protected void onDetachedFromWindow() { removeCallbacks(again); super.onDetachedFromWindow(); }
    private final Runnable again = this::tick;

    private enum Kind { ACTIVE, PREPARING, ADDON, READY, NEEDS_TU, QUEUED, WAITING, STOPPED, MISSING }

    /**
     * A game's add-ons ride on its row (owner, 2026-12-06: "+ RAAMS Shadow" under Gears 3, and "the single loading
     * bar should also just include RAAMs Shadow"; from 2026-12-22 the map packs too): when the player asked for
     * add-ons and some were found, the game is not ready until they are in, and its one bar covers them all.
     */
    private final java.util.Map<String, java.util.List<Addons.Addon>> ride = new java.util.HashMap<>();
    private final java.util.Map<String, Integer> rideIn = new java.util.HashMap<>();

    private java.util.List<Addons.Addon> ride(Games.Game g) {
        java.util.List<Addons.Addon> l = ride.get(g.id);
        return l == null ? java.util.Collections.<Addons.Addon>emptyList() : l;
    }
    /** How many of the game's riding add-ons are installed. */
    private int rideIn(Games.Game g) { Integer n = rideIn.get(g.id); return n == null ? 0 : n; }
    /** Add-ons ride along and at least one is still to go in. */
    private boolean rideOpen(Games.Game g) { return !ride(g).isEmpty() && rideIn(g) < ride(g).size(); }

    /** The add-on installing for this game right now, or null. */
    private static Addons.Job addonJob(Games.Game g) {
        Addons.Job aj = Addons.job;
        return aj != null && aj.game == g && aj.running() ? aj : null;
    }
    /** About how many bytes an add-on is: its found copy's size, or a typical map pack. */
    private static long addonBytes(Games.Game g, Addons.Addon x) {
        java.util.List<Finder.Found> f = Finder.found(g, x.id);
        return f.isEmpty() ? (x.id.equals("raam") ? 2L << 30 : 256L << 20) : Math.max(1, f.get(0).size);
    }
    private long rideBytes(Games.Game g) {
        long n = 0;
        for (Addons.Addon x : ride(g)) n += addonBytes(g, x);
        return n;
    }
    /** The bytes of riding add-ons still to copy, the one under way counted by what it has left. */
    private long rideLeft(Games.Game g) {
        long n = 0;
        Addons.Job aj = addonJob(g);
        java.util.Set<String> installed = a.games.status(g).addons;
        for (Addons.Addon x : ride(g)) {
            if (installed.contains(x.id)) continue;
            long b = addonBytes(g, x);
            n += aj != null && aj.addon.id.equals(x.id) ? Math.round(b * (1f - aj.fraction())) : b;
        }
        return n;
    }
    /** How much of a game's bar is the game itself (the rest is its add-ons). */
    private float gameShare(Games.Game g) { long b = bytes(g); return b / (float) (b + rideBytes(g)); }
    private Kind kind(Games.Game g) {
        if (Install.running(g) != null) return Kind.ACTIVE;
        if (AutoSetup.preparing == g) return Kind.PREPARING;
        Install.Job last = Install.job;
        if (last != null && last.game == g && last.error != null) return Kind.STOPPED;
        Games.Status st = a.games.status(g);
        if (AutoSetup.failed.containsKey(g.id) && st.state == Games.State.NEEDS_SETUP) return Kind.STOPPED;
        if (st.needsUpdate) return Kind.NEEDS_TU;
        if (st.state == Games.State.READY || st.state == Games.State.RUNNING) {
            if (rideOpen(g)) return Kind.ADDON;
            return Kind.READY;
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
        StringBuilder rides = new StringBuilder();
        for (Games.Game g : Games.ALL) {
            java.util.Set<String> installed = a.games.status(g).addons;
            java.util.List<Addons.Addon> l = AutoSetup.riding(getContext(), g, installed);
            int in = 0;
            for (Addons.Addon x : l) { boolean have = installed.contains(x.id); if (have) in++; rides.append(x.id).append(have ? '+' : '-'); }
            ride.put(g.id, l);
            rideIn.put(g.id, in);
            rides.append('|');
        }
        Kind[] k = new Kind[Games.ALL.length];
        int ready = 0, active = -1;
        boolean needsUpdate = false;
        long queuedBytes = 0;
        for (int i = 0; i < k.length; i++) {
            Games.Game g = Games.ALL[i];
            k[i] = kind(g);
            if (k[i] == Kind.READY) ready++;
            if (k[i] == Kind.NEEDS_TU) needsUpdate = true;
            if (k[i] == Kind.ACTIVE || k[i] == Kind.PREPARING || (k[i] == Kind.ADDON && active < 0)) active = i;
            if (k[i] == Kind.QUEUED) queuedBytes += bytes(g);
            // A game's add-ons, still to go in after it (or going in now).
            if (rideOpen(g) && (k[i] == Kind.QUEUED || k[i] == Kind.ACTIVE || k[i] == Kind.PREPARING || k[i] == Kind.ADDON)) queuedBytes += rideLeft(g);
        }
        Addons.Job rj = active >= 0 ? addonJob(Games.ALL[active]) : null;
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
        else { h = T.t("Your games"); s = needsUpdate ? T.t("Installed  ·  needs title update") : AutoSetup.running() ? T.t("Getting ready...") : T.t("They install as soon as you choose where they live."); }
        // The question asked most (owner, 2026-12-28): may the disc file go now? Only once nothing here still needs it.
        // With all four ready it takes the place of "Pick one": the card has no room for both in the longer languages.
        if (ready > 0 && discsDone(k)) s = (ready == Games.ALL.length ? "" : s + "\n") + T.t("Your games are copied and checked, so you can delete the original disc files (.iso) to free up space. Keep a backup somewhere in case you ever want to reinstall.");
        head.setText(h);
        summary.setText(s);
        float[] parts = new float[k.length];
        for (int i = 0; i < k.length; i++)
            parts[i] = k[i] == Kind.READY || k[i] == Kind.NEEDS_TU ? 1f : k[i] == Kind.MISSING || k[i] == Kind.STOPPED ? -1f : share(Games.ALL[i], k[i], job, rj);
        segments.set(parts, active);

        StringBuilder key = new StringBuilder();
        for (Kind x : k) key.append(x).append('|');
        key.append(rides);
        if (!key.toString().equals(drawn)) {
            drawn = key.toString();
            rows.removeAllViews();
            for (int i = 0; i < k.length; i++) rows.addView(row(Games.ALL[i], k[i]), new LayoutParams(-1, -2));
        }
        // What the rows cannot say about add-ons: one that stopped, or none found at all.
        String ad = addonLine();
        addon.setText(ad);
        addon.setVisibility(ad.isEmpty() ? GONE : VISIBLE);
        if (active != shownActive) { shownActive = active; final int show = active; post(() -> reveal(show)); }
        Addons.Job aj = Addons.job;
        boolean addonBusy = aj != null && aj.running();
        // The live parts of the game installing, every tick.
        if (active >= 0 && active < rows.getChildCount()) live(rows.getChildAt(active), k[active], job, k[active] == Kind.ADDON ? rj : null, share(Games.ALL[active], k[active], job, rj));
        removeCallbacks(again);
        if (isAttachedToWindow()) postDelayed(again, active >= 0 || addonBusy ? 500 : 1500);
    }

    /** No game or add-on is being installed, waits for its turn or stopped half way: no original file is needed any more. */
    private static boolean discsDone(Kind[] k) {
        Addons.Job aj = Addons.job;
        if (aj != null && aj.running()) return false;   // not AutoSetup.running(): that stays true once looking has begun
        for (Kind x : k) if (x != Kind.READY && x != Kind.NEEDS_TU && x != Kind.MISSING) return false;
        return true;
    }

    /** How far along one game's bar is: it covers the game's add-ons too when they ride along. */
    private float share(Games.Game g, Kind k, Install.Job job, Addons.Job rj) {
        float w = rideOpen(g) ? gameShare(g) : 1f;
        if (k == Kind.ACTIVE && job != null && job.game == g) return job.now.fraction() * w;
        if (k == Kind.ADDON) {
            long all = Math.max(1, rideBytes(g));
            return w + (1f - w) * Math.max(0f, Math.min(1f, (all - rideLeft(g)) / (float) all));
        }
        return 0f;
    }

    /** Only what the rows cannot say: an add-on that stopped, or add-ons asked for and none found. */
    private String addonLine() {
        boolean any = false;
        for (Games.Game g : Games.ALL) {
            for (Addons.Addon x : Addons.list(g))
                if (Addons.stopped(g, x.id) != null) return x.title + T.t(" stopped  ·  add it from the game's Details, under Extra content");
            if (!ride(g).isEmpty()) any = true;
        }
        if (!Prefs.get(getContext()).getBoolean(Prefs.RAAM_LOOK, false) || any || !Finder.looked() || Finder.scanning()) return "";
        return T.t("No add-ons found  ·  add them any time from a game's Details, under Extra content");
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
        final boolean least = squeeze >= 2;   // the smallest shape: smaller covers, add-ons beside the name
        int air = big ? (squeeze == 0 ? 10 : squeeze == 1 ? 8 : 6) : (squeeze == 0 ? 6 : squeeze == 1 ? 3 : 2);
        r.setPadding(Ui.dp(big ? 10 : 2), Ui.dp(air), Ui.dp(big ? 10 : 2), Ui.dp(air));
        if (big) r.setBackgroundColor(0x40000000);
        // the cover, or the game's own emblem colour when there is none yet
        Cover cover = new Cover(c, GameArt.slot(g), k == Kind.READY || k == Kind.NEEDS_TU, k == Kind.MISSING || k == Kind.STOPPED);   // ADDON: no check until its add-ons are in
        int ch = Ui.dp(big ? (least ? 44 : 64) : (least ? 30 : 38));
        r.addView(cover, new LayoutParams(Math.round(ch * 1.31f), ch));
        LinearLayout col = Kit.column(c);
        LayoutParams cp = new LayoutParams(0, -2, 1);
        cp.leftMargin = Ui.dp(12);
        r.addView(col, cp);
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = Ui.medium(c, g.title.replace("Gears of War", "Gears").replace(": ", " "), big ? 16.5f : 15f, Ui.TEXT);
        n.setSingleLine(true);
        java.util.List<Addons.Addon> with = ride(g);
        // In the smallest shape the add-ons line goes between the name and the badge, not under the name.
        final boolean beside = least && !with.isEmpty();
        top.addView(n, beside ? new LayoutParams(-2, -2) : new LayoutParams(0, -2, 1));
        TextView plus = null;
        if (!with.isEmpty()) {
            // One add-on by its name; several as a count, with how many are in.
            int in = rideIn(g);
            boolean all = in == with.size();
            String words = with.size() == 1 ? with.get(0).title + (all ? "  ✓" : "")
                    : with.size() + T.t(" add-ons") + (all ? "  ✓" : in > 0 ? "  ·  " + in + T.t(" of ") + with.size() + T.t(" added") : "");
            plus = Ui.text(c, "+ " + words, big ? 14f : 13f, all ? Ui.SECOND : Ui.ACCENT_TEXT);
            plus.setSingleLine(true);
            plus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        if (beside) {
            LayoutParams pp = new LayoutParams(0, -2, 1);
            pp.leftMargin = Ui.dp(10);
            top.addView(plus, pp);
        }
        TextView badge = Ui.text(c, word(g, k), 13.5f, k == Kind.READY ? Ui.TEXT : big ? Ui.ACCENT_TEXT : Ui.MUTED);
        badge.setSingleLine(true);
        badge.setMaxWidth(Ui.dp(420));
        badge.setEllipsize(android.text.TextUtils.TruncateAt.END);
        badge.setTag("badge");
        top.addView(badge, new LayoutParams(-2, -2));
        col.addView(top);
        if (plus != null && !beside) Kit.add(col, plus, -2, -2, 1);
        if (big) {
            TextView stage = Ui.text(c, k == Kind.PREPARING ? T.t("Checking your title update") : "", 13.5f, Ui.SECOND);
            stage.setTag("stage");
            Kit.add(col, stage, -1, -2, 2);
            Bar bar = new Bar(c);
            bar.setTag("bar");
            Kit.add(col, bar, -1, Ui.dp(least ? 8 : 10), least ? 4 : 6);
            TextView facts = Ui.text(c, "", 12.5f, Ui.MUTED);
            facts.setTag("facts");
            facts.setSingleLine(true);
            Kit.add(col, facts, -1, -2, least ? 3 : 5);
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
            // An add-on, on its game's bar
            if (stage != null) stage.setText(rj == null ? T.t("Adding its add-ons") : (rj.unpacking ? T.t("Unzipping ") : T.t("Adding ")) + rj.addon.title);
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
            if (active >= 0 && !Ui.still()) Ui.nextFrame(this);
        }
    }
}
