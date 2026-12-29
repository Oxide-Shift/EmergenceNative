"""Compile and run the pad tests (tests/quickkeys) on the PC: quick keys, the button map, and the performance
overlay's reading of the engine's log. No device."""
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
out = R / "build/quickkeys-check"
out.mkdir(parents=True, exist_ok=True)
c = env.load()
jdk = c["jdk"] / "bin"
ANDROID = c["sdk"] / "platforms" / f"android-{c['platform']}" / "android.jar"
host = R / "host/android/src/org/emergencenative/host"
logic = [host / (name + ".java") for name in ("QuickBinds", "QuickChord", "PadMap", "PadRemap", "PerfLine", "StartCrash", "SpanishText")]
logic.append(R / "host/android/src/org/libsdl/app/PadName.java")
tests = sorted((R / "tests/quickkeys").glob("*.java"))
subprocess.run([str(jdk / "javac.exe"), "--release", "8", "-Xlint:-options", "-encoding", "UTF-8", "-cp", str(ANDROID), "-d", str(out),
                *map(str, logic + tests)], check=True)
for test in ("org.emergencenative.host.QuickKeysTest", "org.emergencenative.host.PadMapTest", "org.emergencenative.host.PerfLineTest",
             "org.emergencenative.host.StartCrashTest", "org.emergencenative.host.SpanishTextTest", "org.libsdl.app.PadNameTest"):
    subprocess.run([str(jdk / "java.exe"), "-cp", str(out), test], check=True)
