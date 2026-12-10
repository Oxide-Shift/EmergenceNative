"""Judgment on the Thor, one short roaming check of the installed set as players get it (the game's own cache, no
test options apart from logging): recorded, chapter select into a section that opens with an in-engine cinematic
and then goes into play, walking, turning and firing for --seconds.
Prints: the motion blur switch's writes and the cinematic changes (EN_GOWJ_CINEMATIC_LOG), the occlusion
judgements (hidden but really visible, summed) and the fallback state, the frames over 70 ms, fps.
The owner's save folder is backed up first and restored at the end; the chapter-unlock settings are applied and the
approved ones put back (as gowj_night_thor.py). Needs a Thor window booked through the launcher.
  gowj_roam_check.py [--chapter 1,2] [--seconds 150] [--boot 60]
"""
import argparse
import re
import subprocess
import sys
import time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import env as project_env

R = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(R / "tools"))
import adb_client as a  # noqa: E402

ap = argparse.ArgumentParser()
ap.add_argument("--chapter", default="1,2", help="ACT,INDEX for Select Chapter, or 'continue' for the save's checkpoint")
ap.add_argument("--seconds", type=int, default=150)
ap.add_argument("--boot", type=int, default=60)
ap.add_argument("--min-battery", type=int, default=25)
ap.add_argument("--stand", action="store_true", help="stand still instead of roaming")
ap.add_argument("--first-run", action="store_true",
                help="new profile (fresh setup): answer the 'New to Gears of War?' and brightness screens first")
ap.add_argument("--extra", default="", help="more start options, e.g. --en.env=EN_GOWJ_MOTION_BLUR=off")
ap.add_argument("--prims", default="", help="EN_GOWJ_OCCLUSION_PRIMS for this run (object = the old behaviour)")
args = ap.parse_args()

PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gowj"
OUT = (project_env.load()["bulk_root"] / "captures") / time.strftime("gowj-roam-%Y%m%d-%H%M")
OUT.mkdir(parents=True, exist_ok=True)
s = a.pick_device()


def sh(cmd, timeout=300):
    return a.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*x):
    return subprocess.run([sys.executable, *map(str, x)], cwd=R, capture_output=True, text=True,
                          encoding="utf-8", errors="replace").stdout


if sh(f"pidof {PKG}:game").strip():
    raise SystemExit("a game is running; not starting")
level = int(re.search(r"level: (\d+)", sh("dumpsys battery")).group(1))
if level <= args.min_battery:
    raise SystemExit(f"battery {level}%: not starting")
print("battery", level, "| out", OUT, flush=True)
print(sh(f"rm -rf {F}/user.bak-judgment; cp -a {F}/user {F}/user.bak-judgment && echo saves-copied").strip())
# The launcher may keep start options there (e.g. a guard): put them back at the end.
sh(f"rm -f {F}/en_args.keep; [ -f {F}/en_args.txt ] && cp {F}/en_args.txt {F}/en_args.keep")
print("start options kept:", sh(f"cat {F}/en_args.keep 2>/dev/null").strip() or "none")
tool(R / "tools/gowj_config.py", "build", "combounlock", "--preset", "shadows-half+no-ao+no-motionblur+unlock-chapters")
tool(R / "tools/gowj_config.py", "apply-thor", "combounlock")
video = OUT / f"{'stand' if args.stand else 'roam'}-{args.prims or 'default'}.mkv"


def stop_recorder():
    # thor_record.ps1 returns after a few seconds while scrcpy records on to its time limit: end this recording
    # (its pid is in <video>.pid) so it never runs into the next session's slot.
    subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(R / "tools/thor_record.ps1"),
                    "-Out", str(video), "-Stop"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=60)


try:
    sh(f": > {F}/logs/stdio.txt")
    recorder = subprocess.Popen(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                                 str(R / "tools/thor_record.ps1"), "-Out", str(video),
                                 "-Seconds", str(args.seconds + args.boot + 160)],
                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(4)
    # --chapter continue: Campaign > Judgment > Continue from the save's own checkpoint (e.g. The owner's spot).
    out = tool(R / "tools/gowj-diag/bench.py", "asis",
               *([] if args.chapter == "continue" else ["--chapter", args.chapter]), "--seconds", args.seconds,
               "--boot", args.boot, "--settle", 5, *([] if args.stand else ["--move"]),
               *(["--first-run"] if args.first_run else []),
               "--x", "--gpu.vulkan.hitch_log_ms=70 --en.env=EN_GOWJ_CINEMATIC_LOG=1"
               + (f" --en.env=EN_GOWJ_OCCLUSION_PRIMS={args.prims}" if args.prims else "")
               + (f" {args.extra}" if args.extra else ""))
    stop_recorder()
    print("\n".join([l for l in out.splitlines() if l.strip()][-2:]))
    log = sh(f"ls -t {F}/logs/gowj_*.log | head -1").strip()
    stdio = sh(f"grep -E 'gowj (motion blur|cinematic)' {F}/logs/stdio.txt", timeout=60).strip()
    print("== blur switch and cinematics:")
    for line in stdio.splitlines()[:40]:
        print("  ", line)
    t = sh(f"grep -E 'OCCLUSION (answers judged|hiding)|HITCH ' {log}", timeout=120)
    hv = vh = n = 0
    for m in re.finditer(r"answers judged 5 s: (\d+) \| hidden but really visible[^:]*: ([\d ]+) \| visible but really "
                         r"hidden: ([\d ]+)", t):
        n += int(m.group(1)); hv += sum(map(int, m.group(2).split())); vh += sum(map(int, m.group(3).split()))
    hiding = re.findall(r"OCCLUSION hiding 5 s: on in (\d+) of (\d+) frames[^\n]*frame time (\d+) us", t)
    on = sum(int(x[0]) for x in hiding); tot = sum(int(x[1]) for x in hiding)
    flips = sum(int(x) for x in re.findall(r"OCCLUSION hiding 5 s: [^\n]*?(\d+) changes", t))
    print(f"== careful hiding switched on/off {flips} times")
    ft = sorted(int(x[2]) for x in hiding)
    print(f"== occlusion: judged {n}, hidden but really visible {hv}, visible but really hidden {vh} | careful hiding "
          f"on in {on} of {tot} frames | median frame time {ft[len(ft) // 2] if ft else 0} us")
    frames = sorted((int(m.group(1)) for m in re.finditer(r"HITCH (\d+) ms", t)), reverse=True)
    print("== frames over 70 ms:", len(frames), "| longest:", frames[:6])
finally:
    stop_recorder()
    tool(R / "tools/gowj_thor.py", "end")
    sh(f"rm -f {F}/en_args.txt {F}/en_keys.txt; [ -f {F}/en_args.keep ] && mv {F}/en_args.keep {F}/en_args.txt && "
       f"chmod g+rw {F}/en_args.txt")
    print(sh(f"pidof {PKG}:game || (rm -rf {F}/user && mv {F}/user.bak-judgment {F}/user && "
             f"chmod -R g+rwX {F}/user && echo saves-restored)").strip())
    tool(R / "tools/gowj_config.py", "apply-thor", "combo")
    print("== THOR DONE, battery", re.search(r"level: (\d+)", sh("dumpsys battery")).group(1), "| recording", video,
          flush=True)
