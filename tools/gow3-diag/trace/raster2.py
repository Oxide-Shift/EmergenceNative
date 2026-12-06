"""Like raster.py, for the batched centre/extent boxes ("EN ftq inst").  raster2.py <log> <frame> <depth.bin>"""
import re
import struct
import sys

W, H = 1280, 720
log, frame, binf = sys.argv[1], int(sys.argv[2]), sys.argv[3]
data = open(binf, "rb").read()
EPS = 1e-6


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
QW, QH = 640, 352  # the last rows of the dump are incomplete
quarter = [[max(0.0, min(full[2 * y][2 * x], full[2 * y][2 * x + 1], full[2 * y + 1][2 * x],
                         full[2 * y + 1][2 * x + 1]) - EPS) for x in range(640)] for y in range(QH)]

cur, boxes, results = -1, [], {}
for line in open(log, encoding="utf-8", errors="replace"):
    m = re.search(r"EN ft frame (\d+) (begin|end)", line)
    if m:
        cur = int(m.group(1)) if m.group(2) == "begin" else -int(m.group(1)) - 100
        continue
    if cur == frame and "EN ftq inst" in line:
        p = line.split("EN ftq inst ", 1)[1]
        n, host = int(p.split()[0]), int(p.split()[2])
        ce = [float(v) for v in p.split("| centre ")[1].split(" | c0")[0].replace("extent", "").split()]
        c = [float(v) for v in p.split("| c0 ")[1].split(" | c254")[0].replace("c1", "").replace("c2", "")
             .replace("c3", "").split()]
        boxes.append((n, host, ce, c))
    elif "EN ftq result" in line and (cur == frame or cur == -frame - 100):
        p = line.split("EN ftq result host ")[1].split()
        results.setdefault(int(p[0]), int(p[2]))
FACES = [(0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)]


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


def raster(polys):
    covered = {}
    nearest = 0.0
    for quad in polys:
        poly = clip_near(quad)
        if len(poly) < 3:
            continue
        pts = [((p[0] / p[3] * 0.5 + 0.5) * 640, (0.5 - p[1] / p[3] * 0.5) * 360, 1 - p[2] / p[3]) for p in poly]
        for k in range(1, len(pts) - 1):
            a, b, c = pts[0], pts[k], pts[k + 1]
            area = (b[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (b[1] - a[1])
            if abs(area) < 1e-9:
                continue
            x0, x1 = max(0, int(min(a[0], b[0], c[0]))), min(639, int(max(a[0], b[0], c[0])) + 1)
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
                        continue
                    nearest = max(nearest, d)
                    if d >= quarter[y][x]:
                        covered[(x, y)] = max(covered.get((x, y), 0.0), d)
    return covered, nearest


print(len(boxes), "batched boxes in frame", frame)
print(" draw host | host samples | software pixels | where passing (quarter px) | box nearest depth | centre, extent")
for n, host, ce, c in boxes:
    corners = [(ce[0] + (1 if i & 1 else -1) * ce[3], ce[1] + (1 if i & 2 else -1) * ce[4],
                ce[2] + (1 if i & 4 else -1) * ce[5]) for i in range(8)]
    clip = [tuple(v[0] * c[k] + v[1] * c[4 + k] + v[2] * c[8 + k] + c[12 + k] for k in range(4)) for v in corners]
    cov, nearest = raster([[clip[i] for i in f] for f in FACES])
    where = ""
    if cov:
        xs, ys = [p[0] for p in cov], [p[1] for p in cov]
        where = f"x {min(xs)}..{max(xs)} y {min(ys)}..{max(ys)}"
    print(f"{n:5d} {host:5d} | {results.get(host, -1):8d} | {len(cov):7d} | {where:28s} | {nearest:.5f} | "
          f"{ce[0]:.0f} {ce[1]:.0f} {ce[2]:.0f}, {ce[3]:.0f} {ce[4]:.0f} {ce[5]:.0f}")
