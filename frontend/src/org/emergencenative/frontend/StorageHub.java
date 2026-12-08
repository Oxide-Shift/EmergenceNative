// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.StatFs;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Storage's lower screen: what the player can do with the space. On a handheld with two screens the stores above
 * already show every size, so this screen does not say them again (owner, 2026-12-08: it "says the same thing twice
 * on top and bottom"): two plates for the things to do, and the four crates to manage a game. On one screen there
 * is no scene above, so the free space and each crate's size are written here.
 */
final class StorageHub {
    private StorageHub() {}

    /** One game's crate: its number stencilled in its colour, its lamp lit when the game is on the device. */
    static final class Crate extends View {
        private final MainActivity a;
        private final int index;
        private final Games.Game game;
        private final boolean present, sized;
        private final String size, mark;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private float f;
        private ValueAnimator glide;

        Crate(MainActivity a, int index, Games.Game g, Games.Status st, boolean sized) {
            super(a.ui);
            this.a = a; this.index = index; game = g;
            present = st.state != Games.State.COMING;
            this.sized = sized;
            size = sized && present && st.gameBytes >= 0 ? Games.size(st.gameBytes) : null;
            mark = g.kind == Art.I ? "1" : g.kind == Art.II ? "2" : g.kind == Art.III ? "3" : "J";
            setBackground(new Plate(Plate.GHOST));
            Kit.pressable(this);
            setContentDescription(g.title + ", " + st.label());
            setMinimumHeight(Ui.dp(sized ? 96 : 78));
        }

        @Override protected void onFocusChanged(boolean gain, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(gain, direction, previous);
            light(gain);
            if (gain) a.storeFocus(index);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) { light(true); a.storeFocus(index); }
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) { if (!isFocused()) light(false); }
            return super.onTouchEvent(e);
        }

        private void light(boolean on) {
            if (glide != null) glide.cancel();
            if (Ui.still()) { f = on ? 1f : 0f; invalidate(); return; }
            glide = Ui.animator(f, on ? 1f : 0f, on ? 300 : 200, Ui.OUT);
            glide.addUpdateListener(v -> { f = (float) v.getAnimatedValue(); invalidate(); });
            glide.start();
        }

        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); if (glide != null) glide.cancel(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), label = sized ? Ui.dpf(22) : 0f;   // every crate leaves the room, so all four are one size
            float pad = Ui.dpf(6), side = Math.min(w - pad * 2, h - label - pad * 2);
            float x = (w - side) / 2f, y = pad + (h - label - pad * 2 - side) / 2f - Ui.dpf(4) * f;
            float k = (present ? 1f : 0.5f) * (0.82f + 0.3f * f);
            if (f > 0.01f) {
                p.setShader(new RadialGradient(w / 2f, y + side / 2f, side * 0.9f, Ui.alpha(Ui.EMBER, 0.32f * f), 0x00FFB36B, Shader.TileMode.CLAMP));
                c.drawCircle(w / 2f, y + side / 2f, side * 0.9f, p);
                p.setShader(null);
            }
            // Body, frame and slats: the same crate as on the shelf above.
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(x, y, x, y + side, shade(0xFF5A4E42, k), shade(0xFF2B2520, k), Shader.TileMode.CLAMP));
            c.drawRect(x, y, x + side, y + side, p);
            p.setShader(null);
            float u = side / 262f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(12 * u); p.setColor(shade(0xFF3A322B, k));
            c.drawRect(x + 6 * u, y + 6 * u, x + side - 6 * u, y + side - 6 * u, p);
            p.setStrokeWidth(3 * u); p.setColor(shade(0xFF1D1916, k));
            c.drawLine(x + 12 * u, y + side * 0.26f, x + side - 12 * u, y + side * 0.26f, p);
            c.drawLine(x + 12 * u, y + side * 0.74f, x + side - 12 * u, y + side * 0.74f, p);
            p.setStyle(Paint.Style.FILL);
            for (int corner = 0; corner < 4; corner++) {
                float ax = corner % 2 == 0 ? x : x + side - 34 * u, ay = corner < 2 ? y : y + side - 34 * u;
                p.setColor(shade(0xFF7A7067, k));
                c.drawRect(ax, ay, ax + 34 * u, ay + 34 * u, p);
                p.setColor(shade(0xFF2A2522, k));
                c.drawCircle(ax + 17 * u, ay + 17 * u, 5 * u, p);
            }
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(Ui.DISPLAY);
            text.setTextSize(124 * u);
            text.setColor(present ? Ui.mix(game.tint, 0xFFFFE2C0, 0.25f * f) : 0xFF4A423C);
            c.drawText(mark, x + side / 2f, y + side * 0.5f + 44 * u, text);
            if (present) {
                p.setColor(Ui.alpha(Ui.OK, 0.35f));
                c.drawCircle(x + side - 52 * u, y + 52 * u, 16 * u, p);
                p.setColor(Ui.OK);
                c.drawCircle(x + side - 52 * u, y + 52 * u, 6.5f * u, p);
            }
            if (size != null) {
                text.setTypeface(Ui.MEDIUM);
                text.setTextSize(Ui.dpf(13.5f));
                text.setColor(Ui.mix(Ui.SECOND, Ui.TEXT, f));
                c.drawText(size, w / 2f, h - Ui.dpf(7), text);
            }
        }

        private static int shade(int color, float k) {
            int r = Math.min(255, Math.round(((color >> 16) & 0xFF) * k)), g = Math.min(255, Math.round(((color >> 8) & 0xFF) * k)), b = Math.min(255, Math.round((color & 0xFF) * k));
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }
    }

    static View home(final Screens.Screen s, final MainActivity a) {
        ScrollView[] scroll = new ScrollView[1];
        LinearLayout col = s.page(scroll);
        col.addView(s.header(null, T.t("Storage")));
        a.storeFocus(-1);
        final boolean above = a.dual;   // the stores are on the screen above: every size is already written there
        // A phone held sideways is wide but short: everything a little lower, so the crates are on screen without scrolling.
        final boolean low = !above && a.ui.getResources().getDisplayMetrics().heightPixels < Ui.dp(480);

        long cache = 0;
        int withCache = 0;
        for (Games.Game g : Games.ALL) {
            Games.Status st = a.games.status(g);
            if (st.cacheBytes > 0) { cache += st.cacheBytes; withCache++; }
        }

        if (!above) {
            StatFs fs = new StatFs(a.getFilesDir().getPath());
            long free = fs.getAvailableBytes(), total = fs.getTotalBytes();
            LinearLayout device = Kit.column(a.ui);
            device.setBackground(new Plate(Plate.CARD));
            device.setPadding(Ui.dp(18), Ui.dp(low ? 7 : 14), Ui.dp(18), Ui.dp(low ? 9 : 16));
            LinearLayout line = new LinearLayout(a.ui);
            line.setGravity(Gravity.BOTTOM);
            line.addView(Ui.medium(a.ui, Games.size(free), low ? 20 : 26, Ui.TEXT));
            TextView of = Ui.text(a.ui, T.t("free of ") + Games.size(total) + T.t(" on this device"), 14, Ui.MUTED);
            of.setPadding(Ui.dp(10), 0, 0, Ui.dp(3));
            line.addView(of);
            device.addView(line);
            Kit.add(device, new Screens.Bar(a.ui, 1f - free / (float) Math.max(1, total)), -1, Ui.dp(low ? 5 : 8), low ? 5 : 10);
            Kit.add(col, device, -1, -2, low ? 8 : 12);
        }

        // What there is to do.
        LinearLayout plates = new LinearLayout(a.ui);
        plates.setClipChildren(false);
        SettingsHub.Card free = new SettingsHub.Card(a, SettingsHub.STORE_FREE, "01", false).quiet()
                .lines(cache > 0 ? Games.size(cache) + T.t(" of shader caches") : T.t("Nothing to clear right now"),
                        cache > 0 ? T.t("Safe to clear; rebuilt as you play") : T.t("Caches build up as you play"));
        free.setOnClickListener(v -> Screens.clearShadersDialog(a, null));
        String where = Saves.treeName(a);
        SettingsHub.Card saves = new SettingsHub.Card(a, SettingsHub.STORE_SAVES, "02", false).quiet()
                .lines(where == null ? T.t("Backups are off") : T.t("Backups are on"), T.t("Bring saves in, take them out"));
        saves.setTag("tour:saves");
        saves.setOnClickListener(v -> a.go(new SavesScreen(a)));
        plates.addView(free, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, -1, 1);
        sp.leftMargin = Ui.dp(10);
        plates.addView(saves, sp);
        plates.setMinimumHeight(Ui.dp(low ? 94 : 118));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, 0, 1);
        pp.topMargin = Ui.dp(low ? 8 : 12);
        col.addView(plates, pp);
        free.sweep(160); saves.sweep(230);

        // And the games themselves, as their crates.
        Kit.add(col, Ui.eyebrow(a.ui, T.t("Manage a game"), Ui.ACCENT_TEXT), -2, -2, low ? 8 : 14);
        LinearLayout crates = new LinearLayout(a.ui);
        crates.setClipChildren(false);
        View first = null;
        for (int i = 0; i < Games.ALL.length; i++) {
            final Games.Game g = Games.ALL[i];
            Crate crate = new Crate(a, i, g, a.games.status(g), !above);
            if (low) crate.setMinimumHeight(Ui.dp(80));
            crate.setOnClickListener(v -> a.go(new Screens.GameOptions(a, g)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) lp.leftMargin = Ui.dp(8);
            crates.addView(crate, lp);
            if (first == null) first = crate;
        }
        crates.setMinimumHeight(Ui.dp(above ? 82 : low ? 80 : 100));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, 0, 1);
        cp.topMargin = Ui.dp(6);
        col.addView(crates, cp);
        if (!low) Kit.add(col, Ui.text(a.ui, above ? T.t("Sizes and free space are on the screen above. Pick a crate for a game's files, saves and shader cache.")
                : T.t("Pick a crate for a game's files, saves and shader cache. Clearing a cache never removes saves."), 13, Ui.MUTED), -1, -2, 8);

        s.focus = free;
        Ui.stagger(col, 40);
        return scroll[0];
    }
}
