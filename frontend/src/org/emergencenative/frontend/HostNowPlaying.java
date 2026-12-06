// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.Activity;
import android.view.View;

import java.util.concurrent.Callable;

/**
 * The launcher's Now Playing card, over the game's "Preparing shaders" screen, where the menu music carries on. Like
 * HostUnlock, the game host finds this class by name; a host built without the launcher shows no card.
 */
public final class HostNowPlaying {
    private HostNowPlaying() {}

    /** A card anchored to the right; progress gives 0..1 through the piece (or -1). */
    public static View card(Activity a, final Callable<Float> progress) {
        Ui.init(a);
        return new NowPlaying(a, () -> {
            try { Float f = progress.call(); return f == null ? -1f : f; } catch (Exception e) { return -1f; }
        }, true);
    }

    /** Brings the card in naming this piece of the collection (or keeps it open with the new name). */
    public static void show(View card, String title) {
        if (card instanceof NowPlaying) ((NowPlaying) card).show(title, Music.COLLECTION, true);
    }
}
