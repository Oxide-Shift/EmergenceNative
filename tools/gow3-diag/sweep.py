"""Start campaign chapters on the Thor one after another and record how each runs (owner-run).

For every chapter asked for: put a known save folder on the device, start the game, go through
Campaign > Standard > Select Chapter to that chapter, record with watch.py for a while (walking
forward now and then), keep one screenshot, stop the game. At the end a table of all chapters.

  sweep.py <chapters> [--seconds N] [--save NAME] [--profile] [--x "<options>" ...]
      <chapters>   numbers 0..30 as in the game's config (0 = prologue), e.g. "1 5 9 14 20 27",
                   a range "7-13", or "all"

Needs: every chapter unlocked (tools/gow3_config.py preset `unlock-chapters`, applied to the
Thor), and a save copy whose slot 1 is in use (default: the copy named `sweep-base`; make it once
with `saves.py pull sweep-base`), because the menu path below includes the "overwrite slot 1"
question. Nobody may touch the Thor while it runs: the keys are sent blind, and only the
screenshots tell whether a chapter was really reached, so look at them before trusting a row.

Stops at the battery floor like the other tools. Results: captures/gow3-sweep-<time>/ on the
bulk drive (recorder files, screenshots, summary.txt).
"""
import argparse
import os
import re
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
sys.path.insert(0, str(HERE))
import adb_client as a  # noqa: E402
import env  # noqa: E402

PKG = "org.emergencenative.gow3"
FILES = f"/sdcard/Android/data/{PKG}/files"
PROC = PKG
STOP = f"am force-stop {PKG}"
# EN_GOW3_HOST=1: the game runs inside the Emergence Native app from installed packs (host/android),
# as process <app>:game with its data in the app's gow3 folder; it is ended through the app.
NOT_IN_LEVEL = "the chapter did not start: still in a menu after three attempts"
HOST = os.environ.get("EN_GOW3_HOST", "1") == "1"  # the default: the development app was removed on 2026-11-29
if HOST:
    PKG = "org.emergencenative.frontend"
    FILES = f"/sdcard/Android/data/{PKG}/files/gow3"
    PROC = PKG + ":game"
    STOP = f"am start -n {PKG}/.MainActivity --es end 1 --es intro off"
FRONTEND = "org.emergencenative.frontend"
# Chapters per act, from [ChapterN GearCampaignChapterData] ActNum in Xbox360-GearGame.ini.
ACTS = [7, 7, 5, 6, 6]
SHOTS_EVERY = 0      # --shots-every S: a picture every S seconds during the run
TURN = os.environ.get("EN_SWEEP_TURN", "") == "1"  # look away and back between walks
KEEP_RUNNING = False  # --keep: leave the game in the last chapter for experiments by hand
KEYS = {"start": 66, "a": 62, "b": 67, "up": 51, "down": 47, "left": 29, "right": 32}


def place(chapter):
    """(act, position in the act) of a chapter number."""
    for act, count in enumerate(ACTS):
        if chapter < count:
            return act, chapter
        chapter -= count
    raise SystemExit("chapter numbers go from 0 to 30")


def parse_chapters(words):
    out = []
    for w in words:
        if w == "all":
            out.extend(range(sum(ACTS)))
        elif "-" in w:
            lo, hi = w.split("-")
            out.extend(range(int(lo), int(hi) + 1))
        else:
            out.append(int(w))
    for c in out:
        place(c)
    return out


class Device:
    def __init__(self):
        self.serial = a.pick_device()

    def sh(self, command, timeout=60):
        return a.stream(self.serial, "shell:" + command, timeout=timeout).decode(errors="replace")

    def battery(self):
        for line in self.sh("dumpsys battery").splitlines():
            if line.strip().startswith("level:"):
                return int(line.split(":")[1])
        return 100

    def in_front(self):
        # The game process, not the window focus: the launcher's lower-screen panel holds the focus
        # while a game runs on the Thor (found by Gears 2, 2026-12-02), so a focus check refused
        # every key. With no game process the keys would land in the launcher, so none are sent.
        if HOST:
            focus = self.sh("dumpsys window displays | grep -E mCurrentFocus")
            return "GameHostActivity" in focus
        return bool(self.sh(f"pidof {PKG}:game").strip())

    def key(self, name, wait):
        # Never type into anything else: the launcher is in front when the game has exited.
        if not self.in_front():
            raise RuntimeError("the game is not in front")
        k = KEYS[name]
        self.sh(f"input keycombination -t 150 {k} {k}")
        time.sleep(wait)

    def walk(self, seconds):
        if self.in_front():
            self.sh(f"input keycombination -t {int(seconds * 1000)} 51 51", 30 + int(seconds))

    def launch(self, options):
        """Open the game the way the owner does: from the Emergence Native app.

        The app starts the game without options, so they go into <files>/en_args.txt, which the
        game reads when it is opened without any (GameActivity.extraArgs). The app takes the
        game to play as a string extra ("play"), the same path as its Play now button. Falls back
        to starting the game activity directly when the app is missing or the game did not come
        to the front, and says so."""
        if HOST:
            self.sh(f"echo '{options}' > {FILES}/en_args.txt")
        else:
            self.sh(f"run-as {PKG} sh -c \"echo '{options}' > {FILES}/en_args.txt\"")
        self.sh(f"am start -n {FRONTEND}/.MainActivity --es play gow3 --es intro off")
        for _ in range(15):
            time.sleep(1)
            if self.in_front():
                return
        if HOST:
            raise RuntimeError("the game did not open inside the Emergence Native app")
        print("NOTE: the game did not open from the Emergence Native app; started directly", flush=True)
        self.sh(f"am start -n {PKG}/.GameActivity --es en_args '{options}'")

    def wait_for_title(self):
        """Start-up is black, then white logos, then the dark grey title screen.

        The logo videos pass through the same brightness, so nothing is accepted before 85 s
        (the title has never appeared earlier than about 75 s on the Thor)."""
        time.sleep(85)
        hits = 0
        for _ in range(60):
            raw = a.stream(self.serial, "exec:screencap", timeout=60)
            px = raw[12:]
            sample = px[1::4 * 997]
            level = sum(sample) / max(1, len(sample))
            hits = hits + 1 if 35 < level < 100 else 0
            if hits >= 2:
                return True
            time.sleep(3)
        return False

    def picture(self):
        """A thin sample of the screen, to tell whether it changed."""
        raw = a.stream(self.serial, "exec:screencap", timeout=60)
        return raw[12:][1::4 * 499]

    def press_start(self):
        """Start on the title screen, repeated until the picture really changes to the main menu
        (a press during the title's fade-in is ignored)."""
        for _ in range(4):
            time.sleep(4)
            before = self.picture()
            self.key("start", 8)
            after = self.picture()
            n = min(len(before), len(after))
            if n and sum(abs(x - y) for x, y in zip(before[:n], after[:n])) / n > 12:
                return True
        return False

    def key_seen(self, name, wait, tries=3):
        """A menu press that must change the picture, repeated when it did not.

        The first press after the main menu appears is sometimes lost on the Thor: the run then
        walked the wrong menu (2026-11-29: Horde's lobby in place of a campaign chapter, and
        several runs that sat on Campaign > Standard)."""
        for _ in range(tries):
            before = self.picture()
            self.key(name, wait)
            after = self.picture()
            n = min(len(before), len(after))
            if n and sum(abs(x - y) for x, y in zip(before[:n], after[:n])) / n > 4:
                return True
        return False

    def screenshot(self, path):
        path.write_bytes(a.stream(self.serial, "exec:screencap -p", timeout=60))


ADDONS = "0000000000000000"  # installed add-ons (RAAM's Shadow, 2 GB) live inside the save folder


def swap_in(dev, save):
    """Put the sweep's save set in place for one run. The player's own save folder is set aside
    as user.player (once) and the add-ons are carried over to the live folder by renaming, never
    copied and never deleted. Every step stops the chain when it fails: on 2026-11-29 an older
    version ran "rm -rf user" on a folder that held the add-ons and then copied into what was
    left, which deleted RAAM's Shadow from the device and nested the save folders."""
    # 2026-12-07: user.sweep-base was gone from the Thor; the cp below then failed after the add-ons
    # were moved out and the player's folder set aside, and the game made an empty profile. Check first.
    return dev.sh(
        f"cd {FILES} || exit 1; "
        f"if [ ! -d user.{save} ]; then echo SWAP-FAILED no user.{save} on the device; exit 1; fi; "
        f"if [ -d user/{ADDONS} ]; then mv user/{ADDONS} addons.keep || exit 1; fi; "
        f"if [ -d user.player/{ADDONS} ] && [ ! -e addons.keep ]; then mv user.player/{ADDONS} addons.keep || exit 1; fi; "
        f"if [ -d user.player ]; then rm -rf user; else mv user user.player; fi; "
        f"if [ -e user ]; then echo SWAP-FAILED user could not be removed; exit 1; fi; "
        f"cp -r user.{save} user || exit 1; "
        f"if [ -d addons.keep ]; then mv addons.keep user/{ADDONS}; fi")


def swap_out(dev):
    """Put the player's own save folder back, with the add-ons."""
    return dev.sh(
        f"cd {FILES} || exit 1; [ -d user.player ] || exit 0; "
        f"if [ -d user/{ADDONS} ]; then mv user/{ADDONS} addons.keep || exit 1; fi; "
        f"rm -rf user; "
        f"if [ -e user ]; then echo SWAP-FAILED user could not be removed; exit 1; fi; "
        f"mv user.player user || exit 1; "
        f"if [ -d addons.keep ] && [ ! -e user/{ADDONS} ]; then mv addons.keep user/{ADDONS}; fi")


def run_chapter(dev, chapter, seconds, save, out, profile=False, extra="", tag=""):
    act, index = place(chapter)
    label = f"ch{chapter:02d}{tag}"
    py = [sys.executable]
    if HOST:
        # The save set for the sweep lies beside the live one (put there once by hand). The
        # player's own saves are set aside as user.player and put back when the sweep ends.
        if "SWAP-FAILED" in swap_in(dev, save):
            return label, "failed: the save folder could not be swapped; nothing was started"
    else:
        subprocess.run(py + [str(HERE / "saves.py"), "push", save], check=True, capture_output=True)
    dev.sh("input keyevent 224")
    dev.launch(("--hid.mnk_mode=true " + extra).strip())
    if not dev.wait_for_title():
        return label, "title screen not reached"
    if not dev.press_start():
        return label, "main menu not reached"
    dev.key_seen("a", 5)     # Campaign
    dev.key("a", 3)          # Standard
    dev.key("down", 1)
    dev.key("down", 1)
    dev.key("a", 4)          # Select Chapter
    dev.key("a", 4)          # slot 1
    dev.key("a", 4)          # overwrite
    for _ in range(act):
        dev.key("right", 1)
    dev.key("a", 4)          # act
    for _ in range(index):
        dev.key("right", 1)
    dev.key("a", 4)          # chapter
    recorder = subprocess.Popen(py + [str(HERE / "watch.py"), "record", label, "--seconds", str(seconds)],
                                stdout=subprocess.PIPE, text=True, encoding="utf-8", errors="replace")
    time.sleep(3)
    dev.key("a", 0)          # difficulty: the chapter starts loading
    t0 = time.time()
    clock = [int(x) for x in dev.sh("date +%H:%M:%S").strip().split(":")]
    device_t0 = clock[0] * 3600 + clock[1] * 60 + clock[2]
    shots = 0

    def pause(length):
        # With --shots-every, pictures during the run (each one stalls the game for a moment,
        # so such a run is for looking at, not for frame rates).
        nonlocal shots
        end = time.time() + length
        while time.time() < end:
            if SHOTS_EVERY:
                dev.screenshot(out / f"{label}-s{shots:02d}.png")
                shots += 1
                time.sleep(max(0, min(SHOTS_EVERY, end - time.time())))
            else:
                time.sleep(end - time.time())

    pause(60)
    if "hitch_log_ms" in extra:
        # Is this a level, or still a menu? Key presses sent to the Thor's menus are sometimes
        # lost, and a run then measures the Campaign menu at a steady 30 fps (2026-11-29). The
        # engine's five-second occlusion line counts a few dozen results in a menu and
        # thousands in a level or a cutscene.
        counts = dev.sh(f"grep 'OCCLUSION 5 s' $(ls -t {FILES}/logs/gow3_*.log | head -1) | tail -n 4")
        seen = [int(m) for m in re.findall(r"OCCLUSION 5 s: (\d+) results", counts)]
        # 2026-12-07: with EN_GOW3_OCCLUSION_PRIMS=auto a level can stay under 300 results (the 14:25
        # sweep called every chapter a menu); the engine's place line names the level outright.
        in_level = dev.sh(f"grep -c 'place .GearGame_P' $(ls -t {FILES}/logs/gow3_*.log | head -1)").strip()
        if in_level.isdigit() and int(in_level) > 0:
            seen = []
        if seen and max(seen) < 300:
            dev.screenshot(out / f"{label}-menu.png")
            recorder.kill()
            recorder.communicate()
            dev.sh(STOP)
            time.sleep(4)
            return label, NOT_IN_LEVEL
    if TURN and dev.in_front():
        # Owner, 2026-12-03: in Act I's opening LB ("skip the tutorial") gives free movement; a test
        # that stands in one spot does not show pop-in, walking through new rooms does.
        for _ in range(3):
            dev.sh("input keycombination -t 200 8 8")
            time.sleep(1.5)
    leg = 0
    while time.time() - t0 < seconds - 15:
        if TURN:
            # Roam: walk, walk while turning (W with the right stick's arrow keys, in
            # keyboard-as-gamepad mode), look away and back. Blind, so it also runs into walls;
            # the turn direction alternates so the path wanders instead of circling.
            a_, b_ = (22, 21) if leg % 2 == 0 else (21, 22)
            leg += 1
            for codes, ms in (((51, 51), 3500), ((51, a_), 1400), ((51, 51), 3000), ((51, b_), 2200),
                              ((a_, a_), 900), ((b_, b_), 1800), ((51, a_), 900)):
                if dev.in_front():
                    dev.sh(f"input keycombination -t {ms} {codes[0]} {codes[1]}", 30)
            pause(1)
        else:
            dev.walk(5)
            pause(10)
    text = recorder.communicate(timeout=seconds + 120)[0]
    dev.screenshot(out / f"{label}.png")
    hitch_text = ""
    if "hitch_log_ms" in extra:
        # What the engine says about its long frames, from 45 s after the chapter was chosen
        # (the load itself is not play).
        import hitches
        newest = dev.sh(f"ls -t {FILES}/logs/gow3_*.log").split()
        raw = dev.sh(f"grep -h HITCH {newest[0]}", 120) if newest else ""
        (out / f"{label}-hitches.txt").write_text(raw, encoding="utf-8")
        counted = {}
        for h in hitches.parse(raw):
            if (h["t"] - device_t0) % 86400 >= 45:
                c = hitches.cause(h)
                counted[c] = (counted.get(c, (0, 0))[0] + 1, counted.get(c, (0, 0))[1] + h["ms"])
        hitch_text = "   long frames: " + (", ".join(f"{k} {n} ({ms / 1000:.1f} s)" for k, (n, ms) in
                                                      sorted(counted.items(), key=lambda kv: -kv[1][1])) or "none")
    if profile:
        # Where the CPU time goes, per thread and per function (the bring-up build is debuggable).
        data = "/data/local/tmp/en-perf.data"
        dev.sh(f"simpleperf record --app {PKG} --duration 6 -o {data} 2>&1", 120)
        report = dev.sh(f"simpleperf report -i {data} --sort comm 2>&1 | head -n 40", 120)
        report += dev.sh(f"simpleperf report -i {data} --sort comm,symbol 2>&1 | grep -v ^Cmdline | head -n 70", 120)
        dev.sh(f"rm -f {data}")
        # CPU use per thread, which core each busy thread sits on, and the clock of each cluster.
        pid = dev.sh(f"pidof {PROC}").strip()
        report += "\n== top\n" + dev.sh(f"top -H -b -n 1 -d 3 -p {pid} -o TID,%CPU,S,CMD -s 2 | tail -n +6 | head -n 12", 60)
        report += "\n== core of each busy thread, five samples 0.3 s apart (cores 0-2 little, 3-6 big, 7 prime on the Thor)\n"
        report += dev.sh(f"for i in 1 2 3 4 5; do for t in $(top -H -b -n 1 -p {pid} -o TID -s 2 | tail -n +6 | head -n 5); do "
                         f"echo $(cat /proc/{pid}/task/$t/comm) $(awk \x27{{print $(NF-13)}}\x27 /proc/{pid}/task/$t/stat); done; echo --; sleep 0.3; done", 60)
        report += "\n== cluster clocks now / max (kHz)\n" + dev.sh(
            "for p in /sys/devices/system/cpu/cpufreq/policy*; do echo $p $(cat $p/related_cpus) : $(cat $p/scaling_cur_freq) / $(cat $p/cpuinfo_max_freq) $(cat $p/scaling_governor); done")
        (out / f"{label}-profile.txt").write_text(report, encoding="utf-8")
    if not KEEP_RUNNING:
        dev.sh(STOP)
    for line in text.splitlines():
        m = re.match(r"recorded (.+\.csv)", line.strip())
        if m:
            source = Path(m.group(1))
            if source.exists():
                source.replace(out / f"{label}.csv")
    (out / f"{label}.txt").write_text(text, encoding="utf-8")
    pick = lambda pattern: (re.search(pattern, text) or [None, "?"])[1]  # noqa: E731
    return label, (f"{pick(r'average ([\d.]+) fps'):>5} fps  28+: {pick(r'28 fps\+\): (\d+)%'):>3}%  "
                   f"hitches>100ms: {pick(r'hitches over 100 ms: (\d+)'):>3}  "
                   f"new combos: {pick(r'combinations compiled: (\d+)'):>4}  gpu {pick(r'gpu busy average (\d+)%')}%"
                   + hitch_text)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("chapters", nargs="+")
    ap.add_argument("--seconds", type=int, default=180)
    ap.add_argument("--save", default="sweep-base")
    ap.add_argument("--battery-floor", type=int, default=10)
    ap.add_argument("--battery-resume", type=int, default=40, help="after stopping at the floor, go on at this level")
    ap.add_argument("--x", action="append", help="extra start options; repeat to compare several variants per chapter "
                                               "(write --x=default for the default set, and --x=--name=value for options)")
    ap.add_argument("--keep", action="store_true", help="do not stop the game after a chapter")
    ap.add_argument("--shots-every", type=float, default=0, help="take a picture every S seconds during the run")
    ap.add_argument("--profile", action="store_true", help="also save a CPU profile per chapter (simpleperf)")
    args = ap.parse_args()
    global KEEP_RUNNING, SHOTS_EVERY
    KEEP_RUNNING = args.keep
    SHOTS_EVERY = args.shots_every
    chapters = parse_chapters(args.chapters)
    dev = Device()
    out = env.captures_dir() / ("gow3-sweep-" + time.strftime("%Y%m%d-%H%M%S"))
    out.mkdir(parents=True)
    rows = []
    for chapter in chapters:
        if dev.battery() <= args.battery_floor + 2:
            # Owner's rule: at 10 % leave the device alone, asleep, so it can charge. The sweep
            # waits for it (the Thor loses charge under load even on the PC's USB port) and goes
            # on when the battery is back above --battery-resume; it gives up after eight hours.
            dev.sh(STOP)
            dev.sh("input keyevent 223")
            level = dev.battery()
            print(f"battery {level}%: device asleep, waiting for {args.battery_resume}%", flush=True)
            waited = 0
            while level < args.battery_resume and waited < 8 * 3600:
                time.sleep(300)
                waited += 300
                try:
                    level = dev.battery()
                except Exception:  # the device may be unplugged for a faster charger
                    pass
            if level < args.battery_resume:
                rows.append((f"ch{chapter:02d}", "not run: battery did not recover"))
                break
            print(f"battery {level}%: going on", flush=True)
        try:
            for n, extra in enumerate(args.x or [""]):
                # Several options in one variant: --x=--a=1,--b=2
                extra = "" if extra == "default" else extra.replace(",--", " --")
                tag = f"-v{n}" if args.x else ""
                for attempt in range(3):
                    row = run_chapter(dev, chapter, args.seconds, args.save, out, args.profile, extra, tag)
                    if row[1] != NOT_IN_LEVEL:
                        break
                    print(f"{row[0]}: the chapter did not start (menu), attempt {attempt + 1} of 3", flush=True)
                rows.append(row)
                if args.x:
                    rows[-1] = (rows[-1][0], rows[-1][1] + "   " + (extra or "(defaults)"))
                    print(*rows[-1], flush=True)
        except (RuntimeError, subprocess.SubprocessError) as error:
            dev.sh(STOP)
            rows.append((f"ch{chapter:02d}", f"failed: {error}"))
        print(*rows[-1], flush=True)
    if HOST:
        dev.sh(STOP)
        time.sleep(3)
        swap_out(dev)
    summary = "\n".join(f"{label}  {text}" for label, text in rows)
    (out / "summary.txt").write_text(summary + "\n", encoding="utf-8")
    print("\n" + summary + "\nresults:", out)


if __name__ == "__main__":
    main()
