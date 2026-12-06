"""Gears 2 on the PC, unattended: start every campaign map once and grow the shader list.

  pc_maps.py [--from N] [--to N] [--seconds S] [--play S] [--fight] [--see-all] [--save NAME]
             [--x "<launch settings>"] [--env KEY=VALUE]

--x passes settings to every launch (the later --app.cache_root wins over pc.py's own, so one folder
for all maps makes the early-shader recorder's list accumulate); --env sets an environment variable
for the game (e.g. EN_GOW2_EARLY_SHADERS=1).

--save NAME (2026-11-30, coverage plan): one run from the owner's checkpoint instead of every map.
The folder private/work/gow2-checkpoints/NAME/user (the save folder as on the device; the PC view
uses the same profile ID) becomes the PC view's user folder; Start, Campaign, then A launches the
first save slot. The PC view's saves are removed afterwards as before.
--see-all: EN_OCCLUSION_FORCE=1 (SDK 0043: every occlusion query answers "visible") and a slow
full turn on the spot before walking, so hidden rooms and actors are drawn once.

--fight (2026-11-30, the owner saw shader pop while moving): each walk step also aims and fires
(LT+RT), reloads, melees, roadie-runs, strafes and looks up and down, so weapon, impact, blood and
movement shaders are recorded too. Use a longer --play (e.g. 240). It starts on Casual with the
player's health x1000 (PlayerHealthMod in a PC-only bundle; on plain Casual the scripted player
still died, 2026-11-30). That does not stop every failure: on Assault the walk takes the player off
the moving derrick and the game fails the objective anyway (pictures 2026-11-30 23:36). TODO: spot
the red "Objective Failed" screen in a picture and choose Load Checkpoint. Afterwards:
tools/shader_harvest.py --pc gow2.

Gears 2 has no "unlock every chapter" key (Gears 3 and Judgment use one with Select Chapter), so
each map is reached as a new campaign whose first chapter loads that map: tools/gow2_config.py
build map<N> --start-map N, applied to the PC view. Chapters that share a map are visited once
(the game starts the map where the map starts, not at the later chapter). Before each start the
PC view's saves are removed (otherwise the campaign continues the last checkpoint); the saves of
earlier play were moved to private/work/gow2-pc/user-first-campaign.

Per map: start the Windows build in the background, Start, Campaign, Normal, wait S seconds
(default 150: opening videos and loading), then play for about P seconds (default 90: LT for any
prompt, walk and look around, which shows more of the map's materials), then count the shader
list. Output: captures/gow2-maps-<time>/report.txt, one line per map with shaders and
combinations after it and how many were new, and two pictures per map. Look at the pictures
before trusting a line (a map that is still in a cutscene adds little). The original config is
put back at the end; the shader list stays in private/work/gow2-pc/cache (take it with
tools/gow2_shader_seed.py take-pc <name>). About 5 minutes per map, 18 maps.
"""
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import env  # noqa: E402
import gow2_config  # noqa: E402
import gow2_shader_seed  # noqa: E402,F401  (sets Gears 2's file names on the seed module)
import gow3_shader_seed as seed  # noqa: E402

R = env.ROOT
PY = sys.executable
WORK = R / "private/work/gow2-pc"
CACHE = WORK / "cache/shaders/shareable"


def tool(*args):
    return subprocess.run([PY, *map(str, args)], cwd=R, capture_output=True, text=True).stdout


def counts():
    xsh, xpso = CACHE / seed.XSH, CACHE / seed.XPSO
    if not xsh.is_file() or not xpso.is_file():
        return 0, 0
    return len(seed.read_shaders(xsh)[1]), len(seed.read_pipelines(xpso)[1])


def maps():
    """(first chapter number, chapter type, map) per distinct map, in game order."""
    files = gow2_config.parse((gow2_config.disc() / gow2_config.COOKED / "Coalesced_int.bin").read_bytes())
    out, seen = [], set()
    for n, keys in gow2_config.chapters(files):
        m = gow2_config.text_of(gow2_config.value(keys, "MapName"))
        if m.lower() not in seen:
            seen.add(m.lower())
            out.append((n, gow2_config.text_of(gow2_config.value(keys, "ChapterType")), m))
    return out


def picture(text, dest):
    m = re.search(r"shot (.+\.png)", text)
    if not m:
        return "-"
    try:
        Path(m.group(1).strip()).replace(dest)
        return dest.name
    except OSError:
        return Path(m.group(1).strip()).name


def main():
    args = sys.argv[1:]
    opts = {"--from": 0, "--to": 10 ** 6, "--seconds": 150, "--play": 90}
    for flag in list(opts):
        if flag in args:
            i = args.index(flag)
            opts[flag] = int(args[i + 1])
            del args[i:i + 2]
    out = env.captures_dir() / ("gow2-maps-" + time.strftime("%Y%m%d-%H%M%S"))
    out.mkdir(parents=True, exist_ok=True)
    report = out / "report.txt"
    todo = maps()
    report.write_text(f"# {len(todo)} maps; wait {opts['--seconds']} s, play about {opts['--play']} s\n"
                      "# chapter type map | alive | shaders (+new) combinations (+new) | pictures\n", encoding="utf-8")
    fight = "--fight" in sys.argv
    see_all = "--see-all" in sys.argv
    # --x "<options>": extra launch settings for every map (e.g. the early-shader recorder with one
    # --app.cache_root for all maps, so its list accumulates); --env KEY=VALUE (repeatable).
    extra = []
    while "--x" in args:
        i = args.index("--x")
        extra += args[i + 1].split()
        del args[i:i + 2]
    while "--env" in args:
        i = args.index("--env")
        key, _, value = args[i + 1].partition("=")
        os.environ[key] = value
        del args[i:i + 2]
    save = args[args.index("--save") + 1] if "--save" in args else None
    if save:  # one run from a saved checkpoint instead of every map
        saved = R / "private/work/gow2-checkpoints" / save / "user"
        if not saved.is_dir():
            raise SystemExit(f"no checkpoint folder {saved}")
        todo = [(0, "SAVE", save)]
        opts["--from"], opts["--to"] = 0, 0
    if see_all:  # SDK 0043: every occlusion query answers "visible", so hidden rooms draw once
        os.environ["EN_OCCLUSION_FORCE"] = "1"
        # Gears 2's own per-object answers (perf_hooks.cpp) would bypass that: let the game read the
        # SDK's records as it does by itself.
        os.environ["EN_GOW2_OCCLUSION"] = "record"
    walk = max(1, opts["--play"] // (30 if fight else 15))
    health = ["--game", "[GearGame.DifficultySettings_Casual]PlayerHealthMod=1000",
              "--game", "[GearGame.DifficultySettings_Casual]FriendHealthMod=1000",
              "--game", "[GearGame.DifficultySettings_Casual]PlayerHealthRechargeDelayMod=0.01"]
    try:
        for chapter, ctype, name in todo:
            if chapter < opts["--from"] or chapter > opts["--to"]:
                continue
            tool(R / "tools/gow2-diag/pc.py", "stop")
            time.sleep(2)
            shutil.rmtree(WORK / "user", ignore_errors=True)
            # With --fight the test player is unkillable (Casual health x1000, PC-only bundle). The
            # health only applies to a campaign started on Casual, so not to a saved checkpoint
            # played at another difficulty.
            if save:
                shutil.copytree(saved, WORK / "user")
                if fight:
                    tool(R / "tools/gow2_config.py", "build", "save-health", *health)
                    tool(R / "tools/gow2_config.py", "apply-pc", "save-health")
            else:
                tool(R / "tools/gow2_config.py", "build", f"map{chapter}", "--start-map", chapter,
                     *(health if fight else []))
                tool(R / "tools/gow2_config.py", "apply-pc", f"map{chapter}")
            before = counts()
            tool(R / "tools/gow2-diag/pc.py", "launch", *extra)
            if save:
                # Campaign, then Select Save Slot with the saved slot first: A launches it.
                menu = ["wait:45", "start", "wait:6", "a", "wait:5", "a"]
            else:
                # Difficulty list starts on Casual; "down" picks Normal. With --fight, Casual: on Normal the
                # scripted player dies and sits on the Objective Failed screen (sweep of 2026-11-30).
                menu = ["wait:25", "start", "wait:6", "a", "wait:4", *(["a"] if fight else ["down", "a"])]
            first = tool(R / "tools/gow2-diag/pc.py", "do", *menu, f"wait:{opts['--seconds']}", "shot")
            steps = ["lt:400", "wait:3", "a", "wait:3"]
            if see_all:  # a slow full turn on the spot first, so everything around is drawn
                steps += ["look_right:1500", "wait:1"] * 4
            for i in range(walk):  # walk a little, turn, walk: four headings
                steps += ["up:2500", "look_left:900" if i % 2 else "look_right:900", "wait:8"]
                if fight:  # aim and fire, reload, melee, roadie run, strafe: weapon, impact and blood shaders
                    steps += ["lt+rt:1500", "wait:1", "lt+rt:1500", "x", "wait:2", "b", "wait:1",
                              "a+up:1500", "left:700", "right:700", "look_up:400", "look_down:400", "wait:2"]
            second = tool(R / "tools/gow2-diag/pc.py", "do", *steps, "shot")
            after = counts()
            alive = "NO" if "game window not found" in second else "yes"
            row = (f"{chapter:02d} {ctype} {name} | {alive} | {after[0]} (+{after[0] - before[0]}) "
                   f"{after[1]} (+{after[1] - before[1]}) | {picture(first, out / f'{chapter:02d}-{name}-a.png')} "
                   f"{picture(second, out / f'{chapter:02d}-{name}-b.png')}")
            with report.open("a", encoding="utf-8") as f:
                f.write(row + "\n")
            print(row, flush=True)
    finally:
        tool(R / "tools/gow2-diag/pc.py", "stop")
        tool(R / "tools/gow2_config.py", "restore-pc")
        shutil.rmtree(WORK / "user", ignore_errors=True)
        with report.open("a", encoding="utf-8") as f:
            f.write(f"# shader list after the run: {counts()[0]} shaders, {counts()[1]} combinations\n")
    print("report:", report)


if __name__ == "__main__":
    main()
