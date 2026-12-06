"""Judgment on the Thor: frame rate at one fixed spot for a list of settings configs.

  bench.py <config> [<config> ...] [--seconds N] [--settle S] [--chapter ACT,INDEX] [--x "<options>"]

<config> is a folder under private/work/gowj-config (tools/gowj_config.py build), the word
"original" for the disc's own settings, or "asis" to leave the settings the launcher's Set up
applied untouched (then nothing is restored at the end either). For each one: put the config on the Thor, start the
game through the launcher, Continue the campaign from its newest checkpoint, wait for the
level, then record the display's frame times for N seconds while standing still
(tools/gowj-diag/watch.py) and print the result. The game is ended between configs. At the
end the original settings are put back and the test options file is removed.

Needs: a window on the shared Thor, the game installed, a checkpoint to continue from, and
EN_ADB_SERIAL when another device shares the ADB server. Stops at 10% battery. A picture of
each run is kept under captures/ so a run that measured a menu or a loading screen can be told
apart from one that measured the level: look at them before believing a number.
"""
import re
import subprocess
import sys
import threading
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import adb_client as adb  # noqa: E402

R = Path(__file__).resolve().parents[2]
PY = sys.executable
PKG = "org.emergencenative.frontend"
ROOT = f"/sdcard/Android/data/{PKG}/files/gowj"


def sh(serial, command, timeout=60):
    return adb.stream(serial, "shell:" + command, timeout=timeout).decode(errors="replace")


def tool(*args, capture=False):
    result = subprocess.run([PY, *map(str, args)], cwd=R, capture_output=capture, text=True)
    return result.stdout if capture else ""


def main():
    args = sys.argv[1:]
    seconds, settle = 90, 75
    extra = ""
    if "--x" in args:  # extra start options for every run, e.g. --x=... is not parsed: use --x "<options>"
        i = args.index("--x")
        extra = " " + args[i + 1]
        del args[i:i + 2]
    chapter = None  # --chapter act,index: Select Chapter (needs a config built with unlock-chapters)
    if "--chapter" in args:
        i = args.index("--chapter")
        chapter = tuple(int(v) for v in args[i + 1].split(","))
        del args[i:i + 2]
    move = "--move" in args  # walk, turn and fire while recording (needs a libgowj with --en.keyfile)
    if move:
        args.remove("--move")
    # --first-run: the profile is new (fresh setup, no saves), so after Press Start the game first asks "New to Gears
    # of War?" and then shows the brightness screen; answer both with A before the menu keys (2026-12-06 recording:
    # without this the keys landed in Survival's weapon skins). Without the prompts, these presses would open Campaign.
    first_run = "--first-run" in args
    if first_run:
        args.remove("--first-run")
    profile = "--profile" in args  # a CPU profile (profile.py) and the frame line's counts, after the recording
    if profile:
        args.remove("--profile")
    boot = 50  # --boot S: from the process appearing to the title taking keys (longer with a big seed's PREPARING)
    for flag in ("--seconds", "--settle", "--boot"):
        if flag in args:
            i = args.index(flag)
            value = int(args[i + 1])
            del args[i:i + 2]
            if flag == "--seconds":
                seconds = value
            elif flag == "--settle":
                settle = value
            else:
                boot = value
    if not args:
        raise SystemExit(__doc__)
    serial = adb.pick_device()
    rows = []
    try:
        for config in args:
            level = int(re.search(r"level: (\d+)", sh(serial, "dumpsys battery")).group(1))
            if level <= 10:
                print("Battery at 10%: stopping so the Thor can charge.")
                break
            if config == "asis":
                pass  # whatever the launcher's Set up applied (GowjConfig): measure the shipped state
            elif config == "original":
                tool(R / "tools/gowj_config.py", "restore-thor")
            else:
                tool(R / "tools/gowj_config.py", "apply-thor", config)
            keyfile = f"{ROOT}/en_keys.txt"
            keyopt = f" --en.keyfile={keyfile}" if move else ""
            sh(serial, f": > {keyfile}; echo '--hid.mnk_mode=true{extra}{keyopt}' > {ROOT}/en_args.txt")
            # A start sent while the screen is asleep does not launch the game, and the menu keys
            # below would then go to the launcher: wake it first, and send no keys without a game.
            sh(serial, "input keyevent KEYCODE_WAKEUP")
            time.sleep(2)
            tool(R / "tools/gowj_thor.py", "start")
            # The game can take well over a minute to appear (seen: ~95 s after a launcher update).
            deadline = time.time() + 120
            while time.time() < deadline and not sh(serial, f"pidof {PKG}:game").strip():
                time.sleep(5)
            if not sh(serial, f"pidof {PKG}:game").strip():
                print(f"{config}: the game did not start; no keys sent, stopping.", flush=True)
                break
            time.sleep(boot)  # from the process appearing to the title screen taking keys
            if chapter:
                # As tools/gowj-diag/pc_chapters.py: Campaign, Select Chapter, the save slot and its
                # overwrite question, then the testimony and the section (horizontal lists, 2 s
                # between presses), then start at the difficulty screen.
                act, index = chapter
                keys = ["start", "wait:12"] + (["a", "wait:4", "a", "wait:6"] if first_run else [])
                keys += ["a", "wait:3", "a", "wait:4", "down", "wait:1", "down", "wait:1", "a",
                        "wait:4", "a", "wait:4", "a", "wait:4"]
                keys += ["right", "wait:2"] * act + ["a", "wait:4"]
                keys += ["right", "wait:2"] * index + ["a", "wait:4", "a"]
                tool(R / "tools/gowj_thor.py", "keys", *keys)
            else:
                tool(R / "tools/gowj_thor.py", "keys", "start", "wait:12", "a", "wait:4", "a", "wait:5", "a")
            time.sleep(settle)
            fixed = sh(serial, f"cat {ROOT}/en_hashes.txt.log 2>/dev/null").strip()
            tool(R / "tools/gowj_thor.py", "shot")
            started_at = sh(serial, "date +%H:%M:%S").strip()
            mover = None
            if move:
                # Walk, turn the camera, fire and back up in a loop for the whole recording: the
                # game reads one line at a time from the key file (title_main.cpp, EN_GOWJ_KEYFILE).
                pattern = ["up:2500", "up+look_left:1500", "rt:400", "up+look_right:2000", "rt:400",
                           "look_right:900", "up:2000", "left+look_left:1200", "rt:600", "down:1500",
                           "right+look_right:1200", "look_up:300", "look_down:300"]
                stop_mover = threading.Event()

                def feed():
                    i = 0
                    while not stop_mover.is_set():
                        line = pattern[i % len(pattern)]
                        sh(serial, f"echo '{line}' >> {keyfile}")
                        hold = int(line.split(":")[1])
                        stop_mover.wait(hold / 1000 + 0.15)
                        i += 1

                mover = threading.Thread(target=feed, daemon=True)
                mover.start()
            out = tool(R / "tools/gowj-diag/watch.py", "record", "bench-" + config, "--seconds", seconds, capture=True)
            if mover:
                stop_mover.set()
                mover.join(5)
            average = re.search(r"average ([\d.]+) fps", out)
            gpu = re.search(r"gpu busy average (\d+)%", out)
            hitches = re.search(r"hitches over 100 ms: (\d+)", out)
            combos = re.search(r"new shader combinations compiled: (\d+)", out)
            alive = bool(sh(serial, f"pidof {PKG}:game").strip())
            rows.append((config, average.group(1) if average else "?", gpu.group(1) if gpu else "?",
                         hitches.group(1) if hitches else "?", combos.group(1) if combos else "?",
                         "yes" if alive else "NO", level, fixed or "no hash list"))
            print(f"{config}: {rows[-1][1]} fps, gpu {rows[-1][2]}%, hitches {rows[-1][3]}, new combos {rows[-1][4]}, "
                  f"game alive {rows[-1][5]}, battery {level}%, {rows[-1][7]}", flush=True)
            # What a frame did, from the engine's frame line (needs --x "--gpu.vulkan.hitch_log_ms=34"
            # and only exists for frames over that length): medians of the last 120 lines.
            newest = sh(serial, f"ls -t {ROOT}/logs/gowj_*.log | head -1").strip()
            lines = sh(serial, f"grep HITCH {newest} | tail -120", 60).splitlines() if newest else []
            if lines:
                def median(pattern):
                    values = sorted(int(m.group(1)) for l in lines for m in [re.search(pattern, l)] if m)
                    return values[len(values) // 2] if values else "?"
                print(f"   frame lines {len(lines)}: frame {median(r'HITCH (\d+) ms')} ms, draws {median(r'draws (\d+)')} "
                      f"({median(r'draws \d+ \((\d+) ms')} ms), submissions {median(r'submissions \d+ \((\d+) ms')} ms, "
                      f"copies {median(r'copies (\d+)')}, uploads {median(r'memory uploads (\d+)')}, "
                      f"render passes {median(r'render passes (\d+)')}, transfers {median(r'transfers (\d+)')}, "
                      f"moved ahead {median(r'uploads moved ahead (\d+)')}, GPU wait {median(r'waiting for the GPU (\d+) ms')} ms",
                      flush=True)
            # Slow frames during the recording, split by cause (tools/gowj-diag/hitch_causes.py).
            if newest:
                recent = sh(serial, f"grep -E ' HITCH ' {newest} | awk '$2 >= \"{started_at}\"'", 120)
                local = R / "tmp/gowj-bench-hitches.txt"
                local.write_text(recent, encoding="utf-8")
                causes = tool(R / "tools/gowj-diag/hitch_causes.py", local, capture=True)
                for l in causes.splitlines()[1:3]:
                    print("   hitches" + l.strip().replace("over", " over", 1), flush=True)
            # The wait hooks' own report (perf_hooks.cpp, every 10 s in logs/stdio.txt) and the busiest
            # threads, so a run shows where the render thread's core goes without a profile.
            waits = sh(serial, f"grep 'gowj waits' {ROOT}/logs/stdio.txt | tail -2").strip()
            if waits:
                print("   " + waits.replace("\n", "\n   "), flush=True)
            pid = sh(serial, f"pidof {PKG}:game").strip()
            if pid:
                busy = sh(serial, f"top -H -b -n 1 -p {pid} -o %CPU,CMD -s 1 | tail -n +6 | head -n 4").strip()
                print("   threads: " + " | ".join(" ".join(l.split()) for l in busy.splitlines()), flush=True)
            if profile:
                text = tool(R / "tools/gowj-diag/profile.py", "bench-" + config, capture=True)
                keep = [l for l in text.splitlines() if re.search(r"^\s*\d+\.\d+%|written:|== ", l)]
                print("\n".join(keep[:60]), flush=True)
            tool(R / "tools/gowj_thor.py", "end")
            time.sleep(6)
    finally:
        tool(R / "tools/gowj_thor.py", "end")
        time.sleep(4)
        if any(c != "asis" for c in args):  # only when this run changed the settings
            tool(R / "tools/gowj_config.py", "restore-thor")
        sh(serial, f"rm -f {ROOT}/en_args.txt")
    print("\nconfig          fps    gpu%  hitches  new combos  alive")
    for config, fps, gpu, hitches, combos, alive, _level, _fixed in rows:
        print(f"{config:14} {fps:>5}  {gpu:>5}  {hitches:>7}  {combos:>10}  {alive}")
    print("Original settings are back on the Thor. Check the pictures in captures/ before using the numbers.")


if __name__ == "__main__":
    main()
