"""Judgment on the PC: does the lights fix (per-object occlusion answers, perf_hooks.cpp) change
anything on screen apart from what it is meant to? Picture sweep over the campaign sections.

  pc_lights_sweep.py [--from N] [--to N] [--points 60,140,220] [--skip 3,5]
  pc_lights_sweep.py compare <a.png> <b.png> [<diff.png>]

For each section (Select Chapter, as tools/gowj-diag/pc_chapters.py) the game runs with
EN_GOWJ_OCCLUSION_FILE set, so the answers can be switched while it runs. At each point (seconds
after the section is picked) three pictures are taken about a second apart: fix ON, fix OFF, fix
ON again, fix OFF again. The fix's own effect is the pixels that differ between ON and OFF in both
pairs while ON agrees with ON2 and OFF with OFF2 (motion fails that). A view is DIFFERS when the
effect forms a patch (a 16x16 tile at least a quarter changed) and "speckle" when it is only
scattered pixels; both keep their four pictures and a difference picture (effect in red). Every view's numbers go into
report.txt. Sections 3 and 5 (Act I sections 4 and 6) lose the GPU on this PC and are skipped
unless --skip is given another list (run them only in a solo slot).

A changed pixel is one whose largest channel difference is over 24 (of 255). The shader list
under private/work/gowj-pc/cache grows as a side effect. Hours long: agree the PC first.
"""
import os
import re
import struct
import subprocess
import sys
import time
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402
import pc_chapters  # noqa: E402

R = Path(__file__).resolve().parents[2]
PY = sys.executable
WORK = R / "private/work/gowj-pc"
MODE_FILE = R / "tmp/gowj-occlusion-mode.txt"
LIMIT = 24


def tool(*args):
    return subprocess.run([PY, *map(str, args)], cwd=R, capture_output=True, text=True).stdout


def read_png(path):
    """8-bit RGB, non-interlaced PNG as written by pc.py (filter 0); other filters are undone too."""
    data = Path(path).read_bytes()
    pos, idat, w, h = 8, b"", 0, 0
    while pos < len(data):
        n, tag = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + n]
        if tag == b"IHDR":
            w, h, depth, colour = struct.unpack(">IIBB", body[:10])
            if depth != 8 or colour != 2:
                raise SystemExit(f"{path}: not 8-bit RGB")
        elif tag == b"IDAT":
            idat += body
        pos += 12 + n
    raw = zlib.decompress(idat)
    stride = w * 3
    out = bytearray(h * stride)
    prev = bytearray(stride)
    for y in range(h):
        f = raw[y * (stride + 1)]
        line = bytearray(raw[y * (stride + 1) + 1:(y + 1) * (stride + 1)])
        if f == 1:
            for i in range(3, stride):
                line[i] = (line[i] + line[i - 3]) & 255
        elif f == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 255
        elif f == 3:
            for i in range(stride):
                line[i] = (line[i] + ((line[i - 3] if i >= 3 else 0) + prev[i]) // 2) & 255
        elif f == 4:
            for i in range(stride):
                a = line[i - 3] if i >= 3 else 0
                b, c = prev[i], prev[i - 3] if i >= 3 else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[i] = (line[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        out[y * stride:(y + 1) * stride] = line
        prev = line
    return w, h, bytes(out)


def write_png(path, w, h, rgb):
    rows = b"".join(b"\x00" + rgb[y * w * 3:(y + 1) * w * 3] for y in range(h))

    def chunk(tag, body):
        return struct.pack(">I", len(body)) + tag + body + struct.pack(">I", zlib.crc32(tag + body) & 0xFFFFFFFF)

    Path(path).write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
                           + chunk(b"IDAT", zlib.compress(rows, 6)) + chunk(b"IEND", b""))


def changed(a, b):
    """Set of pixel indices whose largest channel difference is over LIMIT."""
    w, h, pa = a
    _, _, pb = b
    out = set()
    for i in range(0, w * h * 3, 3):
        if (abs(pa[i] - pb[i]) > LIMIT or abs(pa[i + 1] - pb[i + 1]) > LIMIT
                or abs(pa[i + 2] - pb[i + 2]) > LIMIT):
            out.add(i // 3)
    return out


def diff_picture(path, a, pixels, colour=(255, 40, 40)):
    """The ON picture darkened, with the given pixels painted."""
    w, h, pa = a
    rgb = bytearray(p // 3 for p in pa)
    for p in pixels:
        rgb[p * 3:p * 3 + 3] = bytes(colour)
    write_png(path, w, h, bytes(rgb))


def bbox(pixels, w):
    if not pixels:
        return "-"
    xs = [p % w for p in pixels]
    ys = [p // w for p in pixels]
    return f"x {min(xs)}-{max(xs)} y {min(ys)}-{max(ys)}"


def set_mode(mode):
    MODE_FILE.write_text(mode, encoding="ascii")


def shot(dest):
    out = tool(R / "tools/gowj-diag/pc.py", "do", "shot")
    m = re.search(r"shot (.+\.png)", out)
    if not m:
        return None
    Path(m.group(1).strip()).replace(dest)
    return dest


def main():
    args = sys.argv[1:]
    if args and args[0] == "compare":
        a, b = read_png(args[1]), read_png(args[2])
        px = changed(a, b)
        print(f"{len(px)} changed pixels of {a[0] * a[1]} ({bbox(px, a[0])})")
        if len(args) > 3:
            diff_picture(args[3], a, px)
        return
    first, last, points, skip = 0, 10 ** 6, [60, 140, 220], {3, 5}
    for flag in ("--from", "--to", "--points", "--skip"):
        if flag in args:
            i = args.index(flag)
            value = args[i + 1]
            del args[i:i + 2]
            if flag == "--from":
                first = int(value)
            elif flag == "--to":
                last = int(value)
            elif flag == "--points":
                points = [int(v) for v in value.split(",")]
            else:
                skip = {int(v) for v in value.split(",") if v}
    todo = pc_chapters.sections()
    out = env.captures_dir() / ("gowj-lights-" + time.strftime("%Y%m%d-%H%M%S"))
    out.mkdir(parents=True, exist_ok=True)
    report = out / "report.txt"
    report.write_text("# n label point | on/off on/on off/on changed pixels | both-ways | verdict | where\n",
                      encoding="utf-8")
    os.environ["EN_GOWJ_OCCLUSION_FILE"] = str(MODE_FILE)
    set_mode("object")
    tool(R / "tools/gowj_config.py", "build", "unlock", "--preset", "unlock-chapters")
    tool(R / "tools/gowj_config.py", "apply-pc", "unlock")
    try:
        for n, (act, index, label, _map) in enumerate(todo):
            if n < first or n > last or n in skip:
                continue
            set_mode("object")
            tool(R / "tools/gowj-diag/pc.py", "stop")
            time.sleep(2)
            tool(R / "tools/gowj-diag/pc.py", "launch")
            time.sleep(42)
            keys = ["start", "wait:10", "a", "wait:3", "a", "wait:4", "down", "wait:1", "down", "wait:1", "a", "wait:4",
                    "a", "wait:4", "a", "wait:4"]
            keys += ["right", "wait:2"] * act + ["a", "wait:4"]
            keys += ["right", "wait:2"] * index + ["a", "wait:4", "a"]
            tool(R / "tools/gowj-diag/pc.py", "do", *keys)
            started = time.time()
            for point in points:
                time.sleep(max(0, started + point - time.time()))
                base = out / f"{n:02d}-{label}-{point:03d}"
                files = []
                # Uneven gaps: with equal ones, idle animations that repeat every two of them (a
                # character's breathing pose) line up with the switching and look like an effect.
                for mode, name, gap in (("object", "on", 1.0), ("record", "off", 1.0), ("object", "on2", 1.7),
                                        ("record", "off2", 0.6)):
                    set_mode(mode)
                    time.sleep(gap)
                    files.append(shot(Path(f"{base}-{name}.png")))
                set_mode("object")
                if not all(files):
                    line = f"{n:02d} {label} {point} | no picture (game gone?)"
                else:
                    a, b, c, d = (read_png(p) for p in files)
                    ab, cd = changed(a, b), changed(c, d)
                    ac, bd = changed(a, c), changed(b, d)
                    # The fix's own effect: pixels that differ between ON and OFF in both pairs while
                    # each mode agrees with itself (ON = ON2, OFF = OFF2). Motion fails the last test.
                    effect = (ab & cd) - ac - bd
                    # A surface change is a patch; shimmer that passes the test by chance is scattered.
                    # Densest 16x16 tile: DIFFERS at 64+ of its 256 pixels, "speckle" for more than
                    # 100 scattered pixels (kept and listed too), otherwise "same".
                    tiles = {}
                    for p in effect:
                        key = (p % a[0] // 16, p // a[0] // 16)
                        tiles[key] = tiles.get(key, 0) + 1
                    densest = max(tiles.values(), default=0)
                    verdict = "DIFFERS" if densest >= 64 else "speckle" if len(effect) > 100 else "same"
                    if max(len(ab), len(cd)) > a[0] * a[1] // 4:
                        verdict = "moved"  # the camera or the scene changed (combat, a cutscene): no evidence
                    flagged = verdict != "same"
                    line = (f"{n:02d} {label} {point} | on/off {len(ab)} {len(cd)}  on/on {len(ac)}  off/off {len(bd)} | "
                            f"{len(effect)} densest tile {densest} | {verdict} | {bbox(effect, a[0])}")
                    if flagged:
                        diff_picture(f"{base}-diff.png", a, effect)
                    else:
                        for p in files[1:]:
                            Path(p).unlink()  # keep only the ON picture of an unchanged view
                print(line, flush=True)
                with report.open("a", encoding="utf-8") as f:
                    f.write(line + "\n")
            log = sorted((WORK / "logs").glob("gowj_*.log"), key=lambda p: p.stat().st_mtime)[-1]
            text = log.read_text(encoding="utf-8", errors="replace")
            stdio = WORK / "logs/stdio.txt"  # stderr of the game: the switch lines land here
            text_err = stdio.read_text(encoding="utf-8", errors="replace") if stdio.is_file() else ""
            switches = len(re.findall(r"gowj occlusion mode", text + text_err))
            lost = len(re.findall(r"Graphics device lost", text))
            with report.open("a", encoding="utf-8") as f:
                f.write(f"# {n:02d} switches seen in the log {switches}, device lost {lost}\n")
    finally:
        tool(R / "tools/gowj-diag/pc.py", "stop")
        tool(R / "tools/gowj_config.py", "restore-pc")
        MODE_FILE.unlink(missing_ok=True)
    print("report:", report)


if __name__ == "__main__":
    main()
