"""Owner-authorized: install and run the Gears 3 bring-up app on the Thor, and collect its logs.

  owner_gow3.py install      install out/Gow3-*.apk (newest)
  owner_gow3.py push-data    copy the owner's game files from the bulk drive to the app's folder
  owner_gow3.py run [--seconds N]   start the app, wait, then collect logs
  owner_gow3.py logs         collect logs only
  owner_gow3.py stop         force-stop the app
  owner_gow3.py remove-data  delete the game files from the Thor (keeps saves and logs)

Uses the EXISTING ADB server; never starts, stops or retries it. Game files go only to the
app's own folder on the device, /sdcard/Android/data/org.emergencenative.gow3/files/, never
anywhere else. Logs are saved under captures/ on the bulk drive (or out/ without it).

Data layout on the device:
  game/    <bulk>/game-inputs/gow3/disc/*  plus  tu6-package/default.xexp
  update/  <bulk>/game-inputs/gow3/tu6-package/*  (without default.xexp)
"""
import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adb_client as adb  # noqa: E402
import env  # noqa: E402

R = env.ROOT
PKG = "org.emergencenative.gow3"
FILES = f"/sdcard/Android/data/{PKG}/files"


def quote(path):
    """Single-quote a device path for the shell ($SystemUpdate and spaces occur in game folders)."""
    return "'" + path.replace("'", "'\\''") + "'"


def sh(serial, command, timeout=60):
    return adb.stream(serial, "shell:" + command, timeout=timeout).decode(errors="replace")


def install(serial):
    apks = sorted((R / "out").glob("Gow3-*.apk"), key=lambda f: f.stat().st_mtime)
    if not apks:
        raise RuntimeError("Build the APK first: tools\\py.cmd tools\\build_gow3_apk.py")
    remote = "/data/local/tmp/en-gow3.apk"
    print("Installing", apks[-1].name, f"({apks[-1].stat().st_size:,} bytes)")
    adb.push(serial, apks[-1], remote)
    result = sh(serial, "pm install -r " + remote, timeout=300)
    sh(serial, "rm -f " + remote)
    if "Success" not in result:
        raise RuntimeError("Install failed: " + result)
    print("Installed.")


def remote_sizes(serial, folder):
    out = sh(serial, f"cd '{folder}' 2>/dev/null && find . -type f -exec stat -c '%s %n' {{}} +", timeout=120)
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
          f"({total / 2**30:.2f} GiB)")
    # adb's sync service may not create folders inside Android/data on Android 11+, but the
    # shell user may write there. Folders are made with mkdir, files are streamed through cat.
    folders = sorted({str(Path(rel).parent.as_posix()) for _, rel in todo} - {"."})
    for i in range(0, len(folders), 40):
        batch = " ".join(quote(f"{remote_root}/{d}") for d in folders[i:i + 40])
        sh(serial, "mkdir -p " + batch)
    done = 0
    start = last = time.time()
    for src, rel in todo:
        reply = adb.exec_in(serial, "cat > " + quote(f"{remote_root}/{rel}"), src).decode(errors="replace").strip()
        if reply:
            raise RuntimeError(f"Copy of {rel} failed: {reply}")
        done += src.stat().st_size
        if time.time() - last > 20:
            last = time.time()
            rate = done / 2**20 / max(1e-6, last - start)
            print(f"  {done / 2**30:.2f} / {total / 2**30:.2f} GiB  ({rate:.0f} MB/s)", flush=True)
    return len(todo)


def push_data(serial):
    bulk = env.bulk_root(required=True)
    disc = bulk / "game-inputs/gow3/disc"
    tu = bulk / "game-inputs/gow3/tu6-package"
    if not (disc / "default.xex").is_file() or not (tu / "default.xexp").is_file():
        raise RuntimeError("Game inputs are missing on the bulk drive; see docs/OWNER_CODEGEN.md.")
    free = sh(serial, "df -k /sdcard | tail -1").split()
    print("Device storage (KiB total/used/free):", " ".join(free[1:4]) if len(free) > 3 else free)
    game = [(f, f.relative_to(disc).as_posix()) for f in sorted(disc.rglob("*")) if f.is_file()]
    game.append((tu / "default.xexp", "default.xexp"))
    update = [(f, f.relative_to(tu).as_posix()) for f in sorted(tu.rglob("*"))
              if f.is_file() and f.name != "default.xexp"]
    sh(serial, f"mkdir -p '{FILES}/game' '{FILES}/update'")
    push_tree(serial, game, f"{FILES}/game")
    push_tree(serial, update, f"{FILES}/update")
    print("Game files are in place.")


def collect(serial, label="run"):
    stamp = time.strftime("%Y%m%d-%H%M%S")
    dest = env.captures_dir() / f"gow3-{label}-{stamp}"
    dest.mkdir(parents=True, exist_ok=True)
    pid = sh(serial, f"pidof {PKG}").strip()
    (dest / "state.txt").write_text(
        f"time {stamp}\npid '{pid}' ({'running' if pid else 'not running'})\n"
        + sh(serial, f"dumpsys activity activities | grep -E 'ResumedActivity|{PKG}' | head -8")
        + "\n--- files\n" + sh(serial, f"ls -la '{FILES}' '{FILES}/logs' 2>&1"), encoding="utf-8")
    listing = sh(serial, f"ls '{FILES}/logs' 2>/dev/null").split()
    for name in listing:
        data = adb.stream(serial, f"exec:tail -c 4000000 '{FILES}/logs/{name}'", timeout=60)
        (dest / name).write_bytes(data)
    logcat = adb.stream(serial, "exec:logcat -d -t 6000 -v threadtime", timeout=60).decode(errors="replace")
    keep = [l for l in logcat.splitlines() if any(k in l for k in
            ("EmergenceGow3", "SDL", PKG, "DEBUG", "libc    :", "AndroidRuntime", "vulkan", "Vulkan", "Adreno", "lowmemorykiller", "ActivityManager: Process"))]
    (dest / "logcat-filtered.txt").write_text("\n".join(keep) + "\n", encoding="utf-8")
    crash = adb.stream(serial, "exec:logcat -d -b crash -t 300", timeout=60).decode(errors="replace")
    (dest / "logcat-crash.txt").write_text(crash, encoding="utf-8")
    print(f'Logs saved: "{dest}"  (app {"running" if pid else "NOT running"})')
    return dest, bool(pid)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("action", choices=["install", "push-data", "run", "logs", "stop", "remove-data"])
    p.add_argument("--serial")
    p.add_argument("--seconds", type=int, default=25)
    p.add_argument("--args", default="", help="extra SDK settings for this launch, e.g. \"--log.level=debug\"")
    p.add_argument("--press-start-after", type=int, metavar="S", help="send the Start button S seconds after launch")
    a = p.parse_args()
    serial = adb.pick_device(a.serial)
    if a.action == "install":
        install(serial)
    elif a.action == "push-data":
        push_data(serial)
    elif a.action == "stop":
        print(sh(serial, f"am force-stop {PKG}") or "stopped")
    elif a.action == "remove-data":
        print(sh(serial, f"rm -rf '{FILES}/game' '{FILES}/update' && echo removed"))
    elif a.action == "logs":
        collect(serial, "logs")
    else:
        sh(serial, f"am force-stop {PKG}")
        sh(serial, "logcat -c")
        sh(serial, f"rm -f '{FILES}'/logs/*")
        extra = f" --es en_args {quote(a.args)}" if a.args else ""
        print(sh(serial, f"am start -n {PKG}/.GameActivity{extra}").strip())
        waited = 0
        if a.press_start_after is not None:
            time.sleep(a.press_start_after)
            waited = a.press_start_after
            sh(serial, "input keyevent 108")  # KEYCODE_BUTTON_START
            print("Sent the Start button.")
        print(f"Waiting {max(0, a.seconds - waited)} s...")
        time.sleep(max(0, a.seconds - waited))
        collect(serial, "run")


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError) as e:
        raise SystemExit(str(e) + "\nThe existing ADB server was not started or stopped.")
