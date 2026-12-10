// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import java.util.ArrayList;
import java.util.LinkedHashSet;

/**
 * Game code, the engine and the driver arrive by themselves (owner, 2026-12-06: "downloads should happen in general
 * automatically for packs... It should just happen"). On a first start every game's code is fetched while the
 * walkthrough runs; afterwards any newer pack is fetched as soon as the list names it. The game's button says
 * "Downloading update" meanwhile. A game that is running is left alone (its update waits for the next look), and so
 * are the engine and driver while any game runs. Settings, Updates still shows everything and can roll back.
 */
final class AutoPacks {
    private AutoPacks() {}

    /** Keys ("game/gow1") waiting or being fetched, in order. Main thread only. */
    private static final LinkedHashSet<String> queue = new LinkedHashSet<>();
    private static String current;
    /** The pack being fetched, 0..1, for the walkthrough's card. */
    static volatile float fraction;
    static volatile String lastError;
    private static int done, total;

    static boolean busy() { return current != null || !queue.isEmpty(); }

    /** Waiting or being fetched: this game's own code, or the engine or driver it needs. */
    static boolean fetching(String gameId) {
        return busy() && (queue.contains("game/" + gameId) || ("game/" + gameId).equals(current));
    }

    /** "2 of 6", for the walkthrough's card. */
    static int done() { return done; }
    static int total() { return total; }

    /** After each look at the list: queue what is missing or newer, and start. */
    static void kick(MainActivity a) {
        Packs.Index ix = Packs.index;
        if (ix == null || Packs.off) return;
        LauncherUpdate.kick(a);
        // Automatic downloads off: a game's code is still fetched the first time (it cannot be played without it),
        // but updates to what is already here wait for the player on Updates.
        final boolean auto = Prefs.get(a).getBoolean(Prefs.AUTO_DOWNLOADS, true);
        boolean anyRunning = MainActivity.hostedRunning(a);
        int added = 0;
        for (Packs.Pack p : ix.packs) {
            if (p.needsLauncher()) continue;
            boolean want = p.kind.equals("game") ? p.installed == 0 || (auto && p.newer()) : auto && p.installed > 0 && p.newer();
            if (!want) continue;
            if (p.kind.equals("game") ? Games.hostedRunning(a, Games.byId(p.id)) : anyRunning) continue;
            if (queue.add(p.key())) added++;
        }
        if (added > 0 && current == null) { done = 0; total = queue.size(); }
        else total += added;
        next(a);
    }

    private static void next(final MainActivity a) {
        if (current != null) return;
        // Done: a launcher update that waited for these downloads may be offered now.
        if (queue.isEmpty()) { a.refreshSoon(); a.maybePromptUpdate(); return; }
        final String key = queue.iterator().next();
        queue.remove(key);
        Packs.Index ix = Packs.index;
        final Packs.Pack p = ix == null ? null : ix.find(key.substring(0, key.indexOf('/')), key.substring(key.indexOf('/') + 1));
        if (p == null || (!p.newer() && p.installed > 0)) { done++; next(a); return; }
        current = key;
        fraction = 0;
        a.refreshSoon();
        Packs.install(a, p, (k, d, t, stage) -> fraction = t <= 0 ? 0 : d / (float) t, err -> {
            current = null;
            done++;
            if (err != null) {
                // Said once on Updates (the badge stays); tried again at the next look.
                lastError = UpdatesScreen.name(p) + ": " + err;
                Journal.note("automatic update failed", key + ": " + err);
            }
            if (a.isFinishing()) return;
            a.updateBadgeNow();
            next(a);
        });
    }
}
