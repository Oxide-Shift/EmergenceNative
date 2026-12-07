"""Load Gears of War campaign chapters on the Thor one after another and record how each runs.

For every chapter asked for: end the game if it runs, put the disc's start checkpoint for that
chapter into the profile's save slot, start the game through the launcher, walk the menus
(Start > Campaign > Single Player > Continue Campaign > Casual), wait for the chapter, take a
picture, walk and look around, take a second picture, and read the frame times the game logged
(hitch log at 1 ms, so every frame) for the time after loading. At the end a table of all chapters.

  thor_sweep.py <chapters> [--seconds N] [--walk N] [--floor P] [--dry-run]
      <chapters>   checkpoint numbers 37..69 as on the disc (37 is the prologue cell), "40-45", or "all"
      --seconds    wait after the menu keys before the first picture (default 45)
      --walk       seconds of walking and looking around after it (default 40)
      --floor      stop when the battery falls to this level (default 25, the director's rule)
      --boot       seconds from launch to the title screen (default 60; the bootstrap waits at least 150,
                   because the first start after a new pack prepares the whole shader list)
      --burst N    N more pictures, --burst-every seconds apart (default 3), after the first one; with
                   chapter 37 (the prologue cell) and --seconds 5 they cover the opening cutscene
                   (Dom's close-ups about 45 s after the menu keys)
      --dry-run    print what would be done, touch nothing
      (create tmp/gow1-thor-sweep.stop to stop cleanly before the next chapter)
      --x "<opts>"  extra start options for the run, e.g. --x "--en.env=TU_DEBUG=sysmem"

Needs: Gears of War set up on the device. If the profile has no checkpoint yet (the save slot
user/<xuid>/4D5307D5/00000001/default_checkpoint.sav/<profile file> is missing), the sweep first starts a
New Campaign on Casual to make one, and removes it again at the end. The keys are sent
blind; only the pictures show whether a chapter was reached, so look at them before trusting a row.

Test aids, written for the run and removed at the end: files/gow1/en_args.txt with
--hid.mnk_mode=true (injected keys act as the pad) and --gpu.vulkan.hitch_log_ms=1. The player's
own checkpoint is copied aside first and put back at the end.

Results: captures/gow1-thor-sweep-<time>/ on the bulk drive (pictures and summary.txt).
"""
import argparse
import re
import statistics
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import adb_client as adb  # noqa: E402
import env  # noqa: E402

PKG = "org.emergencenative.frontend"
ROOT = f"/sdcard/Android/data/{PKG}/files/gow1"
SLOT_DIR = f"{ROOT}/user/B13EBABEBABEBABE/4D5307D5/00000001/default_checkpoint.sav"
HEADER = f"{ROOT}/user/B13EBABEBABEBABE/4D5307D5/Headers/00000001/default_checkpoint.sav.header"
KEPT = "/sdcard/Download/gow1-sweep-kept.sav"
STOP_FILE = Path(env.ROOT) / "tmp" / "gow1-thor-sweep.stop"  # create it to stop cleanly before the next chapter
ARGS = "--hid.mnk_mode=true --gpu.vulkan.hitch_log_ms=1"
K = {"start": 66, "a": 62, "b": 67, "up": 51, "down": 47, "left": 29, "right": 32}
MENU = [("start", 150, 6), ("a", 150, 4), ("a", 150, 4), ("down", 220, 1.5), ("a", 150, 4), ("a", 150, 0)]
WALK = [("up", 4000), ("left", 1500), ("up", 3000), ("right", 3000), ("up", 3000), ("down", 2000)]


def sh(serial, cmd, timeout=60):
    return adb.stream(serial, "shell:" + cmd, timeout=timeout).decode(errors="replace")


def battery(serial):
    for line in sh(serial, "dumpsys battery").splitlines():
        if line.strip().startswith("level:"):
            return int(line.split(":")[1])
    return -1


def game_running(serial):
    return ":game" in sh(serial, "ps -A | grep frontend:game")


def say(msg):
    print(time.strftime("%H:%M:%S ") + msg, flush=True)


class Failed(Exception):
    """A step that must not go unnoticed: the run stops, says why, and leaves a picture."""


def device_time(serial):
    return sh(serial, "date +'%m-%d %H:%M:%S.000'").strip()


def keys_seen(serial, since):
    """How many key presses the game host logged since the device time `since`."""
    out = sh(serial, f"logcat -d -T '{since}' -s EmergenceHost:I", timeout=30)
    return sum(1 for line in out.splitlines() if "EmergenceHost: key " in line)


def key(serial, name, hold):
    """Press a key on the game's display. (The host logs each key code only once per start, so a
    press cannot be confirmed from the log; progress is checked by its effects instead: the game
    process, the checkpoint written, the pictures.)"""
    sh(serial, f"input -d 0 keycombination -t {hold} {K[name]} {K[name]}", timeout=30)

def start_game(serial, boot):
    """Start gow1 through the launcher and wait until its process runs and the title had `boot` s."""
    since = device_time(serial)
    # An asleep screen (a charging Thor left idle) swallows the play request: wake it first.
    sh(serial, "input keyevent 224")
    time.sleep(1)
    sh(serial, f"am start -n {PKG}/.MainActivity --es play gow1 --es intro off")
    for i in range(30):
        if game_running(serial):
            break
        if i in (10, 20):
            # The launcher of 2026-12-03 (APK 97228621) ignored a play request sent right after an end
            # (it sat on the game's page): ask again.
            sh(serial, f"am start -n {PKG}/.MainActivity --es play gow1 --es intro off")
        time.sleep(1)
    else:
        why = sh(serial, f"logcat -d -T '{since}' | grep -E 'play requested|EmergenceHost' | tail -5")
        raise Failed("the game did not start within 30 s; launcher said: " + (why.strip() or "nothing"))
    say(f"game started; waiting {boot} s for the title")
    time.sleep(boot)
    if not game_running(serial):
        raise Failed("the game process ended during start-up")


def shot(serial, path):
    path.write_bytes(adb.stream(serial, "exec:screencap -p", timeout=30))


def end_game(serial):
    sh(serial, f"am start -n {PKG}/.MainActivity --es end 1 --es intro off")
    for _ in range(10):
        time.sleep(1)
        if not game_running(serial):
            return True
    return False


HITCH = re.compile(r"HITCH (\d+) ms: pipelines (\d+) \((\d+) ms, (\d+) queued\), shaders (\d+) \((\d+) ms\), "
                   r"textures (\d+) \((\d+) ms\), file reads (\d+) \((\d+) KiB, (\d+) ms\)"
                   r".*?(?:draws (\d+) \((\d+) ms\), copies (\d+) \((\d+) ms\), submissions (\d+) \((\d+) ms\))?")


def frame_times(serial, since_line):
    """Frames from the newest game log, from line number since_line on: (ms, pipeline+shader ms,
    texture+file ms, draws, draw+submit ms) per frame, from the SDK's hitch log (hitch_log_ms=1)."""
    log = sh(serial, f"ls -t {ROOT}/logs/gow1_*.log | head -1").strip()
    out = sh(serial, f"tail -n +{since_line} {log} | grep HITCH", timeout=120)
    frames = []
    for line in out.splitlines():
        m = HITCH.search(line)
        if m:
            g = [int(x) if x is not None else 0 for x in m.groups()]
            frames.append((g[0], g[2] + g[5], g[7] + g[10], g[11], g[12] + g[16]))
    return frames


def describe(frames):
    """Median/p95/max, and for the slow frames (over 34 ms) where the time went, by milliseconds:
    shader/pipeline creation, texture/file loading, and the graphics thread's draw + submit work,
    each against the normal frames. (Counts mislead: almost every frame loads some textures.)"""
    v = sorted(f[0] for f in frames)
    slow = [f for f in frames if f[0] > 34]
    rest = [f for f in frames if f[0] <= 34] or [(0, 0, 0, 0, 0)]
    avg = lambda rows, i: sum(r[i] for r in rows) / max(1, len(rows))
    return (f"frames {len(v)}, median {statistics.median(v):.0f} ms, p95 {v[int(len(v) * 0.95)]:.0f} ms, "
            f"max {v[-1]:.0f} ms, over 50 ms {sum(1 for x in v if x > 50)}, over 100 ms {sum(1 for x in v if x > 100)} "
            f"| over 34 ms {len(slow)}: avg shader {avg(slow, 1):.1f} ms, "
            f"texture/file {avg(slow, 2):.1f} ms, draws {avg(slow, 3):.0f} (normal {avg(rest, 3):.0f}), "
            f"draw+submit {avg(slow, 4):.1f} ms (normal {avg(rest, 4):.1f})")

JUDGED = re.compile(r"OCCLUSION answers judged 5 s: (\d+) \| hidden but really visible.*?: ([\d ]+) \|")


def occlusion_and_faults(serial, since_line):
    """From the newest game log, from since_line on: wrong "hidden" answers per minute (mean of the 5 s
    windows of the SDK's judged line), how many "gow1 FATAL" lines and whether a guest crash or abort was logged."""
    log = sh(serial, f"ls -t {ROOT}/logs/gow1_*.log | head -1").strip()
    out = sh(serial, f"tail -n +{since_line} {log} | grep -E 'OCCLUSION answers judged|gow1 FATAL|crash report|abort'",
             timeout=120)
    wrong = [sum(int(x) for x in m.group(2).split()) for m in JUDGED.finditer(out)]
    fatal = out.count("gow1 FATAL")
    crash = "crash report" in out or "abort" in out.lower().replace("gow1 fatal", "")
    per_min = f"{12 * sum(wrong) / len(wrong):.0f}" if wrong else "-"
    return f"wrong hidden/min {per_min}, FATAL lines {fatal}{', CRASH/ABORT LOGGED' if crash else ''}"


SLEEP_LINES = ["Presentation suspended: the window's surface is gone", "Game hidden: system UI notification 1",
               "Presentation resumed on a new window surface", "Game shown: system UI notification 0"]


def sleep_test(serial, picture, since_line):
    """Sleep and wake the device mid-level (SDK 0054/0055 check for the Gears 3 session): the same game
    process before and after, a picture 5 s after waking, and which of the four log lines appeared."""
    pid_before = sh(serial, f"pidof {PKG}:game").strip()
    sh(serial, "input keyevent 223")
    time.sleep(5)
    sh(serial, "input keyevent 224")
    time.sleep(2)
    locked = "mDreamingLockscreen=true" in sh(serial, "dumpsys window | grep -i lockscreen") or \
             "showing=true" in sh(serial, "dumpsys window | grep -i keyguard")
    if locked:
        sh(serial, "input swipe 960 900 960 200 300")
    time.sleep(3)
    shot(serial, picture)
    # A resumes from the pause menu (Gears 1 pauses via the pads reading disconnected while hidden).
    key(serial, "a", 150)
    time.sleep(3)
    shot(serial, picture.with_name(picture.stem + "-after-a.png"))
    pid_after = sh(serial, f"pidof {PKG}:game").strip()
    log = sh(serial, f"ls -t {ROOT}/logs/gow1_*.log | head -1").strip()
    text = sh(serial, f"tail -n +{since_line} {log} | grep -E 'Presentation (suspended|resumed)|Game (hidden|shown)'", timeout=60)
    seen = [line for line in SLEEP_LINES if line in text]
    same = "same process" if pid_before and pid_before == pid_after else f"process {pid_before or 'none'} -> {pid_after or 'none'}"
    return f"{same}, lock screen {'swiped' if locked else 'no'}, log lines {len(seen)}/4, picture {picture.name}"


def log_lines(serial):
    log = sh(serial, f"ls -t {ROOT}/logs/gow1_*.log 2>/dev/null | head -1").strip()
    if not log:
        return 1
    n = sh(serial, f"wc -l < {log}").strip()
    return int(n) + 1 if n.isdigit() else 1


def parse(spec):
    if spec == "all":
        return list(range(37, 70))
    out = []
    for part in spec.replace(",", " ").split():
        lo, _, hi = part.partition("-")
        out += list(range(int(lo), int(hi or lo) + 1))
    return [c for c in out if 37 <= c <= 69]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("chapters")
    ap.add_argument("--seconds", type=int, default=45)
    ap.add_argument("--walk", type=int, default=40)
    ap.add_argument("--floor", type=int, default=25)
    ap.add_argument("--boot", type=int, default=60, help="seconds from launch to the title screen (first start after a new shader list: 150)")
    ap.add_argument("--burst", type=int, default=0, help="extra pictures after the first one, before walking")
    ap.add_argument("--burst-every", type=float, default=3.0, help="seconds between burst pictures")
    ap.add_argument("--sleep-test", action="store_true",
                    help="after the first picture of each chapter, sleep and wake the device and check the game survived")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--x", default="", help="extra options for en_args.txt, e.g. \"--en.env=TU_DEBUG=sysmem\"")
    ap.add_argument("--no-hitch", action="store_true", help="leave the hitch log off (no frame times in the rows)")
    ap.add_argument("--pause", action="store_true", help="after --seconds, open the pause menu and stay paused for --walk seconds "
                    "(flicker check over a still scene; the owner's Hoffman report 2026-12-07)")
    ap.add_argument("--save-file", default="", help="device path of a checkpoint to start from instead of the disc's "
                    "chapter start (e.g. a player's checkpoint pushed to /sdcard/Download); the chapter number is then a label")
    a = ap.parse_args()
    global ARGS
    if a.no_hitch:  # measure frame rate from outside (the hitch log's own timers cost time)
        ARGS = ARGS.replace("--gpu.vulkan.hitch_log_ms=1", "").strip()
    ARGS = (ARGS + " " + a.x).strip()
    chapters = parse(a.chapters)
    if not chapters:
        sys.exit("no chapters in 37..69")
    serial = adb.pick_device()
    files = sh(serial, f"ls {SLOT_DIR} 2>/dev/null").split()
    made = False
    if not files and not a.dry_run:
        if game_running(serial) and not end_game(serial):
            sys.exit("the game is running and did not end; not touching anything")
        say("no checkpoint yet: starting a New Campaign once to make the save slot")
        sh(serial, f"echo '{ARGS}' > {ROOT}/en_args.txt")
        try:
            # The first start after a new pack prepares the whole shader list behind the progress bar.
            start_game(serial, max(a.boot, 150))
            for name, hold, wait in [("start", 150, 6), ("a", 150, 4), ("a", 150, 4), ("a", 150, 4), ("a", 150, 0)]:
                key(serial, name, hold)
                time.sleep(wait)
            for _ in range(60):
                files = sh(serial, f"ls {SLOT_DIR} 2>/dev/null").split()
                if files:
                    break
                time.sleep(2)
            else:
                raise Failed("New Campaign did not write a checkpoint within 120 s")
        except Failed as e:
            pic = env.captures_dir() / time.strftime("gow1-thor-sweep-FAILED-%Y%m%d-%H%M%S.png")
            shot(serial, pic)
            end_game(serial)
            sh(serial, f"rm -f {ROOT}/en_args.txt")
            say(f"FAILED: {e}; picture {pic}")
            sys.exit(1)
        end_game(serial)
        made = True
        say(f"save slot made: {files}")
    if len(files) != 1 and not a.dry_run:
        sh(serial, f"rm -f {ROOT}/en_args.txt")
        say(f"FAILED: save slot not usable ({files or 'missing'})")
        sys.exit(1)
    slot = f"{SLOT_DIR}/{files[0]}" if files else f"{SLOT_DIR}/<profile file>"
    print(f"chapters {chapters}; slot {slot}; battery {battery(serial)}%", flush=True)
    if a.dry_run:
        for c in chapters:
            print(f"  ch{c}: end game, copy WarGame/Checkpoints/chapter{c}.sav -> slot, start, keys "
                  f"{[m[0] for m in MENU]}, wait {a.seconds}s, shot, walk {a.walk}s, shot, frame times")
        return
    if game_running(serial) and not end_game(serial):
        sys.exit("the game is running and did not end; not touching anything")
    out = env.captures_dir() / time.strftime("gow1-thor-sweep-%Y%m%d-%H%M%S")
    out.mkdir(parents=True)
    rows = []
    sh(serial, f"cp {slot} {KEPT}; echo '{ARGS}' > {ROOT}/en_args.txt")
    try:
        for c in chapters:
            if STOP_FILE.exists():
                STOP_FILE.unlink()
                print(f"stop file found: stopping before chapter {c}", flush=True)
                rows.append(f"ch{c}: not run, stopped by request")
                break
            level = battery(serial)
            if level <= a.floor:
                print(f"battery {level}% at the floor: stopping before chapter {c}", flush=True)
                rows.append(f"ch{c}: not run, battery {level}%")
                break
            if game_running(serial) and not end_game(serial):
                rows.append(f"ch{c}: not run, the game did not end")
                break
            src = a.save_file or f"{ROOT}/game/WarGame/Checkpoints/chapter{c}.sav"
            sh(serial, f"rm -f {slot} && cat {src} > {slot}")
            try:
                start_game(serial, a.boot)
                for name, hold, wait in MENU:
                    key(serial, name, hold)
                    time.sleep(wait)
            except Failed as e:
                shot(serial, out / f"ch{c}-FAILED.png")
                say(f"ch{c}: FAILED: {e}")
                rows.append(f"ch{c}: FAILED: {e}")
                continue
            start_line = log_lines(serial)
            time.sleep(a.seconds)
            shot(serial, out / f"ch{c}-a.png")
            for i in range(a.burst):  # a picture series, e.g. through ch37's opening cutscene
                time.sleep(a.burst_every)
                shot(serial, out / f"ch{c}-a{i + 1:02d}.png")
            if a.sleep_test:
                rows.append(f"ch{c}: sleep test: {sleep_test(serial, out / f'ch{c}-sleep.png', start_line)}")
                say(rows[-1])
            t_end = time.time() + a.walk
            if a.pause:  # the pause menu over a still scene, for a flicker check: no walking, stay paused
                key(serial, "start", 150)
                time.sleep(max(0.0, t_end - time.time()))
            while time.time() < t_end:
                for name, hold in WALK:
                    if time.time() >= t_end:
                        break
                    try:
                        key(serial, name, hold)
                    except Failed as e:  # a lost walking key costs a little movement, not the chapter
                        say(f"ch{c}: {e}")
            shot(serial, out / f"ch{c}-b.png")
            alive = game_running(serial)
            frames = frame_times(serial, start_line)
            if frames:
                row = (f"ch{c}: {describe(frames)} | {occlusion_and_faults(serial, start_line)}"
                       f"{'' if alive else ', GAME GONE'}, battery {battery(serial)}%")
            else:
                row = f"ch{c}: no frame times{'' if alive else ', GAME GONE'}"
            say(row)
            rows.append(row)
    finally:
        end_game(serial)
        if made:
            sh(serial, f"rm -f {ROOT}/en_args.txt {slot} {HEADER} {KEPT}")
        else:
            sh(serial, f"rm -f {ROOT}/en_args.txt; rm -f {slot} && cat {KEPT} > {slot}; rm -f {KEPT}")
        (out / "summary.txt").write_text("\n".join(rows) + "\n", encoding="utf-8")
        print(f"results in {out}", flush=True)


if __name__ == "__main__":
    main()
