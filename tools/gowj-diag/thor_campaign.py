"""Judgment on the Thor: every campaign section once, with what ships (owner's 95% check).

  thor_campaign.py [--from N] [--to N] [--seconds S] [--min-battery P] [--move] [--x "<extra start options>"]

For each section (index as tools/gowj-diag/pc_chapters.py: 0-41 the campaign, 42-47 Aftermath):
start the game through the launcher, Select Chapter (bench.py --chapter), stand at the section's
start, record the display's frame rate for S seconds (default 60), the GPU busy share, hitches,
how many new shader combinations were compiled while recording (the shipped list should make this
0), the frame line's medians, the lights fix's guessed/lost counts, and a picture. One line per
section in captures/gowj-thor-campaign-<time>/report.txt, written as it goes.

Before the first section Judgment's save folder is copied on the device and the approved settings
plus every chapter unlocked ("combounlock") are applied; at the end the saves go back (with the
game's write permission restored: a shell copy is not writable by the game otherwise) and the
approved settings alone ("combo", identical to what the launcher's Set up writes). Stops at P%
battery (default 25). Needs a Thor window (hours: agree it with the launcher session) and EN_ADB_SERIAL.
"""
import re
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import adb_client as adb  # noqa: E402
import env  # noqa: E402
import pc_chapters  # noqa: E402

R = Path(__file__).resolve().parents[2]
PY = sys.executable
PKG = "org.emergencenative.frontend"
ROOT = f"/sdcard/Android/data/{PKG}/files/gowj"


def sh(serial, command, timeout=120):
    return adb.stream(serial, "shell:" + command, timeout=timeout).decode(errors="replace")


def tool(*args):
    return subprocess.run([PY, *map(str, args)], cwd=R, capture_output=True, text=True).stdout


def main():
    args = sys.argv[1:]
    first, last, seconds, floor, extra = 0, 10 ** 6, 60, 25, "--gpu.vulkan.hitch_log_ms=34"
    move = ["--move"] if "--move" in args else []  # walk, turn and fire while recording (bench.py --move)
    if move:
        args.remove("--move")
    for flag in ("--from", "--to", "--seconds", "--min-battery", "--x"):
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
            elif flag == "--min-battery":
                floor = int(value)
            else:
                extra += " " + value
    serial = adb.pick_device()
    if sh(serial, f"pidof {PKG}:game").strip():
        raise SystemExit("A game is running on the Thor: not touching it.")
    todo = pc_chapters.sections()
    out = env.captures_dir() / ("gowj-thor-campaign-" + time.strftime("%Y%m%d-%H%M%S"))
    out.mkdir(parents=True, exist_ok=True)
    report = out / "report.txt"
    report.write_text("# n act idx label | fps gpu% hitches new-combos alive battery | draws passes | occlusion | picture\n",
                      encoding="utf-8")
    print(sh(serial, f"rm -rf {ROOT}/user.bak-judgment; cp -a {ROOT}/user {ROOT}/user.bak-judgment && echo saves-copied").strip())
    tool(R / "tools/gowj_config.py", "build", "combounlock", "--preset", "shadows-half+no-ao+no-motionblur+unlock-chapters")
    tool(R / "tools/gowj_config.py", "apply-thor", "combounlock")
    try:
        for n, (act, index, label, _map) in enumerate(todo):
            if n < first or n > last:
                continue
            if (R / "tmp/gowj-thor-campaign.stop").exists():  # stop between sections when asked
                print("Stop file found: stopping before the next section.", flush=True)
                break
            level = int(re.search(r"level: (\d+)", sh(serial, "dumpsys battery")).group(1))
            if level <= floor:
                print(f"Battery at {level}%: stopping so the Thor can charge.", flush=True)
                break
            before = set(p.name for p in env.captures_dir().glob("gowj-thor-*.png"))
            text = tool(R / "tools/gowj-diag/bench.py", "asis", "--chapter", f"{act},{index}", "--seconds", seconds,
                        "--x", extra, *move)
            if "the game did not start" in text:
                print(f"{n:02d} {label}: the game did not start (no keys sent); stopping the sweep.", flush=True)
                break
            m = re.search(r"asis: ([\d.?]+) fps, gpu (\S+)%, hitches (\S+), new combos (\S+), game alive (\S+), "
                          r"battery (\d+)%", text)
            frame = re.search(r"draws (\d+).*render passes (\d+)", text)
            occl = sh(serial, f"ls -t {ROOT}/logs/gowj_*.log | head -1 | xargs grep -h 'OCCLUSION uses' | tail -1").strip()
            occl = re.search(r"(\d+) guessed, (\d+) lost", occl)
            new = [p for p in env.captures_dir().glob("gowj-thor-*.png") if p.name not in before]
            picture = "-"
            if new:
                kept = out / f"{n:02d}-{label}.png"
                new[0].replace(kept)
                picture = kept.name
            line = (f"{n:02d} {act} {index} {label} | "
                    + (" ".join(m.groups()) if m else "no result") + " | "
                    + (f"{frame.group(1)} {frame.group(2)}" if frame else "- -") + " | "
                    + (f"guessed {occl.group(1)} lost {occl.group(2)}" if occl else "-") + f" | {picture}")
            causes = re.findall(r"hitches\s+over (\d+) ms: (\d+)\s+\(([^)]*)\)", text)
            if causes:
                line += " | " + "; ".join(f">{lim}ms {n} ({why})" for lim, n, why in causes)
            print(line, flush=True)
            with report.open("a", encoding="utf-8") as f:
                f.write(line + "\n")
    finally:
        tool(R / "tools/gowj_thor.py", "end")
        time.sleep(5)
        print(sh(serial, f"pidof {PKG}:game || (rm -rf {ROOT}/user && mv {ROOT}/user.bak-judgment {ROOT}/user && "
                         f"chmod -R g+rwX {ROOT}/user && echo saves-restored)").strip())
        tool(R / "tools/gowj_config.py", "apply-thor", "combo")
        print(sh(serial, f"rm -f {ROOT}/en_args.txt; dumpsys battery | grep level; df -h /sdcard | tail -1").strip())
    print("report:", report, "- look at the pictures before believing a line (a menu shows there).")


if __name__ == "__main__":
    main()
