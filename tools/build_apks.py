"""Build only: Java/API 34 + NDK/API 30, direct SDK packaging, no Gradle or ADB.
Original implementation following the tool sequence documented by FightNight3OGX.

Needs only the fast root: works with the bulk drive unplugged. Outputs go to out/ as
<App>-<label>.apk; older labels are moved to the bulk root by `clean.py --archive-older-than`.
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
APPS = {"frontend": ("frontend", "EmergenceNative"), "probe": ("tools/thor-probe", "ThorProbe")}
# Private files a release launcher reads (Packs.java, Reports.java); readable by anyone with the APK.
RELEASE_PRIVATE_FILES = {"update-index.txt", "packs-host.pem", "report-inbox.txt", "report-inbox.pem"}


def main():
    a = argparse.ArgumentParser()
    a.add_argument("app", choices=[*APPS, "all"])
    a.add_argument("--label", default="step2")
    a.add_argument("--release", action="store_true",
                   help="frontend: accept only packs signed with the release key (private/keys/pack-release-public.pem) "
                        "instead of the development key in frontend/assets/packs.pub")
    args = a.parse_args()
    c = env.load()
    e = env.tool_env()
    jdk = c["jdk"] / "bin"
    bt = c["sdk"] / "build-tools" / c["build_tools"]
    jar = c["sdk"] / "platforms" / f"android-{c['platform']}" / "android.jar"
    logs = R / "build/logs"
    logs.mkdir(parents=True, exist_ok=True)
    log = (logs / "apk-build.txt").open("w", encoding="utf-8")

    def run(cmd, secret=False):
        cmd = list(map(str, cmd))
        log.write("COMMAND: " + ("keytool: create local development signer (arguments redacted)" if secret
                                 else subprocess.list2cmdline(cmd)) + "\n")
        log.flush()
        p = subprocess.run(cmd, cwd=R, env=e, stdout=log, stderr=subprocess.STDOUT, timeout=600,
                           creationflags=subprocess.CREATE_NO_WINDOW)
        if p.returncode:
            raise SystemExit(f"Command failed ({p.returncode}); see {log.name}")

    key = R / "private/development.p12"
    if not key.exists() and args.release:
        # Every published APK so far is signed with this key; a new one would stop players updating in place.
        raise SystemExit("--release needs the existing signing key private/development.p12 (restore it from backup)")
    if not key.exists():
        key.parent.mkdir(parents=True, exist_ok=True)
        run([jdk / "keytool.exe", "-genkeypair", "-keystore", key, "-storetype", "PKCS12", "-storepass", "android",
             "-keypass", "android", "-alias", "emergence-dev", "-keyalg", "RSA", "-keysize", "3072", "-validity", "3650",
             "-dname", "CN=Emergence Native Local Development"], True)
        print("Created a NEW signing key. Back it up: see docs/STORAGE.md.")
    for name in (list(APPS) if args.app == "all" else [args.app]):
        src = R / APPS[name][0]
        b = R / "build" / name
        for d in (b, b / "classes", b / "dex", R / "out"):
            d.mkdir(parents=True, exist_ok=True)
        if name == "probe":
            clang = c["ndk"] / "toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe"
            run([sys.executable, R / "tools/thor-probe/generate_fields.py"])
            run([clang, "--target=aarch64-linux-android30", "-std=c++17", "-O2", "-fPIC", "-shared", "-static-libstdc++",
                 "-DVK_ENABLE_BETA_EXTENSIONS", src / "native/probe.cpp", "-I", c["vulkan_headers"] / "include",
                 "-lvulkan", "-landroid", "-llog", "-Wl,-z,max-page-size=16384", "-Wl,--no-undefined",
                 "-o", b / "libthorprobe.so"])
        for stale in (b / "classes").rglob("*.class"):  # renamed or removed classes must not linger in the APK
            stale.unlink()
        sources = sorted((src / "src").rglob("*.java"))
        if name == "frontend":
            # The games run inside the launcher: the game-neutral host activity and SDL's Java side are compiled
            # in with it. Both are optional, so the launcher still builds from its own folder alone.
            sdl_java = R / "sdk/upstream/thirdparty/sdl3/android-project/app/src/main/java"
            if (R / "host/android/src").is_dir() and sdl_java.is_dir():
                # SDL's Java with our fixes (host/android/sdl_fixes.py), from a copy in the build folder.
                import shutil
                sdl_copy = b / "sdl-java"
                if sdl_copy.exists():
                    shutil.rmtree(sdl_copy)
                shutil.copytree(sdl_java, sdl_copy)
                sys.path.insert(0, str(R / "host/android"))
                import sdl_fixes
                sdl_fixes.apply(sdl_copy)
                sources += sorted((R / "host/android/src").rglob("*.java")) + sorted(sdl_copy.rglob("*.java"))
        # Third-party jars the app ships (frontend/libs: Apache Commons Compress and XZ for Java, for archives; see
        # docs/THIRD_PARTY.md). Compiled against and dexed in with the app's own classes.
        libs = sorted((src / "libs").glob("*.jar")) if (src / "libs").is_dir() else []
        run([jdk / "javac.exe", "--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-nowarn",
             "-classpath", os.pathsep.join(map(str, [jar, *libs])), "-d", b / "classes", *sources])
        with zipfile.ZipFile(b / "classes.jar", "w") as z:
            for f in (b / "classes").rglob("*.class"):
                z.write(f, f.relative_to(b / "classes").as_posix())
        run([jdk / "java.exe", env.java_tmp_flag(), "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8",
             "--min-api", "30", "--lib", jar, "--output", b / "dex", b / "classes.jar", *libs])
        link = [bt / "aapt2.exe", "link", "-I", jar, "--manifest", src / "AndroidManifest.xml", "-o", b / "unsigned.apk"]
        if (src / "res").is_dir():  # optional resources (the frontend's launcher icon)
            run([bt / "aapt2.exe", "compile", "--dir", src / "res", "-o", b / "res.zip"])
            link.append(b / "res.zip")
        if (src / "assets").is_dir():  # optional assets (the frontend's display font)
            assets = src / "assets"
            if args.release and name == "frontend":
                # A release accepts only packs signed with the release key: its public half replaces the
                # development key, in a copy of the assets so the source tree keeps the development one.
                import shutil
                release_pub = R / "private/keys/pack-release-public.pem"
                if not release_pub.is_file():
                    raise SystemExit("--release needs private/keys/pack-release-public.pem")
                assets = b / "assets-release"
                if assets.exists():
                    shutil.rmtree(assets)
                shutil.copytree(src / "assets", assets)
                shutil.copyfile(release_pub, assets / "packs.pub")
            link += ["-A", assets]
        run(link)
        with zipfile.ZipFile(b / "unsigned.apk", "a", compression=zipfile.ZIP_DEFLATED) as z:
            z.write(b / "dex/classes.dex", "classes.dex")
            # Things that belong in the project's own builds but not in the source: the report inbox's address
            # and certificate. Anyone else's build simply has none.
            extra = R / "private" / (name + "-assets")
            if extra.is_dir():
                for f in sorted(extra.iterdir()):
                    # A release takes only the private files the launcher reads (pack host, report inbox, the UI
                    # sounds); anything else that lands in the folder, such as service credentials, stays on the PC.
                    if args.release and not (name == "frontend" and (f.name in RELEASE_PRIVATE_FILES
                                                                     or (f.name.startswith("ui_") and f.suffix == ".ogg"))):
                        continue
                    # Notes about where a private file came from stay on the PC.
                    if f.is_file() and not f.name.endswith("_SOURCE.txt"):
                        # Sound files go in uncompressed: Android can only hand a player a file inside the APK
                        # (AssetManager.openFd) when it is stored, and a compressed one silently fails to load.
                        stored = f.suffix.lower() in (".ogg", ".m4a", ".mp3", ".wav", ".mp4")
                        z.write(f, "assets/" + f.name, compress_type=zipfile.ZIP_STORED if stored else None)
            if name == "probe":
                z.write(b / "libthorprobe.so", "lib/arm64-v8a/libthorprobe.so")
        run([bt / "zipalign.exe", "-f", "-P", "16", "4", b / "unsigned.apk", b / "aligned.apk"])
        out = R / "out" / f"{APPS[name][1]}-{args.label}.apk"
        # Public default development password; the private keystore is never committed.
        run([jdk / "java.exe", env.java_tmp_flag(), "-jar", bt / "lib/apksigner.jar", "sign", "--ks", key,
             "--ks-key-alias", "emergence-dev", "--ks-pass", "pass:android", "--out", out, b / "aligned.apk"])
        run([jdk / "java.exe", env.java_tmp_flag(), "-jar", bt / "lib/apksigner.jar", "verify", "--verbose", out])
        run([bt / "zipalign.exe", "-c", "-P", "16", "4", out])
        run([bt / "aapt2.exe", "dump", "badging", out])
        meta = {"file": out.name, "bytes": out.stat().st_size, "sha256": hashlib.sha256(out.read_bytes()).hexdigest(),
                "signed_and_verified": True, "hardware_tested": False}
        (R / f"docs/evidence/{name}-apk.json").write_text(json.dumps(meta, indent=2) + "\n")
        print(meta)
    log.close()


if __name__ == "__main__":
    main()
