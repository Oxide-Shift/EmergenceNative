"""Gears of War (gow1) on the Thor (copied from tmp/gow3_night_thor.py, Gears 3's, 2026-12-02), unattended: everything on (libraries, early shaders, waits, cutscene guarantee,
bake of a whole-game list) from the owner's own seed, with a recording and a frame scan per chapter.

  1. A test cache folder gets the shipped seed (private/work/gow1-shaders/<seed>) and the list
     (4D5307D5.early.list, from the PC's load-every-chapter sweep).
  2. First start (chapter --first, 60 s): PREPARING through libraries for the whole seed, then
     the bake of the whole list. Prints both times, the folder's size and the game's memory.
  3. For each chapter of --chapters: a recording (tools/thor_record.ps1) of the run with
     everything on, then tools/framescan.py over it (dark polarity). Prints the 0077/0078
     fields and the scan's flagged moments.
  4. --hoist-off N: chapter N once more on today's path with gpu.vulkan.hoist_memory_uploads=false,
     recorded and scanned (the black bands at Cole's line in chapter 14).
Works in its own folder under the game's files and removes it; the game's own cache is not touched.
usage: gow1_bake_thor.py --list <file> [--seed NAME] [--chapters "14 0 7"] [--hoist-off 14]"""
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
ap.add_argument("--list", required=True)
ap.add_argument("--seed", default="seed-20261130-2327")
ap.add_argument("--first", default="37")
ap.add_argument("--chapters", default="39 45 54 60 46")
ap.add_argument("--hoist-off", default="")
ap.add_argument("--seconds", default="120")
args = ap.parse_args()

PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gow1"
T = f"{F}/cache-night-test"
OUT = (project_env.load()["bulk_root"] / "captures") / time.strftime("gow1-night-%Y%m%d-%H%M")
OUT.mkdir(parents=True, exist_ok=True)
# tools/thor_record.ps1 splits an output path that contains a space ("Emergence Native"), so the
# recordings are made in a folder without one on the fast root and moved to OUT at the end.
REC = R / "scratch" / OUT.name
REC.mkdir(parents=True, exist_ok=True)
s = a.pick_device()
ALL_ON = ("--gpu.vulkan.pipeline_libraries=true --gpu.vulkan.pipeline_libraries_optimize=false "
          "--gpu.vulkan.hitch_log_ms=100 --en.env=EN_GOW1_EARLY_SHADERS=1 --gpu.vulkan.async_wait_budget_us=4000 "
          "--gpu.vulkan.async_wait_load_frame_ms=3000 --gpu.vulkan.async_cinematic_wait_ms=2000 "
          "--gpu.vulkan.early_shaders_bake=true")
KEEP = "--en.env=EN_GOW1_OCCLUSION=record --apu.gain=1.6"  # en_args.txt's lines, written back at the end
TODAY_HOIST_OFF = "--gpu.vulkan.hitch_log_ms=100 --gpu.vulkan.hoist_memory_uploads=false"


def sh(cmd, timeout=300):
    return a.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def idle():
    if sh(f"pidof {PKG}:game").strip():
        raise SystemExit("a game is running; not starting")


def battery():
    return sh("dumpsys battery | grep level").strip()


def sweep(chapter, seconds, folder, options, record=None):
    recorder = None
    if record:
        # The recording covers PREPARING from a fresh copy of the seed (about 170 s on the Thor), the logos (about 100 s), the menus (about 40 s) and the run.
        recorder = subprocess.Popen(["powershell", "-NoProfile", "-File", str(R / "tools/thor_record.ps1"), "-Out",
                                     str(record), "-Seconds", str(int(seconds) + 420)],
                                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        time.sleep(4)
    # gow1's chapter loader (checkpoint copy, menus, wait, short walk); it writes en_args.txt itself, so the
    # pack's standing test lines are passed along. No keys during the first `seconds` after the menus.
    # --boot 150: a fresh copy of the seed prepares (and the bake runs) before the title screen.
    r = subprocess.run([str(R / "tools/py.cmd"), "-B", str(R / "tools/gow1-diag/thor_sweep.py"), chapter, "--seconds",
                        seconds, "--walk", "5", "--boot", "150", "--x", f"{KEEP} --app.cache_root={folder} {options}"],
                       capture_output=True, text=True, encoding="utf-8", errors="replace")
    if recorder:
        try:
            recorder.wait(timeout=120)
        except subprocess.TimeoutExpired:
            recorder.kill()
    newest = sh(f"ls -t {F}/logs/gow1_*.log | head -1").strip()
    return "\n".join(r.stdout.strip().splitlines()[-2:]), newest


def report(newest):
    t = sh(f"grep -E 'EN pipeline|EN early|vkCreateGraphicsPipelines failed|device lost|"
           f"pipelines from Vulkan storage|stored shader variants' {newest}", timeout=120)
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
    h = sh(f"grep 'HITCH ' {newest}", timeout=120)
    frames = sorted((int(m.group(1)) for m in re.finditer(r"HITCH (\d+) ms", h) if int(m.group(1)) > 100), reverse=True)
    print("   longest frames, ms:", frames[:5], "| frames over 100 ms:", len(frames))


SCANS = []


def scan(video):
    """Starts the frame scan on the PC and returns at once, so the Thor goes on to the next run; the
    results are printed at the end (a scan takes about 2 s of PC time per second of video)."""
    if not video.exists():
        print("   no recording:", video.name)
        return
    log = video.with_suffix(".scan.txt")
    with open(log, "w", encoding="utf-8") as out:
        p = subprocess.Popen([str(R / "tools/py.cmd"), str(R / "tools/framescan.py"), "scan", str(video), "--start",
                              "120", "--polarity", "dark"], stdout=out, stderr=subprocess.STDOUT)
    SCANS.append((video, log, p))
    print("   scan started in the background:", log.name, flush=True)


def scans_done():
    for video, log, p in SCANS:
        p.wait()
        print(f"== scan of {video.name}")
        for line in log.read_text(encoding="utf-8", errors="replace").strip().splitlines()[-14:]:
            print("   ", line)


idle()
print("battery", battery(), "| seed", args.seed, "| list", args.list, "| out", OUT, flush=True)
seed = R / "private/work/gow1-shaders" / args.seed
HAVE_LIST = args.list != "none"  # "none": only the --hoist-off run
files = [seed / "4D5307D5.fbo.vk.xpso", seed / "4D5307D5.xsh"] + ([Path(args.list)] if HAVE_LIST else [])
for f in files:
    if not f.is_file():
        raise SystemExit(f"missing {f}")
STAGE = "/data/local/tmp/en-night"
sh(f"rm -rf {T} {STAGE}; mkdir -p {T}/shaders/shareable {STAGE}")
for f in files:
    name = "4D5307D5.early.list" if f.suffix == ".list" or f == Path(args.list) else f.name
    a.push(s, str(f), f"{STAGE}/{name}")
    sh(f"cp {STAGE}/{name} {T}/shaders/shareable/{name}")
sh(f"rm -rf {STAGE}; chmod -R g+rwX {T}")
print("on the device:", sh(f"ls -l {T}/shaders/shareable | awk '{{print $5, $NF}}'").strip().replace("\n", " | "), flush=True)

if args.hoist_off:
    idle()
    video = REC / f"ch{args.hoist_off}-today-hoist-off.mkv"
    print(f"== chapter {args.hoist_off}, today's path with hoist_memory_uploads=false, recorded ({battery()})", flush=True)
    # Today's path from the shipped seed only (the list would not be used without libraries anyway).
    sh(f"rm -rf {T}/hoist; mkdir -p {T}/hoist/shaders/shareable; cp {T}/shaders/shareable/4D5307D5.xsh "
       f"{T}/shaders/shareable/4D5307D5.fbo.vk.xpso {T}/hoist/shaders/shareable/; chmod -R g+rwX {T}/hoist")
    line, newest = sweep(args.hoist_off, args.seconds, f"{T}/hoist", TODAY_HOIST_OFF, record=video)
    print(line)
    report(newest)
    scan(video)
    sh(f"rm -rf {T}/hoist")  # the hoist run is over; the all-on runs use {T} itself

if not HAVE_LIST:
    args.chapters = ""
print(f"== first start with everything on: chapter {args.first}, 60 s ({battery()})", flush=True) if HAVE_LIST else None
if HAVE_LIST:
    line, newest = sweep(args.first, "60", T, ALL_ON)
    print(line)
    report(newest)
    if sh(f"grep -c 'Failed to open the Vulkan' {newest}").strip() != "0" or \
            sh(f"grep -cE 'Created [0-9]+ graphics pipelines from Vulkan storage' {newest}").strip() == "0":
        sh(f"rm -rf {T}; rm -f {F}/en_args.txt; echo '--en.env=EN_GOW1_OCCLUSION=record' >> {F}/en_args.txt; echo '--apu.gain=1.6' >> {F}/en_args.txt")
        raise SystemExit("the game did not load the seed (storage not opened); stopped, test folder removed")
    print("   folder after the first start:", sh(f"du -sh {T} | cut -f1").strip(), "| marker:",
          sh(f"cat {T}/shaders/shareable/4D5307D5.early.list.baked").strip(), flush=True)

for chapter in args.chapters.split():
    idle()
    video = REC / f"ch{chapter}-all-on.mkv"
    print(f"== chapter {chapter}, everything on, recorded ({battery()})", flush=True)
    line, newest = sweep(chapter, args.seconds, T, ALL_ON, record=video)
    print(line)
    report(newest)
    scan(video)
print("   folder at the end:", sh(f"du -sh {T} | cut -f1").strip(), flush=True)

sh(f"rm -rf {T}; rm -f {F}/en_args.txt; echo '--en.env=EN_GOW1_OCCLUSION=record' >> {F}/en_args.txt; echo '--apu.gain=1.6' >> {F}/en_args.txt")
print("== Thor done", battery(), "| test folder removed | recordings in", OUT, flush=True)
scans_done()
import shutil  # noqa: E402
for item in sorted(REC.iterdir()):
    shutil.move(str(item), str(OUT / item.name))
REC.rmdir()
print("== done; recordings, scans and strips moved to", OUT)
