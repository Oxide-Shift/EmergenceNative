"""The gate (docs/SHADER_PLAN.md) for Judgment on the Thor: "a cache that knows what was played, then an
area nobody has played". Modelled on Gears 3's tmp/gow3_gate_thor.py.

The stored list is an early snapshot (private/work/gowj-shaders/<snapshot>, default pc-20261129: menus and
Act I, the counterpart of Gears 3's pc-20261128). The areas are sections that snapshot has not seen, one of
each kind, chosen from the campaign pictures of 2026-11-30/12-01:
  outdoor   2,4  Act III s5 (garden, daylight)
  indoor    3,4  Act IV s5 (long hall)
  cutscene  1,1  Act II s2 (a subtitled cutscene at the start)
  fight     4,6  Act V s7 (an enemy-wave defence)
  roomover  2,2  Act III s3, walked for longer ("one room over after playing a while")
Act VI / Aftermath are left out: several of their chapter-select pictures look alike, so their labels are
not trusted yet.

  prime   one short run of an Act I section (default 0,1) per mode on the snapshot, so PREPARING has
          compiled the snapshot's pipelines (and, with libraries, its libraries) and the driver cache is
          saved; the primed folder is kept and every measured run starts from a copy of it
  a       today's behaviour: libraries off, wait budget 0
  a4      the same with the 4 ms wait budget, only to count the draws left out
  b       libraries + early-shader hooks + 4 ms budget

Works in its own folders under the game's files (gowj/cache-gate-test) and removes them; the game's own
cache is not touched. The owner's save folder is copied first and put back at the end (with the game's write
permission restored), and the chapter-unlock settings are applied and replaced by the approved ones at the
end, as tools/gowj-diag/thor_campaign.py does. Stops at the battery floor between runs.
Needs a Thor window booked through the launcher session, EN_ADB_SERIAL, and a set whose libgowj carries
the early-shader hooks and SDK 0072.

usage: gowj_gate_thor.py [--snapshot NAME] [--areas outdoor,indoor,cutscene,fight,roomover]
                         [--runs a,a4,b] [--seconds 90] [--roomover-seconds 240] [--prime 0,1]
                         [--min-battery 25] [--dry]
"""
import argparse
import re
import subprocess
import sys
from pathlib import Path

R = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(R / "tools"))
import adb_client as adb  # noqa: E402

AREAS = {
    "outdoor": ((2, 4), "Act III s5, garden"),
    "indoor": ((3, 4), "Act IV s5, long hall"),
    "cutscene": ((1, 1), "Act II s2, cutscene"),
    "fight": ((4, 6), "Act V s7, enemy waves"),
    "roomover": ((2, 2), "Act III s3, walked longer"),
}
PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gowj"
T = f"{F}/cache-gate-test"
PY = sys.executable
OFF = "--gpu.vulkan.hitch_log_ms=100"
ON = ("--gpu.vulkan.pipeline_libraries=true --gpu.vulkan.pipeline_libraries_optimize=false "
      "--gpu.vulkan.hitch_log_ms=100 --en.env=EN_GOWJ_EARLY_SHADERS=1")
MODES = {
    "a": ("off", OFF + " --gpu.vulkan.async_wait_budget_us=0", "today: libraries off, budget 0"),
    "a4": ("off", OFF + " --gpu.vulkan.async_wait_budget_us=4000", "libraries off, budget 4 ms (counts left-out draws)"),
    "b": ("on", ON + " --gpu.vulkan.async_wait_budget_us=4000", "libraries + early shaders + budget 4 ms"),
    # SDK 0076: in a frame that has translated 8+ new shaders, a draw whose pipeline is still being created
    # waits for it out of this budget.
    "c": ("on", ON + " --gpu.vulkan.async_wait_budget_us=4000 --gpu.vulkan.async_wait_load_frame_ms=3000",
          "b + load-frame wait 3000 ms"),
    # SDK 0080: how many new shaders make a load frame (default 8). Frames over 50 ms are logged here.
    "c2": ("on", ON.replace("hitch_log_ms=100", "hitch_log_ms=50") + " --gpu.vulkan.async_wait_budget_us=4000 "
           "--gpu.vulkan.async_wait_load_frame_ms=3000 --gpu.vulkan.async_wait_load_frame_shaders=2", "c with N=2"),
    "c4": ("on", ON.replace("hitch_log_ms=100", "hitch_log_ms=50") + " --gpu.vulkan.async_wait_budget_us=4000 "
           "--gpu.vulkan.async_wait_load_frame_ms=3000 --gpu.vulkan.async_wait_load_frame_shaders=4", "c with N=4"),
    "c8": ("on", ON.replace("hitch_log_ms=100", "hitch_log_ms=50") + " --gpu.vulkan.async_wait_budget_us=4000 "
           "--gpu.vulkan.async_wait_load_frame_ms=3000", "c with N=8 (default), frames over 50 ms logged"),
    # SDK 0081+: c with the one-time bake of the early-shader list (--list puts the list next to the snapshot).
    "cb": ("on", ON + " --gpu.vulkan.async_wait_budget_us=4000 --gpu.vulkan.async_wait_load_frame_ms=3000 "
           "--gpu.vulkan.early_shaders_bake=true", "c + bake of the early-shader list"),
    # SDK 0082: c with the small-burst cap switched off (compare with plain c, where it is on by default).
    "cnocap": ("on", ON + " --gpu.vulkan.async_wait_budget_us=4000 --gpu.vulkan.async_wait_load_frame_ms=3000 "
               "--gpu.vulkan.async_wait_small_burst_ms=0", "c without the small-burst cap"),
    # Cutscene guarantee (SDK 0079): b with the cinematic wait off / on.
    "bcin0": ("on", ON.replace("hitch_log_ms=100", "hitch_log_ms=50") + " --gpu.vulkan.async_wait_budget_us=4000 "
              "--gpu.vulkan.async_cinematic_wait_ms=0", "b, cinematic wait off"),
    "bcin": ("on", ON.replace("hitch_log_ms=100", "hitch_log_ms=50") + " --gpu.vulkan.async_wait_budget_us=4000 "
             "--gpu.vulkan.async_cinematic_wait_ms=2000", "b, cinematic wait 2000 ms"),
}

ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
ap.add_argument("--snapshot", default="pc-20261129")
ap.add_argument("--areas", default="outdoor,indoor,cutscene,fight,roomover")
ap.add_argument("--runs", default="a,a4,b")
ap.add_argument("--list", default="", help="an early-shader list (4D530A26.early.list) to place next to the snapshot")
ap.add_argument("--also", default="", help="extra modes for some areas, e.g. outdoor=a,fight=a (run first)")
ap.add_argument("--seconds", default="90")
ap.add_argument("--roomover-seconds", default="240")
ap.add_argument("--prime", default="0,1")
ap.add_argument("--min-battery", type=int, default=25)
ap.add_argument("--dry", action="store_true", help="check the inputs and print the plan; touch nothing")
args = ap.parse_args()

snap = R / "private/work/gowj-shaders" / args.snapshot
files = [snap / "4D530A26.fbo.vk.xpso", snap / "4D530A26.xsh"]
for f in files:
    if not f.is_file():
        raise SystemExit(f"missing {f}")
areas = [x for x in args.areas.split(",") if x in AREAS]
wanted = [m for m in args.runs.split(",") if m in MODES]
also = {}
for item in filter(None, args.also.split(",")):
    area_, _, mode_ = item.partition("=")
    if area_ in AREAS and mode_ in MODES:
        also.setdefault(area_, []).append(mode_)


def modes_for(area):
    return also.get(area, []) + [m for m in wanted if m not in also.get(area, [])]


if not areas or not wanted:
    raise SystemExit("nothing to run")
if args.dry:
    print("snapshot", args.snapshot, [f"{f.name} {f.stat().st_size}" for f in files])
    print("prime", args.prime, "modes", sorted({MODES[m][0] for a_ in areas for m in modes_for(a_)}))
    for area in areas:
        for m in modes_for(area):
            secs = args.roomover_seconds if area == "roomover" else args.seconds
            print(f"  {area} {AREAS[area][0]} {m}: {secs} s, {MODES[m][1]}")
    raise SystemExit(0)

s = adb.pick_device()


def sh(cmd, timeout=300):
    return adb.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*a, capture=True):
    r = subprocess.run([PY, *map(str, a)], cwd=R, capture_output=capture, text=True, encoding="utf-8", errors="replace")
    return r.stdout if capture else ""


def battery():
    m = re.search(r"level: (\d+)", sh("dumpsys battery"))
    return int(m.group(1)) if m else 0


def idle():
    if sh(f"pidof {PKG}:game").strip():
        raise SystemExit("a game is running; not starting")


def run(chapter, seconds, folder, options):
    act, index = chapter
    out = tool(R / "tools/gowj-diag/bench.py", "asis", "--chapter", f"{act},{index}", "--seconds", seconds,
               "--move", "--x", f"--app.cache_root={folder} {options}")
    newest = sh(f"ls -t {F}/logs/gowj_*.log | head -1").strip()
    lines = [l for l in out.splitlines() if l.strip()]
    return "\n".join(lines[-2:]), newest


def report(newest, per_minute=False):
    bake = sh(f"grep -h 'EN early shader bake' {newest} | tail -2", timeout=60).strip()
    if bake:
        print("   bake:", " | ".join(l.split("EN early shader bake", 1)[1][:220] for l in bake.splitlines()))
    t = sh(f"grep -E 'EN pipeline|EN early|HITCH|vkCreateGraphicsPipelines failed|device lost|"
           f"pipelines from Vulkan storage|stored shader variants|wait 5 s' {newest}", timeout=120)
    for line in re.findall(r"[^\n]*(?:pipelines from Vulkan storage|stored shader variants)[^\n]*", t):
        print("  ", line[11:23], line.split(" gpu ", 1)[-1][8:][:110])
    W = re.findall(r"(\d\d:\d\d):\d\d\.\d+ [^\n]*wait 5 s: (\d+) made it within the budget, (\d+) left out", t)
    L = re.findall(r"libraries 5 s: (\d+) linked at the draw \((\d+) us in all\), (\d+) sent to the creation "
                   r"threads, (\d+) optimized, (\d+) failed", t)
    v = [sum(int(r_[i]) for r_ in L) for i in range(5)]
    N = re.findall(r"for want of: the vertex library (\d+), the pixel library (\d+), both (\d+)", t)
    waited = sum(int(x) for x in re.findall(r"waited for a part another thread was compiling: (\d+)", t))
    load_wait = sum(int(x) for x in re.findall(r"waited in load frames (\d+) ms", t))
    # 0077/0078 fields of "EN pipeline wait 5 s" (the honest measure).
    cin_wait = sum(int(x) for x in re.findall(r"in cinematics (\d+) ms", t))
    left = sum(int(x) for x in re.findall(r"\| draws left out (\d+);", t))
    shown = sum(int(x) for x in re.findall(r"frames shown with a draw missing (\d+)", t))
    held = sum(int(x) for x in re.findall(r"frames held back (\d+)", t))
    late = [sum(int(m.group(i)) for m in re.finditer(r"up to 50 ms (\d+), 100 ms (\d+), 250 ms (\d+), 500 ms (\d+), longer (\d+)", t))
            for i in range(1, 6)]
    longest_missing = max((int(x) for x in re.findall(r"longest so far (\d+) ms", t)), default=0)
    H = re.findall(r"HITCH (\d+) ms", t)
    print(f"   {newest.split('/')[-1]}: made {sum(int(m) for _, m, _ in W)}, left out {sum(int(o) for _, _, o in W)} | "
          f"linked at the draw {v[0]}, to threads {v[2]}, failed {v[4]} | for want of: vertex "
          f"{sum(int(n[0]) for n in N)}, pixel {sum(int(n[1]) for n in N)}, both {sum(int(n[2]) for n in N)} | "
          f"waited for a part another thread was compiling {waited} | waited in load frames {load_wait} ms | "
          f"hitches over 100 ms {sum(1 for h in H if int(h) > 100)} (worst {max(map(int, H), default=0)} ms) | "
          f"errors {len(re.findall('vkCreateGraphicsPipelines failed|device lost', t))}")
    print(f"   0078: draws left out {left}, frames shown with a draw missing {shown}, frames held back {held} | "
          f"late pipelines by how long missing (<=50/100/250/500/longer ms) {'/'.join(map(str, late))}, longest "
          f"{longest_missing} ms | waited in cinematics {cin_wait} ms | frames over 50 ms "
          f"{sum(1 for h in H if int(h) > 50)}, over 100 ms {sum(1 for h in H if int(h) > 100)}")
    worst = max(re.findall(r"[^\n]*HITCH (\d+) ms[^\n]*", t) and
                [(int(m.group(1)), m.group(0)) for m in re.finditer(r"[^\n]*HITCH (\d+) ms[^\n]*", t)] or [(0, "")])
    if worst[1]:
        detail = re.search(r"pipelines \d+ \([^)]*\), shaders \d+ \(\d+ ms\)", worst[1])
        print(f"   longest frame: {worst[1][11:23]} {worst[0]} ms, {detail.group(0) if detail else ''}")
    if per_minute and W:
        by = {}
        for minute, _, o in W:
            by[minute] = by.get(minute, 0) + int(o)
        print("   left out per minute:", ", ".join(f"{k} {v_}" for k, v_ in by.items()))
        # Frames over the hitch threshold that translated new shaders, per minute: 8+ (the load-frame wait
        # applies) against 1-7 (it does not).
        frames = {}
        for minute, n in re.findall(r"(\d\d:\d\d):\d\d\.\d+ [^\n]*HITCH \d+ ms:[^\n]*shaders (\d+) \(", t):
            n = int(n)
            if n:
                c_ = frames.setdefault(minute, [0, 0, 0, 0])  # 8+, 4-7, 2-3, 1
                c_[0 if n >= 8 else 1 if n >= 4 else 2 if n >= 2 else 3] += 1
        print("   frames with new shaders per minute (8+ / 4-7 / 2-3 / 1):",
              ", ".join(f"{k} {'/'.join(map(str, v_))}" for k, v_ in frames.items()))
    early = re.findall(r"EN early shaders so far: [^\n]*", t)
    if early:
        print("  ", early[-1][24:][:400])


idle()
print("battery", battery(), "| snapshot", args.snapshot, "| areas", areas, "| runs", wanted, flush=True)
print(sh(f"rm -rf {F}/user.bak-judgment; cp -a {F}/user {F}/user.bak-judgment && echo saves-copied").strip())
tool(R / "tools/gowj_config.py", "build", "combounlock", "--preset", "shadows-half+no-ao+no-motionblur+unlock-chapters")
tool(R / "tools/gowj_config.py", "apply-thor", "combounlock")
try:
    # Staged in the shell's own temporary folder and copied from there, then made group-writable:
    # files pushed straight into the app's folder could not be opened for writing by the game (Gears 3,
    # 2026-12-01: "Failed to open the Vulkan pipeline description storage file for writing", the run was
    # an empty-cache run), and shell-made files need g+rwX for the game (as with the save folder).
    STAGE = "/data/local/tmp/en-gate-snapshot-gowj"
    sh(f"rm -rf {T} {STAGE}; mkdir -p {T}/snapshot/shaders/shareable {STAGE}")
    for f in files + ([Path(args.list)] if args.list else []):
        adb.push(s, str(f), f"{STAGE}/{Path(f).name}")
    sh(f"cp {STAGE}/* {T}/snapshot/shaders/shareable/ && rm -rf {STAGE} && chmod -R g+rwX {T}")
    print("snapshot on the device:", sh(f"ls -l {T}/snapshot/shaders/shareable | awk '{{print $1, $5, $NF}}'").strip().replace("\n", " | "))
    prime = tuple(int(x) for x in args.prime.split(","))
    for kind in sorted({MODES[m][0] for a_ in areas for m in modes_for(a_)}):
        idle()
        print(f"== prime ({kind}): section {prime}, 60 s", flush=True)
        sh(f"rm -rf {T}/primed-{kind}; cp -r {T}/snapshot {T}/primed-{kind} && chmod -R g+rwX {T}/primed-{kind}")
        line, newest = run(prime, "60", f"{T}/primed-{kind}", (ON if kind == "on" else OFF) + " --gpu.vulkan.async_wait_budget_us=0")
        print(line)
        report(newest)
        print("   primed folder:", sh(f"du -sh {T}/primed-{kind} | cut -f1").strip(), flush=True)
        # The snapshot must have been loaded and the store must be writable, or every pass is an
        # empty-cache run: stop rather than measure the wrong thing.
        loaded = sh(f"grep -oE 'Created [0-9]+ graphics pipelines from Vulkan storage' {newest} | head -1").strip()
        failed = sh(f"grep -c 'Failed to open the Vulkan' {newest}").strip()
        print(f"   storage check: {loaded or 'no pipelines created from Vulkan storage'}; 'Failed to open' lines {failed}", flush=True)
        if not loaded or failed not in ("", "0"):
            raise SystemExit("the snapshot was not loaded or the store is not writable; stopping (nothing measured)")
    for area in areas:
        chapter, label = AREAS[area]
        secs = args.roomover_seconds if area == "roomover" else args.seconds
        for m in modes_for(area):
            kind, options, mlabel = MODES[m]
            idle()
            level = battery()
            if level <= args.min_battery:
                print(f"Battery at {level}%: stopping so the Thor can charge.", flush=True)
                raise SystemExit(0)
            print(f"== {area} ({label}) {m}: {mlabel} (battery {level})", flush=True)
            sh(f"rm -rf {T}/run; cp -r {T}/primed-{kind} {T}/run && chmod -R g+rwX {T}/run")
            if area == "roomover":  # log frames over 34 ms too, so the burst's frames show their shader counts
                options = options.replace("--gpu.vulkan.hitch_log_ms=100", "--gpu.vulkan.hitch_log_ms=34")
            line, newest = run(chapter, secs, f"{T}/run", options)
            print(line)
            report(newest, per_minute=(area == "roomover"))
            # New pipelines against the primed snapshot: the store grows by one 68-byte record each.
            sizes = sh(f"stat -c %s {T}/primed-{kind}/shaders/shareable/4D530A26.fbo.vk.xpso "
                       f"{T}/run/shaders/shareable/4D530A26.fbo.vk.xpso 2>/dev/null").split()
            if len(sizes) == 2:
                print(f"   new pipelines stored against the primed snapshot: {(int(sizes[1]) - int(sizes[0])) // 68}", flush=True)
finally:
    tool(R / "tools/gowj_thor.py", "end")
    sh(f"rm -rf {T}; rm -f {F}/en_args.txt {F}/en_keys.txt")
    print(sh(f"pidof {PKG}:game || (rm -rf {F}/user && mv {F}/user.bak-judgment {F}/user && "
             f"chmod -R g+rwX {F}/user && echo saves-restored)").strip())
    tool(R / "tools/gowj_config.py", "apply-thor", "combo")
    print("== done, battery", battery(), "| test folders removed", flush=True)
