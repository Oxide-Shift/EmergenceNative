// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * Turns the player's own Gears of War: Judgment files into the layout the engine runs from. Plain Java,
 * no Android classes, so it can be run and tested on a desktop; {@link GowjInstall} is the
 * Android side that reads a folder the player picked.
 *
 * In: a folder that holds the extracted disc (the folder with default.xex in it, or a folder
 * above it) and the Title Update 4 package file the player locates and provides
 * (TU_16L62H6_000000C000000.0000000000103), anywhere in the same folder or among the extra
 * places the caller names.
 *
 * Out, under root: game/ (the disc files plus the update's default.xexp) and update/ (the rest
 * of the update). Both are built beside the old ones as game.installing and update.installing
 * and swapped in at the end, so a working copy that was there before stays usable until the
 * new one is complete. The player's files are only read.
 *
 * The file facts below (sizes and SHA-256) identify the files the game code in this build was
 * made from; they are facts about the files, not the files.
 */
public final class GowjInstallCore {
    public static final int INSPECT = 0, COPY = 1, UPDATE = 2, VERIFY = 3, FINISH = 4;

    static final String XEX_SHA256 = "34FA449611BB44445B50DC43C67396D2F0F78658A2CDA4AF658D1753D9561EEB";
    static final long XEX_BYTES = 22855680L;
    static final String TU_NAME = "TU_16L62H6_000000C000000.0000000000103";
    static final long TU_BYTES = 3264512L;
    static final String TU_SHA256 = "FA0191DF091D48D296F101F5245A1D71E3BBCF5CE1738E129D736DA055E305C2";
    static final String XEXP_SHA256 = "706D7DAD9CAFA096C4062D55DF0E8D8BAC6F66F310694D917222C1A39862112B";
    static final int TITLE_ID = 0x4D530A26;
    /** The disc pressing this build's game code was generated from (media ID in default.xex). */
    static final String MEDIA_ID = "3528321A";
    /**
     * The disc pressings this build installs, each with its own Title Update 4 package (all 3,264,512 bytes). With
     * its own update applied, each is the same game code as the first (0.0.4.x; compared 2026-12-09).
     */
    static final Pressing[] PRESSINGS = {
        new Pressing(MEDIA_ID, XEX_SHA256, TU_NAME, TU_SHA256, XEXP_SHA256),
        new Pressing("250B2C78", /* Europe, En/Es/It */ "F49650904B5F46FD8E4F73D42731D3ABB108CC97478E411A45969355D0679CAD",
                "TU_16L62H6_0000014000000.0000000000109", "654E1E92C532AD86A5359D0D83EF2BEDACA21AE0EB113850A02D370364603142",
                "39D2BB76053BFFD46580A7793C3D0A6FB6493926B7E8C1E30BEAFEAA359E69AE"),
        new Pressing("7DE8C9FE", /* Europe, En/Ru */ "83190F992C5C8FB0351DEB4F7D55576ADD8EF9CC576AF7D31985BA648282EED6",
                "TU_16L62H6_000001C000000.000000000010B", "B837B8611068D56BD5E484C9CF82DCADD1117BAF891BC16EA991F128868E47DD",
                "FE091CED6A05F28C9A1119ACA4F3B080B5032602A8A28DF228348BA970E9323E"),
        new Pressing("540C7CD0", /* Germany */ "2EABA83FE7ABC551F84A7FFEC5572EFC69B99E3A3345397303159FA08132E87A",
                "TU_16L62H6_000000S000000.0000000000107", "93C413B2BF51C84BE515E68C43AF30EB5066FA89AF707E7AB9B81473B59B1DE3",
                "C84FCFF7203505764CDBE640C488FD7B740DFC08A5365E80D8E8DF6D7298C577"),
        new Pressing("4AF734C4", /* Japan, En/Ja/Pt */ "157E8A7654FEB24808ABAF1002EC7C9372614ECC387BEB1CB84178B3443A9601",
                "TU_16L62H6_000000K000000.0000000000105", "184C6F8B370A69B0B311BF63DA2F08717BA8E903DC1360854A21617CF5441780",
                "F2577C5869F1F6CDE911E89A9B21FC9303D626F1FF1F6E4204C8C1BBA7801DFB"),
    };
    /**
     * A sixth package of Title Update 4 (media ID, file name, SHA-256) whose disc has not been compared: known so that
     * a player who has it is told it is for another pressing instead of "damaged".
     */
    static final String[][] TU_OTHER = {
        {"6DCAF3C2", "TU_16L62H6_000000G000000.0000000000104", "C563FF65F232F1EF5B003BF354AC1A5AE45B18E8D1B009A2759B929C5D88A368"},
    };
    /** Room kept free beyond the copy itself (saves, shader cache, the update). */
    static final long HEADROOM = 512L << 20;

    /** One file in the place the player chose. The path uses '/' and is relative to that place. */
    public static final class Entry {
        public final String path;
        public final long size;
        public final Object handle;

        public Entry(String path, long size, Object handle) {
            this.path = path;
            this.size = size;
            this.handle = handle;
        }
    }

    /** The place the player chose: every file in it, and a way to read one. */
    public interface Tree {
        List<Entry> list() throws IOException;

        InputStream open(Entry entry) throws IOException;
    }

    private static final class Copied {
        final File file;
        final long size, crc;

        Copied(File file, long size, long crc) {
            this.file = file;
            this.size = size;
            this.crc = crc;
        }
    }

    private GowjInstallCore() {}

    public static void run(Tree source, Tree extra, File root, InstallSink sink) throws Exception {
        File gameNew = new File(root, "game.installing"), updateNew = new File(root, "update.installing");
        try {
            install(source, extra, root, gameNew, updateNew, sink);
        } finally {
            // Whatever is left of the staging folders (cancelled, failed) goes; after a
            // completed install they no longer exist.
            wipe(gameNew);
            wipe(updateNew);
            new File(root, "en_hashes.txt.installing").delete();
        }
    }

    private static void install(Tree source, Tree extra, File root, File gameNew, File updateNew, InstallSink sink)
            throws Exception {
        // ---- 0: inspect ----
        sink.report(INSPECT, 0, 0, 0, 0, null);
        List<Entry> all = source.list();
        if (sink.cancelled()) return;
        Entry xex = null;
        // Several games may sit side by side under the chosen folder: this game's executable is the one
        // of its exact size (the shallowest such); only without one does the shallowest default.xex stand.
        for (Entry e : all)
            if (name(e.path).equalsIgnoreCase("default.xex") && e.size == XEX_BYTES && (xex == null || depth(e.path) < depth(xex.path))) xex = e;
        if (xex == null)
            for (Entry e : all)
                if (name(e.path).equalsIgnoreCase("default.xex") && (xex == null || depth(e.path) < depth(xex.path))) xex = e;
        // The game was installed without its title update: a folder holding just the update finishes it.
        if (xex == null && new File(root, NEEDS_TU).isFile() && new File(root, "game/default.xex").isFile()) {
            addTitleUpdate(all, source, extra, root, sink);
            return;
        }
        if (xex == null) {
            for (Entry e : all)
                if (e.path.toLowerCase(Locale.ROOT).endsWith(".iso") || e.size > (4L << 30))
                    throw new InstallProblem("disc_image", "This folder holds a disc image. Extract the disc image to a folder first, "
                            + "then choose the folder that contains default.xex.");
            throw new InstallProblem("no_game_files", "No Gears of War: Judgment files were found here. Choose the folder that contains "
                    + "default.xex and the GearGame folder.");
        }
        String prefix = xex.path.substring(0, xex.path.length() - name(xex.path).length());

        // Which pressing this is, from the executable itself: that decides which update package it takes. A disc
        // of a pressing this build does not install fails here, and the message carries what identifies it (media
        // ID from the executable's header, size, start of its SHA-256), so a player can report which one they have.
        sink.report(INSPECT, 0, XEX_BYTES + TU_BYTES, 0, 0, "default.xex");
        String xexHash = sha256(source.open(xex), sink);
        if (sink.cancelled()) return;
        final Pressing p = xex.size == XEX_BYTES ? Pressing.byXex(PRESSINGS, xexHash) : null;
        if (p == null) {
            String pressingMedia = mediaId(source.open(xex));
            String pressingSize = String.format(Locale.US, "%,d", xex.size);
            String pressingPrint = xexHash.length() >= 12 ? xexHash.substring(0, 12) : "?";
            throw new InstallProblem("other_pressing", "This copy of Gears of War: Judgment is a different pressing or version than this build "
                    + "was made for, and cannot be installed yet. If you report it, include: media ID "
                    + pressingMedia + ", " + pressingSize + " bytes, fingerprint " + pressingPrint + ".",
                    pressingMedia, pressingSize, pressingPrint);
        }

        Entry tu = null;
        Tree tuTree = source;
        // A player may have all six pressings' packages side by side (they are handed round as a
        // set): the one named for this pressing wins, then any file with an update name, then
        // any file of the right size outside the game data.
        for (Entry e : all) if (e.size == TU_BYTES && name(e.path).equalsIgnoreCase(p.tuName)) tu = e;
        if (tu == null) for (Entry e : all) if (e.size == TU_BYTES && isUpdateName(e.path)) tu = e;
        if (tu == null) for (Entry e : all) if (e.size == TU_BYTES && !e.path.startsWith(prefix + "GearGame/")) tu = e;
        if (tu == null && extra != null) {
            for (Entry e : extra.list()) if (e.size == TU_BYTES && (tu == null || name(e.path).equalsIgnoreCase(p.tuName))) { tu = e; tuTree = extra; }
        }

        List<Entry> disc = new ArrayList<>();
        long total = 0;
        boolean content = false;
        for (Entry e : all) {
            if (!e.path.startsWith(prefix) || e == tu) continue;
            String rel = e.path.substring(prefix.length());
            if (rel.startsWith("$SystemUpdate/") || rel.equalsIgnoreCase("default.xexp") || !safe(rel)) continue;
            if (rel.startsWith("GearGame/")) content = true;
            disc.add(new Entry(rel, e.size, e.handle));
            total += e.size;
        }
        if (!content)
            throw new InstallProblem("no_geargame", "default.xex is here but the GearGame folder beside it is missing. "
                    + "Choose the folder of the complete extracted disc.");
        // No title update here: the game is installed anyway and waits for it (NEEDS_TU).
        byte[] tuBytes = tu == null ? null : checkTitleUpdate(tuTree, tu, p);
        root.mkdirs();
        long free = root.getUsableSpace();
        if (free < total + HEADROOM)
            throw new InstallProblem("no_space", String.format(Locale.US, "Not enough free space: the game needs %.1f GB and %.1f GB "
                    + "is free.", (total + HEADROOM) / 1e9, free / 1e9), String.format(Locale.US, "%.1f", (total + HEADROOM) / 1e9), String.format(Locale.US, "%.1f", free / 1e9));

        // ---- 1: copy ----
        wipe(gameNew);
        wipe(updateNew);
        if (!gameNew.mkdirs() || !updateNew.mkdirs()) throw new IOException("cannot create the staging folders");
        List<Copied> copied = new ArrayList<>(disc.size() + 128);
        byte[] buffer = new byte[1 << 20];
        long done = 0, last = 0;
        int files = 0;
        for (Entry e : disc) {
            if (sink.cancelled()) return;
            File out = new File(gameNew, e.path);
            File parent = out.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("cannot create " + parent);
            CRC32 crc = new CRC32();
            long size = 0;
            try (InputStream in = source.open(e); FileOutputStream o = new FileOutputStream(out)) {
                long unsynced = 0;
                for (int n; (n = in.read(buffer)) > 0; ) {
                    o.write(buffer, 0, n);
                    crc.update(buffer, 0, n);
                    size += n;
                    done += n;
                    // To storage and out of memory as it goes (PageCache: the low-memory killer, 2026-12-06).
                    if ((unsynced += n) >= PageCache.STEP) { PageCache.written(o); unsynced = 0; }
                    long now = System.nanoTime();
                    if (now - last > 100_000_000L) {
                        last = now;
                        sink.report(COPY, done, total, files, disc.size(), e.path);
                        if (sink.cancelled()) return;
                    }
                }
                PageCache.written(o);
                PageCache.readAll(in);
            }
            if (size != e.size)
                throw new InstallProblem("copy_read", "A file changed or could not be read completely while copying: " + e.path, e.path);
            copied.add(new Copied(out, size, crc.getValue()));
            files++;
        }
        sink.report(COPY, total, total, files, disc.size(), null);

        // ---- 2: title update ----
        if (tuBytes != null) sink.report(UPDATE, 0, TU_BYTES, 0, 0, p.tuName);
        Map<String, byte[]> update = tuBytes == null ? java.util.Collections.<String, byte[]>emptyMap() : unpackTitleUpdate(tuBytes, p);
        long updateDone = 0;
        for (Map.Entry<String, byte[]> f : update.entrySet()) {
            if (!safe(f.getKey())) continue;
            File out = f.getKey().equals("default.xexp") ? new File(gameNew, "default.xexp") : new File(updateNew, f.getKey());
            File parent = out.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("cannot create " + parent);
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(out))) {
                o.write(f.getValue());
            }
            CRC32 crc = new CRC32();
            crc.update(f.getValue());
            copied.add(new Copied(out, f.getValue().length, crc.getValue()));
            updateDone += f.getValue().length;
            sink.report(UPDATE, Math.min(updateDone, TU_BYTES), TU_BYTES, 0, 0, f.getKey());
        }
        if (sink.cancelled()) return;

        // The engine settings this port runs with (see GowjConfig). The files it rewrites are
        // read back once so the check below covers them as they now are.
        List<File> changed = new ArrayList<>();
        String hashes = GowjConfig.apply(gameNew, changed);
        for (File f : changed) {
            byte[] bytes = java.nio.file.Files.readAllBytes(f.toPath());
            CRC32 crc = new CRC32();
            crc.update(bytes);
            for (int i = 0; i < copied.size(); i++) {
                if (copied.get(i).file.equals(f)) {
                    total += bytes.length - copied.get(i).size;
                    copied.set(i, new Copied(f, bytes.length, crc.getValue()));
                }
            }
        }
        File hashFile = new File(root, "en_hashes.txt"), hashNew = new File(root, "en_hashes.txt.installing");
        if (hashes != null) {
            try (OutputStream o = new FileOutputStream(hashNew)) {
                o.write(hashes.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
        }

        // ---- 3: verify (what is on storage is what was read) ----
        long checked = 0, all2 = total + updateDone;
        files = 0;
        for (Copied c : copied) {
            CRC32 crc = new CRC32();
            long size = 0;
            try (InputStream in = new FileInputStream(c.file)) {
                for (int n; (n = in.read(buffer)) > 0; ) {
                    crc.update(buffer, 0, n);
                    size += n;
                    checked += n;
                    long now = System.nanoTime();
                    if (now - last > 100_000_000L) {
                        last = now;
                        sink.report(VERIFY, checked, all2, files, copied.size(), c.file.getName());
                        if (sink.cancelled()) return;
                    }
                }
                PageCache.readAll(in);   // checked once, not needed in memory
            }
            if (size != c.size || crc.getValue() != c.crc)
                throw new InstallProblem("verify_failed", "A copied file did not read back correctly (" + c.file.getName()
                        + "). The device's storage may be failing or full. Your original files are unchanged.", c.file.getName());
            files++;
        }
        sink.report(VERIFY, all2, all2, files, copied.size(), null);
        if (sink.cancelled()) return;

        // ---- 4: finish ----
        sink.report(FINISH, 0, 1, 0, 0, null);
        File game = new File(root, "game"), upd = new File(root, "update");
        File gameOld = new File(root, "game.previous"), updOld = new File(root, "update.previous");
        wipe(gameOld);
        wipe(updOld);
        if (game.exists() && !game.renameTo(gameOld)) throw new IOException("cannot move the old game folder aside");
        if (upd.exists() && !upd.renameTo(updOld)) {
            gameOld.renameTo(game);
            throw new IOException("cannot move the old update folder aside");
        }
        if (!gameNew.renameTo(game) || !updateNew.renameTo(upd)) {
            // Put back what was there.
            if (!upd.exists()) updOld.renameTo(upd);
            if (game.exists() && gameOld.exists()) wipe(game);
            if (!game.exists()) gameOld.renameTo(game);
            throw new IOException("cannot put the new game folder in place");
        }
        // The hash list belongs to the game folder just put in place.
        hashFile.delete();
        if (hashes != null && !hashNew.renameTo(hashFile)) throw new IOException("cannot put the hash list in place");
        wipe(gameOld);
        wipe(updOld);
        File waiting = new File(root, NEEDS_TU);
        if (tuBytes != null) waiting.delete();
        // The marker names the update package this disc needs (each pressing has its own), for the launcher's "Add title
        // update" screen.
        else try (FileOutputStream o = new FileOutputStream(waiting)) { o.write(p.tuName.getBytes(java.nio.charset.StandardCharsets.US_ASCII)); }
        sink.report(FINISH, 1, 1, 0, 0, null);
    }

    /** Left in the game's folder while its title update is still to come; the launcher shows "Title update needed". */
    static final String NEEDS_TU = "needs_title_update";

    /** Why no title update was found in the files the player chose. */
    private static InstallProblem tuMissing(List<Entry> all, Pressing p) {
        StringBuilder seen = new StringBuilder();
        for (Entry e : all)
            if (name(e.path).toUpperCase(Locale.ROOT).startsWith("TU_") && seen.length() < 200)
                seen.append(seen.length() == 0 ? " Found here instead: " : ", ").append(name(e.path))
                    .append(" (").append(String.format(Locale.US, "%,d", e.size)).append(" bytes)");
        return new InstallProblem("tu_missing", "Title Update 4 was not found. Put the file " + p.tuName
                + " (3,264,512 bytes) in the folder you choose."
                + (seen.length() == 0 ? "" : seen + "."), p.tuName, seen.length() == 0 ? "" : seen.substring(" Found here instead: ".length()));
    }

    /** The title update file, read and checked: the right file for this game and this pressing (p), complete. */
    private static byte[] checkTitleUpdate(Tree tuTree, Entry tu, Pressing p) throws Exception {
        byte[] tuBytes = readAll(tuTree.open(tu), TU_BYTES);
        String tuHash = hex(digest().digest(tuBytes));
        Pressing of = Pressing.byTu(PRESSINGS, tuHash);
        String otherMedia = of != null && of != p ? of.media : null;
        for (String[] other : TU_OTHER) if (other[2].equals(tuHash)) otherMedia = other[0];
        if (otherMedia != null)
            throw new InstallProblem("tu_other_pressing", "This Title Update 4 file is for a different pressing of the disc (media ID "
                    + otherMedia + "). Your disc is media ID " + p.media + " and needs the file " + p.tuName + ".",
                    otherMedia, p.media, p.tuName);
        if (of != p || !Stfs.isPackage(tuBytes) || Stfs.titleId(tuBytes) != TITLE_ID)
            throw new InstallProblem("tu_wrong", "The title update file is not Title Update 4 for this game, or it is damaged. "
                    + "Provide a complete, unchanged copy of " + p.tuName + ".", p.tuName);
        return tuBytes;
    }

    /** The title update's files, with its patch for this pressing's executable checked. */
    private static Map<String, byte[]> unpackTitleUpdate(byte[] tuBytes, Pressing p) throws Exception {
        Map<String, byte[]> update = Stfs.unpack(tuBytes);
        byte[] patch = update.get("default.xexp");
        if (patch == null || !p.xexpSha.equals(hex(digest().digest(patch))))
            throw new InstallProblem("tu_unpack", "The title update could not be unpacked correctly. Provide a complete, unchanged copy of " + p.tuName
                    + ".", p.tuName);
        return update;
    }

    /**
     * The game files are in place and have waited for their title update; the folder the player chose now
     * holds it. Only the update is put in: its files in update/ and the executable's patch beside the game.
     * Built beside the old ones and swapped in at the end, like a full install.
     */
    private static void addTitleUpdate(List<Entry> all, Tree source, Tree extra, File root, InstallSink sink) throws Exception {
        // The update only belongs on a copy of the game this build installs: the executable that is there says which
        // pressing it is, and so which update package it takes.
        File placed = new File(root, "game/default.xex");
        String placedHash = placed.length() == XEX_BYTES ? sha256(new java.io.FileInputStream(placed), sink) : "";
        if (sink.cancelled()) return;
        final Pressing p = placed.length() == XEX_BYTES ? Pressing.byXex(PRESSINGS, placedHash) : null;
        if (p == null)
            throw new InstallProblem("installed_mismatch", "The installed game files are not the ones this build expects. "
                    + "Set the game up again from your game folder, with the title update in it.");
        Entry tu = null;
        Tree tuTree = source;
        for (Entry e : all) if (e.size == TU_BYTES && name(e.path).equalsIgnoreCase(p.tuName)) tu = e;
        if (tu == null) for (Entry e : all) if (e.size == TU_BYTES && isUpdateName(e.path)) tu = e;
        if (tu == null) for (Entry e : all) if (e.size == TU_BYTES) tu = e;
        if (tu == null && extra != null)
            for (Entry e : extra.list()) if (e.size == TU_BYTES && (tu == null || name(e.path).equalsIgnoreCase(p.tuName))) { tu = e; tuTree = extra; }
        if (tu == null) throw tuMissing(all, p);
        if (sink.cancelled()) return;
        sink.report(INSPECT, 0, TU_BYTES, 0, 0, name(tu.path));
        byte[] tuBytes = checkTitleUpdate(tuTree, tu, p);
        if (sink.cancelled()) return;
        sink.report(UPDATE, 0, TU_BYTES, 0, 0, p.tuName);
        Map<String, byte[]> update = unpackTitleUpdate(tuBytes, p);
        File game = new File(root, "game"), upd = new File(root, "update");
        File updNew = new File(root, "update.installing"), updOld = new File(root, "update.previous");
        File xexp = new File(game, "default.xexp"), xexpNew = new File(game, "default.xexp.installing");
        wipe(updNew);
        wipe(updOld);
        xexpNew.delete();
        try {
            if (!updNew.mkdirs()) throw new IOException("cannot create the staging folder");
            long done = 0;
            for (Map.Entry<String, byte[]> f : update.entrySet()) {
                if (!safe(f.getKey())) continue;
                File out = f.getKey().equals("default.xexp") ? xexpNew : new File(updNew, f.getKey());
                File parent = out.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("cannot create " + parent);
                try (OutputStream o = new BufferedOutputStream(new FileOutputStream(out))) {
                    o.write(f.getValue());
                }
                if (out.length() != f.getValue().length)
                    throw new InstallProblem("verify_failed", "A copied file did not read back correctly (" + out.getName()
                            + "). The device's storage may be failing or full. Your original files are unchanged.", out.getName());
                done += f.getValue().length;
                sink.report(UPDATE, Math.min(done, TU_BYTES), TU_BYTES, 0, 0, f.getKey());
                if (sink.cancelled()) return;
            }
            // Read back the executable's patch as written, the way a full install verifies its copy.
            if (!p.xexpSha.equals(hex(digest().digest(java.nio.file.Files.readAllBytes(xexpNew.toPath())))))
                throw new InstallProblem("verify_failed", "A copied file did not read back correctly (default.xexp). "
                        + "The device's storage may be failing or full. Your original files are unchanged.", "default.xexp");
            sink.report(FINISH, 0, 1, 0, 0, null);
            if (upd.exists() && !upd.renameTo(updOld)) throw new IOException("cannot move the old update folder aside");
            if (!updNew.renameTo(upd)) {
                updOld.renameTo(upd);
                throw new IOException("cannot put the update folder in place");
            }
            xexp.delete();
            if (!xexpNew.renameTo(xexp)) throw new IOException("cannot put the game's patch in place");
            wipe(updOld);
            new File(root, NEEDS_TU).delete();
            sink.report(FINISH, 1, 1, 0, 0, null);
        } finally {
            wipe(updNew);
            xexpNew.delete();
        }
    }

    // ---- helpers ----

    private static boolean isUpdateName(String path) {
        return name(path).toUpperCase(Locale.ROOT).startsWith("TU_16L62H6");
    }

    static String name(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static int depth(String path) {
        int n = 0;
        for (int i = 0; i < path.length(); i++) if (path.charAt(i) == '/') n++;
        return n;
    }

    /** A relative path that stays inside the folder it is joined to. */
    static boolean safe(String rel) {
        if (rel.isEmpty() || rel.startsWith("/") || rel.indexOf('\\') >= 0 || rel.indexOf(':') >= 0) return false;
        for (String part : rel.split("/")) if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        return true;
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** SHA-256 of a stream, or "" when the player cancelled meanwhile. */
    private static String sha256(InputStream stream, InstallSink sink) throws IOException {
        MessageDigest md = digest();
        byte[] buffer = new byte[1 << 20];
        try (InputStream in = stream) {
            for (int n; (n = in.read(buffer)) > 0; ) {
                md.update(buffer, 0, n);
                if (sink.cancelled()) return "";
            }
        }
        return hex(md.digest());
    }

    /** The media ID in an executable's header (which pressing of the disc it is), or "unknown". */
    static String mediaId(InputStream stream) {
        try (InputStream in = stream) {
            byte[] h = new byte[1 << 16];
            int got = 0;
            for (int n; got < h.length && (n = in.read(h, got, h.length - got)) > 0; ) got += n;
            if (got < 32 || h[0] != 'X' || h[1] != 'E' || h[2] != 'X' || h[3] != '2') return "unknown";
            int count = be32(h, 20);
            for (int i = 0; i < count && 32 + i * 8 <= got; i++) {
                if (be32(h, 24 + i * 8) == 0x40006) {  // execution info: media ID, version, base version, title ID
                    int at = be32(h, 28 + i * 8);
                    if (at > 0 && at + 4 <= got) return String.format("%08X", be32(h, at));
                }
            }
        } catch (IOException e) {
            // falls through
        }
        return "unknown";
    }

    private static int be32(byte[] b, int at) {
        return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
    }

    private static byte[] readAll(InputStream stream, long expected) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) expected);
        byte[] buffer = new byte[1 << 16];
        try (InputStream in = stream) {
            for (int n; (n = in.read(buffer)) > 0 && out.size() <= expected; ) out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) s.append(String.format("%02X", b));
        return s.toString();
    }

    static void wipe(File f) {
        if (!f.exists()) return;
        File[] kids = f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath()) ? f.listFiles() : null;
        if (kids != null) for (File k : kids) wipe(k);
        f.delete();
    }

    /** A folder on ordinary storage as a {@link Tree}. */
    public static final class FolderTree implements Tree {
        private final File base;

        public FolderTree(File base) {
            this.base = base;
        }

        @Override public List<Entry> list() {
            List<Entry> out = new ArrayList<>();
            walk(base, "", out);
            return out;
        }

        private static void walk(File dir, String prefix, List<Entry> out) {
            File[] kids = dir.listFiles();
            if (kids == null) return;
            java.util.Arrays.sort(kids);
            for (File k : kids) {
                if (k.isDirectory()) walk(k, prefix + k.getName() + "/", out);
                else if (k.isFile()) out.add(new Entry(prefix + k.getName(), k.length(), k));
            }
        }

        @Override public InputStream open(Entry entry) throws IOException {
            return new FileInputStream((File) entry.handle);
        }
    }

    /** Desktop check: GowjInstallCore &lt;source folder&gt; &lt;root&gt; [extra folder]. */
    public static void main(String[] args) throws Exception {
        final long[] last = {0};
        final int[] stage = {-1};
        InstallSink sink = new InstallSink() {
            @Override public void report(int s, long done, long total, int filesDone, int filesTotal, String item) {
                long now = System.nanoTime();
                if (s == stage[0] && now - last[0] < 2_000_000_000L && done != total) return;
                stage[0] = s;
                last[0] = now;
                System.out.println("stage " + s + "  " + done + "/" + total + "  files " + filesDone + "/" + filesTotal
                        + (item == null ? "" : "  " + item));
            }

            @Override public boolean cancelled() {
                return false;
            }
        };
        try {
            run(new FolderTree(new File(args[0])), args.length > 2 ? new FolderTree(new File(args[2])) : null,
                    new File(args[1]), sink);
            System.out.println("installed");
        } catch (InstallProblem p) {
            System.out.println("PROBLEM: " + p.getMessage());
        }
    }
}
