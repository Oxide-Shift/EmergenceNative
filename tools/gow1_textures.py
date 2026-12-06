"""Lists and exports textures from the owner's own Gears of War (2006) packages (research tool, PC side).

    tools\\py.cmd tools\\gow1_textures.py list   <package.xxx> [name pattern]
    tools\\py.cmd tools\\gow1_textures.py export <package.xxx> <name pattern> <out folder>
    tools\\py.cmd tools\\gow1_textures.py names  <package.xxx> [pattern]
    tools\\py.cmd tools\\gow1_textures.py sweep  <CookedXenon folder> <out.tsv> [min bytes]   all packages, biggest first

The Gears 3 reader (tools\\gow3-art\\textures.py) does not open Gears of War's packages: they are an older
Unreal Engine 3 format (package version 374, licensee 0) whose summary has no depends offset and no
guid-table fields, and whose export entries are laid out differently. This file reads that older layout and
reuses the Gears 3 tool's decompression, detiling and PNG code unchanged (imported, not edited).
Output is the owner's game artwork: keep it under private\\work, never in the repository, an APK or a release.
"""
import os
import re
import struct
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "gow3-art"))
import textures as g3  # noqa: E402

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lzo1x  # noqa: E402

decode, png = g3.decode, g3.png

# This version stores the format as a bare byte: EPixelFormat order.
PIXEL_FORMATS = {2: "PF_A8R8G8B8", 3: "PF_G8", 5: "PF_DXT1", 6: "PF_DXT3", 7: "PF_DXT5"}


def chunked(raw, at):
    """A compressed chunk in this package version: tag, a second tag where later versions keep the block
    size (blocks are 128 KB), compressed and uncompressed sizes, block table, LZO1X blocks."""
    tag, bsize, csize, usize = struct.unpack_from(">IIII", raw, at)
    if tag != g3.TAG:
        raise ValueError("no chunk at %#x" % at)
    if bsize == g3.TAG:
        bsize = 0x20000
    count = (usize + bsize - 1) // bsize
    p = at + 16 + 8 * count
    out = bytearray()
    for i in range(count):
        c, u = struct.unpack_from(">II", raw, at + 16 + 8 * i)
        out += lzo1x.decompress(raw[p:p + c], u)
        p += c
    return bytes(out)


class Package:
    def __init__(self, path, lazy=False):
        """lazy=True decompresses only the chunks that ensure() asks for (the tables at first),
        for sweeps over many packages."""
        self.path = path
        with open(path, "rb") as f:
            raw = f.read()
        if struct.unpack_from(">I", raw, 0)[0] != g3.TAG:
            raise ValueError("not a package")
        v = struct.unpack_from(">I", raw, 4)[0]
        self.version, self.licensee = v & 0xFFFF, v >> 16      # Gears of War: 374, 0
        o = 12
        n = struct.unpack_from(">i", raw, o)[0]
        o += 4 + n
        self.flags = struct.unpack_from(">I", raw, o)[0]
        nc, no, ec, eo, ic, io = struct.unpack_from(">6I", raw, o + 4)
        o += 4 + 24 + 16                                  # flags, six counts/offsets, guid
        gens = struct.unpack_from(">I", raw, o)[0]
        o += 4 + 12 * gens + 8                            # generations, engine and cooker versions
        cflags, count = struct.unpack_from(">II", raw, o)
        o += 8
        self._raw, self._pending = raw, []
        if count:
            chunks = [struct.unpack_from(">IIII", raw, o + 16 * i) for i in range(count)]
            total = max(u + s for u, s, _, _ in chunks)
            out = bytearray(total)
            out[:chunks[0][0]] = raw[:chunks[0][0]]
            if lazy:
                self._pending = list(chunks)   # decompressed on demand by ensure()
            else:
                for uoff, usize, coff, csize in chunks:
                    out[uoff:uoff + usize] = chunked(raw, coff)
            raw = out
        self.d = d = raw
        # The tables lie after the summary, in order names, imports, exports (here, at least).
        self.ensure(0, max(no, io, eo) + 128 * ec + 0x4000)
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
            size, off, comps = struct.unpack_from(">III", d, p + 32)
            q = p + 44 + 12 * comps
            eflags, nets = struct.unpack_from(">II", d, q)
            p = q + 8 + 4 * nets + 16                     # export flags, net object counts, package guid
            cname = self.imports[-cls - 1] if cls < 0 else "?"
            self.exports.append((self.names[nm], cname, outer, size, off))

    def ensure(self, start, end):
        """Decompress every still-pending chunk that overlaps [start, end)."""
        keep = []
        for chunk in self._pending:
            uoff, usize, coff, _ = chunk
            if uoff < end and start < uoff + usize:
                self.d[uoff:uoff + usize] = chunked(self._raw, coff)
            else:
                keep.append(chunk)
        self._pending = keep

    def texture_props(self, export):
        """Only the properties of a Texture2D export (SizeX, SizeY, Format...), reading little of it."""
        name, cname, outer, size, off = export
        self.ensure(off, off + min(size, 2048))
        d, names = self.d, self.names
        p = off + 4
        props = {}
        while p < off + size:
            nm = struct.unpack_from(">I", d, p)[0]
            if names[nm] == "None":
                break
            tn, _, sz, _ = struct.unpack_from(">IIII", d, p + 8)
            t, q = names[tn], p + 24
            if t == "ByteProperty":
                props[names[nm]] = names[struct.unpack_from(">I", d, q)[0]] if sz == 8 else d[q]
                p = q + sz
            elif t == "BoolProperty":
                p = q + 4
            else:
                if t == "IntProperty":
                    props[names[nm]] = struct.unpack_from(">i", d, q)[0]
                elif t == "NameProperty":
                    props[names[nm]] = names[struct.unpack_from(">I", d, q)[0]]
                p = q + sz
        if isinstance(props.get("Format"), int):
            props["Format"] = PIXEL_FORMATS.get(props["Format"], props["Format"])
        return props

    def texture(self, export):
        """Properties and the mip list of a Texture2D export. In this version a ByteProperty holds one byte
        (no enum name before it) and a BoolProperty holds a 4-byte value."""
        name, cname, outer, size, off = export
        self.ensure(off, off + size)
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
                props[names[nm]] = names[struct.unpack_from(">I", d, q)[0]] if sz == 8 else d[q]
                p = q + sz
            elif t == "BoolProperty":
                props[names[nm]] = struct.unpack_from(">I", d, q)[0]
                p = q + 4
            else:
                if t == "IntProperty":
                    props[names[nm]] = struct.unpack_from(">i", d, q)[0]
                elif t == "NameProperty":
                    props[names[nm]] = names[struct.unpack_from(">I", d, q)[0]]
                p = q + sz
        if isinstance(props.get("Format"), int):
            props["Format"] = PIXEL_FORMATS.get(props["Format"], props["Format"])
        flags, count, disk, where = struct.unpack_from(">IIII", d, p)   # source art: never present when cooked
        p += 16 + (disk if not flags & 0x21 else 0)
        mips = []
        nm = struct.unpack_from(">I", d, p)[0]
        p += 4
        for _ in range(nm):
            flags, count, disk, where = struct.unpack_from(">IIII", d, p)
            p += 16
            inline = None
            if not flags & 0x21:
                inline = p
                p += disk
            w, h = struct.unpack_from(">II", d, p)
            p += 8
            mips.append({"flags": flags, "count": count, "disk": disk, "where": where, "inline": inline, "w": w, "h": h})
        return props, mips

    def pixels(self, props, mip):
        """The mip's stored bytes (as the Gears 3 reader, with this version's chunk format)."""
        if mip["flags"] & 0x20:
            return None
        if mip["inline"] is not None:
            raw = self.d[mip["inline"]:mip["inline"] + mip["disk"]]
        else:
            cache = props.get("TextureFileCacheName", "Textures")
            with open(os.path.join(os.path.dirname(self.path), cache + ".tfc"), "rb") as f:
                f.seek(mip["where"])
                raw = f.read(mip["disk"])
        return chunked(raw, 0) if mip["flags"] & 0x90 else raw   # 0x10: stored as an LZO1X chunk


def sweep_one(args):
    """Texture2D exports of one package with at least min_bytes of serialized data: one row each."""
    path, min_bytes = args
    rows = []
    try:
        pkg = Package(path, lazy=True)
        for e in pkg.exports:
            if e[1] != "Texture2D" or e[3] < min_bytes:
                continue
            try:
                props = pkg.texture_props(e)
            except Exception as ex:   # one odd export must not lose the package
                props = {"error": type(ex).__name__}
            rows.append((e[0], os.path.basename(path), props.get("SizeX", 0), props.get("SizeY", 0),
                         props.get("Format", "?"), e[3], props.get("TextureFileCacheName", "inline")))
    except Exception as ex:
        rows.append(("<package unreadable: %s>" % type(ex).__name__, os.path.basename(path), 0, 0, "", 0, ""))
    return rows


def sweep(folder, out_path, min_bytes):
    import concurrent.futures
    paths = sorted(os.path.join(folder, n) for n in os.listdir(folder) if n.lower().endswith(".xxx"))
    rows = []
    with concurrent.futures.ProcessPoolExecutor(max_workers=max(1, (os.cpu_count() or 2) - 2)) as pool:
        for i, part in enumerate(pool.map(sweep_one, [(p, min_bytes) for p in paths], chunksize=4)):
            rows += part
            if (i + 1) % 100 == 0:
                print("%d/%d packages" % (i + 1, len(paths)), flush=True)
    rows.sort(key=lambda r: (-(int(r[2]) * int(r[3])), r[0]))
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("texture\tpackage\twidth\theight\tformat\tserial_bytes\tstorage\n")
        for r in rows:
            f.write("\t".join(str(x) for x in r) + "\n")
    print("%d textures of %d+ bytes in %d packages -> %s" % (len(rows), min_bytes, len(paths), out_path))


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    if sys.argv[1] == "sweep":
        # sweep <CookedXenon folder> <out.tsv> [min serialized bytes, default 131072]
        sweep(sys.argv[2], sys.argv[3], int(sys.argv[4]) if len(sys.argv) > 4 else 131072)
        return 0
    pkg = Package(sys.argv[2])
    if sys.argv[1] == "names":
        pat = re.compile(sys.argv[3], re.I) if len(sys.argv) > 3 else None
        for i, nm in enumerate(pkg.names):
            if not pat or pat.search(nm):
                print(i, nm)
        return 0
    pat = re.compile(sys.argv[3], re.I) if len(sys.argv) > 3 else None
    for e in pkg.exports:
        if e[1] != "Texture2D" or (pat and not pat.search(e[0])):
            continue
        try:
            props, mips = pkg.texture(e)
        except Exception as ex:
            print(e[0], "unreadable:", type(ex).__name__, ex)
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
