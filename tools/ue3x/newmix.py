"""Of the pipelines a later list adds to an earlier one, how many reuse shaders the earlier list had
(their parts would exist: a fast link), and how many bring a new shader.
newmix.py <earlier.xpso> <later.xpso> [<earlier.xsh>]"""
import struct
import sys


def read(path):
    data = open(path, "rb").read()
    out = {}
    for o in range(12, len(data) - 67, 68):
        h = data[o:o + 8]
        vs, vsm, ps, psm = struct.unpack_from("<QQQQ", data, o + 8)
        out[h] = (vs, vsm, ps, psm)
    return out


old, new = read(sys.argv[1]), read(sys.argv[2])
added = [v for h, v in new.items() if h not in old]
vs_known = {(v[0], v[1]) for v in old.values()}
ps_known = {(v[2], v[3]) for v in old.values()}
both = sum(1 for v in added if (v[0], v[1]) in vs_known and (v[2], v[3]) in ps_known)
new_vs = sum(1 for v in added if (v[0], v[1]) not in vs_known)
new_ps = sum(1 for v in added if (v[2], v[3]) not in ps_known)
print(f"earlier {len(old)}, later {len(new)}, added {len(added)}")
print(f"  both shaders known (fast link at once): {both}")
print(f"  new vertex shader: {new_vs}, new pixel shader: {new_ps}")
