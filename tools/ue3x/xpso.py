"""How much of a pipeline list is shader pairs and how much is state.  xpso.py <file.xpso>"""
import struct
import sys
from collections import defaultdict

data = open(sys.argv[1], "rb").read()
recs = [data[o + 8:o + 68] for o in range(12, len(data) - 67, 68)]
pairs = defaultdict(set)      # (vs, vsmod, ps, psmod) -> states
pairs_rp = defaultdict(set)   # + render pass key -> dynamic-able state
ucode_pairs = set()
for r in recs:
    vs, vsm, ps, psm, rp, s0, s1 = struct.unpack_from("<QQQQIII", r)
    rts = r[44:60]
    pairs[(vs, vsm, ps, psm)].add((rp, s0, s1, rts))
    pairs_rp[(vs, vsm, ps, psm, rp)].add((s0, s1, rts))
    ucode_pairs.add((vs, ps))
print("pipelines:", len(recs))
print("pairs of shader code (vs, ps):", len(ucode_pairs))
print("pairs of translated shaders (with their modifications):", len(pairs))
print("... and render pass (target formats, sample count):", len(pairs_rp))
hist = defaultdict(int)
for v in pairs_rp.values():
    hist[min(len(v), 6)] += 1
print("state variants per (shaders, render pass): " + ", ".join(f"{k}{'+' if k == 6 else ''}: {hist[k]}" for k in sorted(hist)))
# which state bits ever differ within one (shaders, render pass) group
names0 = [("geometry_shader", 2), ("topology", 3), ("primitive_restart", 1), ("tessellation", 2), ("depth_clamp", 1),
          ("polygon_mode", 2), ("cull_front", 1), ("cull_back", 1), ("front_face_cw", 1), ("rasterizer_discard", 1),
          ("depth_write", 1), ("depth_compare", 3), ("stencil_test", 1), ("st_front_fail", 3), ("st_front_pass", 3),
          ("st_front_depth_fail", 3), ("st_front_compare", 3), ("st_back_fail", 3)]
names1 = [("st_back_pass", 3), ("st_back_depth_fail", 3), ("st_back_compare", 3), ("sample_rate_shading", 1)]
vary = defaultdict(int)
for v in pairs_rp.values():
    if len(v) < 2:
        continue
    for word, names in ((0, names0), (1, names1)):
        bit = 0
        for name, width in names:
            vals = {(s[word] >> bit) & ((1 << width) - 1) for s in v}
            if len(vals) > 1:
                vary[name] += 1
            bit += width
    if len({s[2] for s in v}) > 1:
        vary["blend / colour write mask"] += 1
multi = sum(1 for v in pairs_rp.values() if len(v) > 1)
print(f"groups with more than one state: {multi}; fields that differ inside a group (groups):")
for k, n in sorted(vary.items(), key=lambda kv: -kv[1]):
    print(f"   {k}: {n}")
