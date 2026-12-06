"""Frame trace (EN ft): per traced frame, the draws whose scissor is not one of the frame's common rectangles, and how
many frames each such (scissor, shaders, target) appears in. ft_scissors.py <log> [min x-extent]"""
import re, sys
from collections import Counter, defaultdict

frames, cur = [], None
for l in open(sys.argv[1], encoding="utf-8", errors="replace"):
    if "EN ft frame" in l and "begin" in l:
        cur = {"at": l.split("begin at")[1].strip(), "t": l[11:23], "d": []}
        frames.append(cur)
    elif "EN ft frame" in l and " end" in l:
        cur = None
    elif cur is not None and " EN ft " in l and " draw " in l:
        cur["d"].append(l.split(" EN ft ", 1)[1].rstrip())

pat = re.compile(r"prim (\d+) idx (\d+) \| depth base (\w+) fmt (\w+) \| color0 base (\w+) fmt (\w+) \| pitch (\d+) msaa (\d) \| "
                 r"(z \d zw \d zf \d st \d cmask \w+).*?\| vs (\w+) ps (\w+).*?\| vp (\S+) .*?\| sc (\w{8}) (\w{8})")


def rect(a, b):
    a, b = int(a, 16), int(b, 16)
    return (a & 0xFFFF, a >> 16, b & 0xFFFF, b >> 16)  # x0 y0 x1 y1


common = Counter()
parsed = []
for f in frames:
    rows = []
    for d in f["d"]:
        m = pat.search(d)
        if not m:
            continue
        prim, idx, db, dfm, cb, cfm, pitch, msaa, state, vs, ps, vp, s0, s1 = m.groups()
        r = rect(s0, s1)
        rows.append((r, cb, pitch, msaa, state, vs, ps, vp, prim, int(idx)))
        common[r] += 1
    parsed.append(rows)
print(len(frames), "frames;", sum(len(p) for p in parsed), "draws")
print("commonest scissors:", [(r, n) for r, n in common.most_common(8)])
usual = {r for r, n in common.items() if n > len(frames) * 20}
seen = defaultdict(set)
for i, rows in enumerate(parsed):
    for (r, cb, pitch, msaa, state, vs, ps, vp, prim, idx) in rows:
        if r not in usual:
            seen[(cb, pitch, msaa, state, vs, ps, vp, prim)].add(i)
print("draw kinds with unusual scissors:", len(seen))
for k, fr in sorted(seen.items(), key=lambda kv: len(kv[1])):
    print(f"in {len(fr):2d} frames {sorted(fr)[:12]} | color {k[0]} pitch {k[1]} msaa {k[2]} | {k[3]} | vs {k[4]} ps {k[5]} | vp {k[6]} prim {k[7]}")
for i, rows in enumerate(parsed):
    odd = [(r, vs[-6:], ps[-6:], cb, idx) for (r, cb, pitch, msaa, state, vs, ps, vp, prim, idx) in rows if r not in usual]
    print(f"frame {i} at {frames[i]['at']} {frames[i]['t']}: {len(rows)} draws, odd scissors {len(odd)}:", odd[:10])
