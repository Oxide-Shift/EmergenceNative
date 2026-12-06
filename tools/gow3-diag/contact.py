"""One picture of many screenshots: a contact sheet of the PNG files in a folder.

  contact.py <folder> [--columns N] [--shrink K]

Made for sweep.py results, so that a dozen chapters can be checked at a glance. Writes
<folder>/contact.png (each picture reduced K times, default 6, in file name order) and prints the
order. Pure standard library: the toolchain Python has no imaging module, so the PNG files
(8-bit RGB or RGBA, not interlaced, as written by `screencap -p` and by pc.py) are decoded here.
"""
import argparse
import struct
import zlib
from pathlib import Path


def read_png(path):
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG file")
    pos, idat, width = 8, [], 0
    while pos < len(data):
        length, kind = struct.unpack_from(">I4s", data, pos)
        body = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            width, height, depth, colour, _c, _f, interlace = struct.unpack(">IIBBBBB", body)
            if depth != 8 or colour not in (2, 6) or interlace:
                raise ValueError("only 8-bit RGB/RGBA without interlacing")
            channels = 3 if colour == 2 else 4
        elif kind == b"IDAT":
            idat.append(body)
    raw = zlib.decompress(b"".join(idat))
    stride = width * channels
    rows, previous = [], bytearray(stride)
    for y in range(height):
        start = y * (stride + 1)
        kind = raw[start]
        row = bytearray(raw[start + 1:start + 1 + stride])
        if kind == 1:
            for i in range(channels, stride):
                row[i] = (row[i] + row[i - channels]) & 255
        elif kind == 2:
            for i in range(stride):
                row[i] = (row[i] + previous[i]) & 255
        elif kind == 3:
            for i in range(stride):
                left = row[i - channels] if i >= channels else 0
                row[i] = (row[i] + ((left + previous[i]) >> 1)) & 255
        elif kind == 4:
            for i in range(stride):
                a = row[i - channels] if i >= channels else 0
                b = previous[i]
                c = previous[i - channels] if i >= channels else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                row[i] = (row[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append(row)
        previous = row
    return width, height, channels, rows


def shrink(width, height, channels, rows, k):
    """Every k-th pixel of every k-th row, as RGB rows."""
    out = []
    for y in range(0, height - k + 1, k):
        row = rows[y]
        line = bytearray()
        for x in range(0, width - k + 1, k):
            line += row[x * channels:x * channels + 3]
        out.append(line)
    return width // k, len(out), out


def write_png(path, width, height, rows):
    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF)
    raw = b"".join(b"\0" + bytes(r) for r in rows)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
                     + chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b""))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("folder")
    ap.add_argument("--columns", type=int, default=4)
    ap.add_argument("--shrink", type=int, default=6)
    args = ap.parse_args()
    folder = Path(args.folder)
    files = sorted(p for p in folder.glob("*.png") if p.name != "contact.png")
    tiles = []
    for p in files:
        try:
            tiles.append((p.name, shrink(*read_png(p), args.shrink)))
        except (ValueError, zlib.error) as error:
            print("skipped", p.name, error)
    if not tiles:
        raise SystemExit("no pictures")
    tw = max(t[1][0] for t in tiles)
    th = max(t[1][1] for t in tiles)
    gap = 4
    columns = min(args.columns, len(tiles))
    lines = (len(tiles) + columns - 1) // columns
    width = columns * tw + (columns + 1) * gap
    height = lines * th + (lines + 1) * gap
    sheet = [bytearray(b"\x30\x30\x30" * width) for _ in range(height)]
    for n, (name, (w, h, rows)) in enumerate(tiles):
        x0 = gap + (n % columns) * (tw + gap)
        y0 = gap + (n // columns) * (th + gap)
        for y in range(h):
            sheet[y0 + y][x0 * 3:(x0 + w) * 3] = rows[y]
    write_png(folder / "contact.png", width, height, sheet)
    print("order, left to right, top to bottom:", ", ".join(t[0] for t in tiles))
    print("written", folder / "contact.png")


if __name__ == "__main__":
    main()
