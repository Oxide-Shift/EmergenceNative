// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import java.util.Locale;

/**
 * The disc versions (pressings) of each game the launcher knows: which ones this build installs, the title update
 * package each one takes, and the ones known not to work yet. A disc's version is the media ID in its executable's
 * header; a title update package names the media ID it is for in its own header. With these the file finder can say
 * which disc a file is, ask a player with two of them which to use, and pick the update that goes with it.
 *
 * Supported here means the same as in the game's install code (host Gow*InstallCore.PRESSINGS): the pressing's
 * executable plus its own update give the same game code as this build's (checked 2026-12-09). The two Japanese
 * releases of Gears of War and Gears of War 2 do not: the first is a later disc build with no update in it (version
 * 0.0.0.3 against 0.0.5.1 after Title Update 5), the second a separate release (title ID 4D5308C8).
 */
final class Pressings {
    private Pressings() {}

    static final class P {
        final String game, media, region, tuFile;
        final boolean supported;
        P(String game, String media, String region, String tuFile, boolean supported) {
            this.game = game; this.media = media; this.region = region; this.tuFile = tuFile; this.supported = supported;
        }
    }

    // region: shown to the player; null where the release's region is not certain (this build's own discs).
    static final P[] ALL = {
        new P("gow1", "76E9DF5B", null, "TU_16L61UL_0000004000000.0000000000181", true),
        new P("gow1", "0793179D", "Japan", null, false),
        new P("gow2", "63AF211E", null, "TU_16L621D_000000K000000.00000000001G5", true),
        new P("gow2", "33FCE762", "Europe", "TU_16L621D_000000O000000.00000000001G6", true),
        new P("gow2", "51D281BE", "Europe, Australia (Rev 1)", "TU_16L621D_000000S000000.00000000001G7", true),
        new P("gow2", "7738282D", "Japan", null, false),
        new P("gow3", "58122AD6", null, "TU_16L625B_000001C000000.00000000001GB", true),
        new P("gow3", "7554392D", "Germany", "TU_16L625B_000000O000000.00000000001G6", true),
        new P("gow3", "6EE9A50B", "Italy", "TU_16L625B_000000K000000.00000000001G5", true),
        new P("gow3", "5AC92688", "Japan", "TU_16L625B_0000018000000.00000000001GA", true),
        new P("gow3", "6EF14DF9", "Spain", "TU_16L625B_0000014000000.00000000001G9", true),
        new P("gow3", "02EEE060", "Americas", "TU_16L625B_000000S000000.00000000001G7", true),
        new P("gowj", "3528321A", null, "TU_16L62H6_000000C000000.0000000000103", true),
        new P("gowj", "250B2C78", "Europe", "TU_16L62H6_0000014000000.0000000000109", true),
        new P("gowj", "7DE8C9FE", "Europe (English, Russian)", "TU_16L62H6_000001C000000.000000000010B", true),
        new P("gowj", "540C7CD0", "Germany", "TU_16L62H6_000000S000000.0000000000107", true),
        new P("gowj", "4AF734C4", "Japan", "TU_16L62H6_000000K000000.0000000000105", true),
    };

    /** Executable sizes of known releases that are not supported, by game: found and named, never installed. */
    static final String[] UNSUPPORTED_IDS = {"gow1", "gow2"};
    static final long[] UNSUPPORTED_XEX = {4825088L, 18825216L};

    static P of(Games.Game g, String media) {
        if (g == null || media == null) return null;
        for (P p : ALL) if (p.game.equals(g.id) && p.media.equalsIgnoreCase(media)) return p;
        return null;
    }

    /** The pressing whose update package has this file name (the name each package is copied under). */
    static P byTuFile(Games.Game g, String file) {
        if (g == null || file == null) return null;
        for (P p : ALL) if (p.game.equals(g.id) && file.trim().equalsIgnoreCase(p.tuFile)) return p;
        return null;
    }

    /** False only for a release known not to work; an unknown media ID is left for the install to judge. */
    static boolean supported(Games.Game g, String media) {
        P p = of(g, media);
        return p == null || p.supported;
    }

    /** "Europe", "Japan", "Main release" (this build's own disc), or "media ID 63AF211E" for one not known here. */
    static String label(Games.Game g, String media) {
        P p = of(g, media);
        if (p != null && p.region != null) return regionName(p.region);
        if (p != null) return T.t("Main release");
        return media == null ? T.t("version not known yet") : T.t("media ID ") + media;
    }

    /** The update package file this disc needs, or null (unknown disc, or one without an update here). */
    static String tuFile(Games.Game g, String media) {
        P p = of(g, media);
        return p == null ? null : p.tuFile;
    }

    /** The sentence for a disc that is known not to work yet. */
    static String notSupported(Games.Game g, String media) {
        P p = of(g, media);
        String which = p != null && p.region != null ? T.t("the ") + regionName(p.region) + T.t(" release") : T.t("this version");
        return T.t("This is ") + which + T.t(" of ") + g.title + T.t(", which can't be installed yet: its game code differs from the version this build is made for. Use another copy of the game.");
    }

    /** The media ID in an executable's header (its first bytes): execution info, header key 0x00040006. Or null. */
    static String mediaOfXex(byte[] h) {
        try {
            if (h == null || h.length < 0x18 || h[0] != 'X' || h[1] != 'E' || h[2] != 'X' || h[3] != '2') return null;
            int n = be(h, 0x14);
            for (int i = 0; i < n && 0x20 + i * 8 <= h.length; i++) {
                int key = be(h, 0x18 + i * 8), at = be(h, 0x1C + i * 8);
                if (key == 0x00040006 && at > 0 && at + 4 <= h.length) return hex(h, at, 4);
            }
        } catch (RuntimeException ignored) {}
        return null;
    }

    /** The media ID a title update package is for (its header, at 0x354), or null when it is not a package. */
    static String mediaOfPackage(byte[] h) {
        if (h == null || h.length < 0x358 || !ZipPackage.isPackage(h)) return null;
        return hex(h, 0x354, 4);
    }

    /**
     * A release's region in the player's language ("Spain" stood in English on a Russian found-files card, Thor
     * 2026-12-24). Written out one by one so each name is a text the translation tables carry.
     */
    static String regionName(String region) {
        if (region == null) return null;
        switch (region) {
            case "Japan":
                return T.t("Japan");
            case "Europe":
                return T.t("Europe");
            case "Germany":
                return T.t("Germany");
            case "Americas":
                return T.t("Americas");
            case "Italy":
                return T.t("Italy");
            case "Spain":
                return T.t("Spain");
            case "USA":
                return T.t("USA");
            case "Australia":
                return T.t("Australia");
            case "France":
                return T.t("France");
            case "World":
                return T.t("World");
            case "Europe, Australia (Rev 1)":
                return T.t("Europe, Australia (Rev 1)");
            case "Europe (English, Russian)":
                return T.t("Europe (English, Russian)");
            default:
                return T.t(region);
        }
    }

    /** "Japan" in a disc image's or archive's name: how a zipped disc is told apart before it is unpacked. */
    static String regionInName(String name) {
        String w = name.toLowerCase(Locale.ROOT);
        String[][] words = {{"japan", "Japan"}, {"europe", "Europe"}, {"germany", "Germany"}, {"italy", "Italy"}, {"spain", "Spain"},
                {"usa", "USA"}, {"australia", "Australia"}, {"france", "France"}, {"world", "World"}};
        for (String[] k : words) if (w.matches(".*[(\\[,][^)\\]]*\\b" + k[0] + "\\b.*")) return k[1];
        return null;
    }

    private static int be(byte[] b, int at) {
        return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
    }

    private static String hex(byte[] b, int at, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) s.append(String.format(Locale.ROOT, "%02X", b[at + i]));
        return s.toString();
    }
}
