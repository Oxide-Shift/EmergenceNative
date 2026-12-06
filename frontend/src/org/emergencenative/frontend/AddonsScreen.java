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
 * A game's extra content: story add-ons and the like. Everything here is optional and says so. Each entry is
 * installed from the player's own copy of the add-on (one file, picked with the system's file picker), shows
 * its progress here, and can be removed again without touching the game or its saves.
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
        Kit.add(col, Ui.text(a.ui, T.t("Optional. The game is complete without any of this, and you can add or remove it at any time. Each one is installed from your own copy of the add-on."), 15, Ui.SECOND), -1, -2, 10);

        final Addons.Job job = Addons.job;
        final boolean mine = job != null && job.game == g, running = mine && job.running();
        status = Ui.text(a.ui, running ? T.t("Installing ") + job.addon.title : mine && job.error != null ? job.error : "", 14, mine && !running && job.error != null ? Ui.ERR : Ui.MUTED);
        Kit.add(col, status, -1, -2, 12);
        meter = new Meter(a.ui);
        meter.setVisibility(running ? View.VISIBLE : View.INVISIBLE);
        Kit.add(col, meter, -1, Ui.dp(6), 8);
        if (running) {
            Kit.add(col, Kit.button(a.ui, T.t("Stop"), Plate.SECONDARY, v -> { job.cancel = true; status.setText(T.t("Stopping. Nothing half-installed is kept.")); }), -2, Ui.dp(52), 12);
            wasRunning = true;
            status.postDelayed(this::tick, 250);
        }

        final boolean ready = a.games.status(g).state == Games.State.READY;
        List<Addons.Addon> all = Addons.list(g);
        View first = null;
        for (final Addons.Addon x : all) {
            final boolean have = Addons.installed(a, g, x.id);
            String sub = x.about + (x.about.isEmpty() ? "" : ". ") + (have ? T.t("On this device") : x.size.isEmpty() ? T.t("Not installed") : T.t("Not installed, about ") + x.size);
            View row = Kit.row(a.ui, null, x.title, sub, have ? T.t("Installed") : T.t("Add"), running ? null : v -> { if (have) removeDialog(x); else addDialog(x, ready); });
            Kit.add(col, row, -1, -2, first == null ? 14 : 8);
            if (first == null) first = row;
        }
        if (all.isEmpty()) Kit.add(col, Ui.text(a.ui, T.t("This game has no extra content in this version."), 15, Ui.MUTED), -1, -2, 14);
        Kit.add(col, Ui.text(a.ui, T.t("No add-on is included with Emergence Native. Your own files are only read, never changed."), 13.5f, Ui.MUTED), -1, -2, 16);
        focus = first;
        return s[0];
    }

    /** While an install runs: the bar and the line above it, a few times a second, and one redraw when it ends. */
    private void tick() {
        if (status == null || !status.isAttachedToWindow() || a.isFinishing()) return;
        Addons.Job job = Addons.job;
        if (job == null || job.game != g) return;
        if (job.running()) {
            meter.set(job.fraction());
            if (!job.cancel) status.setText(T.t("Installing ") + job.addon.title + (job.total > 0 ? "  " + Games.size(job.done) + T.t(" of ") + Games.size(job.total) : ""));
            status.postDelayed(this::tick, 250);
        } else if (wasRunning) {
            wasRunning = false;
            if (job.error == null && !job.cancel) Toast.makeText(a, job.addon.title + T.t(" is installed."), Toast.LENGTH_SHORT).show();
            a.refresh();
        }
    }

    private void addDialog(final Addons.Addon x, boolean ready) {
        if (!ready) {
            Screens.info(a, x.title, Games.hostedRunning(a, g) ? T.t("Close the game first, then add this.") : T.t("Install the game first. Extra content is added to an installed game."));
            return;
        }
        LinearLayout panel = Screens.panel(a, g.title.replace(":", ""), x.title,
                (x.about.isEmpty() ? "" : x.about + ". ") + T.t("Choose your own copy of this add-on: one package file, or a zip with it inside.Emergence Native checks that it is the right one and makes its own copy.")
                        + (x.size.isEmpty() ? "" : T.t(" It needs about ") + x.size + "."));
        // Found on the device or the microSD card (Finder): offered first, by where it is.
        Finder.Found found = null;
        if (x.id.equals("raam")) for (Finder.Found f : Finder.found(g, Finder.RAAM)) { found = f; break; }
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
