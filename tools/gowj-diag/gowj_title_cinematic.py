"""Cutscene guarantee, worst case, on the Thor: Judgment's title screen (its Matinee is an in-engine cinematic
with the director track) from an EMPTY cache folder, so every pipeline it draws is new, in mode b (libraries +
early-shader hooks + 4 ms budget), once with --gpu.vulkan.async_cinematic_wait_ms=0 and once with 2000.
No keys are sent: the game stays on the title screen; no chapter is chosen and nothing is continued. The owner's
save folder is copied first and put back at the end anyway. Works in gowj/cache-cin-test and removes it.
Per run: the cinematic on/off times (EN_GOWJ_CINEMATIC_LOG from stdio.txt) and, from the log, the 0078 fields
summed over the 5 s lines that fall inside the cinematic, waited in cinematics, frames over 100 ms, longest.
Needs a Thor window booked through the launcher and EN_ADB_SERIAL.
  gowj_title_cinematic.py [--seconds 150] [--waits 0,2000]
"""
import re
import sys
import time
from datetime import datetime
from pathlib import Path

R = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(R / "tools"))
import adb_client as adb  # noqa: E402
import subprocess  # noqa: E402

PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gowj"
T = f"{F}/cache-cin-test"
args = sys.argv[1:]
seconds = int(args[args.index("--seconds") + 1]) if "--seconds" in args else 150
waits = (args[args.index("--waits") + 1] if "--waits" in args else "0,2000").split(",")
# --seed NAME --list FILE: start from the shipped seed plus the early-shader list with the bake (primed and baked)
# instead of an empty cache folder.
seed = args[args.index("--seed") + 1] if "--seed" in args else ""
listfile = args[args.index("--list") + 1] if "--list" in args else ""
s = adb.pick_device()


def sh(cmd, timeout=120):
    return adb.stream(s, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def tool(*a):
    return subprocess.run([sys.executable, *map(str, a)], cwd=R, capture_output=True, text=True).stdout


if sh(f"pidof {PKG}:game").strip():
    raise SystemExit("a game is running; not starting")
print("battery", re.search(r"level: (\d+)", sh("dumpsys battery")).group(1), flush=True)
print(sh(f"rm -rf {F}/user.bak-judgment; cp -a {F}/user {F}/user.bak-judgment && echo saves-copied").strip())
try:
    for wait in waits:
        sh(f"rm -rf {T}; mkdir -p {T}/run && chmod -R g+rwX {T}")
        bake = ""
        if seed:
            stage = "/data/local/tmp/en-cin-gowj"
            sh(f"rm -rf {stage}; mkdir -p {stage} {T}/run/shaders/shareable")
            sd = R / "private/work/gowj-shaders" / seed
            for src in [sd / "4D530A26.xsh", sd / "4D530A26.fbo.vk.xpso"] + ([Path(listfile)] if listfile else []):
                name = "4D530A26.early.list" if listfile and src == Path(listfile) else src.name
                adb.push(s, str(src), f"{stage}/{name}")
            sh(f"cp {stage}/* {T}/run/shaders/shareable/ && rm -rf {stage} && chmod -R g+rwX {T}")
            bake = " --gpu.vulkan.early_shaders_bake=true --gpu.vulkan.async_wait_load_frame_ms=3000" if listfile else ""
        opts = (f"--app.cache_root={T}/run --gpu.vulkan.pipeline_libraries=true --gpu.vulkan.pipeline_libraries_optimize=false{bake} "
                f"--gpu.vulkan.async_wait_budget_us=4000 --gpu.vulkan.async_cinematic_wait_ms={wait} --gpu.vulkan.hitch_log_ms=50 "
                f"--en.env=EN_GOWJ_EARLY_SHADERS=1 --en.env=EN_GOWJ_CINEMATIC_LOG=1")
        sh(f"echo '{opts}' > {F}/en_args.txt; input keyevent KEYCODE_WAKEUP")
        time.sleep(2)
        tool(R / "tools/gowj_thor.py", "start")
        time.sleep(seconds)
        tool(R / "tools/gowj_thor.py", "end")
        time.sleep(5)
        log = sh(f"ls -t {F}/logs/gowj_*.log | head -1").strip()
        t = sh(f"grep -E 'EN pipeline wait 5 s|HITCH|EN early shaders so far' {log}", timeout=120)
        cin = sh(f"grep 'gowj cinematic' {F}/logs/stdio.txt", timeout=60)
        ons = re.findall(r"gowj cinematic (\d\d:\d\d:\d\d) (start|end)", cin)
        print(f"== cinematic wait {wait} ms ({log.split('/')[-1]}): cinematic changes {ons}", flush=True)
        # Windows where the cinematic is on (pairs of start .. end; an open one runs to the end of the log).
        spans, on = [], None
        for when, what in ons:
            if what == "start" and on is None:
                on = when
            elif what == "end" and on is not None:
                spans.append((on, when)); on = None
        if on is not None:
            spans.append((on, "23:59:59"))
        inside = lambda hhmmss: any(a <= hhmmss <= b for a, b in spans)
        total = {"left": 0, "shown": 0, "held": 0, "cin": 0, "late>100": 0}
        for line in re.findall(r"[^\n]*EN pipeline wait 5 s[^\n]*", t):
            hh = line[11:19]
            if not inside(hh):
                continue
            g = lambda p: int((re.search(p, line) or [None, "0"])[1])
            total["left"] += g(r"\| draws left out (\d+)")
            total["shown"] += g(r"frames shown with a draw missing (\d+)")
            total["held"] += g(r"frames held back (\d+)")
            total["cin"] += g(r"in cinematics (\d+) ms")
            m = re.search(r"up to 50 ms (\d+), 100 ms (\d+), 250 ms (\d+), 500 ms (\d+), longer (\d+)", line)
            if m:
                total["late>100"] += sum(int(x) for x in m.groups()[2:])
        hitches = [(l[11:19], int(re.search(r"HITCH (\d+) ms", l).group(1))) for l in re.findall(r"[^\n]*HITCH \d+ ms[^\n]*", t)]
        inside_h = [ms for hh, ms in hitches if inside(hh)]
        print(f"   inside the cinematic: draws left out {total['left']}, frames shown with a draw missing {total['shown']}, "
              f"held back {total['held']}, late pipelines missing >100 ms {total['late>100']}, waited in cinematics "
              f"{total['cin']} ms | frames over 100 ms {sum(1 for x in inside_h if x > 100)}, longest {max(inside_h, default=0)} ms",
              flush=True)
finally:
    tool(R / "tools/gowj_thor.py", "end")
    sh(f"rm -rf {T}; rm -f {F}/en_args.txt")
    print(sh(f"pidof {PKG}:game || (rm -rf {F}/user && mv {F}/user.bak-judgment {F}/user && "
             f"chmod -R g+rwX {F}/user && echo saves-restored)").strip())
    print("== done", flush=True)
