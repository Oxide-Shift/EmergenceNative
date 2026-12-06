"""Edit Gears of War 2's settings through the game's own config bundles (owner-run, private).

The game reads every .ini from GearGame/CookedXenon/Coalesced_<lang>.bin. This tool reads the
owner's bundles (bulk root, never modified), writes edited copies plus a matching table of
contents and a SHA-1 list under private/work/gow2-config/<name>/, and `apply-pc` puts them into the
PC game view (private/work/gow2-pc/game); `restore-pc` puts the originals back.

  gow2_config.py chapters                          the campaign chapters and their maps
  gow2_config.py build <name> [Key=Value ...] [--start-map N] [--game|--engine "[Section]Key=Value" ...]
  gow2_config.py apply-pc <name> | restore-pc
  gow2_config.py apply-thor <name> | restore-thor    (inside a Thor window only; EN_ADB_SERIAL)

Key=Value changes [SystemSettings] of Xe-GearEngine.ini. --start-map N makes a new campaign load
chapter N's map instead of the hospital (it sets ChapterLevelNames[0] of [GearGame.GearTypes] and
Chapter1's MapName to chapter N's map): Gears 2's chapter data has no "IsAlwaysUnlocked" key (the
way Gears 3 and Judgment open Select Chapter), so this is the testing aid instead. Only the map
changes; the game still believes it is in the first chapter, so a map shared by several chapters
starts where the map starts. Used by tools/gow2-diag/pc_maps.py to record the shader list.
--game "[Section]Key=Value" changes a key of Xe-GearGame.ini, e.g. the PC sweeps' unkillable test
player: "[GearGame.DifficultySettings_Casual]PlayerHealthMod=1000" (PC tool runs only, never a pack).
--engine "[Section]Key=Value" does the same for any section of Xe-GearEngine.ini, e.g. the texture
pool "[TextureStreaming]PoolSize=280" (140 MB as shipped).

The bundle format and its reader/writer are Judgment's (tools/gowj_config.py, imported). Gears 2
differs in the folder (CookedXenon), the lower-case bundle names, the ini name (Xe-*.ini) and the
table of contents, whose lines are "<size> 0 <n> <path> <md5>". The executable checks the bundles
against a SHA-1 table (all twelve hashes are in the TU6 image); the game host replaces them from
en_hashes.txt in the app root (title_main.cpp, ApplyHashFixups).

Nothing here is committed: outputs contain game data and stay under private/.
"""
import hashlib
import re
import shutil
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402
from gowj_config import parse, write, text_of, set_text  # noqa: E402

R = env.ROOT
OUT = R / "private/work/gow2-config"
PC_GAME = R / "private/work/gow2-pc/game"
COOKED = "CookedXenon"
GAME_INI = "xe-geargame.ini"
ENGINE_INI = "xe-gearengine.ini"


def disc():
    return env.bulk_root(required=True) / "game-inputs/gow2/disc/GearGame"


def chapters(files):
    """[(number, section keys)] of the GearCampaignChapterData sections, in chapter order."""
    out = []
    for name, sections in files:
        if text_of(name).lower().endswith(GAME_INI):
            for section_name, keys in sections:
                m = re.fullmatch(r"Chapter(\d+) GearCampaignChapterData", text_of(section_name))
                if m:
                    out.append((int(m.group(1)), keys))
    return sorted(out, key=lambda c: c[0])


def value(keys, wanted):
    for k, v in keys:
        if text_of(k) == wanted:
            return v
    return None


def cmd_chapters():
    files = parse((disc() / COOKED / "Coalesced_int.bin").read_bytes())
    for n, keys in chapters(files):
        print(f"{n:2d} {text_of(value(keys, 'ChapterType')):32} {text_of(value(keys, 'MapName'))}")


def cmd_build(name, args):
    edits, start, game_edits = {}, None, []
    i = 0
    while i < len(args):
        if args[i] == "--start-map":
            start = int(args[i + 1])
            i += 2
        elif args[i] in ("--game", "--engine"):
            m = re.fullmatch(r"\[([^\]]+)\]([^=]+)=(.*)", args[i + 1])
            if not m:
                raise SystemExit(f'{args[i]} takes "[Section]Key=Value"')
            game_edits.append((GAME_INI if args[i] == "--game" else ENGINE_INI, *m.groups()))
            i += 2
        else:
            key, _, val = args[i].partition("=")
            edits[key] = val
            i += 1
    if not edits and start is None and not game_edits:
        raise SystemExit("nothing to change")
    out = OUT / name
    if out.exists():
        shutil.rmtree(out)
    (out / COOKED).mkdir(parents=True)
    tocs = {p.name: p.read_bytes().decode("latin-1") for p in disc().glob("Xbox360TOC*.txt")}
    hashes = []
    for bundle in sorted((disc() / COOKED).glob("Coalesced_*.bin")):
        original = bundle.read_bytes()
        files = parse(original)
        if write(files) != original:
            raise SystemExit(f"{bundle.name}: round trip differs, not touching it")
        changed = []
        if start is not None:
            table = dict(chapters(files))
            if start not in table:
                raise SystemExit(f"{bundle.name}: no Chapter{start}")
            target = text_of(value(table[start], "MapName"))
            first = value(table[1], "MapName")
            changed.append(f"Chapter1 MapName: {text_of(first)} -> {target}")
            set_text(first, target)
            # The map a chapter loads comes from [GearGame.GearTypes] ChapterLevelNames[<chapter
            # enum>]; the chapter data's MapName alone changes nothing (tried: still the hospital).
            for fname, sections in files:
                if text_of(fname).lower().endswith(GAME_INI):
                    for sname, keys in sections:
                        if text_of(sname) == "GearGame.GearTypes":
                            for k, v in keys:
                                if text_of(k) == "ChapterLevelNames[0]":
                                    changed.append(f"GearTypes ChapterLevelNames[0]: {text_of(v)} -> {target}")
                                    set_text(v, target)
        for wanted, val in edits.items():
            hits = [k for fname, sections in files if text_of(fname).lower().endswith(ENGINE_INI)
                    for sname, keys in sections if text_of(sname) == "SystemSettings"
                    for k in keys if text_of(k[0]).lower() == wanted.lower()]
            if not hits:
                raise SystemExit(f"{bundle.name}: no key {wanted} in [SystemSettings]")
            for k in hits:
                changed.append(f"{text_of(k[0])}: {text_of(k[1])} -> {val}")
                set_text(k[1], val)
        for ini, section, wanted, val in game_edits:
            hits = [k for fname, sections in files if text_of(fname).lower().endswith(ini)
                    for sname, keys in sections if text_of(sname) == section
                    for k in keys if text_of(k[0]).lower() == wanted.lower()]
            if not hits:
                raise SystemExit(f"{bundle.name}: no key {wanted} in [{section}] of {ini}")
            for k in hits:
                changed.append(f"[{section}] {text_of(k[0])}: {text_of(k[1])} -> {val}")
                set_text(k[1], val)
        edited = write(files)
        (out / COOKED / bundle.name).write_bytes(edited)
        md5 = hashlib.md5(edited).hexdigest()
        lines_changed = 0
        for toc_name, toc in tocs.items():
            new_lines = []
            for line in toc.split("\n"):
                parts = line.rstrip("\r").split(" ")
                if len(parts) == 5 and parts[3].lower().endswith("\\" + bundle.name.lower()):
                    eol = "\r" if line.endswith("\r") else ""
                    line = f"{len(edited)} {parts[1]} {parts[2]} {parts[3]} {md5}{eol}"
                    lines_changed += 1
                new_lines.append(line)
            tocs[toc_name] = "\n".join(new_lines)
        hashes.append(f"{bundle.name.lower()} {hashlib.sha1(original).hexdigest()} {hashlib.sha1(edited).hexdigest()}")
        if bundle.name.lower() == "coalesced_int.bin":
            print("\n".join(changed))
        print(f"{bundle.name}: {len(original)} -> {len(edited)} bytes, {lines_changed} table of contents line(s)")
    for toc_name, toc in tocs.items():
        (out / toc_name).write_bytes(toc.encode("latin-1"))
    (out / "hashes.txt").write_text("\n".join(hashes) + "\n", encoding="ascii")
    print("written:", out)


def pc_layout():
    """Make GearGame and CookedXenon of the PC view real folders, so single files can differ.

    pc.py prepare links whole folders of the disc; a linked folder cannot hold an edited file
    without changing the owner's copy. CookedXenon's loose files are copied (about 4.9 GB).
    """
    game = PC_GAME / "GearGame"
    src = disc()
    marker = game / ".en-real-folder"
    if marker.is_file():
        return
    if game.exists():
        subprocess.run(["cmd", "/c", "rmdir", str(game)], check=True)  # removes the link only
    game.mkdir()
    for entry in src.iterdir():
        dest = game / entry.name
        if entry.name == COOKED:
            dest.mkdir()
            for child in entry.iterdir():
                if child.is_dir():
                    subprocess.run(["cmd", "/c", "mklink", "/J", str(dest / child.name), str(child)],
                                   check=True, stdout=subprocess.DEVNULL)
                else:
                    shutil.copy2(child, dest / child.name)
        elif entry.is_dir():
            subprocess.run(["cmd", "/c", "mklink", "/J", str(dest), str(entry)], check=True,
                           stdout=subprocess.DEVNULL)
        else:
            shutil.copy2(entry, dest)
    marker.write_text("GearGame and CookedXenon are real folders (tools/gow2_config.py)\n")
    print("PC view: GearGame is now a real folder")


def cmd_apply_pc(name):
    pc_layout()
    source = disc() if name is None else OUT / name
    for p in sorted(source.glob("Xbox360TOC*.txt")):
        shutil.copy2(p, PC_GAME / "GearGame" / p.name)
    for p in sorted((source / COOKED).glob("Coalesced_*.bin")):
        shutil.copy2(p, PC_GAME / "GearGame" / COOKED / p.name)
    target = PC_GAME.parent / "en_hashes.txt"
    if name is None:
        target.unlink(missing_ok=True)
    else:
        shutil.copy2(source / "hashes.txt", target)
    print("PC view now has", "the original config" if name is None else f"config '{name}'")


PKG = "org.emergencenative.frontend"


def cmd_apply_thor(name):
    """Judgment's apply-thor with Gears 2's folders: the bundles and tables into the app's gow2 game
    folder, en_hashes.txt into the app root of the title (files/gow2). Stops a running game first."""
    import time
    import adb_client as adb
    serial = adb.pick_device()
    files = f"/sdcard/Android/data/{PKG}/files/gow2"
    source = disc() if name is None else OUT / name
    adb.stream(serial, f"shell:pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1 && sleep 3")
    items = [(p, p.name) for p in sorted(source.glob("Xbox360TOC*.txt"))]
    items += [(p, f"{COOKED}/{p.name}") for p in sorted((source / COOKED).glob("Coalesced_*.bin"))]
    for p, relative in items:
        dest = f"{files}/game/GearGame/{relative}"
        adb.stream(serial, f"shell:rm -f '{dest}'")
        adb.exec_in(serial, f"cat > '{dest}'", p)
        for _ in range(6):
            size = adb.stream(serial, f"shell:stat -c %s '{dest}'").decode().strip()
            if size == str(p.stat().st_size):
                break
            time.sleep(0.5)
        else:
            raise SystemExit(f"{relative}: device has {size} bytes, expected {p.stat().st_size}")
    dest = f"{files}/en_hashes.txt"
    adb.stream(serial, f"shell:rm -f '{dest}'")
    if name is not None:
        adb.exec_in(serial, f"cat > '{dest}'", source / "hashes.txt")
    print("Thor now has", "the original config" if name is None else f"config '{name}'")


def main():
    a = sys.argv[1:]
    if not a:
        print(__doc__)
    elif a[0] == "chapters":
        cmd_chapters()
    elif a[0] == "build" and len(a) >= 2:
        cmd_build(a[1], a[2:])
    elif a[0] == "apply-pc" and len(a) >= 2:
        cmd_apply_pc(a[1])
    elif a[0] == "restore-pc":
        cmd_apply_pc(None)
    elif a[0] == "apply-thor" and len(a) >= 2:
        cmd_apply_thor(a[1])
    elif a[0] == "restore-thor":
        cmd_apply_thor(None)
    else:
        print(__doc__)


if __name__ == "__main__":
    main()
