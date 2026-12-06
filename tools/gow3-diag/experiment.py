"""Relaunch with extra settings, continue the campaign by remote keys, and measure the picture.
usage: experiment.py <label> [<extra args string>]
"""
import struct, sys, time
sys.path.insert(0, str(__import__("pathlib").Path(__file__).resolve().parents[1]))
import adb_client as a, env

s = a.pick_device()
PKG = "org.emergencenative.gow3"
F = f"/sdcard/Android/data/{PKG}/files"
sh = lambda c, t=60: a.stream(s, "shell:" + c, timeout=t).decode(errors="replace")
KEYS = {"start": 66, "a": 62}


def key(name, wait):
    k = KEYS[name]
    sh(f"input keycombination -t 150 {k} {k}")
    time.sleep(wait)


def stats():
    raw = a.stream(s, "exec:screencap", timeout=60)
    w, h, fmt = struct.unpack("<III", raw[:12])
    px = raw[len(raw) - w * h * 4:]
    step = 4 * 97  # sample about 1% of the pixels
    r = px[0::step]; g = px[1::step]; b = px[2::step]
    n = len(r)
    mean = (sum(r) / n, sum(g) / n, sum(b) / n)
    lum = [(r[i] + g[i] + b[i]) / 3 for i in range(n)]
    m = sum(lum) / n
    sd = (sum((x - m) ** 2 for x in lum) / n) ** 0.5
    return w, h, mean, sd, max(lum)


def gpu():
    b = sh("cat /sys/class/kgsl/kgsl-3d0/gpubusy").split()
    return 100 * int(b[0]) / max(1, int(b[1]))


label = sys.argv[1]
extra = "--hid.mnk_mode=true " + (sys.argv[2] if len(sys.argv) > 2 else "")
sh(f"am force-stop {PKG}")
sh(f"rm -f {F}/logs/*")
sh(f"am start -n {PKG}/.GameActivity --es en_args '{extra.strip()}'")
time.sleep(44)
key("start", 7)
key("a", 2.5)
key("a", 3.5)
key("a", 1)
time.sleep(34)
pid = sh(f"pidof {PKG}").strip()
w, h, mean, sd, mx = stats()
print(f"{label}: pid {'alive' if pid else 'DEAD'}  mean RGB ({mean[0]:.1f},{mean[1]:.1f},{mean[2]:.1f})  "
      f"luma stddev {sd:.1f}  max {mx:.0f}  gpu {gpu():.0f}%")
if "--shot" in sys.argv:
    p = env.captures_dir() / (f"gow3-exp-{label}-" + time.strftime("%H%M%S") + ".png")
    p.write_bytes(a.stream(s, "exec:screencap -p", timeout=60))
    print("shot", p)
print(sh(f"grep -E ' [WE] gpu|Vulkan|pipeline' {F}/logs/gow3_001.log | grep -v -E 'Created|supported via|Available|device .Adreno|instance API' | tail -n 5 | cut -c1-200"))
