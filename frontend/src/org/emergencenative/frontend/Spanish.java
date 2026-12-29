// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;

/**
 * The two kinds of Spanish on the discs: Latin American (bundles named ESM) and Spain's (ESN). The launcher itself has
 * one Spanish; this only says which one a game is started in. The games ask the console, each in its own way (read in
 * the four games' code, 2026-12-27): Gears of War 2, 3 and Judgment take ESN when the console's country is Spain and
 * ESM otherwise; Gears of War takes ESM when the console was sold in North America and ESN otherwise. The host turns
 * the choice into those answers (host SpanishText).
 *
 * A player who never picked one gets the kind of the device's country, in every game: the same one the list marks.
 */
final class Spanish {
    static final String LATIN = "latin", SPAIN = "spain";
    /** Launch extra: "latin" or "spain"; left out when the game is not started in Spanish. */
    static final String EXTRA = "en.spanish";

    private Spanish() {}

    /** What the player picked, or null. */
    static String chosen(Context c) {
        Object v = Prefs.get(c).getAll().get(Prefs.SPANISH);   // not getString: a damaged backup may have put a number there
        return LATIN.equals(v) ? LATIN : SPAIN.equals(v) ? SPAIN : null;
    }

    private static boolean inSpain() { return "ES".equals(java.util.Locale.getDefault().getCountry()); }

    /** The one marked in the list: the player's, else the one of the device's country. */
    static String shown(Context c) {
        String v = chosen(c);
        return v != null ? v : inSpain() ? SPAIN : LATIN;
    }

    static String name(String which) { return SPAIN.equals(which) ? "Espa\u00f1ol (Espa\u00f1a)" : "Espa\u00f1ol (Latinoam\u00e9rica)"; }

    /** The one this game is started in, or null when its copy has neither. */
    static String forGame(Context c, Games.Game g) {
        return pick(chosen(c), inSpain(), g.id, Games.hasText(c, g, "ESM"), Games.hasText(c, g, "ESN"));
    }

    static String pick(String chosen, boolean inSpain, String game, boolean latin, boolean spain) {
        if (!latin && !spain) return null;
        if (!latin || !spain) return latin ? LATIN : SPAIN;   // only one on this disc: that one, whatever was picked
        if (chosen != null) return chosen;
        return inSpain ? SPAIN : LATIN;
    }
}