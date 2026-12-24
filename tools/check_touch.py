"""Compile touch logic/tests and optionally all launcher/host Java. No packaging, signing or devices.

--android-jar and --sdl-java use an existing SDK and engine checkout, read only.
All generated files stay in build/touch-check in this checkout.
"""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
import re
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--jdk", type=Path, help="JDK folder; default uses PATH")
    p.add_argument("--android-jar", type=Path)
    p.add_argument("--sdl-java", type=Path)
    p.add_argument("--d8", type=Path, help="optional existing build-tools/lib/d8.jar")
    a = p.parse_args()
    out = ROOT / "build/touch-check"
    out.mkdir(parents=True, exist_ok=True)
    javac = str(a.jdk / "bin/javac.exe") if a.jdk else "javac"
    java = str(a.jdk / "bin/java.exe") if a.jdk else "java"
    host = ROOT / "host/android/src/org/emergencenative/host"
    logic = [host / (name + ".java") for name in ("TouchLayout", "TouchInput", "TouchPolicy")]
    tests = sorted((ROOT / "tests/touch").glob("*.java"))
    classes = out / "logic"
    classes.mkdir(exist_ok=True)
    subprocess.run([javac, "--release", "8", "-encoding", "UTF-8", "-d", str(classes), *map(str, logic + tests)], check=True)
    subprocess.run([java, "-cp", str(classes), "org.emergencenative.host.TouchInputTest"], check=True)
    subprocess.run([java, "-cp", str(classes), "org.emergencenative.host.TouchLayoutTest"], check=True)
    # Interpreter isolates application allocations from JIT/OSR bookkeeping in the measured thread.
    subprocess.run([java, "-Xint", "-cp", str(classes), "org.emergencenative.host.TouchAllocationTest"], check=True)
    # The drawing code against stand-ins for the few android.graphics classes it calls (tests/touch/art): its
    # frames must create nothing either. The stand-ins draw nothing; the real renderer needs a device.
    art = out / "art"
    art.mkdir(exist_ok=True)
    art_sources = [host / "TouchArt.java", *sorted((ROOT / "tests/touch/art").rglob("*.java"))]
    subprocess.run([javac, "--release", "8", "-encoding", "UTF-8", "-d", str(art), *map(str, art_sources)], check=True)
    subprocess.run([java, "-Xint", "-cp", str(art), "org.emergencenative.host.TouchArtAllocationTest"], check=True)
    # T.t literals used by the touch UI plus its entry points must exist in every shipped language.
    source = (ROOT / "frontend/src/org/emergencenative/frontend/TouchSettings.java").read_text(encoding="utf-8")
    keys = set(re.findall(r'T\.t\("([^"\n]*)"\)', source))
    keys.update(("Connect a controller, or turn on touch controls in Settings > In game.",
                 "Play with the screen: layout, opacity and sensitivity"))
    for path in sorted((ROOT / "frontend/assets/lang").glob("*.tsv")):
        entries = dict(line.split("\t", 1) for line in path.read_text(encoding="utf-8").splitlines() if "\t" in line and not line.startswith("#"))
        missing = [key for key in keys if not entries.get(key)]
        if missing:
            raise SystemExit(f"{path.name} lacks touch strings: {missing}")
    print(f"Touch strings: {len(keys)} keys covered in all seven language tables.")
    if a.android_jar and a.sdl_java:
        sdl = out / "sdl-java"
        # Copy each source afresh before applying exact-match patches. Never edit the SDK reference.
        shutil.copytree(a.sdl_java, sdl, dirs_exist_ok=True)
        sys.path.insert(0, str(ROOT / "host/android"))
        import sdl_fixes
        sdl_fixes.apply(sdl)
        sources = sorted((ROOT / "frontend/src").rglob("*.java")) + sorted((ROOT / "host/android/src").rglob("*.java")) + sorted(sdl.rglob("*.java"))
        app = out / "app"
        app.mkdir(exist_ok=True)
        jar = out / "android.jar"
        shutil.copyfile(a.android_jar, jar)
        cp = os.pathsep.join(map(str, [jar, *sorted((ROOT / "frontend/libs").glob("*.jar"))]))
        # javac argfile avoids Windows' command-length limit. Forward slashes avoid argfile escapes.
        args = ["--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-classpath", cp.replace("\\", "/"), "-d", app.as_posix(), *[f.as_posix() for f in sources]]
        argfile = out / "javac.args"
        argfile.write_text("\n".join('"' + s + '"' for s in args), encoding="utf-8")
        subprocess.run([javac, "@" + str(argfile)], check=True)
        print(f"Compiled {len(sources)} launcher, host and patched SDL Java sources (API 34 / Java 8).")
        bridge = out / "bridge"
        bridge.mkdir(exist_ok=True)
        sources = [ROOT / "host/android/src/org/libsdl/app/TouchPad.java", *sorted((ROOT / "tests/touch/sdl").glob("*.java"))]
        subprocess.run([javac, "--release", "8", "-encoding", "UTF-8", "-classpath", str(jar), "-d", str(bridge), *map(str, sources)], check=True)
        subprocess.run([java, "-cp", str(bridge), "org.libsdl.app.TouchPadTest"], check=True)
        if a.d8:
            classes_jar = out / "classes.jar"
            with zipfile.ZipFile(classes_jar, "w") as archive:
                for f in sorted(app.rglob("*.class")):
                    archive.write(f, f.relative_to(app).as_posix())
            dex = out / "dex"
            dex.mkdir(exist_ok=True)
            subprocess.run([java, "-cp", str(a.d8), "com.android.tools.r8.D8", "--min-api", "30", "--lib", str(jar),
                            "--output", str(dex), str(classes_jar), *map(str, sorted((ROOT / "frontend/libs").glob("*.jar")))], check=True)
            print("D8 completed for min API 30; no APK was packaged or signed.")


if __name__ == "__main__":
    main()
