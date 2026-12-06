"""Record a whole play session on the Thor and report how it ran (owner-run, existing ADB server only). Gears 2 copy of tools/gowj-diag/watch.py.

Unlike bench.py (one scene, fixed window) this watches for as long as the game runs, whoever is
playing: every 2 s it reads the display's frame times, the GPU load and clock, and the size of the
game's stored pipeline list, which grows by one record whenever a new shader combination had to be
compiled. The report shows the frame rate over time and puts each hitch next to what happened
around it.

  watch.py record <label> [--launch] [--x "<extra settings>"] [--seconds N]
  watch.py report <file.csv> [--minute]

`record` without --launch attaches to the running game; with it, the game is started (keyboard as
controller, so scripted keys work). It ends when the game exits, after --seconds, or on Ctrl+C, and
never stops the game itself. Data goes to captures/ on the bulk drive.
"""
import argparse
import os
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

PKG = "org.emergencenative.gow2"
FILES = f"/sdcard/Android/data/{PKG}/files"
PROC = PKG
STOP = f"am force-stop {PKG}"
# EN_GOW2_HOST=1: the game runs inside the Emergence Native app from installed packs (host/android),
# as process <app>:game with its data in the app's gow2 folder; it is ended through the app.
HOST = os.environ.get("EN_GOW2_HOST", "1") == "1"  # the default: the development app was removed on 2026-11-29
if HOST:
    PKG = "org.emergencenative.frontend"
    FILES = f"/sdcard/Android/data/{PKG}/files/gow2"
    PROC = PKG + ":game"
    STOP = f"am start -n {PKG}/.MainActivity --es end 1"
XPSO = f"{FILES}/cache/shaders/shareable/4D53082D.fbo.vk.xpso"
HITCH_MS = 100.0
SEP = "=====EN====="


def record(args):
    import adb_client as a
    import env
    s = a.pick_device()

    def sh(c, t=60):
        return a.stream(s, "shell:" + c, timeout=t).decode(errors="replace")

    def battery():
        for line in sh("dumpsys battery").splitlines():
            if line.strip().startswith("level:"):
                return int(line.split(":")[1])
        return 100

    if battery() <= args.battery_floor:
        # Owner's rule: at 10 % leave the device alone, asleep, so it can charge.
        sh(STOP)
        sh("input keyevent 223")
        print("BATTERY LOW: game stopped, device put to sleep, nothing recorded")
        return 3
    if args.launch:
        sh("input keyevent 224")
        sh(STOP)
        extra = ("--hid.mnk_mode=true " + args.extra).strip()
        if HOST:
            # The launcher hosts several games: GameActivity alone resumes the LAST game played, which
            # may be another one (2026-12-01: two "Gears 2" runs started Gears 3 and Gears 1). Start
            # Gears 2 by name, as its Play button does, with the settings in en_args.txt, and remove
            # that file once the game has read it, so it never affects the owner's own play.
            sh(f"echo '{extra}' > {FILES}/en_args.txt")
            sh(f"am start -n {PKG}/.MainActivity --es play gow2")
            for _ in range(30):
                time.sleep(1)
                if sh(f"pidof {PROC}").strip():
                    break
            else:
                sh(f"rm -f {FILES}/en_args.txt")
                print("Gears 2 did not start; nothing recorded")
                return 2
            time.sleep(8)
            sh(f"rm -f {FILES}/en_args.txt")
        else:
            sh(f"am start -n {PKG}/.GameActivity --es en_args '{extra}'")
            time.sleep(6)
    out = env.captures_dir() / f"gow2-watch-{args.label}-{time.strftime('%Y%m%d-%H%M%S')}.csv"
    print("recording to", out, flush=True)

    def layer():
        for line in sh("dumpsys SurfaceFlinger --list").splitlines():
            if "SurfaceView" in line and PKG in line and "BLAST" in line:
                return line.strip()
        return None

    seen = set()
    t0 = time.time()
    current = layer()
    last_slow = 0.0
    temp = batt = 0
    with out.open("w", encoding="ascii", newline="\n") as f:
        f.write("# S,<t>,<gpu busy %>,<gpu MHz>,<stored pipeline bytes>,<hottest C>,<battery %>   F,<t seen>,<present ns>\n")
        try:
            while True:
                time.sleep(2)  # the device keeps 127 frame times: 2 s loses none up to 63 fps
                now = time.time() - t0
                if args.seconds and now > args.seconds:
                    break
                if not current:
                    current = layer()
                reply = sh(f"dumpsys SurfaceFlinger --latency '{current or 'none'}'; echo {SEP}; "
                           f"cat /sys/class/kgsl/kgsl-3d0/gpubusy; echo {SEP}; cat /sys/class/kgsl/kgsl-3d0/gpuclk; "
                           f"echo {SEP}; stat -c %s {XPSO} 2>/dev/null; echo {SEP}; pidof {PROC}").split(SEP)
                if len(reply) < 5:
                    continue
                new = 0
                for line in reply[0].splitlines()[1:]:
                    p = line.split()
                    if len(p) == 3 and p[1] != "0" and int(p[1]) < 1 << 62 and int(p[1]) not in seen:
                        seen.add(int(p[1]))
                        f.write(f"F,{now:.1f},{p[1]}\n")
                        new += 1
                if not new:
                    current = None  # the surface may have been recreated
                g = reply[1].split()
                busy = 100 * int(g[0]) / max(1, int(g[1])) if len(g) == 2 else 0
                clock = int(reply[2].strip() or 0) / 1e6
                stored = int(reply[3].strip() or 0)
                if now - last_slow >= 20:
                    last_slow = now
                    temp = max(int(x) for x in sh("cat /sys/class/thermal/thermal_zone*/temp").split()
                               if x.lstrip("-").isdigit()) / 1000
                    batt = battery()
                    print(f"t={now:6.0f} s  frames so far {len(seen)}  gpu {busy:3.0f}%  {temp:.0f} C  battery {batt}%", flush=True)
                    if batt <= args.battery_floor:
                        sh(STOP)
                        sh("input keyevent 223")
                        print("BATTERY LOW: game stopped, device put to sleep")
                        break
                f.write(f"S,{now:.1f},{busy:.0f},{clock:.0f},{stored},{temp:.0f},{batt}\n")
                f.flush()
                if not reply[4].strip():
                    print("game is no longer running", flush=True)
                    break
        except KeyboardInterrupt:
            pass
    print("recorded", out)
    report(out, False)
    return 0


def load(path):
    frames, samples = [], []
    for line in Path(path).read_text(encoding="ascii").splitlines():
        p = line.split(",")
        if p[0] == "F":
            frames.append((float(p[1]), int(p[2])))
        elif p[0] == "S":
            samples.append(tuple(float(x) for x in p[1:]))
    frames.sort(key=lambda x: x[1])
    return frames, samples


def report(path, per_minute):
    frames, samples = load(path)
    if len(frames) < 3:
        print("no frames recorded")
        return
    # Frame intervals. A gap of more than 5 s is a pause in presenting (loading screen with a
    # frozen picture, the app in the background), counted separately, not as one long frame.
    iv = []
    for (ta, a), (tb, b) in zip(frames, frames[1:]):
        iv.append((tb, (b - a) / 1e6))
    played = [(t, d) for t, d in iv if d < 5000]
    gaps = [(t, d) for t, d in iv if d >= 5000]
    ms = sorted(d for _, d in played)
    total = sum(ms) / 1000

    def pick(q):
        return ms[min(len(ms) - 1, int(q * len(ms)))]

    def share(limit):
        return 100 * sum(d for d in ms if d <= limit) / sum(ms)

    print(f"\nSESSION {Path(path).name}")
    print(f"  presenting for {total / 60:.1f} min, {len(ms)} frames, average {len(ms) / total:.1f} fps")
    print(f"  frame time: median {pick(.5):.0f} ms, 95% under {pick(.95):.0f}, 99% under {pick(.99):.0f}, worst {ms[-1]:.0f} ms")
    print(f"  share of play time in frames of 36 ms or less (28 fps+): {share(36):.0f}%, 50 ms or less (20 fps+): {share(50):.0f}%")
    hitches = [(t, d) for t, d in played if d > HITCH_MS]
    print(f"  hitches over {HITCH_MS:.0f} ms: {len(hitches)} ({60 * len(hitches) / total:.1f} per minute), "
          f"over 250 ms: {sum(d > 250 for _, d in hitches)}; pauses over 5 s: {len(gaps)}")
    # New stored pipelines between consecutive samples.
    record_size = 0
    growth = []
    for (ta, *_a), (tb, *_b) in zip(samples, samples[1:]):
        d = _b[2] - _a[2]
        if d > 0:
            growth.append((tb, d))
    sizes = sorted(set(int(d) for _, d in growth))
    if sizes:
        import math
        record_size = sizes[0]
        for x in sizes:
            record_size = math.gcd(record_size, x)
    new_total = sum(d for _, d in growth) / record_size if record_size else 0
    near = sum(1 for t, _ in hitches if any(abs(t - tg) <= 4 for tg, _ in growth))
    print(f"  new shader combinations compiled: {new_total:.0f}; hitches within 4 s of one: {near} of {len(hitches)}")
    if samples:
        busy = [x[1] for x in samples]
        print(f"  gpu busy average {sum(busy) / len(busy):.0f}%, hottest {max(x[4] for x in samples):.0f} C, "
              f"battery {samples[0][5]:.0f}% -> {samples[-1][5]:.0f}%")
    step = 60 if per_minute else max(60, 60 * int(total / 60 / 30 + 1))
    print(f"\n  per {step // 60} min:   fps   99% ms  hitches  new combos  gpu%")
    end = frames[-1][0]
    k = 0
    while k * step < end:
        lo, hi = k * step, (k + 1) * step
        part = sorted(d for t, d in played if lo <= t < hi)
        if part:
            combos = sum(d for t, d in growth if lo <= t < hi) / record_size if record_size else 0
            g = [x[1] for x in samples if lo <= x[0] < hi]
            print(f"  {lo / 60:6.0f}      {1000 * len(part) / sum(part):5.1f}  {part[min(len(part) - 1, int(.99 * len(part)))]:6.0f}"
                  f"  {sum(d > HITCH_MS for d in part):7d}  {combos:10.0f}  {sum(g) / max(1, len(g)):4.0f}")
        k += 1
    worst = sorted(hitches, key=lambda x: -x[1])[:12]
    if worst:
        print("\n  worst hitches (session time, length, new combos within 4 s):")
        for t, d in sorted(worst):
            combos = sum(x for tg, x in growth if abs(t - tg) <= 4) / record_size if record_size else 0
            print(f"    {int(t // 60):3d}:{int(t % 60):02d}  {d:5.0f} ms  {combos:.0f}")


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("record")
    r.add_argument("label")
    r.add_argument("--launch", action="store_true")
    r.add_argument("--x", dest="extra", default="")
    r.add_argument("--seconds", type=float, default=0)
    r.add_argument("--battery-floor", type=int, default=10)
    p = sub.add_parser("report")
    p.add_argument("file")
    p.add_argument("--minute", action="store_true")
    args = ap.parse_args()
    if args.cmd == "record":
        sys.exit(record(args))
    report(args.file, args.minute)


if __name__ == "__main__":
    main()
