"""Judgment on the PC: how much a frame draws at one fixed spot, per settings config.

  pc_draws.py <config> [<config> ...]      config: a folder under private/work/gowj-config,
                                           "original", or Key=Value[,Key=Value...] (built on the fly)

Frame rate on this PC says nothing (the graphics card runs everything at the cap), but the
work in a frame is the same work the Thor has to do. For each config: put it in the PC game
folder, start the Windows build in the background with the engine's frame log on at 30 ms
(every 30 fps frame is logged), Continue the campaign, wait for the level, then read the last
150 frame lines: median draws, copies, memory uploads and submissions per frame, and the
picture's mean brightness as a check that the look did not shift (depth of field off moves it
from about 5 to about 13 at the usual checkpoint).

A setting that removes a whole pass shows up as fewer draws; that is the shortlist to take to
the Thor, where the frame rate is measured (tools/gowj-diag/bench.py). One game at a time on
this PC: agree the rig with the Gears 3 session first. The original config is put back at the end.
"""
import re
import statistics
import subprocess
import sys
import time
from pathlib import Path

R = Path(__file__).resolve().parents[2]
PY = sys.executable
WORK = R / "private/work/gowj-pc"


def tool(*args):
    return subprocess.run([PY, *map(str, args)], cwd=R, capture_output=True, text=True).stdout


def measure(config):
    if config == "original":
        tool(R / "tools/gowj_config.py", "restore-pc")
    else:
        name = config
        if "=" in config:
            name = "adhoc"
            tool(R / "tools/gowj_config.py", "build", name, *config.split(","))
        tool(R / "tools/gowj_config.py", "apply-pc", name)
    tool(R / "tools/gowj-diag/pc.py", "launch", "--gpu.vulkan.hitch_log_ms=30")
    time.sleep(42)
    out = tool(R / "tools/gowj-diag/pc.py", "do", "start", "wait:10", "a", "wait:3", "a", "wait:4", "a", "wait:55", "stats")
    luma = re.search(r"mean luma ([\d.]+)", out)
    log = sorted((WORK / "logs").glob("gowj_*.log"), key=lambda p: p.stat().st_mtime)[-1]
    lines = [l for l in log.read_text(encoding="utf-8", errors="replace").splitlines() if " HITCH " in l][-150:]
    tool(R / "tools/gowj-diag/pc.py", "stop")
    time.sleep(2)

    def median(pattern):
        values = [int(m.group(1)) for l in lines for m in [re.search(pattern, l)] if m]
        return int(statistics.median(values)) if values else -1

    return (config, len(lines), median(r"draws (\d+)"), median(r"copies (\d+)"), median(r"memory uploads (\d+)"),
            median(r"submissions (\d+)"), median(r"textures (\d+) \("), luma.group(1) if luma else "?")


def main():
    configs = sys.argv[1:]
    if not configs:
        raise SystemExit(__doc__)
    print(f"{'config':44} frames  draws  copies  uploads  submits  textures  luma", flush=True)
    try:
        for config in configs:
            c, n, draws, copies, uploads, submits, textures, luma = measure(config)
            print(f"{c[:44]:44} {n:6} {draws:6} {copies:7} {uploads:8} {submits:8} {textures:9}  {luma}", flush=True)
    finally:
        tool(R / "tools/gowj-diag/pc.py", "stop")
        tool(R / "tools/gowj_config.py", "restore-pc")
    print("Original config is back in the PC game folder.")


if __name__ == "__main__":
    main()
