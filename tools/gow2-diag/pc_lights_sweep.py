"""Gears 2 on the PC: does the per-object occlusion fix (perf_hooks.cpp, sub_828170F0) change
anything on screen apart from what it is meant to? Picture comparison at fixed spots.

  pc_lights_sweep.py [--spots base,assault,...] [--points 250,265]

The method and the picture code are Judgment's (tools/gowj-diag/pc_lights_sweep.py, imported):
at each point four pictures about a second apart, fix ON, OFF, ON, OFF, switched in the running
game through EN_GOW2_OCCLUSION_FILE. The fix's own effect is the pixels that differ between ON and
OFF in both pairs while ON = ON2 and OFF = OFF2 (motion fails that). DIFFERS when a 16x16 tile has
64+ effect pixels, "speckle" for more than 100 scattered ones, else "same".

Gears 2 has no Select Chapter, so a spot is a config (tools/gow2_config.py: "base" = the original
hospital start, or map<N> built with --start-map N) reached as a new campaign, saves removed first.
Default spots: the hospital close-up (base, at 250 and 265 s after the menu keys) and Assault
(map4, 150 and 175 s). Windowed and in the background; the shader list grows as a side effect.
"""
import os
import re
import shutil
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "gowj-diag"))
import env  # noqa: E402
from pc_lights_sweep import tool, read_png, changed, diff_picture, bbox  # noqa: E402  (Judgment's)

R = Path(__file__).resolve().parents[2]
WORK = R / "private/work/gow2-pc"
MODE_FILE = R / "tmp/gow2-occlusion-mode.txt"
SPOTS = {"base": [250, 265], "map4": [150, 175], "map7": [150, 175], "map13": [150, 175], "map22": [150, 175]}


def set_mode(mode):
    MODE_FILE.write_text(mode, encoding="ascii")


def shot(dest):
    out = tool(R / "tools/gow2-diag/pc.py", "do", "shot")
    m = re.search(r"shot (.+\.png)", out)
    if not m:
        return None
    Path(m.group(1).strip()).replace(dest)
    return dest


def main():
    args = sys.argv[1:]
    spots, points = ["base", "map4"], None
    if "--spots" in args:
        spots = args[args.index("--spots") + 1].split(",")
    if "--points" in args:
        points = [int(v) for v in args[args.index("--points") + 1].split(",")]
    out = env.captures_dir() / ("gow2-lights-" + time.strftime("%Y%m%d-%H%M%S"))
    out.mkdir(parents=True, exist_ok=True)
    report = out / "report.txt"
    report.write_text("# spot point | on/off on/on off/off changed pixels | effect, densest tile | verdict | where\n",
                      encoding="utf-8")
    os.environ["EN_GOW2_OCCLUSION_FILE"] = str(MODE_FILE)
    try:
        for spot in spots:
            set_mode("object")
            tool(R / "tools/gow2-diag/pc.py", "stop")
            time.sleep(2)
            shutil.rmtree(WORK / "user", ignore_errors=True)
            if spot == "base":
                tool(R / "tools/gow2_config.py", "restore-pc")
            else:
                n = int(spot[3:])
                tool(R / "tools/gow2_config.py", "build", spot, "--start-map", str(n))
                tool(R / "tools/gow2_config.py", "apply-pc", spot)
            tool(R / "tools/gow2-diag/pc.py", "launch")
            tool(R / "tools/gow2-diag/pc.py", "do", "wait:22", "start", "wait:6", "a", "wait:4", "down", "a")
            started = time.time()
            for point in points or SPOTS.get(spot, [150, 175]):
                time.sleep(max(0, started + point - time.time()))
                base = out / f"{spot}-{point:03d}"
                files = []
                # Uneven gaps (Judgment's 309e288): equal 1 s gaps alias with idle animations that
                # repeat about every 2 s, which then pass the "stable within each mode" test.
                for (mode, name), gap in zip((("object", "on"), ("record", "off"), ("object", "on2"), ("record", "off2")),
                                             (1.0, 1.0, 1.7, 0.6)):
                    set_mode(mode)
                    time.sleep(gap)
                    files.append(shot(Path(f"{base}-{name}.png")))
                set_mode("object")
                if not all(files):
                    line = f"{spot} {point} | no picture (game gone?)"
                else:
                    a, b, c, d = (read_png(p) for p in files)
                    ab, cd = changed(a, b), changed(c, d)
                    ac, bd = changed(a, c), changed(b, d)
                    effect = (ab & cd) - ac - bd
                    tiles = {}
                    for p in effect:
                        key = (p % a[0] // 16, p // a[0] // 16)
                        tiles[key] = tiles.get(key, 0) + 1
                    densest = max(tiles.values(), default=0)
                    verdict = "DIFFERS" if densest >= 64 else "speckle" if len(effect) > 100 else "same"
                    if min(len(ab), len(cd)) > a[0] * a[1] // 4:
                        verdict = "moved"  # combat, cutscene or camera motion: no evidence either way
                    line = (f"{spot} {point} | on/off {len(ab)} {len(cd)}  on/on {len(ac)}  off/off {len(bd)} | "
                            f"{len(effect)} densest tile {densest} | {verdict} | {bbox(effect, a[0])}")
                    if verdict != "same":
                        diff_picture(f"{base}-diff.png", a, effect)
                    else:
                        for p in files[1:]:
                            Path(p).unlink()
                print(line, flush=True)
                with report.open("a", encoding="utf-8") as f:
                    f.write(line + "\n")
            stdio = WORK / "logs/stdio.txt"
            text_err = stdio.read_text(encoding="utf-8", errors="replace") if stdio.is_file() else ""
            log = sorted((WORK / "logs").glob("gow2_*.log"), key=lambda p: p.stat().st_mtime)[-1]
            text = log.read_text(encoding="utf-8", errors="replace")
            switches = len(re.findall(r"gow2 occlusion mode", text + text_err))
            occl = re.findall(r"OCCLUSION[^\n]*", text)
            with report.open("a", encoding="utf-8") as f:
                f.write(f"# {spot}: switches seen {switches}; last occlusion line: {occl[-1] if occl else '-'}\n")
    finally:
        tool(R / "tools/gow2-diag/pc.py", "stop")
        tool(R / "tools/gow2_config.py", "restore-pc")
        shutil.rmtree(WORK / "user", ignore_errors=True)
        MODE_FILE.unlink(missing_ok=True)
    print("report:", report)


if __name__ == "__main__":
    main()
