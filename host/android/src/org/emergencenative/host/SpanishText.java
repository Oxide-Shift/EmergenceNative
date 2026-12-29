// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** What a game must be told about the console so that it takes the Spanish the player picked (launcher: Spanish). */
final class SpanishText {
    /** The console's number for Spain (XamGetLocale's country table); the runtime's own default is 103, the United States. */
    static final String COUNTRY_SPAIN = "--kernel.user_country=31";
    /** Gears of War looks at where the console was sold, not at its country: 0x00FF is North America (SDK patch, EN_GAME_REGION). */
    static final String REGION = "EN_GAME_REGION", NORTH_AMERICA = "0x00FF";

    private SpanishText() {}

    /** An engine option, or null. Gears of War 2, 3 and Judgment: Spain's text when the country is Spain, Latin America's otherwise. */
    static String argument(String game, String which) {
        return "spain".equals(which) && !"gow1".equals(game) ? COUNTRY_SPAIN : null;
    }

    /** The value for EN_GAME_REGION, or null to leave the runtime's own answer (which gives Spain's text). */
    static String region(String game, String which) {
        return "latin".equals(which) && "gow1".equals(game) ? NORTH_AMERICA : null;
    }
}