"""Gears of War 2 on the Thor, inside the Emergence Native launcher (development aid). A copy of tools/gowj_thor.py with Gears 2's folders.

  gow2_thor.py status       device, battery, free space, what is in the game folder, running game
  gow2_thor.py push-data    copy the owner's extracted disc and title update from the bulk drive
  gow2_thor.py push-download <package>   copy the disc as a folder to /sdcard/Download/gow2-disc with the
                            title update package file at its top level (for a Set up test)
  gow2_thor.py shot | keys <name[:hold_ms]> ...   picture of the main screen; scripted presses
  gow2_thor.py start        start Gears 2 through the launcher (am start ... --es play gow2)
  gow2_thor.py end          end the game session (the launcher stays)
  gow2_thor.py sh <command> run one shell command and print its output

Uses the existing ADB server only (tools/adb_client.py): never starts or stops it. The Thor is
shared: have a window from the session that holds it, never install or stop the launcher while
a game runs, stop at 10% battery. Game data goes to the launcher's own folder,
/sdcard/Android/data/org.emergencenative.frontend/files/gow2/{game,update}; it is the owner's
game and is never put anywhere else. The copy method is tools/owner_gow3.py's (folders with
mkdir, files streamed through cat), because adb's sync service may not create folders there.
"""
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adb_client as adb  # noqa: E402
import env  # noqa: E402

PKG = "org.emergencenative.frontend"
ROOT = f"/sdcard/Android/data/{PKG}/files/gow2"


def quote(path):
    return "'" + path.replace("'", "'\\''") + "'"


def sh(serial, command, timeout=60):
    return adb.stream(serial, "shell:" + command, timeout=timeout).decode(errors="replace")


def battery(serial):
    for line in sh(serial, "dumpsys battery").splitlines():
        if line.strip().startswith("level:"):
            return int(line.split(":")[1])
    return -1


def remote_sizes(serial, folder):
    out = sh(serial, f"cd {quote(folder)} 2>/dev/null && find . -type f -exec stat -c '%s %n' {{}} +", timeout=120)
    sizes = {}
    for line in out.splitlines():
        size, _, name = line.partition(" ")
        if size.isdigit():
            sizes[name[2:] if name.startswith("./") else name] = int(size)
    return sizes


def push_tree(serial, pairs, remote_root):
    have = remote_sizes(serial, remote_root)
    todo = [(src, rel) for src, rel in pairs if have.get(rel) != src.stat().st_size]
    total = sum(src.stat().st_size for src, _ in todo)
    print(f"{remote_root}: {len(pairs) - len(todo)} file(s) already present, copying {len(todo)} "
          f"({total / 2**30:.2f} GiB)", flush=True)
    folders = sorted({str(Path(rel).parent.as_posix()) for _, rel in todo} - {"."})
    for i in range(0, len(folders), 40):
        sh(serial, "mkdir -p " + " ".join(quote(f"{remote_root}/{d}") for d in folders[i:i + 40]))
    done = 0
    start = last = time.time()
    for src, rel in todo:
        reply = adb.exec_in(serial, "cat > " + quote(f"{remote_root}/{rel}"), src).decode(errors="replace").strip()
        if reply:
            raise RuntimeError(f"Copy of {rel} failed: {reply}")
        done += src.stat().st_size
        if time.time() - last > 30:
            last = time.time()
            print(f"  {done / 2**30:.2f} / {total / 2**30:.2f} GiB  ({done / 2**20 / max(1e-6, last - start):.0f} MB/s), "
                  f"battery {battery(serial)}%", flush=True)
            if battery(serial) <= 10:
                raise RuntimeError("Battery at 10%: stopped so the Thor can charge. Run push-data again later.")
    return len(todo)


def push_data(serial):
    bulk = env.bulk_root(required=True)
    disc = bulk / "game-inputs/gow2/disc"
    tu = bulk / "game-inputs/gow2/tu-package"
    if not (disc / "default.xex").is_file() or not (tu / "default.xexp").is_file():
        raise RuntimeError("Game inputs are missing on the bulk drive; see docs/OWNER_CODEGEN_GOW2.md.")
    # $SystemUpdate is the console's dashboard update; the game never reads it.
    game = [(f, f.relative_to(disc).as_posix()) for f in sorted(disc.rglob("*"))
            if f.is_file() and not f.relative_to(disc).as_posix().startswith("$SystemUpdate/")]
    game.append((tu / "default.xexp", "default.xexp"))
    update = [(f, f.relative_to(tu).as_posix()) for f in sorted(tu.rglob("*"))
              if f.is_file() and f.name != "default.xexp"]
    sh(serial, f"mkdir -p {quote(ROOT + '/game')} {quote(ROOT + '/update')}")
    push_tree(serial, update, f"{ROOT}/update")
    push_tree(serial, game, f"{ROOT}/game")
    print("Game files are in place.")


def push_download(serial, package):
    """The player's situation for a Set up test: the extracted disc as a folder on shared
    storage with the title update package file (as it comes off a console) at its top level."""
    bulk = env.bulk_root(required=True)
    disc = bulk / "game-inputs/gow2/disc"
    package = Path(package)
    if not (disc / "default.xex").is_file() or not package.is_file():
        raise RuntimeError("Need the extracted disc on the bulk drive and the title update package file.")
    dest = "/sdcard/Download/gow2-disc"
    pairs = [(f, f.relative_to(disc).as_posix()) for f in sorted(disc.rglob("*"))
             if f.is_file() and not f.relative_to(disc).as_posix().startswith("$SystemUpdate/")]
    pairs.append((package, package.name))
    sh(serial, f"mkdir -p {quote(dest)}")
    push_tree(serial, pairs, dest)
    print("Disc folder is at", dest)


def status(serial):
    print("battery", battery(serial), "%")
    print(sh(serial, "df -h /sdcard | tail -1").strip())
    print(sh(serial, f"ls -ld {quote(ROOT)} {quote(ROOT)}/* 2>&1").strip())
    print("game files:", len(remote_sizes(serial, ROOT + "/game")), " update files:", len(remote_sizes(serial, ROOT + "/update")))
    print("processes:", sh(serial, f"pidof {PKG} {PKG}:game").strip() or "none")


def main():
    action = sys.argv[1] if len(sys.argv) > 1 else ""
    if action not in ("status", "push-data", "push-download", "start", "end", "sh", "shot", "keys"):
        raise SystemExit(__doc__)
    serial = adb.pick_device()
    if action == "status":
        status(serial)
    elif action == "push-data":
        if battery(serial) <= 10:
            raise SystemExit("Battery at or below 10%: let the Thor charge.")
        push_data(serial)
    elif action == "push-download":
        push_download(serial, sys.argv[2])
    elif action == "start":
        sh(serial, "input keyevent 224")  # wake: a sleeping Thor ignores --es play (Gears 1, 2026-12-04)
        print(sh(serial, f"am start -n {PKG}/.MainActivity --es play gow2 --es intro off").strip())
    elif action == "end":
        print(sh(serial, f"am start -n {PKG}/.MainActivity --es end 1").strip())
    elif action == "shot":
        # A picture of the main screen, saved under captures/ on the bulk drive (private).
        png = adb.stream(serial, "exec:screencap -p", timeout=30)
        out = env.captures_dir() / ("gow2-thor-" + time.strftime("%Y%m%d-%H%M%S") + ".png")
        out.write_bytes(png)
        print("shot", out, len(png), "bytes")
    elif action == "keys":
        # keys <name[:hold_ms]> ...  with --hid.mnk_mode=true in en_args.txt: Enter = Start,
        # Space = A, Backspace = B, W/A/S/D = left stick. wait:<s> pauses.
        # Arrows = right stick, Q/E = LT/RT, L = X, P = Y (the host's keyboard map, title_main.cpp).
        # "lt+rt:1500" presses several together (aim and fire for 1.5 s).
        codes = {"start": "KEYCODE_ENTER", "a": "KEYCODE_SPACE", "b": "KEYCODE_DEL", "up": "KEYCODE_W",
                 "down": "KEYCODE_S", "left": "KEYCODE_A", "right": "KEYCODE_D", "x": "KEYCODE_L", "y": "KEYCODE_P",
                 "look_left": "KEYCODE_DPAD_LEFT", "look_right": "KEYCODE_DPAD_RIGHT", "look_up": "KEYCODE_DPAD_UP",
                 "look_down": "KEYCODE_DPAD_DOWN", "lt": "KEYCODE_Q", "rt": "KEYCODE_E"}
        for step in sys.argv[2:]:
            name, _, arg = step.partition(":")
            if name == "wait":
                time.sleep(float(arg))
            else:
                keys = [codes[n] for n in name.split("+")]
                if len(keys) == 1:
                    keys *= 2
                # Only while the game runs (director, 2026-12-02: keys sent after a game crashed landed on
                # the launcher's Updates list and opened "Go back a version"). The check and the press run
                # in one shell call. Not mCurrentFocus: on the Thor's two screens the launcher on the lower
                # screen holds the focus while the game runs on the main one (a focus gate blocked every
                # key of a 75-min block, 2026-12-02 18:00).
                out = sh(serial, f"if pidof {PKG}:game >/dev/null; then "
                                 f"input keycombination -t {arg or 150} {' '.join(keys)}; echo SENT; "
                                 "else echo NOGAME; fi")
                if "SENT" not in out:
                    print("keys stopped: the game is not running:", out.strip()[:160])
                    sys.exit(3)
                time.sleep(0.4)
    else:
        print(sh(serial, " ".join(sys.argv[2:]), timeout=120), end="")


if __name__ == "__main__":
    main()
