"""Reads by caller, and how tags behave over time, from EN ftq registry lines.  tags.py <log>"""
import re
import sys
from collections import Counter, defaultdict

reads = Counter()
unknown_tags = defaultdict(int)
known_tags = defaultdict(int)
claims = defaultdict(set)   # tag -> hosts
results = defaultdict(list)  # tag -> samples
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    if "EN ftq read tag" in line:
        m = re.search(r"read tag (\w{8})(\w{8}) known (\d) samples (\d+)", line)
        lr, slot, known, s = m.group(1), m.group(2), int(m.group(3)), int(m.group(4))
        reads[(lr, "known" if known else "unknown", "visible" if (s or not known) else "hidden")] += 1
        (known_tags if known else unknown_tags)[lr + slot] += 1
    elif "EN ftq claim host" in line:
        m = re.search(r"claim host (\d+) tag (\w{16})", line)
        claims[m.group(2)].add(int(m.group(1)))
    elif "EN ftq tagresult" in line:
        m = re.search(r"tagresult tag (\w{16}) gen \d+ samples (\d+)", line)
        results[m.group(1)].append(int(m.group(2)))
for k in sorted(reads):
    print(k, reads[k])
print("tags ever read:", len(set(known_tags) | set(unknown_tags)), " tags only ever unknown:",
      len(set(unknown_tags) - set(known_tags)), " tags with results:", len(results))
only = set(unknown_tags) - set(known_tags)
print("callers of tags only ever unknown:", Counter(t[:8] for t in only))
print("reads of those:", sum(unknown_tags[t] for t in only), " claims for them:", sum(len(claims[t]) for t in only))
slots = sorted(int(t[8:], 16) for t in set(known_tags) | set(unknown_tags))
print("slot address range:", hex(slots[0]), hex(slots[-1]))
