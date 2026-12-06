"""Check the 16-tap shadow shader's result against the dumped attenuation buffers (frame captured with
--gpu.xenos.readback_resolve=full). For screen pixels with a grey value in a buffer: per projection of that light,
how many of the twelve fixed taps are lit (computed from the constants and the atlas of that moment) and how many
of the four taps at the centre are (the rotated four lie within the same reach). The buffer holds the cube of the
lit share, so cube_root(value) * 16 should fall between the fixed taps lit and that count plus four.
  shadow_taps.py <frame folder> <x0> <y0> <x1> <y1> [step]"""
import re
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import memdump as m  # noqa: E402

folder = Path(sys.argv[1])
x0, y0, x1, y1 = (int(v) for v in sys.argv[2:6])
step = int(sys.argv[6]) if len(sys.argv) > 6 else 8
da = next(folder.glob("en_copy_0_*_13ED8000.bin")).read_bytes()
masks = [p.read_bytes() for p in sorted(folder.glob("en_copy_0_*_1312F000.bin"))]


def f24(word):
    d = word >> 8
    e, mant = d >> 20, d & 0xFFFFF
    return (mant / (1 << 20)) * 2.0 ** -14 if e == 0 else (1 + mant / (1 << 20)) * 2.0 ** (e - 15)


def atlas(data, u, v):
    tx, ty = min(863, max(0, int(u * 864))), min(863, max(0, int(v * 864)))
    return (struct.unpack_from(">I", data, m.tiled(tx, ty, 864, 4) * 4)[0] >> 8) / 16777216.0


# projections per light (a light ends at the copy of the attenuation buffer)
lights, cur, data, frame = [], [], None, -1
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
    elif g and g.group(2) == "1312F000":
        lights.append(cur)
        cur = []
    g = re.search(r"EN ftsh (\d+) tf0 \w+ 13ED8097 .*? c0 (.*?) \| program", line)
    if g:
        c = {int(v[0]): tuple(float(x) for x in v[1:]) for v in re.findall(r"c(\d+) (\S+) (\S+) (\S+) (\S+)", "c0 " + g.group(2))}
        cur.append((int(g.group(1)), data, c))
FIXED = [(8, 2, 3), (8, 0, 1), (7, 2, 3), (9, 2, 3), (10, 0, 1), (10, 2, 3), (11, 0, 1), (9, 0, 1), (11, 2, 3), (6, 2, 3), (6, 0, 1), (7, 0, 1)]
ok = bad = 0
shown = 0
for li, plist in enumerate(lights):
    for py in range(y0, y1, step):
        for px in range(x0, x1, step):
            o = m.tiled(px, py, 1280, 4) * 4
            val = masks[li][o + 1]
            if val in (0, 255):
                continue
            want = (val / 255.0) ** (1.0 / 3.0)
            d = f24(struct.unpack_from(">I", da, o)[0])
            partial = []
            for n, adata, c in plist:
                ndcx = ((px + 0.5) / 1280.0 - c[0][3]) / c[0][0]
                ndcy = ((py + 0.5) / 720.0 - c[0][2]) / c[0][1]
                w = 1.0 / (d * c[1][2] - c[1][3])
                P = [ndcx * w * c[2][i] + ndcy * w * c[3][i] + w * c[4][i] + c[5][i] for i in range(4)]
                u, v, z = P[0] / P[3], P[1] / P[3], min(P[2], 0.99999)
                lit12 = sum(1 for (k, a, b) in FIXED if atlas(adata, u + c[k][a], v + c[k][b]) > z)
                centre = atlas(adata, u, v) > z
                if lit12 < 12 or not centre:
                    partial.append((n, lit12, centre))
            if len(partial) != 1:
                continue  # several partial shadows multiply: skip, keep the clear cases
            n, lit12, centre = partial[0]
            lo, hi = lit12 / 16.0, (lit12 + 4) / 16.0
            good = lo - 0.02 <= want <= hi + 0.02
            ok += good
            bad += not good
            if shown < 14 or not good and shown < 40:
                shown += 1
                print(f"light {li + 1} pixel {px},{py}: buffer {val} -> lit share {want:.3f} ({want * 16:.1f}/16); projection {n}: fixed taps lit {lit12}/12, centre {'lit' if centre else 'shadow'} -> expected {lo * 16:.0f}..{hi * 16:.0f}/16 {'ok' if good else 'MISMATCH'}")
print(f"single-projection grey pixels checked: {ok + bad}, consistent {ok}, inconsistent {bad}")
