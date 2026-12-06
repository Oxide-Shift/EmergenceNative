"""Add what a play session recorded to each game's master shader list, in one command (private).

After anyone plays on the Thor (or on the PC build), the engine's store on that machine holds
every shader combination it needed. This tool copies that store, merges it into the game's
master list and makes the result the new master, so the next pack set ships it.

  shader_harvest.py [game ...]            pull from the Thor (all four games when none is named)
  shader_harvest.py --pc [game ...]       take the PC build's store instead (games with a PC cache)
  shader_harvest.py --from <rec> <game>   merge a recording that is already on disk
  shader_harvest.py --show [game ...]     print the masters and their sizes; changes nothing
  shader_harvest.py --dry-run ...         merge into a scratch name and report, master unchanged

Games: gow1 gow2 gow3 gowj. The master is named in private/work/<game>-shaders/MASTER.txt (the
newest seed-* folder when that file does not exist yet). A harvest that adds nothing leaves the
master as it was; one that adds something writes seed-<yyyymmdd-hhmm> and points MASTER.txt at
it. The pulled copy is kept as thor-<yyyymmdd-hhmm> (or pc-...) beside it.

Recordings contain game shader code: they stay under private/work/ and are never committed.
Thor access goes through the existing ADB server only (EN_ADB_SERIAL selects the device). The
pull only reads; the game may be running. Lists written by a different engine version or render
path are refused (the per-game tools compare file headers), so a store from a newer build cannot
be mixed into an older master by mistake.

Use in a pack set: build_pack.py --shaders gow3=<master>,... (shader_harvest.py --show prints
the argument).
"""
import importlib.util
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
GAMES = ("gow1", "gow2", "gow3", "gowj")


_tools = {}


def _fresh(module_name, alias):
    spec = importlib.util.spec_from_file_location(alias, Path(__file__).resolve().parent / f"{module_name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def tool(game):
    """The game's seed tool as its own module object. gow2's tool reconfigures gow3's module in
    place, so it gets a private copy of that module and gow3 is never altered."""
    if game not in _tools:
        if game == "gow2":
            saved = sys.modules.get("gow3_shader_seed")
            sys.modules["gow3_shader_seed"] = _fresh("gow3_shader_seed", "gow3_shader_seed_for_gow2")
            try:
                _fresh("gow2_shader_seed", "gow2_shader_seed")
                _tools[game] = sys.modules["gow3_shader_seed"]
            finally:
                if saved is None:
                    sys.modules.pop("gow3_shader_seed", None)
                else:
                    sys.modules["gow3_shader_seed"] = saved
        else:
            _tools[game] = _fresh(f"{game}_shader_seed", f"{game}_shader_seed")
    return _tools[game]


def master(game):
    store = R / f"private/work/{game}-shaders"
    pointer = store / "MASTER.txt"
    if pointer.is_file():
        name = pointer.read_text(encoding="utf-8").strip()
        if (store / name).is_dir():
            return name
        raise SystemExit(f"{game}: MASTER.txt names {name}, which is not in {store}")
    seeds = sorted((p for p in store.glob("seed-*") if p.is_dir()), key=lambda p: p.stat().st_mtime)
    if not seeds:
        raise SystemExit(f"{game}: no master list yet (no seed-* folder in {store})")
    return seeds[-1].name


def counts(t, name):
    path = t.folder(name)
    _, shaders = t.read_shaders(path / t.XSH)
    _, pipelines = t.read_pipelines(path / t.XPSO)
    return len(shaders), len(pipelines)


def harvest(game, source, recording, dry_run):
    t = tool(game)
    stamp = time.strftime("%Y%m%d-%H%M")
    base = master(game)
    if source == "thor":
        recording = f"thor-{stamp}"
        t.pull(recording)
    elif source == "pc":
        if not hasattr(t, "PC_CACHE") or not (t.PC_CACHE / t.XPSO).is_file():
            print(f"{game}: no PC store, skipped")
            return None
        import shutil
        recording = f"pc-{stamp}"
        out = t.STORE / recording
        out.mkdir(parents=True, exist_ok=True)
        for file in (t.XSH, t.XPSO):
            shutil.copy2(t.PC_CACHE / file, out / file)
    before = counts(t, base)
    out_name = f"harvest-dry-{stamp}" if dry_run else f"seed-{stamp}"
    if out_name in (base, recording):
        out_name += "b"
    t.merge(out_name, [base, recording])
    after = counts(t, out_name)
    added = (after[0] - before[0], after[1] - before[1])
    if dry_run or added == (0, 0):
        import shutil
        shutil.rmtree(t.STORE / out_name)
        verdict = "dry run, master unchanged" if dry_run else "nothing new, master unchanged"
    else:
        (t.STORE / "MASTER.txt").write_text(out_name + "\n", encoding="utf-8")
        verdict = f"new master {out_name}"
        # The whole-game bake list (<TITLE>.early.list, SDK 0081) is not part of a merge. A pack
        # built from a seed without one ships no list and the game never bakes, so the list of the
        # old master (or, failing that, of the newest seed that has one) goes into the new seed.
        import shutil
        with_list = [t.STORE / base] + sorted((p for p in t.STORE.glob("seed-*") if p.is_dir()),
                                              key=lambda p: p.stat().st_mtime, reverse=True)
        for folder in with_list:
            lists = list(folder.glob("*.early.list"))
            if lists and folder.name != out_name:
                shutil.copy2(lists[0], t.STORE / out_name / lists[0].name)
                verdict += f", bake list carried over from {folder.name}"
                break
        else:
            verdict += ", NO bake list found to carry over"
    print(f"{game}: {recording} into {base}: +{added[0]} shaders, +{added[1]} combinations; {verdict}")
    return added


def main():
    args = sys.argv[1:]
    dry_run = "--dry-run" in args
    args = [a for a in args if a != "--dry-run"]
    if args[:1] == ["--show"]:
        games = args[1:] or GAMES
        for game in games:
            name = master(game)
            s, p = counts(tool(game), name)
            print(f"{game}: master {name}, {s} shaders, {p} combinations")
        print("build_pack.py --shaders " + ",".join(f"{g}={master(g)}" for g in games))
        return
    if args[:1] == ["--from"]:
        if len(args) != 3 or args[2] not in GAMES:
            raise SystemExit(__doc__)
        harvest(args[2], "disk", args[1], dry_run)
        return
    source = "thor"
    if args[:1] == ["--pc"]:
        source, args = "pc", args[1:]
    games = args or GAMES
    for game in games:
        if game not in GAMES:
            raise SystemExit(f"unknown game {game}; games are {' '.join(GAMES)}")
    failed = []
    for game in games:
        try:
            harvest(game, source, None, dry_run)
        except SystemExit as e:  # one game's problem (never played here, other engine) stops only it
            print(f"{game}: not harvested: {e}")
            failed.append(game)
    if failed:
        raise SystemExit(f"not harvested: {' '.join(failed)}")


if __name__ == "__main__":
    main()
