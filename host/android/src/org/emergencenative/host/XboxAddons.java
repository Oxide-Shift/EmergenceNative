// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Optional extra content for one game ("add-ons"): the player's own downloadable content
 * packages (a story add-on, map packs), installed from one file each. A game needs none of
 * them and finds an installed one by itself at its next start; nothing is passed to the engine.
 *
 * A package is unpacked into
 *   &lt;files&gt;/user/0000000000000000/&lt;title id&gt;/00000002/&lt;package name&gt;/
 * and described by two small files in
 *   &lt;files&gt;/user/0000000000000000/&lt;title id&gt;/Headers/00000002/
 * (&lt;package name&gt;.header and .package.toml), the layout and the bytes the runtime's own
 * installer writes (rexglue SDK, xam/content_manager.cpp and content_package.cpp). "files" is
 * the game's folder for saves; "gameRoot" the folder that holds game/ (the same folder today).
 *
 * One of these per game, held by its &lt;Id&gt;Addons class, which the launcher calls by name.
 * A row is: id, title, one sentence (no full stop), size as the player reads it, content id, and what
 * its tile shows in the launcher: a number of maps ("5"), "story" or "key".
 * The package name (and folder) is the content id followed by the title id's first byte.
 */
final class XboxAddons {
    private static final long HEADROOM = 64L << 20;

    private final int title;
    private final String titleHex, game;
    private final String[][] addons;

    XboxAddons(int title, String game, String[][] rows) {
        this.title = title;
        this.titleHex = String.format("%08X", title);
        this.game = game;
        addons = new String[rows.length][];
        for (int i = 0; i < rows.length; ++i) {
            String[] r = rows[i];
            addons[i] = new String[] {r[0], r[1], r[2], r[3], r[4], r[4] + titleHex.substring(0, 2), r.length > 5 ? r[5] : ""};
        }
    }

    /** One row per add-on, most important first: id, title, description, installed size as text, tile. */
    String[][] list() {
        String[][] rows = new String[addons.length][];
        for (int i = 0; i < addons.length; ++i) {
            rows[i] = new String[] {addons[i][0], addons[i][1], addons[i][2], addons[i][3], addons[i][6]};
        }
        return rows;
    }

    /** The add-on a content package is, by the content id in its header (40 hex digits); null when it is none of this game's. */
    String idOf(String contentId) {
        for (String[] a : addons) {
            if (a[4].equalsIgnoreCase(contentId)) return a[0];
        }
        return null;
    }

    /** Every add-on's content id, in list() order: how the launcher's file finder recognises a package. */
    String[] contentIds() {
        String[] ids = new String[addons.length];
        for (int i = 0; i < addons.length; ++i) ids[i] = addons[i][4];
        return ids;
    }

    private String[] addon(String id) {
        for (String[] a : addons) {
            if (a[0].equals(id)) return a;
        }
        return null;
    }

    private File contentRoot(File files) {
        return new File(files, "user/0000000000000000/" + titleHex);
    }

    private File folder(File files, String[] a) {
        return new File(contentRoot(files), "00000002/" + a[5]);
    }

    private File headerFile(File files, String[] a, String ending) {
        return new File(contentRoot(files), "Headers/00000002/" + a[5] + ending);
    }

    boolean installed(File files, File gameRoot, String id) {
        String[] a = addon(id);
        return a != null && folder(files, a).isDirectory() && headerFile(files, a, ".header").isFile();
    }

    /** source: one file the player picked (a content: address from the system's picker, or file:). */
    void install(Context app, Uri source, File files, File gameRoot, String id, InstallSink sink)
            throws Exception {
        if ("file".equals(source.getScheme())) {
            try (FileInputStream in = new FileInputStream(new File(source.getPath()))) {
                install(in.getChannel(), files, gameRoot, id, sink);
            }
            return;
        }
        ParcelFileDescriptor descriptor;
        try {
            descriptor = app.getContentResolver().openFileDescriptor(source, "r");
        } catch (SecurityException | IOException e) {
            throw new InstallProblem("file_unreadable", "That file can no longer be read. Pick it again.");
        }
        if (descriptor == null) {
            throw new InstallProblem("file_unopenable", "That file could not be opened. Pick it again.");
        }
        try (ParcelFileDescriptor.AutoCloseInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(descriptor)) {
            install(in.getChannel(), files, gameRoot, id, sink);
        }
    }

    /** The work itself, on an open file (plain Java: also run on a PC). */
    void install(FileChannel source, File files, File gameRoot, String id, InstallSink sink)
            throws Exception {
        String[] a = addon(id);
        if (a == null) throw new InstallProblem("addon_unknown", "Unknown extra content.");
        sink.report(0, 0, 0, 0, 0, null);
        if (!new File(gameRoot, "game/default.xex").isFile()) {
            throw new InstallProblem("game_missing", "Install " + game + " first; extra content is added to the installed game.");
        }
        StfsReader reader;
        try {
            reader = new StfsReader(source);
        } catch (IOException e) {
            throw new InstallProblem("not_package", "This is not an Xbox 360 content package. Pick the " + a[1]
                + " file you locate and provide, not a .zip or a folder.", a[1]);
        }
        if (reader.titleId() != title) {
            throw new InstallProblem("other_game", "This package belongs to another game, not " + game + ".");
        }
        String contentId = reader.contentId();
        if (!contentId.equals(a[4])) {
            for (String[] other : addons) {
                if (other[4].equals(contentId)) {
                    throw new InstallProblem("other_addon", "This file is \"" + other[1] + "\". Install it from its own entry.", other[1]);
                }
            }
            throw new InstallProblem("not_this_addon", "This is " + game + " content (\"" + reader.displayNameText()
                + "\"), but not " + a[1] + ".", reader.displayNameText(), a[1]);
        }
        List<StfsReader.Entry> entries;
        try {
            entries = reader.files();
        } catch (IOException e) {
            throw new InstallProblem("package_damaged", "The package is damaged (" + e.getMessage() + "). Copy it again and retry.", String.valueOf(e.getMessage()));
        }
        long total = 0;
        for (StfsReader.Entry e : entries) total += e.size;
        File target = folder(files, a);
        File staging = new File(target.getPath() + ".installing");
        deleteTree(staging);
        if (!staging.mkdirs()) throw new InstallProblem("storage_unwritable", "The game's storage cannot be written.");
        long free = staging.getUsableSpace();
        if (free < total + HEADROOM) {
            deleteTree(staging);
            throw new InstallProblem("addon_no_space", "Not enough free space: " + a[1] + " needs " + megabytes(total + HEADROOM)
                + " MB, " + megabytes(free) + " MB are free.", a[1], String.valueOf(megabytes(total + HEADROOM)), String.valueOf(megabytes(free)));
        }
        final long all = total;
        final long[] done = {0};
        final long[] last = {0};
        final int[] count = {0};
        final String[] item = {null};
        try {
            for (StfsReader.Entry e : entries) {
                if (sink.cancelled()) {
                    deleteTree(staging);
                    return;
                }
                item[0] = e.path;
                File out = new File(staging, e.path);
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                FileOutputStream file = new FileOutputStream(out);
                try (OutputStream stream = new BufferedOutputStream(file, 1 << 16)) {
                    boolean whole = reader.extract(e, stream, new StfsReader.Progress() {
                        @Override public boolean wrote(int bytes) {
                            done[0] += bytes;
                            long now = System.nanoTime();
                            if (now - last[0] > 200_000_000L) {
                                last[0] = now;
                                sink.report(1, done[0], all, count[0], entries.size(), item[0]);
                                return !sink.cancelled();
                            }
                            return true;
                        }
                    });
                    if (!whole) {
                        stream.close();
                        deleteTree(staging);
                        return;
                    }
                    stream.flush();
                    PageCache.written(file);   // to storage file by file (the low-memory killer, 2026-12-06)
                }
                count[0]++;
            }
            sink.report(1, all, all, entries.size(), entries.size(), null);
            // Verify: every file is there with its size.
            int checked = 0;
            for (StfsReader.Entry e : entries) {
                if (new File(staging, e.path).length() != e.size) {
                    throw new IOException(e.path + " was not written completely");
                }
                sink.report(3, ++checked, entries.size(), checked, entries.size(), e.path);
            }
        } catch (IOException e) {
            deleteTree(staging);
            throw new InstallProblem("addon_stopped", "The install stopped: " + e.getMessage()
                + ". Check free space and that the file is complete, then try again.", String.valueOf(e.getMessage()));
        }
        sink.report(4, 0, 1, 0, 0, null);
        byte[] picture = reader.thumbnail();
        if (picture.length > 0) {
            Files.write(new File(staging, "__thumbnail.png").toPath(), picture);  // as the runtime's installer does
        }
        byte[] header = header(reader, a[5]);
        String manifest = manifest(reader);
        deleteTree(target);
        if (!staging.renameTo(target)) {
            deleteTree(staging);
            throw new InstallProblem("addon_not_placed", "The unpacked content could not be put in place.");
        }
        File headerFile = headerFile(files, a, ".header");
        headerFile.getParentFile().mkdirs();
        Files.write(headerFile.toPath(), header);
        Files.write(headerFile(files, a, ".package.toml").toPath(), manifest.getBytes(StandardCharsets.UTF_8));
        sink.report(4, 1, 1, 0, 0, null);
    }

    /** Removes an add-on; returns the bytes freed. The game starts without it afterwards. */
    long remove(File files, File gameRoot, String id) {
        String[] a = addon(id);
        if (a == null) return 0;
        long freed = deleteTree(folder(files, a)) + deleteTree(new File(folder(files, a).getPath() + ".installing"));
        for (String ending : new String[] {".header", ".package.toml"}) {
            File f = headerFile(files, a, ending);
            freed += f.length();
            f.delete();
        }
        return freed;
    }

    // The header file as the runtime writes it: device 1, content type, display name (128
    // big-endian UTF-16 units), package name (42 bytes), zeros up to the title id at 320, four
    // more zeros; then the license mask in the machine's byte order when it is not zero.
    private byte[] header(StfsReader reader, String name) {
        int mask = reader.licenseMask();
        byte[] h = new byte[mask != 0 ? 332 : 328];
        h[3] = 1;
        int type = reader.contentType();
        h[4] = (byte) (type >>> 24);
        h[5] = (byte) (type >>> 16);
        h[6] = (byte) (type >>> 8);
        h[7] = (byte) type;
        System.arraycopy(reader.displayName(), 0, h, 8, 256);
        h[8 + 254] = 0;
        h[8 + 255] = 0;
        byte[] n = name.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(n, 0, h, 264, Math.min(n.length, 42));
        h[320] = (byte) (title >>> 24);
        h[321] = (byte) (title >>> 16);
        h[322] = (byte) (title >>> 8);
        h[323] = (byte) title;
        if (mask != 0) {
            h[328] = (byte) mask;
            h[329] = (byte) (mask >>> 8);
            h[330] = (byte) (mask >>> 16);
            h[331] = (byte) (mask >>> 24);
        }
        return h;
    }

    // What the runtime's menu shows for an installed package; the game itself does not read it.
    private static String manifest(StfsReader reader) {
        return "content_id = '" + reader.contentId() + "'\n"
            + "content_type = " + reader.contentType() + "\n"
            + "description = " + quoted(reader.description()) + "\n"
            + "license_mask = " + reader.licenseMask() + "\n"
            + "publisher = ''\n"
            + "title_id = " + (reader.titleId() & 0xFFFFFFFFL) + "\n\n"
            + "[display_names]\n"
            + "1 = " + quoted(reader.displayNameText()) + "\n";
    }

    private static String quoted(String text) {
        StringBuilder s = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') s.append('\\').append(c);
            else if (c < 0x20) s.append(' ');
            else s.append(c);
        }
        return s.append('"').toString();
    }

    private static long megabytes(long bytes) {
        return (bytes + (1 << 20) - 1) >> 20;
    }

    private static long deleteTree(File f) {
        long freed = 0;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) freed += deleteTree(c);
        } else {
            freed += f.length();
        }
        f.delete();
        return freed;
    }
}
