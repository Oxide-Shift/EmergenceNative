"""Per shadow projection of the captured frame: where a screen pixel lands in the atlas and how many screen pixels
one shadow texel covers there (from the projection's own constants and the dumped scene depth).
  shadow_scale.py <frame folder> <px> <py>"""
import re
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import memdump as m  # noqa: E402

folder = Path(sys.argv[1])
PX, PY = int(sys.argv[2]), int(sys.argv[3])
depth_a = next(folder.glob("en_copy_0_*_13ED8000.bin")).read_bytes()


def f24(word):
    d = word >> 8
    e, mant = d >> 20, d & 0xFFFFF
    return (mant / (1 << 20)) * 2.0 ** -14 if e == 0 else (1 + mant / (1 << 20)) * 2.0 ** (e - 15)


def depth(px, py):
    return f24(struct.unpack_from(">I", depth_a, m.tiled(px, py, 1280, 4) * 4)[0])


def project(c, px, py, d):
    ndcx = ((px + 0.5) / 1280.0 - c[0][3]) / c[0][0]
    ndcy = ((py + 0.5) / 720.0 - c[0][2]) / c[0][1]
    w = 1.0 / (d * c[1][2] - c[1][3])
    P = [ndcx * w * c[2][i] + ndcy * w * c[3][i] + w * c[4][i] + c[5][i] for i in range(4)]
    return 864 * P[0] / P[3], 864 * P[1] / P[3], P[2], w


frame, batch = -1, 0
d0 = depth(PX, PY)
print(f"pixel {PX},{PY}: scene depth {d0:.6f}")
for line in open(folder / "trace.log", encoding="utf-8", errors="replace"):
    g = re.search(r"EN ft frame (\d+) begin", line)
    if g:
        frame = int(g.group(1))
        continue
    if frame != 0:
        continue
    if re.search(r"EN ft \d+ copy \| control \w+ dest base 134C7000", line):
        batch += 1
        continue
    g = re.search(r"EN ftsh (\d+) tf0 \w+ 13ED8097 .*? c0 (.*?) \| program", line)
    if not g:
        continue
    c = {int(v[0]): tuple(float(x) for x in v[1:]) for v in re.findall(r"c(\d+) (\S+) (\S+) (\S+) (\S+)", "c0 " + g.group(2))}
    u, v, z, w = project(c, PX, PY, d0)
    # the same surface one pixel right and one pixel down (using each neighbour's own depth)
    ux, vx, _, _ = project(c, PX + 4, PY, depth(PX + 4, PY))
    uy, vy, _, _ = project(c, PX, PY + 4, depth(PX, PY + 4))
    tx = (((ux - u) ** 2 + (vx - v) ** 2) ** 0.5) / 4
    ty = (((uy - u) ** 2 + (vy - v) ** 2) ** 0.5) / 4
    inside = 0 <= u < 864 and 0 <= v < 864
    tile = f"tile ({int(u // 432)},{int(v // 432)})" if inside else "outside the atlas"
    print(f"batch {batch} draw {g.group(1)}: texel {u:7.1f},{v:7.1f} {tile:18s} depth in light {z:+.4f} | "
          f"one texel = {1 / tx if tx else 0:5.1f} px across, {1 / ty if ty else 0:5.1f} px down (of 1280x720)")

