// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

/**
 * The launcher keeping itself current with as little asking as Android allows (owner, 2026-12-08: "automatically
 * update everything we can... make it as frictionless as humanly possible").
 *
 * With automatic downloads on (the default), a newer launcher in the signed list is downloaded in the background as
 * soon as it is seen, and checked like any other update. Where Android lets this app replace itself without a
 * question (SelfUpdate.silent), it is installed the next time the launcher goes into the background with no game
 * running: the player just finds the new version next time. Where Android insists on asking (the first update after
 * a manual install), the update question comes up once at a quiet moment, already downloaded, so "Update now" is one
 * press. Automatic downloads off: nothing downloads by itself, and the question offers the update as before.
 */
final class LauncherUpdate {
    private LauncherUpdate() {}

    /** The versionCode whose download is finished and checked, or 0. */
    private static volatile int ready;
    private static volatile boolean fetching;
    private static boolean installing;

    static boolean auto(android.content.Context c) { return Prefs.get(c).getBoolean(Prefs.AUTO_DOWNLOADS, true); }

    /** True when the offered launcher is already downloaded and checked. */
    static boolean ready(Packs.Index ix) { return ix != null && ready == ix.launcherCode && ready != 0; }

    /** After each look at the list: fetch a newer launcher in the background. */
    static void kick(final MainActivity a) {
        final Packs.Index ix = Packs.index;
        if (fetching || !auto(a) || ready(ix) || !SelfUpdate.newer(a, ix) || a.games.demo != null) return;
        fetching = true;
        final android.content.Context app = a.getApplicationContext();
        new Thread(() -> {
            String err = SelfUpdate.fetch(app, ix, (d, t) -> { });
            fetching = false;
            if (err == null) {
                ready = ix.launcherCode;
                Journal.note("launcher update", ix.launcherVersion + " downloaded in the background" + (SelfUpdate.silent(app) ? ", installs when the launcher is put away" : ", asks once"));
                a.runOnUiThread(a::maybePromptUpdate);
            } else Journal.note("launcher update", "background download failed: " + err);
        }, "launcher-update").start();
    }

    /**
     * The launcher has gone into the background. A downloaded update that Android will take without a question goes
     * in now, unseen; the app is restarted on the new version the next time it is opened. Never while a game runs.
     */
    static void putAway(MainActivity a) {
        Packs.Index ix = Packs.index;
        if (installing || !auto(a) || !ready(ix) || !SelfUpdate.silent(a) || MainActivity.hostedRunning(a)) return;
        installing = true;
        final android.content.Context app = a.getApplicationContext();
        final String version = ix.launcherVersion;
        final int code = ix.launcherCode;
        new Thread(() -> {
            String err = SelfUpdate.install(app, version, code);
            if (err != null) { installing = false; Journal.note("launcher update", "quiet install failed: " + err); }
        }, "launcher-install").start();
    }

    /** The update question is needed: automatic downloads are off, or Android will ask anyway. */
    static boolean needsQuestion(android.content.Context c) { return !auto(c) || !SelfUpdate.silent(c); }
}
