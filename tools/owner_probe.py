"""Owner-run: install and run the capability probe via the EXISTING localhost ADB server.

Never launches adb.exe, starts a server or retries a connection. The report is saved to
captures/ on the bulk drive when it is plugged in, otherwise to out/ on the fast root.
"""
import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adb_client as adb  # noqa: E402
import env  # noqa: E402

R = env.ROOT


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--serial")
    p.add_argument("--wait", type=int, metavar="SECONDS",
                   help="export after this many seconds instead of waiting for Enter (one attempt)")
    a = p.parse_args()
    serial = adb.pick_device(a.serial)
    apks = sorted((R / "out").glob("ThorProbe-*.apk"), key=lambda f: f.stat().st_mtime)
    if not apks:
        raise RuntimeError("Build the probe APK first: tools\\Build-Apps.cmd")
    apk = apks[-1]
    print("Installing", apk.name)
    remote = "/data/local/tmp/emergence-native-capability-probe.apk"
    adb.push(serial, apk, remote)
    result = adb.stream(serial, "shell:pm install -r " + remote, timeout=120).decode(errors="replace")
    if "Success" not in result:
        raise RuntimeError("Install failed: " + result)
    adb.stream(serial, "shell:rm -f " + remote)
    result = adb.stream(serial, "shell:am start -n org.emergencenative.thorprobe/.MainActivity --ez run_probe true").decode(errors="replace")
    print(result)
    if "Error" in result or "Exception" in result:
        raise RuntimeError("Activity launch failed")
    if a.wait is not None:
        print(f"Waiting {a.wait} s for the report...")
        time.sleep(a.wait)
    else:
        input("When the Thor says Report ready, press Enter to export it. ")
    data = adb.stream(serial, "exec:run-as org.emergencenative.thorprobe cat files/thor-capabilities.txt")
    if not data.startswith(b"Emergence Native capability probe v1"):
        raise RuntimeError("No valid report yet. Use the app Export button; no automatic retries.")
    dest = env.captures_dir() / ("thor-capabilities-" + time.strftime("%Y%m%d-%H%M%S") + ".txt")
    dest.write_bytes(data)
    print(f'Saved: "{dest}"')


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError) as e:
        raise SystemExit(str(e) + "\nThe existing ADB server was not started or stopped.")
