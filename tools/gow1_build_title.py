"""Compile the owner's generated Gears of War code for ARM64 and link it with the runtime.

  gow1_build_title.py configure [--fresh]
  gow1_build_title.py build [--jobs N] [--targets ...]

A copy of tools/gowj_build_title.py (Judgment), itself a copy of tools/build_title.py (Gears 3), with Gears of War's folders. It runs tools/prepare_sdk.py
on the shared SDK tree unless --no-prepare is given: agree a build window with the Gears 3
session first, and restore the tree (prepare_sdk.py --restore) when done.

Needs private/work/gow1/generated (tools/gow1_codegen.py, owner-run). Does not need the
bulk drive or a device, and never reads the game inputs. One build tree: build/gow1-android,
which also builds the runtime it links against. The engine library and all object files stay
in ignored folders; nothing here is committed.

Logs: build/logs/ (newest 12 kept). The printed summary groups errors by message, because one
problem in generated code usually repeats in hundreds of files.
"""
import argparse
import re
import shutil
import subprocess
import sys
import time
from collections import Counter
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
GENERATED = R / "private/work/gow1/generated"


def fwd(p):
    return str(p).replace("\\", "/")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("action", choices=["configure", "build"])
    p.add_argument("--label", default="current")
    p.add_argument("--target", choices=["android", "host"], default="android",
                   help="android: the Thor build. host: a Windows x64 build with llvm-mingw, used as a desktop\n"
                        "reference when a problem has to be told apart from the device or its GPU driver")
    p.add_argument("--jobs", default="16")
    p.add_argument("--targets", nargs="+", default=["gow1"])
    p.add_argument("--fresh", action="store_true", help="delete the build tree before configuring")
    p.add_argument("--no-prepare", action="store_true")
    a = p.parse_args()
    c = env.load()
    e = env.tool_env()
    env.check_budget()
    TREE = R / f"build/gow1-{a.target}"
    if not (GENERATED / "sources.cmake").is_file():
        raise SystemExit(f"No generated code in {GENERATED}. The owner runs tools/gow1_codegen.py first "
                         "(docs/OWNER_CODEGEN_GOW1.md).")
    # The shared tree's holder record (tools/prepare_sdk.py): a prepare by gow1 is refused while
    # another game holds the tree. Restore with: set EN_SDK_HOLDER=gow1, prepare_sdk.py --restore.
    e.setdefault("EN_SDK_HOLDER", "gow1")
    if not a.no_prepare:
        subprocess.run([sys.executable, str(R / "tools/prepare_sdk.py")], check=True, env=e)
    if a.action == "configure":
        if a.fresh and TREE.exists():
            shutil.rmtree(TREE)
        cmd = [str(c["cmake"]), "-S", fwd(R / "games/gow1/engine"), "-B", fwd(TREE), "-G", "Ninja",
               f"-DCMAKE_MAKE_PROGRAM={fwd(c['ninja'])}", "-DCMAKE_BUILD_TYPE=Release",
               f"-DREXSDK_DIR={fwd(R / 'sdk/upstream')}", f"-DGOW1_GENERATED_DIR={fwd(GENERATED)}",
               "-DREXGLUE_BUILD_TESTS=OFF", "-DREXGLUE_ENABLE_TRACY=OFF",
               f"-DREXGLUE_OUTPUT_ROOT={fwd(TREE / 'out')}", f"-DCMAKE_INSTALL_PREFIX={fwd(TREE / 'install')}",
               f"-DREXGLUE_VMA_INCLUDE_DIR={fwd(c['vma'] / 'include')}",
               f"-DVulkan_INCLUDE_DIR={fwd(c['vulkan_headers'] / 'include')}",
               "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON", f"-DPYTHON_EXECUTABLE={fwd(sys.executable)}"]
        if a.target == "android":
            cmd += [f"-DCMAKE_TOOLCHAIN_FILE={fwd(c['ndk'])}/build/cmake/android.toolchain.cmake",
                    "-DANDROID_ABI=arm64-v8a", f"-DANDROID_PLATFORM=android-{c['api']}", "-DANDROID_STL=c++_shared"]
        else:
            cc = c["host_cc"] / "bin"
            deps = R / "build/sdk-host-deps"
            deps.mkdir(parents=True, exist_ok=True)
            (deps / "vulkan-1.def").write_text("LIBRARY vulkan-1.dll\nEXPORTS\nvkCreateInstance\n"
                                               "vkGetInstanceProcAddr\nvkEnumerateInstanceVersion\n")
            subprocess.run([str(cc / "llvm-dlltool.exe"), "-m", "i386:x86-64", "-d", str(deps / "vulkan-1.def"),
                            "-l", str(deps / "libvulkan-1.a")], check=True, env=e)
            cmd += [f"-DVulkan_LIBRARY={fwd(deps / 'libvulkan-1.a')}",
                    f"-DCMAKE_C_COMPILER={fwd(cc / 'x86_64-w64-mingw32-clang.exe')}",
                    f"-DCMAKE_CXX_COMPILER={fwd(cc / 'x86_64-w64-mingw32-clang++.exe')}",
                    f"-DCMAKE_RC_COMPILER={fwd(cc / 'x86_64-w64-mingw32-windres.exe')}",
                    "-DCMAKE_C_FLAGS=-march=x86-64-v2", "-DCMAKE_CXX_FLAGS=-march=x86-64-v2"]
    else:
        if not (TREE / "build.ninja").is_file():
            raise SystemExit(f"Not configured. Run: build_title.py configure --target {a.target}")
        cmd = [str(c["ninja"]), "-C", fwd(TREE), "-k", "0", "-j", a.jobs, *a.targets]

    if a.target == "host":
        e["PATH"] = str(c["host_cc"] / "bin") + ";" + e["PATH"]
    logs = R / "build/logs"
    logs.mkdir(parents=True, exist_ok=True)
    log = logs / f"{a.action}-gow1-{a.target}-{a.label}.txt"
    start = time.time()
    with log.open("w", encoding="utf-8") as f:
        f.write("COMMAND: " + subprocess.list2cmdline(cmd) + "\n")
        f.flush()
        proc = subprocess.Popen(cmd, cwd=R, env=e, stdout=f, stderr=subprocess.STDOUT,
                                creationflags=subprocess.CREATE_NO_WINDOW)
        try:
            rc = proc.wait(timeout=4 * 3600)
        except subprocess.TimeoutExpired:
            subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"], stdout=f, stderr=f)
            rc = 124
        f.write(f"\nEXIT: {rc}; ELAPSED_SECONDS: {time.time() - start:.2f}\n")
    env.trim_logs(logs, keep=12)

    text = log.read_text(encoding="utf-8", errors="replace")
    errors = re.findall(r"^(\S.*?):(\d+):\d+: (?:fatal )?error: (.*)$", text, re.M)
    by_message = Counter(re.sub(r"0x[0-9A-Fa-f]+|\d+", "#", m) for _, _, m in errors)
    files = {Path(f).name for f, _, _ in errors}
    link = sorted(set(re.findall(r"^ld\.lld(?:\.exe)?: error: (.*)$", text, re.M)))
    failed = len(re.findall(r"^FAILED: ", text, re.M))
    print(f"Log: {log}\nExit: {rc}   Elapsed: {time.time() - start:.0f} s   Failed steps: {failed}")
    print(f"Compiler errors: {len(errors)} in {len(files)} file(s), {len(by_message)} distinct message(s)")
    for message, count in by_message.most_common(25):
        print(f"  {count:6}x {message[:170]}")
    print(f"Linker errors: {len(link)}")
    for message in link[:40]:
        print(f"  link: {message[:200]}")
    print("\n".join(text.splitlines()[-6:]))
    env.check_budget()
    raise SystemExit(rc)


if __name__ == "__main__":
    main()
