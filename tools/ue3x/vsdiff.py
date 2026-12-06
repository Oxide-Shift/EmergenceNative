"""Find a vertex shader by a piece of its microcode and show which dwords differ.
vsdiff.py <data file> <ucode dump>"""
import sys

data = open(sys.argv[1], "rb").read()
le = open(sys.argv[2], "rb").read()
be = b"".join(le[i:i + 4][::-1] for i in range(0, len(le), 4))
for off in range(len(be) - 24, -1, -12):
    piece = be[off:off + 24]
    at = data.find(piece)
    while at >= 0:
        start = at - off
        cand = data[start:start + len(be)]
        diff = [i // 4 for i in range(0, len(be), 4) if cand[i:i + 4] != be[i:i + 4]]
        if len(diff) < len(be) // 8:
            print("candidate at", start, "differing dwords:", diff)
            for i in diff:
                print(f"   dword {i}: file {cand[4 * i:4 * i + 4].hex()}  run time {be[4 * i:4 * i + 4].hex()}")
            m = max(data.rfind(b"\x10\x2a\x11\x00", 0, start), data.rfind(b"\x10\x2a\x11\x01", 0, start))
            head = data[m:start]
            print("   container at", m, "distance", start - m)
            print("   header:", " ".join(head[i:i + 4].hex() for i in range(0, min(len(head), 200), 4)))
            sys.exit()
        at = data.find(piece, at + 1)
print("not found by pieces")
