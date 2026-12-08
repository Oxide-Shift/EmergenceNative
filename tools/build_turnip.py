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

    # EN_TU_FLUSH=<mask> (2026-12-07): adds those tu_cmd_flush_bits at every flush point, a
    # narrower TU_DEBUG=flushall for finding the one cache a title needs cleaned or invalidated
    # (flushall cures the Gears 3 stalk and Gears 1 Kim faults at about 2 fps). Unset: one load of
    # a static and a not-taken branch where the driver already decides its flushes. Logged once.
    # Release form (2026-12-07): the mask is read by en_tu_flush_mask() and also opens the in-pass
    # flush point by itself (Turnip skips that per-draw point unless flush bits are pending or
    # TU_DEBUG is set), so it no longer depends on TU_DEBUG. Tested pairing stays TU_DEBUG=sysmem.
    cmd_cc = src / "src" / "freedreno" / "vulkan" / "tu_cmd_buffer.cc"
    text = cmd_cc.read_text(encoding="utf-8")
    anchor = ("   if (TU_DEBUG(FLUSHALL))\n"
              "      flushes |= TU_CMD_FLAG_ALL_CLEAN | TU_CMD_FLAG_ALL_INVALIDATE;\n")
    old_block = ("\n   static const uint32_t en_flush = [] {\n"
                 "      const char *s = getenv(\"EN_TU_FLUSH\");\n"
                 "      uint32_t v = s ? (uint32_t) strtoul(s, NULL, 0) : 0u;\n"
                 "      if (v)\n"
                 "         mesa_logi(\"EN_TU_FLUSH=0x%x\", v);\n"
                 "      return v;\n"
                 "   }();\n"
                 "   if (unlikely(en_flush))\n"
                 "      flushes |= (enum tu_cmd_flush_bits) en_flush;\n\n")
    new_block = ("\n   if (unlikely(en_tu_flush_mask()))\n"
                 "      flushes |= (enum tu_cmd_flush_bits) en_tu_flush_mask();\n\n")
    helper = ("static uint32_t\n"
              "en_tu_flush_mask(void)\n"
              "{\n"
              "   static const uint32_t v = [] {\n"
              "      const char *s = getenv(\"EN_TU_FLUSH\");\n"
              "      uint32_t m = s ? (uint32_t) strtoul(s, NULL, 0) : 0u;\n"
              "      if (m)\n"
              "         mesa_logi(\"EN_TU_FLUSH=0x%x\", m);\n"
              "      return m;\n"
              "   }();\n"
              "   return v;\n"
              "}\n\n")
    fn_anchor = "template <chip CHIP>\nstatic void\ntu6_emit_flushes("
    rp_old = ("   if (!cmd_buffer->state.renderpass_cache.flush_bits &&\n"
              "       likely(!tu_env.debug))\n")
    rp_new = ("   if (!cmd_buffer->state.renderpass_cache.flush_bits &&\n"
              "       likely(!tu_env.debug) && likely(!en_tu_flush_mask()))\n")
    if "en_tu_flush_mask" not in text:
        if old_block in text:
            text = text.replace(old_block, new_block)
        elif anchor in text:
            text = text.replace(anchor, anchor + new_block)
        else:
            raise SystemExit(f"{cmd_cc}: flushall anchor not found; check the EN_TU_FLUSH patch")
        for need in (fn_anchor, rp_old):
            if need not in text:
                raise SystemExit(f"{cmd_cc}: anchor {need[:40]!r} not found; check the EN_TU_FLUSH patch")
        text = text.replace(fn_anchor, helper + fn_anchor, 1).replace(rp_old, rp_new)
        cmd_cc.write_text(text, encoding="utf-8", newline="\n")
        print("patched Turnip tu_cmd_buffer.cc: EN_TU_FLUSH (per draw on its own)")

    # A8xx opt-out (2026-12-07): an Odin 3 (Adreno 830) player sees only static with this Turnip
    # (upstream's young a8xx path), but the phone's own driver path ran the Thor out of memory
    # (director's stock test, 2026-12-07), so A8xx stays enumerated by default. EN_TU_NO_A8XX=1
    # makes Turnip take no A8xx GPU; EN_TU_REJECT=1 makes it take none at all (for testing the
    # runtime's fallback, SDK 0183). Read once per instance.
    dev_cc = src / "src" / "freedreno" / "vulkan" / "tu_device.cc"
    text = dev_cc.read_text(encoding="utf-8")
    dev_anchor = ("   const struct fd_dev_info info = fd_dev_info(&device->dev_id);\n"
                  "   assert(info.chip);\n")
    old_gate = ("\n   if (getenv(\"EN_TU_REJECT\") ||\n"
                "       (fd_dev_gen(&device->dev_id) >= 8 && !getenv(\"EN_TU_A8XX\"))) {\n"
                "      return vk_startup_errorf(instance, VK_ERROR_INCOMPATIBLE_DRIVER,\n"
                "                               \"device %s steps aside (EN_TU_A8XX=1 to use it)\",\n"
                "                               fd_name);\n"
                "   }\n")
    gate = ("\n   if (getenv(\"EN_TU_REJECT\") ||\n"
            "       (fd_dev_gen(&device->dev_id) >= 8 && getenv(\"EN_TU_NO_A8XX\"))) {\n"
            "      return vk_startup_errorf(instance, VK_ERROR_INCOMPATIBLE_DRIVER,\n"
            "                               \"device %s left to the system driver (EN_TU_NO_A8XX \"\n"
            "                               \"or EN_TU_REJECT)\", fd_name);\n"
            "   }\n")
    if "EN_TU_NO_A8XX" not in text:
        if old_gate in text:
            text = text.replace(old_gate, gate)
        elif dev_anchor in text:
            text = text.replace(dev_anchor, dev_anchor + gate)
        else:
            raise SystemExit(f"{dev_cc}: fd_dev_info anchor not found; check the A8xx patch")
        dev_cc.write_text(text, encoding="utf-8", newline="\n")
        print("patched Turnip tu_device.cc: EN_TU_NO_A8XX opt-out, EN_TU_REJECT")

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
