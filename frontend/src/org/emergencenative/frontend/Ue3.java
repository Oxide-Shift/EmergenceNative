// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Bitmap;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Reads pictures out of the player's own Xbox 360 Unreal Engine 3 packages, on the device.
 *
 * Just what the artwork needs: the package's chunk table, name/import/export tables, a Texture2D's largest
 * inline mip, the console's block tiling and byte order, DXT1/DXT5, and the LZX decompression the console
 * uses (the public format of cabinet files, in XMemCompress framing). Only the chunks a picture lives in are
 * decompressed, so a 40 MB package costs a few megabytes of memory.
 *
 * Original implementation; the same logic as tools/gow3-art on the PC, which was checked on a full game.
 */
final class Ue3 {
    private static final int TAG = 0x9E2A83C1;

    // ------------------------------------------------------------------ LZX

    private static final int[] EXTRA = new int[52], BASE = new int[51];
    static {
        for (int i = 0, j = 0; i < 52; i += 2) { EXTRA[i] = EXTRA[i + 1] = j; if (i != 0 && j < 17) j++; }
        for (int i = 0, j = 0; i < 51; i++) { BASE[i] = j; j += 1 << EXTRA[i]; }
    }

    private static final class Lzx {
        private static final int WINDOW = 1 << 17, MAIN = 256 + 34 * 8, SECOND = 249;
        private final byte[] win = new byte[WINDOW];
        private final int[] mainLen = new int[MAIN], lenLen = new int[SECOND];
        private int[] mainTab, lenTab, alTab;
        private int mainBits, lenBits, alBits;
        private int pos, r0 = 1, r1 = 1, r2 = 1, blockLeft, blockType, over;
        private boolean header;

        // Bits of the current frame: 16-bit little-endian words, most significant bit first.
        private byte[] d;
        private int p, end, n;
        private long buf;

        private void ensure(int k) {
            while (n < k) {
                int w = p + 1 < end ? (d[p] & 0xFF) | (d[p + 1] & 0xFF) << 8 : p < end ? d[p] & 0xFF : 0;
                p += 2;
                buf = buf << 16 | w;
                n += 16;
            }
        }
        private int read(int k) {
            if (k == 0) return 0;
            ensure(k);
            int v = (int) (buf >>> (n - k)) & ((1 << k) - 1);
            n -= k; buf &= (1L << n) - 1;
            return v;
        }
        private int sym(int[] tab, int bits) throws IOException {
            if (tab == null) throw new IOException("lzx tree");
            ensure(bits);
            int e = tab[(int) (buf >>> (n - bits)) & ((1 << bits) - 1)];
            if ((e & 31) == 0) throw new IOException("lzx code");
            n -= e & 31; buf &= (1L << n) - 1;
            return e >>> 5;
        }

        /** Canonical Huffman table; returns its width in bits through {@link #built}. */
        private int built;
        private int[] build(int[] lens, int count) throws IOException {
            int max = 0;
            for (int i = 0; i < count; i++) max = Math.max(max, lens[i]);
            built = max;
            if (max == 0) return null;
            int[] tab = new int[1 << max];
            int code = 0;
            for (int ln = 1; ln <= max; ln++) {
                for (int s = 0; s < count; s++) {
                    if (lens[s] != ln) continue;
                    int lo = code << (max - ln), span = 1 << (max - ln);
                    if (lo + span > tab.length) throw new IOException("lzx lengths");
                    java.util.Arrays.fill(tab, lo, lo + span, s << 5 | ln);
                    code++;
                }
                code <<= 1;
            }
            return tab;
        }

        private void lens(int[] lens, int first, int last) throws IOException {
            int[] pre = new int[20];
            for (int i = 0; i < 20; i++) pre[i] = read(4);
            int[] tab = build(pre, 20);
            int bits = built;
            for (int x = first; x < last; ) {
                int z = sym(tab, bits);
                if (z == 17 || z == 18) {
                    int k = Math.min(z == 17 ? read(4) + 4 : read(5) + 20, last - x);
                    java.util.Arrays.fill(lens, x, x + k, 0);
                    x += k;
                } else if (z == 19) {
                    int k = Math.min(read(1) + 4, last - x);
                    int v = Math.floorMod(lens[x] - sym(tab, bits), 17);
                    java.util.Arrays.fill(lens, x, x + k, v);
                    x += k;
                } else {
                    lens[x] = Math.floorMod(lens[x] - z, 17);
                    x++;
                }
            }
        }

        /** One frame of up to 32 KB of output. Returns the new write position in out. */
        int frame(byte[] data, int off, int len, int outSize, byte[] out, int o) throws IOException {
            d = data; p = off; end = off + len; n = 0; buf = 0;
            if (!header) {
                if (read(1) != 0) { read(16); read(16); }
                header = true;
            }
            final int mask = WINDOW - 1;
            int left = outSize - over;
            over = 0;
            while (left > 0) {
                if (blockLeft == 0) {
                    blockType = read(3);
                    blockLeft = read(16) << 8 | read(8);
                    if (blockLeft == 0 || p > end + 64) throw new IOException("lzx block");
                    if (blockType == 2) {
                        int[] al = new int[8];
                        for (int i = 0; i < 8; i++) al[i] = read(3);
                        alTab = build(al, 8); alBits = built;
                    }
                    if (blockType == 1 || blockType == 2) {
                        lens(mainLen, 0, 256);
                        lens(mainLen, 256, MAIN);
                        mainTab = build(mainLen, MAIN); mainBits = built;
                        lens(lenLen, 0, SECOND);
                        lenTab = build(lenLen, SECOND); lenBits = built;
                    } else if (blockType == 3) {
                        if (n == 0) ensure(16);
                        n = 0; buf = 0;
                        if (p + 12 > end) throw new IOException("lzx stored");
                        r0 = le(d, p); r1 = le(d, p + 4); r2 = le(d, p + 8);
                        p += 12;
                    } else throw new IOException("lzx type");
                }
                int run = Math.min(blockLeft, left);
                blockLeft -= run;
                left -= run;
                if (blockType == 3) {
                    if (p + run > end || o + run > out.length) throw new IOException("lzx stored");
                    for (int i = 0; i < run; i++) { byte b = d[p++]; win[pos] = b; pos = (pos + 1) & mask; out[o++] = b; }
                    continue;
                }
                boolean aligned = blockType == 2;
                while (run > 0) {
                    int m = sym(mainTab, mainBits);
                    if (m < 256) {
                        if (o >= out.length) throw new IOException("lzx output");
                        win[pos] = (byte) m; pos = (pos + 1) & mask; out[o++] = (byte) m;
                        run--;
                        continue;
                    }
                    m -= 256;
                    int mlen = m & 7;
                    if (mlen == 7) mlen += sym(lenTab, lenBits);
                    mlen += 2;
                    int slot = m >> 3, dist;
                    if (slot > 2) {
                        int ex = EXTRA[slot];
                        if (!aligned) dist = slot != 3 ? BASE[slot] - 2 + read(ex) : 1;
                        else if (ex > 3) { dist = BASE[slot] - 2 + (read(ex - 3) << 3); dist += sym(alTab, alBits); }
                        else if (ex == 3) dist = BASE[slot] - 2 + sym(alTab, alBits);
                        else if (ex > 0) dist = BASE[slot] - 2 + read(ex);
                        else dist = 1;
                        r2 = r1; r1 = r0; r0 = dist;
                    } else if (slot == 0) dist = r0;
                    else if (slot == 1) { dist = r1; r1 = r0; r0 = dist; }
                    else { dist = r2; r2 = r0; r0 = dist; }
                    run -= mlen;
                    if (o + mlen > out.length) throw new IOException("lzx output");
                    int src = (pos - dist) & mask;
                    for (int i = 0; i < mlen; i++) {
                        byte b = win[src]; win[pos] = b; out[o++] = b;
                        pos = (pos + 1) & mask; src = (src + 1) & mask;
                    }
                }
                if (run < 0) { blockLeft += run; left += run; }   // a match ran into the next frame
            }
            over = -left;
            return o;
        }
    }

    private static int le(byte[] b, int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24; }
    private static int be(byte[] b, int o) { return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | (b[o + 3] & 0xFF); }

    /** One XMemCompress stream: frames, each with a two- or five-byte size prefix. */
    private static byte[] xmem(byte[] c, int off, int len, int outSize) throws IOException {
        Lzx lz = new Lzx();
        byte[] out = new byte[outSize];
        int o = 0, p = off, end = off + len;
        while (o < outSize && p + 2 <= end) {
            int usize = 0x8000, csize;
            if ((c[p] & 0xFF) == 0xFF) {
                if (p + 5 > end) break;
                usize = (c[p + 1] & 0xFF) << 8 | (c[p + 2] & 0xFF);
                csize = (c[p + 3] & 0xFF) << 8 | (c[p + 4] & 0xFF);
                p += 5;
            } else {
                csize = (c[p] & 0xFF) << 8 | (c[p + 1] & 0xFF);
                p += 2;
            }
            if (csize == 0 || p + csize > end) break;
            o = lz.frame(c, p, csize, usize, out, o);
            p += csize;
        }
        if (o != outSize) throw new IOException("lzx size");
        return out;
    }

    /** A compressed chunk in the file: tag, block size, sizes, block table, blocks. */
    private static byte[] chunk(RandomAccessFile f, long at) throws IOException {
        byte[] h = new byte[16];
        f.seek(at); f.readFully(h);
        int bsize = be(h, 4), usize = be(h, 12);
        if (be(h, 0) != TAG || bsize <= 0 || usize <= 0 || usize > (64 << 20)) throw new IOException("chunk");
        int count = (usize + bsize - 1) / bsize;
        byte[] table = new byte[8 * count];
        f.readFully(table);
        byte[] out = new byte[usize];
        int o = 0;
        for (int i = 0; i < count; i++) {
            int c = be(table, 8 * i), u = be(table, 8 * i + 4);
            if (c <= 0 || c > (1 << 20) || u <= 0 || o + u > usize) throw new IOException("block");
            byte[] in = new byte[c];
            f.readFully(in);
            System.arraycopy(xmem(in, 0, c, u), 0, out, o, u);
            o += u;
        }
        return out;
    }

    // ------------------------------------------------------------------ Package

    private final RandomAccessFile f;
    private int[] cu, cs;          // each chunk's place and size in the uncompressed package
    private long[] co;             // and where it sits in the file
    private byte[] whole;          // a fully compressed package, inflated (small ones only)
    private byte[] cached;
    private int cachedAt = -1;
    private String[] names;
    private String[] exName;
    private int[] exSize, exOff;
    private boolean[] exTexture;

    private Ue3(RandomAccessFile f) { this.f = f; }

    /** Bytes of the uncompressed package. */
    private byte[] read(int at, int len) throws IOException {
        if (len < 0 || len > (48 << 20)) throw new IOException("range");
        byte[] out = new byte[len];
        if (whole != null) {
            if (at < 0 || at + len > whole.length) throw new IOException("range");
            System.arraycopy(whole, at, out, 0, len);
            return out;
        }
        int done = 0;
        if (cu == null || at < cu[0]) {
            int n = cu == null ? len : Math.min(len, cu[0] - at);
            f.seek(at); f.readFully(out, 0, n);
            done = n;
        }
        while (done < len) {
            int pos = at + done, k = -1;
            for (int i = 0; i < cu.length; i++) if (pos >= cu[i] && pos < cu[i] + cs[i]) { k = i; break; }
            if (k < 0) throw new IOException("range");
            if (cachedAt != k) { cached = chunk(f, co[k]); cachedAt = k; }
            int n = Math.min(len - done, cu[k] + cs[k] - pos);
            System.arraycopy(cached, pos - cu[k], out, done, n);
            done += n;
        }
        return out;
    }

    private static Ue3 open(RandomAccessFile f) throws IOException {
        Ue3 u = new Ue3(f);
        byte[] h = new byte[(int) Math.min(f.length(), 1 << 16)];
        f.seek(0); f.readFully(h);
        if (be(h, 0) != TAG) throw new IOException("package");
        if (be(h, 4) == 0x20000) {
            if (be(h, 12) > (48 << 20)) throw new IOException("package size");
            u.whole = chunk(f, 0);
            h = u.whole;
        }
        int o = 12;
        int n = be(h, o);
        if (n < 0 || n > 256) throw new IOException("header");
        o += 4 + n + 4;
        int nc = be(h, o), no = be(h, o + 4), ec = be(h, o + 8), eo = be(h, o + 12), ic = be(h, o + 16), io = be(h, o + 20), dep = be(h, o + 24);
        if (u.whole == null) {
            int q = o + 28 + 16 + 16;
            int gens = be(h, q);
            if (gens < 0 || gens > 64) throw new IOException("header");
            q += 4 + 12 * gens + 8 + 4;
            int count = be(h, q);
            q += 4;
            if (count < 0 || q + 16 * count > h.length) throw new IOException("chunks");
            if (count > 0) {
                u.cu = new int[count]; u.cs = new int[count]; u.co = new long[count];
                for (int i = 0; i < count; i++) {
                    u.cu[i] = be(h, q + 16 * i); u.cs[i] = be(h, q + 16 * i + 4); u.co[i] = be(h, q + 16 * i + 8) & 0xFFFFFFFFL;
                }
            }
        }
        if (nc <= 0 || nc > 200000 || ec <= 0 || ec > 200000 || ic < 0 || ic > 200000 || no <= 0 || dep <= no) throw new IOException("tables");
        byte[] t = u.read(no, dep - no);
        u.names = new String[nc];
        int p = 0;
        for (int i = 0; i < nc; i++) {
            int ln = be(t, p);
            if (ln <= 0 || ln > 1024) throw new IOException("name");
            u.names[i] = new String(t, p + 4, ln - 1, StandardCharsets.ISO_8859_1);
            p += 4 + ln + 8;
        }
        String[] imports = new String[ic];
        p = io - no;
        for (int i = 0; i < ic; i++, p += 28) imports[i] = u.name(be(t, p + 20));
        u.exName = new String[ec]; u.exSize = new int[ec]; u.exOff = new int[ec]; u.exTexture = new boolean[ec];
        p = eo - no;
        for (int i = 0; i < ec; i++) {
            int cls = be(t, p), nm = be(t, p + 12), size = be(t, p + 32), off = be(t, p + 36), cnt = be(t, p + 44);
            if (cnt < 0 || cnt > 4096) throw new IOException("export");
            u.exName[i] = u.name(nm); u.exSize[i] = size; u.exOff[i] = off;
            u.exTexture[i] = cls < 0 && -cls - 1 < ic && "Texture2D".equals(imports[-cls - 1]);
            p += 48 + 4 * cnt + 20;
        }
        return u;
    }

    private String name(int i) throws IOException {
        if (i < 0 || i >= names.length) throw new IOException("name index");
        return names[i];
    }

    /** The named texture's largest mip as a bitmap, or null when it is not here or not a kind this reads. */
    private Bitmap texture(String wanted) throws IOException {
        for (int e = 0; e < exName.length; e++) {
            if (!exTexture[e] || !exName[e].equals(wanted) || exSize[e] <= 0 || exSize[e] > (24 << 20)) continue;
            byte[] d = read(exOff[e], exSize[e]);
            int p = 4, w = 0, h = 0;
            String format = null;
            while (true) {
                String prop = name(be(d, p));
                if (prop.equals("None")) { p += 8; break; }
                String type = name(be(d, p + 8));
                int sz = be(d, p + 16), q = p + 24;
                if (sz < 0 || sz > d.length) throw new IOException("property");
                if (type.equals("ByteProperty")) {
                    if (prop.equals("Format") && sz == 8) format = name(be(d, q + 8));
                    p = q + 8 + sz;
                } else if (type.equals("StructProperty")) p = q + 8 + sz;
                else if (type.equals("BoolProperty")) p = q + 1;
                else p = q + sz;
            }
            int flags = be(d, p), disk = be(d, p + 8);
            p += 16 + ((flags & 0x21) == 0 ? disk : 0);
            int mips = be(d, p);
            p += 4;
            for (int m = 0; m < mips && m < 16; m++) {
                flags = be(d, p); disk = be(d, p + 8);
                p += 16;
                int at = -1;
                if ((flags & 0x21) == 0) { at = p; p += disk; }
                w = be(d, p); h = be(d, p + 4);
                p += 8;
                if (at < 0 || (flags & 0x80) != 0) continue;   // in a texture cache or compressed again: not read here
                if (w < 4 || h < 4 || w > 2048 || h > 2048) return null;
                return decode(d, at, disk, w, h, format);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ Pixels

    /** Where block (x, y) of a tiled console texture is stored. */
    private static int tiled(int x, int y, int width, int bpb) {
        int aw = (width + 31) & ~31;
        int lb = (bpb / 4) + ((bpb / 2) >> (bpb / 4));
        int macro = ((x >> 5) + (y >> 5) * (aw >> 5)) << (lb + 7);
        int micro = ((x & 7) + ((y & 6) << 2)) << lb;
        int off = macro + ((micro & ~15) << 1) + (micro & 15) + ((y & 8) << (3 + lb)) + ((y & 1) << 4);
        return (((off & ~511) << 3) + ((off & 448) << 2) + (off & 63) + ((y & 16) << 7)
                + (((((y & 8) >> 2) + (x >> 3)) & 3) << 6)) >> lb;
    }

    private static int c565(int v) {
        return ((v >> 11) * 255 / 31) << 16 | (((v >> 5) & 63) * 255 / 63) << 8 | ((v & 31) * 255 / 31);
    }
    private static int blend(int a, int b, int wa, int wb, int div) {
        int r = (((a >> 16) & 255) * wa + ((b >> 16) & 255) * wb) / div;
        int g = (((a >> 8) & 255) * wa + ((b >> 8) & 255) * wb) / div;
        int bl = ((a & 255) * wa + (b & 255) * wb) / div;
        return r << 16 | g << 8 | bl;
    }

    static Bitmap decode(byte[] d, int at, int len, int w, int h, String format) {
        boolean dxt1 = "PF_DXT1".equals(format);
        if (!dxt1 && !"PF_DXT5".equals(format)) return null;
        int size = dxt1 ? 8 : 16, bw = ((w + 127) & ~127) / 4;
        int[] px = new int[w * h], pal = new int[4], al = new int[8];
        for (int by = 0; by < (h + 3) / 4; by++) {
            for (int bx = 0; bx < (w + 3) / 4; bx++) {
                int s = at + tiled(bx, by, bw, size) * size;
                if (s < at || s + size > at + len) continue;
                int c = s;
                long abits = 0;
                if (!dxt1) {
                    // Every 16-bit word is stored high byte first.
                    int a0 = d[s + 1] & 0xFF, a1 = d[s] & 0xFF;
                    abits = (d[s + 3] & 0xFFL) | (d[s + 2] & 0xFFL) << 8 | (d[s + 5] & 0xFFL) << 16 | (d[s + 4] & 0xFFL) << 24
                            | (d[s + 7] & 0xFFL) << 32 | (d[s + 6] & 0xFFL) << 40;
                    al[0] = a0; al[1] = a1;
                    if (a0 > a1) for (int i = 1; i < 7; i++) al[i + 1] = ((7 - i) * a0 + i * a1) / 7;
                    else { for (int i = 1; i < 5; i++) al[i + 1] = ((5 - i) * a0 + i * a1) / 5; al[6] = 0; al[7] = 255; }
                    c = s + 8;
                }
                int c0 = (d[c] & 0xFF) << 8 | (d[c + 1] & 0xFF), c1 = (d[c + 2] & 0xFF) << 8 | (d[c + 3] & 0xFF);
                int bits = (d[c + 5] & 0xFF) | (d[c + 4] & 0xFF) << 8 | (d[c + 7] & 0xFF) << 16 | (d[c + 6] & 0xFF) << 24;
                pal[0] = c565(c0); pal[1] = c565(c1);
                boolean four = !dxt1 || c0 > c1;
                pal[2] = four ? blend(pal[0], pal[1], 2, 1, 3) : blend(pal[0], pal[1], 1, 1, 2);
                pal[3] = four ? blend(pal[0], pal[1], 1, 2, 3) : 0;
                for (int k = 0; k < 16; k++) {
                    int x = bx * 4 + (k & 3), y = by * 4 + (k >> 2);
                    if (x >= w || y >= h) continue;
                    int idx = (bits >>> (2 * k)) & 3;
                    int a = dxt1 ? (!four && idx == 3 ? 0 : 255) : al[(int) (abits >>> (3 * k)) & 7];
                    px[y * w + x] = a << 24 | pal[idx];
                }
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /**
     * Named textures from one package. Returns as many bitmaps as names; an entry is null when that texture
     * could not be read. Never throws: a file that is not what it should be simply yields nothing.
     */
    static Bitmap[] textures(File pkg, String... wanted) {
        Bitmap[] out = new Bitmap[wanted.length];
        try (RandomAccessFile f = new RandomAccessFile(pkg, "r")) {
            if (f.length() < 64 || f.length() > (512L << 20)) return out;
            Ue3 u = open(f);
            for (int i = 0; i < wanted.length; i++) {
                try { out[i] = u.texture(wanted[i]); }
                catch (IOException | RuntimeException e) { out[i] = null; }
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return out;
        }
        return out;
    }

    private Ue3() { f = null; }
}
