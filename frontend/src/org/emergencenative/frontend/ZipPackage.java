// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Add-on packages kept inside a .zip (owner, 2026-12-06: RAAM's Shadow sat in a zip next to the title updates and
 * was not found). The zip is never changed: the package inside is unpacked to a temporary file in the games'
 * storage, installed from there as if picked by itself, and the temporary file is deleted afterwards.
 */
final class ZipPackage {
    private ZipPackage() {}

    /** The first bytes of an Xbox 360 content package's header, enough for its magic and content id. */
    static final int HEAD = 0x340;

    static boolean isPackage(byte[] h) {
        if (h.length < 4) return false;
        String magic = new String(h, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
        return magic.equals("CON ") || magic.equals("LIVE") || magic.equals("PIRS");
    }

    /** Reads up to n bytes; fewer only at the end of the stream. */
    private static int fill(InputStream in, byte[] b) throws IOException {
        int got = 0;
        for (int k; got < b.length && (k = in.read(b, got, b.length - got)) > 0; ) got += k;
        return got;
    }

    /** The header of each large file inside a zip on the device, offered to the test until one passes. */
    interface HeadTest { boolean test(byte[] head); }

    static boolean anyInside(File zip, long minSize, HeadTest t) {
        try (ZipFile z = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory() || (e.getSize() >= 0 && e.getSize() < minSize)) continue;
                byte[] h = new byte[HEAD];
                try (InputStream in = z.getInputStream(e)) { if (fill(in, h) < HEAD) continue; }
                if (t.test(h)) return true;
            }
        } catch (IOException | RuntimeException ignored) {}
        return false;
    }

    /** True when the file at this address starts like a zip. */
    static boolean isZip(Context c, Uri u) {
        try (InputStream in = c.getContentResolver().openInputStream(u)) {
            byte[] h = new byte[4];
            return in != null && fill(in, h) == 4 && h[0] == 'P' && h[1] == 'K' && h[2] == 3 && h[3] == 4;
        } catch (IOException | RuntimeException e) { return false; }
    }

    interface Progress { void at(long done, long total); boolean cancelled(); }

    /**
     * A content package inside a .zip or .7z on a path, unpacked into dest (Archive reads both): the one `want`
     * accepts, or with no such test (or none accepted) the first, so the install can say what the file is instead.
     */
    static void unpack(File archive, File dest, Progress p, HeadTest want) throws Exception {
        try (Archive z = Archive.open(archive)) {
            Archive.Entry pick = null;
            for (Archive.Entry e : z.entries) {
                if (e.size >= 0 && e.size < HEAD) continue;
                byte[] h = z.head(e, HEAD);
                if (!isPackage(h)) continue;
                if (pick == null) pick = e;
                if (want == null) break;
                if (want.test(h)) { pick = e; break; }
            }
            for (Archive.Entry e : z.entries) {
                if (e != pick) continue;
                File dir = dest.getParentFile();
                if (dir != null) dir.mkdirs();
                long total = Math.max(e.size, 1);
                long free = dir != null ? dir.getUsableSpace() : 0;
                if (free < total * 2 + (512L << 20))
                    throw new Install.Problem(T.t("Not enough free space to unpack the archive: it needs about ") + Games.size(total * 2 + (512L << 20)) + T.t(" free."));
                z.copy(e, dest, 0, total, p);
                return;
            }
        } catch (java.io.IOException e) {
            throw new Install.Problem(T.t("That archive could not be read: ") + e.getMessage());
        }
        throw new Install.Problem(T.t("This archive has no Xbox 360 content package inside. Unpack it and pick the package itself."));
    }

    /**
     * Unpacks a content package inside the zip into dest: the first one `want` accepts (every package when it is
     * null). The zip is read front to back, so a package that is not wanted is passed over, not kept. Reports bytes
     * written against the package's size (or the zip's own size when the zip does not say). Throws Install.Problem
     * when there is no such package inside, or too little room.
     */
    static void unpack(Context c, Uri zip, File dest, long zipSize, Progress p, HeadTest want) throws Exception {
        boolean other = false;
        try (InputStream raw = c.getContentResolver().openInputStream(zip)) {
            if (raw == null) throw new Install.Problem(T.t("That file could not be opened. Pick it again."));
            ZipInputStream in = new ZipInputStream(new java.io.BufferedInputStream(raw, 1 << 16));
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (e.isDirectory()) continue;
                byte[] h = new byte[HEAD];
                int got = fill(in, h);
                if (got < HEAD || !isPackage(h)) continue;
                if (want != null && !want.test(h)) { other = true; continue; }
                long total = e.getSize() > 0 ? e.getSize() : Math.max(zipSize, 1);
                File dir = dest.getParentFile();
                if (dir != null) dir.mkdirs();
                long free = dir != null ? dir.getUsableSpace() : 0;
                if (free < total * 2 + (512L << 20))
                    throw new Install.Problem(T.t("Not enough free space to unpack the zip: it needs about ") + Games.size(total * 2 + (512L << 20)) + T.t(" free."));
                long done = 0;
                try (FileOutputStream out = new FileOutputStream(dest)) {
                    out.write(h, 0, got);
                    done += got;
                    byte[] buf = new byte[1 << 20];
                    long shown = 0, unsynced = 0;
                    for (int k; (k = in.read(buf)) > 0; ) {
                        if (p.cancelled()) throw new Install.Problem(T.t("Stopped. Your file is unchanged."));
                        out.write(buf, 0, k);
                        done += k;
                        if (done - shown > (8L << 20)) { shown = done; p.at(done, Math.max(total, done)); }
                        // To storage as it goes (PageCache: the low-memory killer, 2026-12-06).
                        if ((unsynced += k) >= org.emergencenative.host.PageCache.STEP) { org.emergencenative.host.PageCache.written(out); unsynced = 0; }
                    }
                    org.emergencenative.host.PageCache.written(out);
                }
                p.at(done, done);
                return;
            }
        }
        if (other) throw new Install.Problem(T.t("This zip holds other Xbox 360 content, not this add-on. Pick the zip or the package for this one."));
        throw new Install.Problem(T.t("This zip has no Xbox 360 content package inside. Unzip it and pick the package itself."));
    }
}
