"""Host-only validation of the step 2 state. Does not contact ADB, read game inputs or need the bulk drive.

Checks the tools parse, no drive path is hard-coded in tracked scripts, the SDK pin and patch
series state, the two APKs, the linked ARM64 libraries (ELF64 AArch64, 16 KiB LOAD alignment),
the runtime test binary and the host code generator. Writes docs/evidence/step2-validation.json.
"""
import ast
import hashlib
import json
import re
import subprocess
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
PIN = "ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d"
GAME_SUFFIXES = (".xex", ".xbe", ".xexp", ".iso", ".upk", ".xxx", ".pak")


def elf_info(path):
    raw = path.read_bytes()
    assert raw[:6] == b"\x7fELF\x02\x01", f"{path.name}: not little-endian ELF64"
    assert int.from_bytes(raw[18:20], "little") == 183, f"{path.name}: not AArch64"
    phoff = int.from_bytes(raw[32:40], "little")
    phsize = int.from_bytes(raw[54:56], "little")
    phnum = int.from_bytes(raw[56:58], "little")
    aligns = []
    for i in range(phnum):
        ph = raw[phoff + i * phsize: phoff + (i + 1) * phsize]
        if int.from_bytes(ph[:4], "little") == 1:
            aligns.append(int.from_bytes(ph[48:56], "little"))
    assert aligns and min(aligns) >= 16384, f"{path.name}: LOAD alignment below 16 KiB"
    return {"bytes": len(raw), "load_alignment": min(aligns)}


def main():
    c = env.load()
    e = env.tool_env()
    git = env.git()
    result = {"device_execution": False, "adb_server_operations": False, "game_codegen_executed_by": "owner-authorized run, 2026-11-27"}

    for f in list((R / "tools").rglob("*.py")):
        ast.parse(f.read_text(encoding="utf-8"), filename=str(f))
    result["python_syntax"] = "all tools parsed"

    tracked = subprocess.check_output([git, "ls-files", "tools", "frontend", "platform", "renderer", "games", "tests"],
                                      cwd=R, text=True, env=e).split()
    pattern = re.compile(r"[A-Za-z]:[\\/]+(dev|Users|Projects)|[\\/]AppData[\\/]|codex-runtimes|fnr3-ogx", re.I)
    hard = [f for f in tracked if (R / f).is_file() and (R / f).suffix in (".py", ".cmd", ".json", ".toml", ".in", ".cpp", ".java", ".xml")
            and f != "tools/validate.py" and pattern.search((R / f).read_text(encoding="utf-8", errors="replace"))]
    assert not hard, f"hard-coded machine paths in: {hard}"
    result["hard_coded_paths_in_tracked_sources"] = []

    up = R / "sdk/upstream"
    assert subprocess.check_output([git, "rev-parse", "HEAD"], cwd=up, text=True, env=e).strip() == PIN
    series = [x for x in (R / "sdk/patches/series").read_text().split() if x]
    result["sdk_pin"] = PIN
    result["patch_series"] = series
    assert all((R / "sdk/patches" / s).is_file() for s in series)

    apks = {}
    for name in ("frontend", "probe"):
        meta = json.loads((R / f"docs/evidence/{name}-apk.json").read_text())
        apk = R / "out" / meta["file"]
        assert hashlib.sha256(apk.read_bytes()).hexdigest() == meta["sha256"], f"{apk.name}: hash differs from record"
        with zipfile.ZipFile(apk) as z:
            assert not [m for m in z.namelist() if m.lower().endswith(GAME_SUFFIXES)]
        apks[name] = meta
    result["apks"] = apks
    result["probe_elf"] = elf_info(R / "build/probe/libthorprobe.so")

    libs = {}
    out = R / "build/sdk-android/out/android-arm64-v8a"
    expected = ["librexbase.so", "librexppc.so", "librexkernel.so", "librexapp.so", "librexgpu.so",
                "librexgpu-xenos-vulkan.so", "librexui-sdl3.so", "librexapu-sdl3.so", "librexhid-sdl3.so",
                "librexxam.so", "librexxbdm.so", "libSDL3.so"]
    for lib in expected:
        libs[lib] = elf_info(out / lib)
    result["android_runtime_linked"] = True
    result["android_libraries"] = libs
    readelf = c["ndk"] / "toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-readelf.exe"
    needed = subprocess.check_output([str(readelf), "-d", str(out / "librexbase.so")], text=True, env=e)
    assert "libc++_shared.so" in needed, "librexbase.so should use the shared C++ runtime"

    rt = R / "out/rt-tests"
    result["runtime_tests"] = {f: elf_info(rt / f) for f in ("rt_tests", "librexbase.so", "libc++_shared.so")}
    result["runtime_tests"]["run_on_device"] = False

    tool = R / "build/sdk-host/out/win-amd64/rexglue.exe"
    version = subprocess.run([str(tool), "--version"], capture_output=True, text=True, env=e, timeout=60)
    assert version.returncode == 0, "rexglue.exe --version failed"
    shims = subprocess.run([str(tool), "list", "shim", "--json"], capture_output=True, text=True, env=e, timeout=60)
    assert shims.returncode == 0
    result["host_generator"] = {"file": "build/sdk-host/out/win-amd64/rexglue.exe", "bytes": tool.stat().st_size,
                                "version": version.stdout.strip().splitlines()[-1],
                                "shim_names_listed": shims.stdout.count('"name"')}
    work = R / "private/work"
    # Owner-authorized output may exist locally; it must never be tracked by git.
    result["generated_game_code_present_locally"] = work.exists() and any(work.rglob("*.cpp"))
    tracked_private = subprocess.check_output([git, "ls-files", "private", "games/*/generated"], cwd=R, text=True, env=e).split()
    assert not tracked_private, f"private or generated files are tracked: {tracked_private}"
    (R / "docs/evidence/step2-validation.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8", newline="\n")
    print("Validated:", len(series), "patches,", len(libs), "ARM64 libraries, 2 APKs, runtime tests, host generator",
          result["host_generator"]["version"])


if __name__ == "__main__":
    main()
