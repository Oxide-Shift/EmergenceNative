"""Record Gears 2's in-engine cutscenes on the Thor for the frame-by-frame fault scan (tools/framescan.py).

The owner's rule: cutscenes have to be spot on (one-frame faults are release-blocking). Gears 2 has no chapter
select, so each map is a new Casual campaign whose first chapter loads it (tools/gow2_config.py
--start-map, a test config removed afterwards); the map's opening in-engine cutscene then plays after the
campaign's opening video. Per map: tools/thor_record.ps1 records the upper screen with sound for the
whole run while the game is launched by name (watch.py, which also logs frame times); no movement keys,
so the cutscene plays untouched. Recordings go to captures/gow2-cutscenes-<time>/ (private, never in the
repo). The owner's save is moved aside first and put back at the end. Stops at the battery floor.

  gow2_cutscenes_thor.py [--maps 1,3,10,...] [--seconds 330] [--x "<extra settings>"] [--min-battery 25]
                         [--scan]       also run framescan --polarity dark on each recording afterwards

Default maps: every distinct campaign map (18). With --maps 1 the hospital: "Tip of the Spear" and the
Choose Path close-up (LT answers it at the end so the second cutscene is recorded too).
Needs a Thor window booked through the launcher session and EN_ADB_SERIAL.
"""
import argparse
import re
import subprocess
import sys
import threading
import time
from pathlib import Path

R = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(R / "tools"))
import adb_client as adb  # noqa: E402
import env  # noqa: E402
import gow2_config  # noqa: E402

PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gow2"
PY = sys.executable

ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
ap.add_argument("--maps", default="")
ap.add_argument("--seconds", type=int, default=330)
ap.add_argument("--x", default="")
ap.add_argument("--min-battery", type=int, default=25)
ap.add_argument("--scan", action="store_true")
args = ap.parse_args()

files = gow2_config.parse((gow2_config.disc() / gow2_config.COOKED / "Coalesced_int.bin").read_bytes())
maps, seen = [], set()
for n, keys in gow2_config.chapters(files):
    m = gow2_config.text_of(gow2_config.value(keys, "MapName"))
    if m.lower() not in seen:
        seen.add(m.lower())
        maps.append((n, m))
if args.maps:
    want = {int(x) for x in args.maps.split(",")}
    maps = [m for m in maps if m[0] in want]
# tools/thor_record.ps1 cannot write to a path with a space, so record and scan in scratch/ (git-ignored)
# and move the folder to the captures folder at the end.
out = R / "scratch" / ("gow2-cutscenes-" + time.strftime("%Y%m%d-%H%M%S"))
out.mkdir(parents=True, exist_ok=True)
final = env.captures_dir() / out.name
s = adb.pick_device()


def sh(cmd, timeout=120):
    return adb.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*a):
    r = subprocess.run([PY, *map(str, a)], cwd=R, capture_output=True, text=True, encoding="utf-8", errors="replace")
    return (r.stdout or "") + (r.stderr or "")


def battery():
    m = re.search(r"level: (\d+)", sh("dumpsys battery"))
    return int(m.group(1)) if m else 0


def end_game():
    sh(f"pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1")
    for _ in range(15):
        time.sleep(1)
        if not sh(f"pidof {PKG}:game").strip():
            return


if sh(f"pidof {PKG}:game").strip():
    raise SystemExit("a game is running; not starting")
print("battery", battery(), "| maps", [m[0] for m in maps], "| out", out, flush=True)
print(sh(f"if [ -d {F}/user.en-owner ]; then echo BACKUP-EXISTS; else mv {F}/user {F}/user.en-owner && echo saves-moved-aside; fi").strip())
done = []
try:
    for chapter, name in maps:
        level = battery()
        if level <= args.min_battery:
            print(f"Battery at {level}%: stopping so the Thor can charge.", flush=True)
            break
        if chapter == 1:
            tool(R / "tools/gow2_config.py", "restore-thor")
        else:
            tool(R / "tools/gow2_config.py", "build", f"cut-map{chapter}", "--start-map", chapter)
            tool(R / "tools/gow2_config.py", "apply-thor", f"cut-map{chapter}")
        sh(f"rm -rf {F}/user")
        video = out / f"{chapter:02d}-{name}.mkv"
        print(f"== map {chapter} {name} (battery {level})", flush=True)
        rec = subprocess.Popen(["powershell", "-NoProfile", "-File", str(R / "tools/thor_record.ps1"), "-Out", str(video),
                                "-Seconds", str(args.seconds)], cwd=R, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(4)
        before = sh(f"ls -t {F}/logs/gow2_*.log | head -1").strip()
        result = {}
        watch = threading.Thread(target=lambda: result.setdefault("w", tool(
            R / "tools/gow2-diag/watch.py", "record", f"cut-{chapter:02d}", "--launch", f"--x={args.x}",
            "--seconds", str(args.seconds - 8))))
        watch.start()
        time.sleep(45)
        if sh(f"ls -t {F}/logs/gow2_*.log | head -1").strip() == before:
            end_game()
            watch.join()
            rec.wait(timeout=args.seconds + 30)
            raise SystemExit("no new gow2 log: the launch did not start Gears 2; stopped, nothing sent")
        keys = ["wait:10", "start", "wait:6", "a", "wait:5", "a"]
        if chapter == 1:  # answer Choose Path late, so the second cutscene is recorded too
            keys += [f"wait:{max(60, args.seconds - 45 - 21 - 60)}", "lt:400"]
        ko = tool(R / "tools/gow2_thor.py", "keys", *keys)
        if "keys stopped" in str(ko):
            print("   KEYS STOPPED, this recording is not valid:", str(ko).strip()[-160:], flush=True)
        watch.join()
        end_game()
        rec.wait(timeout=60)
        # Ends only this recording (its pid file): none may outlive the launch (director, 2026-12-03).
        subprocess.run(["powershell", "-NoProfile", "-File", str(R / "tools/thor_record.ps1"), "-Out", str(video),
                        "-Stop"], cwd=R, capture_output=True)
        size = video.stat().st_size if video.is_file() else 0
        summary = [l for l in result.get("w", "").splitlines() if "average" in l or "hitches over" in l]
        print(f"   recorded {video.name} ({size // 1_000_000} MB)", *summary[:2], sep="\n   ", flush=True)
        done.append(video)
finally:
    end_game()
    tool(R / "tools/gow2_config.py", "restore-thor")
    sh(f"rm -f {F}/en_args.txt")
    print(sh(f"pidof {PKG}:game || (if [ -d {F}/user.en-owner ]; then rm -rf {F}/user && mv {F}/user.en-owner {F}/user && echo saves-restored; "
             f"chmod -R g+rwX {F}/user 2>/dev/null; fi)").strip())
    print("== recordings done, battery", battery(), "| original config restored", flush=True)

if args.scan:
    for video in done:
        print("== scan", video.name, flush=True)
        print(tool(R / "tools/framescan.py", "scan", video, "--polarity", "dark")[-1500:], flush=True)
import shutil  # noqa: E402
try:
    shutil.move(str(out), str(final))
    print("recordings and scans in", final, flush=True)
except OSError as e:
    print("recordings and scans left in", out, "(move failed:", e, ")", flush=True)
