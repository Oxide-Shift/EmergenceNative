"""Rank the places a game runs below 30 fps, from the "EN frames 5 s" lines of its logs (SDK 0106).

  frames_rank.py <log or folder> [more ...] [--pc] [--min-windows 2] [--below 28.5] [--top 25]
  frames_rank.py <log or folder> [more ...] --managed     shaders and textures instead of frame rate

--managed (SDK 0117 logs): the places ranked by what should not happen while playing: first-use
compiles (shaders translated + pipelines created), new host textures, existing textures loaded
again, and file reads, each per minute of play there, with the worst 5 s window. A place that
compiles in play is missing from the game's shader seed; textures loaded again in bursts after
arriving are the title's streaming. Two more columns come from the OCCLUSION lines (hitch log
on): answers "hidden" that were wrong (what pops in), and the share of reads answered with the
query's own result. Logs from before SDK 0120 count resolve read-backs in "again"
too (a steady 15-30 a frame); from 0120 on they are taken off.

Each line covers 5 seconds: frames presented, median / p95 / max frame time, frames over 50 and
100 ms, frames in a cinematic, GPU busy and clock, and the place (level and the package last
loaded). Per place this prints: time seen, time below the fps line, the average and worst window,
p95 frame time, frames over 50 / 100 ms per minute, and what bound the slow windows:
  GPU   GPU busy 95% or more in most slow windows (fewer or cheaper passes, resolution, draws)
  CPU   GPU busy under 85% in most slow windows (draw submission, game threads)
  mixed neither
plus how much of the slow time was in a cinematic. With a runtime from SDK 0117 on, a second
row per place gives what its frames were made of ("EN work 5 s"): draws, render passes, resolves
and megapixels resolved per frame, memory uploads per frame, and per minute the first-use
compiles (shaders + pipelines) and textures loaded again (the title changed their memory). Windows of loading (fewer than 30 frames
presented, or no place yet) are counted apart as "loading / stalls". Thor logs only by default:
lines without a GPU reading (PC, "gpu busy -1%") are skipped unless --pc is given.
Private: logs carry level names and the owner's play.
"""
import argparse
import re
import sys
from collections import defaultdict
from pathlib import Path

LINE = re.compile(
    r"^(\S+ \S+) .*EN frames 5 s: presented (\d+), median ([\d.]+) ms, p95 ([\d.]+) ms, max ([\d.]+) ms, "
    r"over 50 ms (\d+), over 100 ms (\d+), cinematic (\d+), gpu busy (-?\d+)%, clock (-?\d+) MHz, place \"([^\"]*)\"")


WORK = re.compile(
    r"EN work 5 s: per frame draws (\d+), passes (\d+), resolves ([\d.]+), transfers ([\d.]+), uploads (\d+), "
    r"submissions ([\d.]+) \| in the window shaders (\d+), pipelines (\d+) \((\d+) queued\), "
    r"textures loaded (\d+) \((\d+) new\), file reads (\d+) \((\d+) KiB\)"
    r"(?: \| per frame resolved ([\d.]+) Mpx, textures loaded ([\d.]+) Mpx)?"
    r"(?: \| of the texture loads, after a resolve (\d+))?")


OCC_JUDGED = re.compile(r"OCCLUSION answers judged 5 s: (\d+) \| hidden but really visible[^:]*: "
                        r"(\d+) (\d+) (\d+) (\d+) (\d+) (\d+) (\d+)")
OCC_OBJECT = re.compile(r"OCCLUSION by object 5 s: (\d+) reads, (\d+) with their own result")
OCC_PLAIN = re.compile(r"OCCLUSION 5 s: (\d+) results, (\d+) answered early, (\d+) of them last known hidden, "
                       r"(\d+) of")


def logs(paths):
    for p in paths:
        p = Path(p)
        if p.is_dir():
            yield from sorted(q for q in p.rglob("*") if q.is_file() and q.suffix in (".log", ".txt"))
        elif p.is_file():
            yield p


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("paths", nargs="+")
    ap.add_argument("--pc", action="store_true")
    ap.add_argument("--min-windows", type=int, default=2)
    ap.add_argument("--below", type=float, default=28.5)
    ap.add_argument("--top", type=int, default=25)
    ap.add_argument("--managed", action="store_true")
    args = ap.parse_args()

    places = defaultdict(list)
    work = defaultdict(list)
    # per place: answers judged, hidden-but-visible, reads, reads with their own result
    occlusion = defaultdict(lambda: [0, 0, 0, 0])
    stalls = defaultdict(int)
    files = 0
    for log in logs(args.paths):
        seen = False
        last_place = None
        occ_place = None
        when_last = ""
        try:
            with open(log, encoding="utf-8", errors="replace") as f:
                for line in f:
                    if occ_place and "OCCLUSION" in line:
                        o = OCC_JUDGED.search(line)
                        if o:
                            occlusion[occ_place][0] += int(o.group(1))
                            occlusion[occ_place][1] += sum(int(o.group(i)) for i in range(2, 9))
                        o = OCC_OBJECT.search(line)
                        if o:
                            occlusion[occ_place][2] += int(o.group(1))
                            occlusion[occ_place][3] += int(o.group(2))
                        o = OCC_PLAIN.search(line)
                        if o and not occlusion[occ_place][0]:
                            # titles without per-object tags: answered early from a "hidden" that was wrong
                            occlusion[occ_place][2] += int(o.group(1))
                            occlusion[occ_place][1] += int(o.group(4))
                        continue
                    if "EN work 5 s" in line and last_place:
                        w = WORK.search(line)
                        if w:
                            g = w.groups()
                            work[last_place].append((int(g[0]), int(g[1]), float(g[2]), int(g[4]),
                                                     int(g[6]) + int(g[7]),
                                                     # existing textures loaded again because the title
                                                     # wrote them (SDK 0120 takes resolve read-backs off)
                                                     max(0, int(g[9]) - int(g[10]) - int(g[15] or 0)),
                                                     float(g[13] or 0), float(g[14] or 0), int(g[10]),
                                                     int(g[12]), log.name, when_last))
                        last_place = None
                        continue
                    if "EN frames 5 s" not in line:
                        continue
                    m = LINE.match(line)
                    if not m:
                        continue
                    when, presented, median, p95, worst, o50, o100, cine, busy, clock, place = m.groups()
                    busy = int(busy)
                    if busy < 0 and not args.pc:
                        continue
                    seen = True
                    presented = int(presented)
                    if presented < 30 or not place:
                        stalls[place or "(no place yet)"] += 1
                        last_place = None
                        continue
                    last_place = place
                    occ_place = place
                    when_last = when
                    places[place].append((presented / 5.0, float(median), float(p95), float(worst), int(o50),
                                          int(o100), int(cine) * 2 >= presented, busy, log.name, when))
        except OSError:
            continue
        files += seen
    if not places:
        sys.exit("no EN frames lines with a GPU reading found (PC logs need --pc)")

    if args.managed:
        rows = []
        for place, w in work.items():
            if len(w) < args.min_windows:
                continue
            mins = len(w) * 5 / 60.0
            worst = max(w, key=lambda x: x[4])
            rows.append((sum(x[4] for x in w), place, mins, sum(x[8] for x in w) / mins,
                         sum(x[5] for x in w) / mins, sum(x[9] for x in w) / mins, worst))
        if not rows:
            sys.exit("no EN work lines found (needs a runtime from SDK 0117 on)")
        rows.sort(key=lambda r: -r[0])
        total = sum(r[0] for r in rows)
        print(f"{files} logs, {sum(r[2] for r in rows):.1f} min of play, {total} first-use compiles in play")
        print(f"{'compiles':>8} {'/min':>6} {'min':>5} {'newtex/m':>8} {'again/m':>8} {'KiB/m':>7} "
              f"{'hid-wrong/m':>11} {'own%':>5}  place  [worst window: compiles, log, time]")
        for compiles, place, mins, new, again, kib, worst in rows[:args.top]:
            occ = occlusion.get(place, [0, 0, 0, 0])
            own = f"{100.0 * occ[3] / occ[2]:5.0f}" if occ[2] and occ[3] else "    -"
            print(f"{compiles:8d} {compiles / mins:6.1f} {mins:5.1f} {new:8.0f} {again:8.0f} {kib:7.0f} "
                  f"{occ[1] / mins:11.0f} {own}  {place}  [{worst[4]}, {worst[10]} {worst[11][-12:]}]")
        print("hid-wrong/m: occlusion answers 'hidden' for objects really visible (pop-in), per minute; "
              "own%: reads answered with the query's own result rather than an older one")
        return

    rows = []
    for place, w in places.items():
        if len(w) < args.min_windows:
            continue
        slow = [x for x in w if x[0] < args.below]
        gpu = sum(1 for x in slow if x[7] >= 95)
        cpu = sum(1 for x in slow if 0 <= x[7] < 85)
        bound = "-" if not slow else "GPU" if gpu * 2 > len(slow) else "CPU" if cpu * 2 > len(slow) else "mixed"
        minutes = len(w) * 5 / 60.0
        worst = min(w, key=lambda x: x[0])
        rows.append((len(slow) * 5, place, len(w) * 5, sum(x[0] for x in w) / len(w), worst,
                     sorted(x[2] for x in w)[len(w) // 2], sum(x[4] for x in w) / minutes,
                     sum(x[5] for x in w) / minutes, bound, sum(1 for x in slow if x[6]) * 5,
                     sum(x[7] for x in slow) / len(slow) if slow else 0))
    rows.sort(key=lambda r: (-r[0], r[3]))
    total = sum(r[2] for r in rows)
    total_slow = sum(r[0] for r in rows)
    print(f"{files} logs, {total / 60:.1f} min in play or cinematics, {total_slow / 60:.1f} min below "
          f"{args.below:g} fps ({100.0 * total_slow / max(total, 1):.0f}%)")
    print(f"{'below':>6} {'seen':>6} {'avg':>5} {'worst':>5} {'p95ms':>6} {'>50/m':>6} {'>100/m':>6} "
          f"{'bound':>5} {'gpu%':>4} {'cine':>5}  place  [worst window: log, time]")
    for slow_s, place, seen_s, avg, worst, p95, o50, o100, bound, cine_s, busy in rows[:args.top]:
        print(f"{slow_s:5d}s {seen_s:5d}s {avg:5.1f} {worst[0]:5.1f} {p95:6.1f} {o50:6.1f} {o100:6.1f} "
              f"{bound:>5} {busy:4.0f} {cine_s:4d}s  {place}  [{worst[8]} {worst[9][-12:]}]")
        w = work.get(place)
        if w:
            n = len(w)
            mins = n * 5 / 60.0
            print(f"{'':13} work/frame: draws {sum(x[0] for x in w) / n:.0f}, passes {sum(x[1] for x in w) / n:.0f}, "
                  f"resolves {sum(x[2] for x in w) / n:.0f} ({sum(x[6] for x in w) / n:.1f} Mpx), uploads "
                  f"{sum(x[3] for x in w) / n:.0f}, textures {sum(x[7] for x in w) / n:.1f} Mpx | per minute: "
                  f"compiles {sum(x[4] for x in w) / mins:.0f}, textures loaded again {sum(x[5] for x in w) / mins:.0f}")
    if stalls:
        print("loading / stalls (windows with fewer than 30 frames, 5 s each):")
        for place, n in sorted(stalls.items(), key=lambda kv: -kv[1])[:8]:
            print(f"  {n * 5:5d}s  {place}")


if __name__ == "__main__":
    main()
