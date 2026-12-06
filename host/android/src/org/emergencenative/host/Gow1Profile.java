// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Gears of War's in-game options start brighter than the game's own default: Brightness 7 of 10
 * instead of 5 (owner, 2026-11-30: "do like 70% brightness default"; the game reads very dark on
 * phone screens). Everything else stays at the game's defaults.
 *
 * The game keeps its options in the profile's title-specific settings, which the runtime stores as
 * files named after the setting ids in user/4D5307D5/profile/User/ (the folder name is fixed,
 * whatever player name is shown): 63E83FFF holds the first 1000 bytes, 63E83FFE the rest, and
 * 63E83FFD is empty. Layout, as the game writes it: a big-endian int32 count, then per entry the
 * byte 2, the big-endian int32 id, the byte 1 and the big-endian int32 value.
 *
 * The table below is what the game itself writes for a fresh profile when the player only moves
 * Brightness to 7 and accepts (read back on the PC reference build with title update 5,
 * 2026-11-30). It belongs to that executable, so it is written only when the installed title
 * update is that one (Gow1InstallCore.XEXP_SHA256), and only when the profile has none of the
 * three files yet, so a player's own choices are never replaced. All three files are written
 * first and put in place last, 63E83FFF last of all, so a start that sees any of them sees all.
 * Volumes stay as the game has them: music 6, effects 8, dialogue 8 (ids 31 to 33).
 */
final class Gow1Profile {
    static final int BRIGHTNESS_ID = 130;
    static final int BRIGHTNESS = 7;

    /** Id and value pairs in the game's own order (131 entries). */
    private static final int[][] DEFAULTS = {
        {1, 3}, {2, 0}, {13, 0}, {26, 0}, {27, 0}, {28, 0}, {29, 0}, {30, 0}, {31, 6}, {32, 8},
        {33, 8}, {34, 0}, {35, 0}, {36, 0}, {37, 0}, {38, 1}, {80, 0}, {81, 0}, {82, 0}, {83, 0},
        {84, 0}, {85, 0}, {86, 0}, {87, 0}, {88, 0}, {89, 0}, {90, 0}, {91, 0}, {BRIGHTNESS_ID, BRIGHTNESS},
        {131, 0}, {131, 0}, {140, 0}, {141, 8}, {142, 2}, {143, 2}, {144, 0}, {145, 5}, {146, 3},
        {147, 4}, {148, 0}, {149, 0}, {200, 50462981}, {201, 134678020}, {202, 2569}, {203, 0},
        {204, 0}, {205, 0}, {206, 0}, {207, 0}, {208, 0}, {209, 0}, {210, 0}, {211, 0}, {212, 0},
        {213, 0}, {214, 0}, {215, 0}, {300, 0}, {301, 0}, {302, 0}, {303, 0}, {304, 0}, {305, 0},
        {306, 0}, {338, 0}, {339, 0}, {340, 0}, {341, 0}, {342, 0}, {343, 0}, {344, 0}, {345, 0},
        {346, 0}, {347, 0}, {348, -1}, {349, 0}, {350, 0}, {351, 0}, {352, 0}, {353, 0}, {354, 0},
        {355, 0}, {356, 0}, {357, -1}, {358, 0}, {359, 0}, {360, 0}, {361, 0}, {362, 0}, {363, 0},
        {364, 0}, {365, 0}, {366, 0}, {367, 0}, {368, 0}, {369, 0}, {307, -1}, {308, -1}, {380, 0},
        {381, 0}, {382, 0}, {383, 0}, {384, 0}, {385, 0}, {386, 0}, {387, 0}, {388, 0}, {389, 0},
        {390, 0}, {391, 0}, {392, 0}, {393, 0}, {394, 0}, {395, 0}, {396, 0}, {397, 33792}, {398, 0},
        {309, 0}, {370, 0}, {399, 0}, {420, 0}, {421, 0}, {422, 0}, {423, 0}, {424, 0}, {425, 0},
        {426, 0}, {427, 0}, {428, 0}, {429, 0}, {25, 54},
    };

    private static final int FIRST_FILE_BYTES = 1000;

    private Gow1Profile() {}

    /**
     * Writes the starting options into userRoot/4D5307D5/profile/User when none are there and the
     * game in gameRoot carries the title update the table was read from. Returns a short outcome
     * for the log. Leaves nothing half written: on a failure every file it wrote is removed.
     */
    static String seedOptions(File userRoot, File gameRoot) throws IOException {
        File folder = new File(userRoot, "4D5307D5/profile/User");
        String[] names = {"63E83FFE", "63E83FFD", "63E83FFF"};  // the order they are put in place
        for (String name : names) {
            if (new File(folder, name).exists()) return "kept: existing options";
        }
        // The install puts the disc files and the update's patch in game/ under the game's folder.
        File xexp = new File(gameRoot, "game/default.xexp");
        if (!xexp.isFile()) xexp = new File(gameRoot, "default.xexp");
        if (!xexp.isFile()) return "skipped: no title update installed";
        if (!Gow1InstallCore.XEXP_SHA256.equals(sha256(xexp))) return "skipped: a different title update";

        ByteBuffer blob = ByteBuffer.allocate(4 + 10 * DEFAULTS.length);  // big-endian by default
        blob.putInt(DEFAULTS.length);
        for (int[] entry : DEFAULTS) {
            blob.put((byte) 2).putInt(entry[0]).put((byte) 1).putInt(entry[1]);
        }
        byte[] bytes = blob.array();
        int[][] spans = {{FIRST_FILE_BYTES, bytes.length - FIRST_FILE_BYTES}, {0, 0}, {0, FIRST_FILE_BYTES}};

        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("cannot create " + folder);
        File[] temps = new File[names.length], targets = new File[names.length];
        boolean done = false;
        try {
            for (int i = 0; i < names.length; i++) {
                temps[i] = new File(folder, names[i] + ".seeding");
                targets[i] = new File(folder, names[i]);
                try (OutputStream out = new FileOutputStream(temps[i])) {
                    out.write(bytes, spans[i][0], spans[i][1]);
                }
            }
            for (int i = 0; i < names.length; i++) {
                if (!temps[i].renameTo(targets[i])) throw new IOException("cannot put " + targets[i] + " in place");
            }
            done = true;
        } finally {
            if (!done) {
                for (int i = 0; i < names.length; i++) {
                    if (temps[i] != null) temps[i].delete();
                    if (targets[i] != null) targets[i].delete();
                }
            }
        }
        return "starting options written (brightness " + BRIGHTNESS + ")";
    }

    private static String sha256(File file) throws IOException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()));
            StringBuilder s = new StringBuilder();
            for (byte b : digest) s.append(String.format("%02X", b & 0xFF));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("no SHA-256: " + e.getMessage());
        }
    }
}
