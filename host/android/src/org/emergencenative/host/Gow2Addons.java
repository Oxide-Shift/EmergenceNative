// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.nio.channels.FileChannel;

/**
 * Optional extra content for Gears of War 2: the player's own downloadable content packages, one
 * file each. What a package is, where it goes and how it is checked is in XboxAddons; this class is
 * the game's list. The launcher calls it by name: list, installed, install, remove, idOf, contentIds.
 */
public final class Gow2Addons {
    /** id, title, one sentence (no full stop), size as the player reads it, content id, tile. */
    private static final XboxAddons ALL = new XboxAddons(0x4D53082D, "Gears of War 2", new String[][] {
        {"allfronts", "All Fronts Collection", "All 19 add-on maps for Versus and Horde, and a campaign chapter that was cut from the game", "767 MB",
            "EE8B02924A1181B5BCC673745060901489BD34BB", "19"},
    });
    // Listed on 2026-12-22 before the engine side confirmed it: not to be released until it is
    // reported loading. The four single packs it replaces are not listed (no copies to check).

    private Gow2Addons() {}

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
