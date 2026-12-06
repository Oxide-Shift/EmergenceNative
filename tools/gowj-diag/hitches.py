"""Summarise the engine's hitch log: what caused the long frames of a session.

Start the game with --gpu.vulkan.hitch_log_ms=<ms> (SDK patch 0027; 70 catches every frame that
missed two refreshes at 30 fps). The engine then logs one line per long presented frame with
what it did in it. This reads those lines and sorts the hitches by their most likely cause.

  hitches.py <log file>...        a log of the PC build (private/work/gowj-pc/logs/gowj_NNN.log)
  hitches.py --thor               the newest log on the Thor (existing ADB server only)
  options: --list N               also print the N longest hitches (default 15)
           --skip-seconds S       ignore the first S seconds after the first hitch line
                                  (start-up and menus)

Cause of a hitch, decided in this order (the times are what the engine measured inside the frame):
  shader compile   pipelines were created or queued, or frames were withheld for unfinished ones
  shader translate shaders were translated, and that took at least a quarter of the frame
  texture load     creating and loading textures and copying changed game memory to the GPU took
                   at least a quarter of the frame
  file reads       the game read files for at least a quarter of the frame
  waiting for GPU  the graphics thread was blocked on the graphics chip finishing work for at
                   least half of the frame
  drawing          issuing draws, render-to-texture copies and driver submissions took at least
                   half of the frame (a frame with far more to draw than usual)
  presenting       handing the finished picture to the display took at least half of the frame
  game loading     the graphics thread had nothing to do for at least half of the frame and the
                   game read 64 KiB or more: the game was busy bringing in level data
  game paused      the same without file reads: the game itself produced no frame
  unexplained      none of the above: the time went somewhere the log does not see
"""
import argparse
import re
import sys
from collections import defaultdict
from pathlib import Path

LINE = re.compile(
    r"(\d\d):(\d\d):(\d\d)\.(\d+).*HITCH (\d+) ms: pipelines (\d+) \((\d+) ms, (\d+) queued\), shaders (\d+) \((\d+) ms\), "
    r"textures (\d+) \((\d+) ms\), file reads (\d+) \((\d+) KiB, (\d+) ms\), frames skipped (\d+)(?:, command thread idle (\d+) ms)?"
    r"(?:, memory uploads (\d+) \((\d+) ms\), textures created (\d+) \((\d+) ms\))?"
    r"(?:, game-requested waits (\d+) \((\d+) ms\), presenting (\d+) ms)?"
    r"(?:, memory calls (\d+) \((\d+) ms\))?"
    r"(?:, draws (\d+) \((\d+) ms\), copies (\d+) \((\d+) ms\), submissions (\d+) \((\d+) ms\), waiting for the GPU (\d+) ms)?")


def cause(h):
    if h["pipelines"] or h["queued"] or h["skipped"]:
        return "shader compile"
    if h["shader_ms"] * 4 >= h["ms"]:
        return "shader translate"
    if (h["texture_ms"] + h["create_ms"] + h["upload_ms"]) * 4 >= h["ms"]:
        return "texture load"
    if h["read_ms"] * 4 >= h["ms"]:
        return "file reads"
    if h["gpu_wait_ms"] * 2 >= h["ms"]:
        return "waiting for GPU"
    if (h["draw_ms"] + h["copy_ms"] + h["submission_ms"]) * 2 >= h["ms"]:
        return "drawing"
    if h["present_ms"] * 2 >= h["ms"]:
        return "presenting"
    if (h["idle_ms"] + h["wait_ms"]) * 2 >= h["ms"]:
        # The graphics thread waited for the game most of the frame: the game itself paused.
        return "game loading" if h["read_kib"] >= 64 else "game paused"
    return "unexplained"


def parse(text):
    out = []
    for line in text.splitlines():
        m = LINE.search(line)
        if not m:
            continue
        g = [int(x or 0) for x in m.groups()]
        out.append({"t": g[0] * 3600 + g[1] * 60 + g[2] + g[3] / 10 ** len(m.group(4)), "ms": g[4], "pipelines": g[5],
                    "pipeline_ms": g[6], "queued": g[7], "shaders": g[8], "shader_ms": g[9], "textures": g[10],
                    "texture_ms": g[11], "reads": g[12], "read_kib": g[13], "read_ms": g[14], "skipped": g[15], "idle_ms": g[16], "uploads": g[17], "upload_ms": g[18], "created": g[19], "create_ms": g[20], "waits": g[21], "wait_ms": g[22], "present_ms": g[23], "mem_calls": g[24], "mem_ms": g[25], "draws": g[26], "draw_ms": g[27],
                    "copies": g[28], "copy_ms": g[29], "submissions": g[30], "submission_ms": g[31], "gpu_wait_ms": g[32]})
    return out


def report(name, hitches, list_count, skip_seconds):
    if not hitches:
        print(f"{name}: no hitch lines (was the game started with --gpu.vulkan.hitch_log_ms=70?)")
        return
    t0 = hitches[0]["t"]
    hitches = [h for h in hitches if (h["t"] - t0) % 86400 >= skip_seconds]
    span = ((hitches[-1]["t"] - hitches[0]["t"]) % 86400) / 60 if len(hitches) > 1 else 0
    print(f"{name}: {len(hitches)} long frames over {span:.1f} min")
    groups = defaultdict(list)
    for h in hitches:
        groups[cause(h)].append(h)
    print("  cause              count   total s   longest ms")
    for key, items in sorted(groups.items(), key=lambda kv: -sum(h["ms"] for h in kv[1])):
        print(f"  {key:17s} {len(items):6d}  {sum(h['ms'] for h in items) / 1000:8.1f}   {max(h['ms'] for h in items):8d}")
    if list_count:
        print(f"  the {min(list_count, len(hitches))} longest:")
        for h in sorted(hitches, key=lambda h: -h["ms"])[:list_count]:
            minutes = ((h["t"] - t0) % 86400) / 60
            print(f"    +{minutes:5.1f} min  {h['ms']:5d} ms  {cause(h):16s} pipelines {h['pipelines']} (+{h['queued']} queued, "
                  f"{h['pipeline_ms']} ms), shaders {h['shaders']} ({h['shader_ms']} ms), textures {h['textures']} "
                  f"({h['texture_ms']} ms), reads {h['read_kib']} KiB ({h['read_ms']} ms), skipped {h['skipped']}, idle {h['idle_ms']} ms, uploads {h['uploads']} ({h['upload_ms']} ms), "
                  f"created {h['created']} ({h['create_ms']} ms), game waits {h['waits']} ({h['wait_ms']} ms), present {h['present_ms']} ms, "
                  f"memory calls {h['mem_calls']} ({h['mem_ms']} ms), draws {h['draws']} ({h['draw_ms']} ms), "
                  f"copies {h['copies']} ({h['copy_ms']} ms), submissions {h['submissions']} ({h['submission_ms']} ms), "
                  f"GPU wait {h['gpu_wait_ms']} ms")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("logs", nargs="*")
    ap.add_argument("--thor", action="store_true")
    ap.add_argument("--list", type=int, default=15)
    ap.add_argument("--skip-seconds", type=float, default=0)
    args = ap.parse_args()
    if args.thor:
        sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
        import adb_client as a
        serial = a.pick_device()
        folder = "/sdcard/Android/data/org.emergencenative.frontend/files/gowj/logs"
        newest = a.stream(serial, f"shell:ls -t {folder}/gowj_*.log").decode().split()
        if not newest:
            raise SystemExit("no log on the device")
        text = a.stream(serial, f"shell:grep -h HITCH {newest[0]}", timeout=120).decode(errors="replace")
        report(newest[0].rsplit("/", 1)[-1], parse(text), args.list, args.skip_seconds)
    for name in args.logs:
        report(Path(name).name, parse(Path(name).read_text(encoding="utf-8", errors="replace")), args.list,
               args.skip_seconds)
    if not args.thor and not args.logs:
        print(__doc__)


if __name__ == "__main__":
    main()
