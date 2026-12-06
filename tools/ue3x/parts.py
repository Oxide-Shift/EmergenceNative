"""How many pipeline-library parts a shipped pipeline list needs.  parts.py <list.xpso>...

Record layout (68 bytes after an 8-byte hash): vs hash, vs mod, ps hash, ps mod (u64 each),
render pass key (u32), two state words (u32), four render targets (u32 each).
State word 0, from bit 0: geometry_shader 2, topology 3, restart 1, tessellation 2, depth_clamp 1,
polygon_mode 2, cull_front 1, cull_back 1, front_face_cw 1, rasterizer_discard 1, depth_write 1,
depth_compare 3, stencil_test 1, stencil front fail 3, pass 3, depth fail 3, compare 3, back fail 3.
Word 1: back pass 3, back depth fail 3, back compare 3, sample_rate_shading 1.
"""
import struct
import sys


def bits(v, lo, n):
    return (v >> lo) & ((1 << n) - 1)


for path in sys.argv[1:]:
    data = open(path, "rb").read()
    recs = [data[o + 8:o + 68] for o in range(12, len(data) - 67, 68)]
    vi, pr, pr_dyn, fs, fs_dyn, fo, fo_dyn = set(), set(), set(), set(), set(), set(), set()
    for r in recs:
        vs, vsm, ps, psm, rp, s0, s1 = struct.unpack_from("<QQQQIII", r)
        rts = r[44:60]
        topology, restart = bits(s0, 2, 3), bits(s0, 5, 1)
        depth_used = rp & 1  # depth_and_color_used bit 0 is the first field of the key
        raster = (bits(s0, 0, 2), bits(s0, 6, 2), bits(s0, 8, 1), bits(s0, 9, 2), bits(s0, 11, 1),
                  bits(s0, 12, 1), bits(s0, 13, 1), bits(s0, 14, 1))
        vi.add((topology, restart))
        pr.add((vs, vsm, raster, depth_used, rp))
        # With cull mode and front face dynamic (extended dynamic state 1), and the render pass
        # mattering to this part only through the depth attachment's presence:
        pr_dyn.add((vs, vsm, raster[0], raster[1], raster[2], raster[3], raster[7], depth_used))
        ds = (bits(s0, 15, 1), bits(s0, 16, 3), bits(s0, 19, 1), bits(s0, 20, 15), bits(s1, 0, 9))
        samples = (rp >> 1) & 0xFF  # stands in for the multisample state: part of the render pass key
        fs.add((ps, psm, ds, rp, bits(s1, 9, 1)))
        # Depth and stencil state dynamic (extended dynamic state 1): only the shader, the samples
        # and sample-rate shading remain.
        fs_dyn.add((ps, psm, samples, bits(s1, 9, 1)))
        fo.add((rp, rts))
        fo_dyn.add((rp,))
    n = len(recs)
    print(path.rsplit("\\", 1)[-1], f"pipelines {n}")
    print(f"  as baked today:  vertex input {len(vi)}, pre-raster {len(pr)}, fragment {len(fs)}, output {len(fo)}")
    print(f"  with cull/front face and depth/stencil dynamic, blend dynamic: pre-raster {len(pr_dyn)}, "
          f"fragment {len(fs_dyn)}, output {len(fo_dyn)}")
    print(f"  shader parts to compile at start: {len(pr_dyn) + len(fs_dyn)} (vs {n} whole pipelines today)")
