"""Summarise SDK 0157 "EN tdraw" lines (EN_TRACE_DRAW_IDX) of a gow2 log: for the depth-only prepass draws (dbase 0,
cmask 0) and the draw after each, which fields change from frame to frame (index format, host type, min/max index,
sums, fetch addresses and sizes), and any draw whose max index needs more bytes than its fetch binding holds.
tdraw_scan.py <log> [--all]   (--all: print every prepass line, not only the changes)"""
import re, sys
from collections import Counter
show_all = "--all" in sys.argv
rows = []
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    i = line.find("EN tdraw ")
    if i < 0:
        continue
    rows.append((line[11:23], line[i + 9:].strip()))
print(len(rows), "tdraw lines")


def field(text, name):
    m = re.search(rf"\b{name}[ =]?(\S+)", text)
    return m.group(1) if m else "?"


prepass = [(t, r) for t, r in rows if re.search(r"\bdbase ?0\b", r) and re.search(r"\bcmask ?0+\b", r)]
print(len(prepass), "lines on the prepass (dbase 0, cmask 0)")
kinds = Counter()
last = {}
for t, r in prepass:
    kind = "match" if " match" in r or r.startswith("match") or re.search(r"\bmatch\b", r) else "next"
    # everything after the frame number is the draw's description; compare it with the previous one of its kind
    body = re.sub(r"^f\d+\s*", "", r)
    if show_all or last.get(kind) != body:
        print(t, r[:400])
    last[kind] = body
    kinds[kind] += 1
    # over-run check: per binding "need" (bytes the max index needs) against the binding's bytes
    for m in re.finditer(r"fc(\d+) (\S+)\+(\d+) end\d+ stride\d+ need(\d+)", r):
        if int(m.group(4)) > int(m.group(3)):
            print("   OVER-RUN", t, f"fc{m.group(1)} has {m.group(3)} bytes, max index needs {m.group(4)}")
print("kinds:", dict(kinds))

# SDK 0159 fields (all passes, matching draws only): constant hash uploaded vs registers ("same"/"DIFF"), c255.x
# both ways, largest bone-index byte, and the highest constant the bone palette can reach (base 9 depth-only
# 16C1, 12 colour 709923; three registers a bone)
PALETTE = {"16C1AFE183BD5C52": 9, "709923D07FA2DDD8": 12}
seen = Counter()
for t, r in rows:
    if not re.search(r"\bmatch\b", r) or "vsc" not in r:
        continue
    vs = field(r, "vs")
    verdict = "DIFF" if "DIFF" in r else "same"
    c = re.search(r"c255x up(\S+) regs(\S+)", r)
    b = re.search(r"byte20max(\d+)", r)
    key = (vs, verdict, c.groups() if c else None, b.group(1) if b else None)
    if not seen[key]:
        reach = ""
        if c and b and vs in PALETTE:
            try:
                reach = f" reach c{PALETTE[vs] + int(b.group(1)) * float(c.group(1)) + 2:.0f}"
            except ValueError:
                pass
        print("vsc", t, vs, verdict, "c255x", c.groups() if c else "?", "byte20max", key[3], reach)
    seen[key] += 1
# SDK 0160 palette hashes: within a frame, pair the n-th prepass (16C1, c9) draw with the n-th colour (709923, c12)
frames = {}
for t, r in rows:
    m = re.search(r"\bpal c(\d+)\+\d+ ([0-9A-Fa-f]{16})", r)
    f = re.match(r"f(\d+)", r)
    if m and f and re.search(r"\bmatch\b", r):
        frames.setdefault(int(f.group(1)), {"t": t, "9": [], "12": []}).setdefault(m.group(1), []).append(m.group(2))
if frames:
    agree = differ = unpaired = 0
    bad = []
    for fr in sorted(frames):
        d = frames[fr]
        pre, col = d.get("9", []), d.get("12", [])
        if len(pre) != len(col):
            unpaired += 1
        for a, b in zip(pre, col):
            if a == b:
                agree += 1
            else:
                differ += 1
                bad.append((d["t"], fr))
    print(f"palette pairs: {agree} agree, {differ} differ; frames with unequal draw counts {unpaired} of {len(frames)}")
    # mismatch frames grouped into runs (frame numbers within 3 of each other), with times for the recording
    runs = []
    for t, fr in bad:
        if runs and fr - runs[-1][3] <= 3:
            runs[-1][2], runs[-1][3] = t, fr
            runs[-1][4] += 1
        else:
            runs.append([t, fr, t, fr, 1])
    for t0, f0, t1, f1, n in runs[:60]:
        print(f"   differ {t0}-{t1} f{f0}-f{f1} ({n} pairs)")
if seen:
    print("vsc combos (vs, same/DIFF, c255x up/regs, byte20max): count")
    for key, n in seen.most_common():
        print("  ", key, n)
