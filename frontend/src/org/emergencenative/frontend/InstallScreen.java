// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/**
 * An install as it happens: how far, which stage, how long it has run and how long is left, what is being
 * handled right now. The emergence hole opens with the progress and erupts when the game is ready.
 * On a dual-screen device the number and the times own the upper screen; the detail and the controls sit below.
 *
 * It only watches {@link Install#job}; leaving the screen does not stop the install.
 */
final class InstallScreen extends Screens.Screen {
    private final Games.Game g;
    private final Install.Job job;
    private Hero hero;
    private StageBar bar;
    private TextView elapsed, remaining, speed, detail;
    private LinearLayout stages;
    private FrameLayout action;
    private View root;
    private Install.Stage shown;
    private boolean ended, ticking;

    InstallScreen(MainActivity a, Games.Game g) {
        super(a);
        this.g = g;
        Install.Job j = Install.job;
        job = j != null && j.game == g ? j : null;
        a.selected = g;
    }

    @Override Screens.Screen fresh() { return new InstallScreen(a, g); }

    @Override void scene(BreachView b) {
        float power = power();
        if (a.wide) b.scene(0.8f, 0.42f, 92, power, 0.9f, g.kind, g.tint);
        else b.scene(0.5f, 1.04f, 130, power, 0f, g.kind, g.tint);
    }

    /** The hole is nearly shut when the install starts and fully open when it ends. */
    private float power() {
        if (job == null) return 0.4f;
        return job.done ? 1f : 0.22f + 0.7f * job.now.fraction();
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        LinearLayout head = header(null, T.t("Installing ") + g.title.replace(":", ""));
        if (job != null && job.preview) head.addView(Kit.chip(a.ui, T.t("Preview"), Ui.WARN));
        col.addView(head);
        root = s[0];
        if (job == null) {
            Kit.add(col, Ui.text(a.ui, T.t("No install is running."), 16, Ui.SECOND), -2, -2, 24);
            View back = Kit.button(a.ui, T.t("Back"), Plate.SECONDARY, v -> a.back());
            Kit.add(col, back, -2, -2, 18);
            focus = back;
            return root;
        }

        if (a.dual) {
            hero = new Hero(a, true);
            a.stageView(hero.box);
        } else {
            hero = new Hero(a.ui, a.wide);
            Kit.add(col, hero.box, -1, -2, 18);
        }

        bar = new StageBar(a.ui);
        Kit.add(col, bar, -1, Ui.dp(18), a.dual ? 22 : 16);
        detail = Ui.text(a.ui, "", 13.5f, Ui.MUTED);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        Kit.add(col, detail, -1, -2, 8);

        // On two screens the times are already large on the upper one; the deck keeps room for the stages
        // and the button, so nothing has to be scrolled to.
        LinearLayout tiles = new LinearLayout(a.ui);
        tiles.setClipChildren(false);
        elapsed = tile(tiles, T.t("Time passed"), 0);
        remaining = tile(tiles, T.t("Time left"), 8);
        speed = tile(tiles, T.t("Speed"), 8);
        if (!a.dual) Kit.add(col, tiles, -1, -2, 14);

        stages = Kit.column(a.ui);
        stages.setClipChildren(false);
        Kit.add(col, stages, -1, -2, a.dual ? 10 : 14);

        if (!a.dual) Kit.add(col, Ui.text(a.ui, job.preview ? T.t("This is a preview. Nothing is being read or copied.")
                : T.t("Keep Emergence Native open until this is done. Your original files are not changed."), 13.5f, Ui.MUTED), -1, -2, 14);
        action = new FrameLayout(a.ui);
        action.setClipChildren(false);
        Kit.add(col, action, -1, -2, a.dual ? 10 : 14);
        act(T.t("Stop install"), Plate.SECONDARY, v -> confirmStop());

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { if (!ticking) { ticking = true; tick(); } }
            @Override public void onViewDetachedFromWindow(View v) { ticking = false; }
        });
        return root;
    }

    private TextView tile(LinearLayout row, String label, int leftDp) {
        LinearLayout t = Kit.column(a.ui);
        t.setBackground(new Plate(Plate.ROW));
        t.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(12), Ui.dp(13));
        t.addView(Ui.eyebrow(a.ui, label, Ui.ACCENT_TEXT));
        TextView v = Ui.medium(a.ui, "", 19, Ui.TEXT);
        v.setSingleLine(true);
        v.setPadding(0, Ui.dp(5), 0, 0);
        t.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = Ui.dp(leftDp);
        row.addView(t, lp);
        return v;
    }

    private void act(String label, int style, View.OnClickListener click) {
        boolean had = action.hasFocus();
        action.removeAllViews();
        View b = Kit.button(a.ui, label, style, click);
        action.addView(b, new FrameLayout.LayoutParams(-1, -2));
        focus = b;
        if (had) b.requestFocus();
    }

    private void confirmStop() {
        LinearLayout p = Screens.panel(a, g.title.replace(":", ""), T.t("Stop installing"),
                T.t("What has been copied so far is removed. Your original files and your saves stay as they are."));
        LinearLayout row = new LinearLayout(a.ui);
        row.setClipChildren(false);
        row.setGravity(Gravity.END);
        View stop = Kit.button(a.ui, T.t("Stop install"), Plate.DANGER, v -> { job.cancel(); a.closeDialog(); });
        View keep = Kit.button(a.ui, T.t("Keep installing"), Plate.PRIMARY, v -> a.closeDialog());
        row.addView(stop);
        row.addView(keep);
        Ui.margins(keep, 10, 0, 0, 0);
        Kit.add(p, row, -1, -2, 20);
        a.dialog(p, keep);
    }

    // ---- The clockwork ----

    /** The install finished without the title update (the game waits for it). */
    private String tuName() {
        Install.TitleUpdate tu = Install.titleUpdate(g);
        return tu == null ? T.t("its title update") : tu.name + " (" + tu.file + ")";
    }

    private void tick() {
        if (!ticking) return;
        job.tick();
        Install.Progress p = job.now;
        boolean running = job.running();
        float f = job.done ? 1f : p.fraction();
        bar.set(f, job.error != null, running);
        hero.percent.setText(String.valueOf(job.done ? 100 : Math.min(99, (int) (f * 100))));
        String passed = clock(job.elapsedMs());
        String left = job.done ? T.t("Done") : !running ? T.t("Stopped") : left(job.secondsLeft());
        elapsed.setText(passed);
        remaining.setText(left);
        boolean counted = running && p.filesTotal > 0;
        speed.setText(counted && job.speed() > 0 ? Math.round(job.speed() / (1 << 20)) + " MB/s" : "–");
        hero.times.setText(job.done ? T.t("Took ") + passed : !running ? T.t("Stopped after ") + passed
                : passed + T.t(" passed   ·   ") + (job.secondsLeft() < 0 ? T.t("working out the time left") : left + T.t(" left")));
        if (job.error != null) { detail.setText(job.error); detail.setTextColor(Ui.ERR); detail.setSingleLine(false); }
        else if (counted) detail.setText(String.format(Locale.US, T.t("%,d of %,d files   ·   %s of %s   ·   %s"),
                p.filesDone, p.filesTotal, gb(p.bytesDone), gb(p.bytesTotal),
                a.dual ? speed.getText() : p.item == null ? "" : p.item));
        else detail.setText(job.done ? (job.needsUpdate ? T.t("Your game is installed and ready to go. To play, it needs ") + tuName() + T.t(". Locate and provide your own copy, then choose Add title update on the game.") : T.t("Everything is in place.")) : job.stopped ? T.t("The install was stopped.")
                : job.preview ? T.t("This is a preview. Nothing is being read or copied.") : T.t("Keep Emergence Native open until this is done."));

        if (p.stage != shown || !running) { shown = p.stage; rows(p.stage, running); }
        if (a.dual) a.stagePower(power()); else scene(a.breach);

        if (running) { root.setKeepScreenOn(true); root.postDelayed(this::tick, 100); return; }
        if (ended) return;
        ended = true;
        root.setKeepScreenOn(false);
        if (job.done) {
            a.breach.erupt();
            if (!job.preview && !job.needsUpdate) {
                detail.setSingleLine(false);
                detail.setText(T.t("Everything is in place.") + " " + T.t("This game is copied and checked, so you can delete its original disc file (.iso) to free up space. Keep a backup somewhere in case you ever want to reinstall."));
            }
            hero.stage(job.needsUpdate ? T.t("Needs its title update") : T.t("Ready to open"), job.needsUpdate ? Ui.WARN : Ui.OK);
            if (job.preview) act(T.t("Done"), Plate.PRIMARY, v -> a.back());
            else if (job.needsUpdate) act(T.t("Add title update"), Plate.PRIMARY, v -> { a.back(); TitleUpdateFlow.addLater(a, g); });
            else act(T.t("Play now"), Plate.PRIMARY, v -> { a.back(); a.launch(g); });
        } else {
            hero.stage(job.error != null ? T.t("Needs attention") : T.t("Install stopped"), job.error != null ? Ui.ERR : Ui.MUTED);
            act(T.t("Back"), Plate.SECONDARY, v -> a.back());
        }
    }

    private void rows(Install.Stage at, boolean running) {
        if (running) hero.stage(at.title, Ui.TEXT);
        stages.removeAllViews();
        Install.Stage[] all = Install.Stage.values();
        for (int i = 0; i < all.length; i++) {
            boolean done = job.done || i < at.ordinal();
            boolean current = !job.done && i == at.ordinal();
            boolean error = current && job.error != null;
            LinearLayout r = new LinearLayout(a.ui);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setBackground(new Plate(Plate.ROW).accent(error ? Ui.ERR : Ui.ACCENT_TEXT));
            r.setSelected(current && (running || error));
            r.setMinimumHeight(Ui.dp(a.dual ? 44 : 54));
            r.setPadding(Ui.dp(18), Ui.dp(a.dual ? 4 : 8), Ui.dp(16), Ui.dp(a.dual ? 4 : 8));
            r.addView(Ui.display(a.ui, "0" + (i + 1), 15, current ? Ui.ACCENT_TEXT : Ui.MUTED), new LinearLayout.LayoutParams(Ui.dp(40), -2));
            LinearLayout c = Kit.column(a.ui);
            c.addView(Ui.medium(a.ui, all[i].title, 15.5f, done || current ? Ui.TEXT : Ui.SECOND));
            TextView sub = Ui.text(a.ui, error ? T.t("Stopped here") : current ? (running ? all[i].sub : T.t("Stopped here")) : done ? T.t("Done") : T.t("Waiting"), 13, error ? Ui.ERR : Ui.MUTED);
            sub.setPadding(0, Ui.dp(2), 0, 0);
            c.addView(sub);
            r.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
            if (done || error) r.addView(new Kit.Glyph(a.ui, done ? Art.CHECK : Art.ALERT, done ? Ui.OK : Ui.ERR), new LinearLayout.LayoutParams(Ui.dp(20), Ui.dp(20)));
            else if (current && running) r.addView(new Kit.Dot(a.ui, Ui.WARN, true), new LinearLayout.LayoutParams(Ui.dp(10), Ui.dp(10)));
            r.setAlpha(done || current ? 1f : 0.62f);
            Kit.add(stages, r, -1, -2, i == 0 ? 0 : a.dual ? 4 : 6);
        }
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** Said the way a person would: nothing until it is known, then whole minutes. */
    private static String left(float seconds) {
        if (seconds < 0) return T.t("Working it out");
        if (seconds < 50) return T.t("Under a minute");
        long min = Math.round(Math.ceil(seconds / 60f));
        return min >= 60 ? T.t("About ") + min / 60 + T.t(" h ") + min % 60 + T.t(" min") : T.t("About ") + min + T.t(" min");
    }

    private static String gb(long bytes) { return String.format(Locale.ROOT, "%.1f GB", bytes / (double) (1L << 30)); }

    // ---- The big number ----

    private final class Hero {
        final LinearLayout box;
        final TextView percent, times;
        private final FrameLayout stageHolder;
        private final Context c;
        private final boolean big;
        private String stageShown;

        Hero(Context c, boolean big) {
            this.c = c; this.big = big;
            box = Kit.column(c);
            box.setClipChildren(false);
            box.addView(Ui.eyebrow(c, T.t("Installing"), Ui.WARN));
            TextView title = Ui.display(c, g.title.replace(":", ""), big ? (Ui.locust ? 26 : 32) : (Ui.locust ? 18 : 22), Ui.TEXT);
            title.setShadowLayer(Ui.dp(14), 0, Ui.dp(2), 0xE6000000);
            Kit.add(box, title, -2, -2, 8);
            LinearLayout line = new LinearLayout(c);
            line.setGravity(Gravity.BOTTOM);
            percent = Ui.display(c, "0", big ? 104 : 64, Ui.TEXT);
            percent.setIncludeFontPadding(false);
            percent.setShadowLayer(Ui.dp(22), 0, Ui.dp(3), 0xF0000000);
            line.addView(percent);
            TextView sign = Ui.medium(c, "%", big ? 34 : 24, Ui.ACCENT_TEXT);
            sign.setPadding(Ui.dp(8), 0, 0, Ui.dp(big ? 14 : 8));
            line.addView(sign);
            Kit.add(box, line, -2, -2, big ? 4 : 2);
            stageHolder = new FrameLayout(c);
            Kit.add(box, stageHolder, -2, -2, big ? 6 : 4);
            times = Ui.medium(c, "", big ? 17 : 14.5f, Ui.SECOND);
            Kit.add(box, times, -2, -2, big ? 12 : 8);
        }

        void stage(String name, int color) {
            if (name.equals(stageShown)) return;
            stageShown = name;
            stageHolder.removeAllViews();
            TextView t = Ui.display(c, name, big ? 20 : 16, color);
            stageHolder.addView(t);
            Ui.rise(t, 0);
        }
    }

    // ---- The bar: one segment per stage, a hot edge, a slow sheen ----

    static final class StageBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private float target, at;
        private boolean bad, live = true;
        private long last;
        private Shader fill;

        StageBar(Context c) { super(c); }

        void set(float f, boolean bad, boolean live) {
            target = Math.max(0, Math.min(1, f));
            this.bad = bad; this.live = live;
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            fill = new LinearGradient(0, 0, w, 0, new int[]{Ui.CLOT, Ui.BLOOD, Ui.BLOOD_HOT}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas c) {
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.05f, (now - last) / 1000f);
            last = now;
            at += (target - at) * (Ui.still() ? 1f : 1f - (float) Math.exp(-dt * 7f));
            float w = getWidth(), h = getHeight(), gap = Ui.dpf(4), cut = h * 0.45f;
            Install.Stage[] all = Install.Stage.values();
            // Short stages still get a slab wide enough to read as one; the edge is mapped stage by stage.
            float sum = 0, edge = w;
            for (Install.Stage s : all) sum += Math.max(s.weight, 0.09f);
            float x = 0, real = 0;
            for (Install.Stage s : all) {
                float dw = w * Math.max(s.weight, 0.09f) / sum;
                if (at < real + s.weight) { edge = x + dw * Math.max(0f, at - real) / s.weight; break; }
                x += dw; real += s.weight;
            }
            x = 0;
            for (int i = 0; i < all.length; i++) {
                float dw = w * Math.max(all[i].weight, 0.09f) / sum;
                float l = x, r = i == all.length - 1 ? w : x + dw - gap;
                x += dw;
                // Each segment is a cut slab, like the plates around it.
                clip.rewind();
                clip.moveTo(l, 0); clip.lineTo(r - cut, 0); clip.lineTo(r, cut); clip.lineTo(r, h);
                clip.lineTo(l + cut, h); clip.lineTo(l, h - cut); clip.close();
                p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0xFF0B0909);
                c.drawPath(clip, p);
                if (edge > l) {
                    c.save();
                    c.clipPath(clip);
                    float to = Math.min(edge, r);
                    if (bad) p.setColor(Ui.ERR); else { p.setColor(0xFFFFFFFF); p.setShader(fill); }
                    c.drawRect(l, 0, to, h, p);
                    p.setShader(null);
                    if (live && !Ui.still()) {
                        // A slow sheen over what is done.
                        float sx = (now % 2600) / 2600f * (w + h * 6) - h * 3;
                        p.setColor(0x24FFFFFF);
                        c.save(); c.skew(-0.5f, 0);
                        c.drawRect(sx + h * 0.25f, 0, sx + h * 1.6f + h * 0.25f, h, p);
                        c.restore();
                    }
                    if (edge < r && !bad) {
                        float pulse = Ui.still() || !live ? 1f : 0.7f + 0.3f * (float) Math.sin(now / 260.0);
                        for (int k = 5; k >= 1; k--) {
                            p.setColor(Ui.alpha(Ui.EMBER, 0.11f * pulse));
                            c.drawRect(Math.max(l, edge - Ui.dpf(5) * k), 0, edge, h, p);
                        }
                        p.setColor(Ui.EMBER);
                        c.drawRect(Math.max(l, edge - Ui.dpf(3)), 0, edge, h, p);
                    }
                    c.restore();
                }
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1)); p.setColor(0xFF3A2F2C);
                c.drawPath(clip, p);
            }
            if (!Ui.still() && (live || Math.abs(target - at) > 0.001f)) postInvalidateOnAnimation();
        }
    }
}
