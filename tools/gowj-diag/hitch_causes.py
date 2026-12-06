"""Slow frames split by cause, from the engine's frame line (--gpu.vulkan.hitch_log_ms=N).

  hitch_causes.py <log or HITCH-lines file> [...]

Per file: frames over 50 ms and over 100 ms, and for each group how many created new pipelines
(shader combinations: "pipelines P" with P > 0), how many read files without new pipelines
(streaming), and the rest (other stalls: GPU waits, game work). Also the worst frames with their
cause. The frame line exists only for frames over the logging threshold, so the counts are of
slow frames, not of all frames.
"""
import re
import sys
from pathlib import Path

LINE = re.compile(r"HITCH (\d+) ms: pipelines (\d+) \((\d+) ms, (\d+) queued\).*?file reads (\d+) \((\d+) KiB, (\d+) ms\)")


def cause(m):
    if int(m.group(2)) > 0:
        return "pipelines"
    if int(m.group(5)) > 0:
        return "file reads"
    return "other"


def main():
    for name in sys.argv[1:]:
        text = Path(name).read_text(encoding="utf-8", errors="replace")
        frames = [m for m in LINE.finditer(text)]
        print(f"== {Path(name).name}: {len(frames)} frame lines")
        for limit in (50, 100):
            slow = [m for m in frames if int(m.group(1)) > limit]
            counts = {}
            for m in slow:
                counts[cause(m)] = counts.get(cause(m), 0) + 1
            parts = ", ".join(f"{k} {v}" for k, v in sorted(counts.items(), key=lambda kv: -kv[1]))
            print(f"   over {limit} ms: {len(slow)}  ({parts or '-'})")
        worst = sorted(frames, key=lambda m: -int(m.group(1)))[:5]
        for m in worst:
            print(f"   {m.group(1)} ms: {cause(m)}, pipelines {m.group(2)} ({m.group(3)} ms, {m.group(4)} queued), "
                  f"file reads {m.group(5)} ({m.group(7)} ms)")


if __name__ == "__main__":
    main()
