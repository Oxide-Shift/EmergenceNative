"""Build the Turnip Vulkan driver (Mesa, freedreno) for Android arm64 from source.

Everything comes from the project toolchain folder:
  toolchain/deps/mesa-<version>          Mesa source (archive.mesa3d.org, checksum in docs/STORAGE.md)
  toolchain/host-tools/mesa-pydeps       meson, mako, pyyaml, packaging (pip --target)
  toolchain/host-tools/winflexbison      win_flex.exe, win_bison.exe
  toolchain/host-tools/glslang           Khronos glslang release; glslang.exe copied to glslangValidator.exe
  the NDK from tools/toolchain.local.json

One build tree: build/turnip-android. Output: out/turnip/libvulkan_freedreno.so.

usage: build_turnip.py [--mesa 26.3.1] [--api 33] [--reconfigure] [--jobs N]
"""
import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path

import env

R = env.ROOT


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--mesa", default="26.3.1")
    a.add_argument("--api", type=int, default=33)
    a.add_argument("--reconfigure", action="store_true")
    a.add_argument("--jobs", type=int, default=16)
    args = a.parse_args()

    cfg = env.load()
    src = R / "toolchain" / "deps" / f"mesa-{args.mesa}"
    pydeps = R / "toolchain" / "host-tools" / "mesa-pydeps"
    flexbison = R / "toolchain" / "host-tools" / "winflexbison"
    ndk_bin = Path(cfg["ndk"]) / "toolchains" / "llvm" / "prebuilt" / "windows-x86_64" / "bin"
    for need in (src / "meson.build", pydeps / "mesonbuild", flexbison / "win_flex.exe",
                 ndk_bin / "clang.exe"):
        if not need.exists():
            raise SystemExit(f"Missing {need}")

    # Local fix-up of the Mesa source for a Windows build machine with a non-Windows target:
    # Mesa passes --wincompat to win_flex whenever the build machine is Windows, which makes the
    # generated lexers include <io.h>. That is only right when the target is Windows too.
    top = src / "meson.build"
    text = top.read_text(encoding="utf-8")
    wincompat = "    prog_flex = [prog_flex, '--wincompat']\n"
    fixed = ("    prog_flex = host_machine.system() == 'windows' ? [prog_flex, '--wincompat'] "
             ": [prog_flex]\n")
    if wincompat in text:
        top.write_text(text.replace(wincompat, fixed), encoding="utf-8", newline="\n")
        print("patched Mesa meson.build: --wincompat only for Windows targets")

    build = R / "build" / "turnip-android"
    build.mkdir(parents=True, exist_ok=True)
    f = lambda p: str(p).replace("\\", "/")
    target = f"--target=aarch64-linux-android{args.api}"
    cross = build / "cross-android-arm64.ini"
    cross.write_text(f"""[binaries]
c = ['{f(ndk_bin / "clang.exe")}', '{target}']
cpp = ['{f(ndk_bin / "clang++.exe")}', '{target}', '-static-libstdc++']
ar = '{f(ndk_bin / "llvm-ar.exe")}'
strip = '{f(ndk_bin / "llvm-strip.exe")}'
nm = '{f(ndk_bin / "llvm-nm.exe")}'
c_ld = 'lld'
cpp_ld = 'lld'
pkg-config = 'no-pkg-config-on-this-host'

[built-in options]
c_args = ['-O2', '-fno-emulated-tls']
cpp_args = ['-O2', '-fno-emulated-tls', '-Wno-c++11-narrowing']

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'armv8'
endian = 'little'
""", encoding="utf-8", newline="\n")

    e = env.tool_env()
    e["PYTHONPATH"] = str(pydeps)
    e["PATH"] = os.pathsep.join([str(flexbison), str(R / "toolchain" / "host-tools" / "glslang" / "bin"), str(Path(cfg["ninja"]).parent), str(ndk_bin),
                                 e.get("PATH", "")])
    e["PYTHONDONTWRITEBYTECODE"] = "1"
    meson = [sys.executable, "-m", "mesonbuild.mesonmain"]

    if args.reconfigure or not (build / "build.ninja").exists():
        setup = meson + [
            "setup", str(build), str(src), "--cross-file", str(cross),
            "--wrap-mode=nodownload", "--buildtype=release", "-Db_ndebug=true", "-Dstrip=true",
            "-Dplatforms=android", f"-Dplatform-sdk-version={args.api}", "-Dandroid-stub=true",
            "-Dandroid-libbacktrace=disabled", "-Dgallium-drivers=", "-Dvulkan-drivers=freedreno",
            "-Dfreedreno-kmds=kgsl", "-Degl=disabled", "-Dgles1=disabled", "-Dgles2=disabled",
            "-Dopengl=false", "-Dglx=disabled", "-Dgbm=disabled", "-Dllvm=disabled",
            "-Dzstd=disabled", "-Dxmlconfig=disabled", "-Dvalgrind=disabled",
            "-Dlibunwind=disabled", "-Dbuild-tests=false",
        ]
        if (build / "meson-private").exists():
            setup.insert(setup.index("setup") + 1, "--reconfigure")
        print("configure:", " ".join(setup[3:]), flush=True)
        r = subprocess.run(setup, env=e, cwd=str(build))
        if r.returncode:
            raise SystemExit(f"meson setup failed ({r.returncode}); log: {build / 'meson-logs' / 'meson-log.txt'}")

    r = subprocess.run(meson + ["compile", "-C", str(build), "-j", str(args.jobs)], env=e, cwd=str(build))
    if r.returncode:
        raise SystemExit(f"build failed ({r.returncode})")
    lib = build / "src" / "freedreno" / "vulkan" / "libvulkan_freedreno.so"
    out = R / "out" / "turnip"
    out.mkdir(parents=True, exist_ok=True)
    strip = ndk_bin / "llvm-strip.exe"
    subprocess.run([str(strip), "--strip-unneeded", "-o", str(out / lib.name), str(lib)], check=True)
    print(f"{out / lib.name}: {(out / lib.name).stat().st_size:,} bytes")

    # libadrenotools: the loader that opens the driver above in place of the system one.
    tools_src = R / "toolchain" / "deps" / "libadrenotools"
    tools_build = R / "build" / "adrenotools-android"
    cmake = str(cfg["cmake"])
    configure = [cmake, "-S", str(tools_src), "-B", str(tools_build), "-G", "Ninja",
                 f"-DCMAKE_MAKE_PROGRAM={cfg['ninja']}",
                 f"-DCMAKE_TOOLCHAIN_FILE={Path(cfg['ndk']) / 'build' / 'cmake' / 'android.toolchain.cmake'}",
                 "-DANDROID_ABI=arm64-v8a", "-DCMAKE_ANDROID_ARCH_ABI=arm64-v8a",
                 "-DANDROID_PLATFORM=android-30", "-DANDROID_STL=c++_static",
                 "-DBUILD_SHARED_LIBS=ON", "-DCMAKE_BUILD_TYPE=Release",
                 "-DCMAKE_POLICY_VERSION_MINIMUM=3.5"]
    for cmd in (configure, [cmake, "--build", str(tools_build), "-j", str(args.jobs)]):
        r = subprocess.run(cmd, env=e)
        if r.returncode:
            raise SystemExit(f"libadrenotools build failed ({r.returncode})")
    for name in ("libadrenotools.so", "libmain_hook.so", "libhook_impl.so",
                 "libfile_redirect_hook.so", "libgsl_alloc_hook.so"):
        found = sorted(tools_build.rglob(name))
        if not found:
            raise SystemExit(f"libadrenotools build did not produce {name}")
        subprocess.run([str(strip), "--strip-unneeded", "-o", str(out / name), str(found[0])], check=True)
        print(f"{out / name}: {(out / name).stat().st_size:,} bytes")


if __name__ == "__main__":
    main()
