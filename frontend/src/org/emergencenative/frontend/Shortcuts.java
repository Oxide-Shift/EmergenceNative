// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Icon;

import java.util.ArrayList;
import java.util.List;

/**
 * A game on the phone's own home screen, or in another launcher (a player's ask, 2026-12-08).
 *
 * Each shortcut opens this launcher with "play" = the game's id, the same request the tools use: the game starts
 * as if Play was pressed, or the launcher opens on that game's page when it cannot start yet. Installed games are
 * also offered on a long press of the app icon (dynamic shortcuts), and a pinned one keeps working after a game
 * is removed and installed again.
 *
 * Frontends that start apps with extras (ES-DE, Daijisho, Beacon and the like) use the same request:
 * org.emergencenative.frontend/.MainActivity with the string extra play = gow1, gow2, gow3 or gowj.
 */
final class Shortcuts {
    private Shortcuts() {}

    private static String published = null;

    /** The request a shortcut makes. */
    static Intent intent(Context c, Games.Game g) {
        return new Intent(Intent.ACTION_MAIN).setClass(c, MainActivity.class).putExtra("play", g.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static ShortcutInfo info(Context c, Games.Game g) {
        return new ShortcutInfo.Builder(c, "play-" + g.id)
                .setShortLabel(g.title).setLongLabel(g.title)
                .setIcon(icon(c, g)).setIntent(intent(c, g)).build();
    }

    /**
     * Offers the installed games on a long press of the app icon, and brings pinned ones up to date (new cover,
     * new language). Cheap when nothing changed; the pictures are made off the main thread.
     */
    static void publish(MainActivity a) {
        if (a.games == null || a.games.demo != null) return;
        final ArrayList<Games.Game> ready = new ArrayList<>();
        StringBuilder key = new StringBuilder(T.chosen(a));
        for (Games.Game g : Games.ALL) {
            Games.State s = a.games.status(g).state;
            if (s == Games.State.READY || s == Games.State.RUNNING) { ready.add(g); key.append(' ').append(g.id).append(GameArt.slot(g) != null ? '+' : '-'); }
        }
        final String k = key.toString();
        if (k.equals(published)) return;
        published = k;
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            try {
                ShortcutManager sm = app.getSystemService(ShortcutManager.class);
                if (sm == null) return;
                List<ShortcutInfo> list = new ArrayList<>();
                for (Games.Game g : ready) list.add(info(app, g));
                int max = sm.getMaxShortcutCountPerActivity();
                if (list.size() > max) list = list.subList(0, max);
                sm.setDynamicShortcuts(list);
                List<ShortcutInfo> pinned = new ArrayList<>();
                for (ShortcutInfo s : sm.getPinnedShortcuts())
                    for (Games.Game g : Games.ALL) if (s.getId().equals("play-" + g.id)) pinned.add(info(app, g));
                if (!pinned.isEmpty()) sm.updateShortcuts(pinned);
            } catch (RuntimeException e) { Journal.note("shortcuts", String.valueOf(e)); }
        }, "shortcuts").start();
    }

    /** Asks the home screen to take a shortcut to this game. False when the home screen cannot take one. */
    static boolean pin(Context c, Games.Game g) {
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
            return sm.requestPinShortcut(info(c, g), null);
        } catch (RuntimeException e) { Journal.note("shortcut pin", String.valueOf(e)); return false; }
    }

    /**
     * The game's cover, as an adaptive icon: the home screen shows the middle two thirds in its own shape, so the
     * cover is sized for its middle to fill that part. Without a cover, the launcher's own icon.
     */
    private static Icon icon(Context c, Games.Game g) {
        Bitmap cover = GameArt.coverForIcon(c, g);
        if (cover == null) return Icon.createWithResource(c, c.getApplicationInfo().icon);
        final int n = 432, inner = n * 2 / 3;
        Bitmap out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(0xFF0C0C0C);
        float side = Math.min(cover.getWidth(), cover.getHeight()) * 0.85f;   // the part of the cover that shows
        float s = inner / side;
        float w = cover.getWidth() * s, h = cover.getHeight() * s;
        cv.drawBitmap(cover, null, new RectF((n - w) / 2, (n - h) / 2, (n + w) / 2, (n + h) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
        cover.recycle();
        return Icon.createWithAdaptiveBitmap(out);
    }
}
