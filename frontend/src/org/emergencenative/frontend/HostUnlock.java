// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.Activity;
import android.view.View;

/**
 * The launcher's unlock card, over a running game. The game host (host/android, its own process) cannot see this
 * package's classes at compile time in every build, so it finds this class by name and calls these two methods;
 * where the class is absent (a game built on its own) it simply shows nothing of ours.
 *
 * The card sits where the Xbox 360 put its achievement notice, low and centred on the picture, but it is this
 * app's card: the spark, the slab splitting open, the medal slammed into its cog, the score burned in, one
 * struck-iron sound. It replaces the engine's own green notice (switched off in the packs).
 */
public final class HostUnlock {
    private HostUnlock() {}

    /** A card for the host to place over the game. Sets up the shared look (fonts, motion settings) in that process. */
    public static View card(Activity a) {
        Ui.init(a);
        return new UnlockCard(a);
    }

    /** Shows the unlock with this id from the game's catalogue; without a catalogue entry, a plain card. */
    public static void show(View card, String gameId, int achievementId) {
        if (!(card instanceof UnlockCard)) return;
        UnlockCard u = (UnlockCard) card;
        Games.Game g = Games.byId(gameId);
        Achievements.Set s = Achievements.load(u.getContext(), g);
        // A negative id is the test card from the session panel: any achievement of this game, picked at random.
        if (achievementId < 0 && s != null && !s.items.isEmpty()) { u.show(s.items.get(new java.util.Random().nextInt(s.items.size())), g); return; }
        if (s != null) for (Achievements.Item it : s.items) if (it.id == achievementId) { u.show(it, g); return; }
        u.show(T.t("Achievement unlocked"), "", g.title, 0, null);
    }
}
