"""Visit Gears of War campaign chapters on the PC reference build so their shader combinations get recorded.

The disc carries a start checkpoint for every chapter (WarGame/Checkpoints/chapter37.sav ..
chapter69.sav); the game's own checkpoint after New Campaign is byte for byte chapter37.sav. So a
chapter is reached by copying its checkpoint into the save slot and choosing Continue Campaign:
no change to the game files or the executable. For each chapter: copy, start the game, walk the
menus (Campaign > Single Player > Continue Campaign), let the chapter load, walk and look around,
stop. The menu keys are timed, not checked: a chapter that did not load adds nothing.

  pc_sweep.py <chapters> [--seconds N] [--shots] [--fight]     chapters "37 40-45" or "all" (37..69)

Runs with the GPU-assisted validation setting that avoids the device loss at level load on the
PC (docs/GOW1_NOTES.md): Khronos layer from toolchain/deps/vulkan-validation-win64, post-process
descriptor indexing, one instrumented shader. Queries are off (patch 0035 fault, docs/GOW1_NOTES.md).
The recorded list grows in private/work/gow1-pc/cache/shaders/shareable/4D5307D5.fbo.vk.xpso.
The player's checkpoint in slot 1 is set aside first and put back at the end.
"""
import argparse
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
R = HERE.parents[1]
sys.path.insert(0, str(R / "tools"))
import env  # noqa: E402

PC = HERE / "pc.py"
WORK = R / "private/work/gow1-pc"
SLOT = WORK / "user/B13EBABEBABEBABE/4D5307D5/00000001/default_checkpoint.sav"
CACHE = WORK / "cache/shaders/shareable/4D5307D5.fbo.vk.xpso"
LAYER = R / "toolchain/deps/vulkan-validation-win64"
SETTINGS = ["--gpu.vulkan.validation=true", "--gpu.xenos.occlusion_query_enable=false"]
# Walk and look around once the chapter has loaded (presses as in pc.py "do").
TOUR = ["up:4000", "look_left:1500", "up:4000", "look_right:3000", "up:3000", "wait:2", "look_up:600",
        "look_down:1200", "look_up:600", "up+look_left:3000", "up:4000", "down:2000", "look_right:1500"]
# --fight: also aim and hold fire while walking and turning (muzzle flash, tracers, impacts, shell
# casings, enemy hit effects if any are in view). Blind keys cannot aim at enemies, so this is the
# nearest a script gets to combat.
FIGHT = ["lt+rt:3000", "up+rt:3000", "lt+rt+look_left:2000", "up+rt+look_right:3000", "rt:2000",
         "lt+rt+look_right:2000", "up+rt:3000", "lb:300", "wait:1", "rt:2000"]


def gpuav_env():
    e = dict(os.environ)
    e["VK_LAYER_PATH"] = str(LAYER)
    e["VK_KHRONOS_VALIDATION_GPUAV_ENABLE"] = "true"
    e["VK_KHRONOS_VALIDATION_GPUAV_SAFE_MODE"] = "true"
    e["VK_KHRONOS_VALIDATION_GPUAV_SHADER_INSTRUMENTATION"] = "true"
    for k in ("DESCRIPTOR_CHECKS", "BUFFER_ADDRESS_OOB", "VERTEX_ATTRIBUTE_FETCH_OOB", "SHADER_SANITIZER",
              "SHARED_MEMORY_DATA_RACE"):
        e["VK_KHRONOS_VALIDATION_GPUAV_" + k] = "false"
    e["VK_KHRONOS_VALIDATION_GPUAV_POST_PROCESS_DESCRIPTOR_INDEXING"] = "true"
    e["VK_KHRONOS_VALIDATION_GPUAV_DEBUG_MAX_INSTRUMENTATIONS_COUNT"] = "1"
    return e


def chapters(spec):
    if spec == "all":
        return list(range(37, 70))
    out = []
    for part in spec.replace(",", " ").split():
        a, _, b = part.partition("-")
        out += list(range(int(a), int(b or a) + 1))
    return out


def records():
    return max(0, (CACHE.stat().st_size - 12) // 68) if CACHE.is_file() else 0


def early_list_bytes():
    f = CACHE.parent / "4D5307D5.early.list"
    return f.stat().st_size if f.is_file() else 0


def pc(*args, e=None):
    return subprocess.run([sys.executable, str(PC), *args], env=e, capture_output=True, text=True)


def gow1_running():
    out = subprocess.run(["tasklist", "/FI", "IMAGENAME eq gow1.exe", "/NH"], capture_output=True, text=True).stdout
    return "gow1.exe" in out


def stop_and_wait(limit=60):
    """Stop the game and wait until no gow1.exe is left, so two runs never overlap."""
    pc("stop")
    for _ in range(limit):
        if not gow1_running():
            return
        time.sleep(1)
    subprocess.run(["taskkill", "/IM", "gow1.exe", "/F"], capture_output=True)
    time.sleep(2)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("chapters")
    ap.add_argument("--seconds", type=int, default=45, help="time to wait for the chapter to load")
    ap.add_argument("--shots", action="store_true")
    ap.add_argument("--menu-wait", type=float, default=1.0, help="multiply the menu waits (slow menus on a shared GPU)")
    ap.add_argument("--fight", action="store_true", help="also aim and hold fire while walking")
    ap.add_argument("--cache-root", help="cache folder for every run (default private/work/gow1-pc/cache)")
    ap.add_argument("--x", default="", help="extra start options, e.g. \"--gpu.vulkan.early_shaders_record=true\"")
    ap.add_argument("--env", action="append", default=[], help="KEY=VALUE for the game's environment")
    a = ap.parse_args()
    global CACHE
    extra = a.x.split()
    if a.cache_root:
        CACHE = Path(a.cache_root) / "shaders/shareable/4D5307D5.fbo.vk.xpso"
        extra.append(f"--app.cache_root={a.cache_root}")
    disc = env.bulk_root(required=True) / "game-inputs/gow1/disc/WarGame/Checkpoints"
    save = SLOT / "Use"
    kept = WORK / "slot1-kept.sav"
    if save.is_file() and not kept.exists():
        shutil.copy2(save, kept)
    e = gpuav_env()
    for item in a.env:
        k, _, v = item.partition("=")
        e[k] = v
    started = time.time()
    try:
        for n in chapters(a.chapters):
            src = disc / f"chapter{n}.sav"
            if not src.is_file():
                print(f"chapter{n}: no checkpoint on the disc")
                continue
            before = records()
            SLOT.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, save)
            stop_and_wait()
            pc("launch", *SETTINGS, *extra, e=e)
            time.sleep(40)
            m = a.menu_wait  # menus answer slower while other games share the GPU
            steps = ["start", f"wait:{6 * m:g}", "a", f"wait:{4 * m:g}", "a", f"wait:{4 * m:g}", "down:220", f"wait:{1 * m:g}", "a", f"wait:{4 * m:g}", "a",   # Continue Campaign, then Casual
                     f"wait:{a.seconds}"] + (["shot"] if a.shots else []) + TOUR + (FIGHT if a.fight else []) + (["shot"] if a.shots else [])
            r = pc("do", *steps)
            shots = [l.split()[-1] for l in r.stdout.splitlines() if l.startswith("shot ")]
            alive = r.returncode == 0
            stop_and_wait()
            print(f"chapter{n}: {records() - before:+d} combinations (now {records()}), early list "
                  f"{early_list_bytes()} bytes, {int(time.time() - started)} s in"
                  f"{'' if alive else ' [game window gone]'} {' '.join(shots)}", flush=True)
    finally:
        stop_and_wait()
        if kept.is_file():
            shutil.copy2(kept, save)
            kept.unlink()
    return 0


if __name__ == "__main__":
    sys.exit(main())
