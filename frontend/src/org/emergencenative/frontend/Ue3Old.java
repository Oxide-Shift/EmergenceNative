// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Bitmap;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Reads pictures out of the player's own Gears of War (2006) packages, on the device: an older Unreal Engine 3
 * layout than {@link Ue3} reads (package version 374). Differences: no depends offset and no guid-table fields
 * in the summary, chunks compressed with LZO1X instead of LZX (the block-size field repeats the tag; blocks are
 * 128 KB), export entries laid out differently, a texture's Format stored as a bare byte, BoolProperty 4 bytes,
 * and a mip whose bulk flag has 0x10 stored as its own LZO1X chunk. Tiling and DXT decoding are {@link Ue3}'s.
 *
 * Original implementation; the same logic as tools/gow1_textures.py and tools/lzo1x.py on the PC.
 */
final class Ue3Old {
    private static final int TAG = 0x9E2A83C1;

    // ------------------------------------------------------------------ LZO1X

    /** One LZO1X stream, decompressed to exactly outLen bytes (the public format; decompression only). */
    static byte[] lzo(byte[] s, int off, int len, int outLen) throws IOException {
        byte[] o = new byte[outLen];
        int op = 0, ip = off, end = off + len, t;
        try {
            t = s[ip] & 0xFF;
            int state;   // 0 literal run, 1 first after literals, 2 next (short literals then match), 3 match, 4 done
            if (t > 17) {
                ip++;
                t -= 17;
                if (t < 4) state = 2;
                else { System.arraycopy(s, ip, o, op, t); ip += t; op += t; state = 1; }
            } else state = 0;
            while (true) {
                switch (state) {
                    case 0:
                        t = s[ip++] & 0xFF;
                        if (t >= 16) { state = 3; break; }
                        if (t == 0) { while (s[ip] == 0) { t += 255; ip++; } t += 15 + (s[ip++] & 0xFF); }
                        System.arraycopy(s, ip, o, op, t + 3); ip += t + 3; op += t + 3;
                        state = 1;
                        break;
                    case 1:
                        t = s[ip++] & 0xFF;
                        if (t < 16) {
                            int m = op - (1 + 0x0800) - (t >> 2) - ((s[ip++] & 0xFF) << 2);
                            op = copy(o, op, m, 3);
                            state = 4;
                        } else state = 3;
                        break;
                    case 2:
                        System.arraycopy(s, ip, o, op, t); ip += t; op += t;
                        t = s[ip++] & 0xFF;
                        state = 3;
                        break;
                    case 3: {
                        int m;
                        if (t >= 64) {
                            m = op - 1 - ((t >> 2) & 7) - ((s[ip++] & 0xFF) << 3);
                            op = copy(o, op, m, (t >> 5) + 1);
                        } else if (t >= 32) {
                            t &= 31;
                            if (t == 0) { while (s[ip] == 0) { t += 255; ip++; } t += 31 + (s[ip++] & 0xFF); }
                            m = op - 1 - (((s[ip] & 0xFF) | (s[ip + 1] & 0xFF) << 8) >> 2);
                            ip += 2;
                            op = copy(o, op, m, t + 2);
                        } else if (t >= 16) {
                            m = op - ((t & 8) << 11);
                            t &= 7;
                            if (t == 0) { while (s[ip] == 0) { t += 255; ip++; } t += 7 + (s[ip++] & 0xFF); }
                            m -= ((s[ip] & 0xFF) | (s[ip + 1] & 0xFF) << 8) >> 2;
                            ip += 2;
                            if (m == op) {
                                if (op != outLen) throw new IOException("lzo size");
                                return o;
                            }
                            op = copy(o, op, m - 0x4000, t + 2);
                        } else {
                            m = op - 1 - (t >> 2) - ((s[ip++] & 0xFF) << 2);
                            op = copy(o, op, m, 2);
                        }
                        state = 4;
                        break;
                    }
                    default:
                        t = s[ip - 2] & 3;
                        if (t == 0) state = 0;
                        else { state = 2; }
                }
                if (ip > end) throw new IOException("lzo input");
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new IOException("lzo data");
        }
    }

    private static int copy(byte[] o, int op, int m, int n) throws IOException {
        if (m < 0) throw new IOException("lzo distance");
        for (int k = 0; k < n; k++) o[op++] = o[m + k];   // byte by byte: a match may overlap what it writes
        return op;
    }

    private static int be(byte[] b, int o) { return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | (b[o + 3] & 0xFF); }

    /** A compressed chunk: tag, block size (or the tag again: 128 KB), sizes, block table, LZO1X blocks. */
    private static byte[] chunk(byte[] src, int at, int max) throws IOException {
        if (at + 16 > max || be(src, at) != TAG) throw new IOException("chunk");
        int bsize = be(src, at + 4), usize = be(src, at + 12);
        if (bsize == TAG) bsize = 0x20000;
        if (bsize <= 0 || usize <= 0 || usize > (64 << 20)) throw new IOException("chunk sizes");
        int count = (usize + bsize - 1) / bsize, p = at + 16 + 8 * count, o = 0;
        byte[] out = new byte[usize];
        for (int i = 0; i < count; i++) {
            int c = be(src, at + 16 + 8 * i), u = be(src, at + 20 + 8 * i);
            if (c <= 0 || u <= 0 || p + c > max || o + u > usize) throw new IOException("block");
            System.arraycopy(lzo(src, p, c, u), 0, out, o, u);
            o += u; p += c;
        }
        return out;
    }

    private static byte[] chunk(RandomAccessFile f, long at) throws IOException {
        byte[] h = new byte[16];
        f.seek(at); f.readFully(h);
        int bsize = be(h, 4), usize = be(h, 12);
        if (bsize == TAG) bsize = 0x20000;
        if (be(h, 0) != TAG || bsize <= 0 || usize <= 0 || usize > (64 << 20)) throw new IOException("chunk");
        int count = (usize + bsize - 1) / bsize;
        byte[] table = new byte[8 * count];
        f.readFully(table);
        long total = 0;
        for (int i = 0; i < count; i++) total += be(table, 8 * i);
        if (total <= 0 || total > (64 << 20)) throw new IOException("chunk size");
        byte[] all = new byte[16 + table.length + (int) total];
        System.arraycopy(h, 0, all, 0, 16);
        System.arraycopy(table, 0, all, 16, table.length);
        f.readFully(all, 16 + table.length, (int) total);
        return chunk(all, 0, all.length);
    }

    // ------------------------------------------------------------------ Package

    private final RandomAccessFile f;
    private int[] cu, cs;
    private long[] co;
    private byte[] cached;
    private int cachedAt = -1;
    private String[] names, exName;
    private int[] exSize, exOff;
    private boolean[] exTexture;

    private Ue3Old(RandomAccessFile f) { this.f = f; }

    private byte[] read(int at, int len) throws IOException {
        if (len < 0 || len > (48 << 20)) throw new IOException("range");
        byte[] out = new byte[len];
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

    private int at(int pos) throws IOException { return be(read(pos, 4), 0); }

    private static Ue3Old open(RandomAccessFile f) throws IOException {
        Ue3Old u = new Ue3Old(f);
        byte[] h = new byte[(int) Math.min(f.length(), 1 << 16)];
        f.seek(0); f.readFully(h);
        if (be(h, 0) != TAG) throw new IOException("package");
        if ((be(h, 4) & 0xFFFF) > 400) throw new IOException("not the older layout");
        int o = 12, n = be(h, o);
        if (n < 0 || n > 256) throw new IOException("header");
        o += 4 + n;
        int nc = be(h, o + 4), no = be(h, o + 8), ec = be(h, o + 12), eo = be(h, o + 16), ic = be(h, o + 20), io = be(h, o + 24);
        o += 4 + 24 + 16;
        int gens = be(h, o);
        if (gens < 0 || gens > 64) throw new IOException("header");
        o += 4 + 12 * gens + 8;
        int count = be(h, o + 4);
        o += 8;
        if (count < 0 || o + 16 * count > h.length) throw new IOException("chunks");
        if (count > 0) {
            u.cu = new int[count]; u.cs = new int[count]; u.co = new long[count];
            for (int i = 0; i < count; i++) {
                u.cu[i] = be(h, o + 16 * i); u.cs[i] = be(h, o + 16 * i + 4); u.co[i] = be(h, o + 16 * i + 8) & 0xFFFFFFFFL;
            }
        }
        if (nc <= 0 || nc > 200000 || ec <= 0 || ec > 200000 || ic < 0 || ic > 200000) throw new IOException("tables");
        u.names = new String[nc];
        int p = no;
        for (int i = 0; i < nc; i++) {
            int ln = u.at(p);
            if (ln <= 0 || ln > 1024) throw new IOException("name");
            u.names[i] = new String(u.read(p + 4, ln - 1), StandardCharsets.ISO_8859_1);
            p += 4 + ln + 8;
        }
        String[] imports = new String[ic];
        p = io;
        for (int i = 0; i < ic; i++, p += 28) imports[i] = u.name(u.at(p + 20));
        u.exName = new String[ec]; u.exSize = new int[ec]; u.exOff = new int[ec]; u.exTexture = new boolean[ec];
        p = eo;
        for (int i = 0; i < ec; i++) {
            byte[] e = u.read(p, 44);
            int cls = be(e, 0), nm = be(e, 12), size = be(e, 32), off = be(e, 36), comps = be(e, 40);
            if (comps < 0 || comps > 4096) throw new IOException("export");
            int q = p + 44 + 12 * comps;
            int nets = u.at(q + 4);
            if (nets < 0 || nets > 4096) throw new IOException("export");
            u.exName[i] = u.name(nm); u.exSize[i] = size; u.exOff[i] = off;
            u.exTexture[i] = cls < 0 && -cls - 1 < ic && "Texture2D".equals(imports[-cls - 1]);
            p = q + 8 + 4 * nets + 16;
        }
        return u;
    }

    private String name(int i) throws IOException {
        if (i < 0 || i >= names.length) throw new IOException("name index");
        return names[i];
    }

    private Bitmap texture(String wanted) throws IOException {
        for (int e = 0; e < exName.length; e++) {
            if (!exTexture[e] || !exName[e].equals(wanted) || exSize[e] <= 0 || exSize[e] > (24 << 20)) continue;
            byte[] d = read(exOff[e], exSize[e]);
            int p = 4, format = -1;
            while (true) {
                String prop = name(be(d, p));
                if (prop.equals("None")) { p += 8; break; }
                String type = name(be(d, p + 8));
                int sz = be(d, p + 16), q = p + 24;
                if (sz < 0 || sz > d.length) throw new IOException("property");
                if (type.equals("ByteProperty")) {
                    if (prop.equals("Format")) format = sz == 8 ? -1 : d[q] & 0xFF;
                    p = q + sz;
                } else if (type.equals("BoolProperty")) p = q + 4;
                else p = q + sz;
            }
            int flags = be(d, p), disk = be(d, p + 8);
            p += 16 + ((flags & 0x21) == 0 ? disk : 0);
            int mips = be(d, p);
            p += 4;
            for (int m = 0; m < mips && m < 16; m++) {
                flags = be(d, p); disk = be(d, p + 8);
                p += 16;
                int start = -1;
                if ((flags & 0x21) == 0) { start = p; p += disk; }
                int w = be(d, p), h = be(d, p + 4);
                p += 8;
                if (start < 0) continue;                       // in a texture cache: not read here
                if (w < 4 || h < 4 || w > 2048 || h > 2048) return null;
                String fmt = format == 5 ? "PF_DXT1" : format == 7 ? "PF_DXT5" : null;
                if (fmt == null) return null;
                if ((flags & 0x90) != 0) {
                    byte[] raw = chunk(d, start, start + disk);
                    return Ue3.decode(raw, 0, raw.length, w, h, fmt);
                }
                return Ue3.decode(d, start, disk, w, h, fmt);
            }
        }
        return null;
    }

    /** Whether this package is the older layout this class reads (otherwise {@link Ue3} is the one to use). */
    static boolean older(File pkg) {
        try (RandomAccessFile f = new RandomAccessFile(pkg, "r")) {
            byte[] h = new byte[8];
            f.readFully(h);
            return be(h, 0) == TAG && (be(h, 4) & 0xFFFF) <= 400;
        } catch (IOException | RuntimeException e) { return false; }
    }

    /** Named textures from one package, as {@link Ue3#textures}: one bitmap or null per name; never throws. */
    static Bitmap[] textures(File pkg, String... wanted) {
        Bitmap[] out = new Bitmap[wanted.length];
        try (RandomAccessFile f = new RandomAccessFile(pkg, "r")) {
            if (f.length() < 64 || f.length() > (512L << 20)) return out;
            Ue3Old u = open(f);
            for (int i = 0; i < wanted.length; i++) {
                try { out[i] = u.texture(wanted[i]); }
                catch (IOException | RuntimeException e) { out[i] = null; }
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return out;
        }
        return out;
    }
}
