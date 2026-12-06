"""Read Gears of War 3's profile (PC or a pulled copy): the numbered counters behind its awards.

  gow3_profile_dump.py <PlayerStorage.dat or profile folder> [--diff <other>] [--all]

Gears 3 keeps its counters in the engine's player storage:
  <user>/<xuid>/4D5308AB/00000001/PlayerStorage.dat/PlayerStorage.dat
and its title settings in <user>/4D5308AB/profile/User/63E83FFF + 63E83FFE (joined). Both are
a 20-byte SHA-1, a big-endian uncompressed size, and an LZO1X stream. Unpacked: a big-endian
count, then per entry: owner (1 byte), id (4), type (1), value, one closing byte (type 1 = int32, 2 = int64,
3 = double, 4 = string with a length, 5 = float, 6 = blob with a length, 7 = date).

Prints id, type and value of every numeric entry that is not zero (--all: every entry). With
--diff, only the entries whose value differs between the two files: play, save, compare, and the
counters that moved are the ones behind what was just done. Private: profiles are the owner's.
"""
import struct
import sys
from pathlib import Path


def lzo1x(src, out_len):
    out = bytearray()
    ip = 0
    t = src[ip]; ip += 1
    state = 0
    if t > 17:
        t -= 17
        out += src[ip:ip + t]; ip += t
        state = 4 if t >= 4 else t
        t = src[ip]; ip += 1
    while True:
        if t >= 64:
            length = (t >> 5) + 1
            dist = ((t >> 2) & 7) + (src[ip] << 3) + 1; ip += 1
            trail = t & 3
        elif t >= 32:
            length = t & 31
            if length == 0:
                while src[ip] == 0:
                    length += 255; ip += 1
                length += 31 + src[ip]; ip += 1
            length += 2
            d = src[ip] | (src[ip + 1] << 8); ip += 2
            dist = (d >> 2) + 1
            trail = d & 3
        elif t >= 16:
            length = t & 7
            if length == 0:
                while src[ip] == 0:
                    length += 255; ip += 1
                length += 7 + src[ip]; ip += 1
            length += 2
            d = src[ip] | (src[ip + 1] << 8); ip += 2
            dist = ((t & 8) << 11) + (d >> 2)
            trail = d & 3
            if dist == 0:
                break  # end of stream
            dist += 0x4000
        else:
            if state == 0:
                length = t
                if length == 0:
                    while src[ip] == 0:
                        length += 255; ip += 1
                    length += 15 + src[ip]; ip += 1
                length += 3
                out += src[ip:ip + length]; ip += length
                state = 4
                t = src[ip]; ip += 1
                continue
            if state == 4:
                dist = (t >> 2) + (src[ip] << 2) + 0x801; ip += 1
                length = 3
            else:
                dist = (t >> 2) + (src[ip] << 2) + 1; ip += 1
                length = 2
            trail = t & 3
        start = len(out) - dist
        if start < 0:
            raise ValueError("bad distance")
        for i in range(length):
            out.append(out[start + i])
        state = trail
        if trail:
            out += src[ip:ip + trail]; ip += trail
        t = src[ip]; ip += 1
    if out_len and len(out) != out_len:
        raise ValueError(f"unpacked {len(out)} bytes, expected {out_len}")
    return bytes(out)


def load(path):
    path = Path(path)
    if path.is_dir():
        if (path / "63E83FFF").is_file():
            raw = (path / "63E83FFF").read_bytes() + ((path / "63E83FFE").read_bytes() if (path / "63E83FFE").is_file() else b"")
        else:
            raw = (path / "PlayerStorage.dat").read_bytes()
    else:
        raw = path.read_bytes()
    size = struct.unpack(">I", raw[20:24])[0]
    return lzo1x(raw[24:], size)


def entries(data):
    count = struct.unpack(">I", data[:4])[0]
    at = 4
    out = {}
    for _ in range(count):
        owner, ident, kind = data[at], struct.unpack(">I", data[at + 1:at + 5])[0], data[at + 5]
        at += 6
        if kind == 1:
            value = struct.unpack(">i", data[at:at + 4])[0]; at += 4
        elif kind == 2:
            value = struct.unpack(">q", data[at:at + 8])[0]; at += 8
        elif kind == 3:
            value = struct.unpack(">d", data[at:at + 8])[0]; at += 8
        elif kind == 5:
            value = struct.unpack(">f", data[at:at + 4])[0]; at += 4
        elif kind in (4, 6):
            n = struct.unpack(">I", data[at:at + 4])[0]; at += 4
            value = data[at:at + n]; at += n
        elif kind == 7:
            value = struct.unpack(">II", data[at:at + 8]); at += 8
        elif kind == 0:
            value = data[at]; at += 1  # an empty entry carries one byte
        else:
            raise ValueError(f"entry {ident}: unknown type {kind} at {at}")
        at += 1  # one more byte closes every entry (how the setting is advertised)
        out[ident] = (owner, kind, value)
    if at != len(data):
        raise ValueError(f"{len(data) - at} bytes left after {count} entries")
    return out


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    data = load(args[0])
    a = entries(data)
    print(f"{args[0]}: {len(data)} bytes unpacked, {len(a)} entries")
    if "--diff" in sys.argv:
        b = entries(load(args[1]))
        for ident in sorted(set(a) | set(b)):
            va, vb = a.get(ident, (0, 0, None))[2], b.get(ident, (0, 0, None))[2]
            if va != vb:
                print(f"  {ident:6d}: {va!r} -> {vb!r}")
        return
    for ident, (owner, kind, value) in sorted(a.items()):
        numeric = isinstance(value, (int, float))
        if "--all" in sys.argv or (numeric and value):
            print(f"  {ident:6d} owner {owner} type {kind}: {value!r}")


if __name__ == "__main__":
    main()
