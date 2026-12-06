// Emergence Native - the game host. GPL-3.0-only.
//
// Reader for Xbox 360 save packages (STFS containers: files that start with "CON ", "LIVE" or
// "PIRS"). A save copied off a console or downloaded from a save site is one such file; the game
// keeps its saves as plain folders. This unpacks a package held in memory. Written from the
// public descriptions of the format (free60.org, the Xenia project's documentation of the
// layout); no code taken from either. Plain Java, no Android classes, so it can be run on a PC.

package org.emergencenative.host;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Stfs {
    private static final int BLOCK = 0x1000;
    private static final int BLOCKS_PER_TABLE = 170;        // data blocks one hash table covers
    private static final int BLOCKS_PER_LEVEL1 = 170 * 170;  // and one table of the next level

    private final byte[] data;
    private final int base;             // file offset of block space
    private final int tablesPerGroup;   // 1 in read-only packages, 2 (one active) in writable ones
    private final boolean rootSecond;   // which copy of the top hash table is the active one
    private final int totalBlocks;

    /** True when the bytes begin like a package. */
    public static boolean isPackage(byte[] bytes) {
        if (bytes == null || bytes.length < 0x971A) {
            return false;
        }
        String magic = new String(bytes, 0, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
        return magic.equals("CON ") || magic.equals("LIVE") || magic.equals("PIRS");
    }

    private Stfs(byte[] bytes) throws IOException {
        data = bytes;
        int headerSize = be32(0x340);
        if (headerSize <= 0 || headerSize > 0x100000) {
            throw new IOException("package header size " + headerSize);
        }
        base = (headerSize + 0xFFF) & ~0xFFF;
        if (u8(0x379) != 0x24) {
            throw new IOException("not an STFS volume");
        }
        int flags = u8(0x37B);
        tablesPerGroup = (flags & 1) != 0 ? 1 : 2;
        rootSecond = (flags & 2) != 0;
        totalBlocks = be32(0x395);
        if (totalBlocks < 0 || totalBlocks >= BLOCKS_PER_LEVEL1) {
            throw new IOException("package of " + totalBlocks + " blocks is larger than a save");
        }
    }

    /** The package's title id (which game it belongs to). */
    public static int titleId(byte[] bytes) {
        return ((bytes[0x360] & 0xFF) << 24) | ((bytes[0x361] & 0xFF) << 16) | ((bytes[0x362] & 0xFF) << 8)
            | (bytes[0x363] & 0xFF);
    }

    /** The display name as stored: 128 big-endian UTF-16 units (256 bytes), zero padded. */
    public static byte[] displayName(byte[] bytes) {
        byte[] name = new byte[256];
        System.arraycopy(bytes, 0x411, name, 0, 256);
        return name;
    }

    /** Every file of the package: path with '/' between folders, and contents. */
    public static Map<String, byte[]> unpack(byte[] bytes) throws IOException {
        Stfs stfs = new Stfs(bytes);
        return stfs.files();
    }

    private Map<String, byte[]> files() throws IOException {
        int tableBlocks = u8(0x37C) | (u8(0x37D) << 8);
        int block = le24(0x37E);
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Integer> parents = new ArrayList<Integer>();
        ArrayList<int[]> infos = new ArrayList<int[]>();  // directory flag, start block, size
        boolean end = false;
        for (int n = 0; n < tableBlocks && !end; ++n) {
            int at = offsetOf(block);
            for (int e = 0; e < BLOCK / 0x40; ++e) {
                int entry = at + e * 0x40;
                if (u8(entry) == 0) {
                    end = true;
                    break;
                }
                int flags = u8(entry + 0x28);
                int length = Math.min(flags & 0x3F, 0x28);
                names.add(new String(data, entry, length, java.nio.charset.StandardCharsets.ISO_8859_1));
                parents.add((short) ((u8(entry + 0x32) << 8) | u8(entry + 0x33)) & 0xFFFF);
                infos.add(new int[] {flags & 0x80, le24(entry + 0x2F), be32(entry + 0x34)});
            }
            block = nextBlock(block);
        }
        LinkedHashMap<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        for (int i = 0; i < names.size(); ++i) {
            if (infos.get(i)[0] != 0) {
                continue;  // a folder: it appears through the paths of its files
            }
            String path = names.get(i);
            int parent = parents.get(i);
            for (int depth = 0; parent != 0xFFFF && parent < names.size() && depth < 8; ++depth) {
                path = names.get(parent) + "/" + path;
                parent = parents.get(parent);
            }
            if (path.contains("..") || path.contains("\\") || path.startsWith("/")) {
                throw new IOException("unsafe name in package");
            }
            int size = infos.get(i)[2];
            if (size < 0 || size > data.length) {
                throw new IOException("file size " + size);
            }
            byte[] content = new byte[size];
            int from = infos.get(i)[1];
            for (int done = 0; done < size; done += BLOCK) {
                System.arraycopy(data, offsetOf(from), content, done, Math.min(BLOCK, size - done));
                if (done + BLOCK < size) {
                    from = nextBlock(from);
                }
            }
            out.put(path, content);
        }
        return out;
    }

    // Data block number to file offset: hash tables sit between the data blocks, one group of
    // them before every 170 blocks and another before every 170*170.
    private int offsetOf(int block) throws IOException {
        if (block < 0 || block >= totalBlocks) {
            throw new IOException("block " + block + " outside the package");
        }
        int physical = block + ((block + BLOCKS_PER_TABLE) / BLOCKS_PER_TABLE) * tablesPerGroup;
        if (block >= BLOCKS_PER_TABLE) {
            physical += ((block + BLOCKS_PER_LEVEL1) / BLOCKS_PER_LEVEL1) * tablesPerGroup;
        }
        long offset = base + ((long) physical << 12);
        if (offset + BLOCK > data.length) {
            throw new IOException("block " + block + " beyond the end of the package");
        }
        return (int) offset;
    }

    // The block that follows in a file's chain, from the hash table entry of this block.
    private int nextBlock(int block) throws IOException {
        int step = tablesPerGroup == 1 ? 0xAB : 0xAC;  // physical blocks from one level 0 table to the next
        int group = block / BLOCKS_PER_TABLE;
        boolean second;
        long table;
        if (totalBlocks <= BLOCKS_PER_TABLE) {
            // One table for the whole package; the volume descriptor says which copy is active.
            table = base;
            second = rootSecond;
        } else {
            // The level 1 table (after the first group of data) says which copy of this group's
            // level 0 table is active.
            long level1 = base + ((long) step << 12) + (rootSecond && tablesPerGroup == 2 ? BLOCK : 0);
            int entry = (int) level1 + group * 0x18;
            if (entry + 0x18 > data.length) {
                throw new IOException("hash table beyond the end of the package");
            }
            second = (u8(entry + 0x14) & 0x40) != 0;
            int tableBlock = group == 0 ? 0 : group * step + tablesPerGroup;
            table = base + ((long) tableBlock << 12);
        }
        if (second && tablesPerGroup == 2) {
            table += BLOCK;
        }
        int entry = (int) table + (block % BLOCKS_PER_TABLE) * 0x18;
        if (entry + 0x18 > data.length) {
            throw new IOException("hash table beyond the end of the package");
        }
        return (u8(entry + 0x15) << 16) | (u8(entry + 0x16) << 8) | u8(entry + 0x17);
    }

    private int u8(int at) {
        return data[at] & 0xFF;
    }

    private int be32(int at) {
        return (u8(at) << 24) | (u8(at + 1) << 16) | (u8(at + 2) << 8) | u8(at + 3);
    }

    private int le24(int at) {
        return u8(at) | (u8(at + 1) << 8) | (u8(at + 2) << 16);
    }

    /** PC check: java org.emergencenative.host.Stfs <package> prints the files and their sizes and CRC-32. */
    public static void main(String[] args) throws IOException {
        byte[] bytes = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0]));
        System.out.println("package: " + isPackage(bytes) + ", title " + Integer.toHexString(titleId(bytes)).toUpperCase());
        for (Map.Entry<String, byte[]> file : unpack(bytes).entrySet()) {
            java.util.zip.CRC32 crc = new java.util.zip.CRC32();
            crc.update(file.getValue());
            System.out.println(file.getKey() + " " + file.getValue().length + " " + Long.toHexString(crc.getValue()));
        }
    }
}
