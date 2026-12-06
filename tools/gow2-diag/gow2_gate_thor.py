"""The gate (docs/SHADER_PLAN.md) for Gears 2 on the Thor: "a cache that knows what was played, then an
area nobody has played". Modelled on Judgment's tools/gowj-diag/gowj_gate_thor.py.

The stored list is an early snapshot (private/work/gow2-shaders/<snapshot>, default
pc-20261130-maps-1-10: menus and the PC sweep of the first ten maps, before chapter 12 was ever
harvested). The areas are maps that snapshot has not seen, one of each kind:
  outdoor   13  Outpost (rain, fences, foliage)
  indoor    22  Nexus (Locust city interior)
  cutscene  17  Leviathan (opens with the Hoffman cutscene close-up)
  fight     28  Sinkhole (Jacinto streets, the heaviest scene measured on the Thor)
  roomover  12  Riftworm, walked for longer ("one room over after playing a while")
Gears 2 has no chapter select: each area is a new Casual campaign whose first chapter loads that map
(tools/gow2_config.py build --start-map N, applied as a test config and removed at the end).

  prime   one run per mode on the snapshot to the title screen, so PREPARING has compiled the
          snapshot's pipelines (and, with libraries, its libraries) and the driver cache is saved; the
          primed folder is kept and every measured run starts from a copy of it
  a       today's behaviour: libraries off, wait budget 0
  a4      the same with the 4 ms wait budget, only to count the draws left out
  b       libraries + early-shader hooks + 4 ms budget
  c       b + the load-frame wait (SDK 0076, --gpu.vulkan.async_wait_load_frame_ms=3000)
  c2      c with --gpu.vulkan.async_wait_load_frame_shaders=2 (SDK 0080), "roomover" only
  (b, c and c2 also switch the cutscene guarantee on: --gpu.vulkan.async_cinematic_wait_ms=2000)

Works in its own folders under the game's files (gow2/cache-gate-test) and removes them; the game's own
cache is not touched. The owner's save folder is moved aside first (each area starts a new campaign) and put
back at the end. Stops at the battery floor between runs. Needs a Thor window booked through the
launcher session, EN_ADB_SERIAL, and a set whose libgow2 carries the early-shader hooks (SDK 0072+).

usage: gow2_gate_thor.py [--snapshot NAME] [--areas outdoor,indoor,cutscene,fight,roomover]
                         [--runs a,b,c,c2] [--seconds 90] [--roomover-seconds 240] [--min-battery 25] [--dry]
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

AREAS = {
    "outdoor": (13, "Outpost"),
    "indoor": (22, "Nexus"),
    "cutscene": (17, "Leviathan, opening cutscene"),
    "fight": (28, "Sinkhole"),
    "roomover": (12, "Riftworm, walked longer"),
}
PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gow2"
T = f"{F}/cache-gate-test"
PY = sys.executable
TITLE = "4D53082D"
OFF = "--gpu.vulkan.hitch_log_ms=100"
ON = ("--gpu.vulkan.pipeline_libraries=true --gpu.vulkan.pipeline_libraries_optimize=false "
      "--gpu.vulkan.hitch_log_ms=100 --en.env=EN_GOW2_EARLY_SHADERS=1 "
      "--gpu.vulkan.async_cinematic_wait_ms=2000")  # the cutscene guarantee (SDK 0079; off in the packs)
MODES = {
    "a": ("off", OFF + " --gpu.vulkan.async_wait_budget_us=0", "today: libraries off, budget 0"),
    "a4": ("off", OFF + " --gpu.vulkan.async_wait_budget_us=4000", "libraries off, budget 4 ms (counts left-out draws)"),
    "b": ("on", ON + " --gpu.vulkan.async_wait_budget_us=4000", "libraries + early shaders + budget 4 ms"),
    # SDK 0076: a frame that has translated 8+ new shaders (a load frame) waits for its pipelines.
    "c": ("on", ON + " --gpu.vulkan.async_wait_budget_us=4000 --gpu.vulkan.async_wait_load_frame_ms=3000",
          "b + load-frame wait 3 s"),
    # SDK 0080: walking into a room mostly brings frames with 2 to 7 new shaders; only for "roomover".
    "c2": ("on", ON + " --gpu.vulkan.async_wait_budget_us=4000 --gpu.vulkan.async_wait_load_frame_ms=3000 "
           "--gpu.vulkan.async_wait_load_frame_shaders=2", "c with load frames from 2 new shaders"),
}
# From the title: Start, Campaign, Casual (the list starts on Casual), then the opening video and the
# map's load. On the Thor the start-map campaigns were playable within 180 s of choosing the
# difficulty (Leviathan, Outpost, Nexus, Sinkhole, 2026-12-01).
MENU = ["wait:10", "start", "wait:6", "a", "wait:5", "a"]
TO_PLAYABLE = 180
CYCLE = ["up:2500", "look_right:900", "wait:6", "lt+rt:1500", "wait:1", "lt+rt:1500", "x", "wait:2", "b",
         "wait:1", "a+up:1500", "left:700", "right:700", "look_up:400", "look_down:400", "wait:2"]  # about 21 s

ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
ap.add_argument("--snapshot", default="pc-20261130-maps-1-10")
ap.add_argument("--areas", default="outdoor,indoor,cutscene,fight,roomover")
ap.add_argument("--runs", default="a,b,c,c2")
ap.add_argument("--seconds", type=int, default=90)
ap.add_argument("--roomover-seconds", type=int, default=240)
ap.add_argument("--min-battery", type=int, default=25)
ap.add_argument("--dry", action="store_true", help="check the inputs and print the plan; touch nothing")
args = ap.parse_args()

snap = R / "private/work/gow2-shaders" / args.snapshot
files = [snap / f"{TITLE}.fbo.vk.xpso", snap / f"{TITLE}.xsh"]
for f in files:
    if not f.is_file():
        raise SystemExit(f"missing {f}")
areas = [x for x in args.areas.split(",") if x in AREAS]
wanted = [m for m in args.runs.split(",") if m in MODES]
if not areas or not wanted:
    raise SystemExit("nothing to run")
if args.dry:
    print("snapshot", args.snapshot, [f"{f.name} {f.stat().st_size}" for f in files])
    print("prime modes", sorted({MODES[m][0] for m in wanted}))
    for area in areas:
        for m in wanted:
            secs = args.roomover_seconds if area == "roomover" else args.seconds
            print(f"  {area} map {AREAS[area][0]} ({AREAS[area][1]}) {m}: {secs} s of play, {MODES[m][1]}")
    raise SystemExit(0)

s = adb.pick_device()


def sh(cmd, timeout=300):
    return adb.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*a):
    r = subprocess.run([PY, *map(str, a)], cwd=R, capture_output=True, text=True, encoding="utf-8", errors="replace")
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


def run(label, folder, options, steps, seconds):
    """Launch Gears 2 by name (watch.py) with the cache root and options, drive it, record frame times.
    Returns the watch.py summary and the game log; refuses to send keys if no new gow2 log appears."""
    sh(f"rm -rf {F}/user")  # a new campaign: the game must not continue a checkpoint
    before = newest_log()
    out = {}
    rec = threading.Thread(target=lambda: out.setdefault("w", tool(
        R / "tools/gow2-diag/watch.py", "record", label, "--launch",
        f"--x=--app.cache_root={folder} {options}", "--seconds", str(seconds))))
    rec.start()
    time.sleep(45)
    log = newest_log()
    if log == before:
        end_game()
        rec.join()
        raise SystemExit("no new gow2 log: the launch did not start Gears 2; stopped, nothing sent")
    picture = ""
    if steps:
        tool(R / "tools/gow2_thor.py", "keys", *steps)
        m = re.search(r"shot (\S+\.png)", tool(R / "tools/gow2_thor.py", "shot"))
        picture = f"\n   picture after play: {m.group(1)}" if m else ""
    end_game()
    rec.join()
    lines = [l for l in out.get("w", "").splitlines() if l.strip()]
    summary = [l for l in lines if "average" in l or "hitches over" in l or "new shader" in l]
    return "\n".join(summary[:3]) + picture, log


def report(newest, per_minute=False):
    t = sh(f"grep -E 'EN pipeline|EN early|HITCH|vkCreateGraphicsPipelines failed|device lost|"
           f"pipelines from Vulkan storage|stored shader variants|wait 5 s' {newest}", timeout=120)
    for line in re.findall(r"[^\n]*(?:pipelines from Vulkan storage|stored shader variants)[^\n]*", t):
        print("  ", line[11:23], line.split(" gpu ", 1)[-1][8:][:110])
    W = re.findall(r"(\d\d:\d\d):\d\d\.\d+ [^\n]*wait 5 s: (\d+) made it within the budget, (\d+) left out", t)
    L = re.findall(r"libraries 5 s: (\d+) linked at the draw \((\d+) us in all\), (\d+) sent to the creation "
                   r"threads, (\d+) optimized, (\d+) failed", t)
    v = [sum(int(r_[i]) for r_ in L) for i in range(5)]
    N = re.findall(r"for want of: the vertex library (\d+), the pixel library (\d+), both (\d+)", t)
    H = re.findall(r"HITCH (\d+) ms", t)
    # SDK 0075: the libraries line ends with how often a draw waited for a part another thread was
    # compiling (no part is compiled twice any more).
    waited = sum(int(x) for x in re.findall(r"waited for a part another thread was compiling: (\d+)", t))
    # SDK 0077/0078: the measure the pass mark is set on (the old "left out" counts about one miss a frame).
    M = re.findall(r"draws left out (\d+); frames shown with a draw missing (\d+), frames held back (\d+); "
                   r"pipelines that came late, by how long their draws were missing: up to 50 ms (\d+), 100 ms (\d+), "
                   r"250 ms (\d+), 500 ms (\d+), longer (\d+); longest so far (\d+) ms; still missing (\d+)", t)
    if M:
        s_ = [sum(int(r_[i]) for r_ in M) for i in range(8)]
        print(f"   missing draws: draws left out {s_[0]}, frames shown with a draw missing {s_[1]}, frames held back "
              f"{s_[2]} | late pipelines by missing time: <=50 ms {s_[3]}, <=100 {s_[4]}, <=250 {s_[5]}, <=500 {s_[6]}, "
              f"longer {s_[7]} | longest {max(int(r_[8]) for r_ in M)} ms | still missing at the end {M[-1][9]}")
    load_wait = sum(int(x) for x in re.findall(r"waited in load frames (\d+) ms", t))
    print(f"   waited for a part another thread was compiling: {waited} | waited in load frames {load_wait} ms")
    print(f"   {newest.split('/')[-1]}: made {sum(int(m) for _, m, _ in W)}, left out {sum(int(o) for _, _, o in W)} | "
          f"linked at the draw {v[0]}, to threads {v[2]}, failed {v[4]} | for want of: vertex "
          f"{sum(int(n[0]) for n in N)}, pixel {sum(int(n[1]) for n in N)}, both {sum(int(n[2]) for n in N)} | "
          f"hitches over 100 ms {sum(1 for h in H if int(h) > 100)} (worst {max(map(int, H), default=0)} ms) | "
          f"errors {len(re.findall('vkCreateGraphicsPipelines failed|device lost', t))}", flush=True)
    if per_minute and W:
        by = {}
        for minute, _, o in W:
            by[minute] = by.get(minute, 0) + int(o)
        print("   left out per minute:", ", ".join(f"{k} {v_}" for k, v_ in by.items()))
    early = re.findall(r"EN early shaders so far: [^\n]*", t)
    if early:
        print("  ", early[-1][24:][:400], flush=True)


idle()
print("battery", battery(), "| snapshot", args.snapshot, "| areas", areas, "| runs", wanted, flush=True)
print(sh(f"if [ -d {F}/user.en-owner ]; then echo BACKUP-EXISTS; else mv {F}/user {F}/user.en-owner && echo saves-moved-aside; fi").strip())
try:
    # Staged in the shell's own temporary folder and copied from there, then made group-writable
    # (Judgment's and Gears 3's fixes: files pushed straight into the app's folder could not be opened
    # for writing by the game).
    STAGE = "/data/local/tmp/en-gate-snapshot-gow2"
    sh(f"rm -rf {T} {STAGE}; mkdir -p {T}/snapshot/shaders/shareable {STAGE}")
    for f in files:
        adb.push(s, str(f), f"{STAGE}/{f.name}")
    sh(f"cp {STAGE}/* {T}/snapshot/shaders/shareable/ && rm -rf {STAGE} && chmod -R g+rwX {T}")
    print("snapshot on the device:", sh(f"ls -l {T}/snapshot/shaders/shareable | awk '{{print $1, $5, $NF}}'").strip().replace("\n", " | "))
    for kind in sorted({MODES[m][0] for m in wanted}):
        idle()
        print(f"== prime ({kind}): to the title screen", flush=True)
        sh(f"rm -rf {T}/primed-{kind}; cp -r {T}/snapshot {T}/primed-{kind} && chmod -R g+rwX {T}/primed-{kind}")
        tool(R / "tools/gow2_config.py", "restore-thor")
        line, newest = run(f"gate-prime-{kind}", f"{T}/primed-{kind}",
                           (ON if kind == "on" else OFF) + " --gpu.vulkan.async_wait_budget_us=0", ["wait:60"], 120)
        print(line)
        report(newest)
        print("   primed folder:", sh(f"du -sh {T}/primed-{kind} | cut -f1").strip(), flush=True)
        loaded = sh(f"grep -oE 'Created [0-9]+ graphics pipelines from Vulkan storage' {newest} | head -1").strip()
        failed = sh(f"grep -c 'Failed to open the Vulkan' {newest}").strip()
        print(f"   storage check: {loaded or 'no pipelines created from Vulkan storage'}; 'Failed to open' lines {failed}", flush=True)
        if not loaded or failed not in ("", "0"):
            raise SystemExit("the snapshot was not loaded or the store is not writable; stopping (nothing measured)")
    for area in areas:
        chapter, label = AREAS[area]
        secs = args.roomover_seconds if area == "roomover" else args.seconds
        tool(R / "tools/gow2_config.py", "build", f"gate-map{chapter}", "--start-map", chapter)
        print(tool(R / "tools/gow2_config.py", "apply-thor", f"gate-map{chapter}").strip()[-60:], flush=True)
        steps = MENU + [f"wait:{TO_PLAYABLE}", "lt:400", "wait:3", "a", "wait:3"] + CYCLE * max(1, secs // 21)
        total = 45 + 21 + TO_PLAYABLE + 10 + 21 * max(1, secs // 21) + 30
        for m in wanted:
            if m == "c2" and area != "roomover":
                continue
            kind, options, mlabel = MODES[m]
            idle()
            level = battery()
            if level <= args.min_battery:
                print(f"Battery at {level}%: stopping so the Thor can charge.", flush=True)
                raise SystemExit(0)
            print(f"== {area} (map {chapter}, {label}) {m}: {mlabel} (battery {level})", flush=True)
            sh(f"rm -rf {T}/run; cp -r {T}/primed-{kind} {T}/run && chmod -R g+rwX {T}/run")
            line, newest = run(f"gate-{area}-{m}", f"{T}/run", options, steps, total)
            print(line)
            report(newest, per_minute=(area == "roomover"))
            sizes = sh(f"stat -c %s {T}/primed-{kind}/shaders/shareable/{TITLE}.fbo.vk.xpso "
                       f"{T}/run/shaders/shareable/{TITLE}.fbo.vk.xpso 2>/dev/null").split()
            if len(sizes) == 2:
                print(f"   new pipelines stored against the primed snapshot: {(int(sizes[1]) - int(sizes[0])) // 68}", flush=True)
finally:
    end_game()
    sh(f"rm -rf {T}; rm -f {F}/en_args.txt")
    tool(R / "tools/gow2_config.py", "restore-thor")
    print(sh(f"pidof {PKG}:game || (if [ -d {F}/user.en-owner ]; then rm -rf {F}/user && mv {F}/user.en-owner {F}/user && echo saves-restored; "
             f"chmod -R g+rwX {F}/user 2>/dev/null; fi)").strip())
    print("== done, battery", battery(), "| test folders removed, original config restored", flush=True)
