"""Copy guest memory out of the running Gears of War PC build (a copy of tools/gow2-diag/memdump.py), and view a resolved depth texture (diagnosis only).

  memdump.py base                                   find the host address of guest address 0
  memdump.py read <guest hex> <length> <out file>   copy guest memory (physical: 0xA0000000 + address)
  memdump.py depth <file> <width> <height> <out.png> [unorm|float]
                                                    detile a 32-bit 24_8 texture (big-endian words, depth in
                                                    the top 24 bits) and write it as a grey picture

The game must run with --gpu.xenos.readback_resolve=full so resolved render targets reach guest
memory. Reads the process named in private/work/gow1-pc/pid.txt with ReadProcessMemory; finds the
guest mapping by the executable image at 0x82000000 (private/work/gow1/image.bin, first 4 KiB).
Output is game data: keep it under private/ or captures/.
"""
import ctypes
import ctypes.wintypes as wt
import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import env  # noqa: E402

R = env.ROOT
PIDFILE = R / "private/work/gow1-pc/pid.txt"
IMAGE = R / "private/work/gow1/image.bin"
k32 = ctypes.windll.kernel32


class MBI(ctypes.Structure):
    _fields_ = [("BaseAddress", ctypes.c_void_p), ("AllocationBase", ctypes.c_void_p), ("AllocationProtect", wt.DWORD),
                ("PartitionId", wt.WORD), ("RegionSize", ctypes.c_size_t), ("State", wt.DWORD), ("Protect", wt.DWORD),
                ("Type", wt.DWORD)]


def process():
    pid = int(PIDFILE.read_text())
    h = k32.OpenProcess(0x0410, False, pid)  # QUERY_INFORMATION | VM_READ
    if not h:
        raise SystemExit(f"cannot open process {pid}")
    return h


def read(h, address, length):
    buf = ctypes.create_string_buffer(length)
    got = ctypes.c_size_t()
    if not k32.ReadProcessMemory(h, ctypes.c_void_p(address), buf, length, ctypes.byref(got)):
        return None
    return buf.raw[:got.value]


def find_base(h):
    want = IMAGE.read_bytes()[:4096]
    address, mbi = 0, MBI()
    while k32.VirtualQueryEx(h, ctypes.c_void_p(address), ctypes.byref(mbi), ctypes.sizeof(mbi)):
        base = mbi.BaseAddress or 0
        if mbi.State == 0x1000 and base >= 0x82000000:  # committed
            candidate = base - 0x82000000
            data = read(h, base, 4096)
            if data == want and candidate % 0x10000 == 0:
                return candidate
        address = base + mbi.RegionSize
        if address >= 1 << 47:
            break
    raise SystemExit("guest mapping not found")


def tiled(x, y, width, bpb):
    """Xenos 2D tiled offset in blocks (same as tools/gow3-art/textures.py)."""
    aligned = (width + 31) & ~31
    log_bpp = (bpb >> 2) + ((bpb >> 1) >> (bpb >> 2))
    macro = ((x >> 5) + (y >> 5) * (aligned >> 5)) << (log_bpp + 7)
    micro = ((x & 7) + ((y & 6) << 2)) << log_bpp
    offset = macro + ((micro & ~15) << 1) + (micro & 15) + ((y & 8) << (3 + log_bpp)) + ((y & 1) << 4)
    return (((offset & ~511) << 3) + ((offset & 448) << 2) + (offset & 63) + ((y & 16) << 7)
            + (((((y & 8) >> 2) + (x >> 3)) & 3) << 6)) >> log_bpp


def depth_png(src, w, h, out, kind):
    data = Path(src).read_bytes()
    values = []
    for y in range(h):
        for x in range(w):
            o = tiled(x, y, w, 4) * 4
            word = struct.unpack_from(">I", data, o)[0] if o + 4 <= len(data) else 0
            d24 = word >> 8
            if kind == "float":  # 20e4: 4-bit exponent, 20-bit mantissa, range [0, 2)
                e, m = d24 >> 20, d24 & 0xFFFFF
                v = (m / (1 << 20)) * 2.0 ** -15 if e == 0 else (1 + m / (1 << 20)) * 2.0 ** (e - 15)
                v = v / 2.0  # [0, 2) -> [0, 1)
            else:
                v = d24 / 0xFFFFFF
            values.append(v)
    lo = min(values)
    hi = max(v for v in values if v < 0.9999) if any(v < 0.9999 for v in values) else 1.0
    span = (hi - lo) or 1.0
    rows = bytearray()
    for y in range(h):
        rows.append(0)
        for x in range(w):
            v = values[y * w + x]
            g = 255 if v >= 0.9999 else int(255 * (v - lo) / span)
            rows += bytes((g, g, g))
    import zlib
    def chunk(tag, body):
        return struct.pack(">I", len(body)) + tag + body + struct.pack(">I", zlib.crc32(tag + body) & 0xFFFFFFFF)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(rows), 6)) + chunk(b"IEND", b"")
    Path(out).write_bytes(png)
    print(f"{out}: depth {lo:.6f}..{hi:.6f} (white = far plane / cleared)")


def main():
    a = sys.argv[1:]
    if a[:1] == ["base"]:
        print(hex(find_base(process())))
    elif a[:1] == ["read"] and len(a) == 4:
        h = process()
        base = find_base(h)
        guest, length = int(a[1], 16), int(a[2], 0)
        data = read(h, base + guest, length)
        if data is None:
            raise SystemExit(f"guest {guest:08X} not readable")
        Path(a[3]).write_bytes(data)
        print(f"{len(data)} bytes from guest {guest:08X} (host {base + guest:X}) -> {a[3]}")
    elif a[:1] == ["depth"] and len(a) >= 5:
        depth_png(a[1], int(a[2]), int(a[3]), a[4], a[5] if len(a) > 5 else "unorm")
    else:
        print(__doc__)


if __name__ == "__main__":
    main()
