#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Does everything the launcher shows fit every screen size players have? (owner, 2026-12-28)

Installs a launcher on the Android emulator (never on a player's device), and for each screen size lets the launcher
open its own boxes, pages and walkthrough and report what is cut off (FitCheck.java). The result is written to
out/fit/<sha256 of the APK>.json; Publish-Packs.ps1 publishes no new launcher, launcher words or notice without a
passed one.

  py tools/release/fit_check.py --set out/packs-release-0.7.5-44     the exact launcher, words and notice of a set
  py tools/release/fit_check.py --apk out/EmergenceNative-x.apk --what boxes --sizes odin3,phone-low    while working

Start the emulator first (headless and cold, see the notes); it must be the only one: emulator-5554.
"""
import argparse, hashlib, json, os, re, subprocess, sys, time
from pathlib import Path

R = Path(__file__).resolve().parents[2]
ADB = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk/platform-tools/adb.exe"
P = "org.emergencenative.frontend"
FILES = f"/sdcard/Android/data/{P}/files"
# Width x height as held, density. The short side in dp is what decides: 360 is the lowest in use.
SIZES = {
    "odin3": (1920, 1080, 360), "handheld-small": (1920, 1080, 440), "handheld-720": (1280, 720, 320),
    "phone": (2400, 1080, 420), "phone-low": (3120, 1440, 640), "square": (1240, 1080, 320),
    "four-three": (1440, 1080, 400), "small-square": (720, 720, 280), "fold": (2208, 1840, 420),
    "tablet": (2800, 1752, 340), "tablet-four-three": (2048, 1536, 320),
}
LONG = ("Every word of an update message must be readable on every screen, however low it is. This sample is as long as "
        "the release tool allows, so whatever is really sent takes less room than this does. It goes on for a while "
        "longer, until it has the three hundred and twenty letters that are the most a message may ever have here.")


def sh(text, wait=180):
    r = subprocess.run([str(ADB), "-s", "emulator-5554", "shell", "sh"], input=text.encode() + b"\n",
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=wait)
    return r.stdout.decode("utf-8", "replace").replace("\r", "")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--set", default="")
    ap.add_argument("--apk", default="")
    ap.add_argument("--what", default="boxes,pages,tour")
    ap.add_argument("--sizes", default=",".join(SIZES))
    ap.add_argument("--langs", default="en,ru")
    a = ap.parse_args()
    index = json.loads((Path(a.set) / "index.json").read_text(encoding="utf-8")) if a.set else {}
    launcher = index.get("launcher", {})
    apk = Path(a.set) / launcher["url"] if a.set else Path(a.apk)
    words = launcher.get("news", "")
    notice = index.get("notice")
    sha = hashlib.sha256(apk.read_bytes()).hexdigest()
    if "1" not in sh("getprop sys.boot_completed; getprop ro.kernel.qemu"):
        raise SystemExit("no emulator")
    sh("cmd connectivity airplane-mode enable; svc wifi disable; svc data disable; settings put system accelerometer_rotation 0; "
       "settings put secure immersive_mode_confirmations confirmed; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    sh(f"pm uninstall {P}")
    print(subprocess.run([str(ADB), "-s", "emulator-5554", "install", "-r", str(apk)], capture_output=True, text=True).stdout.strip())
    sample = notice or {"id": "fit", "url": "https://oxideshift.com/", "eyebrow": "A sample", "button": "Have a look at it",
                        "title": "A sample title as long as they are allowed to be, sixty-four let", "text": LONG[:260]}
    tmp = R / "tmp"
    tmp.mkdir(exist_ok=True)
    (tmp / "notice-test.json").write_text(json.dumps(sample, ensure_ascii=False), encoding="utf-8")
    sh(f"appops set {P} MANAGE_EXTERNAL_STORAGE allow; am start -n {P}/.MainActivity --es intro off --es index http://127.0.0.1:1/x; sleep 5; am force-stop {P}")
    subprocess.run([str(ADB), "-s", "emulator-5554", "push", str(tmp / "notice-test.json"), f"{FILES}/notice-test.json"], capture_output=True)
    bad, seen, langs = [], 0, a.langs.split(",")
    # The control: on a screen far too low the check has to find something, or its silence means nothing.
    sh("wm size 1080x1920; wm density 760; sleep 1")
    out = sh(f"rm -f {FILES}/logs/launcher.log; am start -n {P}/.MainActivity --es intro off --es lang en --es screen storage --es fit boxes "
             f"> /dev/null 2>&1; sleep 34; grep -ac 'fit  CUT' {FILES}/logs/launcher.log; am force-stop {P}")
    found = int(out.split()[0]) if out.split() and out.split()[0].isdigit() else 0
    print("control on a screen far too low: found", found)
    if not found:
        raise SystemExit("the check is blind: it found nothing wrong where everything must be")
    for name in a.sizes.split(","):
        w, h, dpi = SIZES[name]
        sh(f"wm size {h}x{w}; wm density {dpi}; sleep 1")
        for what in a.what.split(","):
            for lang in langs if what == "boxes" else langs[:1]:
                for text in dict.fromkeys([LONG, words] if words and lang == "en" and what == "boxes" else [LONG]):
                    screen = "--es screen tour" if what == "tour" else "--es screen storage"
                    out = sh(f"rm -f {FILES}/logs/launcher.log; am start -n {P}/.MainActivity --es intro off --es lang {lang} {screen} "
                             f"--es fit {what} --es notes '{text.replace(chr(39), chr(8217))}' > /dev/null 2>&1; "
                             f"n=0; while [ $n -lt 90 ] && ! grep -aq 'fit  finished' {FILES}/logs/launcher.log; do sleep 1; n=$((n+1)); done; "
                             f"grep -aE '  fit  |too tall' {FILES}/logs/launcher.log; am force-stop {P}")
                    lines = [re.sub(r"^\S+ \S+  ", "", l) for l in out.splitlines() if "  fit  " in l or "too tall" in l]
                    ok = sum("fit  ok" in l for l in lines)
                    wrong = [l for l in lines if "CUT" in l or "NOT SHOWN" in l]
                    if not any("finished" in l for l in lines):
                        wrong.append("the check did not finish")
                    seen += ok
                    print(f"{name:18} {what:6} {lang}  ok {ok}  wrong {len(wrong)}", flush=True)
                    for l in wrong:
                        print("     ", l[:230], flush=True)
                    bad += [f"{name} {what} {lang}: {l}" for l in wrong]
    sh(f"wm size reset; wm density reset; pm uninstall {P}; cmd connectivity airplane-mode disable")
    whole = a.what == "boxes,pages,tour" and a.sizes == ",".join(SIZES) and a.langs == "en,ru"
    print(f"{seen} looked at and right, {len(bad)} wrong{'' if whole else ' (a partial run: no release report written)'}")
    if whole:
        (R / "out/fit").mkdir(parents=True, exist_ok=True)
        (R / f"out/fit/{sha}.json").write_text(json.dumps({"apk": sha, "news": words, "notice": (notice or {}).get("id", ""),
            "passed": not bad, "right": seen, "wrong": bad, "at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}, indent=1), encoding="utf-8")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()