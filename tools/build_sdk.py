"""Game-free SDK configure/build. Never reads game inputs and never needs the bulk drive.

  build_sdk.py configure [--target android|host]
  build_sdk.py build     [--target android|host] [--jobs N] [--targets a b c]

android  ARM64/API 30 runtime and providers, in build/sdk-android
host     Windows x64 `rexglue` code generator from the same pin and patch set, in build/sdk-host

One build tree per target: `configure --fresh` deletes the old tree first instead of piling
up variants. Logs go to build/logs/ (newest 12 kept). `--through N` applies only the first N
patches of sdk/patches/series (used to reproduce an earlier state of the series).
"""
import argparse
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
ANDROID_TARGETS = ["rexapp", "rexgpu-xenos-vulkan", "rexui-sdl3", "rexapu-sdl3", "rexhid-sdl3", "rexxam", "rexxbdm"]
HOST_TARGETS = ["rexglue"]


def fwd(p):
    return str(p).replace("\\", "/")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("action", choices=["configure", "build"])
    p.add_argument("--target", choices=["android", "host"], default="android")
    p.add_argument("--label", default="current")
    p.add_argument("--jobs", default="6")
    p.add_argument("--targets", nargs="+")
    p.add_argument("--fresh", action="store_true", help="delete this target's build tree before configuring")
    p.add_argument("--through", type=int, help="apply only the first N patches of the series")
    p.add_argument("--no-prepare", action="store_true",
                   help="build sdk/upstream as it is (while editing a patch); skips the series check")
    a = p.parse_args()

    c = env.load()
    e = env.tool_env()
    env.check_budget()
    if not a.no_prepare:
        prep = [sys.executable, str(R / "tools/prepare_sdk.py")]
        if a.through is not None:
            prep += ["--through", str(a.through)]
        subprocess.run(prep, check=True, env=e)

    tree = R / "build" / f"sdk-{a.target}"
    if a.action == "configure":
        if a.fresh and tree.exists():
            shutil.rmtree(tree)
        cmd = [str(c["cmake"]), "-S", fwd(R / "sdk/upstream"), "-B", fwd(tree), "-G", "Ninja",
               f"-DCMAKE_MAKE_PROGRAM={fwd(c['ninja'])}", "-DCMAKE_BUILD_TYPE=Release",
               "-DREXGLUE_BUILD_TESTS=OFF", "-DREXGLUE_ENABLE_TRACY=OFF",
               f"-DREXGLUE_OUTPUT_ROOT={fwd(tree / 'out')}", f"-DCMAKE_INSTALL_PREFIX={fwd(tree / 'install')}",
               f"-DREXGLUE_VMA_INCLUDE_DIR={fwd(c['vma'] / 'include')}",
               f"-DVulkan_INCLUDE_DIR={fwd(c['vulkan_headers'] / 'include')}",
               "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON", f"-DPYTHON_EXECUTABLE={fwd(sys.executable)}",
               f"-DPython3_EXECUTABLE={fwd(sys.executable)}"]
        if a.target == "android":
            cmd += [f"-DCMAKE_TOOLCHAIN_FILE={fwd(c['ndk'])}/build/cmake/android.toolchain.cmake",
                    "-DANDROID_ABI=arm64-v8a", f"-DANDROID_PLATFORM=android-{c['api']}",
                    # Several shared libraries exchange C++ objects, so they must share one
                    # libc++ (the NDK does not support c++_static across multiple .so files).
                    "-DANDROID_STL=c++_shared"]
        else:
            cc = c["host_cc"] / "bin"
            # CMake's FindVulkan insists on a loader library even though the SDK links none (it
            # loads vulkan-1.dll at run time; only Vulkan::Headers is used). llvm-mingw ships no
            # Vulkan import library, so a minimal one is generated to satisfy the package check.
            deps = R / "build/sdk-host-deps"
            deps.mkdir(parents=True, exist_ok=True)
            (deps / "vulkan-1.def").write_text("LIBRARY vulkan-1.dll\nEXPORTS\nvkCreateInstance\n"
                                               "vkGetInstanceProcAddr\nvkEnumerateInstanceVersion\n")
            subprocess.run([str(cc / "llvm-dlltool.exe"), "-m", "i386:x86-64", "-d", str(deps / "vulkan-1.def"),
                            "-l", str(deps / "libvulkan-1.a")], check=True, env=e)
            cmd += [f"-DVulkan_LIBRARY={fwd(deps / 'libvulkan-1.a')}",f"-DCMAKE_C_COMPILER={fwd(cc / 'x86_64-w64-mingw32-clang.exe')}",
                    f"-DCMAKE_CXX_COMPILER={fwd(cc / 'x86_64-w64-mingw32-clang++.exe')}",
                    f"-DCMAKE_RC_COMPILER={fwd(cc / 'x86_64-w64-mingw32-windres.exe')}",
                    "-DCMAKE_C_FLAGS=-march=x86-64-v2", "-DCMAKE_CXX_FLAGS=-march=x86-64-v2"]
    else:
        if not (tree / "build.ninja").is_file():
            raise SystemExit(f"{tree} is not configured. Run: build_sdk.py configure --target {a.target}")
        targets = a.targets or (ANDROID_TARGETS if a.target == "android" else HOST_TARGETS)
        cmd = [str(c["ninja"]), "-C", fwd(tree), "-k", "0", "-j", a.jobs, *targets]
    if a.target == "host":
        e["PATH"] = str(c["host_cc"] / "bin") + ";" + e["PATH"]

    logs = R / "build/logs"
    logs.mkdir(parents=True, exist_ok=True)
    log = logs / f"{a.action}-{a.target}-{a.label}.txt"
    start = time.time()
    with log.open("w", encoding="utf-8") as f:
        f.write("COMMAND: " + subprocess.list2cmdline(cmd) + "\n")
        f.flush()
        proc = subprocess.Popen(cmd, cwd=R, env=e, stdout=f, stderr=subprocess.STDOUT,
                                creationflags=subprocess.CREATE_NO_WINDOW)
        try:
            rc = proc.wait(timeout=7200)
        except subprocess.TimeoutExpired:
            subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"], stdout=f, stderr=f)
            rc = 124
        f.write(f"\nEXIT: {rc}; ELAPSED_SECONDS: {time.time() - start:.2f}\n")
    env.trim_logs(logs, keep=12)

    text = log.read_text(encoding="utf-8", errors="replace")
    errors = sorted(set(re.findall(r"^(?:.*?[\\/])?(?:sdk[\\/]upstream[\\/])?(\S+?:\d+):\d+: (?:fatal )?error: (.*)$", text, re.M)))
    link = sorted(set(re.findall(r"^ld\.lld(?:\.exe)?: error: (.*)$", text, re.M)))
    print("Log:", log, "Exit:", rc, f"Elapsed: {time.time() - start:.0f}s")
    print(f"Compiler diagnostics: {len(errors)}   Linker errors: {len(link)}")
    for where, msg in errors[:60]:
        print(f"  {where}: {msg}")
    for msg in link[:60]:
        print(f"  link: {msg}")
    print("\n".join(text.splitlines()[-8:]))
    raise SystemExit(rc)


if __name__ == "__main__":
    main()
