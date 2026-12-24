// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.nio.channels.FileChannel;

/**
 * Optional extra content for Gears of War 3: the player's own downloadable content packages, one
 * file each. What a package is, where it goes and how it is checked is in XboxAddons; this class is
 * the game's list. The launcher calls it by name: list, installed, install, remove, idOf, contentIds.
 */
public final class Gow3Addons {
    /** id, title, one sentence (no full stop), size as the player reads it, content id, tile. */
    private static final XboxAddons ALL = new XboxAddons(0x4D5308AB, "Gears of War 3", new String[][] {
        {"raam", "RAAM's Shadow", "A story campaign set before the first game, with its own arcade mode", "2.0 GB",
            "9BA6A0FD894515150B74027D026393740FAFD665", "story"},
        {"booster", "Versus Booster Map Pack", "Two more maps for Versus, Horde and Beast", "238 MB",
            "85F354E7EA1059D615958A024B01349EED30B6C3", "2"},
        {"fenix", "Fenix Rising Map Pack", "Five more maps for Versus, Horde and Beast", "258 MB",
            "34585BDDDF18CF96034199DC9145A0F3E5A099A5", "5"},
        {"nature", "Forces of Nature Map Pack", "Five more maps for Versus, Horde and Beast", "378 MB",
            "60DB9E7E25775023069D0847A251F91C6AE031DB", "5"},
        {"hordecommand", "Horde Command Pack", "Three more maps, and new fortifications for Horde", "2 MB",
            "A88137AA80AC7CC1560E7F1E820C090C21509A83", "key"},
    });
    // Not offered (owner, 2026-11-29): the "Unlock All Characters & Weapon Skins" pack, content
    // id 28F89A371E40794E0E72CC0B3AE80185ADABBB61. The port's settings already make them available.
    // The map packs were listed on 2026-12-22 before the engine side confirmed them: not to be
    // released until each one is reported loading. The Booster package holds two map files only
    // (Clocktower, Swamp). The Horde Command package holds settings and no maps: it switches on
    // three maps that are on the disc already (PC run with and without it, 2026-12-22: the Versus
    // and Horde lists go from 22 to 25 maps).

    private Gow3Addons() {}

    public static String[][] list() { return ALL.list(); }
    public static String idOf(String contentId) { return ALL.idOf(contentId); }
    public static String[] contentIds() { return ALL.contentIds(); }
    public static boolean installed(File files, File gameRoot, String id) { return ALL.installed(files, gameRoot, id); }

    /** source: one file the player picked (a content: address from the system's picker, or file:). */
    public static void install(Context app, Uri source, File files, File gameRoot, String id, InstallSink sink) throws Exception {
        ALL.install(app, source, files, gameRoot, id, sink);
    }

    /** The work itself, on an open file (plain Java: also run on a PC). */
    public static void install(FileChannel source, File files, File gameRoot, String id, InstallSink sink) throws Exception {
        ALL.install(source, files, gameRoot, id, sink);
    }

    /** Removes an add-on; returns the bytes freed. The game starts without it afterwards. */
    public static long remove(File files, File gameRoot, String id) { return ALL.remove(files, gameRoot, id); }
}
