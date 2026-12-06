"""Turn a dumped tiled k_24_8_FLOAT 1280x720 texture into a grey PNG.

depth.py <in.bin> <out.png> [x y]   prints the depth at guest pixel x,y and around it too
"""
import struct
import sys
import zlib
from array import array

W, H = 1280, 720
data = open(sys.argv[1], "rb").read()


def tiled(x, y, pitch=W, bpp_log2=2):
    pitch = (pitch + 31) & ~31
    macro = ((x >> 5) + (y >> 5) * (pitch >> 5)) << (bpp_log2 + 7)
    micro = ((x & 7) + ((y & 0xE) << 2)) << bpp_log2
    offset = macro + ((micro & ~0xF) << 1) + (micro & 0xF) + ((y & 1) << 4)
    return (((offset & ~0x1FF) << 3) + ((y & 16) << 7) + ((offset & 0x1C0) << 2) +
            ((((y & 8) >> 2) + (x >> 3)) & 3 << 6) + (offset & 0x3F))


def tiled_ok(x, y, pitch=W, bpp_log2=2):
    pitch = (pitch + 31) & ~31
    macro = ((x >> 5) + (y >> 5) * (pitch >> 5)) << (bpp_log2 + 7)
    micro = ((x & 7) + ((y & 0xE) << 2)) << bpp_log2
    offset = macro + ((micro & ~0xF) << 1) + (micro & 0xF) + ((y & 1) << 4)
    return (((offset & ~0x1FF) << 3) + ((y & 16) << 7) + ((offset & 0x1C0) << 2) +
            ((((((y & 8) >> 2) + (x >> 3)) & 3)) << 6) + (offset & 0x3F))


def f24(d):
    e, m = d >> 20, d & 0xFFFFF
    if e == 0:
        return m * 2.0 ** -34
    return (1 + m / 1048576.0) * 2.0 ** (e - 15)


depth = [[0.0] * W for _ in range(H)]
sten = [[0] * W for _ in range(H)]
for y in range(H):
    for x in range(W):
        o = tiled_ok(x, y)
        if o + 4 > len(data):
            continue
        v = struct.unpack_from(">I", data, o)[0]
        depth[y][x] = f24(v >> 8)
        sten[y][x] = v & 0xFF
vals = sorted(v for row in depth[::8] for v in row[::8])
lo, hi = vals[len(vals) // 50], vals[-len(vals) // 50 - 1]
print("depth range (2%..98%):", lo, hi, " zero share:", sum(1 for v in vals if v == 0) / len(vals))
import math
rows = bytearray()
for y in range(H):
    rows.append(0)
    for x in range(W):
        v = depth[y][x]
        g = 0 if v <= 0 else max(0.0, min(1.0, (math.log2(v) + 16) / 16))  # reversed Z: near is bright
        rows.append(int(g * 255))


def chunk(tag, body):
    return struct.pack(">I", len(body)) + tag + body + struct.pack(">I", zlib.crc32(tag + body))


open(sys.argv[2], "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 0, 0, 0, 0)) +
                              chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + chunk(b"IEND", b""))
if len(sys.argv) > 4:
    x0, y0 = int(sys.argv[3]), int(sys.argv[4])
    for y in range(y0 - 40, y0 + 41, 20):
        print(y, " ".join(f"{depth[y][x]:.5f}" for x in range(x0 - 120, x0 + 121, 40)))
