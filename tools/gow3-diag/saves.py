"""Keep named copies of the game's save folder on the Thor and switch between them (owner-run).

The app's `user` folder holds the profile, the three campaign checkpoints and the achievements.
A named copy is one tar file under private/work/gow3-saves/ (private, never committed), so a
benchmark can start from the same place every time and tests cannot lose the owner's progress.

  saves.py list
  saves.py pull <name>      copy the Thor's current save folder into <name>.tar
  saves.py push <name>      stop the game and replace the Thor's save folder with <name>
                            (<name> may also be a folder that holds a save tree, e.g. an old backup)

`push` never runs without first pulling the current state into `before-push-<time>.tar`.
EN_ADB_SERIAL selects the device. Uses the existing ADB server only.
"""
import io
import sys
import tarfile
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import adb_client as a  # noqa: E402
import env  # noqa: E402

PKG = "org.emergencenative.frontend"
FILES = f"/sdcard/Android/data/{PKG}/files/gow3"
STOP = f"pidof {PKG}:game && am start -n {PKG}/.MainActivity --es end 1 --es intro off && sleep 3"
STORE = env.ROOT / "private/work/gow3-saves"
# The game runs inside the Emergence Native app; the shell user can read and write its gow3
# folder, but unpacked files must get the folder's group (ext_data_rw) or the game cannot open them.
AS_APP = "sh -c"


def pull(serial, name):
    STORE.mkdir(parents=True, exist_ok=True)
    data = a.stream(serial, f"exec:{AS_APP} 'cd {FILES} && tar -cf - user'", timeout=120)
    with tarfile.open(fileobj=io.BytesIO(data)) as t:
        count = sum(1 for m in t.getmembers() if m.isfile())
    if not count:
        raise SystemExit("the device returned no save files")
    path = STORE / f"{name}.tar"
    path.write_bytes(data)
    print(f"saved {count} files to {path}")


def as_tar(source):
    """A tar file as it is; a folder packed with its content under user/."""
    if source.is_file():
        return source
    packed = STORE / f"_packed-{source.name}.tar"
    with tarfile.open(packed, "w") as t:
        for p in sorted(source.rglob("*")):
            t.add(p, arcname="user/" + p.relative_to(source).as_posix(), recursive=False)
    return packed


def push(serial, name):
    source = STORE / f"{name}.tar"
    if not source.is_file():
        source = Path(name)
    if not source.exists():
        raise SystemExit(f"no saved copy called {name}")
    a.stream(serial, f"shell:{STOP}")
    pull(serial, "before-push-" + time.strftime("%Y%m%d-%H%M%S"))
    tar = as_tar(source)
    a.exec_in(serial, f"{AS_APP} 'cd {FILES} && rm -rf user && tar -xf - && chgrp -R ext_data_rw user && chmod -R g+rwX user'", tar)
    if tar.name.startswith("_packed-"):
        tar.unlink()
    print(a.stream(serial, f"shell:{AS_APP} \"find {FILES}/user -type f -exec stat -c '%s %n' {{}} +\"").decode())
    print("Thor now has save", name)


def main():
    args = sys.argv[1:]
    if not args or args[0] == "list":
        print(__doc__ if not args else "\n".join(p.name for p in sorted(STORE.glob("*.tar"))) or "none")
        return
    serial = a.pick_device()
    if args[0] == "pull":
        pull(serial, args[1])
    elif args[0] == "push":
        push(serial, args[1])
    else:
        print(__doc__)


if __name__ == "__main__":
    main()
