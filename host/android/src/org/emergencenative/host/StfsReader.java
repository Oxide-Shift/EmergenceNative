// Emergence Native - the game host. GPL-3.0-only.
//
// Reader for large Xbox 360 content packages (STFS containers: "LIVE", "PIRS", "CON "), read
// from a file a piece at a time. Stfs.java holds a whole package in memory, which is right for a
// save or a title update; downloadable content such as RAAM's Shadow is two gigabytes and has
// one more level of hash tables. Written from the public descriptions of the format (free60.org,
// the Xenia project's documentation of the layout); no code taken from either. Plain Java, no
// Android classes, so it can be run on a PC.

package org.emergencenative.host;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class StfsReader implements Closeable {
    private static final int BLOCK = 0x1000;
    private static final int PER_TABLE = 170;             // data blocks one hash table covers
    private static final int PER_LEVEL1 = 170 * 170;      // and one table of the next level
    private static final long PER_LEVEL2 = 170L * 170 * 170;

    /** One file of the package. */
    public static final class Entry {
        public final String path;   // '/' between folders
        public final long size;
        final int startBlock;

        Entry(String path, long size, int startBlock) {
            this.path = path;
            this.size = size;
            this.startBlock = startBlock;
        }
    }

    /** Told how many bytes have been written; returns false to stop. */
    public interface Progress {
        boolean wrote(int bytes);
    }

    private final FileChannel file;
    private final long fileSize;
    private final byte[] header;
    private final long base;          // file offset of block space
    private final int totalBlocks;
    private final byte[] table = new byte[BLOCK];
    private long tableAt = -1;

    public StfsReader(FileChannel file) throws IOException {
        this.file = file;
        fileSize = file.size();
        if (fileSize < 0xB000) {
            throw new IOException("too small to be a package");
        }
        header = new byte[0x971A];
        read(0, header, 0, header.length);
        String magic = new String(header, 0, 4, StandardCharsets.ISO_8859_1);
        if (!magic.equals("LIVE") && !magic.equals("PIRS") && !magic.equals("CON ")) {
            throw new IOException("not a content package");
        }
        int headerSize = be32(header, 0x340);
        if (headerSize <= 0 || headerSize > 0x100000) {
            throw new IOException("package header size " + headerSize);
        }
        base = (headerSize + 0xFFFL) & ~0xFFFL;
        if ((header[0x379] & 0xFF) != 0x24) {
            throw new IOException("not an STFS volume");
        }
        if ((header[0x37B] & 1) == 0) {
            // Writable packages keep two copies of every hash table; content sold for download
            // is the read-only kind. Saves and title updates go through Stfs.java.
            throw new IOException("a writable package; only read-only content packages are read here");
        }
        totalBlocks = be32(header, 0x395);
        if (totalBlocks <= 0 || totalBlocks >= PER_LEVEL2) {
            throw new IOException("package of " + totalBlocks + " blocks");
        }
    }

    public int titleId() {
        return be32(header, 0x360);
    }

    public int contentType() {
        return be32(header, 0x344);
    }

    /** The 20 bytes that name the package (hash of its metadata), as upper-case hex. */
    public String contentId() {
        StringBuilder s = new StringBuilder(40);
        for (int i = 0; i < 20; ++i) {
            s.append(String.format("%02X", header[0x32C + i]));
        }
        return s.toString();
    }

    /** The English display name as stored: 128 big-endian UTF-16 units (256 bytes), zero padded. */
    public byte[] displayName() {
        byte[] name = new byte[256];
        System.arraycopy(header, 0x411, name, 0, 256);
        return name;
    }

    /** The English description. */
    public String description() {
        return text(0xD11);
    }

    public String displayNameText() {
        return text(0x411);
    }

    private String text(int at) {
        int end = at;
        while (end < at + 256 && (header[end] != 0 || header[end + 1] != 0)) {
            end += 2;
        }
        return new String(header, at, end - at, StandardCharsets.UTF_16BE);
    }

    /** The package's picture (a PNG), or an empty array. */
    public byte[] thumbnail() {
        int size = be32(header, 0x1712);
        if (size <= 0 || size > 0x4000 || 0x171A + size > header.length) {
            return new byte[0];
        }
        byte[] png = new byte[size];
        System.arraycopy(header, 0x171A, png, 0, size);
        return png;
    }

    /** The OR of the license bits of the license entries that carry flags (16 entries at 0x22C). */
    public int licenseMask() {
        int mask = 0;
        for (int i = 0; i < 16; ++i) {
            int at = 0x22C + i * 16;
            if (be32(header, at + 12) != 0) {
                mask |= be32(header, at + 8);
            }
        }
        return mask;
    }

    /** Every file of the package, in the order of its file table. */
    public List<Entry> files() throws IOException {
        int tableBlocks = (header[0x37C] & 0xFF) | ((header[0x37D] & 0xFF) << 8);
        int block = (header[0x37E] & 0xFF) | ((header[0x37F] & 0xFF) << 8) | ((header[0x380] & 0xFF) << 16);
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Integer> parents = new ArrayList<Integer>();
        ArrayList<long[]> infos = new ArrayList<long[]>();  // directory flag, start block, size
        byte[] buffer = new byte[BLOCK];
        boolean end = false;
        for (int n = 0; n < tableBlocks && !end; ++n) {
            read(offsetOf(block), buffer, 0, BLOCK);
            for (int entry = 0; entry < BLOCK; entry += 0x40) {
                if (buffer[entry] == 0) {
                    end = true;
                    break;
                }
                int flags = buffer[entry + 0x28] & 0xFF;
                int length = Math.min(flags & 0x3F, 0x28);
                names.add(new String(buffer, entry, length, StandardCharsets.ISO_8859_1));
                parents.add(((buffer[entry + 0x32] & 0xFF) << 8) | (buffer[entry + 0x33] & 0xFF));
                long start = (buffer[entry + 0x2F] & 0xFF) | ((buffer[entry + 0x30] & 0xFF) << 8)
                    | ((buffer[entry + 0x31] & 0xFF) << 16);
                infos.add(new long[] {flags & 0x80, start, be32(buffer, entry + 0x34) & 0xFFFFFFFFL});
            }
            if (!end && n + 1 < tableBlocks) {
                block = nextBlock(block);
            }
        }
        ArrayList<Entry> out = new ArrayList<Entry>();
        for (int i = 0; i < names.size(); ++i) {
            if (infos.get(i)[0] != 0) {
                continue;  // a folder: it appears through the paths of its files
            }
            String path = names.get(i);
            int parent = parents.get(i);
            for (int depth = 0; parent != 0xFFFF && parent < names.size() && depth < 12; ++depth) {
                path = names.get(parent) + "/" + path;
                parent = parents.get(parent);
            }
            if (path.contains("..") || path.contains("\\") || path.startsWith("/") || path.indexOf(':') >= 0
                    || path.indexOf('\0') >= 0) {
                throw new IOException("unsafe name in package");
            }
            long size = infos.get(i)[2];
            if (size > fileSize) {
                throw new IOException("file size " + size);
            }
            out.add(new Entry(path, size, (int) infos.get(i)[1]));
        }
        return out;
    }

    /** Writes one file's contents; false when the progress callback asked to stop. */
    public boolean extract(Entry entry, OutputStream out, Progress progress) throws IOException {
        byte[] buffer = new byte[BLOCK];
        int block = entry.startBlock;
        for (long done = 0; done < entry.size; done += BLOCK) {
            int part = (int) Math.min(BLOCK, entry.size - done);
            read(offsetOf(block), buffer, 0, part);
            out.write(buffer, 0, part);
            if (progress != null && !progress.wrote(part)) {
                return false;
            }
            if (done + BLOCK < entry.size) {
                block = nextBlock(block);
            }
        }
        return true;
    }

    // Data block number to file offset. Hash tables sit between the data blocks: one before every
    // 170 blocks, one more before every 170*170, and a single top one once there are that many.
    private long offsetOf(int block) throws IOException {
        if (block < 0 || block >= totalBlocks) {
            throw new IOException("block " + block + " outside the package");
        }
        long physical = block + (block / PER_TABLE + 1);
        if (block >= PER_TABLE) {
            physical += block / PER_LEVEL1 + 1;
        }
        if (block >= PER_LEVEL1) {
            physical += 1;
        }
        long offset = base + (physical << 12);
        if (offset + BLOCK > fileSize + BLOCK - 1) {
            throw new IOException("block " + block + " beyond the end of the package");
        }
        return offset;
    }

    // The block that follows in a file's chain, from the hash table entry of this block.
    private int nextBlock(int block) throws IOException {
        long tableBlock = 0;
        if (block >= PER_TABLE) {
            tableBlock = (long) (block / PER_TABLE) * 0xAB + block / PER_LEVEL1 + 1;
            if (block >= PER_LEVEL1) {
                tableBlock += 1;
            }
        }
        long at = base + (tableBlock << 12);
        if (at != tableAt) {
            read(at, table, 0, BLOCK);
            tableAt = at;
        }
        int entry = (block % PER_TABLE) * 0x18;
        return ((table[entry + 0x15] & 0xFF) << 16) | ((table[entry + 0x16] & 0xFF) << 8) | (table[entry + 0x17] & 0xFF);
    }

    private void read(long at, byte[] into, int offset, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(into, offset, length);
        long position = at;
        while (buffer.hasRemaining()) {
            int got = file.read(buffer, position);
            if (got <= 0) {
                throw new IOException("the package ends early (at " + position + ")");
            }
            position += got;
        }
    }

    private static int be32(byte[] b, int at) {
        return ((b[at] & 0xFF) << 24) | ((b[at + 1] & 0xFF) << 16) | ((b[at + 2] & 0xFF) << 8) | (b[at + 3] & 0xFF);
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}
