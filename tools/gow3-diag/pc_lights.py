"""pc_lights.py [act3ch1|act1ch2] <mode>...: the same cutscene moments under different occlusion answers (PC build).

For each mode (object, record or wait: see EN_GOW3_OCCLUSION in perf_hooks.cpp) start Act III
chapter 1 by scripted keys from the main menu, take a picture every two seconds of its opening
cutscene (a convoy at night: headlights, characters in front of them) and keep the pictures in
captures/lights-<time>/<mode>/. Then print, per picture, the share of near-white pixels and the
difference against the first mode, so pictures where lights show through bodies stand out.
"wait" lets the game wait for every real result: correct, slow, the reference.
Needs the PC copy with all chapters selectable and a save in slot 1. Windowed 960x540.
"""
import os
import subprocess
import sys
import time
import zlib
import struct
from pathlib import Path

D = Path(__file__).resolve().parent
sys.path.insert(0, str(D.parent))
import env  # noqa: E402

# Scenes: menu keys from the title, seconds to the first picture, pictures (every two seconds).
# The menu path is pc_sweep.py's (two "down" to Select Chapter since RAAM's Shadow is installed in
# the PC copy). With one "down", as here until 2026-11-30, every run of either scene played the
# prologue (Marcus's cell) instead: look at the pictures before trusting a comparison.
SCENES = {
    # Act III chapter 1 opening cutscene (a convoy at night, Hoffman in front of headlights).
    "act3ch1": ("start@50,a@58,a@62,down@64,down@65,a@67,a@71,a@75,right@80,right@81.5,a@83,a@88,a@93", 113, 60),
    # Act I chapter 2: its opening plays out, then the player stands still (owner saw floor glare).
    "act1ch2": ("start@50,a@58,a@62,down@64,down@65,a@67,a@71,a@75,a@80,right@85,a@86.5,a@91.5", 150, 40),
}


def read_png(path):
    data = path.read_bytes()
    pos, w, h, raw = 8, 0, 0, b""
    while pos < len(data):
        n = struct.unpack(">I", data[pos:pos + 4])[0]
        tag = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + n]
        if tag == b"IHDR":
            w, h = struct.unpack(">II", body[:8])
        elif tag == b"IDAT":
            raw += body
        pos += 12 + n
    rows = zlib.decompress(raw)
    stride = w * 3 + 1
    return w, h, [rows[y * stride + 1:(y + 1) * stride] for y in range(h)]  # filter 0 as pc.py writes


def stats(path):
    w, h, rows = read_png(path)
    bright = 0
    lum = []
    for y in range(0, h, 2):
        row = rows[y]
        for x in range(0, w * 3, 6):
            v = (row[x] + row[x + 1] + row[x + 2]) // 3
            lum.append(v)
            bright += v > 225
    return 1000 * bright // len(lum), lum


def main():
    args = sys.argv[1:]
    scene = args.pop(0) if args and args[0] in SCENES else "act3ch1"
    keys, first, shots = SCENES[scene]
    # EN_PC_LIGHTS_DELAY=<seconds>: press everything that much later, for a PC busy with other
    # work (the title screen waits; a Start pressed while the game still loads is lost).
    delay = float(os.environ.get("EN_PC_LIGHTS_DELAY", "0"))
    if delay:
        keys = ",".join(f"{k.split('@')[0]}@{float(k.split('@')[1]) + delay:g}" for k in keys.split(","))
        first += delay
    modes = args or ["record", "object", "wait"]
    out = env.captures_dir() / (f"lights-{scene}-" + time.strftime("%Y%m%d-%H%M%S"))
    pc = [sys.executable, str(D / "pc.py")]
    for mode in modes:
        folder = out / mode
        folder.mkdir(parents=True)
        subprocess.run(pc + ["stop"], capture_output=True)
        time.sleep(2)
        # EN_PC_LIGHTS_X: extra start options for an experiment, space separated.
        subprocess.run(pc + ["launch", "--gpu.vulkan.hitch_log_ms=500", *os.environ.get("EN_PC_LIGHTS_X", "").split()],
                       env=dict(os.environ, EN_GOW3_KEYS=keys, EN_GOW3_OCCLUSION=mode), check=True, capture_output=True)
        start = time.time()
        steps = [f"wait:{first}"] + ["shot", "wait:1.6"] * shots
        done = subprocess.run(pc + ["do", *steps], capture_output=True, text=True)
        n = 0
        for line in done.stdout.splitlines():
            if line.startswith("shot "):
                Path(line[5:]).replace(folder / f"{n:02d}.png")
                n += 1
        subprocess.run(pc + ["stop"], capture_output=True)
        print(f"{mode}: {n} pictures in {time.time() - start:.0f} s", flush=True)
    print("picture  " + "  ".join(f"{m:>8} white/1000" for m in modes) + "   mean |difference| to " + modes[0])
    for i in range(shots):
        cells, base = [], None
        for mode in modes:
            p = out / mode / f"{i:02d}.png"
            if not p.is_file():
                cells.append("       -")
                continue
            white, lum = stats(p)
            if base is None:
                base = lum
                cells.append(f"{white:8d}")
            else:
                n = min(len(base), len(lum))
                diff = sum(abs(a - b) for a, b in zip(base[:n], lum[:n])) / max(1, n)
                cells.append(f"{white:8d} ({diff:4.1f})")
        print(f"{i:5d}    " + "  ".join(f"{c:>20}" for c in cells))
    print("pictures:", out)


if __name__ == "__main__":
    main()
