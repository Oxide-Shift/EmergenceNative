"""For one screen pixel of a frame captured with --gpu.xenos.readback_resolve=full: every shadow projection of the
frame with where the pixel lands in the atlas of that moment, the receiver's light depth and the atlas depth there.
  shadow_pixel.py <frame folder> <px> <py>"""
import re
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import memdump as m  # noqa: E402

folder, PX, PY = Path(sys.argv[1]), int(sys.argv[2]), int(sys.argv[3])
da = next(folder.glob("en_copy_0_*_13ED8000.bin")).read_bytes()


def f24(word):
    d = word >> 8
    e, mant = d >> 20, d & 0xFFFFF
    return (mant / (1 << 20)) * 2.0 ** -14 if e == 0 else (1 + mant / (1 << 20)) * 2.0 ** (e - 15)


d = f24(struct.unpack_from(">I", da, m.tiled(PX, PY, 1280, 4) * 4)[0])
print(f"pixel {PX},{PY}: scene depth {d:.6f}")
frame, data, batch, mask = -1, None, 0, 0
for line in open(folder / "trace.log", encoding="utf-8", errors="replace"):
    g = re.search(r"EN ft frame (\d+) begin", line)
    if g:
        frame = int(g.group(1))
        continue
    if frame != 0:
        continue
    g = re.search(r"EN ft (\d+) copy \| control \w+ dest base (\w+)", line)
    if g and g.group(2) == "134C7000":
        data = (folder / f"en_copy_0_{int(g.group(1)):04}_134C7000.bin").read_bytes()
        batch += 1
        continue
    if g and g.group(2) == "1312F000":
        mask += 1
        print(f"---- attenuation buffer {mask} copied (draw {g.group(1)})")
        continue
    g = re.search(r"EN ftsk (\d+) (volume|projection) (\d+)", line)
    if g and g.group(2) == "volume":
        last_volume = int(g.group(1))
    g = re.search(r"EN ftsh (\d+) tf0 \w+ 13ED8097 .*? c0 (.*?) \| program", line)
    if not g:
        continue
    c = {int(v[0]): tuple(float(x) for x in v[1:]) for v in re.findall(r"c(\d+) (\S+) (\S+) (\S+) (\S+)", "c0 " + g.group(2))}
    ndcx = ((PX + 0.5) / 1280.0 - c[0][3]) / c[0][0]
    ndcy = ((PY + 0.5) / 720.0 - c[0][2]) / c[0][1]
    w = 1.0 / (d * c[1][2] - c[1][3])
    P = [ndcx * w * c[2][i] + ndcy * w * c[3][i] + w * c[4][i] + c[5][i] for i in range(4)]
    u, v, z = 864 * P[0] / P[3], 864 * P[1] / P[3], P[2]
    tx, ty = int(u), int(v)
    if 0 <= tx < 864 and 0 <= ty < 864:
        a = (struct.unpack_from(">I", data, m.tiled(tx, ty, 864, 4) * 4)[0] >> 8) / float((1 << 24) - 1)
        verdict = "lit" if a > min(z, 1.0) else "SHADOW"
        where = f"tile ({tx // 432},{ty // 432}) atlas {a:.5f} -> {verdict}"
    else:
        cu, cv = min(863, max(0, tx)), min(863, max(0, ty))
        a = (struct.unpack_from(">I", data, m.tiled(cu, cv, 864, 4) * 4)[0] >> 8) / float((1 << 24) - 1)
        where = f"outside (clamped to {cu},{cv}) atlas {a:.5f} -> {'lit' if a > min(z, 1.0) else 'SHADOW'}"
    print(f"batch {batch} draw {g.group(1)}: texel {u:8.1f},{v:8.1f} receiver depth {z:+.4f} | {where}")
