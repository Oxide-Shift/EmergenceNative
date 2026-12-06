"""Print the identity of an Xbox 360 executable (XEX2) or patch (XEX2 delta): title ID,
version, base version, media ID, disc number, size and SHA-256. Reads only; the XEX
optional headers are not encrypted, so no keys are involved.

  tools\\py.cmd tools\\gowj_xex_info.py <default.xex> [<default.xexp> ...]
"""
import hashlib
import struct
import sys
from pathlib import Path

EXECUTION_INFO = 0x00040006
ORIGINAL_NAME = 0x000183FF


def version(v):
    return f"{v >> 28}.{(v >> 24) & 0xF}.{(v >> 8) & 0xFFFF}.{v & 0xFF}"


def describe(path):
    data = Path(path).read_bytes()
    print(f"{Path(path).name}: {len(data):,} bytes, sha256 {hashlib.sha256(data).hexdigest()}")
    if data[:4] != b"XEX2":
        print(f"  not an XEX2 file (magic {data[:4]!r})")
        return 1
    flags, pe_offset, _, security, count = struct.unpack_from(">5I", data, 4)
    print(f"  module flags {flags:#010x}, {count} optional headers")
    for i in range(count):
        key, value = struct.unpack_from(">2I", data, 24 + i * 8)
        if key == EXECUTION_INFO:
            media, ver, base, title, platform, table, disc, discs, save = struct.unpack_from(">4I4BI", data, value)
            print(f"  title ID {title:08X}, media ID {media:08X}, savegame ID {save:08X}")
            print(f"  version {version(ver)}, base version {version(base)}, disc {disc} of {discs}")
        elif key == ORIGINAL_NAME:
            size = struct.unpack_from(">I", data, value)[0]
            name = data[value + 4:value + size].split(b"\0")[0].decode("ascii", "replace")
            print(f"  original name {name}")
    return 0


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    raise SystemExit(max(describe(p) for p in sys.argv[1:]))
