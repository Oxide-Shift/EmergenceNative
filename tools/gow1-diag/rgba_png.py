"""A dumped tiled 32-bit texture as PNG pictures: rgba_png.py <dump> <width> <height> <out prefix>
Writes <prefix>-rgb.png (bytes 1,2,3 of each big-endian texel as R,G,B) and one grey picture per byte."""
import struct
import sys
from pathlib import Path
import zlib

sys.path.insert(0, str(Path(__file__).resolve().parent))
import memdump as m  # noqa: E402

data = open(sys.argv[1], "rb").read()
w, h, prefix = int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]


def png(path, rows, channels):
    raw = b"".join(b"\x00" + r for r in rows)

    def chunk(tag, d):
        return struct.pack(">I", len(d)) + tag + d + struct.pack(">I", zlib.crc32(tag + d) & 0xFFFFFFFF)
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2 if channels == 3 else 0, 0, 0, 0))
                           + chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b""))


px = [[b"\0\0\0\0"] * w for _ in range(h)]
for y in range(h):
    row = px[y]
    for x in range(w):
        o = m.tiled(x, y, w, 4) * 4
        if o + 4 <= len(data):
            row[x] = data[o:o + 4]
png(prefix + "-rgb.png", [b"".join(t[1:4] for t in r) for r in px], 3)
for i in range(4):
    png(f"{prefix}-b{i}.png", [bytes(t[i] for t in r) for r in px], 1)
vals = [sum(1 for r in px for t in r if t[i] not in (0, 255)) for i in range(4)]
print("texels with a byte other than 0/255, per byte:", vals, "of", w * h)

