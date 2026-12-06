"""Judgment on the PC, unattended: visit every campaign section and write one report.

  pc_chapters.py [--from N] [--to N] [--seconds S] [--x "<extra start options>"]

For each section (Select Chapter, sections unlocked with the "unlock" config of
tools/gowj_config.py, which this script builds and applies): start the Windows build in the
background, pick the section, wait S seconds (default 150, to get past the loading screen and
most opening cutscenes), then record what a frame costs from the engine's frame line (medians of
the last 150 lines: draws, copies, uploads, render passes, transfers), the picture's mean
brightness, whether the game is still alive, crash lines in the log, and a picture. The shader
list under private/work/gowj-pc/cache grows as a side effect.

Output: captures/gowj-chapters-<time>/report.txt (one line per section, written as it goes, so
a run that is stopped keeps what it has) and one PNG per section. Frame rate on this PC means
nothing; the counts are the work the Thor has to do. Look at the pictures before trusting a
line: a section whose cutscene is longer than S, or a menu the keys did not get through, shows
there. Hours long: agree the PC with the other sessions first. The original config is put back
at the end.
"""
import re
import statistics
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import env  # noqa: E402
import gowj_config  # noqa: E402

R = Path(__file__).resolve().parents[2]
PY = sys.executable
WORK = R / "private/work/gowj-pc"


def tool(*args):
    return subprocess.run([PY, *map(str, args)], cwd=R, capture_output=True, text=True).stdout


def sections():
    """(act, index within the act, section name) in game order, from the owner's settings bundle."""
    files = gowj_config.parse((gowj_config.disc() / "CookedXbox360/Coalesced_INT.bin").read_bytes())
    rows = []
    for name, secs in files:
        if not gowj_config.text_of(name).lower().endswith("xbox360-geargame.ini"):
            continue
        for sname, keys in secs:
            s = gowj_config.text_of(sname)
            if re.fullmatch(r"Chapter\w+ GearCampaignChapterData", s):
                values = {gowj_config.text_of(k): gowj_config.text_of(v) for k, v in keys}
                if "ChapterNum" in values and "ActNum" in values:
                    rows.append((int(values["ActNum"]), int(values["ChapterNum"]), s.split()[0], values.get("MapName", "")))
    rows.sort(key=lambda r: r[1])
    out, seen = [], {}
    for act, _num, label, map_name in rows:
        seen[act] = seen.get(act, -1) + 1
        out.append((act, seen[act], label, map_name))
    return out


def main():
    args = sys.argv[1:]
    first, last, seconds, extra = 0, 10 ** 6, 270, []  # 150 s was still inside the opening video of act I
    for flag in ("--from", "--to", "--seconds", "--x"):
        if flag in args:
            i = args.index(flag)
            value = args[i + 1]
            del args[i:i + 2]
            if flag == "--from":
                first = int(value)
            elif flag == "--to":
                last = int(value)
            elif flag == "--seconds":
                seconds = int(value)
            else:
                extra = value.split()
    todo = sections()
    out = env.captures_dir() / ("gowj-chapters-" + time.strftime("%Y%m%d-%H%M%S"))
    out.mkdir(parents=True, exist_ok=True)
    report = out / "report.txt"
    report.write_text(f"# {len(todo)} sections; wait {seconds} s; options {' '.join(extra) or '-'}\n"
                      "# n act idx label map | alive crash | frames draws copies uploads passes transfers | luma | picture\n",
                      encoding="utf-8")
    tool(R / "tools/gowj_config.py", "build", "unlock", "--preset", "unlock-chapters")
    tool(R / "tools/gowj_config.py", "apply-pc", "unlock")
    try:
        for n, (act, index, label, map_name) in enumerate(todo):
            if n < first or n > last:
                continue
            tool(R / "tools/gowj-diag/pc.py", "stop")
            time.sleep(2)
            tool(R / "tools/gowj-diag/pc.py", "launch", "--gpu.vulkan.hitch_log_ms=30", *extra)
            time.sleep(42)
            keys = ["start", "wait:10", "a", "wait:3", "a", "wait:4", "down", "wait:1", "down", "wait:1", "a", "wait:4",
                    "a", "wait:4", "a", "wait:4"]                      # Select Chapter, slot, overwrite
            # The testimonies (acts) and then the sections are horizontal lists. Two seconds between
            # presses: with one second a press sometimes stepped twice while the list was scrolling.
            keys += ["right", "wait:2"] * act + ["a", "wait:4"]          # the testimony (act)
            keys += ["right", "wait:2"] * index + ["a", "wait:4"]        # the section; the difficulty screen names it
            menu = tool(R / "tools/gowj-diag/pc.py", "do", *keys, "shot")
            chosen = re.search(r"shot (.+\.png)", menu)
            if chosen:
                try:
                    Path(chosen.group(1).strip()).replace(out / f"{n:02d}-{label}-menu.png")
                except OSError:
                    pass
            tool(R / "tools/gowj-diag/pc.py", "do", "a", f"wait:{seconds}")  # the difficulty: start it
            shot = tool(R / "tools/gowj-diag/pc.py", "do", "shot")
            luma = re.search(r"mean luma ([\d.]+)", shot)
            picture = re.search(r"shot (.+\.png)", shot)
            if picture:
                kept = out / f"{n:02d}-{label}.png"
                try:
                    Path(picture.group(1).strip()).replace(kept)
                except OSError:
                    kept = Path(picture.group(1).strip())
            log = sorted((WORK / "logs").glob("gowj_*.log"), key=lambda p: p.stat().st_mtime)[-1]
            text = log.read_text(encoding="utf-8", errors="replace")
            lines = [l for l in text.splitlines() if " HITCH " in l][-150:]
            crash = len(re.findall(r" C (?:cpu|system|gpu)", text))
            alive = "NO" if ("game window not found" in shot or not picture) else "yes"

            def median(pattern):
                values = [int(m.group(1)) for l in lines for m in [re.search(pattern, l)] if m]
                return int(statistics.median(values)) if values else -1

            row = (f"{n:02d} {act} {index} {label} {map_name} | {alive} {crash} | {len(lines)} {median(r'draws (\d+)')} "
                   f"{median(r'copies (\d+)')} {median(r'memory uploads (\d+)')} {median(r'render passes (\d+)')} "
                   f"{median(r'transfers (\d+)')} | {luma.group(1) if luma else '?'} | {kept.name if picture else '-'}")
            with report.open("a", encoding="utf-8") as f:
                f.write(row + "\n")
            print(row, flush=True)
    finally:
        tool(R / "tools/gowj-diag/pc.py", "stop")
        tool(R / "tools/gowj_config.py", "restore-pc")
        lists = sorted((WORK / "cache/shaders/shareable").glob("*"))
        with report.open("a", encoding="utf-8") as f:
            f.write("# shader list: " + ", ".join(f"{p.name} {p.stat().st_size}" for p in lists) + "\n")
    print("report:", report)


if __name__ == "__main__":
    main()
