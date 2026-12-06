"""Build the game-free ARM64 runtime test binary against the built Android SDK libraries.

Needs build/sdk-android (tools/build_sdk.py configure + build). Does not need the bulk drive,
game data or a device. Output: out/rt-tests/ with rt_tests, librexbase.so and libc++_shared.so,
ready for tools/thor-rt-tests/Run-Runtime-Tests.cmd.
"""
import hashlib
import json
import shutil
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT


def main():
    c = env.load()
    e = env.tool_env()
    llvm = c["ndk"] / "toolchains/llvm/prebuilt/windows-x86_64"
    sdk_out = R / "build/sdk-android/out/android-arm64-v8a"
    base = sdk_out / "librexbase.so"
    if not base.is_file():
        raise SystemExit("librexbase.so is missing. Run: tools\\py.cmd tools\\build_sdk.py configure, then build.")
    work = R / "build/rt-tests"
    out = R / "out/rt-tests"
    for d in (work, out):
        d.mkdir(parents=True, exist_ok=True)
    up = R / "sdk/upstream"
    exe = work / "rt_tests"
    cmd = [llvm / "bin/clang++.exe", f"--target=aarch64-linux-android{c['api']}", "-std=c++23", "-fno-char8_t",
           "-O2", "-g0", "-fPIE", "-pie", "-fno-strict-aliasing", "-Wall", "-Wextra", "-Werror",
           "-DREX_PHYSICAL_OFFSET_IN_CODE=0", '-DIMGUI_USER_CONFIG="rex/ui/imgui_config.h"',
           "-I", up / "include", "-I", R / "build/sdk-android/include", "-I", up / "thirdparty/imgui",
           "-I", up / "thirdparty/simde", "-I", up / "thirdparty/simde/simde",
           R / "tests/runtime/rt_tests.cpp", "-L", sdk_out, "-lrexbase", "-Wl,-rpath,$ORIGIN",
           "-Wl,-z,max-page-size=16384", "-Wl,--no-undefined", "-o", exe]
    r = subprocess.run(list(map(str, cmd)), cwd=R, env=e, capture_output=True, text=True)
    (R / "build/logs").mkdir(parents=True, exist_ok=True)
    (R / "build/logs/rt-tests-build.txt").write_text(subprocess.list2cmdline(list(map(str, cmd))) + "\n" + r.stdout + r.stderr,
                                                    encoding="utf-8")
    if r.returncode:
        print(r.stdout + r.stderr)
        raise SystemExit("rt_tests failed to build; see build/logs/rt-tests-build.txt")
    shutil.copy2(exe, out / "rt_tests")
    # Debug info is not needed on the device; stripping takes librexbase from ~30 MB to a few MB.
    subprocess.run([str(llvm / "bin/llvm-strip.exe"), "--strip-debug", "-o", str(out / "librexbase.so"), str(base)],
                   check=True, env=e)
    shutil.copy2(llvm / "sysroot/usr/lib/aarch64-linux-android/libc++_shared.so", out / "libc++_shared.so")
    header = (out / "rt_tests").read_bytes()[:20]
    assert header[:6] == b"\x7fELF\x02\x01" and int.from_bytes(header[18:20], "little") == 183, "not ELF64 AArch64"
    meta = {f.name: {"bytes": f.stat().st_size, "sha256": hashlib.sha256(f.read_bytes()).hexdigest()}
            for f in sorted(out.iterdir()) if f.is_file()}
    meta["hardware_tested"] = False
    (R / "docs/evidence/rt-tests-build.json").write_text(json.dumps(meta, indent=2) + "\n", newline="\n")
    for name, info in meta.items():
        if isinstance(info, dict):
            print(f"{name:20} {info['bytes']:>12,} bytes")
    print(f"Ready in {out}. Not run: device tests are owner-run (tools\\thor-rt-tests\\Run-Runtime-Tests.cmd).")


if __name__ == "__main__":
    main()
