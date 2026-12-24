// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

/**
 * What went wrong during an install, in the player's language. A game's install code (host side) reports a
 * problem as an English sentence plus a short code and its values; the sentence for each known code is kept
 * here so it can be translated like the rest of the launcher, and an unknown code falls back to the English
 * sentence it came with. The values (file names, sizes, fingerprints) are shown exactly as given.
 */
final class Problems {
    private Problems() {}

    /** The sentence for a problem thrown by host install code (an InstallProblem), read without depending on its class. */
    static String of(Throwable problem, Games.Game game) {
        String english = String.valueOf(problem.getMessage()), code = "";
        String[] values = new String[0];
        try {
            Object c = problem.getClass().getMethod("code").invoke(problem);
            Object v = problem.getClass().getMethod("values").invoke(problem);
            if (c instanceof String) code = (String) c;
            if (v instanceof String[]) values = (String[]) v;
        } catch (ReflectiveOperationException | RuntimeException ignored) {}   // an older host: the English sentence
        String t = template(code);
        if (t == null) return english;
        // The sentences are written (and translated) with Gears of War 3's names in them; another game's install
        // reports the same problems under the same codes, so its own name, update and update size are put in.
        Install.TitleUpdate tu = game == null ? null : Install.titleUpdate(game);
        if (game != null && !game.id.equals("gow3")) {
            t = t.replace("Gears of War 3", game.title);
            if (tu != null) t = t.replace("Title Update 6", tu.name).replace("3,399,680", String.format(java.util.Locale.US, "%,d", tu.bytes));
        }
        for (int i = 0; i < values.length; i++) t = t.replace("{" + i + "}", values[i] == null ? "" : values[i]);
        if (code.equals("tu_missing") && values.length > 1 && values[1] != null && !values[1].isEmpty())
            t += " " + T.t("Found here instead: {0}.").replace("{0}", values[1]);
        return t;
    }

    private static String template(String code) {
        switch (code) {
            case "need_folder": return T.t("Choose a folder, not a single file: the folder that contains default.xex.");
            case "disc_image": return T.t("This folder holds a disc image. Choose Disc image in Set up and pick the .iso file itself.");
            case "not_disc_image": return T.t("This file is not an Xbox 360 disc image. Choose your game's .iso file, or the folder with the extracted disc.");
            case "no_game_files": return T.t("No Gears of War 3 files were found here. Choose the folder that contains default.xex and the GearGame folder.");
            case "no_geargame": return T.t("default.xex is here but the GearGame folder beside it is missing. Choose the folder of the complete extracted disc.");
            case "other_pressing": return T.t("This copy of Gears of War 3 is a different pressing or version than this build was made for, and cannot be installed yet. If you report it, include: media ID {0}, {1} bytes, fingerprint {2}.");
            case "tu_missing": return T.t("Title Update 6 was not found. Put the file {0} (3,399,680 bytes) in the folder you choose.");
            case "installed_mismatch": return T.t("The installed game files are not the ones this build expects. Set the game up again from your game folder, with the title update in it.");
            case "tu_other_pressing": return T.t("This title update file is for a different pressing of the disc (media ID {0}). Your disc is media ID {1} and needs the file {2}.");
            case "tu_wrong": return T.t("The title update file is not Title Update 6 for this game, or it is damaged. Provide a complete, unchanged copy of {0}.");
            case "tu_unpack": return T.t("The title update could not be unpacked correctly. Provide a complete, unchanged copy of {0}.");
            case "no_space": return T.t("Not enough free space: the game needs {0} GB and {1} GB is free.");
            case "copy_read": return T.t("A file changed or could not be read completely while copying: {0}");
            case "verify_failed": return T.t("A copied file did not read back correctly ({0}). The device's storage may be failing or full. Your original files are unchanged.");
            case "addon_unknown": return T.t("Unknown extra content.");
            case "game_missing": return T.t("Install Gears of War 3 first; extra content is added to the installed game.");
            case "file_unreadable": return T.t("That file can no longer be read. Pick it again.");
            case "file_unopenable": return T.t("That file could not be opened. Pick it again.");
            case "not_package": return T.t("This is not an Xbox 360 content package. Pick the {0} file itself, not a .zip or a folder.");
            case "other_game": return T.t("This package belongs to another game, not Gears of War 3.");
            case "other_addon": return T.t("This file is \"{0}\". Install it from its own entry.");
            case "not_this_addon": return T.t("This is Gears of War 3 content (\"{0}\"), but not {1}.");
            case "package_damaged": return T.t("The package is damaged ({0}). Copy it again and retry.");
            case "storage_unwritable": return T.t("The game's storage cannot be written.");
            case "addon_no_space": return T.t("Not enough free space: {0} needs {1} MB, {2} MB are free.");
            case "addon_stopped": return T.t("The install stopped: {0}. Check free space and that the file is complete, then try again.");
            case "addon_not_placed": return T.t("The unpacked content could not be put in place.");
            default: return null;
        }
    }

    /** One-sentence descriptions of extra content, by the sentence the game's code gives: translated when known. */
    static String about(String english) {
        if (english.equals("A story campaign set before the first game, with its own arcade mode"))
            return T.t("A story campaign set before the first game, with its own arcade mode");
        switch (english) {
            case "Two more maps for Versus": return T.t("Two more maps for Versus");
            case "Four more maps for Versus": return T.t("Four more maps for Versus");
            case "All 19 add-on maps for Versus and Horde, and a campaign chapter that was cut from the game":
                return T.t("All 19 add-on maps for Versus and Horde, and a campaign chapter that was cut from the game");
            case "Two more maps for Versus, Horde and Beast": return T.t("Two more maps for Versus, Horde and Beast");
            case "Five more maps for Versus, Horde and Beast": return T.t("Five more maps for Versus, Horde and Beast");
            case "Three more maps, and new fortifications for Horde": return T.t("Three more maps, and new fortifications for Horde");
            default: return english;
        }
    }
}
