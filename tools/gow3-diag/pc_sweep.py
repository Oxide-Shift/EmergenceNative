"""Visit campaign chapters on the PC reference build so their shader combinations get recorded.

The Thor accepts combinations recorded on the PC (tools/gow3_shader_seed.py), and the PC can run
in the background on its own monitor, so this fills the shader list without using the device.
For each chapter: start the game with a scripted path through Campaign > Standard > Select
Chapter, let the chapter load, walk and look around for a while, stop the game.

  pc_sweep.py <chapters> [--seconds N] [--x=<start option>] [--shots] [--fight]    chapters as in sweep.py: "0 3 7-13" or "all"

Needs the PC game copy with every chapter unlocked (gow3_config.py apply-pc perf2-unlock) and a
save in slot 1 (the menu path includes the "overwrite slot 1" question). The keys are timed, not
checked: a chapter that did not load simply adds nothing to the list. Afterwards:
  gow3_shader_seed.py take-pc <name>   and   merge ...
"""
import argparse
import os
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
ACTS = [7, 7, 5, 6, 6]  # chapters per act, as in sweep.py
CACHE = HERE.parents[1] / "private/work/gow3-pc/cache/shaders/shareable/4D5308AB.fbo.vk.xpso"


def place(chapter):
    for act, count in enumerate(ACTS):
        if chapter < count:
            return act, chapter
        chapter -= count
    raise SystemExit("chapter numbers go from 0 to 30")


def parse_chapters(words):
    out = []
    for w in words:
        if w == "all":
            out.extend(range(sum(ACTS)))
        elif "-" in w:
            lo, hi = w.split("-")
            out.extend(range(int(lo), int(hi) + 1))
        else:
            out.append(int(w))
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("chapters", nargs="+")
    ap.add_argument("--seconds", type=int, default=150)
    ap.add_argument("--x", action="append", default=[], help="extra start option, e.g. --x=--gpu.vulkan.hitch_log_ms=70")
    ap.add_argument("--raam", action="store_true",
                    help="the chapters are those of RAAM's Shadow (0 to 4; the add-on must be installed in the PC "
                         "copy with its chapters unlocked: +IsAlwaysUnlocked=true in its Xbox360-GearGame.ini)")
    ap.add_argument("--shots", action="store_true", help="take a picture every 12 seconds (captures folder)")
    ap.add_argument("--fight", action="store_true",
                    help="hold the trigger while moving and sweeping the view. It does not get a blind player "
                         "through turret and escort chapters (ch16 still ends in 'Objective failed' after a "
                         "minute), and it must not press A: on that screen the stick has moved the choice to "
                         "'Return to main menu'")
    args = ap.parse_args()
    pc = [sys.executable, str(HERE / "pc.py")]
    for chapter in parse_chapters(args.chapters):
        if args.raam:
            # Campaign > RAAM's Shadow > Select Chapter > slot 1 > overwrite: the five chapters.
            act, index = 0, chapter
            keys = ["start@50", "a@58", "down@61", "down@62", "a@64", "down@67", "down@68", "a@70", "a@74", "a@78"]
            t = 83.0
        else:
            act, index = place(chapter)
            keys = ["start@50", "a@58", "a@62", "down@64", "down@65", "a@67", "a@71", "a@75"]
            t = 80.0
            for _ in range(act):
                keys.append(f"right@{t:g}")
                t += 1.5
            keys.append(f"a@{t:g}")
            t += 5
        for _ in range(index):
            keys.append(f"right@{t:g}")
            t += 1.5
        keys.append(f"a@{t:g}")
        t += 5
        keys.append(f"a@{t:g}")
        before = CACHE.stat().st_size if CACHE.exists() else 0
        subprocess.run(pc + ["launch", *args.x], env=dict(os.environ, EN_GOW3_KEYS=",".join(keys)), check=True,
                       capture_output=True)
        steps = [f"wait:{t + 45:g}"]
        for n in range(args.seconds // 12):
            if args.fight:
                steps += ["up+rt:3000", "rt+look_right:700", "rt+look_left:1400", "rt+look_right:700", "up+rt:2500",
                          "wait:3"] + (["shot"] if args.shots else [])
                continue
            steps += ["up:5000", "look_right:500" if n % 3 == 2 else "wait:1", "up+look_left:1500" if n % 4 == 3 else "wait:1",
                      "wait:4"] + (["shot"] if args.shots else [])
        done = subprocess.run(pc + ["do", *steps], capture_output=True, text=True)
        if args.shots:
            print("\n".join(line for line in done.stdout.splitlines() if line.startswith("shot")), flush=True)
        subprocess.run(pc + ["stop"], capture_output=True)
        time.sleep(3)
        after = CACHE.stat().st_size if CACHE.exists() else 0
        print(f"{'raam' if args.raam else 'ch'}{chapter:02d}: {(after - before) // 68} new combinations", flush=True)


if __name__ == "__main__":
    main()
