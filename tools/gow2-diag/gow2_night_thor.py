"""Gears 2 on the Thor, unattended: everything on (libraries, early shaders, waits, cutscene guarantee, bake
of the whole-game list) from the shipped seed, with a recording and a frame scan per area. Modelled on
Gears 3's tmp/gow3_night_thor.py.

  1. A test cache folder gets the shipped seed (private/work/gow2-shaders/<seed>) and the list
     (4D53082D.early.list, from the PC's load-every-map sweep).
  2. First start (the hospital, to the title, 90 s): PREPARING through libraries for the whole seed, then
     the bake of the whole list. Prints the start-up lines, the folder's size and the game's memory.
  3. For each area: a new Casual campaign at that map (test config), recorded with tools/thor_record.ps1
     for the whole run, then tools/framescan.py over it (dark polarity, from 120 s). The hospital ("Tip of
     the Spear", then Choose Path, answered late so the next cutscene is recorded too) comes first.
     Prints the 0077/0078 fields, library parts and their ms, longest frames and the scan's flags.
  4. --hoist-off: the hospital once more on today's path with gpu.vulkan.hoist_memory_uploads=false,
     recorded and scanned (only if the hospital's scan showed one-frame black bands).
Works in its own folder under the game's files and removes it; the owner's save is moved aside and put back;
the test configs are replaced by the original at the end.
usage: gow2_night_thor.py --list <file> [--seed NAME] [--areas "1 13 22 17 28 12"] [--seconds 150] [--hoist-off]
"""
import argparse
import re
import subprocess
import sys
import threading
import time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import env as project_env

R = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(R / "tools"))
import adb_client as a  # noqa: E402

ap = argparse.ArgumentParser()
ap.add_argument("--list", required=True)
ap.add_argument("--seed", default="seed-20261202-0418")
ap.add_argument("--areas", default="1 13 22 17 28 12")
ap.add_argument("--seconds", type=int, default=150)
ap.add_argument("--hoist-off", action="store_true")
ap.add_argument("--min-battery", type=int, default=25)
args = ap.parse_args()

TITLE = "4D53082D"
PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gow2"
T = f"{F}/cache-night-test"
PY = sys.executable
# tools/thor_record.ps1 cannot write to a path with a space (scrcpy: "Unexpected additional argument";
# Gears 3, 2026-12-02), so recordings and scans go to scratch/ (git-ignored) and the folder is moved to
# the captures folder at the end.
OUT = R / "scratch" / time.strftime("gow2-night-%Y%m%d-%H%M")
OUT.mkdir(parents=True, exist_ok=True)
FINAL = (project_env.load()["bulk_root"] / "captures") / OUT.name
NAMES = {1: "hospital", 12: "riftworm", 13: "outpost", 17: "leviathan", 22: "nexus", 28: "sinkhole"}
ALL_ON = ("--gpu.vulkan.pipeline_libraries=true --gpu.vulkan.pipeline_libraries_optimize=false "
          "--gpu.vulkan.hitch_log_ms=100 --en.env=EN_GOW2_EARLY_SHADERS=1 --gpu.vulkan.async_wait_budget_us=4000 "
          "--gpu.vulkan.async_wait_load_frame_ms=3000 --gpu.vulkan.async_cinematic_wait_ms=2000 "
          "--gpu.vulkan.early_shaders_bake=true")
TODAY_HOIST_OFF = "--gpu.vulkan.hitch_log_ms=100 --gpu.vulkan.hoist_memory_uploads=false"
MENU = ["wait:10", "start", "wait:6", "a", "wait:5", "a"]
CYCLE = ["up:2500", "look_right:900", "wait:6", "lt+rt:1500", "wait:1", "lt+rt:1500", "x", "wait:2", "b",
         "wait:1", "a+up:1500", "left:700", "right:700", "look_up:400", "look_down:400", "wait:2"]
s = a.pick_device()


def sh(cmd, timeout=300):
    return a.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*x):
    r = subprocess.run([PY, *map(str, x)], cwd=R, capture_output=True, text=True, encoding="utf-8", errors="replace")
    return (r.stdout or "") + (r.stderr or "")


def battery():
    m = re.search(r"level: (\d+)", sh("dumpsys battery"))
    return int(m.group(1)) if m else 0


def idle():
    if sh(f"pidof {PKG}:game").strip():
        raise SystemExit("a game is running; not starting")


def end_game():
    sh(f"pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1")
    for _ in range(15):
        time.sleep(1)
        if not sh(f"pidof {PKG}:game").strip():
            return


def newest_log():
    return sh(f"ls -t {F}/logs/gow2_*.log | head -1").strip()


def run(chapter, folder, options, keys, seconds, record=None, wait_for_bake=0):
    """New campaign at the map (or the hospital), launched by name with the cache root and options."""
    if chapter == 1:
        tool(R / "tools/gow2_config.py", "restore-thor")
    else:
        tool(R / "tools/gow2_config.py", "build", f"night-map{chapter}", "--start-map", chapter)
        tool(R / "tools/gow2_config.py", "apply-thor", f"night-map{chapter}")
    sh(f"rm -rf {F}/user")
    recorder = None
    if record:
        recorder = subprocess.Popen(["powershell", "-NoProfile", "-File", str(R / "tools/thor_record.ps1"), "-Out",
                                     str(record), "-Seconds", str(seconds + 15)], cwd=R,
                                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(4)
    before = newest_log()
    out = {}
    w = threading.Thread(target=lambda: out.setdefault("w", tool(
        R / "tools/gow2-diag/watch.py", "record", f"night-{chapter:02d}", "--launch",
        f"--x=--app.cache_root={folder} {options}", "--seconds", str(seconds))))
    w.start()
    time.sleep(45)
    log = newest_log()
    if log == before:
        end_game()
        w.join()
        raise SystemExit("no new gow2 log: the launch did not start Gears 2; stopped, nothing sent")
    tool(R / "tools/gow2_thor.py", "keys", *keys)
    if wait_for_bake:
        # The bake logs one line, when it is done ("EN early shader bake: ..."); stay at the title until then.
        t0 = time.time()
        while time.time() - t0 < wait_for_bake:
            if sh(f"grep -c 'EN early shader bake' {log}").strip() not in ("", "0"):
                print(f"   bake finished {time.time() - t0:.0f} s after the title wait began", flush=True)
                break
            time.sleep(20)
        else:
            print(f"   bake not finished after {wait_for_bake} s", flush=True)
        end_game()
    w.join()
    end_game()
    if recorder:
        try:
            recorder.wait(timeout=90)
        except subprocess.TimeoutExpired:
            recorder.kill()
        subprocess.run(["powershell", "-NoProfile", "-File", str(R / "tools/thor_record.ps1"), "-Out", str(record), "-Stop"], cwd=R, capture_output=True)  # ends only this recording (its pid file); none may outlive the launch
    summary = [l for l in out.get("w", "").splitlines() if "average" in l or "hitches over" in l or "new shader" in l]
    return "\n".join(summary[:3]), log


def report(log):
    t = sh(f"grep -E 'EN pipeline|EN early|vkCreateGraphicsPipelines failed|device lost|"
           f"pipelines from Vulkan storage|stored shader variants' {log}", timeout=120)
    for line in re.findall(r"[^\n]*(?:pipelines from Vulkan storage|stored shader variants|EN early shader bake)[^\n]*", t):
        print("  ", line[11:23], line.split(" gpu ", 1)[-1][8:][:170])
    M = re.findall(r"in cinematics (\d+) ms \| draws left out (\d+); frames shown with a draw missing (\d+), frames held "
                   r"back (\d+); pipelines that came late, by how long their draws were missing: up to 50 ms (\d+), "
                   r"100 ms (\d+), 250 ms (\d+), 500 ms (\d+), longer (\d+); longest so far (\d+) ms", t)
    if M:
        q = [sum(int(r_[i]) for r_ in M) for i in range(9)]
        print(f"   waited in cinematics {q[0]} ms | draws left out {q[1]}; frames shown with a draw missing {q[2]}, held "
              f"back {q[3]}; late pipelines <=50 ms {q[4]}, <=100 {q[5]}, <=250 {q[6]}, <=500 {q[7]}, longer {q[8]}; "
              f"longest {M[-1][9]} ms")
    L = re.findall(r"new parts: (\d+) vertex shader \((\d+) ms\), (\d+) pixel shader \((\d+) ms\)", t)
    print(f"   library parts made in the run: {sum(int(x[0]) for x in L)} vertex ({sum(int(x[1]) for x in L)} ms), "
          f"{sum(int(x[2]) for x in L)} pixel ({sum(int(x[3]) for x in L)} ms) | errors "
          f"{len(re.findall('vkCreateGraphicsPipelines failed|device lost', t))}")
    h = sh(f"grep 'HITCH ' {log}", timeout=120)
    frames = sorted((int(m.group(1)) for m in re.finditer(r"HITCH (\d+) ms", h)), reverse=True)
    print("   longest frames, ms:", frames[:5], "| frames over 100 ms:", len(frames), flush=True)


def scan(video):
    if not video.exists():
        print("   no recording:", video.name)
        return
    r = subprocess.run([str(R / "tools/py.cmd"), str(R / "tools/framescan.py"), "scan", str(video), "--start", "120",
                        "--polarity", "dark"], capture_output=True, text=True, encoding="utf-8", errors="replace")
    for line in r.stdout.strip().splitlines()[-14:]:
        print("   scan:", line, flush=True)


def keys_for(chapter, seconds):
    if chapter == 1:  # the hospital: the opening, "Tip of the Spear", Choose Path answered late, the next cutscene
        return MENU + [f"wait:{max(60, seconds - 45 - 21 - 50)}", "lt:400"]
    return MENU + ["wait:180", "lt:400", "wait:3", "a", "wait:3"] + CYCLE * max(1, (seconds - 45 - 21 - 186) // 21)


idle()
print("battery", battery(), "| seed", args.seed, "| list", args.list, "| out", OUT, flush=True)
seed = R / "private/work/gow2-shaders" / args.seed
files = [seed / f"{TITLE}.fbo.vk.xpso", seed / f"{TITLE}.xsh", Path(args.list)]
for f in files:
    if not f.is_file():
        raise SystemExit(f"missing {f}")
print(sh(f"if [ -d {F}/user.en-owner ]; then echo BACKUP-EXISTS; else mv {F}/user {F}/user.en-owner && echo saves-moved-aside; fi").strip())
try:
    STAGE = "/data/local/tmp/en-night-gow2"
    sh(f"rm -rf {T} {STAGE}; mkdir -p {T}/shaders/shareable {STAGE}")
    for f in files:
        name = f"{TITLE}.early.list" if f == Path(args.list) else f.name
        a.push(s, str(f), f"{STAGE}/{name}")
        sh(f"cp {STAGE}/{name} {T}/shaders/shareable/{name}")
    sh(f"rm -rf {STAGE}; chmod -R g+rwX {T}")
    print("on the device:", sh(f"ls -l {T}/shaders/shareable | awk '{{print $5, $NF}}'").strip().replace("\n", " | "), flush=True)

    print(f"== first start with everything on: at the title until the bake is done, at most 30 min "
          f"(battery {battery()})", flush=True)
    t0 = time.time()
    line, log = run(1, T, ALL_ON, ["wait:20"], 2000, wait_for_bake=1800)
    print(f"   first start took {(time.time() - t0) / 60:.1f} min in all", flush=True)
    print(line)
    report(log)
    if sh(f"grep -c 'Failed to open the Vulkan' {log}").strip() != "0" or \
            sh(f"grep -cE 'Created [0-9]+ graphics pipelines from Vulkan storage' {log}").strip() == "0":
        raise SystemExit("the game did not load the seed (storage not opened); stopped")
    print("   folder after the first start:", sh(f"du -sh {T} | cut -f1").strip(), "| marker:",
          sh(f"cat {T}/shaders/shareable/{TITLE}.early.list.baked 2>/dev/null").strip() or "none", flush=True)

    for chapter in [int(x) for x in args.areas.split()]:
        idle()
        if battery() <= args.min_battery:
            print("battery at the floor: stopping so the Thor can charge", flush=True)
            break
        secs = 330 if chapter == 1 else 45 + 21 + 186 + args.seconds
        video = OUT / f"{chapter:02d}-{NAMES.get(chapter, 'map')}-all-on.mkv"
        print(f"== map {chapter} ({NAMES.get(chapter, '')}), everything on, recorded (battery {battery()})", flush=True)
        mem = {}
        def sample():
            time.sleep(secs - 30)
            pid = sh(f"pidof {PKG}:game").strip()
            if pid:
                m = re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {pid}"))
                mem["pss"] = m.group(1) if m else "?"
        sm = threading.Thread(target=sample)
        sm.start()
        line, log = run(chapter, T, ALL_ON, keys_for(chapter, secs), secs, record=video)
        sm.join()
        print(line)
        print("   game memory (PSS) near the end:", mem.get("pss", "?"), "kB")
        report(log)
        scan(video)
    print("   folder at the end:", sh(f"du -sh {T} | cut -f1").strip(), flush=True)

    if args.hoist_off:
        idle()
        video = OUT / "01-hospital-today-hoist-off.mkv"
        print(f"== hospital, today's path with hoist_memory_uploads=false, recorded (battery {battery()})", flush=True)
        sh(f"rm -rf {T}/hoist; mkdir -p {T}/hoist/shaders/shareable; cp {T}/shaders/shareable/{TITLE}.xsh "
           f"{T}/shaders/shareable/{TITLE}.fbo.vk.xpso {T}/hoist/shaders/shareable/; chmod -R g+rwX {T}/hoist")
        line, log = run(1, f"{T}/hoist", TODAY_HOIST_OFF, keys_for(1, 330), 330, record=video)
        print(line)
        report(log)
        scan(video)
finally:
    end_game()
    sh(f"rm -rf {T}; rm -f {F}/en_args.txt")
    tool(R / "tools/gow2_config.py", "restore-thor")
    print(sh(f"pidof {PKG}:game || (if [ -d {F}/user.en-owner ]; then rm -rf {F}/user && mv {F}/user.en-owner {F}/user && echo saves-restored; "
             f"chmod -R g+rwX {F}/user 2>/dev/null; fi)").strip())
    import shutil
    try:
        shutil.move(str(OUT), str(FINAL))
        where = FINAL
    except OSError as e:
        where = f"{OUT} (move failed: {e})"
    print("== done, battery", battery(), "| test folder removed | recordings and scans in", where, flush=True)
