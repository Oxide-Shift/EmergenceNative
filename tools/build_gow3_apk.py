"""Package the Gears 3 bring-up APK (org.emergencenative.gow3). Build only; no device, no D:.

Needs build/gow3-android built with tools/build_title.py (targets: see APK_TARGETS in that
script). The APK contains the engine library compiled from the owner's game code, so it is
PRIVATE: it stays in the ignored out/ folder and must never be published or committed. It does
not contain game data files; those are copied to the device separately (tools/owner_gow3.py).

Java: SDL's own Android glue from the pinned SDL submodule (so it matches libSDL3.so) plus
games/gow3/android/src. No Gradle: javac, D8, aapt2, zipalign, apksigner, as build_apks.py.
"""
import argparse
import hashlib
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
TREE = R / "build/gow3-android"
LIBS = ["librexbase.so", "librexppc.so", "librexkernel.so", "librexapp.so", "librexxam.so", "librexxbdm.so",
        "librexfilesystem.so", "librexhid.so", "librexapu.so", "librexui.so", "librexgpu.so",
        "librexgpu-xenos-vulkan.so", "librexui-sdl3.so", "librexapu-sdl3.so", "librexhid-sdl3.so", "libSDL3.so"]


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--label", default="bringup")
    a.add_argument("--validation", action="store_true",
                   help="include the Khronos Vulkan validation layer (toolchain/deps/vulkan-validation)")
    a.add_argument("--turnip", action="store_true",
                   help="include the Turnip driver and its loader from out/turnip (tools/build_turnip.py); "
                        "the app then uses Turnip by default (--en.driver=stock in en_args for the stock driver)")
    args = a.parse_args()
    c = env.load()
    e = env.tool_env()
    jdk = c["jdk"] / "bin"
    bt = c["sdk"] / "build-tools" / c["build_tools"]
    jar = c["sdk"] / "platforms" / f"android-{c['platform']}" / "android.jar"
    llvm = c["ndk"] / "toolchains/llvm/prebuilt/windows-x86_64"
    key = R / "private/development.p12"
    if not key.is_file():
        raise SystemExit("private/development.p12 is missing; run tools/build_apks.py once or restore the key backup.")
    engine = TREE / "libgow3.so"
    out_libs = TREE / "out/android-arm64-v8a"
    missing = [str(p) for p in [engine, *[out_libs / n for n in LIBS]] if not p.is_file()]
    if missing:
        raise SystemExit("Missing libraries (run tools/build_title.py build --apk):\n  " + "\n  ".join(missing))

    b = R / "build/gow3-apk"
    if b.exists():
        shutil.rmtree(b)
    for d in (b / "classes", b / "dex", b / "lib", R / "out", R / "build/logs"):
        d.mkdir(parents=True, exist_ok=True)
    log = (R / "build/logs/gow3-apk-build.txt").open("w", encoding="utf-8")

    def run(cmd):
        cmd = list(map(str, cmd))
        log.write("COMMAND: " + subprocess.list2cmdline(cmd)[:4000] + "\n")
        log.flush()
        p = subprocess.run(cmd, cwd=R, env=e, stdout=log, stderr=subprocess.STDOUT, timeout=1200,
                           creationflags=subprocess.CREATE_NO_WINDOW)
        if p.returncode:
            raise SystemExit(f"Command failed ({p.returncode}); see {log.name}")

    strip = llvm / "bin/llvm-strip.exe"
    for src in [engine, *[out_libs / n for n in LIBS]]:
        run([strip, "--strip-debug", "-o", b / "lib" / src.name, src])
    shutil.copy2(llvm / "sysroot/usr/lib/aarch64-linux-android/libc++_shared.so", b / "lib/libc++_shared.so")
    if args.validation:
        layer = R / "toolchain/deps/vulkan-validation/libVkLayer_khronos_validation.so"
        if not layer.is_file():
            raise SystemExit(f"Validation layer missing: {layer} (see docs/STORAGE.md, toolchain section).")
        shutil.copy2(layer, b / "lib" / layer.name)

    if args.turnip:
        turnip = sorted((R / "out/turnip").glob("*.so"))
        if not any(f.name == "libvulkan_freedreno.so" for f in turnip):
            raise SystemExit("out/turnip/libvulkan_freedreno.so is missing; run tools/build_turnip.py.")
        for f in turnip:
            shutil.copy2(f, b / "lib" / f.name)

    sdl_java = R / "sdk/upstream/thirdparty/sdl3/android-project/app/src/main/java"
    sources = sorted(sdl_java.rglob("*.java")) + sorted((R / "games/gow3/android/src").rglob("*.java"))
    (b / "sources.txt").write_text("\n".join('"' + str(s).replace("\\", "/") + '"' for s in sources), encoding="utf-8")
    run([jdk / "javac.exe", "--release", "8", "-encoding", "UTF-8", "-nowarn", "-Xlint:-options", "-classpath", jar,
         "-d", b / "classes", "@" + str(b / "sources.txt")])
    with zipfile.ZipFile(b / "classes.jar", "w") as z:
        for f in (b / "classes").rglob("*.class"):
            z.write(f, f.relative_to(b / "classes").as_posix())
    run([jdk / "java.exe", env.java_tmp_flag(), "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8",
         "--min-api", "30", "--lib", jar, "--output", b / "dex", b / "classes.jar"])
    run([bt / "aapt2.exe", "link", "-I", jar, "--manifest", R / "games/gow3/android/AndroidManifest.xml",
         "-o", b / "unsigned.apk"])
    with zipfile.ZipFile(b / "unsigned.apk", "a", compression=zipfile.ZIP_DEFLATED, compresslevel=1) as z:
        z.write(b / "dex/classes.dex", "classes.dex")
        for f in sorted((b / "lib").iterdir()):
            z.write(f, "lib/arm64-v8a/" + f.name)
    run([bt / "zipalign.exe", "-f", "-P", "16", "4", b / "unsigned.apk", b / "aligned.apk"])
    out = R / "out" / f"Gow3-{args.label}.apk"
    run([jdk / "java.exe", env.java_tmp_flag(), "-jar", bt / "lib/apksigner.jar", "sign", "--ks", key,
         "--ks-key-alias", "emergence-dev", "--ks-pass", "pass:android", "--out", out, b / "aligned.apk"])
    run([jdk / "java.exe", env.java_tmp_flag(), "-jar", bt / "lib/apksigner.jar", "verify", "--verbose", out])
    run([bt / "aapt2.exe", "dump", "badging", out])
    log.close()
    shutil.rmtree(b)  # intermediate copies of game-derived libraries are not kept
    with zipfile.ZipFile(out) as z:
        names = z.namelist()
    assert not [n for n in names if n.lower().endswith((".xex", ".xexp", ".iso", ".upk", ".xxx", ".pak"))]
    print(f"{out.name}: {out.stat().st_size:,} bytes, {sum(n.endswith('.so') for n in names)} native libraries, "
          f"sha256 {hashlib.sha256(out.read_bytes()).hexdigest()[:16]}...")
    print("PRIVATE build: contains code compiled from the owner's game. Not installed; see tools/owner_gow3.py.")


if __name__ == "__main__":
    main()
