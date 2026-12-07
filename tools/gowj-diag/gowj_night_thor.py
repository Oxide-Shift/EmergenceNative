"""Judgment on the Thor, unattended: everything on (libraries, early shaders, waits, cutscene guarantee, bake of
the whole-game list) from the shipped seed, with a recording and a frame scan per area. Adapted from Gears 3's
tmp/gow3_night_thor.py (2026-12-02).

  1. A test cache folder gets the shipped seed (private/work/gowj-shaders/<seed>) and the list
     (4D530A26.early.list, from the PC's load-every-section sweep), staged via /data/local/tmp, copied with cp
     and made group-writable.
  2. First start (section --first, 60 s): PREPARING through libraries for the whole seed, then the bake of the
     whole list. Prints both, the folder's size and the bake marker. Stops if the seed did not load.
  3. For each area (the gate's five; outdoor is the walk through Paduk's view): a recording (tools/thor_record.ps1)
     of the run with everything on, moving, then tools/framescan.py over it (dark polarity from 120 s). Prints the
     0077/0078 fields, library parts and their ms, the longest frames and the scan's flagged moments.
  4. The fight once more with the small-burst cap off (async_wait_small_burst_ms=0), recorded and scanned.
  5. --hoist-off AREA: that area once more on today's path with gpu.vulkan.hoist_memory_uploads=false.
The owner's save folder is backed up first and restored at the end; the chapter-unlock settings are applied and the
approved ones put back. Works in gowj/cache-night-test and removes it; the game's own cache is not touched.
usage: gowj_night_thor.py --list <file> [--seed NAME] [--areas outdoor,indoor,cutscene,fight,roomover] [--hoist-off AREA]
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

AREAS = {"outdoor": ((2, 4), 90), "indoor": ((3, 4), 90), "cutscene": ((1, 1), 90), "fight": ((4, 6), 90),
         "roomover": ((2, 2), 240)}
ap = argparse.ArgumentParser()
ap.add_argument("--list", required=True)
ap.add_argument("--seed", default="seed-20261130-2353")
ap.add_argument("--first", default="0,1")
ap.add_argument("--areas", default="outdoor,indoor,cutscene,fight,roomover")
ap.add_argument("--hoist-off", default="")
ap.add_argument("--sections", default="", help="section indices (pc_chapters order) to record instead of the areas, "
                                              "e.g. the in-engine cinematics the PC finder found")
ap.add_argument("--section-seconds", type=int, default=120)
ap.add_argument("--min-battery", type=int, default=25)
ap.add_argument("--boot", type=int, default=230, help="seconds from the game process to the title (the seed's PREPARING)")
args = ap.parse_args()

PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gowj"
T = f"{F}/cache-night-test"
OUT = (project_env.load()["bulk_root"] / "captures") / time.strftime("gowj-night-%Y%m%d-%H%M")
OUT.mkdir(parents=True, exist_ok=True)
s = a.pick_device()
ALL_ON = ("--gpu.vulkan.pipeline_libraries=true --gpu.vulkan.pipeline_libraries_optimize=false "
          "--gpu.vulkan.hitch_log_ms=100 --en.env=EN_GOWJ_EARLY_SHADERS=1 --en.env=EN_GOWJ_CINEMATIC_LOG=1 "
          "--gpu.vulkan.async_wait_budget_us=4000 --gpu.vulkan.async_wait_load_frame_ms=3000 "
          "--gpu.vulkan.async_cinematic_wait_ms=2000 --gpu.vulkan.early_shaders_bake=true")
NO_CAP = ALL_ON + " --gpu.vulkan.async_wait_small_burst_ms=0"
TODAY_HOIST_OFF = "--gpu.vulkan.hitch_log_ms=100 --gpu.vulkan.hoist_memory_uploads=false"


def sh(cmd, timeout=300):
    return a.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*x):
    return subprocess.run([sys.executable, *map(str, x)], cwd=R, capture_output=True, text=True,
                          encoding="utf-8", errors="replace").stdout


def idle():
    if sh(f"pidof {PKG}:game").strip():
        raise SystemExit("a game is running; not starting")


def battery():
    m = re.search(r"level: (\d+)", sh("dumpsys battery"))
    return int(m.group(1)) if m else 0


def run(chapter, seconds, folder, options, record=None, move=True):
    recorder = None
    if record:
        # The recording covers the start-up (~50 s), the menus (~45 s), the settle (75 s) and the run.
        recorder = subprocess.Popen(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                                     str(R / "tools/thor_record.ps1"), "-Out", str(record), "-Seconds", str(seconds + args.boot + 140)],
                                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(4)
    act, index = chapter
    out = tool(R / "tools/gowj-diag/bench.py", "asis", "--chapter", f"{act},{index}", "--seconds", seconds, "--boot", args.boot,
               *(["--move"] if move else []), "--x", f"--app.cache_root={folder} {options}")
    if recorder:
        # thor_record.ps1 returns at once while scrcpy records on: end this recording (pid in <record>.pid).
        subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(R / "tools/thor_record.ps1"),
                        "-Out", str(record), "-Stop"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=60)
    newest = sh(f"ls -t {F}/logs/gowj_*.log | head -1").strip()
    return "\n".join([l for l in out.splitlines() if l.strip()][-2:]), newest


def report(newest):
    t = sh(f"grep -E 'EN pipeline|EN early|vkCreateGraphicsPipelines failed|device lost|"
           f"pipelines from Vulkan storage|stored shader variants' {newest}", timeout=120)
    for line in re.findall(r"[^\n]*(?:pipelines from Vulkan storage|stored shader variants|EN early shader bake)[^\n]*", t):
        print("  ", line[11:23], line.split(" gpu ", 1)[-1][8:][:200])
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
    h = sh(f"grep 'HITCH ' {newest}", timeout=120)
    frames = sorted((int(m.group(1)) for m in re.finditer(r"HITCH (\d+) ms", h)), reverse=True)
    print("   longest frames, ms:", frames[:5], "| frames over 100 ms:", len(frames))
    cin = sh(f"grep 'gowj cinematic' {F}/logs/stdio.txt", timeout=60).strip()
    if cin:
        print("   cinematics:", " | ".join(l.split("gowj cinematic ", 1)[-1] for l in cin.splitlines())[:300])


SCANS = []  # (video, process, output file): scans run on the PC while the Thor goes on, collected at the end


def scan(video):
    if not video.exists():
        print("   no recording:", video.name)
        return
    out = video.with_suffix(".scan.txt")
    p = subprocess.Popen([str(R / "tools/py.cmd"), str(R / "tools/framescan.py"), "scan", str(video), "--start", "120",
                          "--polarity", "dark"], stdout=open(out, "w", encoding="utf-8"), stderr=subprocess.STDOUT)
    SCANS.append((video, p, out))
    print(f"   scan started in the background -> {out.name}", flush=True)


def collect_scans():
    for video, p, out in SCANS:
        p.wait()
        print(f"== scan of {video.name}:", flush=True)
        for line in out.read_text(encoding="utf-8", errors="replace").strip().splitlines()[-14:]:
            print("   scan:", line)


idle()
print("battery", battery(), "| seed", args.seed, "| list", args.list, "| out", OUT, flush=True)
seed = R / "private/work/gowj-shaders" / args.seed
files = [seed / "4D530A26.fbo.vk.xpso", seed / "4D530A26.xsh", Path(args.list)]
for f in files:
    if not f.is_file():
        raise SystemExit(f"missing {f}")
print(sh(f"rm -rf {F}/user.bak-judgment; cp -a {F}/user {F}/user.bak-judgment && echo saves-copied").strip())
tool(R / "tools/gowj_config.py", "build", "combounlock", "--preset", "shadows-half+no-ao+no-motionblur+unlock-chapters")
tool(R / "tools/gowj_config.py", "apply-thor", "combounlock")
try:
    STAGE = "/data/local/tmp/en-night-gowj"
    sh(f"rm -rf {T} {STAGE}; mkdir -p {T}/shaders/shareable {STAGE}")
    for f in files:
        name = "4D530A26.early.list" if f == Path(args.list) else f.name
        a.push(s, str(f), f"{STAGE}/{name}")
        sh(f"cp {STAGE}/{name} {T}/shaders/shareable/{name}")
    sh(f"rm -rf {STAGE}; chmod -R g+rwX {T}")
    print("on the device:", sh(f"ls -l {T}/shaders/shareable | awk '{{print $5, $NF}}'").strip().replace("\n", " | "), flush=True)

    first = tuple(int(x) for x in args.first.split(","))
    print(f"== first start with everything on: section {first}, 60 s (battery {battery()})", flush=True)
    line, newest = run(first, 60, T, ALL_ON, move=False)
    print(line)
    report(newest)
    if sh(f"grep -c 'Failed to open the Vulkan' {newest}").strip() != "0" or \
            sh(f"grep -cE 'Created [0-9]+ graphics pipelines from Vulkan storage' {newest}").strip() == "0":
        raise SystemExit("the game did not load the seed (storage not opened); stopped")
    print("   folder after the first start:", sh(f"du -sh {T} | cut -f1").strip(), "| marker:",
          sh(f"cat {T}/shaders/shareable/4D530A26.early.list.baked 2>/dev/null").strip(), flush=True)

    if args.sections:
        sys.path.insert(0, str(R / "tools/gowj-diag"))
        import pc_chapters  # noqa: E402
        secs_list = pc_chapters.sections()
        for item in args.sections.split(","):  # "N" or "N:seconds" (longer for a cinematic that runs long)
            n_text, _, secs_text = item.partition(":")
            n = int(n_text)
            act, index, label, _map = secs_list[n]
            AREAS[f"s{n:02d}-{label}"] = ((act, index), int(secs_text) if secs_text else args.section_seconds)
        plan = [(k, ALL_ON, "all-on") for k in AREAS if k.startswith("s")]
    else:
        plan = [(area, ALL_ON, "all-on") for area in args.areas.split(",") if area in AREAS]
        if "fight" in args.areas:
            plan.append(("fight", NO_CAP, "all-on-nocap"))
    for area, options, tag in plan:
        idle()
        level = battery()
        if level <= args.min_battery:
            print(f"Battery at {level}%: stopping so the Thor can charge.", flush=True)
            break
        chapter, secs = AREAS[area]
        video = OUT / f"{area}-{tag}.mkv"
        print(f"== {area} {chapter}, {tag}, recorded (battery {level})", flush=True)
        line, newest = run(chapter, secs, T, options, record=video)
        print(line)
        report(newest)
        scan(video)
    print("   folder at the end:", sh(f"du -sh {T} | cut -f1").strip(), flush=True)

    if args.hoist_off in AREAS:
        idle()
        chapter, secs = AREAS[args.hoist_off]
        video = OUT / f"{args.hoist_off}-today-hoist-off.mkv"
        print(f"== {args.hoist_off}, today's path with hoist_memory_uploads=false, recorded (battery {battery()})", flush=True)
        sh(f"rm -rf {T}/hoist; mkdir -p {T}/hoist/shaders/shareable; cp {T}/shaders/shareable/4D530A26.xsh "
           f"{T}/shaders/shareable/4D530A26.fbo.vk.xpso {T}/hoist/shaders/shareable/; chmod -R g+rwX {T}/hoist")
        line, newest = run(chapter, secs, f"{T}/hoist", TODAY_HOIST_OFF, record=video)
        print(line)
        report(newest)
        scan(video)
finally:
    tool(R / "tools/gowj_thor.py", "end")
    sh(f"rm -rf {T}; rm -f {F}/en_args.txt {F}/en_keys.txt")
    print(sh(f"pidof {PKG}:game || (rm -rf {F}/user && mv {F}/user.bak-judgment {F}/user && "
             f"chmod -R g+rwX {F}/user && echo saves-restored)").strip())
    tool(R / "tools/gowj_config.py", "apply-thor", "combo")
    print("== THOR DONE, battery", battery(), "| test folder removed | recordings in", OUT, flush=True)
collect_scans()
print("== done, scans collected", flush=True)
