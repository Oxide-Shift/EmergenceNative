"""One-frame pops in a recording: frames that differ from both neighbours while the neighbours agree with each other
(something present or missing for a single frame), and short black-outs. Grey 96x54 at the recording's rate.
pop_scan.py <mkv> [start s] [end s] [threshold]"""
import subprocess, sys
FF = r"C:\dev\EmergenceNative\toolchain\ffmpeg\ffmpeg-9.1-essentials_build\bin\ffmpeg.exe"
path = sys.argv[1]
start = float(sys.argv[2]) if len(sys.argv) > 2 else 0
end = float(sys.argv[3]) if len(sys.argv) > 3 else 1e9
thr = float(sys.argv[4]) if len(sys.argv) > 4 else 6.0
W, H, FPS = 96, 54, 30
p = subprocess.Popen([FF, "-v", "error", "-ss", str(start), "-i", path, "-vf", f"fps={FPS},scale={W}:{H},format=gray", "-f", "rawvideo", "-"],
                     stdout=subprocess.PIPE)
frames = []
while True:
    b = p.stdout.read(W * H)
    if len(b) < W * H or start + len(frames) / FPS > end:
        break
    frames.append(b)
p.kill()


def diff(a, b):  # mean absolute difference, and the share of pixels that moved by more than 24
    s = big = 0
    for x, y in zip(a, b):
        d = x - y if x > y else y - x
        s += d
        big += d > 24
    return s / len(a), big / len(a)


pops = []
for i in range(1, len(frames) - 1):
    dp, bp = diff(frames[i], frames[i - 1])
    if dp < thr:
        continue
    dn, bn = diff(frames[i], frames[i + 1])
    if dn < thr:
        continue
    dd, bd = diff(frames[i - 1], frames[i + 1])
    if dd < min(dp, dn) * 0.5:
        pops.append((round(start + i / FPS, 2), round(dp, 1), round(dn, 1), round(dd, 1), round(100 * min(bp, bn))))
name = path.replace("\\", "/").split("/")[-1]
print(f"{name}: {len(frames)} frames from {start} s, one-frame pops: {len(pops)}")
for t in pops[:80]:
    print(f"   t {t[0]} s: differs {t[1]} / {t[2]} from its neighbours, they differ {t[3]} from each other, {t[4]}% of the picture")
