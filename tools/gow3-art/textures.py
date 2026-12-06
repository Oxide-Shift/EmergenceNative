"""Lists and exports textures from the owner's own Xbox 360 Unreal Engine 3 packages (research tool, PC side).

    tools\\py.cmd tools\\gow3-art\\textures.py list   <package.xxx> [name pattern]
    tools\\py.cmd tools\\gow3-art\\textures.py export <package.xxx> <name pattern> <out folder>

Reads a package (fully compressed or with compressed chunks), finds Texture2D exports, takes the largest
mip (inline, or from the .tfc texture cache next to the package), undoes the console's tiling and byte order,
decodes DXT1/DXT5/A8R8G8B8 and writes PNG. Output is the owner's game artwork: keep it under private\\work,
never in the repository, an APK or a release.
"""
import os
import re
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ue3x  # noqa: E402

TAG = 0x9E2A83C1


def chunked(raw, at):
    """A compressed chunk: tag, block size, sizes, block table, blocks."""
    tag, bsize, csize, usize = struct.unpack_from(">IIII", raw, at)
    if tag != TAG:
        raise ValueError("no chunk at %#x" % at)
    count = (usize + bsize - 1) // bsize
    p = at + 16 + 8 * count
    out = bytearray()
    for i in range(count):
        c, u = struct.unpack_from(">II", raw, at + 16 + 8 * i)
        out += ue3x.xmem(raw[p:p + c], u)
        p += c
    return bytes(out)


class Package:
    def __init__(self, path):
        self.path = path
        with open(path, "rb") as f:
            raw = f.read()
        if struct.unpack_from(">I", raw, 4)[0] == 0x20000:
            self.d = chunked(raw, 0)
        else:
            self.d = self._inflate(raw)
        d = self.d
        o = 12
        n = struct.unpack_from(">i", d, o)[0]
        o += 4 + n + 4
        nc, no, ec, eo, ic, io = struct.unpack_from(">6I", d, o)
        self.names = []
        p = no
        for _ in range(nc):
            ln = struct.unpack_from(">i", d, p)[0]
            self.names.append(d[p + 4:p + 4 + ln - 1].decode("latin-1"))
            p += 4 + ln + 8
        self.imports = []
        p = io
        for _ in range(ic):
            self.imports.append(self.names[struct.unpack_from(">I", d, p + 20)[0]])
            p += 28
        self.exports = []
        p = eo
        for _ in range(ec):
            cls, sup, outer, nm, num, arch = struct.unpack_from(">iiiIIi", d, p)
            size, off, eflags, cnt = struct.unpack_from(">IIII", d, p + 32)
            cname = self.imports[-cls - 1] if cls < 0 else "?"
            self.exports.append((self.names[nm], cname, outer, size, off))
            p += 48 + 4 * cnt + 20

    @staticmethod
    def _inflate(raw):
        o = 12
        n = struct.unpack_from(">i", raw, o)[0]
        o += 4 + n + 4 + 24 + 4 + 16 + 16   # flags, six counts/offsets, depends, four guid-table ints, guid
        gens = struct.unpack_from(">I", raw, o)[0]
        o += 4 + 12 * gens + 8              # generations, engine and cooker versions
        cflags, count = struct.unpack_from(">II", raw, o)
        o += 8
        if count == 0:
            return raw
        chunks = [struct.unpack_from(">IIII", raw, o + 16 * i) for i in range(count)]
        total = max(u + s for u, s, _, _ in chunks)
        out = bytearray(total)
        out[:chunks[0][0]] = raw[:chunks[0][0]]
        for uoff, usize, coff, csize in chunks:
            out[uoff:uoff + usize] = chunked(raw, coff)
        return bytes(out)

    def texture(self, export):
        """Properties and the mip list of a Texture2D export."""
        name, cname, outer, size, off = export
        d, names = self.d, self.names
        p = off + 4
        props = {}
        while True:
            nm = struct.unpack_from(">I", d, p)[0]
            if names[nm] == "None":
                p += 8
                break
            tn, _, sz, _ = struct.unpack_from(">IIII", d, p + 8)
            t = names[tn]
            q = p + 24
            if t == "ByteProperty":
                props[names[nm]] = names[struct.unpack_from(">I", d, q + 8)[0]] if sz == 8 else d[q + 8]
                p = q + 8 + sz
            elif t == "StructProperty":
                p = q + 8 + sz
            elif t == "BoolProperty":
                props[names[nm]] = d[q]
                p = q + 1
            else:
                if t == "IntProperty":
                    props[names[nm]] = struct.unpack_from(">i", d, q)[0]
                elif t == "NameProperty":
                    props[names[nm]] = names[struct.unpack_from(">I", d, q)[0]]
                p = q + sz
        flags, count, disk, where = struct.unpack_from(">IIII", d, p)   # source art: never present when cooked
        p += 16 + (disk if not flags & 0x21 else 0)
        mips = []
        for _ in range(struct.unpack_from(">I", d, p)[0] if True else 0):
            pass
        nm = struct.unpack_from(">I", d, p)[0]
        p += 4
        for _ in range(nm):
            flags, count, disk, where = struct.unpack_from(">IIII", d, p)
            p += 16
            inline = None
            if not flags & 0x21:   # not in a separate file, not unused
                inline = p
                p += disk
            w, h = struct.unpack_from(">II", d, p)
            p += 8
            mips.append({"flags": flags, "count": count, "disk": disk, "where": where, "inline": inline, "w": w, "h": h})
        return props, mips

    def pixels(self, props, mip):
        """The mip's stored bytes, decompressed if needed."""
        if mip["flags"] & 0x20:
            return None
        if mip["inline"] is not None:
            raw = self.d[mip["inline"]:mip["inline"] + mip["disk"]]
            return chunked(raw, 0) if mip["flags"] & 0x80 else raw
        cache = props.get("TextureFileCacheName", "Textures")
        path = os.path.join(os.path.dirname(self.path), cache + ".tfc")
        with open(path, "rb") as f:
            f.seek(mip["where"])
            raw = f.read(mip["disk"])
        return chunked(raw, 0) if mip["flags"] & 0x80 else raw


def tiled(x, y, width, bpb):
    aw = (width + 31) & ~31
    lb = (bpb // 4) + ((bpb // 2) >> (bpb // 4))
    macro = ((x >> 5) + (y >> 5) * (aw >> 5)) << (lb + 7)
    micro = ((x & 7) + ((y & 6) << 2)) << lb
    off = macro + ((micro & ~15) << 1) + (micro & 15) + ((y & 8) << (3 + lb)) + ((y & 1) << 4)
    return (((off & ~511) << 3) + ((off & 448) << 2) + (off & 63) + ((y & 16) << 7)
            + (((((y & 8) >> 2) + (x >> 3)) & 3) << 6)) >> lb


def c565(v):
    return ((v >> 11) * 255 // 31, ((v >> 5) & 63) * 255 // 63, (v & 31) * 255 // 31)


def decode(data, w, h, fmt):
    """RGBA bytes of a w x h texture. Storage is padded to 128-pixel tiles; the picture is the top-left part."""
    sw, sh = (w + 127) & ~127, (h + 127) & ~127
    img = bytearray(w * h * 4)
    if fmt == "PF_A8R8G8B8":
        for y in range(h):
            for x in range(w):
                s = tiled(x, y, sw, 4) * 4
                a, r, g, b = data[s:s + 4]
                img[(y * w + x) * 4:(y * w + x) * 4 + 4] = bytes((r, g, b, a))
        return bytes(img)
    size = 8 if fmt == "PF_DXT1" else 16
    bw = sw // 4
    for by in range((h + 3) // 4):
        for bx in range((w + 3) // 4):
            s = tiled(bx, by, bw, size) * size
            blk = bytearray(data[s:s + size])
            if len(blk) < size:
                continue
            for i in range(0, size, 2):
                blk[i], blk[i + 1] = blk[i + 1], blk[i]
            al = None
            if size == 16:
                a0, a1 = blk[0], blk[1]
                if fmt == "PF_DXT5":
                    abits = int.from_bytes(blk[2:8], "little")
                    if a0 > a1:
                        tab = [a0, a1] + [((7 - i) * a0 + i * a1) // 7 for i in range(1, 7)]
                    else:
                        tab = [a0, a1] + [((5 - i) * a0 + i * a1) // 5 for i in range(1, 5)] + [0, 255]
                    al = [tab[(abits >> (3 * k)) & 7] for k in range(16)]
                else:   # DXT3: explicit 4-bit alpha
                    abits = int.from_bytes(blk[0:8], "little")
                    al = [((abits >> (4 * k)) & 15) * 17 for k in range(16)]
                blk = blk[8:]
            c0, c1 = struct.unpack_from("<HH", blk, 0)
            p0, p1 = c565(c0), c565(c1)
            if size == 16 or c0 > c1:
                pal = [p0, p1, tuple((2 * a + b) // 3 for a, b in zip(p0, p1)), tuple((a + 2 * b) // 3 for a, b in zip(p0, p1))]
                clear = -1
            else:
                pal = [p0, p1, tuple((a + b) // 2 for a, b in zip(p0, p1)), (0, 0, 0)]
                clear = 3
            cbits = struct.unpack_from("<I", blk, 4)[0]
            for k in range(16):
                x, y = bx * 4 + (k & 3), by * 4 + (k >> 2)
                if x >= w or y >= h:
                    continue
                idx = (cbits >> (2 * k)) & 3
                r, g, b = pal[idx]
                a = al[k] if al else (0 if idx == clear else 255)
                o = (y * w + x) * 4
                img[o:o + 4] = bytes((r, g, b, a))
    return bytes(img)


def png(path, w, h, rgba):
    rows = bytearray()
    for y in range(h):
        rows += b"\x00" + rgba[y * w * 4:(y + 1) * w * 4]

    def chunk(t, b):
        return struct.pack(">I", len(b)) + t + b + struct.pack(">I", zlib.crc32(t + b))
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + chunk(b"IEND", b""))


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    pkg = Package(sys.argv[2])
    pat = re.compile(sys.argv[3], re.I) if len(sys.argv) > 3 else None
    for e in pkg.exports:
        if e[1] != "Texture2D" or (pat and not pat.search(e[0])):
            continue
        try:
            props, mips = pkg.texture(e)
        except Exception as ex:
            print(e[0], "unreadable:", ex)
            continue
        top = next((m for m in mips if not m["flags"] & 0x20), None)
        print("%-44s %s %sx%s mips %d top %sx%s flags %#x cache %s" % (
            e[0], props.get("Format"), props.get("SizeX"), props.get("SizeY"), len(mips),
            top and top["w"], top and top["h"], top["flags"] if top else 0, props.get("TextureFileCacheName", "-")))
        if sys.argv[1] == "export" and top:
            try:
                data = pkg.pixels(props, top)
                out = os.path.join(sys.argv[4], e[0] + ".png")
                png(out, top["w"], top["h"], decode(data, top["w"], top["h"], props.get("Format")))
            except Exception as ex:
                print("   export failed:", type(ex).__name__, ex)
    return 0


if __name__ == "__main__":
    sys.exit(main())
