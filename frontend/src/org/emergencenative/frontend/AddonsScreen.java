// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * A game's extra content: story add-ons, map packs and the like. Everything here is optional and says so. Each
 * entry is installed from the player's own copy of the add-on, shows its progress here, and can be removed again
 * without touching the game or its saves.
 *
 * Adding one later is meant to take no thought (owner, 2026-12-22): copies found on the device are marked on
 * their rows and go in with one press ("Add all found" when there are several); "Look again" searches the device
 * and the microSD card for a file copied since; choosing a file by hand stays possible for anything not found.
 */
final class AddonsScreen extends Screens.Screen {
    private final Games.Game g;
    private TextView status;
    private Meter meter;
    private boolean wasRunning;

    AddonsScreen(MainActivity a, Games.Game g) { super(a); this.g = g; }
    @Override Screens.Screen fresh() { return new AddonsScreen(a, g); }
    @Override void scene(BreachView b) { b.scene(0.6f, 1.14f, 130, 0.5f, 0f, g.kind, g.tint); }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        col.addView(header(g.title.replace(":", ""), T.t("Extra content")));
        Kit.add(col, Ui.text(a.ui, T.t("Optional. Each one is installed from your own copy, and can be removed any time."), 15, Ui.SECOND), -1, -2, 10);

        // An install under way is shown whichever game it is for (Add all may go through several games' add-ons).
        final Addons.Job job = Addons.job;
        final boolean mine = job != null && job.game == g, running = job != null && job.running();
        status = Ui.text(a.ui, running ? line(job) : mine && job.error != null ? job.error : "", 14, !running && mine && job.error != null ? Ui.ERR : Ui.MUTED);
        Kit.add(col, status, -1, -2, 12);
        status.setVisibility(status.getText().length() == 0 ? View.GONE : View.VISIBLE);
        meter = new Meter(a.ui);
        meter.setVisibility(running ? View.VISIBLE : View.GONE);
        Kit.add(col, meter, -1, Ui.dp(6), 8);
        View top = null;
        if (running) {
            top = Kit.button(a.ui, T.t("Stop"), Plate.SECONDARY, v -> { Addons.stopAll(); status.setText(T.t("Stopping. Nothing half-installed is kept.")); });
            Kit.add(col, top, -2, Ui.dp(52), 12);
            wasRunning = true;
            status.postDelayed(this::tick, 250);
        }

        final boolean ready = a.games.status(g).state == Games.State.READY;
        final List<Addons.Addon> all = Addons.list(g);
        // How many are on the device, as filled segments: one glance says where this game stands.
        if (all.size() > 1) {
            int in = 0, at = -1;
            for (int i = 0; i < all.size(); i++) {
                if (Addons.installed(a, g, all.get(i).id)) in++;
                else if (running && job.game == g && job.addon.id.equals(all.get(i).id)) at = i;
            }
            boolean[] have = new boolean[all.size()];
            for (int i = 0; i < have.length; i++) have[i] = Addons.installed(a, g, all.get(i).id);
            LinearLayout sum = new LinearLayout(a.ui);
            sum.setGravity(android.view.Gravity.CENTER_VERTICAL);
            sum.addView(new Pips(a.ui, have, at), new LinearLayout.LayoutParams(Ui.dp(Math.min(220, 44 * have.length)), Ui.dp(8)));
            TextView n = Ui.text(a.ui, in + T.t(" of ") + all.size() + T.t(" on this device"), 13.5f, in == all.size() ? Ui.SECOND : Ui.MUTED);
            n.setPadding(Ui.dp(12), 0, 0, 0);
            sum.addView(n);
            Kit.add(col, sum, -1, -2, 12);
        }
        // Copies found on the device and not installed yet: all of them with one press.
        final java.util.List<Finder.Found> here = new java.util.ArrayList<>();
        for (Finder.Found f : Finder.addons(g)) if (!Addons.installed(a, g, f.addon)) here.add(f);
        if (!running && ready && here.size() > 1) {
            long bytes = 0;
            for (Finder.Found f : here) bytes += f.size;
            top = Kit.button(a.ui, T.t("Add all found") + "  ·  " + here.size() + "  ·  " + Games.size(bytes), Plate.PRIMARY, v -> {
                for (Finder.Found f : here) for (Addons.Addon x : all) if (x.id.equals(f.addon)) Addons.queue(a, g, x, f.uri());
                a.refresh();
            });
            Kit.add(col, top, -1, Ui.dp(58), 12);
        }
        View first = null;
        for (final Addons.Addon x : all) {
            final boolean have = Addons.installed(a, g, x.id);
            final boolean now = running && job.game == g && job.addon.id.equals(x.id), inLine = Addons.waiting(g, x.id);
            Finder.Found at = null;
            for (Finder.Found f : here) if (f.addon.equals(x.id)) { at = f; break; }
            final Finder.Found found = at;
            // An installed one needs no more words: its tile is lit and checked, and the row says Installed.
            String state = have ? "" : now ? T.t("Installing now") : inLine ? T.t("In line")
                    : found != null ? T.t("Found: ") + found.where
                    : x.size.isEmpty() ? T.t("Not installed") : T.t("Not installed, about ") + x.size;
            String sub = x.about + (x.about.isEmpty() || state.isEmpty() ? "" : ". ") + state;
            LinearLayout row = Kit.row(a.ui, null, x.title, sub, have ? T.t("Installed") : now || inLine ? null : found != null ? T.t("Add") : T.t("Choose file"),
                    running ? null : v -> { if (have) removeDialog(x); else addDialog(x, ready); });
            // Its tile: what it is, and where it stands (AddonTile).
            AddonTile tile = new AddonTile(a.ui, x.tile, have ? AddonTile.INSTALLED : now ? AddonTile.INSTALLING : inLine ? AddonTile.WAITING
                    : found != null ? AddonTile.FOUND : AddonTile.ABSENT);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(Ui.dp(46), Ui.dp(46));
            tp.rightMargin = Ui.dp(14);
            row.addView(tile, 0, tp);
            if (now) live = tile;
            Kit.add(col, row, -1, -2, first == null ? 14 : 8);
            if (first == null) first = row;
        }
        if (all.isEmpty()) Kit.add(col, Ui.text(a.ui, T.t("This game has no extra content in this version."), 15, Ui.MUTED), -1, -2, 14);
        else if (!running) {
            // A file copied to the device since the last look: search again, here, without leaving the page.
            final boolean can = Finder.allowed();
            Kit.add(col, Kit.button(a.ui, Finder.scanning() ? T.t("Looking...") : can ? T.t("Look again on this device") : T.t("Let Emergence Native find them"), Plate.SECONDARY, v -> {
                if (!can) { Finder.ask(a); return; }
                if (Finder.scanning()) return;
                Toast.makeText(a, T.t("Looking through this device and your microSD card..."), Toast.LENGTH_SHORT).show();
                Finder.scan(a, () -> {
                    if (a.isFinishing()) return;
                    int n = 0;
                    for (Finder.Found f : Finder.addons(g)) if (!Addons.installed(a, g, f.addon)) n++;
                    Toast.makeText(a, n == 0 ? T.t("No new add-ons found for this game.") : n == 1 ? T.t("Found 1 add-on.") : T.t("Found ") + n + T.t(" add-ons."), Toast.LENGTH_SHORT).show();
                    if (status != null && status.isAttachedToWindow()) a.refresh();
                });
            }), -1, Ui.dp(52), 14);
        }
        Kit.add(col, Ui.text(a.ui, T.t("No add-on is included with Emergence Native. Your own files are only read, never changed."), 13.5f, Ui.MUTED), -1, -2, 16);
        focus = top != null ? top : first;
        return s[0];
    }

    /** "Installing Fenix Rising Map Pack  120 MB of 258 MB  ·  2 more in line", with the game when it is another one's. */
    private String line(Addons.Job job) {
        int more = Addons.waiting();
        return (job.unpacking ? T.t("Unzipping ") : T.t("Installing ")) + job.addon.title + (job.game == g ? "" : " (" + job.game.title + ")")
                + (job.total > 0 ? "  " + Games.size(job.done) + T.t(" of ") + Games.size(job.total) : "")
                + (more > 0 ? "  ·  " + more + T.t(" more in line") : "");
    }

    /** While an install runs: the bar and the line above it, a few times a second, and one redraw when it ends. */
    private void tick() {
        if (status == null || !status.isAttachedToWindow() || a.isFinishing()) return;
        Addons.Job job = Addons.job;
        if (job == null) return;
        if (job != shown) {
            // The next one in line has started: the rows change (one more installed, another now installing).
            boolean first = shown == null;
            shown = job;
            if (!first) { a.refresh(); return; }
        }
        if (job.running()) {
            meter.set(job.fraction());
            if (live != null) live.progress(job.fraction());
            if (!job.cancel) status.setText(line(job));
            status.postDelayed(this::tick, 250);
        } else if (wasRunning) {
            wasRunning = false;
            if (Addons.waiting() > 0) { status.postDelayed(this::tick, 250); wasRunning = true; return; }   // the next starts in a moment
            if (job.error == null && !job.cancel) Toast.makeText(a, job.addon.title + T.t(" is installed."), Toast.LENGTH_SHORT).show();
            a.refresh();
        }
    }
    private Addons.Job shown;
    /** The tile of the add-on installing now, on this page: its ring follows the install. */
    private AddonTile live;

    /** One slanted segment per add-on: filled when it is on the device, breathing while it goes in. */
    private static final class Pips extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();
        private final boolean[] have;
        private final int active;
        Pips(Context c, boolean[] have, int active) { super(c); this.have = have; this.active = active; }
        @Override protected void onDraw(Canvas c) {
            int n = Math.max(1, have.length);
            float w = getWidth(), h = getHeight(), gap = Ui.dpf(5), slant = h * 0.8f, cell = (w - slant - gap * (n - 1)) / n;
            for (int i = 0; i < have.length; i++) {
                float x = i * (cell + gap);
                path.reset();
                path.moveTo(x + slant, 0); path.lineTo(x + slant + cell, 0); path.lineTo(x + cell, h); path.lineTo(x, h); path.close();
                float pulse = i == active && !Ui.still() ? 0.45f + 0.4f * (float) Math.sin(android.os.SystemClock.uptimeMillis() / 240.0) : 1f;
                p.setColor(have[i] ? 0xFFB3261C : i == active ? Ui.alpha(Ui.BLOOD_HOT, pulse) : 0xFF2A2220);
                c.drawPath(path, p);
            }
            if (active >= 0 && !Ui.still()) Ui.nextFrame(this);
        }
    }

    private void addDialog(final Addons.Addon x, boolean ready) {
        if (!ready) {
            Screens.info(a, x.title, Games.hostedRunning(a, g) ? T.t("Close the game first, then add this.") : T.t("Install the game first. Extra content is added to an installed game."));
            return;
        }
        LinearLayout panel = Screens.panel(a, g.title.replace(":", ""), x.title,
                (x.about.isEmpty() ? "" : x.about + ". ") + T.t("Choose your own copy of this add-on: one package file, or a zip with it inside. Emergence Native checks that it is the right one and makes its own copy.")
                        + (x.size.isEmpty() ? "" : T.t(" It needs about ") + x.size + "."));
        // Found on the device or the microSD card (Finder): offered first, by where it is.
        Finder.Found found = null;
        for (Finder.Found f : Finder.found(g, x.id)) { found = f; break; }
        final Finder.Found use = found;
        if (use != null) {
            Kit.add(panel, Ui.text(a.ui, T.t("Found on this device: ") + Finder.place(use), 14f, Ui.TEXT), -1, -2, 14);
            View take = Kit.button(a.ui, T.t("Use this one"), Plate.PRIMARY, v -> { a.closeDialog(); Addons.start(a, g, x, use.uri()); a.refresh(); });
            Kit.add(panel, take, -1, Ui.dp(58), 14);
        }
        View pick = Kit.button(a.ui, use != null ? T.t("Choose another file") : T.t("Choose file"), use != null ? Plate.SECONDARY : Plate.PRIMARY, v -> {
            a.closeDialog();
            a.pickFile(uri -> { Addons.start(a, g, x, uri); a.refresh(); });
        });
        Kit.add(panel, pick, -1, Ui.dp(58), use != null ? 10 : 18);
        Kit.add(panel, Kit.button(a.ui, T.t("Not now"), Plate.SECONDARY, v -> a.closeDialog()), -1, Ui.dp(54), 10);
        a.dialog(panel, pick);
    }

    private void removeDialog(final Addons.Addon x) {
        if (Games.hostedRunning(a, g)) { Screens.info(a, x.title, T.t("Close the game first, then remove this.")); return; }
        LinearLayout panel = Screens.panel(a, g.title.replace(":", ""), T.t("Remove ") + x.title,
                T.t("Its files are deleted from this device. The game and your saves are not touched, and it can be added again from your own copy at any time."));
        View keep = Kit.button(a.ui, T.t("Keep it"), Plate.PRIMARY, v -> a.closeDialog());
        Kit.add(panel, keep, -1, Ui.dp(58), 18);
        Kit.add(panel, Kit.button(a.ui, T.t("Remove"), Plate.DANGER, v -> {
            a.closeDialog();
            final Context app = a.getApplicationContext();
            new Thread(() -> {
                final long freed = Addons.remove(app, g, x.id);
                a.runOnUiThread(() -> {
                    if (a.isFinishing()) return;
                    Toast.makeText(a, x.title + T.t(" was removed") + (freed > 0 ? ". " + Games.size(freed) + T.t(" freed.") : "."), Toast.LENGTH_SHORT).show();
                    a.refresh();
                });
            }, "addon-remove").start();
        }), -1, Ui.dp(54), 10);
        a.dialog(panel, keep);
    }

    /** A plain progress line; redrawn only when the number moves. */
    private static final class Meter extends View {
        private final Paint p = new Paint();
        private float at;
        Meter(Context c) { super(c); }
        void set(float f) { f = Math.max(0f, Math.min(1f, f)); if (Math.abs(f - at) > 0.002f || f == 1f) { at = f; invalidate(); } }
        @Override protected void onDraw(Canvas c) {
            p.setColor(0xFF1B1615); c.drawRect(0, 0, getWidth(), getHeight(), p);
            p.setColor(Ui.BLOOD_HOT); c.drawRect(0, 0, getWidth() * at, getHeight(), p);
        }
    }
}
