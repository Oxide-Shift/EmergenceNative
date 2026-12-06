import struct, sys, time
sys.path.insert(0, str(__import__("pathlib").Path(__file__).resolve().parents[1]))
import adb_client as a, env

s = a.pick_device()
sh = lambda c, t=60: a.stream(s, "shell:" + c, timeout=t).decode(errors="replace")


def stats():
    raw = a.stream(s, "exec:screencap", timeout=60)
    w, h, fmt = struct.unpack("<III", raw[:12])
    px = raw[len(raw) - w * h * 4:]
    step = 4 * 97
    lum = [(px[i] + px[i + 1] + px[i + 2]) / 3 for i in range(0, len(px) - 3, step)]
    m = sum(lum) / len(lum)
    return m, (sum((x - m) ** 2 for x in lum) / len(lum)) ** 0.5, max(lum)


n = int(sys.argv[1]) if len(sys.argv) > 1 else 12
best = (0, None)
t0 = time.time()
for i in range(n):
    m, sd, mx = stats()
    print(f"t+{time.time()-t0:4.0f}s  mean luma {m:5.1f}  stddev {sd:5.1f}  max {mx:3.0f}", flush=True)
    if mx > 100 and sd > best[0]:
        png = a.stream(s, "exec:screencap -p", timeout=60)
        best = (sd, png)
    time.sleep(1.5)
if best[1]:
    p = env.captures_dir() / ("gow3-series-best-" + time.strftime("%H%M%S") + ".png")
    p.write_bytes(best[1])
    print("most detailed frame saved:", p)
