"""Load Gears 2 Horde maps one by one on the PC build to record their shaders (owner-run, private).

  pc_mapsweep.py <index> [<index> ...] [--seconds N]

Each index is a map's place in the Horde map list, counted from the first map shown (0); with
the All Fronts Collection installed that list is: 0 Allfathers Garden, 1 Avalanche, 2 Blood Drive,
3 Canals, 4 Courtyard, 5 Day One, 6 Flood, 7 Fuel Depot, 8 Fuel Station, 9 Gold Rush,
10 Gridlock, 11 Grind Yard, 12 Hail, 13 Highway, 14 Jacinto, 15 Mansion, 16 Memorial,
17 Nowhere, 18 Pavilion, 19 River, 20 Ruins, 21 Sanctuary, 22 Security, 23 Stasis, 24 Subway,
25 Tyro Station, 26 Under Hill, 27 War Machine, 28 Way Station.

For each map: start the game (pc.py launch: muted, not in front), Start, main menu Horde (the
lobby opens on Horde when the profile last used it), Play, step through the map list, start the
match, stay N seconds (default 120: wave 1 spawns its Locust), take a picture, stop the game. The
engine's shader store (private/work/gow2-pc/cache) keeps what was compiled; harvest it afterwards
with gow2_shader_seed.py take-pc. The caller holds the PC rig lock (the PC-RIG.lock file); one map
takes about 3.5 minutes, so keep to four maps a hold.
"""
import argparse
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
PC = [sys.executable, str(HERE / "pc.py")]


def do(*steps):
    out = subprocess.run(PC + ["do", *steps], capture_output=True, text=True).stdout
    return [line[5:].strip() for line in out.splitlines() if line.startswith("shot ")]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("maps", nargs="+", type=int)
    ap.add_argument("--seconds", type=int, default=120)
    a = ap.parse_args()
    for index in a.maps:
        subprocess.run(PC + ["launch"], capture_output=True)
        time.sleep(50)
        steps = ["start", "wait:6"] + ["down", "wait:0.4"] * 4 + ["a", "wait:4", "a", "wait:4"]
        steps += ["rt", "wait:0.8"] * index
        steps += ["start", "wait:3", "start", f"wait:{a.seconds}", "shot"]
        shots = do(*steps)
        subprocess.run(PC + ["stop"], capture_output=True)
        time.sleep(3)
        print(f"map {index}: {shots[-1] if shots else 'no picture'}", flush=True)


if __name__ == "__main__":
    main()
