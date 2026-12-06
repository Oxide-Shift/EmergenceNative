"""Owner-run: push and run the game-free runtime tests on the Thor via the EXISTING ADB server.

Never launches adb.exe, starts a server or retries a connection. Nothing is installed: three
files go to /data/local/tmp/en-rt/, the test runs as the shell user, and the folder is removed.
The log is saved to captures/ on the bulk drive when it is plugged in, otherwise to out/.
"""
import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adb_client as adb  # noqa: E402
import env  # noqa: E402

R = env.ROOT
REMOTE = "/data/local/tmp/en-rt"
FILES = ("rt_tests", "librexbase.so", "libc++_shared.so")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--serial")
    p.add_argument("--only", help="run one group: platform, memory, fault, fiber, atomics, threads")
    a = p.parse_args()
    src = R / "out/rt-tests"
    if not all((src / f).is_file() for f in FILES):
        raise RuntimeError("Build the tests first: tools\\py.cmd tools\\build_rt_tests.py")
    serial = adb.pick_device(a.serial)
    info = adb.stream(serial, "shell:getprop ro.product.model; getprop ro.build.version.release; "
                              "getprop ro.build.version.sdk; getconf PAGE_SIZE; uname -r").decode(errors="replace")
    adb.stream(serial, f"shell:rm -rf {REMOTE}; mkdir -p {REMOTE}")
    for f in FILES:
        adb.push(serial, src / f, f"{REMOTE}/{f}", mode=0o755)
    args = f" --only {a.only}" if a.only else ""
    print("Running on the device (about a minute)...")
    output = adb.stream(serial, f"shell:cd {REMOTE} && LD_LIBRARY_PATH={REMOTE} ./rt_tests{args} 2>&1; echo EXIT_CODE=$?",
                        timeout=600).decode(errors="replace")
    adb.stream(serial, f"shell:rm -rf {REMOTE}")
    text = "Emergence Native runtime test capture\n" + time.strftime("%Y-%m-%d %H:%M:%S") + \
           "\nmodel / Android / API / page size / kernel:\n" + info + "\n" + output
    dest = env.captures_dir() / ("runtime-tests-" + time.strftime("%Y%m%d-%H%M%S") + ".txt")
    dest.write_text(text, encoding="utf-8", newline="\n")
    print(output)
    print(f'Saved: "{dest}"')
    if "SUMMARY:" not in output:
        raise RuntimeError("The test did not finish (no SUMMARY line). The partial log was saved.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError) as e:
        raise SystemExit(str(e) + "\nThe existing ADB server was not started or stopped.")
