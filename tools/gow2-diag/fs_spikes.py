"""Frame signature (EN fs / EN fsc): per watched draw, the frames where its constants jumped far more than usual, and
the frames where the watched draws' count or shader sequence changed. Times are seconds from <t0> (HH:MM:SS on the
device, e.g. the script's "roaming from"). fs_spikes.py <log> <t0> [factor]"""
import re, sys, statistics as st
from collections import defaultdict

t0 = sum(int(x) * m for x, m in zip(sys.argv[2].split(":"), (3600, 60, 1)))
factor = float(sys.argv[3]) if len(sys.argv) > 3 else 8


def sec(l):
    h, m, s = l[11:23].split(":")
    return int(h) * 3600 + int(m) * 60 + float(s) - t0


fs, fsc = {}, {}
for l in open(sys.argv[1], encoding="utf-8", errors="replace"):
    if " EN fs frame " in l:
        m = re.search(r"EN fs frame (\d+): draws (\d+), indices (\d+), hash (\w+) \| watched draws (\d+), hash (\w+)", l)
        if m:
            fs[int(m.group(1))] = (sec(l), int(m.group(2)), int(m.group(5)), m.group(6))
    elif " EN fsc frame " in l:
        m = re.search(r"EN fsc frame (\d+): (.*)", l)
        if m:
            d = {}
            for part in m.group(2).split():
                a = part.split(":")
                if len(a) == 3 and "/" in a[2]:
                    vs, ps = a[2].split("/")
                    try:
                        d[int(a[0])] = (a[1], float(vs), float(ps))
                    except ValueError:
                        pass
            fsc[int(m.group(1))] = d
play = sorted(f for f, v in fs.items() if 0 <= v[0] <= 90)
print(len(play), "frames in the window; watched-draw counts:", dict(sorted(__import__("collections").Counter(fs[f][2] for f in play).items())))
prev = None
changes = []
for f in play:
    k = (fs[f][2], fs[f][3])
    if prev is not None and k != prev:
        changes.append((round(fs[f][0], 2), f, prev[0], k[0]))
    prev = k
print("watched sequence changes:", len(changes), changes[:40])
series = defaultdict(list)
for f in play:
    for idx, (mask, vs, ps) in fsc.get(f, {}).items():
        series[idx].append((f, vs, ps, mask))
for idx in sorted(series):
    s = series[idx]
    for which, name in ((1, "vertex"), (2, "pixel")):
        vals = [x[which] for x in s if x[which] > 0]
        if len(vals) < 20:
            continue
        med = st.median(vals)
        spikes = [(round(fs[x[0]][0], 2), x[0], round(x[which], 3), x[3]) for x in s if x[which] > factor * med and x[which] > 0.5]
        print(f"draw {idx} {name}: {len(vals)} changes, median {med:.4g}, max {max(vals):.4g}, spikes over {factor}x: {len(spikes)}")
        for sp in spikes[:60]:
            print("    t", sp[0], "frame", sp[1], "max change", sp[2], "mask", sp[3])
