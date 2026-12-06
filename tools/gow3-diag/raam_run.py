"""Run RAAM's Shadow chapters on the Thor and record them (owner-run; the add-on must be installed).

  raam_run.py <chapters> [--seconds N] [--config NAME ...] [--fight]

chapters: 0 to 4 ("0", "0-4", "0 2"). Chapter 0 is always selectable; the others need the add-on's
chapters unlocked (+IsAlwaysUnlocked=true in its Xbox360-GearGame.ini) or a save that reached them.
--config: engine settings to compare, built with tools/gow3_config.py; each chapter is run once
per config, the config is put on the Thor before the run (the last one stays). Without it the
Thor's current settings are used.
--fight: the scripted player holds the trigger while it walks and looks around.

Each run: the sweep's save set is put in place (as sweep.py does), the game is started through
the Emergence Native app with the hitch log on, Campaign > RAAM's Shadow > Select Chapter, the
chapter is recorded with watch.py, and the engine's long frames are sorted by cause. A run that
is still in a menu after a minute (lost key presses) is repeated, up to three times.
Results: captures/gow3-raam-<time>/ on the bulk drive.
"""
import argparse
import re
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))
import env  # noqa: E402
import sweep  # noqa: E402

FILES = sweep.FILES
OPTIONS = "--hid.mnk_mode=true --gpu.vulkan.hitch_log_ms=70"


def run(dev, chapter, seconds, out, label, fight, extra=""):
    py = [sys.executable]
    if "SWAP-FAILED" in sweep.swap_in(dev, "sweep-base"):
        return "failed: the save folder could not be swapped; nothing was started"
    if not dev.sh(f"ls -d {FILES}/user/{sweep.ADDONS}/4D5308AB/00000002/*/ 2>/dev/null").strip():
        return "failed: RAAM's Shadow is not installed on the device"
    dev.sh("input keyevent 224")
    dev.launch((OPTIONS + " " + extra).strip())
    if not dev.wait_for_title():
        return "title screen not reached"
    if not dev.press_start():
        return "main menu not reached"
    dev.key_seen("a", 5)     # Campaign
    dev.key("down", 1)
    dev.key("down", 1)
    dev.key("a", 4)          # RAAM's Shadow: New, Select Chapter, ...
    dev.key("down", 1)
    dev.key("a", 4)          # Select Chapter
    dev.key("a", 4)          # slot 1
    dev.key("a", 4)          # overwrite
    for _ in range(chapter):
        dev.key("right", 1)
    dev.key("a", 4)          # chapter
    recorder = subprocess.Popen(py + [str(HERE / "watch.py"), "record", label, "--seconds", str(seconds)],
                                stdout=subprocess.PIPE, text=True, encoding="utf-8", errors="replace")
    time.sleep(3)
    dev.key("a", 0)          # difficulty: the chapter starts loading
    t0 = time.time()
    time.sleep(60)
    counts = dev.sh(f"grep 'OCCLUSION 5 s' $(ls -t {FILES}/logs/gow3_*.log | head -1) | tail -n 4")
    seen = [int(m) for m in re.findall(r"OCCLUSION 5 s: (\d+) results", counts)]
    if seen and max(seen) < 300:
        recorder.kill()
        recorder.communicate()
        dev.sh(sweep.STOP)
        time.sleep(4)
        return None
    while time.time() - t0 < seconds - 12:
        if fight:
            for keys, ms in (("51 33", 3500), ("33 22", 250), ("51 33", 3000), ("33 21", 400)):
                if dev.in_front():
                    dev.sh(f"input keycombination -t {ms} {keys}", 30)
            time.sleep(3)
        else:
            dev.walk(5)
            time.sleep(10)
    text = recorder.communicate(timeout=seconds + 120)[0]
    dev.screenshot(out / f"{label}.png")
    hitches = subprocess.run(py + [str(HERE / "hitches.py"), "--thor", "--list", "0", "--skip-seconds", "45"],
                             capture_output=True, text=True, encoding="utf-8", errors="replace").stdout
    dev.sh(sweep.STOP)
    time.sleep(4)
    (out / f"{label}.txt").write_text(text + "\n" + hitches, encoding="utf-8")

    def find(pattern, default="?"):
        m = re.search(pattern, text)
        return m.group(1) if m else default

    minutes = re.findall(r"^\s+(\d+)\s+([\d.]+)\s+\d+\s+\d+\s+\d+\s+(\d+)\s*$", text, re.M)
    tail = "  per minute fps/gpu: " + " ".join(f"{fps}/{gpu}" for _, fps, gpu in minutes) if minutes else ""
    causes = ", ".join(f"{m[0].strip()} {m[1]}" for m in re.findall(r"^\s{2}([a-z][a-z ]+?)\s{2,}(\d+)\s+[\d.]+\s+\d+\s*$", hitches, re.M))
    return (f"{find(r'average ([\d.]+) fps')} fps  28+: {find(r'28 fps\+\): (\d+)%')}%  hitches>100ms: "
            f"{find(r'hitches over 100 ms: (\d+)')}  new combos: {find(r'combinations compiled: (\d+)')}  "
            f"gpu {find(r'gpu busy average (\d+)%')}%{tail}   long frames: {causes or 'none'}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("chapters", nargs="+")
    ap.add_argument("--seconds", type=int, default=150)
    ap.add_argument("--config", action="append", default=[])
    ap.add_argument("--fight", action="store_true")
    ap.add_argument("--x", action="append", default=[],
                    help="engine start options to compare, e.g. --x=--gpu.xenos.msaa_clear_quad_direct=true "
                         "(several in one variant separated by ',--'; 'default' for none); each chapter and "
                         "config is run once per variant")
    args = ap.parse_args()
    chapters = sweep.parse_chapters([c for c in args.chapters])
    dev = sweep.Device()
    out = env.captures_dir() / ("gow3-raam-" + time.strftime("%Y%m%d-%H%M%S"))
    out.mkdir(parents=True)
    rows = []
    try:
        for config in args.config or [None]:
            if config:
                subprocess.run([sys.executable, str(HERE.parent / "gow3_config.py"), "apply-thor", config], check=True,
                               capture_output=True)
            for chapter in chapters:
                if dev.battery() <= 13:
                    dev.sh(sweep.STOP)
                    dev.sh("input keyevent 223")
                    rows.append(f"raam{chapter} not run: battery low, device put to sleep")
                    raise StopIteration
                for n, variant in enumerate(args.x or [""]):
                    extra = "" if variant == "default" else variant.replace(",--", " --")
                    label = f"raam{chapter}" + (f"-{config}" if config else "") + (f"-v{n}" if args.x else "")
                    result = None
                    for attempt in range(3):
                        try:
                            result = run(dev, chapter, args.seconds, out, label, args.fight, extra)
                        except RuntimeError as error:
                            dev.sh(sweep.STOP)
                            result = f"failed: {error}"
                        if result is not None:
                            break
                        print(f"{label}: the chapter did not start (menu), attempt {attempt + 1} of 3", flush=True)
                    rows.append(f"{label}  {result or 'the chapter did not start: still in a menu after three attempts'}"
                                + (f"   {extra or '(defaults)'}" if args.x else ""))
                    print(rows[-1], flush=True)
    except StopIteration:
        pass
    finally:
        dev.sh(sweep.STOP)
        time.sleep(3)
        sweep.swap_out(dev)
        dev.sh(f"rm -f {FILES}/en_args.txt")
    (out / "summary.txt").write_text("\n".join(rows) + "\n", encoding="utf-8")
    print("\n" + "\n".join(rows) + "\nresults:", out)


if __name__ == "__main__":
    main()
