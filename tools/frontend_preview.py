"""Private headless emulator for looking at the Emergence Native frontend. Never touches a real device.

An Android 13 x86_64 AVD with the AYN Thor's two display sizes (1920x1080 top, 1240x1080 lower, 320 dpi)
lives entirely in scratch/ui-preview/ (start --lcd 1240x1080x320 for the lower screen, 1080x2400x420 for a phone)
 (disposable; `stop --delete` or `clean.py --scratch` removes it).
It needs the Android Emulator and the "android-33 google_apis x86_64" system image already present in the SDK
and uses the ADB server that is already running; it never starts or stops one and only ever addresses its
own emulator serial.

  tools\\py.cmd tools\\frontend_preview.py start                 boot (about a minute), install the newest APK
  tools\\py.cmd tools\\frontend_preview.py install [apk]
  tools\\py.cmd tools\\frontend_preview.py open --soft 1 [--demo NAME] [--screen NAME] [--game ID]
  tools\\py.cmd tools\\frontend_preview.py shot NAME                PNG into scratch/ui-preview/shots/
  tools\\py.cmd tools\\frontend_preview.py key KEYCODE [KEYCODE...]
  tools\\py.cmd tools\\frontend_preview.py stop [--delete]
"""
import argparse
import socket
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
WORK = R / "scratch" / "ui-preview"
NAME = "EmergenceNative_Thor_API33"
IMAGE = "system-images/android-33/google_apis/x86_64"
PORT = 5584
SERIAL = f"emulator-{PORT}"
PKG = "org.emergencenative.frontend"


def tools():
    c = env.load()
    sdk = Path(c["sdk"])
    e = env.tool_env({"ANDROID_AVD_HOME": str(WORK / "avd"), "ANDROID_USER_HOME": str(WORK / "android"),
                      "ANDROID_EMULATOR_HOME": str(WORK / "android"), "ANDROID_SDK_ROOT": str(sdk)})
    return sdk, sdk / "platform-tools/adb.exe", e


def server_running():
    try:
        socket.create_connection(("127.0.0.1", 5037), timeout=2).close()
        return True
    except OSError:
        return False


def adb(*cmd, timeout=60, check=True, binary=False):
    _, exe, e = tools()
    if not server_running():
        raise SystemExit("No ADB server is running. This tool never starts one; open one yourself first.")
    p = subprocess.run([str(exe), "-s", SERIAL, *map(str, cmd)], env=e, capture_output=True, timeout=timeout,
                       creationflags=subprocess.CREATE_NO_WINDOW)
    if check and p.returncode:
        raise SystemExit(f"adb {' '.join(map(str, cmd))} failed: {p.stderr.decode(errors='replace').strip()}")
    return p.stdout if binary else p.stdout.decode(errors="replace")


def booted():
    try:
        return adb("shell", "getprop", "sys.boot_completed", check=False, timeout=10).strip() == "1"
    except subprocess.TimeoutExpired:
        return False


def newest_apk():
    apks = sorted((R / "out").glob("EmergenceNative-*.apk"), key=lambda f: f.stat().st_mtime)
    if not apks:
        raise SystemExit("No EmergenceNative-*.apk in out/. Build one with tools\\py.cmd tools\\build_apks.py frontend")
    return apks[-1]


def start(a):
    proc = None
    sdk, _exe, e = tools()
    emulator = sdk / "emulator/emulator.exe"
    if not emulator.is_file() or not (sdk / IMAGE / "system.img").is_file():
        raise SystemExit("The Android Emulator and the Android 13 Google APIs x86_64 image must be installed in the SDK.")
    if not server_running():
        raise SystemExit("No ADB server is running. This tool never starts one; open one yourself first.")
    if not booted():
        lw, lh, ld = (int(v) for v in a.lcd.split("x"))
        disk = WORK / "avd" / (NAME + ".avd")
        if disk.is_dir():  # always a clean device: a changed screen size on an old disk crashes the emulator
            import shutil
            shutil.rmtree(disk, ignore_errors=True)
        disk.mkdir(parents=True, exist_ok=True)
        (WORK / "android").mkdir(exist_ok=True)
        (WORK / "avd" / (NAME + ".ini")).write_text(f"avd.ini.encoding=UTF-8\npath={disk}\ntarget=android-33\n",
                                                   encoding="utf-8")
        cfg = {"AvdId": NAME, "abi.type": "x86_64", "hw.cpu.arch": "x86_64", "image.sysdir.1": IMAGE + "/",
               "tag.id": "google_apis", "hw.lcd.width": lw, "hw.lcd.height": lh, "hw.lcd.density": ld,
               "hw.initialOrientation": "landscape" if lw > lh else "portrait", "showDeviceFrame": "no", "hw.gpu.enabled": "yes",
               "hw.gpu.mode": "swangle_indirect", "hw.keyboard": "yes", "hw.cpu.ncore": 4, "hw.ramSize": 3072,
               "disk.dataPartition.size": "2G", "hw.audioInput": "no", "hw.audioOutput": "no"}
        (disk / "config.ini").write_text("".join(f"{k}={v}\n" for k, v in cfg.items()), encoding="utf-8")
        log = (WORK / "emulator.log").open("w", encoding="utf-8")
        proc = subprocess.Popen([str(emulator), "-avd", NAME, "-port", str(PORT), "-no-snapshot", "-no-window", "-no-audio",
                          "-no-boot-anim", "-gpu", "swangle_indirect"] + (["-multidisplay", "1,1240,1080,320,0"] if a.dual else []), env=e, stdout=log,
                         stderr=subprocess.STDOUT,
                         creationflags=subprocess.CREATE_NO_WINDOW | subprocess.DETACHED_PROCESS)
        deadline = time.monotonic() + 300
        while not booted():
            if time.monotonic() > deadline:
                raise SystemExit(f"Android did not boot. See {WORK / 'emulator.log'}")
            time.sleep(3)
        for k in ("window_animation_scale", "transition_animation_scale"):
            adb("shell", "settings", "put", "global", k, "1")
        adb("shell", "settings", "put", "system", "screen_off_timeout", "1800000")
    print("ready:", SERIAL)
    install(argparse.Namespace(apk=None))
    if a.hold and proc:  # keep the launching shell alive: some shells end their children with them
        proc.wait()


def install(a):
    apk = Path(a.apk) if a.apk else newest_apk()
    print(adb("install", "-r", apk, timeout=180).strip(), apk.name)


def open_(a):
    cmd = ["shell", "am", "start", "-S", "-W"]
    if a.display:
        cmd += ["--display", a.display]
    cmd += ["-n", f"{PKG}/{a.activity}"]
    for k in ("demo", "screen", "game", "soft"):
        if getattr(a, k):
            cmd += ["--es", k, getattr(a, k)]
    print(adb(*cmd).strip().splitlines()[-1])


def shot(a):
    """Host-side capture through the emulator console. screencap inside the guest crashed this emulator."""
    shots = WORK / "shots"
    grab = WORK / "grab"
    shots.mkdir(parents=True, exist_ok=True)
    grab.mkdir(parents=True, exist_ok=True)
    for old in grab.glob("*.png"):
        old.unlink()
    adb("emu", "screenrecord", "screenshot", *(["--display", a.display] if a.display else []), grab)
    time.sleep(2)
    found = sorted(grab.glob("*.png"))
    if not found:
        raise SystemExit("the emulator wrote no screenshot")
    f = shots / (a.name + ".png")
    found[0].replace(f)
    print(f)


def key(a):
    for k in a.codes:
        adb("shell", "input", "keyevent", k)
        time.sleep(a.gap)


def stop(a):
    if server_running() and booted():
        adb("emu", "kill", check=False)
        time.sleep(4)
    if a.delete and WORK.is_dir():
        import shutil
        for _ in range(10):
            shutil.rmtree(WORK, ignore_errors=True)
            if not WORK.exists():
                break
            time.sleep(2)
        print("deleted" if not WORK.exists() else f"could not delete all of {WORK}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    s = p.add_subparsers(dest="cmd", required=True)
    x = s.add_parser("start"); x.add_argument("--hold", action="store_true"); x.add_argument("--dual", action="store_true", help="add a 1240x1080 lower display"); x.add_argument("--lcd", default="1920x1080x320", help="WIDTHxHEIGHTxDPI"); x.set_defaults(f=start)
    x = s.add_parser("install"); x.add_argument("apk", nargs="?"); x.set_defaults(f=install)
    x = s.add_parser("open"); x.add_argument("--demo"); x.add_argument("--screen"); x.add_argument("--game"); x.add_argument("--soft", help="any value: draw in software (emulator GPU workaround)")
    x.add_argument("--display"); x.add_argument("--activity", default=".MainActivity"); x.set_defaults(f=open_)
    x = s.add_parser("shot"); x.add_argument("name"); x.add_argument("--display", help="1 for the lower display"); x.set_defaults(f=shot)
    x = s.add_parser("key"); x.add_argument("codes", nargs="+"); x.add_argument("--gap", type=float, default=0.35)
    x.set_defaults(f=key)
    x = s.add_parser("stop"); x.add_argument("--delete", action="store_true"); x.set_defaults(f=stop)
    a = p.parse_args()
    a.f(a)


if __name__ == "__main__":
    main()
