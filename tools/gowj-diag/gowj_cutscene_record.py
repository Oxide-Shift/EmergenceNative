"""Record Judgment's in-engine cinematics on the Thor and scan them frame by frame (the owner: cutscenes have to be
spot on, one-frame faults included). For each section given (index as tools/gowj-diag/pc_chapters.py), or
"title" for the title screen: start the kit's recorder (tools/thor_record.ps1, 40 Mbit/s, game sound), start the
game (bench.py --chapter, or no keys for the title), with EN_GOWJ_CINEMATIC_LOG so the director-track on/off
times land in stdio.txt; then map those times onto the video and run tools/framescan.py on each cinematic window
(--polarity dark, then --polarity any), printing the strongest candidates and their strip paths.
The owner's save folder is backed up and restored (bench.py chapter select does not continue a save, but the rule is
to back up anyway). Recordings are game footage: private, under the configured capture directory.
Needs a Thor window booked through the launcher and EN_ADB_SERIAL.
  gowj_cutscene_record.py title 19 31 ... [--seconds 240] [--walk]
"""
import re
import subprocess
import sys
import time
from datetime import datetime, timedelta
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import env as project_env

R = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(R / "tools"))
sys.path.insert(0, str(R / "tools/gowj-diag"))
import adb_client as adb  # noqa: E402
import pc_chapters  # noqa: E402

PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gowj"
OUT = (project_env.load()["bulk_root"] / "captures") / f"gowj-cutscenes-{time.strftime('%Y%m%d-%H%M')}"
args = [a for a in sys.argv[1:] if not a.startswith("--")]
seconds = int(sys.argv[sys.argv.index("--seconds") + 1]) if "--seconds" in sys.argv else 240
walk = "--walk" in sys.argv
if "--seconds" in sys.argv:
    args.remove(str(seconds))
s = adb.pick_device()
SECTIONS = pc_chapters.sections()


def sh(cmd, timeout=120):
    return adb.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*a, capture=True):
    return subprocess.run([sys.executable, *map(str, a)], cwd=R, capture_output=capture, text=True).stdout


def device_now():
    return datetime.strptime(sh("date '+%Y-%m-%d %H:%M:%S'").strip(), "%Y-%m-%d %H:%M:%S")


if sh(f"pidof {PKG}:game").strip():
    raise SystemExit("a game is running; not starting")
OUT.mkdir(parents=True, exist_ok=True)
print("battery", re.search(r"level: (\d+)", sh("dumpsys battery")).group(1), "| out", OUT, flush=True)
print(sh(f"rm -rf {F}/user.bak-judgment; cp -a {F}/user {F}/user.bak-judgment && echo saves-copied").strip())
tool(R / "tools/gowj_config.py", "build", "combounlock", "--preset", "shadows-half+no-ao+no-motionblur+unlock-chapters")
tool(R / "tools/gowj_config.py", "apply-thor", "combounlock")
results = []
try:
    for item in args:
        name = "title" if item == "title" else f"{int(item):02d}-{SECTIONS[int(item)][2]}"
        video = OUT / f"{name}.mkv"
        rec = subprocess.Popen(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(R / "tools/thor_record.ps1"),
                                "-Out", str(video), "-Seconds", str(seconds)], cwd=R)
        time.sleep(4)
        rec_start = device_now()
        if item == "title":
            sh(f"echo '--en.env=EN_GOWJ_CINEMATIC_LOG=1' > {F}/en_args.txt; input keyevent KEYCODE_WAKEUP")
            time.sleep(2)
            tool(R / "tools/gowj_thor.py", "start")
            time.sleep(seconds - 20)
            tool(R / "tools/gowj_thor.py", "end")
        else:
            act, index = SECTIONS[int(item)][:2]
            bench = [R / "tools/gowj-diag/bench.py", "asis", "--chapter", f"{act},{index}", "--seconds", str(max(30, seconds - 190)),
                     "--x", "--en.env=EN_GOWJ_CINEMATIC_LOG=1"] + (["--move"] if walk else [])
            tool(*bench)
        rec.wait(timeout=seconds + 120)
        time.sleep(3)
        cin = sh(f"grep 'gowj cinematic' {F}/logs/stdio.txt", timeout=60)
        changes = re.findall(r"gowj cinematic (\d\d:\d\d:\d\d) (start|end)", cin)
        day = rec_start.strftime("%Y-%m-%d")
        spans, on = [], None
        for when, what in changes:
            t = datetime.strptime(f"{day} {when}", "%Y-%m-%d %H:%M:%S")
            if what == "start" and on is None:
                on = t
            elif what == "end" and on is not None:
                spans.append((on, t)); on = None
        if on is not None:
            spans.append((on, rec_start + timedelta(seconds=seconds)))
        print(f"== {name}: video {video.name}, cinematic windows {[(a.strftime('%H:%M:%S'), b.strftime('%H:%M:%S')) for a, b in spans]}", flush=True)
        for a, b in spans:
            start = max(0.0, (a - rec_start).total_seconds() - 2)
            end = min(float(seconds), (b - rec_start).total_seconds() + 2)
            if end - start < 1:
                continue
            for pol in ("dark", "any"):
                out = subprocess.run([str(R / "tools/py.cmd"), str(R / "tools/framescan.py"), "scan", str(video),
                                      "--start", f"{start:.1f}", "--end", f"{end:.1f}", "--polarity", pol],
                                     cwd=R, capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
                top = [l for l in out.splitlines() if l.strip()][-14:]
                print(f"   scan {pol} {start:.1f}-{end:.1f} s:", *top, sep="\n     ", flush=True)
                results.append((name, pol, start, end, top))
finally:
    tool(R / "tools/gowj_thor.py", "end")
    sh(f"rm -f {F}/en_args.txt {F}/en_keys.txt")
    print(sh(f"pidof {PKG}:game || (rm -rf {F}/user && mv {F}/user.bak-judgment {F}/user && "
             f"chmod -R g+rwX {F}/user && echo saves-restored)").strip())
    tool(R / "tools/gowj_config.py", "apply-thor", "combo")
    print("== done", flush=True)
