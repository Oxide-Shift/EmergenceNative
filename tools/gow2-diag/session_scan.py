"""Summarise Emergence session reports (GET /v1/sessions?game=..., saved to a file): one line per session, newest
last, and for the chosen ones the per-minute rows with slow counts, the worst moments and the missing shader pairs.
session_scan.py <sessions.json> [--since <utc prefix, e.g. 2026-12-08T03>] [--detail N]   (N newest in full)
Private data: the file stays under private/work; this prints numbers, places and shader hashes only."""
import json, sys

rows = json.load(open(sys.argv[1], encoding="utf-8"))
since = sys.argv[sys.argv.index("--since") + 1] if "--since" in sys.argv else ""
detail = int(sys.argv[sys.argv.index("--detail") + 1]) if "--detail" in sys.argv else 1
rows = sorted((r for r in rows if r["received_utc"] >= since), key=lambda r: r["received_utc"])


def val(r, k):
    v = r if not isinstance(r, str) else json.loads(r)
    return v.get(k) if isinstance(v, dict) else v


for r in rows:
    s = r["session"] if isinstance(r["session"], dict) else json.loads(r["session"])
    mins = r["minutes"] if isinstance(r["minutes"], list) else json.loads(r["minutes"])
    keys = {k for m in mins for k in m}
    print(r["received_utc"], r["version"], f"{len(mins)} min", {k: s[k] for k in list(s)[:12]})
if rows:
    print("minute keys:", sorted({k for r in rows[-detail:] for m in (r["minutes"] if isinstance(r["minutes"], list)
                                                                        else json.loads(r["minutes"])) for k in m}))
for r in rows[-detail:]:
    mins = r["minutes"] if isinstance(r["minutes"], list) else json.loads(r["minutes"])
    worst = r["worst"] if isinstance(r["worst"], list) else json.loads(r["worst"])
    missing = r["missing"] if isinstance(r["missing"], list) else json.loads(r["missing"])
    shaders = r["shaders"] if isinstance(r["shaders"], dict) else json.loads(r["shaders"])
    print("\n==", r["received_utc"], r["id"][:8])
    for i, m in enumerate(mins):
        print(f"  m{i:3d}", " ".join(f"{k}={v}" for k, v in m.items()))
    print("  worst:")
    for w in worst:
        print("   ", w)
    print("  missing shader pairs:", len(missing), missing[:20])
    print("  new shaders:", len(shaders.get("shader_hashes", [])), "pipelines:", shaders.get("pipeline_count"))
