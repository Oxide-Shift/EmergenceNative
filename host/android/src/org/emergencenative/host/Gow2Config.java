// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Gears of War 2's render scale, for test runs only (--en.render_scale=N; the launcher setting was removed after 0.7.5). At less than 100% the
 * game draws a smaller picture and scales it up itself (UpscaleScreenPercentage is already True in its own
 * settings). At 70% (896x504) the picture with the game's fixed 2x anti-aliasing fits the console's 10 MB of
 * EDRAM in one tile, so the main pass is drawn once instead of twice: about half its draws in the heaviest spots
 * (Gears 2 session, atrium balcony), for a softer picture. The anti-aliasing and its sample positions are not
 * touched. Never chosen automatically.
 *
 * The value is ScreenPercentage in [SystemSettings] of xe-gearengine.ini, inside every
 * GearGame/CookedXenon/Coalesced_&lt;LANG&gt;.bin (the same bundle format as Judgment's, see GowjConfig). An edited
 * bundle needs its line in GearGame/Xbox360TOC*.txt ("size 0 n path md5") and a line in en_hashes.txt in the
 * title's folder ("name originalsha1 newsha1"), from which the engine corrects the executable's own SHA-1 table at
 * start. The files are edited on this device from the player's own copy, in place, only when the chosen value
 * differs from the one applied last (recorded in en_render_scale.txt); 100 puts the game's own value back.
 */
final class Gow2Config {
    static final String KEY = "ScreenPercentage";
    private static final String INI = "xe-gearengine.ini";

    private Gow2Config() {}

    /** Applies percent (50 to 100) if it is not what is applied already. Returns a line for the log. */
    static String ensure(File files, File gameRoot, int percent) {
        percent = Math.max(50, Math.min(100, percent));
        File state = new File(files, "en_render_scale.txt");
        int applied = 100;
        try {
            if (state.isFile()) applied = Integer.parseInt(new String(Files.readAllBytes(state.toPath()), StandardCharsets.US_ASCII).trim());
        } catch (IOException | NumberFormatException e) { applied = -1; }   // unknown: work it out from the files
        if (applied == percent) return "render scale " + percent + "% (as before)";
        try {
            String done = apply(files, gameRoot, percent, applied == 100);
            Files.write(state.toPath(), String.valueOf(percent).getBytes(StandardCharsets.US_ASCII));
            return "render scale " + percent + "%: " + done;
        } catch (IOException | RuntimeException e) {
            return "render scale not changed: " + e;
        }
    }

    private static String apply(File files, File gameRoot, int percent, boolean filesAreOriginal) throws IOException {
        // The launcher hands over the title's folder, with the game's files in "game" (as Gow1Profile); until 0.7.5
        // this looked one folder too high and the option never did anything.
        File gear = new File(gameRoot, "game/GearGame");
        if (!gear.isDirectory()) gear = new File(gameRoot, "GearGame");
        File cooked = new File(gear, "CookedXenon");
        File[] bundles = cooked.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).startsWith("coalesced_")
                && n.toLowerCase(Locale.ROOT).endsWith(".bin"));
        File[] tocs = gear.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).startsWith("xbox360toc")
                && n.toLowerCase(Locale.ROOT).endsWith(".txt"));
        if (bundles == null || bundles.length == 0 || tocs == null || tocs.length == 0)
            throw new IOException("the game's settings files were not found");
        Arrays.sort(bundles);
        Arrays.sort(tocs);
        // The executable's original hash of each bundle: from the list written before, else (untouched files) now.
        File hashFile = new File(files, "en_hashes.txt");
        Map<String, String[]> lines = new LinkedHashMap<>();
        if (hashFile.isFile())
            for (String l : new String(Files.readAllBytes(hashFile.toPath()), StandardCharsets.US_ASCII).split("\n")) {
                String[] p = l.trim().split(" ");
                if (p.length == 3) lines.put(p[0], p);
            }
        String value = percent + ".000000";
        byte[][] edited = new byte[bundles.length][];
        String[] tocText = new String[tocs.length];
        for (int t = 0; t < tocs.length; t++) tocText[t] = new String(Files.readAllBytes(tocs[t].toPath()), StandardCharsets.ISO_8859_1);
        for (int b = 0; b < bundles.length; b++) {
            byte[] current = Files.readAllBytes(bundles[b].toPath());
            GowjConfig.Bundle bundle;
            try { bundle = new GowjConfig.Bundle(current); } catch (RuntimeException e) { throw new IOException(bundles[b].getName() + " cannot be read"); }
            if (!Arrays.equals(bundle.write(), current)) throw new IOException(bundles[b].getName() + " does not read back exactly");
            if (!bundle.set(new String[][]{{KEY, value}}, INI)) throw new IOException(bundles[b].getName() + " has no " + KEY);
            edited[b] = bundle.write();
            String name = bundles[b].getName().toLowerCase(Locale.ROOT);
            String[] known = lines.get(name);
            String original = known != null ? known[1] : filesAreOriginal ? GowjConfig.hex(GowjConfig.digest("SHA-1", current)) : null;
            // Edited before without a record: leave it all alone.
            if (original == null) throw new IOException(name + " was changed before, without a record");
            String now = GowjConfig.hex(GowjConfig.digest("SHA-1", edited[b]));
            if (now.equals(original)) lines.remove(name); else lines.put(name, new String[]{name, original, now});
            String md5 = GowjConfig.hex(GowjConfig.digest("MD5", edited[b]));
            for (int t = 0; t < tocText.length; t++) {
                String[] ls = tocText[t].split("\n", -1);
                for (int l = 0; l < ls.length; l++) {
                    boolean cr = ls[l].endsWith("\r");
                    String[] p = (cr ? ls[l].substring(0, ls[l].length() - 1) : ls[l]).split(" ", -1);
                    if (p.length == 5 && p[3].toLowerCase(Locale.ROOT).endsWith("\\" + name))
                        ls[l] = edited[b].length + " " + p[1] + " " + p[2] + " " + p[3] + " " + md5 + (cr ? "\r" : "");
                }
                tocText[t] = String.join("\n", ls);
            }
        }
        // Everything worked out in memory: now written, each file through a temporary one.
        for (int b = 0; b < bundles.length; b++) replace(bundles[b], edited[b]);
        for (int t = 0; t < tocs.length; t++) replace(tocs[t], tocText[t].getBytes(StandardCharsets.ISO_8859_1));
        StringBuilder h = new StringBuilder();
        for (String[] p : lines.values()) h.append(p[0]).append(' ').append(p[1]).append(' ').append(p[2]).append('\n');
        if (h.length() == 0) hashFile.delete(); else replace(hashFile, h.toString().getBytes(StandardCharsets.US_ASCII));
        return bundles.length + " bundles, " + lines.size() + " hash lines";
    }

    private static void replace(File target, byte[] bytes) throws IOException {
        File temp = new File(target.getPath() + ".en-new");
        Files.write(temp.toPath(), bytes);
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
