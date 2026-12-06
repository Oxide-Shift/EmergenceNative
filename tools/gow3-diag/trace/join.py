"""For one traced frame: each query box, the true result of that use, the object (tag) the use
was matched to, and what that object was answered around then.
join.py <log> <frame>"""
import re
import sys
from collections import defaultdict

log, frame = sys.argv[1], int(sys.argv[2])
cur = -1
boxes = {}      # host -> (draw, text)
true = {}       # host -> samples
claim = {}      # host -> tag
tag_results = defaultdict(list)   # tag -> [(lineno, samples)]
tag_reads = defaultdict(list)     # tag -> [(lineno, known, samples)]
frame_line = None
for no, line in enumerate(open(log, encoding="utf-8", errors="replace")):
    m = re.search(r"EN ft frame (\d+) (begin|end)", line)
    if m:
        cur = int(m.group(1)) if m.group(2) == "begin" else -int(m.group(1)) - 100
        if cur == frame:
            frame_line = no
        continue
    if cur == frame and "EN ftq inst" in line:
        p = line.split("EN ftq inst ", 1)[1]
        ce = p.split("| centre ")[1].split(" | c0")[0]
        boxes[int(p.split()[2])] = (int(p.split()[0]), "box " + ce)
    elif cur == frame and "EN ftq draw" in line:
        p = line.split("EN ftq draw ", 1)[1]
        boxes[int(p.split()[2])] = (int(p.split()[0]), "volume")
    elif "EN ftq result host" in line:
        p = line.split("EN ftq result host ")[1].split()
        if frame_line is not None and int(p[0]) in boxes:
            true.setdefault(int(p[0]), int(p[2]))
    elif "EN ftq claim host" in line:
        m = re.search(r"claim host (\d+) tag (\w{16})", line)
        if frame_line is not None and int(m.group(1)) in boxes:
            claim.setdefault(int(m.group(1)), m.group(2))
    elif "EN ftq tagresult" in line:
        m = re.search(r"tagresult tag (\w{16}) gen \d+ samples (\d+)", line)
        tag_results[m.group(1)].append((no, int(m.group(2))))
    elif "EN ftq read tag" in line:
        m = re.search(r"read tag (\w{16}) known (\d) samples (\d+)", line)
        tag_reads[m.group(1)].append((no, int(m.group(2)), int(m.group(3))))
print(f"frame {frame} at log line {frame_line}: {len(boxes)} query draws")
print(" draw  host   true | tag (caller, slot)      | answers the object got: before the frame / after it "
      "(u = unknown, shown as visible)")
wrong = 0
for host in sorted(boxes, key=lambda h: boxes[h][0]):
    draw, text = boxes[host]
    tag = claim.get(host)
    t = true.get(host, -1)
    if not tag:
        print(f"{draw:5d} {host:5d} {t:6d} | not matched to any object             | {text}")
        continue
    before = [("u" if not k else str(s)) for no, k, s in tag_reads[tag] if no < frame_line][-3:]
    after = [("u" if not k else str(s)) for no, k, s in tag_reads[tag] if no >= frame_line][:6]
    flag = ""
    if t == 0 and any(a == "u" or a != "0" for a in after[2:]):
        flag = "  <-- hidden, answered visible"
        wrong += 1
    print(f"{draw:5d} {host:5d} {t:6d} | {tag[:8]} {tag[8:]} | {' '.join(before):>18s} / {' '.join(after):<30s} | {text}{flag}")
print("hidden objects still answered visible two reads later:", wrong)
