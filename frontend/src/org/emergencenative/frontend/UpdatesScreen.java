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

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;

/**
 * Updates, all in one place: Emergence Native itself, each game's code, the engine parts and the graphics
 * driver. One button brings everything up to date; a game that is already on the device updates in place
 * with no system prompt, and can be put back to the version before. Only the launcher's own update goes
 * through Android's installer (one question, then the app restarts).
 */
final class UpdatesScreen extends Screens.Screen {
    private TextView status;
    private Meter meter;
    private boolean busy;

    UpdatesScreen(MainActivity a) { super(a); }
    @Override Screens.Screen fresh() { return new UpdatesScreen(a); }
    @Override void scene(BreachView b) { b.scene(0.6f, 1.14f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }

    static String name(Packs.Pack p) {
        if (p.kind.equals("game")) { Games.Game g = Games.byId(p.id); return g.id.equals(p.id) ? g.title : p.id; }
        return p.kind.equals("runtime") ? "Engine" : "Graphics driver";
    }

    @Override View build() {
        ScrollView[] s = new ScrollView[1];
        LinearLayout col = page(s);
        col.addView(header(T.t("Settings"), T.t("Updates")));
        final Packs.Index ix = Packs.index;

        // A failed look keeps the last good list on screen, so it must say it failed: "Checked <old date>" alone read
        // as if the press did nothing (owner's video, 2026-12-05).
        String checked = ix == null ? "" : T.t("Checked ") + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(ix.fetched));
        // Straight after a press the answer is said in words, so a look that found nothing new still reads as done.
        String said = answer != null && ix != null && System.currentTimeMillis() - ix.fetched < 15000 && Packs.problem == null ? answer + "  ·  " + T.t("checked just now") : null;
        answer = null;
        status = Ui.text(a.ui, said != null ? said : ix == null ? (Packs.problem != null ? Packs.problem : T.t("Looking for updates..."))
                : Packs.problem != null ? Packs.problem + "  " + checked : checked, 14, Packs.problem != null ? Ui.ACCENT_TEXT : said != null ? Ui.TEXT : Ui.MUTED);
        Kit.add(col, status, -1, -2, 12);
        meter = new Meter(a.ui);
        meter.setVisibility(View.INVISIBLE);
        Kit.add(col, meter, -1, Ui.dp(6), 8);

        final ArrayList<Packs.Pack> due = new ArrayList<>();
        if (ix != null) for (Packs.Pack p : ix.packs) if (p.installed > 0 && p.newer()) due.add(p);
        boolean self = SelfUpdate.newer(a, ix);
        TextView all = Kit.button(a.ui, due.isEmpty() && !self ? T.t("Check again") : due.size() + (self ? 1 : 0) == 1 ? T.t("Update now") : T.t("Update everything"),
                Plate.PRIMARY, v -> { if (due.isEmpty() && !self) recheck(); else chain(new ArrayList<>(due), self); });
        // With no update source in this build a "Check again" could never find anything: it is left out.
        if (!(Packs.off && ix == null)) { Kit.add(col, all, -2, Ui.dp(58), 12); focus = all; }
        button = all;
        if (Packs.checking) looking();
        else if (AutoPacks.busy()) followAuto();

        if (ix != null) {
            Kit.add(col, Ui.eyebrow(a.ui, T.t("This app"), Ui.ACCENT_TEXT), -2, -2, 22);
            Kit.add(col, Kit.row(a.ui, null, "Emergence Native", self ? T.t("Version ") + ix.launcherVersion + T.t(" is ready. Android asks once, then the app restarts")
                    : T.t("You have the newest version"), self ? T.t("Update  ") + Games.size(ix.launcherSize) : a.version(), self ? v -> chain(new ArrayList<>(), true) : null), -1, -2, 8);
            boolean head = false;
            for (final Packs.Pack p : ix.packs) {
                // Engine parts and the driver come along with the game that needs them; they are listed only once they are here.
                if (!p.kind.equals("game") && p.installed == 0) continue;
                if (!head) { Kit.add(col, Ui.eyebrow(a.ui, T.t("Games"), Ui.ACCENT_TEXT), -2, -2, 22); head = true; }
                String sub, value;
                if (p.needsLauncher()) { sub = T.t("Version ") + p.version + T.t(" needs a newer Emergence Native. Update the app first"); value = T.t("Waiting"); }
                else if (p.installed == 0) { sub = T.t("Download the code pack, then locate and provide your own game files"); value = T.t("Get  ") + Games.size(p.size); }
                else if (p.newer()) { sub = T.t("Version ") + p.version + (p.notes.isEmpty() ? "" : ": " + p.notes); value = T.t("Update  ") + Games.size(p.size); }
                else { sub = T.t("Up to date") + (Packs.canRollback(a, p.kind, p.id) ? T.t(". Press to go back to the version before") : ""); value = p.version; }
                final boolean act = !p.needsLauncher() && (p.installed == 0 || p.newer());
                Kit.add(col, Kit.row(a.ui, null, name(p), sub, value, act ? v -> { ArrayList<Packs.Pack> one = new ArrayList<>(); one.add(p); chain(one, false); }
                        : Packs.canRollback(a, p.kind, p.id) ? v -> undo(p) : null), -1, -2, 8);
            }
        }
        Kit.add(col, Ui.text(a.ui, T.t("Emergence Native checks the signature of every code, engine and driver update. Close the game before updating it. Locate and provide your own game files, title updates and add-ons."), 13.5f, Ui.MUTED), -1, -2, 16);
        if (ix == null && Packs.problem == null) { looking(); Packs.check(a, true, () -> { if (!a.isFinishing() && status.isAttachedToWindow()) a.refresh(); }); }
        // A list from a while ago may name versions that were since replaced: look again as the page opens.
        // Once a minute at most: a failed look redraws this page, and with the server away that would look again at
        // once, several times a second for as long as the page stays open (seen on an Odin 3, 2026-12-23).
        else if (ix != null && Packs.installing == 0 && System.currentTimeMillis() - ix.fetched > Packs.FRESH
                && android.os.SystemClock.elapsedRealtime() - lookedAgain > 60_000) {
            lookedAgain = android.os.SystemClock.elapsedRealtime();
            status.post(this::recheck);
        }
        return s[0];
    }

    /** When this page last looked again by itself (not a press of the button). */
    private static long lookedAgain = -60_000;

    /** What the last press found, said once on the page drawn after it. */
    private static String answer;
    private TextView button;
    private boolean following;

    /** While the list is fetched: the button says so and the bar sweeps, so a press always shows it was taken. */
    private void looking() {
        status.setText(T.t("Looking for updates..."));
        status.setTextColor(Ui.MUTED);
        if (button != null) { button.setText(T.t("Checking...")); button.setEnabled(false); button.setAlpha(0.75f); }
        if (!busy) { meter.setVisibility(View.VISIBLE); meter.sweep(true); }
    }

    private void recheck() {
        if (busy || Packs.checking && button != null && !button.isEnabled()) return;
        looking();
        final long from = System.currentTimeMillis();
        Packs.check(a, true, () -> {
            if (a.isFinishing() || !status.isAttachedToWindow()) return;
            Packs.Index ix = Packs.index;
            int n = 0;
            if (ix != null) for (Packs.Pack p : ix.packs) if (p.installed > 0 && p.newer()) n++;
            if (SelfUpdate.newer(a, ix)) n++;
            answer = n == 0 ? T.t("Everything is up to date") : n == 1 ? T.t("1 update found") : n + T.t(" updates found");
            // A very quick answer still shows the sweep for a moment, so the page visibly did something.
            long left = 700 - (System.currentTimeMillis() - from);
            status.postDelayed(() -> { if (!a.isFinishing() && status.isAttachedToWindow()) a.refresh(); }, Math.max(0, left));
        });
    }

    /** Packs arriving by themselves (AutoPacks): the page follows along, and is drawn again when they are in. */
    private void followAuto() {
        if (following && !status.isAttachedToWindow()) return;   // the page was left
        if (!AutoPacks.busy()) { busy = false; if (!a.isFinishing()) a.refresh(); return; }
        following = true;
        busy = true;
        if (button != null) { button.setText(T.t("Downloading...")); button.setEnabled(false); button.setAlpha(0.75f); }
        status.setText(T.t("Downloading by itself  ·  ") + Math.min(AutoPacks.total(), AutoPacks.done() + 1) + T.t(" of ") + Math.max(1, AutoPacks.total()));
        status.setTextColor(Ui.TEXT);
        meter.setVisibility(View.VISIBLE);
        meter.set(AutoPacks.fraction);
        status.postDelayed(this::followAuto, 300);
    }

    /** One after another: the packs, then (last, because it restarts the app) the launcher itself. */
    private void chain(final ArrayList<Packs.Pack> todo, final boolean self) {
        if (AutoPacks.busy() && !todo.isEmpty()) return;   // the same packs are already on their way (followAuto shows it)
        if (busy) return;   // a second press queued the same packs again, and unpacked over the ones just put in use
        busy = true;
        meter.setVisibility(View.VISIBLE);
        if (!todo.isEmpty()) {
            final Packs.Pack p = todo.remove(0);
            Packs.install(a, p, (key, done, total, stage) -> {
                Packs.Pack q = Packs.index == null ? null : Packs.index.find(key.substring(0, key.indexOf('/')), key.substring(key.indexOf('/') + 1));
                status.setText(stage + " " + (q == null ? key : name(q)) + (stage.equals(T.t("Downloading")) ? "  " + Games.size(done) + T.t(" of ") + Games.size(total) : ""));
                meter.set(total <= 0 ? 0 : done / (float) total);
            }, err -> {
                if (a.isFinishing()) return;
                if (err != null) {
                    busy = false;
                    // A newer list replaced the one on screen while the player looked: say so in words, fetch the list
                    // again, and leave one press to finish. Any other failure also refreshes the list.
                    String why = err.equals("stale") ? T.t("A newer version replaced it while this page was open. The list is fresh again: press Update once more.")
                            : sentence(err);
                    Screens.info(a, name(p) + T.t(" was not updated"), why + T.t(" The version you had is untouched."));
                    recheck();
                    return;
                }
                busy = false;   // this one is done; without this the guard at the top takes the last step for a second press
                chain(todo, self);
            });
            return;
        }
        if (self) {
            final Packs.Index ix = Packs.index;
            final Context app = a.getApplicationContext();
            status.setText(T.t("Downloading Emergence Native"));
            new Thread(() -> {
                final String err = SelfUpdate.run(app, ix, (d, t) -> a.runOnUiThread(() -> { status.setText(T.t("Downloading Emergence Native  ") + Games.size(d) + T.t(" of ") + Games.size(t)); meter.set(d / (float) t); }));
                a.runOnUiThread(() -> {
                    busy = false;
                    if (a.isFinishing()) return;
                    if (err != null) Screens.info(a, T.t("Emergence Native was not updated"), sentence(err));
                    else status.setText(T.t("Android is finishing the update. The app restarts by itself."));
                });
            }, "self-update").start();
            return;
        }
        busy = false;
        Toast.makeText(a, T.t("Everything is up to date."), Toast.LENGTH_SHORT).show();
        a.refresh();
    }

    private static String sentence(String s) {
        String t = s.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + s.substring(1);
        return t.endsWith(".") ? t : t + ".";
    }

    private void undo(final Packs.Pack p) {
        LinearLayout panel = Screens.panel(a, name(p), T.t("Go back a version"),
                T.t("Puts back the version that was in use before the last update. Saves are not touched. The newer version can be fetched again here at any time."));
        View keep = Kit.button(a.ui, T.t("Keep this version"), Plate.PRIMARY, v -> a.closeDialog());
        Kit.add(panel, keep, -1, Ui.dp(58), 18);
        Kit.add(panel, Kit.button(a.ui, T.t("Go back"), Plate.SECONDARY, v -> {
            a.closeDialog();
            boolean back = Packs.rollback(a, p.kind, p.id);
            if (back) truth(p.kind, p.id);
            Toast.makeText(a, back ? T.t("The earlier version is back.") : T.t("There is no earlier version to go back to."), Toast.LENGTH_SHORT).show();
            a.refresh();
        }), -1, Ui.dp(54), 10);
        a.dialog(panel, keep);
    }

    /**
     * What the list says of one part, read again from the device. The list works out "installed" and "the build here
     * does what this one does" once, as it is fetched; going back a version changes both. Left as they were, the row
     * went on reading "Up to date" with the list's version until the list was fetched again (seen on a device,
     * 2026-12-23: the Engine row kept showing the test version right after going back). The same rules as the fetch.
     */
    private void truth(String kind, String id) {
        Packs.Index ix = Packs.index;
        Packs.Pack q = ix == null ? null : ix.find(kind, id);
        if (q == null) return;
        q.installed = Packs.installed(a, kind, id);
        q.same = q.installed > 0 && (!q.content.isEmpty() && q.content.equalsIgnoreCase(Packs.installedContent(a, kind, id))
                || !q.own.isEmpty() && q.own.equalsIgnoreCase(Packs.installedOwn(a, kind, id)));
    }

    /** A plain progress line; redrawn only when the number moves. */
    private static final class Meter extends View {
        private final Paint p = new Paint();
        private float at;
        private boolean sweep;
        Meter(Context c) { super(c); }
        void set(float f) { sweep = false; f = Math.max(0f, Math.min(1f, f)); if (Math.abs(f - at) > 0.002f || f == 1f) { at = f; invalidate(); } }
        /** No amount to show yet: a short red band runs back and forth instead. */
        void sweep(boolean on) { sweep = on; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth();
            p.setColor(0xFF1B1615); c.drawRect(0, 0, w, getHeight(), p);
            p.setColor(Ui.BLOOD_HOT);
            if (sweep) {
                double t = (android.os.SystemClock.uptimeMillis() % 1400) / 1400.0;
                float x = (float) ((1 - Math.cos(t * 2 * Math.PI)) / 2) * w * 0.72f;
                c.drawRect(x, 0, x + w * 0.28f, getHeight(), p);
                postInvalidateOnAnimation();
            } else c.drawRect(0, 0, w * at, getHeight(), p);
        }
    }
}
