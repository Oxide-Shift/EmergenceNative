"""Find known microcode (dumped by the SDK) inside a data file and show what surrounds it.
find.py <data file> <ucode dump>..."""
import sys

data = open(sys.argv[1], "rb").read()
for path in sys.argv[2:]:
    le = open(path, "rb").read()
    be = b"".join(le[i:i + 4][::-1] for i in range(0, len(le), 4))
    at = data.find(be)
    print(path.rsplit("\\", 1)[-1], len(be), "bytes: found at", at, "| also as dumped:", data.find(le))
    if at >= 0:
        # the container magic 10 2A 11 0x before it
        m = max(data.rfind(b"\x10\x2a\x11\x00", 0, at), data.rfind(b"\x10\x2a\x11\x01", 0, at))
        print("  container magic at", m, "distance", at - m)
        head = data[m:at]
        print("  header dwords:", " ".join(head[i:i + 4].hex() for i in range(0, min(len(head), 160), 4)))
        print("  40 bytes before the magic:", data[m - 40:m].hex())
        print("  after the code:", data[at + len(be):at + len(be) + 32].hex())
        print("  second occurrence:", data.find(be, at + 1))
