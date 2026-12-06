"""Drive the game remotely for diagnosis: keys through the SDK's keyboard-as-gamepad mode.
usage: remote.py <step> [<step> ...]   steps: start a b up down left right walk:<s> hold:<name>:<ms> wait:<s> shot gpu log:<n>
"""
import sys, time
sys.path.insert(0, str(__import__("pathlib").Path(__file__).resolve().parents[1]))
import adb_client as a, env

s = a.pick_device()
# The game runs inside the Emergence Native app (process <app>:game, data in its gow3 folder).
PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gow3"
sh = lambda c, t=60: a.stream(s, "shell:" + c, timeout=t).decode(errors="replace")
KEYS = {"start": 66, "a": 62, "b": 67, "up": 51, "down": 47, "left": 29, "right": 32, "x": 40, "y": 44,
        "lt": 45, "rt": 33, "lb": 8, "rb": 10}
def game_in_front():
    # The game process, not the window focus: the launcher's lower-screen panel holds the focus
    # while a game runs (found by Gears 2, 2026-12-02).
    return bool(sh(f"pidof {PKG}:game").strip())
for step in sys.argv[1:]:
    if step in KEYS:
        # Never type into anything else: the launcher is in front when the game has exited.
        if not game_in_front():
            sys.exit("the game is not in front: no key sent, stopping")
        k = KEYS[step]
        sh(f"input keycombination -t 150 {k} {k}")
        time.sleep(0.6)
    elif step.startswith("walk:"):
        # Hold the left stick forward for that many seconds (W in keyboard-as-gamepad mode).
        if not game_in_front():
            sys.exit("the game is not in front: no key sent, stopping")
        ms = int(float(step[5:]) * 1000)
        sh(f"input keycombination -t {ms} 51 51", 30 + ms // 1000)
    elif step.startswith("hold:"):
        # hold:<name>[+<name>...]:<ms>, names as the single presses plus look_up look_down look_left look_right
        # (right stick; arrow keys in keyboard-as-gamepad mode).
        if not game_in_front():
            sys.exit("the game is not in front: no key sent, stopping")
        _, name, ms = step.split(":")
        table = {**KEYS, "look_up": 19, "look_down": 20, "look_left": 21, "look_right": 22}
        codes = [str(table[n]) for n in name.split("+")]  # several at once: hold:up+rt:3000
        if len(codes) == 1:
            codes *= 2
        sh(f"input keycombination -t {int(ms)} {' '.join(codes)}", 30 + int(ms) // 1000)
        time.sleep(0.35)
    elif step.startswith("wait:"):
        time.sleep(float(step[5:]))
    elif step == "shot":
        p = env.captures_dir() / ("gow3-screen-" + time.strftime("%Y%m%d-%H%M%S") + ".png")
        p.write_bytes(a.stream(s, "exec:screencap -p", timeout=60))
        print("shot", p)
    elif step == "gpu":
        b = sh("cat /sys/class/kgsl/kgsl-3d0/gpubusy").split()
        pid = sh(f"pidof {PKG}:game").strip()
        print("gpu busy %.0f%%" % (100 * int(b[0]) / max(1, int(b[1]))), "pid", pid or "NOT RUNNING")
        if pid:
            print(sh(f"top -H -b -n 1 -d 2 -p {pid} -o TID,%CPU,CMD -s 2 | tail -n +6 | head -6"))
    elif step.startswith("log:"):
        print(sh(f"grep -v -E 'null provider|is not on mount|XFileSector|UPDATE:' $(ls -t {F}/logs/gow3_*.log | head -1) | tail -n {step[4:]} | cut -c1-220"))
