"""Judgment on the PC: grow the shader list by moving and fighting through every section.

  pc_shader_sweep.py [--from N] [--to N] [--seconds S] [--skip 3,5] [--force-visible]
  pc_shader_sweep.py --save NAME[,NAME...] [--seconds S] [--force-visible]
  pc_shader_sweep.py --record [--seconds 30]   (also refresh the whole-game bake list, 4D530A26.early.list)

--save: instead of the sections, start from the owner's own checkpoints (mid- and late-chapter
content). Each NAME is a folder under private/work/gowj-checkpoints/ holding the device's whole
save folder (user/<xuid>/4D530A26/...). Its 4D530A26 folder goes into the PC profile's slot, the
game Continues from it, and the PC profile's own saves are put back at the end.
--force-visible: every occlusion query answers "visible" (SDK 0043 EN_OCCLUSION_FORCE=1 with the
record path, since Judgment's per-object answers bypass the SDK's result write), so rooms and
actors that are hidden draw once and their pipelines are compiled.
Every start (section or checkpoint) begins with a slow full turn of the camera before walking.

Standing at a section's start compiles only what that view needs; walking, turning, firing and
the enemies' effects need many more combinations (the Thor compiled 117 in a minute of the owner's
play from a list made standing still). For each section (Select Chapter as pc_chapters.py) this
walks, turns the camera, fires, rolls, reloads and presses A (through prompts) for S seconds
(default 300) through the game's live key file, then goes to the next. Cutscenes play as they come.
At the end the PC store goes into the master list (tools/shader_harvest.py --pc gowj, the master
named in private/work/gowj-shaders/MASTER.txt), and the counts are printed. Sections 3
and 5 (Act I sections 4 and 6) lose the GPU on this PC with --force-visible only (NVIDIA event 153, as
Gears 1's PC-only loss; 2026-12-04: 2 of 2 with it, 0 of 3 without, nothing else on the GPU), so they are
skipped by default only with --force-visible; --skip overrides.
Hours long: agree the PC with the other sessions first.
"""
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import pc_chapters  # noqa: E402

R = Path(__file__).resolve().parents[2]
PY = sys.executable
WORK = R / "private/work/gowj-pc"
KEYFILE = WORK / "keys.txt"
# One loop of moves (name[+name][:hold_ms]); x reloads, b rolls/takes cover, rt fires, lt aims.
PATTERN = ["up:2500", "up+look_left:1500", "lt+rt:900", "up+look_right:2200", "rt:500", "a:150",
           "look_right:900", "up:2500", "b:150", "left+look_left:1200", "lt+rt:1200", "x:150",
           "down:1500", "right+look_right:1500", "up+b:300", "look_up:400", "look_down:400", "a:150",
           "up+look_left:3000", "rt:700", "look_left:1500"]
# A slow full turn of the camera (more than 360 degrees at the default look speed), before walking.
TURN = ["look_right:2500"] * 4
CHECKPOINTS = R / "private/work/gowj-checkpoints"
SLOT = WORK / "user/B13EBABEBABEBABE/4D530A26"  # the PC profile's save folder for Judgment
SLOT_KEEP = WORK / "user-slot-kept-by-sweep"


def feed(seconds):
    """The full turn, then the move pattern for the rest of `seconds`, through the live key file."""
    end = time.time() + seconds
    for i, line in enumerate(TURN + PATTERN * 10 ** 4):
        if time.time() >= end:
            break
        with KEYFILE.open("a", encoding="ascii") as f:
            f.write(line + "\n")
        time.sleep(int(line.split(":")[1]) / 1000 + 0.1)


def lost_count():
    log = sorted((WORK / "logs").glob("gowj_*.log"), key=lambda p: p.stat().st_mtime)[-1]
    return len(re.findall(r"Graphics device lost", log.read_text(encoding="utf-8", errors="replace")))


def put_save(name):
    """Copy checkpoint folder NAME's 4D530A26 folder into the PC profile's slot (the slot's own
    contents are kept once, in SLOT_KEEP, for put_back)."""
    found = sorted((CHECKPOINTS / name).glob("**/4D530A26"))
    found = [p for p in found if (p / "Headers").is_dir() or any(p.glob("0000000*"))]
    if not found:
        raise SystemExit(f"{CHECKPOINTS / name}: no user/<xuid>/4D530A26 save folder in it")
    if not SLOT_KEEP.exists() and SLOT.exists():
        shutil.copytree(SLOT, SLOT_KEEP)
    if SLOT.exists():
        shutil.rmtree(SLOT)
    shutil.copytree(found[0], SLOT)


def put_back():
    if SLOT_KEEP.exists():
        if SLOT.exists():
            shutil.rmtree(SLOT)
        SLOT_KEEP.rename(SLOT)


def tool(*args):
    return subprocess.run([PY, *map(str, args)], cwd=R, capture_output=True, text=True).stdout


def main():
    args = sys.argv[1:]
    first, last, seconds, skip, saves = 0, 10 ** 6, 300, set(), []
    if "--force-visible" in args:
        args.remove("--force-visible")
        skip = {3, 5}
    record = "--record" in args
    if record:
        args.remove("--record")
        os.environ["EN_GOWJ_EARLY_SHADERS"] = "1"
        os.environ["EN_PC_EXTRA_ARGS"] = ("--gpu.vulkan.pipeline_libraries=true "
                                          "--gpu.vulkan.pipeline_libraries_optimize=false "
                                          "--gpu.vulkan.early_shaders_record=true")
        start_record()
        os.environ["EN_GOWJ_OCCLUSION"] = "record"
        os.environ["EN_OCCLUSION_FORCE"] = "1"
    for flag in ("--from", "--to", "--seconds", "--skip", "--save"):
        if flag in args:
            i = args.index(flag)
            value = args[i + 1]
            del args[i:i + 2]
            if flag == "--from":
                first = int(value)
            elif flag == "--to":
                last = int(value)
            elif flag == "--seconds":
                seconds = int(value)
            elif flag == "--skip":
                skip = {int(v) for v in value.split(",") if v}
            else:
                saves = [v for v in value.split(",") if v]
    for name in saves:  # refuse before touching anything
        if not (CHECKPOINTS / name).is_dir():
            raise SystemExit(f"no checkpoint folder {CHECKPOINTS / name}")
    todo = pc_chapters.sections()
    tool(R / "tools/gowj_config.py", "build", "unlock", "--preset", "unlock-chapters")
    tool(R / "tools/gowj_config.py", "apply-pc", "unlock")
    try:
        for name in saves:
            tool(R / "tools/gowj-diag/pc.py", "stop")
            time.sleep(2)
            put_save(name)
            tool(R / "tools/gowj-diag/pc.py", "launch")
            time.sleep(42)
            # Title screen, main menu, Campaign, Continue (as pc_draws.py), then the level loads.
            tool(R / "tools/gowj-diag/pc.py", "do", "start", "wait:10", "a", "wait:3", "a", "wait:4", "a", "wait:55")
            feed(seconds)
            print(f"save {name}: {seconds} s moved, device lost {lost_count()}", flush=True)
        for n, (act, index, label, _map) in enumerate(todo if not saves else []):
            if n < first or n > last or n in skip:
                continue
            tool(R / "tools/gowj-diag/pc.py", "stop")
            time.sleep(2)
            tool(R / "tools/gowj-diag/pc.py", "launch")
            time.sleep(42)
            keys = ["start", "wait:10", "a", "wait:3", "a", "wait:4", "down", "wait:1", "down", "wait:1", "a", "wait:4",
                    "a", "wait:4", "a", "wait:4"]
            keys += ["right", "wait:2"] * act + ["a", "wait:4"]
            keys += ["right", "wait:2"] * index + ["a", "wait:4", "a"]
            tool(R / "tools/gowj-diag/pc.py", "do", *keys)
            feed(seconds)
            print(f"{n:02d} {label}: {seconds} s moved, device lost {lost_count()}", flush=True)
    finally:
        tool(R / "tools/gowj-diag/pc.py", "stop")
        time.sleep(2)
        put_back()
        tool(R / "tools/gowj_config.py", "restore-pc")
    # Into the master list (private/work/gowj-shaders/MASTER.txt) with the shared harvest tool.
    print(tool(R / "tools/shader_harvest.py", "--pc", "gowj").strip())
    if record:
        finish_record()


# --record: the whole-game bake list (SDK 0081 early_shaders_record). The recorder appends every shader the
# hooks hand over to <cache>/shaders/shareable/4D530A26.early.list, once each; the PC cache starts from the
# master's list, and after the harvest the grown list goes into the (new) master seed, so shader_harvest.py
# carries it forward from then on.
SHAREABLE = WORK / "cache/shaders/shareable"
LIST = "4D530A26.early.list"


def master_dir():
    shaders = R / "private/work/gowj-shaders"
    return shaders / (shaders / "MASTER.txt").read_text(encoding="utf-8").split()[0]


def start_record():
    src = master_dir() / LIST
    if not src.is_file():
        raise SystemExit(f"--record: no {LIST} in the master seed {src.parent}")
    SHAREABLE.mkdir(parents=True, exist_ok=True)
    shutil.copy2(src, SHAREABLE / LIST)
    print(f"--record: starting from {src} ({src.stat().st_size} bytes)", flush=True)


def finish_record():
    grown = SHAREABLE / LIST
    dest = master_dir() / LIST
    before = dest.stat().st_size if dest.is_file() else 0
    shutil.copy2(grown, dest)
    print(f"--record: {LIST} {before} -> {grown.stat().st_size} bytes, now in {dest.parent.name}", flush=True)
    grown.unlink()  # the PC cache does not keep a list: a later plain run must not bake it


if __name__ == "__main__":
    main()
