"""Timeline benchmark: launch, continue the campaign, then print fps every few seconds.
usage: bench.py <label> [--x=<extra settings>] [--total N] [--lo A --hi B] [--shot T,T,...] [--nolaunch]
Prints fps every 4 s after the menu keys, the mean over [lo, hi], the mean colour of the screen and of the
doorway area, the hottest thermal zone, then stops the game.
"""
import struct, sys, time, argparse
sys.path.insert(0, str(__import__("pathlib").Path(__file__).resolve().parents[1]))
import adb_client as a, env

ap = argparse.ArgumentParser()
ap.add_argument("label"); ap.add_argument("--x", dest="extra", default="")
ap.add_argument("--total", type=float, default=150)
ap.add_argument("--lo", type=float, default=0); ap.add_argument("--hi", type=float, default=0)
ap.add_argument("--shot", default=""); ap.add_argument("--nolaunch", action="store_true")
ap.add_argument("--keys", default="")
ap.add_argument("--cool", type=float, default=0, help="before launching, wait until the hottest thermal zone is below this many degrees C")
ap.add_argument("--roi", type=int, nargs=4, default=[1400, 450, 1900, 1000], help="x0 y0 x1 y1 of the screen area whose mean green is printed at the end")
ap.add_argument("--small", action="store_true", help="screenshots at one third size")
ap.add_argument("--battery-floor", type=int, default=10, help="do not run at or below this battery level; the device is put to sleep instead")
ap.add_argument("--walk", action="store_true", help="from --lo on, walk forward and back (3 s each) instead of standing")
A = ap.parse_args()
s = a.pick_device()
PKG = "org.emergencenative.gow3"
F = f"/sdcard/Android/data/{PKG}/files"
sh = lambda c, t=60: a.stream(s, "shell:" + c, timeout=t).decode(errors="replace")
KEYS = {"start": 66, "a": 62, "b": 67, "x": 40, "y": 44, "up": 51, "down": 47}
def key(n, w):
    k = KEYS[n]; sh(f"input -d 0 keycombination -t 150 {k} {k}"); time.sleep(w)
def layer():
    for l in sh("dumpsys SurfaceFlinger --list").splitlines():
        if "SurfaceView" in l and PKG in l and "BLAST" in l: return l.strip()
def present_times(L):
    out = []
    for l in sh(f"dumpsys SurfaceFlinger --latency '{L}'").splitlines()[1:]:
        p = l.split()
        if len(p) == 3 and p[1] != "0" and int(p[1]) < 1 << 62: out.append(int(p[1]))
    return out
def shot(tag):
    p = env.captures_dir() / (f"gow3-bench-{A.label}-{tag}.png")
    if not A.small:
        p.write_bytes(a.stream(s, "exec:screencap -p", timeout=60)); print("shot", p, flush=True)
        return
    # One third size PNG written by hand (no imaging library in the toolchain Python).
    import zlib
    raw = a.stream(s, "exec:screencap", timeout=60)
    w, h, _f = struct.unpack("<III", raw[:12]); px = raw[len(raw) - w * h * 4:]
    k = 3; ow, oh = w // k, h // k
    rows = bytearray()
    for y in range(oh):
        line = px[y * k * w * 4:(y * k + 1) * w * 4]
        rows.append(0)
        for c in range(3):
            pass
        rows += bytes(b for x in range(ow) for b in line[x * k * 4:x * k * 4 + 3])
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    p.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", ow, oh, 8, 2, 0, 0, 0)) +
                  chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + chunk(b"IEND", b""))
    print("shot", p, flush=True)

def hottest():
    return max(int(x) for x in sh("cat /sys/class/thermal/thermal_zone*/temp").split() if x.lstrip("-").isdigit()) / 1000
def battery():
    for line in sh("dumpsys battery").splitlines():
        if line.strip().startswith("level:"):
            return int(line.split(":")[1])
    return 100
if battery() <= A.battery_floor:
    # Owner's rule: at 10 % leave the device alone, asleep, so it can charge.
    sh(f"am force-stop {PKG}"); sh("input keyevent 223")
    print(f"BATTERY LOW ({battery()} %): game stopped, device put to sleep, nothing run", flush=True)
    sys.exit(3)
sh("input keyevent 224")
if A.cool and not A.nolaunch:
    sh(f"am force-stop {PKG}")
    waited = 0
    while hottest() > A.cool and waited < 600:
        time.sleep(10); waited += 10
    print(f"cooled to {hottest():.0f} C after {waited} s", flush=True)
if not A.nolaunch:
    sh(f"am force-stop {PKG}"); sh(f"rm -f {F}/logs/*")
    t_launch = time.time()
    sh(f"am start -n {PKG}/.GameActivity --es en_args '{('--hid.mnk_mode=true ' + A.extra).strip()}'")
    # The activity sometimes does not come up (seen right after a force-stop): check and retry once.
    time.sleep(6)
    if not sh(f"pidof {PKG}").strip():
        print("launch did not take, retrying", flush=True)
        sh("input keyevent 224"); time.sleep(2)
        sh(f"am start -n {PKG}/.GameActivity --es en_args '{('--hid.mnk_mode=true ' + A.extra).strip()}'")
        time.sleep(6)
    # Wait for the title screen rather than a fixed time: start-up is black, then white logos,
    # then the dark grey title, and its length varies (longer on Turnip).
    time.sleep(30)
    hits = 0
    for _ in range(50):
        raw = a.stream(s, "exec:screencap", timeout=60)
        px = raw[12:]
        level = sum(px[1::4 * 997]) / max(1, len(px[1::4 * 997]))
        hits = hits + 1 if 35 < level < 100 else 0
        if hits >= 2:
            break
        time.sleep(3)
    print(f"title after {time.time() - t_launch:.0f} s", flush=True)
    time.sleep(2)
    key("start", 7); key("a", 3); key("a", 4); key("a", 1)
    # The title sometimes misses the first press: in the menu or title the GPU is far from busy.
    time.sleep(14)
    g = sh("cat /sys/class/kgsl/kgsl-3d0/gpubusy").split()
    if 100 * int(g[0]) / max(1, int(g[1])) < 85:
        print("not in game yet, pressing again", flush=True)
        key("start", 7); key("a", 3); key("a", 4); key("a", 1)
        time.sleep(14)
t0 = time.time()
L = layer()
shots = [float(x) for x in A.shot.split(",") if x]
keys = [(float(x.split("@")[1]), x.split("@")[0]) for x in A.keys.split(",") if x]
seen = set(); samples = []; stamps = {}; gpu_log = []
def walker():
    time.sleep(max(0.0, A.lo - (time.time() - t0)))
    while time.time() - t0 < A.total:
        for k in (51, 47):  # W, S in keyboard-as-gamepad mode
            sh(f"input -d 0 keycombination -t 3000 {k} {k}", 30)
if A.walk:
    import threading
    threading.Thread(target=walker, daemon=True).start()
last = t0
while time.time() - t0 < A.total:
    time.sleep(2)  # the device keeps 127 frame times: 2 s covers up to 63 fps without losing any
    now = time.time() - t0
    ts = present_times(L)
    for x in ts:
        stamps.setdefault(x, now)
    seen.update(ts)
    if len(ts) > 2:
        span = (ts[-1] - ts[0]) / 1e9
        fps = (len(ts) - 1) / span if span > 0 else 0
        # only the frames of the last 4 s
        cut = ts[-1] - 4_000_000_000
        recent = [t for t in ts if t >= cut]
        f4 = (len(recent) - 1) / ((recent[-1] - recent[0]) / 1e9) if len(recent) > 2 else 0
    else: f4 = 0
    g = sh("cat /sys/class/kgsl/kgsl-3d0/gpubusy").split()
    gp = 100 * int(g[0]) / max(1, int(g[1]))
    clk = int(sh("cat /sys/class/kgsl/kgsl-3d0/gpuclk").strip() or 0) / 1e6
    if A.lo <= now <= A.hi + 4:
        gpu_log.append((gp, clk))
    print(f"t={now:5.0f}  fps {f4:5.1f}  gpu {gp:3.0f}%  {clk:.0f} MHz", flush=True)
    samples.append((now, f4))
    while shots and now >= shots[0]: shot(f"{int(shots.pop(0))}s")
    while keys and now >= keys[0][0]: key(keys.pop(0)[1], 0.3)
if A.hi:
    w = [f for t, f in samples if A.lo <= t <= A.hi]
    w.sort()
    fr = sorted(x for x, seen_at in stamps.items() if A.lo <= seen_at <= A.hi + 4)
    iv = sorted((b - a) / 1e6 for a, b in zip(fr, fr[1:]) if (b - a) < 5e9)
    if iv:
        pick = lambda q: iv[min(len(iv) - 1, int(q * len(iv)))]
        print(f"FRAMES {A.label}: n={len(iv)}  avg {sum(iv)/len(iv):.1f} ms ({1000*len(iv)/sum(iv):.2f} fps)  p50 {pick(.5):.0f}  p95 {pick(.95):.0f}  "
              f"p99 {pick(.99):.0f}  max {iv[-1]:.0f} ms  over 100 ms: {sum(x > 100 for x in iv)}  over 200 ms: {sum(x > 200 for x in iv)}")
    if gpu_log:
        print(f"GPU {A.label}: busy {sum(g for g, c in gpu_log)/len(gpu_log):.0f}%  clock {sum(c for g, c in gpu_log)/len(gpu_log):.0f} MHz (min {min(c for g, c in gpu_log):.0f})  end temp {hottest():.0f} C")
    if fr:
        # Frames per 10 s of the window, to tell a steady rate from a slow start.
        t_first = min(v for v in stamps.values() if A.lo <= v <= A.hi + 4)
        buckets = {}
        for x in fr:
            buckets[int((stamps[x] - A.lo) // 10)] = buckets.get(int((stamps[x] - A.lo) // 10), 0) + 1
        print("BUCKETS " + " ".join(f"{buckets.get(k, 0) / 10:.1f}" for k in range(int((A.hi - A.lo) // 10))), flush=True)
    print(f"RESULT {A.label}: mean {sum(w)/len(w):.2f} fps  median {w[len(w)//2]:.2f}  min {w[0]:.1f} max {w[-1]:.1f}  n={len(w)}")
raw = a.stream(s, "exec:screencap", timeout=60); w, h, f_ = struct.unpack("<III", raw[:12]); px = raw[len(raw) - w * h * 4:]
roi = [px[(y * w + x) * 4 + 1] for y in range(A.roi[1], A.roi[3], 7) for x in range(A.roi[0], A.roi[2], 7)]
print("ROI mean green %.1f" % (sum(roi) / len(roi)))
st = 4 * 97; n = len(px[0::st]); print("MEAN RGB %.1f %.1f %.1f" % (sum(px[0::st]) / n, sum(px[1::st]) / n, sum(px[2::st]) / n))
print("temp", max(int(x) for x in sh("cat /sys/class/thermal/thermal_zone*/temp").split() if x.lstrip("-").isdigit()))
print("battery", battery(), "%")
if not sh(f"pidof {PKG}").strip():
    # The game is gone: show why before the next run clears the logs.
    print("DIED:", sh(f"grep -E ' [EC] ' {F}/logs/gow3_001.log | grep -v -E 'null provider|is not on mount' | tail -n 4 | cut -c1-260").replace("\n", " || "))
    print("DIED logcat:", sh("logcat -d -t 2500 | grep -E 'Fatal signal|Abort message|lowmemory|has died' | tail -n 4 | cut -c1-220").replace("\n", " || "))
print("pid", sh(f"pidof {PKG}").strip() or "DEAD")

sh(f"am force-stop {PKG}")
