"""Static audit of dumped Xenos shader disassembly (gpu.xenos.dump_shaders): which instructions, vertex
fetch forms and control flow the title's vertex shaders use, so the rare ones can be checked against the
translator.   vs_audit.py <dump dir> [vert|frag]"""
import collections, glob, os, re, sys
d = sys.argv[1]
kind = sys.argv[2] if len(sys.argv) > 2 else "vert"
files = glob.glob(os.path.join(d, f"shader_*.ucode.{kind}"))
ops = collections.Counter(); op_sh = collections.defaultdict(set)
fetch = collections.Counter(); fetch_sh = collections.defaultdict(set)
feat = collections.defaultdict(set)
for f in files:
    h = os.path.basename(f)[7:23]
    for line in open(f, encoding="utf-8", errors="replace"):
        body = re.sub(r"/\*.*?\*/", "", line).strip()
        if body.startswith("+"):
            body = body[1:].strip()
        if not body:
            continue
        op = body.split()[0]
        ops[op] += 1; op_sh[op].add(h)
        if op.startswith("vfetch"):
            m = dict(re.findall(r"(\w+)=([\w.\-]+)", body))
            key = (m.get("DataFormat"), "S" if m.get("Signed") == "true" else "U", m.get("NumFormat"),
                   "exp=" + m.get("ExpAdjust", "0"), "round" if "RoundIndex" in body else "")
            fetch[key] += 1; fetch_sh[key].add(h)
            if "Stride" in m and op == "vfetch_full":
                feat["stride " + m["Stride"]].add(h)
        for name, pat in (("a0 relative constant c[N+a0]", r"c\[\d+\+a0\]"), ("aL relative constant", r"c\[\d+\+aL\]"),
                          ("aL relative register", r"r\[\d*\+?aL\]"), ("absolute source r_abs", r"r_abs"),
                          ("predicated (p0)", r"^\(!?p0\)"), ("memexport eA/eM", r"\be[AM]\d?\b"),
                          ("oPts export", r"\boPts"), ("float constant c[..] dynamic", r"c\[aL")):
            if re.search(name if False else pat, body):
                feat[name].add(h)
print(f"{len(files)} {kind} shaders in {d}\n== instructions (uses / shaders)")
for op, n in sorted(ops.items(), key=lambda x: len(op_sh[x[0]])):
    print(f"  {op:16} {n:7}  {len(op_sh[op]):5}  e.g. {sorted(op_sh[op])[0]}")
print("== vertex fetch forms (uses / shaders)")
for k, n in sorted(fetch.items(), key=lambda x: len(fetch_sh[x[0]])):
    print(f"  {str(k):75} {n:6} {len(fetch_sh[k]):5}  e.g. {sorted(fetch_sh[k])[0]}")
print("== features (shaders)")
for k, s in sorted(feat.items(), key=lambda x: len(x[1])):
    print(f"  {k:36} {len(s):5}  e.g. {sorted(s)[0]}")
