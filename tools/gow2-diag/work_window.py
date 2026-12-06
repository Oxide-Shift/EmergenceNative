"""Average the "EN work 5 s" and "EN frames 5 s" lines of a game log over the windows whose fps is under a line
(the heavy stretch), and over all play windows. work_window.py <log> [--below 27.5] [--label name]"""
import re, sys
args = sys.argv[1:]
below = float(args[args.index("--below") + 1]) if "--below" in args else 27.5
label = args[args.index("--label") + 1] if "--label" in args else args[0].replace("\\", "/").split("/")[-1]
W = re.compile(r"EN work 5 s: per frame draws ([\d.]+), passes ([\d.]+), resolves ([\d.]+), transfers ([\d.]+), uploads ([\d.]+).*?"
               r"per frame resolved ([\d.]+) Mpx, textures loaded ([\d.]+) Mpx")
F = re.compile(r"EN frames 5 s: presented (\d+),.*?gpu busy (-?\d+)%.*?place \"([^\"]*)\"")
last_f = None
rows = []
for l in open(args[0], encoding="utf-8", errors="replace"):
    m = F.search(l)
    if m:
        last_f = (int(m.group(1)) / 5.0, int(m.group(2)), m.group(3))
        continue
    m = W.search(l)
    if m and last_f and last_f[0] >= 6:  # skip loading windows
        rows.append((last_f, [float(x) for x in m.groups()]))


def avg(rs):
    n = len(rs)
    if not n:
        return "none"
    cols = [sum(r[1][i] for r in rs) / n for i in range(7)]
    fps = sum(r[0][0] for r in rs) / n
    gpu = sum(r[0][1] for r in rs) / n
    return (f"{n:3d} windows, {fps:4.1f} fps, gpu {gpu:3.0f}% | draws {cols[0]:6.0f} passes {cols[1]:4.0f} resolves {cols[2]:4.1f} "
            f"transfers {cols[3]:4.1f} uploads {cols[4]:5.0f} | resolved {cols[5]:5.2f} Mpx, texture loads {cols[6]:5.2f} Mpx")


heavy = [r for r in rows if r[0][0] < below]
print(f"{label:12s} heavy (<{below} fps): {avg(heavy)}")
print(f"{label:12s} all play:        {avg(rows)}")
