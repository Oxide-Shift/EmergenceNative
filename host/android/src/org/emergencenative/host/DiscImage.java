// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * An Xbox 360 disc image (.iso) read in place, so the player can choose the image they already have instead of
 * extracting it first. The game's files sit in an XDVDFS file system: a full image made from a disc carries it
 * at a fixed offset (the game partition), a trimmed image ("xiso") at the start. Every file is listed with its
 * path and size, and opened as a stream straight out of the image. Nothing is written to the image.
 *
 * XDVDFS: 2048-byte sectors; the volume descriptor is sector 32 of the partition, starting and ending with
 * "MICROSOFT*XBOX*MEDIA", and names the root directory's sector and size. A directory is a table of entries,
 * each a node of a binary tree (left and right child offsets in 4-byte units), with its start sector, size,
 * attributes (0x10 = directory) and name. Entries never cross a sector; unused space is 0xFF.
 */
public final class DiscImage implements Closeable {
    private static final int SECTOR = 2048;
    private static final byte[] MAGIC = "MICROSOFT*XBOX*MEDIA".getBytes(StandardCharsets.US_ASCII);
    /** Where the file system starts: a trimmed image, then the game partition of each disc format (XGD2, XGD3, XGD1). */
    private static final long[] PARTITIONS = {0L, 0xFD90000L, 0x2080000L, 0x18300000L};

    /** One file inside the image. */
    public static final class File_ {
        public final String path;
        public final long size, offset;
        File_(String path, long size, long offset) { this.path = path; this.size = size; this.offset = offset; }
    }

    private final Closeable owner;
    private final FileChannel ch;
    private final long base;

    /** The image's descriptor, for dropping what the read-ahead has read from memory (PageCache). */
    private final java.io.FileDescriptor fd;

    private DiscImage(Closeable owner, FileChannel ch, java.io.FileDescriptor fd) throws IOException {
        this.owner = owner;
        this.ch = ch;
        this.fd = fd;
        long found = -1;
        for (long p : PARTITIONS) if (magicAt(p + 32L * SECTOR)) { found = p; break; }
        if (found < 0) { close(); throw new IOException("not an Xbox disc image"); }
        base = found;
    }

    /** A disc image chosen with the system's file picker (a document address), or a file: address. */
    public static DiscImage open(ContentResolver resolver, Uri uri) throws IOException {
        if ("file".equals(uri.getScheme())) return open(new File(uri.getPath()));
        ParcelFileDescriptor fd;
        try { fd = resolver.openFileDescriptor(uri, "r"); }
        catch (SecurityException e) { throw new IOException("the disc image may no longer be read", e); }
        if (fd == null) throw new IOException("the disc image could not be opened");
        FileInputStream in = new FileInputStream(fd.getFileDescriptor());
        Closeable both = () -> { try { in.close(); } finally { fd.close(); } };
        return new DiscImage(both, in.getChannel(), fd.getFileDescriptor());
    }

    /** A disc image on a path (tools, tests, a file: address). */
    public static DiscImage open(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        return new DiscImage(in, in.getChannel(), in.getFD());
    }

    /**
     * The size of the game's executable (the shallowest default.xex) inside an image, or -1 when the file is not
     * an Xbox disc image. Which game it is follows from the size. The launcher's file finder calls this by name.
     */
    public static long xexSize(File file) {
        try (DiscImage img = open(file)) {
            File_ best = null;
            for (File_ f : img.list()) {
                String n = f.path.substring(f.path.lastIndexOf('/') + 1);
                if (n.equalsIgnoreCase("default.xex") && (best == null || depth(f.path) < depth(best.path))) best = f;
            }
            return best == null ? -1 : best.size;
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    /**
     * The first bytes (up to n) of the game's executable (the shallowest default.xex) inside an image, or null when
     * the file is not an Xbox disc image. Its header says which disc version (pressing) this is: the launcher's file
     * finder reads the media ID from it, by name, so a player with two discs can be asked which one to use.
     */
    public static byte[] xexHead(File file, int n) {
        try (DiscImage img = open(file)) {
            File_ best = null;
            for (File_ f : img.list()) {
                String name = f.path.substring(f.path.lastIndexOf('/') + 1);
                if (name.equalsIgnoreCase("default.xex") && (best == null || depth(f.path) < depth(best.path))) best = f;
            }
            if (best == null) return null;
            int len = (int) Math.min(n, best.size);
            ByteBuffer b = img.read(best.offset, len);
            byte[] out = new byte[b.remaining()];
            b.get(out);
            return out;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static int depth(String p) { int n = 0; for (int i = 0; i < p.length(); i++) if (p.charAt(i) == '/') n++; return n; }

    /**
     * True when the address the player chose is a single file rather than a folder (the picker's document form,
     * "document/<id>", or a file: address of a file). The caller then reads it as a disc image.
     */
    public static boolean isFile(Uri uri) {
        if ("file".equals(uri.getScheme())) return new File(uri.getPath()).isFile();
        List<String> parts = uri.getPathSegments();
        return !parts.isEmpty() && "document".equals(parts.get(0));
    }

    /** Every file in the image, with '/' between folders. */
    public List<File_> list() throws IOException {
        ByteBuffer vd = read(base + 32L * SECTOR, SECTOR);
        long rootSector = vd.getInt(20) & 0xFFFFFFFFL, rootSize = vd.getInt(24) & 0xFFFFFFFFL;
        List<File_> out = new ArrayList<>();
        dir(rootSector, rootSize, "", out, 0);
        // In the order they lie in the image, so an install reads it front to back instead of jumping about by name:
        // the storage's read-ahead then does its job (a microSD card above all).
        out.sort((x, y) -> Long.compare(x.offset, y.offset));
        return out;
    }

    private void dir(long sector, long size, String prefix, List<File_> out, int depth) throws IOException {
        if (size == 0 || depth > 16) return;
        if (size > 64L << 20) throw new IOException("a folder table in the disc image is damaged");
        ByteBuffer t = read(base + sector * SECTOR, (int) size);
        walk(t, 0, prefix, out, depth, 0);
    }

    private void walk(ByteBuffer t, int at, String prefix, List<File_> out, int depth, int guard) throws IOException {
        if (guard > 100000 || at < 0 || at + 14 > t.limit()) return;
        int left = t.getShort(at) & 0xFFFF, right = t.getShort(at + 2) & 0xFFFF;
        if (left == 0xFFFF && right == 0xFFFF) return;   // padding: an empty folder
        long start = t.getInt(at + 4) & 0xFFFFFFFFL, size = t.getInt(at + 8) & 0xFFFFFFFFL;
        int attr = t.get(at + 12) & 0xFF, len = t.get(at + 13) & 0xFF;
        if (at + 14 + len > t.limit()) return;
        byte[] nb = new byte[len];
        for (int i = 0; i < len; i++) nb[i] = t.get(at + 14 + i);
        String name = new String(nb, StandardCharsets.ISO_8859_1);
        if (left != 0) walk(t, left * 4, prefix, out, depth, guard + 1);
        if (!name.isEmpty() && name.indexOf('/') < 0 && !name.equals(".") && !name.equals("..")) {
            if ((attr & 0x10) != 0) dir(start, size, prefix + name + "/", out, depth + 1);
            else out.add(new File_(prefix + name, size, base + start * SECTOR));
        }
        if (right != 0) walk(t, right * 4, prefix, out, depth, guard + 1);
    }

    /** Files at least this big are read ahead on their own thread while the caller writes. */
    private static final long AHEAD_FROM = 16L << 20;
    private static final int CHUNK = 4 << 20, CHUNKS = 3;

    /**
     * One file's bytes, straight from the image. Several may be open at once. A big file is read ahead in 4 MB
     * pieces on a second thread, so reading the image and writing the copy happen at the same time instead of in
     * turn (an install's copy was one, then the other).
     */
    public InputStream open(final File_ f) {
        if (f.size >= AHEAD_FROM) return new Ahead(f);
        return plain(f);
    }

    private final class Ahead extends InputStream {
        private final java.util.concurrent.ArrayBlockingQueue<Object> full = new java.util.concurrent.ArrayBlockingQueue<>(CHUNKS + 1);
        private final java.util.concurrent.ArrayBlockingQueue<byte[]> empty = new java.util.concurrent.ArrayBlockingQueue<>(CHUNKS);
        private final Thread reader;
        private volatile boolean closed;
        private byte[] cur; private int curLen, curPos;
        private boolean ended;

        Ahead(final File_ f) {
            for (int i = 0; i < CHUNKS; i++) empty.add(new byte[CHUNK]);
            reader = new Thread(() -> {
                long pos = 0;
                try {
                    while (!closed && pos < f.size) {
                        byte[] b = empty.take();
                        int n = (int) Math.min(CHUNK, f.size - pos), got = 0;
                        ByteBuffer bb = ByteBuffer.wrap(b, 0, n);
                        while (bb.hasRemaining()) {
                            int k = ch.read(bb, f.offset + pos + bb.position());
                            if (k <= 0) throw new IOException("the disc image ends early: it may be incomplete");
                        }
                        got = n;
                        PageCache.read(fd, f.offset + pos, got);   // copied once, never read again
                        pos += got;
                        full.put(new Object[]{b, got});
                    }
                    full.put(Boolean.TRUE);   // the end
                } catch (InterruptedException e) {
                    // closed early
                } catch (IOException | RuntimeException e) {
                    try { full.put(e); } catch (InterruptedException ignored) {}
                }
            }, "disc-read-ahead");
            reader.setDaemon(true);
            reader.start();
        }

        private boolean next() throws IOException {
            if (ended) return false;
            if (cur != null) { empty.offer(cur); cur = null; }
            Object o;
            try { o = full.take(); } catch (InterruptedException e) { throw new java.io.InterruptedIOException(); }
            if (o instanceof IOException) throw (IOException) o;
            if (o instanceof RuntimeException) throw (RuntimeException) o;
            if (o == Boolean.TRUE) { ended = true; return false; }
            Object[] piece = (Object[]) o;
            cur = (byte[]) piece[0]; curLen = (Integer) piece[1]; curPos = 0;
            return true;
        }

        @Override public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) <= 0 ? -1 : b[0] & 0xFF;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) return 0;
            while (cur == null || curPos >= curLen) if (!next()) return -1;
            int n = Math.min(len, curLen - curPos);
            System.arraycopy(cur, curPos, b, off, n);
            curPos += n;
            return n;
        }

        @Override public void close() {
            closed = true;
            reader.interrupt();
        }
    }

    private InputStream plain(final File_ f) {
        return new InputStream() {
            private long pos;
            @Override public int read() throws IOException {
                byte[] b = new byte[1];
                return read(b, 0, 1) <= 0 ? -1 : b[0] & 0xFF;
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (pos >= f.size) return -1;
                int n = (int) Math.min(len, f.size - pos);
                int got = ch.read(ByteBuffer.wrap(b, off, n), f.offset + pos);
                if (got <= 0) throw new IOException("the disc image ends early: it may be incomplete");
                pos += got;
                return got;
            }
            @Override public long skip(long n) { long k = Math.max(0, Math.min(n, f.size - pos)); pos += k; return k; }
            @Override public int available() { return (int) Math.min(Integer.MAX_VALUE, f.size - pos); }
        };
    }

    private boolean magicAt(long at) throws IOException {
        if (at + SECTOR > ch.size()) return false;
        ByteBuffer b = read(at, SECTOR);
        for (int i = 0; i < MAGIC.length; i++) if (b.get(i) != MAGIC[i] || b.get(0x7EC + i) != MAGIC[i]) return false;
        return true;
    }

    private ByteBuffer read(long at, int n) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) {
            int got = ch.read(b, at + b.position());
            if (got <= 0) throw new IOException("the disc image ends early: it may be incomplete");
        }
        b.flip();
        return b;
    }

    @Override public void close() throws IOException { owner.close(); }
}
