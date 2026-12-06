"""After a pack install: start Gears 2 once and wait until it has passed the launcher's shader preparing and
loaded its stored pipelines (the "Created N graphics pipelines from Vulkan storage" line in a new game log),
then end it, so the next measured launch starts like a normal one. No keys are sent.

  gow2_warmup_thor.py [--minutes 15]       needs EN_ADB_SERIAL and a Thor window
"""
import subprocess, sys, time
from pathlib import Path
R = Path(__file__).resolve().parents[2]
PY = sys.executable
PKG = "org.emergencenative.frontend"
F = f"/sdcard/Android/data/{PKG}/files/gow2"
minutes = float(sys.argv[sys.argv.index("--minutes") + 1]) if "--minutes" in sys.argv else 15


def sh(cmd):
    r = subprocess.run([PY, str(R / "tools/gow2_thor.py"), "sh", cmd], cwd=R, capture_output=True, text=True,
                       encoding="utf-8", errors="replace")
    return (r.stdout or "") + (r.stderr or "")


if sh(f"pidof {PKG}:game").strip():
    raise SystemExit("a game is running; not starting")
before = sh(f"ls -t {F}/logs/gow2_*.log | head -1").strip()
sh(f"input keyevent 224; rm -f {F}/en_args.txt; am start -n {PKG}/.MainActivity --es play gow2")
t0 = time.time()
done = False
while time.time() - t0 < minutes * 60:
    time.sleep(15)
    log = sh(f"ls -t {F}/logs/gow2_*.log | head -1").strip()
    if log != before and sh(f"grep -c 'graphics pipelines from Vulkan storage' {log}").strip() not in ("", "0"):
        done = True
        break
print(f"warm-up: {'stored pipelines loaded' if done else 'NOT finished'} after {time.time() - t0:.0f} s"
      f" | {sh(f'grep -h -m1 \"graphics pipelines from Vulkan storage\" {log}').strip()[:160] if done else ''}")
time.sleep(20)
sh(f"pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1")
for _ in range(15):
    time.sleep(1)
    if not sh(f"pidof {PKG}:game").strip():
        break
print("game running after end:", sh(f"pidof {PKG}:game").strip() or "none")
sys.exit(0 if done else 2)
