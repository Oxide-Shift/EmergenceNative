"""Decode the texture fetch constants in 'EN ftsh' lines: tfdecode.py <log> [frame]"""
import re
import sys

FMT = {2: "8", 6: "8888", 18: "DXT1", 19: "DXT2/3", 20: "DXT4/5", 22: "24_8", 23: "24_8F", 49: "DXN", 50: "8888AS16", 51: "DXT1AS16", 52: "DXT2/3AS16", 53: "DXT4/5AS16", 58: "DXT3A", 59: "DXT5A", 60: "CTX1", 61: "DXT3AAS1111"}
log, want = sys.argv[1], (int(sys.argv[2]) if len(sys.argv) > 2 else None)
frame, seen = -1, set()
for line in open(log, encoding="utf-8", errors="replace"):
    m = re.search(r"EN ft frame (\d+) begin", line)
    if m:
        frame = int(m.group(1))
        continue
    m = re.search(r"EN ftsh (\d+)((?: tf\d (?:\w{8} ){5}\w{8})+)", line)
    if not m or (want is not None and frame != want):
        continue
    out = []
    for t in re.finditer(r"tf(\d) (\w{8}) (\w{8}) (\w{8}) (\w{8}) (\w{8}) (\w{8})", m.group(2)):
        i = int(t.group(1))
        w = [int(x, 16) for x in t.groups()[1:]]
        if (w[0] & 3) != 2:
            continue
        fmt = w[1] & 0x3F
        base = w[1] & 0xFFFFF000
        dim = (w[5] >> 9) & 3
        width, height = (w[2] & 0x1FFF) + 1, ((w[2] >> 13) & 0x1FFF) + 1
        mag, mn, mip, aniso = (w[3] >> 19) & 3, (w[3] >> 21) & 3, (w[3] >> 23) & 3, (w[3] >> 25) & 7
        mip_min, mip_max = (w[4] >> 2) & 0xF, (w[4] >> 6) & 0xF
        lod_bias = (w[4] >> 12) & 0x3FF
        lod_bias = (lod_bias - 1024 if lod_bias & 0x200 else lod_bias) / 32.0
        mip_addr = w[5] & 0xFFFFF000
        packed = (w[5] >> 11) & 1
        out.append(f"tf{i} {base:08X} {FMT.get(fmt, fmt)} {width}x{height}{' cube' if dim == 3 else ''} filt mag{mag} min{mn} mip{mip} aniso{aniso} | mips {mip_min}..{mip_max} bias {lod_bias:g} mipaddr {mip_addr:08X} | w0 {w[0]:08X} w3 {w[3]:08X} w4 {w[4]:08X}")
    key = (frame, tuple(out))
    if key in seen:
        continue
    seen.add(key)
    print(f"frame {frame} draw {m.group(1)}")
    for o in out:
        print("   " + o)

