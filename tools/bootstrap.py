"""Provision the pinned source dependencies and host tools under toolchain/. Never accesses game inputs.

Run with the project Python:  tools\\py.cmd tools\\bootstrap.py
Reads every location from tools/toolchain.local.json (copy toolchain.example.json first).
The NDK, Python, git and the host compiler are copied in by the owner/agent; this script only
checks them. It downloads (pip, git) only what is missing: CMake, Ninja, Vulkan-Headers, VMA
and the SDK submodules. Does not need the bulk drive.
"""
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
PINS = [
    ("sdk/upstream", "https://github.com/rexglue/rexglue-sdk.git", "ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d"),
    ("vulkan_headers", "https://github.com/KhronosGroup/Vulkan-Headers.git", "409c16be502e39fe70dd6fe2d9ad4842ef2c9a53"),
    ("vma", "https://github.com/GPUOpen-LibrariesAndSDKs/VulkanMemoryAllocator.git", "c788c52156f3ef7bc7ab769cb03c110a53ac8fcb"),
]
SUBMODULES = ["libmspack", "glslang", "FFmpeg", "tomlplusplus", "simde", "xxHash", "imgui", "cli11", "sdl3",
              "inja", "excrypt", "spdlog", "tlsf"]


def main():
    c = env.load()
    e = env.tool_env()
    git = env.git()

    def run(cmd, cwd=R):
        subprocess.run(list(map(str, cmd)), cwd=cwd, env=e, check=True, timeout=1800)

    for d in ("build", "cache", "tmp", "out", "private/work", "scratch", "toolchain/deps"):
        (R / d).mkdir(parents=True, exist_ok=True)
    if "30.0.16248370" not in (c["ndk"] / "source.properties").read_text():
        raise SystemExit("Expected NDK r30 30.0.16248370 at the configured ndk path; review before changing the pin.")
    for key in ("sdk", "jdk", "python", "git"):
        if not Path(c[key]).exists():
            raise SystemExit(f"Configured {key} path does not exist: {c[key]}")
    if not (Path(c["cmake"]).is_file() and Path(c["ninja"]).is_file()):
        run([sys.executable, "-m", "pip", "install", "--no-warn-script-location", "--target",
             R / "toolchain/host-tools", "--upgrade", "cmake==3.31.10", "ninja==1.13.0"])
    for where, url, pin in PINS:
        dest = (R / where) if "/" in where else Path(c[where])
        if not (dest / ".git").exists():
            dest.mkdir(parents=True, exist_ok=True)
            run([git, "-c", "core.autocrlf=false", "init", dest])
            run([git, "remote", "add", "origin", url], dest)
            run([git, "config", "core.autocrlf", "false"], dest)
            run([git, "fetch", "--depth", "1", "origin", pin], dest)
            run([git, "checkout", "--detach", pin], dest)
        run([git, "config", "core.autocrlf", "false"], dest)
        if subprocess.check_output([git, "rev-parse", "HEAD"], cwd=dest, text=True, env=e).strip() != pin:
            raise SystemExit(f"{dest}: unexpected commit; stopped without resetting it")
    run([git, "-c", "core.autocrlf=false", "submodule", "update", "--init", "--depth", "1", "--jobs", "6",
         *["thirdparty/" + x for x in SUBMODULES]], R / "sdk/upstream")
    run([git, "submodule", "foreach", "git config core.autocrlf false"], R / "sdk/upstream")
    run([sys.executable, R / "tools/prepare_sdk.py"])
    print("Toolchain and pinned sources are ready.")


if __name__ == "__main__":
    main()
