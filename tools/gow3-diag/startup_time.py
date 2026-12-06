"""Time the start-up shader compile on the Thor (owner-run, existing ADB server only).

Starts the game and follows <files>/cache/shaders/startup_progress.txt (SDK patch 0024): when the
progress bar appears, how far it is each few seconds, when it is gone. Prints the engine's own
log lines about the stored pipelines and the driver cache (patch 0025), optionally keeps one
screenshot of the bar, and stops the game.

  startup_time.py [--runs N] [--shot] [--x "<extra start options>"]

Two runs show whether the second start is faster than the first (it should be, once the driver
cache file exists).
"""
import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import adb_client as a  # noqa: E402
import env  # noqa: E402

PKG = "org.emergencenative.gow3"
F = f"/sdcard/Android/data/{PKG}/files"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--runs", type=int, default=2)
    ap.add_argument("--shot", action="store_true")
    ap.add_argument("--x", dest="extra", default="")
    ap.add_argument("--battery-floor", type=int, default=10)
    args = ap.parse_args()
    s = a.pick_device()

    def sh(command, timeout=60):
        return a.stream(s, "shell:" + command, timeout=timeout).decode(errors="replace")

    for run in range(1, args.runs + 1):
        level = int((sh("dumpsys battery | grep level").split(":") + ["100"])[1])
        if level <= args.battery_floor:
            # Owner's rule: at 10 % leave the device alone, asleep, so it can charge.
            sh(f"am force-stop {PKG}; input keyevent 223")
            print("BATTERY LOW: stopped, device put to sleep")
            return
        sh(f"am force-stop {PKG}; rm -f {F}/logs/*; input keyevent 224")
        extra = ("--hid.mnk_mode=true " + args.extra).strip()
        sh(f"am start -n {PKG}/.GameActivity --es en_args '{extra}'")
        t0 = time.time()
        seen = shot_done = False
        last = ""
        next_print = 0.0
        while time.time() - t0 < 600:
            time.sleep(1.0)
            now = time.time() - t0
            progress = sh(f"cat {F}/cache/shaders/startup_progress.txt 2>/dev/null").strip()
            if progress:
                if not seen:
                    print(f"run {run}: bar appeared at {now:.0f} s ({progress})", flush=True)
                seen, last = True, progress
                if now >= next_print:
                    print(f"  {now:4.0f} s  {progress}", flush=True)
                    next_print = now + 10
                if args.shot and not shot_done and now > 8:
                    out = env.captures_dir() / f"gow3-progress-bar-{time.strftime('%Y%m%d-%H%M%S')}.png"
                    out.write_bytes(a.stream(s, "exec:screencap -p", timeout=60))
                    print("  shot", out, flush=True)
                    shot_done = True
            elif seen:
                print(f"run {run}: bar gone at {now:.0f} s (last {last})", flush=True)
                break
            elif now > 90:
                print(f"run {run}: no progress file within 90 s (nothing stored, or an older engine build)")
                break
        time.sleep(3)
        print(sh(f"grep -h -E 'graphics pipelines from Vulkan storage|Driver pipeline cache|Pipeline storage filtering' "
                 f"{F}/logs/gow3_*.log | cut -c25-200").rstrip())
        print("  driver cache file:", sh(f"run-as {PKG} sh -c 'ls -la {F}/cache/shaders/local/ 2>/dev/null'").strip()[-90:])
    sh(f"am force-stop {PKG}")
    print("battery", sh("dumpsys battery | grep level").strip())


if __name__ == "__main__":
    main()
