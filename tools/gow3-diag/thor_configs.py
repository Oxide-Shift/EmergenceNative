"""Measure engine config presets on the Thor: apply each (tools/gow3_config.py), run the deck benchmark.
usage: thor_configs.py <name>[,<name>...] [runs each]     name "original" restores the game's own config.
"""
import subprocess, sys, pathlib
T = pathlib.Path(__file__).resolve().parents[1]
B = str(T / "gow3-diag" / "bench.py"); C = str(T / "gow3_config.py")
runs = int(sys.argv[2]) if len(sys.argv) > 2 else 2
for name in sys.argv[1].split(","):
    a = subprocess.run([sys.executable, C] + (["restore-thor"] if name == "original" else ["apply-thor", name]), capture_output=True, text=True)
    if a.returncode:
        print(f"== {name}: apply failed: {a.stdout[-200:]} {a.stderr[-300:]}", flush=True); continue
    for i in range(runs):
        r = subprocess.run([sys.executable, B, f"{name}-{i}", "--total", "88", "--lo", "20", "--hi", "80", "--shot", "86", "--small"] + sys.argv[3:], capture_output=True, text=True)
        keep = [l for l in r.stdout.splitlines() if l.startswith(("FRAMES", "BATTERY", "battery", "launch", "DIED", "not in"))]
        print(f"== {name} #{i}: " + " | ".join(keep) + ("  ERR " + r.stderr[-200:] if r.returncode not in (0, 3) else ""), flush=True)
        if r.returncode == 3: sys.exit(3)
