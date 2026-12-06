// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import java.io.IOException;

/**
 * LZX as an XEX image's "normal" compression uses it (Gears of War 1's default.xex): one continuous bit stream
 * of 32 KB frames, realigned to 16 bits after each frame, no E8 translation; the window size comes from the
 * file's compression header. The decoder is the launcher's own (Ue3.java, the art reader), copied here with a
 * window size of the file's choosing, since the host is built without the launcher's classes.
 */
final class XexLzx {
    private XexLzx() {}

    private static final int[] EXTRA = new int[52], BASE = new int[51];
    static {
        for (int i = 0, j = 0; i < 52; i += 2) { EXTRA[i] = EXTRA[i + 1] = j; if (i != 0 && j < 17) j++; }
        for (int i = 0, j = 0; i < 51; i++) { BASE[i] = j; j += 1 << EXTRA[i]; }
    }

    /**
     * The first want bytes of the image (whole frames are decoded; the rest is cut off). total: the whole image's
     * size, so the last frame's length is known. window: the compression header's window size in bytes.
     */
    static byte[] decompress(byte[] data, int want, long total, int window) throws IOException {
        int bits = Integer.numberOfTrailingZeros(window);
        if (window != 1 << bits || bits < 15 || bits > 21) throw new IOException("lzx window " + window);
        Decoder lz = new Decoder(bits);
        byte[] out = new byte[((want + 0x7FFF) & ~0x7FFF) + 512];   // room for a match that runs past the last frame
        int o = 0, p = 0;
        while (o < want) {
            int frame = (int) Math.min(0x8000, total - o);
            if (frame <= 0 || p >= data.length) throw new IOException("lzx data ends early");
            o = lz.frame(data, p, data.length - p, frame, out, o);
            p = lz.aligned();
        }
        return java.util.Arrays.copyOf(out, want);
    }

    private static final class Decoder {
        private final int window, main;
        private final byte[] win;
        private final int[] mainLen, lenLen = new int[249];
        private int[] mainTab, lenTab, alTab;
        private int mainBits, lenBits, alBits;
        private int pos, r0 = 1, r1 = 1, r2 = 1, blockLeft, blockType, over;
        private boolean header;
        private byte[] d;
        private int p, end, n;
        private long buf;

        Decoder(int bits) {
            window = 1 << bits;
            // Position slots by window: 15 bits 30, 16 32, 17 34, 18 36, 19 38, 20 42, 21 50.
            int slots = bits == 20 ? 42 : bits == 21 ? 50 : bits * 2;
            main = 256 + slots * 8;
            win = new byte[window];
            mainLen = new int[main];
        }

        /** Where the next frame starts: the bit stream realigned to a whole 16-bit word. */
        int aligned() { return p - 2 * (n / 16); }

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

        int frame(byte[] data, int off, int len, int outSize, byte[] out, int o) throws IOException {
            d = data; p = off; end = off + len; n = 0; buf = 0;
            if (!header) {
                if (read(1) != 0) { read(16); read(16); }
                header = true;
            }
            final int mask = window - 1;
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
                        lens(mainLen, 256, main);
                        mainTab = build(mainLen, main); mainBits = built;
                        lens(lenLen, 0, 249);
                        lenTab = build(lenLen, 249); lenBits = built;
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
                    if ((run & 1) != 0 && blockLeft == 0) p++;   // a stored block is padded to a whole word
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
}
