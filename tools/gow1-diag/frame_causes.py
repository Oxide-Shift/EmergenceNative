"""Where the time of slow frames goes, from the SDK's per-frame hitch log (hitch_log_ms=1).

  frame_causes.py <gow1_NNN.log> [--over 34]        a log on the PC
  frame_causes.py --thor [--back N] [--over 34]     the Nth newest game log on the Thor (0 = newest)
  add --worst N to print the N slowest frames field by field (for single spikes)

Prints, for frames over the threshold and for the rest, the average count and milliseconds of each
thing the log records per frame (pipelines, shaders, textures loaded, file reads, memory uploads,
textures created, game-requested waits, presenting, draws, copies, submissions, waiting for the GPU),
so the slow frames can be compared with normal ones field by field.
"""
import argparse
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))

LINE = re.compile(
    r"HITCH (\d+) ms: pipelines (\d+) \((\d+) ms, (\d+) queued\), shaders (\d+) \((\d+) ms\), "
    r"textures (\d+) \((\d+) ms\), file reads (\d+) \((\d+) KiB, (\d+) ms\), frames skipped (\d+)(?:, command thread idle (\d+) ms)?"
    r"(?:, memory uploads (\d+) \((\d+) ms\), textures created (\d+) \((\d+) ms\))?"
    r"(?:, game-requested waits (\d+) \((\d+) ms\), presenting (\d+) ms)?"
    r"(?:, memory calls (\d+) \((\d+) ms\))?"
    r"(?:, draws (\d+) \((\d+) ms\), copies (\d+) \((\d+) ms\), submissions (\d+) \((\d+) ms\), waiting for the GPU (\d+) ms)?")
NAMES = ["frame ms", "pipelines", "pipeline ms", "queued", "shaders", "shader ms", "textures", "texture ms",
         "file reads", "file KiB", "file ms", "frames skipped", "cmd idle ms", "mem uploads", "mem upload ms",
         "tex created", "tex created ms", "game waits", "game wait ms", "presenting ms", "mem calls",
         "mem call ms", "draws", "draw ms", "copies", "copy ms", "submissions", "submit ms", "gpu wait ms"]


def parse(text):
    rows = []
    for line in text.splitlines():
        m = LINE.search(line)
        if m:
            rows.append([int(x) if x is not None else 0 for x in m.groups()])
    return rows


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("log", nargs="?")
    ap.add_argument("--thor", action="store_true")
    ap.add_argument("--back", type=int, default=0)
    ap.add_argument("--over", type=int, default=34)
    ap.add_argument("--worst", type=int, default=0, help="also print the N slowest frames field by field")
    a = ap.parse_args()
    if a.thor:
        import adb_client as adb
        serial = adb.pick_device()
        root = "/sdcard/Android/data/org.emergencenative.frontend/files/gow1/logs"
        name = adb.stream(serial, f"shell:ls -t {root}/gow1_*.log | sed -n {a.back + 1}p", timeout=30).decode().strip()
        text = adb.stream(serial, f"shell:grep HITCH {name}", timeout=300).decode(errors="replace")
        print(f"log {name}")
    else:
        text = Path(a.log).read_text(encoding="utf-8", errors="replace")
    rows = parse(text)
    if not rows:
        sys.exit("no HITCH lines")
    slow = [r for r in rows if r[0] > a.over]
    rest = [r for r in rows if r[0] <= a.over]
    print(f"frames {len(rows)}: {len(slow)} over {a.over} ms, {len(rest)} at or under")
    print(f"{'field':16s} {'slow avg':>9s} {'normal avg':>10s}")
    for i, n in enumerate(NAMES):
        s = sum(r[i] for r in slow) / max(1, len(slow))
        o = sum(r[i] for r in rest) / max(1, len(rest))
        if s or o:
            print(f"{n:16s} {s:9.2f} {o:10.2f}")
    for r in sorted(rows, key=lambda r: -r[0])[:a.worst]:
        print("worst: " + ", ".join(f"{n} {v}" for n, v in zip(NAMES, r) if v))


if __name__ == "__main__":
    main()
