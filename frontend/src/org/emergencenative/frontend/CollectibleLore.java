// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;

/**
 * What a found collectible says: the journal, letter or newspaper the game shows in its War Journal (owner,
 * 2026-12-10: "show the collectible's lore ... and of course not show it if the collectible isn't unlocked").
 *
 * None of that text is in the launcher or its packs: it is the game's own writing. It is read here, when asked for,
 * from the player's own game files on this device, in the language the game is played in, and only for an item the
 * player has found. A game whose files are not here, or a file that does not read as expected, simply has no text.
 *
 * Gears of War 2 keeps it in GearGame/CookedXenon/Coalesced_&lt;lang&gt;.bin: a bundle of ini files, every count a
 * big-endian int32. File count; per file its name, a section count; per section its name, a pair count; per pair a
 * key and a value. A string is an int32 n and then n bytes of Latin-1 (n &gt; 0) or -n UTF-16LE code units (n &lt; 0),
 * the closing NUL included. The text is in the localization file (...\Localization\INT\GearGame.int), in sections
 * named "&lt;Key&gt; GearCollectableDataProvider", as CollectableName and CollectableDetails.
 */
final class CollectibleLore {
    private CollectibleLore() {}

    static final class Entry {
        String title = "", body = "";
        /** The game's own identifier for it ("Hanover_Journal"): says what kind of thing it is. Not text. */
        String key = "";
    }

    /** Gears of War 2: the game's own key for each collectible, by our number (1..41). Identifiers, not text. */
    private static final String[] GOW2 = {
        "Tut_Newspaper", "Tut_AmbulanceLog", "Hosp_DrNote", "Hosp_MedicalFile", "Hosp_COGLetterhead", "Hosp_MartialLaw",
        "Hosp_COGTag", "Assault_GrindSpec", "Assault_AmmoForm", "Landown_Newspaper", "Landown_Tombstone", "Landown_PackSlip",
        "Landown_COGTag", "Interv_GrindJournal", "Interv_KantusScroll", "Interv_LocustNeck", "Rescue_HelpAd", "Rescue_COGTag",
        "Rescue_Journal", "Riftworm_MagCover", "Riftworm_COGTag", "Outpost_Memo", "Outpost_CompReadout", "Outpost_MedFile",
        "Outpost_Journal", "Outpost_CaptMarks", "Leviathan_Journal", "Maria_PrisCatalog", "Maria_Jornal", "Highway_JailSched",
        "Highway_FingerNeck", "Nexis_LocCalendar", "Nexis_DefPlans", "Palace_LocInvMap", "Palace_LocWormStat", "Palace_Tablets",
        "Jacinto_ReconRep", "Jacinto_COGTag", "Sinkhole_Newspaper", "Sinkhole_COGTag", "Sinkhole_Journal",
    };
    /**
     * Gears of War 3: the game's key for collectible C1..C42, and the place of COG tag T1..T15 ("&lt;Place&gt;_CogTag").
     * Same bundle layout, under CookedXbox360. Its tags carry a name only; the collectibles a name and a text.
     */
    private static final String[] GOW3 = {
        "Ravens_Doms20", "Ravens_DomsHealth", "Ravens_BairdsList", "Ravens_SilverbackManual", "Hanover_Journal",
        "Hanover_Diary", "Hanover_GroceryList", "Stadium_Clipping", "Stadium_Program", "Stadium_ThrashballRules",
        "Stadium_ChampionshipRing", "Bridge_Bayonet", "Bridge_TollboothTokens", "Bridge_SightseeingBook", "Wreckage_GardeningBook",
        "Wreckage_MedalBox", "Wreckage_CaptLog", "Badlands_LocustHammer", "Badlands_QueenSymbol", "Blimp_Manifest",
        "Fort_AnvilGatePlaque", "Fort_Painting", "Fort_SamsDadsMedals", "Fort_Journal", "Mercy_PanickedNote",
        "Mercy_Message", "Mercy_AirRaidSign", "Char_Journal", "Char_OldMagazine", "Char_FuelOrder",
        "Shipyard_Tabloid", "Shipyard_Bulletin", "Shipyard_MaintenanceManual", "Coast_Pamphlet", "Coast_AssaultPlans",
        "Coast_Schematics", "Azura_MoneyStack", "Azura_Diary", "Azura_Memorial", "Azura_Announcement",
        "Tower_Brochure", "Tower_FenixResearch",
    };
    private static final String[] GOW3_TAGS = {
        "Nightmare", "Ravens", "Hanover", "Stadium", "Bridge", "Wreckage", "Badlands", "Blimp",
        "Fort", "Mercy", "Char", "Shipyard", "Coast", "Azura", "Tower",
    };
    private static final String SECTION = " GearCollectableDataProvider";

    // One game's text, kept while its file is the same one (path, size and time).
    private static String cachedFor = "";
    private static HashMap<String, Entry> cached = new HashMap<>();

    /** The text of a found collectible, or null: not found, no text for this game, or its files are not readable. */
    static synchronized Entry of(Context c, Games.Game g, Collectibles.Item it) {
        if (it == null || !it.found) return null;
        // Gears of War's tags have no text in the game: a found one still hangs as a tag, with where it was found.
        if ("gow1".equals(g.id)) return it.tag ? where(it, T.t("COG Tag ") + it.num, "gow1_cogtag") : null;
        String key, cooked;
        if ("gow2".equals(g.id) && it.num >= 1 && it.num <= GOW2.length) { key = GOW2[it.num - 1]; cooked = "CookedXenon"; }
        else if ("gowj".equals(g.id) && (key = judgment(it.num)) != null) cooked = "CookedXbox360";
        else if ("gow3".equals(g.id) && it.key.startsWith("C") && it.num >= 1 && it.num <= GOW3.length) { key = GOW3[it.num - 1]; cooked = "CookedXbox360"; }
        else if ("gow3".equals(g.id) && it.key.startsWith("T") && it.num >= 1 && it.num <= GOW3_TAGS.length) { key = GOW3_TAGS[it.num - 1] + "_CogTag"; cooked = "CookedXbox360"; }
        else return null;
        File home = Games.home(c, g);
        if (home == null) return null;
        File f = bundle(new File(home, "game/GearGame/" + cooked), languages(c));
        if (f == null || f.length() > (8 << 20)) return null;
        String stamp = f.getPath() + ":" + f.length() + ":" + f.lastModified();
        if (!stamp.equals(cachedFor)) {
            HashMap<String, Entry> read = new HashMap<>();
            try { read = read(f); } catch (IOException | RuntimeException e) { Journal.note("collectibles", "the game's text did not read: " + e.getClass().getSimpleName()); }
            cached = read;
            cachedFor = stamp;
        }
        Entry e = cached.get(key.toLowerCase(Locale.ROOT));
        if (e == null) return null;
        e.key = key;
        if (!e.body.isEmpty()) return e;
        // A name on a tag and no more (Gears of War 3's tags): the tag, with where it was found under its name.
        return e.title.isEmpty() || !key.toLowerCase(Locale.ROOT).endsWith("cogtag") ? null : where(it, e.title, key);
    }

    /** A tag with no text of its own: its name, and in our own words where it was picked up. */
    private static Entry where(Collectibles.Item it, String title, String key) {
        Entry e = new Entry();
        e.title = title; e.key = key;
        e.body = (it.chapterName.isEmpty() ? "" : T.t("Recovered in ") + it.chapterName + (it.act > 0 ? " (" + T.t("Act ") + it.act + ")" : "") + ".")
                + (it.area.isEmpty() ? "" : (it.chapterName.isEmpty() ? "" : "\n") + it.area + ".");
        return e;
    }

    /**
     * Gears of War: Judgment: its 48 COG tags, each a fallen Gear (name, and how they fell), in the same bundle layout
     * under CookedXbox360. Our number N is the game's Nth tag: "&lt;Place&gt;_&lt;Letter&gt;_CogTag", the places in campaign order.
     */
    private static final String[] J_PLACES = {"Museum", "University", "Mansion", "Island", "Rooftops", "Courthouse", "Epilogue"};
    private static final int[] J_COUNTS = {8, 6, 7, 7, 7, 7, 6};

    private static String judgment(int num) {
        int n = num - 1;
        for (int i = 0; n >= 0 && i < J_PLACES.length; n -= J_COUNTS[i++])
            if (n < J_COUNTS[i]) return J_PLACES[i] + "_" + (char) ('A' + n) + "_CogTag";
        return null;
    }

    /** The game's language codes to try, best first, for the language it is played in (the launcher's choice, else the device's). */
    private static String[] languages(Context c) {
        String want = Prefs.get(c).getString(Prefs.GAME_LANGUAGE, null);
        Locale l = want == null || want.isEmpty() ? Locale.getDefault() : Locale.forLanguageTag(want);
        String country = l.getCountry();
        boolean mainland = country.equals("CN") || country.equals("SG");
        switch (l.getLanguage()) {
            case "fr": return new String[]{"fra", "int"};
            case "de": return new String[]{"deu", "int"};
            case "it": return new String[]{"ita", "int"};
            case "es": return Spanish.SPAIN.equals(Spanish.shown(c)) ? new String[]{"esn", "esm", "int"} : new String[]{"esm", "esn", "int"};
            case "pt": return new String[]{"ptb", "int"};
            case "pl": return new String[]{"pol", "int"};
            case "ru": return new String[]{"rus", "int"};
            case "cs": return new String[]{"cze", "int"};
            case "hu": return new String[]{"hun", "int"};
            case "ko": return new String[]{"kor", "int"};
            case "ja": return new String[]{"jpn", "int"};
            case "da": return new String[]{"dan", "int"};
            case "nl": return new String[]{"dut", "int"};
            case "fi": return new String[]{"fin", "int"};
            case "nb": case "no": case "nn": return new String[]{"nor", "int"};
            case "sv": return new String[]{"swe", "int"};
            case "zh": return mainland ? new String[]{"chn", "cht", "int"} : new String[]{"cht", "chn", "int"};
            default: return new String[]{"int"};
        }
    }

    /** The first of those languages the game has a bundle for (its file names differ in case from game to game). */
    private static File bundle(File dir, String[] codes) {
        File[] all = dir.listFiles();
        if (all == null) return null;
        for (String code : codes) {
            String want = "coalesced_" + code + ".bin";
            for (File f : all) if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).equals(want)) return f;
        }
        return null;
    }

    private static HashMap<String, Entry> read(File f) throws IOException {
        HashMap<String, Entry> out = new HashMap<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 16))) {
            int files = count(in.readInt(), 4096);
            for (int i = 0; i < files; i++) {
                String name = string(in).toLowerCase(Locale.ROOT);
                // ...\localization\<lang>\geargame.<lang>
                int slash = name.lastIndexOf('\\');
                boolean ours = name.contains("\\localization\\") && name.substring(slash + 1).startsWith("geargame.");
                int sections = count(in.readInt(), 100000);
                for (int s = 0; s < sections; s++) {
                    String section = ours ? string(in) : skip(in);
                    Entry e = null;
                    if (ours && section.endsWith(SECTION)) {
                        e = new Entry();
                        out.put(section.substring(0, section.length() - SECTION.length()).trim().toLowerCase(Locale.ROOT), e);
                    }
                    int pairs = count(in.readInt(), 100000);
                    for (int p = 0; p < pairs; p++) {
                        if (e == null) { skip(in); skip(in); continue; }
                        String key = string(in), value = string(in);
                        if (key.equals("CollectableName")) e.title = value.replace('\n', ' ').replaceAll("\\s+", " ").trim();
                        else if (key.equals("CollectableDetails")) e.body = value.replace("\r", "").trim();
                    }
                }
                if (ours) break;   // the rest of the bundle holds nothing of ours
            }
        }
        return out;
    }

    private static int count(int n, int most) throws IOException {
        if (n < 0 || n > most) throw new IOException("count " + n);
        return n;
    }

    private static String string(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n == 0) return "";
        boolean wide = n < 0;
        int bytes = wide ? -n * 2 : n;
        if (bytes < 0 || bytes > (1 << 20)) throw new IOException("string " + n);
        byte[] b = new byte[bytes];
        in.readFully(b);
        String s = new String(b, wide ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1);
        int end = s.indexOf('\0');
        return end >= 0 ? s.substring(0, end) : s;
    }

    private static String skip(DataInputStream in) throws IOException {
        int n = in.readInt();
        long bytes = n < 0 ? -2L * n : n;
        if (bytes > (1 << 20)) throw new IOException("string " + n);
        while (bytes > 0) {
            long did = in.skip(bytes);
            if (did <= 0) { in.readByte(); did = 1; }
            bytes -= did;
        }
        return "";
    }
}
