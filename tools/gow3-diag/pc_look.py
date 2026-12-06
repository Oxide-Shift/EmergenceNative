"""pc_look.py <config>...: does a settings config change the look of the game? (PC build)

For each config (built with tools/gow3_config.py): put it on the PC copy, start RAAM's Shadow's
first chapter by scripted keys and print mean brightness and contrast of ten fixed moments of its
opening cutscene. Equal rows mean the same look. Always include the baseline twice and a config
known to differ (depth of field off) as the control. Needs the add-on installed in the PC copy.
The last config stays applied."""
import os, subprocess, sys, time
from pathlib import Path
D = Path(__file__).resolve().parent
sys.path.insert(0, str(D))
import pc_sweep
py = [sys.executable]
keys = ["start@50", "a@58", "down@61", "down@62", "a@64", "down@67", "down@68", "a@70", "a@74", "a@78", "a@88", "a@93"]
t = 93.0
for config in sys.argv[1:]:
    subprocess.run(py + [str(D.parent / "gow3_config.py"), "apply-pc", config], check=True, capture_output=True)
    subprocess.run(py + [str(D / "pc.py"), "launch"], env=dict(os.environ, EN_GOW3_KEYS=",".join(keys)), check=True, capture_output=True)
    steps = [f"wait:{t + 40:g}"] + ["stats", "wait:4"] * 10
    out = subprocess.run(py + [str(D / "pc.py"), "do", *steps], capture_output=True, text=True).stdout
    subprocess.run(py + [str(D / "pc.py"), "stop"], capture_output=True)
    time.sleep(3)
    vals = [line.split("mean luma ")[1].split(" stddev ") for line in out.splitlines() if "mean luma" in line]
    print(config, " ".join(f"{float(a):.0f}/{float(b.split()[0]):.0f}" for a, b in vals), flush=True)
