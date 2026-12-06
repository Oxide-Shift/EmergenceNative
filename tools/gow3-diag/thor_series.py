"""Run named configurations on the Thor one after another and print one line each.
usage: thor_series.py <name>[,<name>...] [seconds]    names: see CONFIGS; EN_ADB_SERIAL selects the device.
Stops when bench.py reports low battery (it then puts the device to sleep).
"""
import subprocess, sys, pathlib
B = str(pathlib.Path(__file__).resolve().parent / "bench.py")
Q = "--gpu.xenos.msaa_clear_quad_direct=true"; O = "--gpu.xenos.overwriting_rectangle_skips_transfer=true"; S = "--en.env=TU_DEBUG=sysmem"
CONFIGS = {"off": "--gpu.xenos.msaa_clear_quad_direct=false", "quad": Q, "quad+ow": Q + " " + O, "quad+sys": Q + " " + S, "all": Q + " " + O + " " + S}
seconds = int(sys.argv[2]) if len(sys.argv) > 2 else 60
for i, name in enumerate(sys.argv[1].split(",")):
    r = subprocess.run([sys.executable, B, f"{name}-{i}", "--x=" + CONFIGS[name], "--total", str(22 + seconds), "--lo", "20", "--hi", str(20 + seconds)], capture_output=True, text=True)
    keep = [l for l in r.stdout.splitlines() if l.startswith(("FRAMES", "BUCKETS", "BATTERY", "battery", "launch", "DIED"))]
    print(f"== {name}: " + " | ".join(keep) + ("  ERR " + r.stderr[-200:] if r.returncode not in (0, 3) else ""), flush=True)
    if r.returncode == 3:
        break
