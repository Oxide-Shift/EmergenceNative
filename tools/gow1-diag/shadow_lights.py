"""The light behind every shadow projection of a traced frame, recovered from the projection's own constants
(c2-c5 of pixel shader 7C81373CE5EC6949 in 'EN ftsh' lines): the point in view space where the shadow matrix's
x, y and w rows are all zero is the light's position. Coordinates are view space as the shader uses it:
(ndc.x * W, ndc.y * W, W), W = distance along the view axis; ndc.x right, ndc.y up.
Also the subject's distance from the light and the cone the tile covers. One line per projection, grouped by frame.
  shadow_lights.py <trace.log> [frame]"""
import math
import re
import sys


def solve3(a, b):
    """Cramer's rule for a 3x3 system."""
    def det(m):
        return (m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0])
                + m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0]))
    d = det(a)
    if abs(d) < 1e-30:
        return None
    out = []
    for i in range(3):
        mm = [row[:] for row in a]
        for r in range(3):
            mm[r][i] = b[r]
        out.append(det(mm) / d)
    return out


want = int(sys.argv[2]) if len(sys.argv) > 2 else None
frame, light, batch = -1, 1, 0
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    g = re.search(r"EN ft frame (\d+) begin at ([\d.]+)", line)
    if g:
        frame, light, batch = int(g.group(1)), 1, 0
        if want is None or frame == want:
            print(f"== frame {frame} at {g.group(2)} s")
        continue
    if frame < 0 or (want is not None and frame != want):
        continue
    g = re.search(r"EN ft (\d+) copy \| control \w+ dest base (\w+)", line)
    if g and g.group(2) == "134C7000":
        batch += 1
    if g and g.group(2) == "1312F000":
        light += 1
    g = re.search(r"EN ftsh (\d+) tf0 \w+ 13ED8097 .*? c0 (.*?) \| program", line)
    if not g:
        continue
    c = {int(v[0]): tuple(float(x) for x in v[1:]) for v in re.findall(r"c(\d+) (\S+) (\S+) (\S+) (\S+)", "c0 " + g.group(2))}
    bad = [k for k in range(2, 6) if any(math.isnan(v) or math.isinf(v) for v in c[k])]
    rows = lambda i: [c[2][i], c[3][i], c[4][i]]
    p = solve3([rows(0), rows(1), rows(3)], [-c[5][0], -c[5][1], -c[5][3]])
    if p is None:
        print(f"light {light} batch {batch} draw {g.group(1)}: no single light point (parallel rays or a degenerate matrix){' NaN/Inf in c' + str(bad) if bad else ''}")
        continue
    wl = math.sqrt(sum(v * v for v in rows(3)))  # w grows by this per unit along the light's axis (times the frustum scale)
    zl = math.sqrt(sum(v * v for v in rows(2)))
    axis = [v / wl for v in rows(3)]
    # depth range of the frustum along its axis: z goes 0..1 while w goes w0..w1
    print(f"light {light} batch {batch} draw {g.group(1)}: light at ({p[0]:+9.1f},{p[1]:+9.1f},{p[2]:+9.1f})  axis ({axis[0]:+.3f},{axis[1]:+.3f},{axis[2]:+.3f})  "
          f"|w row| {wl:.4f} |z row| {zl:.5f} z offset {c[5][2]:+.3f}{' NaN/Inf in c' + str(bad) if bad else ''}")
