"""Read or edit a UE3 profile settings blob as the runtime stores it (Gears 2; Gears 3 with --skip 20). Diagnosis only.

  profile_blob.py dump <folder> [--skip N]                    list the settings (id, type, value)
  profile_blob.py set <folder> <out folder> id=value... [--skip N]
                                                              write a copy with int settings changed

<folder> holds 63E83FFF and 63E83FFE (the runtime splits the blob at 1000 bytes; they are joined here). The blob is
[N leading bytes][be32 uncompressed size][LZO1X stream]; uncompressed it is the stock UE3 list: be32 count, then per
setting owner byte, id be32, type (0 empty, 1 int32, 2 int64, 3 double, 4 string, 5 float, 6 blob, 7 date, 8 byte),
value, advertisement byte. `set` writes a literal-only LZO1X stream (the game reads it like any other) and copies
the leading bytes unchanged: if they are a hash of the rest, the game may refuse the edited file.
Profiles are test material: keep copies under private/.
"""
import struct
import sys
from pathlib import Path


def lzo1x_decompress(src):
    ip, out, n = 0, bytearray(), len(src)

    def match(dist, length):
        start = len(out) - dist
        if start < 0:
            raise ValueError(f"bad distance {dist}")
        for k in range(length):
            out.append(out[start + k])

    def run(base):
        nonlocal ip
        length = 0
        while src[ip] == 0:
            length += 255
            ip += 1
        length += base + src[ip]
        ip += 1
        return length

    state = 0
    if src[0] > 17:
        lit = src[0] - 17
        out += src[1:1 + lit]
        ip = 1 + lit
        state = 4 if lit >= 4 else lit
    while ip < n:
        t = src[ip]
        ip += 1
        if t < 16:
            if state == 0:
                lit = (run(15) if t == 0 else t) + 3
                out += src[ip:ip + lit]
                ip += lit
                state = 4
                continue
            dist = 1 + (t >> 2) + (src[ip] << 2) + (0 if state < 4 else 0x800)
            ip += 1
            match(dist, 2 if state < 4 else 3)
            s = t & 3
        elif t >= 64:
            dist = 1 + ((t >> 2) & 7) + (src[ip] << 3)
            ip += 1
            match(dist, (t >> 5) + 1)
            s = t & 3
        elif t >= 32:
            length = (run(31) if (t & 31) == 0 else (t & 31)) + 2
            v = src[ip] | (src[ip + 1] << 8)
            ip += 2
            match(1 + (v >> 2), length)
            s = v & 3
        else:
            length = (run(7) if (t & 7) == 0 else (t & 7)) + 2
            v = src[ip] | (src[ip + 1] << 8)
            ip += 2
            dist = ((t & 8) << 11) + (v >> 2)
            if dist == 0:
                break
            match(dist + 0x4000, length)
            s = v & 3
        state = s
        if s:
            out += src[ip:ip + s]
            ip += s
    return bytes(out)


def lzo1x_literal(raw):
    """A valid LZO1X stream that stores `raw` as one literal run (any length over 238)."""
    assert len(raw) > 238
    out = bytearray([0])
    rest = len(raw) - 18
    while rest > 255:
        out.append(0)
        rest -= 255
    out.append(rest)
    return bytes(out + raw + bytes([0x11, 0, 0]))


def entries(raw):
    p = 4
    for _ in range(struct.unpack_from(">i", raw, 0)[0]):
        pid, typ = struct.unpack_from(">i", raw, p + 1)[0], raw[p + 5]
        p += 6
        at = p
        size = {0: 0, 1: 4, 5: 4, 2: 8, 3: 8, 7: 8, 8: 1}.get(typ)
        if size is None:
            size = 4 + struct.unpack_from(">i", raw, p)[0]
        p += size + 1
        yield pid, typ, at, size


def load(folder, skip):
    blob = b"".join((Path(folder) / name).read_bytes() for name in ("63E83FFF", "63E83FFE")
                    if (Path(folder) / name).is_file())
    size = struct.unpack_from(">I", blob, skip)[0]
    raw = lzo1x_decompress(blob[skip + 4:])
    if len(raw) != size:
        raise SystemExit(f"decoded {len(raw)} bytes, header says {size}")
    return blob[:skip], bytearray(raw)


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--skip")]
    skip = int(sys.argv[sys.argv.index("--skip") + 1]) if "--skip" in sys.argv else 0
    if "--skip" in sys.argv:
        args.remove(str(skip))
    if args[:1] == ["dump"]:
        _, raw = load(args[1], skip)
        for pid, typ, at, size in entries(raw):
            v = raw[at:at + size]
            shown = (struct.unpack(">i", v)[0] if typ == 1 else struct.unpack(">f", v)[0] if typ == 5 else v.hex())
            print(pid, typ, f"{shown:#x}" if typ == 1 else shown)
    elif args[:1] == ["set"]:
        lead, raw = load(args[1], skip)
        changes = {int(k): int(v, 0) for k, v in (a.split("=") for a in args[3:])}
        for pid, typ, at, size in entries(raw):
            if typ == 1 and pid in changes:
                struct.pack_into(">I", raw, at, changes.pop(pid) & 0xFFFFFFFF)
        if changes:
            raise SystemExit(f"no int setting with id {sorted(changes)}")
        blob = lead + struct.pack(">I", len(raw)) + lzo1x_literal(bytes(raw))
        out = Path(args[2])
        out.mkdir(parents=True, exist_ok=True)
        (out / "63E83FFF").write_bytes(blob[:1000])
        (out / "63E83FFE").write_bytes(blob[1000:])
        print(f"wrote {out} ({len(blob)} bytes, split at 1000)")
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main()
