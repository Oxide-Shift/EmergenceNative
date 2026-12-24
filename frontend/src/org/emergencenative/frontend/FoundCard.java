// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;


/**
 * The walkthrough's "Your files" card, filling in while the player reads (owner, 2026-12-06: "it can say 'we found
 * your files' during the walkthrough"). The look through the device and microSD card (Finder) and the game code
 * arriving by itself (AutoPacks) both run behind the walkthrough; this card says what each has got to, and
 * redraws itself a few times a second until both are done.
 */
final class FoundCard extends LinearLayout implements Tour.Squeezable {
    private final TextView head, sub;
    private final LinearLayout rows;
    private final TextView code;
    private final Sweep sweep;
    private String drawn = "";
    /** How much air it has given up on a short screen (Tour.Squeezable): 0 none, 1 some, 2 nearly all. */
    private int squeeze;

    /** A short screen (the walkthrough on a 16:9 handheld): the air between its lines goes; no words get smaller. */
    @Override public void squeeze(int level) {
        if (level == squeeze) return;
        squeeze = level;
        int v = level == 0 ? 14 : level == 1 ? 10 : 8;
        setPadding(Ui.dp(16), Ui.dp(v), Ui.dp(16), Ui.dp(v));
        Tour.top(sweep, level == 0 ? 10 : level == 1 ? 8 : 6);
        Tour.top(rows, level == 0 ? 8 : level == 1 ? 6 : 4);
        Tour.top(code, level == 0 ? 12 : level == 1 ? 8 : 6);
        drawn = "";   // the rows are made again in the new shape
        tick();
    }

    FoundCard(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setBackgroundColor(0x660E0B0B);
        setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16), Ui.dp(14));
        head = Ui.display(c, "", Ui.locust ? 17 : 19, Ui.TEXT);
        addView(head);
        sub = Ui.text(c, "", 14.5f, Ui.MUTED);
        Kit.add(this, sub, -1, -2, 4);
        sweep = new Sweep(c);
        Kit.add(this, sweep, -1, Ui.dp(4), 10);
        rows = Kit.column(c);
        Kit.add(this, rows, -1, -2, 8);
        code = Ui.text(c, "", 14f, Ui.SECOND);
        Kit.add(this, code, -1, -2, 12);
        tick();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); tick(); }

    /**
     * The player's checklist: per game its disc and its title update. Never the raw file count. Add-ons are not
     * counted: they are optional and most players own only some, so "9 of 16" would read as something missing.
     * They get their own lines below the games.
     */
    private static int[] score(Context c) {
        int have = 0, of = 0;
        for (Games.Game g : Games.ALL) {
            int in = installed(c, g);
            of++; if (in > 0 || AutoSetup.disc(g) != null) have++;
            if (Install.titleUpdate(g) != null) { of++; if (in > 1 || AutoSetup.updateFound(g)) have++; }
        }
        return new int[]{have, of};
    }

    /**
     * What is already in: 0 nothing, 1 the game (it waits for its title update), 2 the game with its update. Files
     * that were taken in are no longer in the player's folders for the search to find, so a walkthrough run again on
     * a device with all four games ready said "Found 1 of 8", which read as a failure (Thor, 2026-12-24). What is
     * installed counts as had, and its ticks are set. The same test as the installs step's words (MainActivity.cargoWords).
     */
    private static int installed(Context c, Games.Game g) {
        java.io.File home = Games.home(c, g);
        if (home == null || !new java.io.File(home, "game/default.xex").isFile()) return 0;
        return Games.waitsForUpdate(home) ? 1 : 2;
    }

    /** "TU 6" from the update's name, whatever language the name is in ("Обновление игры 6" was cut to "Обновлен…"). */
    private static String tuShort(String name) {
        int i = name.length();
        while (i > 0 && Character.isDigit(name.charAt(i - 1))) i--;
        return i < name.length() ? "TU " + name.substring(i) : name.replace("Title Update", "TU");
    }

    private void tick() {
        boolean looking = Finder.allowed() && (!Finder.looked() || Finder.scanning());
        int[] sc = score(getContext());
        String h, s;
        if (!Finder.allowed()) {
            h = T.t("Let Emergence Native find your files");
            s = T.t("Switch on file access and it looks through this device and your microSD card. It only reads.");
        } else if (looking) {
            h = T.t("Looking for your files...");
            s = T.t("This device and your microSD card.");
        } else if (sc[0] == 0) {
            h = T.t("No game files found yet");
            s = T.t("That's fine: you can choose them yourself on each game.");
        } else {
            h = T.t("Found ") + sc[0] + T.t(" of ") + sc[1];
            s = sc[0] == sc[1] ? T.t("Everything is here.") : T.t("The rest you can add any time.");
        }
        // A .rar cannot be read here: say so instead of leaving the player to wonder (a .zip or .7z works as it is).
        if (Finder.allowed() && !looking && sc[0] < sc[1] && !Finder.rars.isEmpty())
            s = (Finder.rars.size() == 1 ? T.t("A .rar file was found: unpack it first.") : T.t("Some .rar files were found: unpack them first."))
                    + T.t(" Zip and 7z files work as they are.");
        boolean raam = Prefs.raamWanted(getContext());
        StringBuilder key = new StringBuilder(h).append(s).append(looking).append(raam);
        for (Finder.Found f : Finder.found()) key.append(f.file.getPath());
        for (Games.Game g : Games.ALL) key.append(AutoSetup.versionNote(g)).append(installed(getContext(), g));
        String c = codeLine();
        key.append(c);
        if (!key.toString().equals(drawn)) {
            drawn = key.toString();
            head.setText(h); sub.setText(s);
            code.setText(c);
            code.setVisibility(c.isEmpty() ? GONE : VISIBLE);
            rows.removeAllViews();
            if (Finder.allowed()) {
                for (Games.Game g : Games.ALL) rows.addView(gameRow(g, looking), new LayoutParams(-1, -2));
                if (raam) addonRows(looking);
            }
        }
        sweep.on = looking || AutoPacks.busy();
        sweep.setVisibility(sweep.on ? VISIBLE : INVISIBLE);
        removeCallbacks(again);
        if (isAttachedToWindow()) postDelayed(again, looking || AutoPacks.busy() ? 350 : 1500);
    }

    /** One game: its name, then a check for the game and one for its title update. */
    private View gameRow(Games.Game g, boolean looking) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(squeeze == 0 ? 4 : squeeze == 1 ? 2 : 1), 0, Ui.dp(squeeze == 0 ? 4 : squeeze == 1 ? 2 : 1));
        TextView n = Ui.medium(c, g.title.replace("Gears of War", "Gears").replace(": ", " "), 15f, Ui.TEXT);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // Which version was found, when it matters: several (the player picks), a regional one, or one that can't
        // be installed yet.
        String note = looking ? null : AutoSetup.versionNote(g);
        // A version was picked and installed already (the pick itself is not kept past a restart): nothing to ask.
        if (note != null && AutoSetup.needsChoice(g) && setUp(g)) note = null;
        if (note == null) r.addView(n, new LayoutParams(0, -2, 1));
        else {
            LinearLayout name = Kit.column(c);
            name.addView(n);
            TextView v = Ui.text(c, note, 12.5f, AutoSetup.needsChoice(g) ? Ui.SECOND : Ui.MUTED);
            v.setSingleLine(true);
            v.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.addView(v);
            r.addView(name, new LayoutParams(0, -2, 1));
        }
        int in = installed(c, g);
        r.addView(item(c, in > 0 || AutoSetup.disc(g) != null, looking && in == 0, T.t("Game")), new LayoutParams(Ui.dp(96), -2));
        Install.TitleUpdate tu = Install.titleUpdate(g);
        if (tu != null) r.addView(item(c, in > 1 || AutoSetup.updateFound(g), looking && in < 2, tuShort(tu.name)), new LayoutParams(Ui.dp(84), -2));
        return r;
    }

    /** The game is installed or being installed (not waiting for its files). */
    private boolean setUp(Games.Game g) {
        Context c = getContext();
        while (!(c instanceof MainActivity) && c instanceof android.content.ContextWrapper) {
            Context base = ((android.content.ContextWrapper) c).getBaseContext();
            if (base == c) break;
            c = base;
        }
        MainActivity a = c instanceof MainActivity ? (MainActivity) c : MainActivity.live;
        return a != null && a.games != null && a.games.status(g).state != Games.State.NEEDS_SETUP;
    }

    /**
     * The add-ons, when the player wants them looked for: a heading, then one line per game that has some, each
     * found add-on by its name. None found is said plainly, and that it is fine.
     */
    private void addonRows(boolean looking) {
        Context c = getContext();
        LinearLayout h = new LinearLayout(c);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, Ui.dp(squeeze == 0 ? 8 : squeeze == 1 ? 6 : 4), 0, Ui.dp(squeeze == 0 ? 2 : 1));
        h.addView(Ui.medium(c, T.t("Add-ons"), 15f, Ui.TEXT), new LayoutParams(-2, -2));
        h.addView(Ui.text(c, "  " + T.t("optional"), 13f, Ui.MUTED), new LayoutParams(0, -2, 1));
        int found = 0;
        for (Games.Game g : Games.ALL) found += Finder.addons(g).size();
        h.addView(item(c, found > 0, looking, looking ? T.t("Looking") : found == 0 ? T.t("None found") : found + T.t(" found")), new LayoutParams(-2, -2));
        rows.addView(h, new LayoutParams(-1, -2));
        for (Games.Game g : Games.ALL) {
            java.util.List<Finder.Found> l = Finder.addons(g);
            if (l.isEmpty()) continue;
            StringBuilder s = new StringBuilder();
            for (Finder.Found f : l) { String n = Finder.what(f); s.append(s.length() == 0 ? "" : ",  ").append(n.endsWith(" Map Pack") ? n.substring(0, n.length() - 9) : n); }
            LinearLayout r = new LinearLayout(c);
            r.setPadding(0, Ui.dp(squeeze == 0 ? 2 : 1), 0, Ui.dp(squeeze == 0 ? 2 : 1));
            TextView n = Ui.text(c, g.title.replace("Gears of War", "Gears").replace(": ", " "), 13f, Ui.SECOND);
            n.setSingleLine(true);
            r.addView(n, new LayoutParams(Ui.dp(92), -2));
            TextView w = Ui.text(c, s.toString(), 13f, Ui.MUTED);
            // One line a game on a short screen: with five packs for one game the card grew past a 16:9 screen and the
            // walkthrough's Skip / Back / Next row was cut off (Odin 3, 2026-12-23). Where the card has its full
            // height (the upper screen of two) the names run on to a second line. Either way no name is cut in the
            // middle ("Forces of …"): the names that fit whole are shown and the rest are counted, "+2".
            final int most = squeeze == 0 ? 2 : 1;
            final String[] names = s.toString().split(",  ");
            w.setMaxLines(most);
            w.addOnLayoutChangeListener((v, a0, b0, c0, d0, e0, f0, g0, h0) -> {
                int room = w.getWidth() - w.getPaddingLeft() - w.getPaddingRight();
                if (room <= 0) return;
                for (int keep = names.length; keep >= 1; keep--) {
                    StringBuilder t = new StringBuilder();
                    for (int i = 0; i < keep; i++) t.append(i == 0 ? "" : ",  ").append(names[i]);
                    if (keep < names.length) t.append(",  +").append(names.length - keep);
                    if (keep == 1 || android.text.StaticLayout.Builder.obtain(t, 0, t.length(), w.getPaint(), room).build().getLineCount() <= most) {
                        if (!t.toString().contentEquals(w.getText())) { final String say = t.toString(); w.post(() -> w.setText(say)); }
                        return;
                    }
                }
            });
            r.addView(w, new LayoutParams(0, -2, 1));
            rows.addView(r, new LayoutParams(-1, -2));
        }
    }
    /** A check (found), a dim ring (not found), or a faint ring while still looking; and a short word. */
    private static View item(Context c, boolean found, boolean looking, String word) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        Tick t = new Tick(c);
        t.found = found; t.looking = looking;
        l.addView(t, new LayoutParams(Ui.dp(20), Ui.dp(20)));
        TextView w = Ui.text(c, word, 13f, found ? Ui.SECOND : Ui.MUTED);
        w.setSingleLine(true);
        LayoutParams lp = new LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(6);
        l.addView(w, lp);
        return l;
    }
    private final Runnable again = this::tick;
    @Override protected void onDetachedFromWindow() { removeCallbacks(again); super.onDetachedFromWindow(); }

    private String codeLine() {
        if (Packs.off) return "";
        // No connection (a first start made offline, or it dropped): say so; it carries on by itself when back.
        boolean missing = Packs.index == null;
        if (Packs.index != null) for (Packs.Pack p : Packs.index.packs) if (p.kind.equals("game") && p.installed == 0) missing = true;
        if (missing && !Net.online(getContext()))
            return T.t("No internet connection. Game code downloads by itself once you're connected again.");
        if (AutoPacks.busy()) return T.t("Game code downloading by itself  ·  ") + Math.min(AutoPacks.total(), AutoPacks.done() + 1) + T.t(" of ") + Math.max(1, AutoPacks.total())
                + "  ·  " + Math.round(AutoPacks.fraction * 100) + "%";
        Packs.Index ix = Packs.index;
        if (ix == null) return Packs.problem != null ? "" : T.t("Checking for game code...");
        int have = 0, games = 0;
        for (Packs.Pack p : ix.packs) if (p.kind.equals("game")) { games++; if (p.installed > 0) have++; }
        return games == 0 ? "" : have == games ? "✓  " + T.t("Game code for all four games is downloaded") : have + T.t(" of ") + games + T.t(" games downloaded");
    }

    private static final class Tick extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path box = new Path(), tick = new Path();
        boolean found = true, looking;
        Tick(Context c) { super(c); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (!found) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1.6f));
                p.setColor(looking ? 0x40FFFFFF : 0x66FFFFFF);
                cv.drawCircle(w / 2f, h / 2f, w / 2f - Ui.dpf(2), p);
                return;
            }
            Plate.outline(box, 0, 0, w, h, Ui.dpf(3));
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.BLOOD_DARK); cv.drawPath(box, p);
            tick.reset(); tick.moveTo(w * 0.24f, h * 0.52f); tick.lineTo(w * 0.43f, h * 0.70f); tick.lineTo(w * 0.77f, h * 0.31f);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2.2f)); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(Ui.TEXT);
            cv.drawPath(tick, p);
        }
    }

    /** A short red band running back and forth while something is under way. */
    private static final class Sweep extends View {
        private final Paint p = new Paint();
        boolean on;
        Sweep(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth();
            p.setColor(0xFF1B1615); c.drawRect(0, 0, w, getHeight(), p);
            if (!on) return;
            double t = (android.os.SystemClock.uptimeMillis() % 1400) / 1400.0;
            float x = (float) ((1 - Math.cos(t * 2 * Math.PI)) / 2) * w * 0.72f;
            p.setColor(Ui.BLOOD_HOT); c.drawRect(x, 0, x + w * 0.28f, getHeight(), p);
            postInvalidateOnAnimation();
        }
    }
}
