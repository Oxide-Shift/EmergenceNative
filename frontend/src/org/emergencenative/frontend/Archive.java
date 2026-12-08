// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;

import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * A .zip or .7z the player's games, title updates or add-ons came in (owner, 2026-12-06: "make sure the launcher
 * automatically searches for .zip and 7z and .rar and all that - all manners of delivery the roms may come in").
 * Read with Apache Commons Compress (Zip64 and Deflate64 too, which big zips made by Windows use; 7z with LZMA and
 * LZMA2 through XZ for Java). The archive is only ever read: what an install needs is unpacked into the games'
 * storage first and deleted again afterwards.
 *
 * A .rar cannot be read here (its format has no free decoder that fits this app's licence), so those are only
 * noted, and the player is asked to unpack them.
 */
final class Archive implements Closeable {
    static boolean named(String lowName) { return lowName.endsWith(".zip") || lowName.endsWith(".7z"); }
    static boolean rar(String lowName) { return lowName.endsWith(".rar"); }

    static final class Entry {
        final String name;   // with '/' between folders
        final long size;
        final Object raw;
        Entry(String name, long size, Object raw) { this.name = name; this.size = size; this.raw = raw; }
        String leaf() { return name.substring(name.lastIndexOf('/') + 1); }
    }

    private final ZipFile zip;
    private final SevenZFile sevenZ;
    final List<Entry> entries;

    private Archive(ZipFile zip, SevenZFile sevenZ, List<Entry> entries) { this.zip = zip; this.sevenZ = sevenZ; this.entries = entries; }

    /**
     * True when the archive's own directory says it holds far more than any Gears game, its update or RAAM's Shadow
     * could (a whole ROM collection, a PC game): reading such a directory needs more memory than the launcher has.
     * An Odin 3 Portal's launcher ran out of its 256 MB on one during the file search and crashed at every start
     * (2026-12-07). Only the archive's last bytes (zip) or first 32 (7z) are read; unreadable means "not too big",
     * and opening it then fails the usual way.
     */
    static boolean tooBig(File f) {
        final long maxEntries = 50_000, maxDirectory = 16L << 20, max7zHeader = 4L << 20;
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
            long len = r.length();
            if (f.getName().toLowerCase(Locale.ROOT).endsWith(".7z")) {
                if (len < 32) return false;
                byte[] h = new byte[32];
                r.readFully(h);
                return le(h, 20, 8) > max7zHeader;   // the next-header size: the file list, packed
            }
            int tail = (int) Math.min(len, 22 + 65535 + 20);
            byte[] b = new byte[tail];
            r.seek(len - tail);
            r.readFully(b);
            for (int i = tail - 22; i >= 0; i--) {
                if (le(b, i, 4) != 0x06054b50L) continue;   // end of central directory
                long entries = le(b, i + 10, 2), size = le(b, i + 12, 4);
                if ((entries == 0xFFFF || size == 0xFFFFFFFFL) && i >= 20 && le(b, i - 20, 4) == 0x07064b50L) {
                    long at = le(b, i - 20 + 8, 8);   // Zip64: the real counts are in its own record
                    if (at >= 0 && at + 56 <= len) {
                        byte[] z = new byte[56];
                        r.seek(at);
                        r.readFully(z);
                        if (le(z, 0, 4) == 0x06064b50L) { entries = le(z, 32, 8); size = le(z, 40, 8); }
                    }
                }
                return entries > maxEntries || size > maxDirectory;
            }
            return false;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static long le(byte[] b, int at, int n) {
        long v = 0;
        for (int k = n - 1; k >= 0; k--) v = (v << 8) | (b[at + k] & 0xff);
        return v;
    }

    static Archive open(File f) throws IOException {
        ArrayList<Entry> out = new ArrayList<>();
        if (f.getName().toLowerCase(Locale.ROOT).endsWith(".7z")) {
            SevenZFile z = new SevenZFile(f);
            try {
                for (SevenZArchiveEntry e : z.getEntries())
                    if (!e.isDirectory() && e.hasStream()) out.add(new Entry(clean(e.getName()), e.getSize(), e));
            } catch (RuntimeException e) { z.close(); throw new IOException(e); }
            return new Archive(null, z, Collections.unmodifiableList(out));
        }
        ZipFile z = new ZipFile(f);
        try {
            for (Enumeration<ZipArchiveEntry> en = z.getEntries(); en.hasMoreElements(); ) {
                ZipArchiveEntry e = en.nextElement();
                if (!e.isDirectory() && z.canReadEntryData(e)) out.add(new Entry(clean(e.getName()), e.getSize(), e));
            }
        } catch (RuntimeException e) { z.close(); throw new IOException(e); }
        return new Archive(z, null, Collections.unmodifiableList(out));
    }

    private static String clean(String n) {
        n = n == null ? "" : n.replace('\\', '/');
        while (n.startsWith("/")) n = n.substring(1);
        return n;
    }

    /** True when any entry can be opened without reading through the ones before it (a zip; a 7z may be one block). */
    boolean randomAccess() { return zip != null; }

    InputStream open(Entry e) throws IOException {
        return zip != null ? zip.getInputStream((ZipArchiveEntry) e.raw) : sevenZ.getInputStream((SevenZArchiveEntry) e.raw);
    }

    /** Up to n bytes from the start of an entry. */
    byte[] head(Entry e, int n) throws IOException {
        byte[] h = new byte[n];
        int got = 0;
        try (InputStream in = open(e)) { for (int k; got < n && (k = in.read(h, got, n - got)) > 0; ) got += k; }
        return got == n ? h : java.util.Arrays.copyOf(h, got);
    }

    /** SHA-256 of a (small) entry, as hex; "" when it cannot be read. */
    String sha256(Entry e) {
        try (InputStream in = open(e)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int k; (k = in.read(buf)) > 0; ) md.update(buf, 0, k);
            StringBuilder s = new StringBuilder();
            for (byte b : md.digest()) s.append(String.format(Locale.ROOT, "%02x", b));
            return s.toString();
        } catch (IOException | RuntimeException | java.security.NoSuchAlgorithmException x) { return ""; }
    }

    /** Copies one entry to dest; progress counts on from base against total. */
    void copy(Entry e, File dest, long base, long total, ZipPackage.Progress p) throws Exception {
        File dir = dest.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("could not make " + dir);
        long done = 0, shown = 0;
        try (InputStream in = open(e); FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[1 << 20];
            long unsynced = 0;
            for (int k; (k = in.read(buf)) > 0; ) {
                if (p.cancelled()) throw new Install.Problem(T.t("Stopped. Your file is unchanged."));
                out.write(buf, 0, k);
                done += k;
                if (done - shown > (8L << 20)) { shown = done; p.at(base + done, total); }
                // To storage as it goes (PageCache: the low-memory killer, 2026-12-06).
                if ((unsynced += k) >= org.emergencenative.host.PageCache.STEP) { org.emergencenative.host.PageCache.written(out); unsynced = 0; }
            }
            org.emergencenative.host.PageCache.written(out);
        }
        if (e.size >= 0 && done != e.size) throw new IOException(e.name + " ended early: the archive may be incomplete");
        p.at(base + done, total);
    }

    @Override public void close() throws IOException {
        if (zip != null) zip.close();
        if (sevenZ != null) sevenZ.close();
    }
}
