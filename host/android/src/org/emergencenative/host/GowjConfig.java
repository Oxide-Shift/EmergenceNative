// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The engine settings this port runs Gears of War: Judgment with, applied to an installed copy
 * of the game at Set up. The same edit as tools/gowj_config.py preset
 * "shadows-half+no-motionblur+no-ao" (built there as "combo"): in [SystemSettings] of
 * Xbox360-GearEngine.ini, shadows at half resolution, ambient occlusion off. Motion blur was off here
 * too until 2026-12-03; it is now switched at run time instead (off in play, on in cutscenes).
 * Approved by the owner on 2026-11-30 (measured on the Thor: 23.7 fps against 20.6 at the
 * first chapter's checkpoint, before the render-pass patches; no change in the picture's look).
 *
 * Not here yet: the multiplayer unlock Gears 3 applies (Gow3Config.UNLOCKED). Judgment's game
 * .ini has COGCharacterSummary sections but no LocustCharacterSummary ones, so its unlock needs
 * its own list first.
 *
 * The game reads all its .ini files from GearGame/CookedXbox360/Coalesced_&lt;LANG&gt;.bin. Format
 * (after COGBox's notes, MIT; this code is our own): big-endian int32 file count; per file a
 * string and an int32 section count; per section a string and an int32 key count; per key two
 * strings. A string is an int32 length and the characters with their terminating zero; a
 * negative length means UTF-16LE of that many characters.
 *
 * Two things follow an edited bundle: its line in GearGame/Xbox360TOC*.txt (size and MD5), and
 * the executable's own SHA-1 table, which the engine library corrects in memory from the lines
 * this class returns ("name oldsha1 newsha1", written to en_hashes.txt in the game's folder).
 */
public final class GowjConfig {
    /** Key and value pairs set in [SystemSettings]. */
    static final String[][] SETTINGS = {
        {"MaxShadowResolution", "560"},
        {"MaxWholeSceneDominantShadowResolution", "672"},
        // MotionBlur is no longer set here: the engine library switches it at run time, off in play and on in
        // cutscenes (Judgment's runtime switch, 2026-12-03). Setting it False here would also take it from cutscenes.
        {"AmbientOcclusion", "False"},
        // DepthOfField stays as the game has it: the colour grading shares that pass, and without it
        // the whole picture changes colour (owner's choice, 2026-11-29: true colours).
    };

    /**
     * Sections of Xbox360-GearGame.ini (by the end of their name) in which "AwardName" is emptied:
     * every multiplayer character and weapon skin is available from the start (owner,
     * 2026-11-29; tools/gow3_config.py preset "unlock-mp"). A character or skin names the award
     * that unlocks it there, and the ones that are always available have it empty.
     */
    static final String[] UNLOCKED = {};  // see the class comment

    private GowjConfig() {}

    /**
     * Edits every bundle under gameFolder (the folder with default.xex) in place and returns
     * the hash lines. Returns the files it rewrote in changed. A bundle that does not read
     * back byte for byte before the edit is left alone, with everything else, and null is
     * returned: the game then runs with its own settings.
     */
    public static String apply(File gameFolder, List<File> changed) throws IOException {
        File gear = new File(gameFolder, "GearGame"), cooked = new File(gear, "CookedXbox360");
        File[] bundles = cooked.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).startsWith("coalesced_")
                && n.toLowerCase(Locale.ROOT).endsWith(".bin"));
        File[] tocs = gear.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).startsWith("xbox360toc")
                && n.toLowerCase(Locale.ROOT).endsWith(".txt"));
        if (bundles == null || bundles.length == 0 || tocs == null) return null;
        Arrays.sort(bundles);
        Arrays.sort(tocs);
        // Everything is worked out in memory first; nothing is written unless all of it works.
        byte[][] edited = new byte[bundles.length][];
        StringBuilder hashes = new StringBuilder();
        String[] tocText = new String[tocs.length];
        for (int i = 0; i < tocs.length; i++)
            tocText[i] = new String(Files.readAllBytes(tocs[i].toPath()), StandardCharsets.ISO_8859_1);
        for (int b = 0; b < bundles.length; b++) {
            byte[] original = Files.readAllBytes(bundles[b].toPath());
            Bundle bundle;
            try {
                bundle = new Bundle(original);
            } catch (RuntimeException e) {
                return null;
            }
            if (!Arrays.equals(bundle.write(), original)) return null;
            if (!bundle.set(SETTINGS)) return null;
            edited[b] = bundle.write();
            String name = bundles[b].getName().toLowerCase(Locale.ROOT);
            hashes.append(name).append(' ').append(hex(digest("SHA-1", original))).append(' ')
                    .append(hex(digest("SHA-1", edited[b]))).append('\n');
            String md5 = hex(digest("MD5", edited[b]));
            for (int t = 0; t < tocText.length; t++) {
                String[] lines = tocText[t].split("\n", -1);
                for (int l = 0; l < lines.length; l++) {
                    boolean cr = lines[l].endsWith("\r");
                    String[] parts = (cr ? lines[l].substring(0, lines[l].length() - 1) : lines[l]).split(" ", -1);
                    if (parts.length == 4 && parts[2].toLowerCase(Locale.ROOT).endsWith("\\" + name))
                        lines[l] = edited[b].length + " " + parts[1] + " " + parts[2] + " " + md5 + (cr ? "\r" : "");
                }
                tocText[t] = String.join("\n", lines);
            }
        }
        for (int b = 0; b < bundles.length; b++) {
            Files.write(bundles[b].toPath(), edited[b]);
            changed.add(bundles[b]);
        }
        for (int t = 0; t < tocs.length; t++) {
            Files.write(tocs[t].toPath(), tocText[t].getBytes(StandardCharsets.ISO_8859_1));
            changed.add(tocs[t]);
        }
        return hashes.toString();
    }

    /** One string of a bundle: its length field as stored, and its characters with the zero. */
    static final class Str {
        int n;
        String text;
        /**
         * The characters exactly as stored, written back unchanged unless set() was called. Decoding and encoding
         * again is not always exact: one of Gears 2's bundles (Russian) holds a wide string that comes back 2 bytes
         * shorter, which made the whole read-back check fail.
         */
        byte[] raw;

        String value() {
            int end = text.length();
            while (end > 0 && text.charAt(end - 1) == 0) end--;
            return text.substring(0, end);
        }

        void set(String value) {
            // Keeps the encoding (wide or 8-bit) of the string it replaces; an empty value is
            // stored as length 0 with no characters, as the bundle itself does.
            raw = null;   // changed: written from text from now on
            if (value.isEmpty()) {
                n = 0;
                text = "";
                return;
            }
            n = n < 0 ? -(value.length() + 1) : value.length() + 1;
            text = value + "\0";
        }
    }

    private static final class Section {
        Str name;
        List<Str[]> keys = new ArrayList<>();
    }

    private static final class IniFile {
        Str name;
        List<Section> sections = new ArrayList<>();
    }

    /** A Coalesced bundle in memory; also used by Gow2Config (same format, other names). */
    static final class Bundle {
        private final byte[] data;
        private int pos;
        private final List<IniFile> files = new ArrayList<>();

        Bundle(byte[] data) {
            this.data = data;
            int count = i32();
            if (count < 0 || count > 10000) throw new IllegalArgumentException();
            for (int f = 0; f < count; f++) {
                IniFile file = new IniFile();
                file.name = str();
                int sections = i32();
                for (int s = 0; s < sections; s++) {
                    Section section = new Section();
                    section.name = str();
                    int keys = i32();
                    for (int k = 0; k < keys; k++) section.keys.add(new Str[]{str(), str()});
                    file.sections.add(section);
                }
                files.add(file);
            }
            if (pos != data.length) throw new IllegalArgumentException();
        }

        private int i32() {
            if (pos + 4 > data.length) throw new IllegalArgumentException();
            int v = (data[pos] & 0xFF) << 24 | (data[pos + 1] & 0xFF) << 16 | (data[pos + 2] & 0xFF) << 8 | (data[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        private Str str() {
            Str s = new Str();
            s.n = i32();
            long bytes = s.n < 0 ? -2L * s.n : s.n;
            if (pos + bytes > data.length) throw new IllegalArgumentException();
            s.text = new String(data, pos, (int) bytes, s.n < 0 ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1);
            s.raw = Arrays.copyOfRange(data, pos, pos + (int) bytes);
            pos += (int) bytes;
            return s;
        }

        /** Sets the keys in [SystemSettings] of the engine .ini; false when one is not there. */
        boolean set(String[][] settings) { return set(settings, "xbox360-gearengine.ini"); }

        /** The same, in the .ini whose name ends with iniSuffix (lower case; Gears 2: "xe-gearengine.ini"). */
        boolean set(String[][] settings, String iniSuffix) {
            for (IniFile file : files) {
                if (!file.name.value().toLowerCase(Locale.ROOT).endsWith(iniSuffix)) continue;
                for (Section section : file.sections) {
                    if (!section.name.value().equals("SystemSettings")) continue;
                    for (String[] setting : settings) {
                        boolean hit = false;
                        for (Str[] key : section.keys)
                            if (key[0].value().equalsIgnoreCase(setting[0])) {
                                key[1].set(setting[1]);
                                hit = true;
                            }
                        if (!hit) return false;
                    }
                    return true;
                }
            }
            return false;
        }

        /** Empties AwardName in the game .ini's sections with these name endings; false when none had one. */
        boolean unlock(String[] endings) {
            int hits = 0;
            for (IniFile file : files) {
                if (!file.name.value().toLowerCase(Locale.ROOT).endsWith("xbox360-geargame.ini")) continue;
                for (Section section : file.sections) {
                    String name = section.name.value();
                    boolean wanted = false;
                    for (String ending : endings) wanted |= name.endsWith(ending) && name.length() > ending.length();
                    if (!wanted) continue;
                    for (Str[] key : section.keys)
                        if (key[0].value().equalsIgnoreCase("AwardName")) {
                            key[1].set("");
                            hits++;
                        }
                }
            }
            return hits > 0;
        }

        byte[] write() {
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 64);
            put(out, files.size());
            for (IniFile file : files) {
                put(out, file.name);
                put(out, file.sections.size());
                for (Section section : file.sections) {
                    put(out, section.name);
                    put(out, section.keys.size());
                    for (Str[] key : section.keys) {
                        put(out, key[0]);
                        put(out, key[1]);
                    }
                }
            }
            return out.toByteArray();
        }

        private static void put(ByteArrayOutputStream out, int v) {
            out.write(v >>> 24);
            out.write(v >>> 16);
            out.write(v >>> 8);
            out.write(v);
        }

        private static void put(ByteArrayOutputStream out, Str s) {
            put(out, s.n);
            byte[] bytes = s.raw != null ? s.raw : s.text.getBytes(s.n < 0 ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1);
            out.write(bytes, 0, bytes.length);
        }
    }

    static byte[] digest(String algorithm, byte[] bytes) {
        try {
            return MessageDigest.getInstance(algorithm).digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) s.append(String.format("%02x", b));
        return s.toString();
    }
}
