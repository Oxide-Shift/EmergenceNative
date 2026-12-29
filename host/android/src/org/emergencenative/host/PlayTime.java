// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * How long each game has been on the screen, in seconds, in a small file per game in the app's private folder. The
 * game's process writes, the launcher reads (the feedback form comes after five hours of play). Stays on the device
 * unless the player sends the form. Time in the background or asleep does not count.
 */
public final class PlayTime {
    private PlayTime() {}

    private static File file(File filesDir, String game) { return new File(new File(filesDir, "played"), game); }

    public static long seconds(File filesDir, String game) {
        try { return Math.max(0, Long.parseLong(new String(Files.readAllBytes(file(filesDir, game).toPath()), StandardCharsets.US_ASCII).trim())); }
        catch (IOException | RuntimeException e) { return 0; }
    }

    public static void add(File filesDir, String game, long seconds) {
        if (game == null || seconds <= 0) return;
        File f = file(filesDir, game), part = new File(f.getPath() + ".part");
        try {
            //noinspection ResultOfMethodCallIgnored
            f.getParentFile().mkdirs();
            Files.write(part.toPath(), Long.toString(seconds(filesDir, game) + seconds).getBytes(StandardCharsets.US_ASCII));
            //noinspection ResultOfMethodCallIgnored
            part.renameTo(f);
        } catch (IOException | RuntimeException ignored) {}
    }
}