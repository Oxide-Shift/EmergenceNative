"""Compile the host's ShaderSeed with its test (tests/shaderseed) and run it. No Android SDK, devices or game data.

All generated files stay in build/shaderseed-check in this checkout.
"""
import argparse
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--jdk", type=Path, help="JDK folder; default uses PATH")
    a = p.parse_args()
    out = ROOT / "build/shaderseed-check"
    out.mkdir(parents=True, exist_ok=True)
    javac = str(a.jdk / "bin/javac.exe") if a.jdk else "javac"
    java = str(a.jdk / "bin/java.exe") if a.jdk else "java"
    sources = [ROOT / "host/android/src/org/emergencenative/host/ShaderSeed.java", *sorted((ROOT / "tests/shaderseed").rglob("*.java"))]
    subprocess.run([javac, "--release", "8", "-encoding", "UTF-8", "-Xlint:-options", "-d", str(out), *map(str, sources)], check=True)
    subprocess.run([java, "-cp", str(out), "org.emergencenative.host.ShaderSeedTest"], check=True)


if __name__ == "__main__":
    main()
