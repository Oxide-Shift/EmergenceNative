"""For one projection of the captured frame, compare the receiver's light-space depth with every dumped atlas at
the same texel over a screen region (the readback lags, so the matching atlas is found by content).
  shadow_acne.py <frame folder> <projection draw> <x0> <y0> <x1> <y1> [step]"""
import re
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import memdump as m  # noqa: E402

folder, want = Path(sys.argv[1]), int(sys.argv[2])
x0, y0, x1, y1 = (int(v) for v in sys.argv[3:7])
step = int(sys.argv[7]) if len(sys.argv) > 7 else 4
depth_a = next(folder.glob("en_copy_0_*_13ED8000.bin")).read_bytes()
atl = {p.name[10:14]: p.read_bytes() for p in sorted(folder.glob("en_copy_*_134C7000.bin"))}
atl = {k: v for k, v in atl.items()}


def f24(word):
    d = word >> 8
    e, mant = d >> 20, d & 0xFFFFF
    return (mant / (1 << 20)) * 2.0 ** -14 if e == 0 else (1 + mant / (1 << 20)) * 2.0 ** (e - 15)


c, frame = None, -1
for line in open(folder / "trace.log", encoding="utf-8", errors="replace"):
    g = re.search(r"EN ft frame (\d+) begin", line)
    if g:
        frame = int(g.group(1))
    g = re.search(r"EN ftsh (\d+) tf0 \w+ 13ED8097 .*? c0 (.*?) \| program", line)
    if g and frame == 0 and int(g.group(1)) == want:
        c = {int(v[0]): tuple(float(x) for x in v[1:]) for v in re.findall(r"c(\d+) (\S+) (\S+) (\S+) (\S+)", "c0 " + g.group(2))}
print("c1", c[1], "c5", c[5], "offsets c6..c13 (texels of 864):", [round(864 * v, 2) for k in range(6, 14) for v in c[k]][:8], "...")
pts = []
for py in range(y0, y1, step):
    for px in range(x0, x1, step):
        d = f24(struct.unpack_from(">I", depth_a, m.tiled(px, py, 1280, 4) * 4)[0])
        ndcx = ((px + 0.5) / 1280.0 - c[0][3]) / c[0][0]
        ndcy = ((py + 0.5) / 720.0 - c[0][2]) / c[0][1]
        w = 1.0 / (d * c[1][2] - c[1][3])
        P = [ndcx * w * c[2][i] + ndcy * w * c[3][i] + w * c[4][i] + c[5][i] for i in range(4)]
        pts.append((px, py, 864 * P[0] / P[3], 864 * P[1] / P[3], P[2]))
for name, data in atl.items():
    diffs = []
    for px, py, u, v, z in pts:
        tx, ty = int(u), int(v)
        if 0 <= tx < 864 and 0 <= ty < 864:
            a = (struct.unpack_from(">I", data, m.tiled(tx, ty, 864, 4) * 4)[0] >> 8) / float((1 << 24) - 1)
            if a < 0.999999:
                diffs.append(a - z)
    if not diffs:
        print(f"atlas {name}: every tap sees the far plane")
        continue
    diffs.sort()
    q = lambda f: diffs[min(len(diffs) - 1, int(len(diffs) * f))]
    near = sum(1 for x in diffs if abs(x) < 0.02)
    lit = sum(1 for x in diffs if x > 0)
    print(f"atlas {name}: {len(diffs)}/{len(pts)} taps on an occluder; lit {100 * lit // len(diffs)}%; atlas - receiver p05 {q(.05):+.5f} p25 {q(.25):+.5f} "
          f"median {q(.5):+.5f} p75 {q(.75):+.5f} p95 {q(.95):+.5f}; within 0.02 of the surface: {near}")

