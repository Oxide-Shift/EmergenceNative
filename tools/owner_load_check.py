"""Owner-authorized: check on the Thor that the Gears 3 engine library loads.

Builds tests/runtime/load_check.cpp, pushes it with libgow3.so and the runtime libraries it
needs to /data/local/tmp/en-load/, runs it as the shell user, saves the output and removes the
folder. dlopen only: no guest memory, no game code, nothing installed.

Uses the EXISTING ADB server; never starts, stops or retries it. `--build-only` stages the
files in out/load-check/ without touching the device. Needs build/gow3-android
(tools/build_title.py). The staged libraries are game-derived and stay in ignored folders.
"""
import argparse
import shutil
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adb_client as adb  # noqa: E402
import env  # noqa: E402

R = env.ROOT
REMOTE = "/data/local/tmp/en-load"
RUNTIME = ["librexbase.so", "librexppc.so", "librexkernel.so", "librexapp.so", "librexxam.so", "librexxbdm.so"]


def stage():
    c = env.load()
    e = env.tool_env()
    llvm = c["ndk"] / "toolchains/llvm/prebuilt/windows-x86_64"
    tree = R / "build/gow3-android"
    engine = tree / "libgow3.so"
    if not engine.is_file():
        raise RuntimeError("libgow3.so is missing. Run tools\\py.cmd tools\\build_title.py configure, then build.")
    out = R / "out/load-check"
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    subprocess.run([str(llvm / "bin/clang++.exe"), f"--target=aarch64-linux-android{c['api']}", "-std=c++20", "-O2",
                    "-fPIE", "-pie", "-Wall", "-Wextra", "-Werror", "-static-libstdc++",
                    str(R / "tests/runtime/load_check.cpp"), "-Wl,-z,max-page-size=16384", "-o", str(out / "load_check")],
                   check=True, env=e)
    strip = str(llvm / "bin/llvm-strip.exe")
    for lib in RUNTIME:
        subprocess.run([strip, "--strip-debug", "-o", str(out / lib), str(tree / "out/android-arm64-v8a" / lib)],
                       check=True, env=e)
    subprocess.run([strip, "--strip-debug", "-o", str(out / "libgow3.so"), str(engine)], check=True, env=e)
    shutil.copy2(llvm / "sysroot/usr/lib/aarch64-linux-android/libc++_shared.so", out / "libc++_shared.so")
    files = sorted(out.iterdir())
    for f in files:
        print(f"  {f.name:22} {f.stat().st_size:>12,} bytes")
    return out, files


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--serial")
    p.add_argument("--build-only", action="store_true")
    a = p.parse_args()
    out, files = stage()
    if a.build_only:
        print(f"Staged in {out}. Device not contacted.")
        return
    serial = adb.pick_device(a.serial)
    adb.stream(serial, f"shell:rm -rf {REMOTE}; mkdir -p {REMOTE}")
    for f in files:
        adb.push(serial, f, f"{REMOTE}/{f.name}", mode=0o755)
    output = adb.stream(serial, f"shell:cd {REMOTE} && LD_LIBRARY_PATH={REMOTE} ./load_check {REMOTE}/libgow3.so main 2>&1; "
                                "echo EXIT_CODE=$?", timeout=300).decode(errors="replace")
    adb.stream(serial, f"shell:rm -rf {REMOTE}")
    shutil.rmtree(out)  # the staged copies are game-derived; they are rebuilt on the next run
    dest =env.captures_dir() / ("load-check-" + time.strftime("%Y%m%d-%H%M%S") + ".txt")
    dest.write_text("Emergence Native load check capture\n" + time.strftime("%Y-%m-%d %H:%M:%S") + "\n" + output,
                    encoding="utf-8", newline="\n")
    print(output)
    print(f'Saved: "{dest}"')
    if "SUMMARY:" not in output:
        raise RuntimeError("The check did not finish (no SUMMARY line). The partial log was saved.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, subprocess.CalledProcessError) as e:
        raise SystemExit(str(e) + "\nThe existing ADB server was not started or stopped.")
