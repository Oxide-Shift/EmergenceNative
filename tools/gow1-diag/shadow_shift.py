"""Self-shadow check on a frame captured with --gpu.xenos.readback_resolve=full (atlases line up with projections).
For every shadow projection: over the screen, the pixels whose centre tap lands on an occluder within 0.03 of the
receiver's own light-space depth (the surface seeing itself). For those, atlas - receiver with the lookup shifted
by 0 and by half a texel in each direction: lit share and median.
  shadow_shift.py <frame folder> [step]"""
import re
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import memdump as m  # noqa: E402

folder = Path(sys.argv[1])
step = int(sys.argv[2]) if len(sys.argv) > 2 else 6
da = next(folder.glob("en_copy_0_*_13ED8000.bin")).read_bytes()
db = next(folder.glob("en_copy_0_*_14158000.bin")).read_bytes()


def f24(word):
    d = word >> 8
    e, mant = d >> 20, d & 0xFFFFF
    return (mant / (1 << 20)) * 2.0 ** -14 if e == 0 else (1 + mant / (1 << 20)) * 2.0 ** (e - 15)


depth = {}
for py in range(0, 512, step):
    for px in range(0, 1280, step):
        if py < 512:
            depth[px, py] = f24(struct.unpack_from(">I", da, m.tiled(px, py, 1280, 4) * 4)[0])
        else:
            depth[px, py] = f24(struct.unpack_from(">I", db, m.tiled(px, py - 512, 1280, 4) * 4)[0])
tiles = {}


def atlas(data, u, v):
    tx, ty = int(u), int(v)
    if not (0 <= tx < 864 and 0 <= ty < 864):
        return None
    return (struct.unpack_from(">I", data, m.tiled(tx, ty, 864, 4) * 4)[0] >> 8) / float((1 << 24) - 1)


SHIFTS = [(0, 0), (0.5, 0), (-0.5, 0), (0, 0.5), (0, -0.5), (0.5, 0.5), (-0.5, -0.5), (0.5, -0.5), (-0.5, 0.5)]
frame, data, batch, k = -1, None, 0, 0
for line in open(folder / "trace.log", encoding="utf-8", errors="replace"):
    g = re.search(r"EN ft frame (\d+) begin", line)
    if g:
        frame = int(g.group(1))
        continue
    if frame != 0:
        continue
    g = re.search(r"EN ft (\d+) copy \| control \w+ dest base 134C7000", line)
    if g:
        data = (folder / f"en_copy_0_{int(g.group(1)):04}_134C7000.bin").read_bytes()
        batch += 1
        continue
    g = re.search(r"EN ftsh (\d+) tf0 \w+ 13ED8097 .*? c0 (.*?) \| program", line)
    if not g:
        continue
    c = {int(v[0]): tuple(float(x) for x in v[1:]) for v in re.findall(r"c(\d+) (\S+) (\S+) (\S+) (\S+)", "c0 " + g.group(2))}
    pts = []
    for (px, py), d in depth.items():
        ndcx = ((px + 0.5) / 1280.0 - c[0][3]) / c[0][0]
        ndcy = ((py + 0.5) / 720.0 - c[0][2]) / c[0][1]
        den = d * c[1][2] - c[1][3]
        if den <= 0:
            continue
        w = 1.0 / den
        P = [ndcx * w * c[2][i] + ndcy * w * c[3][i] + w * c[4][i] + c[5][i] for i in range(4)]
        if P[3] <= 0:
            continue
        u, v, z = 864 * P[0] / P[3], 864 * P[1] / P[3], P[2]
        a = atlas(data, u, v)
        if a is not None and a < 0.999999 and abs(a - z) < 0.03:
            pts.append((u, v, z))
    k += 1
    if len(pts) < 40:
        continue
    out = []
    for sx, sy in SHIFTS:
        diffs = sorted(a - z for a, z in ((atlas(data, u + sx, v + sy), z) for u, v, z in pts) if a is not None and a < 0.999999)
        lit = sum(1 for x in diffs if x > 0)
        out.append(f"({sx:+.1f},{sy:+.1f}) lit {100 * lit // max(1, len(diffs)):3d}% med {diffs[len(diffs) // 2]:+.5f}")
    us, vs = [p[0] for p in pts], [p[1] for p in pts]
    print(f"batch {batch} projection {k} (draw {g.group(1)}): {len(pts)} self-surface pixels, texels {min(us):.0f}-{max(us):.0f} x {min(vs):.0f}-{max(vs):.0f}")
    print("    " + " | ".join(out))


