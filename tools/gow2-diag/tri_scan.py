"""Count frames with a black bar touching the left screen edge: in a strip of the left 60 px (grey, 4x180), a run of
2 to 40 rows that is black (< 6) across the strip while the rows just above and below are not. tri_scan.py <mkv>..."""
import os, subprocess, sys
FF = r"C:\dev\EmergenceNative\toolchain\ffmpeg\ffmpeg-9.1-essentials_build\bin\ffmpeg.exe"
W, H, FPS = 4, 180, 30
START = float(os.environ.get("TRI_START", "110"))  # roams skip the opening; cutscene recordings use 0
for path in sys.argv[1:]:
    p = subprocess.Popen([FF, "-v", "error", "-ss", str(START), "-i", path, "-vf", f"fps={FPS},crop=60:ih:0:0,scale={W}:{H},format=gray",
                          "-f", "rawvideo", "-"], stdout=subprocess.PIPE)
    n = hits = 0
    times, rows = [], []
    while True:
        b = p.stdout.read(W * H)
        if len(b) < W * H:
            break
        dark = [max(b[y * W:(y + 1) * W]) < 6 for y in range(H)]
        mean = [sum(b[y * W:(y + 1) * W]) / W for y in range(H)]
        y = 8
        found = None
        while y < H - 8:
            if dark[y]:
                e = y
                while e < H - 8 and dark[e]:
                    e += 1
                if 2 <= e - y <= 40 and mean[y - 3] > 25 and mean[min(H - 1, e + 2)] > 25:
                    found = (y, e)
                y = e
            y += 1
        if found:
            hits += 1
            times.append(START + n / FPS)
            rows.append(found)
        n += 1
    # group into episodes (gaps over 0.5 s)
    eps = []
    for t in times:
        if eps and t - eps[-1][1] < 0.5:
            eps[-1][1] = t
        else:
            eps.append([t, t])
    name = path.replace("\\", "/").split("/")[-1]
    print(f"{name}: {hits} of {n} frames ({100 * hits / max(1, n):.1f}%), {len(eps)} episodes;",
          " ".join(f"{a:.1f}-{b:.1f}" for a, b in eps[:14]), "| rows", sorted(set(r[0] * 4 for r in rows))[:12])
