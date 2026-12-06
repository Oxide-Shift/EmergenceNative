"""Software-rasterise each occlusion query of a traced frame against the dumped depth texture and
compare with the host's answer.   raster.py <log> <frame> <depth.bin>"""
import re
import struct
import sys

W, H = 1280, 720
log, frame, binf = sys.argv[1], int(sys.argv[2]), sys.argv[3]
data = open(binf, "rb").read()
EPS = 1e-6  # c255.x in the downsample shader


def tiled(x, y, pitch=W, bpp_log2=2):
    pitch = (pitch + 31) & ~31
    macro = ((x >> 5) + (y >> 5) * (pitch >> 5)) << (bpp_log2 + 7)
    micro = ((x & 7) + ((y & 0xE) << 2)) << bpp_log2
    offset = macro + ((micro & ~0xF) << 1) + (micro & 0xF) + ((y & 1) << 4)
    return (((offset & ~0x1FF) << 3) + ((y & 16) << 7) + ((offset & 0x1C0) << 2) +
            ((((((y & 8) >> 2) + (x >> 3)) & 3)) << 6) + (offset & 0x3F))


def f24(d):
    e, m = d >> 20, d & 0xFFFFF
    return m * 2.0 ** -34 if e == 0 else (1 + m / 1048576.0) * 2.0 ** (e - 15)


full = [[0.0] * W for _ in range(H)]
for y in range(H):
    for x in range(W):
        o = tiled(x, y)
        if o + 4 <= len(data):
            full[y][x] = f24(struct.unpack_from(">I", data, o)[0] >> 8)
QW, QH = 640, 360
quarter = [[max(0.0, min(full[2 * y][2 * x], full[2 * y][2 * x + 1], full[2 * y + 1][2 * x],
                         full[2 * y + 1][2 * x + 1]) - EPS) for x in range(QW)] for y in range(QH)]

cur, draws, raws, results = -1, {}, {}, {}
for line in open(log, encoding="utf-8", errors="replace"):
    m = re.search(r"EN ft frame (\d+) (begin|end)", line)
    if m:
        cur = int(m.group(1)) if m.group(2) == "begin" else -int(m.group(1)) - 100
        continue
    if cur == frame and "EN ftq draw" in line:
        p = line.split("EN ftq draw ", 1)[1]
        n, host = int(p.split()[0]), int(p.split()[2])
        c = [float(v) for v in p.split("| c0 ")[1].split(" | vf")[0].replace("c1", "").replace("c2", "")
             .replace("c3", "").split()]
        draws[n] = (host, c)
    elif cur == frame and "EN ftq raw" in line:
        p = line.split("EN ftq raw ", 1)[1].split()
        raws[int(p[0])] = (bytes.fromhex(p[2]), bytes.fromhex(p[4]))
    elif "EN ftq result" in line and (cur == frame or cur == -frame - 100):
        p = line.split("EN ftq result host ")[1].split()
        results.setdefault(int(p[0]), int(p[2]))


def clip_near(poly):
    out = []
    for i in range(len(poly)):
        a, b = poly[i], poly[(i + 1) % len(poly)]
        ina, inb = a[3] > 1e-4, b[3] > 1e-4
        if ina:
            out.append(a)
        if ina != inb:
            t = (1e-4 - a[3]) / (b[3] - a[3])
            out.append(tuple(a[k] + t * (b[k] - a[k]) for k in range(4)))
    return out


def raster(tris):
    covered = {}
    for tri in tris:
        poly = clip_near(tri)
        if len(poly) < 3:
            continue
        pts = [((p[0] / p[3] * 0.5 + 0.5) * QW, (0.5 - p[1] / p[3] * 0.5) * QH, 1 - p[2] / p[3]) for p in poly]
        for k in range(1, len(pts) - 1):
            a, b, c = pts[0], pts[k], pts[k + 1]
            area = (b[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (b[1] - a[1])
            if abs(area) < 1e-9:
                continue
            x0, x1 = max(0, int(min(a[0], b[0], c[0]))), min(QW - 1, int(max(a[0], b[0], c[0])) + 1)
            y0, y1 = max(0, int(min(a[1], b[1], c[1]))), min(QH - 1, int(max(a[1], b[1], c[1])) + 1)
            for y in range(y0, y1 + 1):
                py = y + 0.5
                for x in range(x0, x1 + 1):
                    px = x + 0.5
                    w0 = ((b[0] - px) * (c[1] - py) - (c[0] - px) * (b[1] - py)) / area
                    w1 = ((c[0] - px) * (a[1] - py) - (a[0] - px) * (c[1] - py)) / area
                    w2 = 1 - w0 - w1
                    if w0 < 0 or w1 < 0 or w2 < 0:
                        continue
                    d = w0 * a[2] + w1 * b[2] + w2 * c[2]
                    if d < 0 or d > 1:
                        continue  # clipped by the depth range
                    if d >= quarter[y][x]:
                        covered[(x, y)] = covered.get((x, y), 0) + 1
    return covered


print(len(draws), "query draws in frame", frame)
print(" draw host | host samples | software: fragments passing, pixels | where (quarter px)")
for n in sorted(draws):
    host, c = draws[n]
    if n not in raws:
        continue
    vb, ib = raws[n]
    verts = [struct.unpack_from(">3f", vb, 12 * i) for i in range(len(vb) // 12)]
    clip = [tuple(v[0] * c[k] + v[1] * c[4 + k] + v[2] * c[8 + k] + c[12 + k] for k in range(4)) for v in verts]
    idx = struct.unpack(f">{len(ib) // 2}H", ib)
    tris = [[clip[idx[i]], clip[idx[i + 1]], clip[idx[i + 2]]] for i in range(0, len(idx) - 2, 3)]
    cov = raster(tris)
    where = ""
    if cov:
        xs, ys = [p[0] for p in cov], [p[1] for p in cov]
        where = f"x {min(xs)}..{max(xs)} y {min(ys)}..{max(ys)}"
    print(f"{n:5d} {host:5d} | {results.get(host, -1):8d} | {sum(cov.values()):8d} {len(cov):7d} | {where}")
