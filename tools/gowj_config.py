"""Edit Gears of War: Judgment's engine settings through the game's own config bundle (owner-run, private).

The game reads every .ini from GearGame/CookedXbox360/Coalesced_<LANG>.bin. This tool reads the
owner's bundles (bulk root, never modified), changes [SystemSettings] keys of
Xbox360-GearEngine.ini, and writes edited copies plus a matching table of contents under
private/work/gowj-config/<name>/. `apply-pc` and `apply-thor` then put those copies into the
game folders this project runs from (the PC view under private/work, the app's folder on the
Thor); `restore-*` puts the originals back.

  gowj_config.py list                         print the [SystemSettings] of the INT bundle
  gowj_config.py build <name> Key=Value ...   or --preset <preset>[+<preset>...]
                                              (presets: see PRESETS and SECTION_PRESETS below)
  gowj_config.py apply-pc <name> | restore-pc
  gowj_config.py apply-thor <name> | restore-thor     (EN_ADB_SERIAL selects the device)

Bundle format (after COGBox's notes, MIT, LICENSES/COGBox-MIT.txt; this code is our own):
big-endian int32 file count; per file an FString name and int32 section count; per section an
FString name and int32 key count; per key two FStrings. An FString is an int32 length and the
characters with their terminating zero: negative length = UTF-16LE of -length characters.

The table of contents (GearGame/Xbox360TOC*.txt) lists "<size> <uncompressed size> <path> <md5>"
per file; edited bundles get their own size and MD5 there. The executable also checks start-up
files against a SHA-1 table: `build` writes hashes.txt (name, old and new SHA-1) so the game host
can update that table in memory (title_main.cpp, EN_GOWJ_HASHES).

Nothing here is committed: outputs contain game data and stay under private/.
"""
import hashlib
import re
import shutil
import struct
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
OUT = R / "private/work/gowj-config"
PC_GAME = R / "private/work/gowj-pc/game"
ENGINE_INI = "xbox360-gearengine.ini"
SECTION = "SystemSettings"
# The game runs inside the Emergence Native app; its data is in the app's gowj folder.
PKG = "org.emergencenative.frontend"

PRESETS = {
    # Each value replaces the key in [SystemSettings]. Names as in the bundle.
    "res85": {"ScreenPercentage": "85.000000"},
    "res75": {"ScreenPercentage": "75.000000"},
    "shadows-half": {"MaxShadowResolution": "560", "MaxWholeSceneDominantShadowResolution": "672"},
    "shadows-75": {"MaxShadowResolution": "840", "MaxWholeSceneDominantShadowResolution": "1008"},
    "no-ao": {"AmbientOcclusion": "False"},
    "no-motionblur": {"MotionBlur": "False"},
    "no-dof": {"DepthOfField": "False"},
    "no-lightshafts": {"bAllowLightShafts": "False"},
}

# Presets outside [SystemSettings]: (file name ending, section pattern, key, value). Every section
# of that file whose name matches the pattern gets the key set.
SECTION_PRESETS = {
    # Testing aid: every campaign chapter can be picked in Select Chapter without having been
    # played. The owner's save files are not touched.
    # Judgment's sections are named "Chapter<Place><n> GearCampaignChapterData" (ChapterMus1,
    # ChapterUni4, ...; 66 of them) and only the first carries the key, so it is added where it is
    # missing (the pattern here differs from Gears 3's tool, and so does the adding, in cmd_build).
    "unlock-chapters": [("xbox360-geargame.ini", r"Chapter\w+ GearCampaignChapterData", "IsAlwaysUnlocked", "true")],
    # Owner, 2026-11-29: every multiplayer character and weapon skin is available from the start
    # (Horde, Beast and Versus only work as private matches here, and nobody should have to earn
    # them again). A character or skin names the award that unlocks it in "AwardName"; the ones
    # that are always available have it empty. Entries marked bIsDisabled stay disabled.
    "unlock-mp": [("xbox360-geargame.ini", r".+ COGCharacterSummary", "AwardName", ""),
                  ("xbox360-geargame.ini", r".+ LocustCharacterSummary", "AwardName", ""),
                  ("xbox360-geargame.ini", r".+ GearWeaponSkinProvider", "AwardName", "")],
    # A fifth element in an entry picks, among several keys of the same name (the input file has
    # hundreds of "Bindings"), the one whose current value contains it.
}


def disc():
    return env.bulk_root(required=True) / "game-inputs/gowj/disc/GearGame"


def parse(data):
    pos = 0

    def i32():
        nonlocal pos
        v = struct.unpack_from(">i", data, pos)[0]
        pos += 4
        return v

    def fstring():
        nonlocal pos
        n = i32()
        if n < 0:
            raw = data[pos:pos + (-n) * 2]
            pos += (-n) * 2
            return [n, raw.decode("utf-16-le")]
        raw = data[pos:pos + n]
        pos += n
        return [n, raw.decode("latin-1")]

    files = []
    for _ in range(i32()):
        name = fstring()
        sections = []
        for _ in range(i32()):
            section_name = fstring()
            keys = [[fstring(), fstring()] for _ in range(i32())]
            sections.append([section_name, keys])
        files.append([name, sections])
    if pos != len(data):
        raise SystemExit(f"bundle not fully parsed ({pos} of {len(data)} bytes)")
    return files


def write(files):
    out = bytearray()

    def fstring(s):
        n, text = s
        out.extend(struct.pack(">i", n))
        out.extend(text.encode("utf-16-le") if n < 0 else text.encode("latin-1"))

    out.extend(struct.pack(">i", len(files)))
    for name, sections in files:
        fstring(name)
        out.extend(struct.pack(">i", len(sections)))
        for section_name, keys in sections:
            fstring(section_name)
            out.extend(struct.pack(">i", len(keys)))
            for key, value in keys:
                fstring(key)
                fstring(value)
    return bytes(out)


def text_of(s):
    return s[1].rstrip("\0")


def set_text(s, text):
    """Keep the string's encoding (wide or 8-bit); an empty original becomes 8-bit."""
    if not text:
        s[0], s[1] = 0, ""  # how the bundle itself stores an empty value
    elif s[0] < 0:
        s[0], s[1] = -(len(text) + 1), text + "\0"
    else:
        s[0], s[1] = len(text) + 1, text + "\0"


def system_settings(files):
    for name, sections in files:
        if text_of(name).lower().endswith(ENGINE_INI):
            for section_name, keys in sections:
                if text_of(section_name) == SECTION:
                    return keys
    raise SystemExit("[SystemSettings] of Xbox360-GearEngine.ini not found")


def cmd_list():
    keys = system_settings(parse((disc() / "CookedXbox360/Coalesced_INT.bin").read_bytes()))
    for key, value in keys:
        if not text_of(key).upper().startswith(("TEXTUREGROUP", "MOBILE", "APEX")):
            print(f"{text_of(key)} = {text_of(value)}")


def cmd_build(name, args):
    edits = {}
    section_edits = []
    i = 0
    while i < len(args):
        if args[i] == "--preset":
            for part in args[i + 1].split("+"):
                if part in SECTION_PRESETS:
                    section_edits.extend(SECTION_PRESETS[part])
                else:
                    edits.update(PRESETS[part])
            i += 2
        else:
            key, _, value = args[i].partition("=")
            edits[key] = value
            i += 1
    if not edits and not section_edits:
        raise SystemExit("nothing to change")
    out = OUT / name
    if out.exists():
        shutil.rmtree(out)
    (out / "CookedXbox360").mkdir(parents=True)
    # Bytes, not read_text: the files keep their own line endings.
    tocs = {p.name: p.read_bytes().decode("latin-1") for p in disc().glob("Xbox360TOC*.txt")}
    hashes = []
    for bundle in sorted((disc() / "CookedXbox360").glob("Coalesced_*.bin")):
        original = bundle.read_bytes()
        files = parse(original)
        if write(files) != original:
            raise SystemExit(f"{bundle.name}: round trip differs, not touching it")
        keys = system_settings(files)
        changed = []
        for ending, pattern, wanted, value, *containing in section_edits:
            hits = 0
            for name, sections in files:
                if not text_of(name).lower().endswith(ending):
                    continue
                for section_name, section_keys in sections:
                    if re.fullmatch(pattern, text_of(section_name)):
                        found = False
                        for k in section_keys:
                            if text_of(k[0]).lower() == wanted.lower() and all(c in text_of(k[1]) for c in containing):
                                set_text(k[1], value)
                                hits += 1
                                found = True
                        if not found and wanted == "IsAlwaysUnlocked" and section_keys:
                            # Add the key, stored the way the section's first key is (wide or 8-bit).
                            new_key, new_value = [section_keys[0][0][0], ""], [section_keys[0][0][0], ""]
                            set_text(new_key, wanted)
                            set_text(new_value, value)
                            section_keys.append([new_key, new_value])
                            hits += 1
            if not hits:
                raise SystemExit(f"{bundle.name}: nothing matches [{pattern}] {wanted} in {ending}")
            changed.append(f"[{pattern}] {wanted} -> {value} in {hits} section(s)")
        for wanted, value in edits.items():
            hits = [k for k in keys if text_of(k[0]).lower() == wanted.lower()]
            if not hits:
                raise SystemExit(f"{bundle.name}: no key {wanted} in [SystemSettings]")
            for k in hits:
                changed.append(f"{text_of(k[0])}: {text_of(k[1])} -> {value}")
                set_text(k[1], value)
        edited = write(files)
        (out / "CookedXbox360" / bundle.name).write_bytes(edited)
        md5 = hashlib.md5(edited).hexdigest()
        lines_changed = 0
        for toc_name, toc in tocs.items():
            new_lines = []
            for line in toc.split("\n"):
                parts = line.rstrip("\r").split(" ")
                if len(parts) == 4 and parts[2].lower().endswith("\\" + bundle.name.lower()):
                    eol = "\r" if line.endswith("\r") else ""
                    line = f"{len(edited)} {parts[1]} {parts[2]} {md5}{eol}"
                    lines_changed += 1
                new_lines.append(line)
            tocs[toc_name] = "\n".join(new_lines)
        hashes.append(f"{bundle.name.lower()} {hashlib.sha1(original).hexdigest()} {hashlib.sha1(edited).hexdigest()}")
        if bundle.name == "Coalesced_INT.bin":
            print("\n".join(changed))
        print(f"{bundle.name}: {len(original)} -> {len(edited)} bytes, {lines_changed} table of contents line(s)")
    for toc_name, toc in tocs.items():
        (out / toc_name).write_bytes(toc.encode("latin-1"))
    (out / "hashes.txt").write_text("\n".join(hashes) + "\n", encoding="ascii")
    print("written:", out)


def pc_layout():
    """Make GearGame and CookedXbox360 of the PC view real folders, so single files can differ.

    pc.py prepare links whole folders of the disc; a linked folder cannot hold an edited file
    without changing the owner's copy. Loose files are copied (CookedXbox360: about 5.5 GB).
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
        if entry.name == "CookedXbox360":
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
    marker.write_text("GearGame and CookedXbox360 are real folders (tools/gowj_config.py)\n")
    print("PC view: GearGame is now a real folder")


def replaced_files(source_root):
    for p in sorted(source_root.glob("Xbox360TOC*.txt")):
        yield p, p.name
    for p in sorted((source_root / "CookedXbox360").glob("Coalesced_*.bin")):
        yield p, "CookedXbox360/" + p.name


def cmd_apply_pc(name):
    pc_layout()
    source = disc() if name is None else OUT / name
    for p, relative in replaced_files(source):
        shutil.copy2(p, PC_GAME / "GearGame" / relative)
    target = PC_GAME.parent / "en_hashes.txt"
    if name is None:
        target.unlink(missing_ok=True)
    else:
        shutil.copy2(source / "hashes.txt", target)
    print("PC view now has", "the original config" if name is None else f"config '{name}'")


def cmd_apply_thor(name):
    import adb_client as adb
    serial = adb.pick_device()
    files = f"/sdcard/Android/data/{PKG}/files/gowj"
    source = disc() if name is None else OUT / name
    adb.stream(serial, f"shell:pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1 && sleep 3")
    for p, relative in replaced_files(source):
        dest = f"{files}/game/GearGame/{relative}"
        adb.stream(serial, f"shell:rm -f '{dest}'")
        adb.exec_in(serial, f"cat > '{dest}'", p)
        # The device's storage layer can report a file short for a moment after the write.
        for attempt in range(6):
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
    elif a[0] == "list":
        cmd_list()
    elif a[0] == "build":
        cmd_build(a[1], a[2:])
    elif a[0] == "apply-pc":
        cmd_apply_pc(a[1])
    elif a[0] == "restore-pc":
        cmd_apply_pc(None)
    elif a[0] == "apply-thor":
        cmd_apply_thor(a[1])
    elif a[0] == "restore-thor":
        cmd_apply_thor(None)
    else:
        print(__doc__)


if __name__ == "__main__":
    main()
