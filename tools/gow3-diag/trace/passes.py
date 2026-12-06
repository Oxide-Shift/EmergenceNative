"""Summarise EN ft lines of one traced frame into passes.  passes.py <log> [frame]"""
import re
import sys

frame = int(sys.argv[2]) if len(sys.argv) > 2 else 0
cur, lines = -1, []
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    m = re.search(r"EN ft frame (\d+) begin", line)
    if m:
        cur = int(m.group(1))
        continue
    if cur == frame and " EN ft " in line and "frame" not in line.split("EN ft", 1)[1][:12]:
        lines.append(line.split("EN ft ", 1)[1].rstrip())
print(len(lines), "lines in frame", frame)
last, start, count, extra = None, 0, 0, {}


def flush():
    if last is not None:
        print(f"{start:5d}..{start + count - 1:5d} {count:5d}x {last}  {dict(extra) if extra else ''}")


for l in lines:
    n = int(l.split()[0])
    if " copy " in l:
        flush()
        last = None
        print(f"{n:5d} COPY {l.split('|', 1)[1].strip()}")
        continue
    p = [x.strip() for x in l.split("|")]
    q = p[0].split()[2]
    z = p[4]
    sh = p[5].split()
    key = f"{q} | {p[1]} | {p[2]} | {p[3]} | {z} | psdepth {sh[5]} | vp {p[6].split()[1]}"
    if key != last:
        flush()
        last, start, count, extra = key, n, 0, {}
    count += 1
    ps = sh[3][:8]
    extra[ps] = extra.get(ps, 0) + 1
    if len(extra) > 6:
        extra = {"many": 1}
flush()
