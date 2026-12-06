"""Judgment on the Thor: where the CPU time of the running game goes (simpleperf).

  profile.py <label> [--seconds N]

Attach to the game that is already running in the launcher (start it and get to the spot
first, for example with bench.py's steps or by hand). Records N seconds (default 8) with the
device's own simpleperf and writes captures/gowj-profile-<label>-<time>.txt with:
  - the share of CPU samples per thread;
  - for the busiest threads, the share per library (libgowj.so = recompiled game code,
    librexgpu/librexkernel/... = the engine, libvulkan_freedreno.so = the Turnip driver);
  - the top functions per thread;
  - top -H for per-thread CPU, which core each busy thread sits on, and the cluster clocks.

The question it answers for the frame-rate work: is the "GPU Commands" thread near a full core
inside the driver (the frame is CPU-bound in the driver, so cost per draw and pass is the
lever), or mostly asleep inside submit or present (it is waiting for the GPU)?

Existing ADB server only; EN_ADB_SERIAL selects the Thor when another device is connected.
The recording is written to /data/local/tmp/en-gowj-perf.data on the device and deleted.
Method and commands follow tools/gow3-diag/sweep.py --profile.
"""
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import adb_client as adb  # noqa: E402
import env  # noqa: E402

PKG = "org.emergencenative.frontend"
PROC = PKG + ":game"
DATA = "/data/local/tmp/en-gowj-perf.data"


def main():
    args = sys.argv[1:]
    seconds = 8
    if "--seconds" in args:
        i = args.index("--seconds")
        seconds = int(args[i + 1])
        del args[i:i + 2]
    if len(args) != 1:
        raise SystemExit(__doc__)
    serial = adb.pick_device()

    def sh(command, timeout=120):
        return adb.stream(serial, "shell:" + command, timeout=timeout).decode(errors="replace")

    pid = sh(f"pidof {PROC}").strip()
    if not pid:
        raise SystemExit("The game is not running.")
    report = f"== simpleperf record --app {PKG} -p {pid} --duration {seconds}\n"
    report += sh(f"simpleperf record --app {PKG} -p {pid} --duration {seconds} -o {DATA} 2>&1", 180)
    report += "\n== share per thread\n" + sh(f"simpleperf report -i {DATA} --sort comm 2>&1 | grep -v ^Cmdline | head -n 30")
    report += "\n== share per thread and library\n" + sh(
        f"simpleperf report -i {DATA} --sort comm,dso 2>&1 | grep -v ^Cmdline | head -n 45")
    report += "\n== top functions\n" + sh(
        f"simpleperf report -i {DATA} --sort comm,dso,symbol 2>&1 | grep -v ^Cmdline | cut -c1-190 | head -n 90")
    sh(f"rm -f {DATA}")
    report += "\n== top -H\n" + sh(f"top -H -b -n 1 -d 3 -p {pid} -o TID,%CPU,S,CMD -s 2 | tail -n +6 | head -n 14")
    report += "\n== core of each busy thread, five samples 0.3 s apart (cores 0-2 little, 3-6 big, 7 prime on the Thor)\n"
    report += sh(f"for i in 1 2 3 4 5; do for t in $(top -H -b -n 1 -p {pid} -o TID -s 2 | tail -n +6 | head -n 5); do "
                 f"echo $(cat /proc/{pid}/task/$t/comm) $(awk \x27{{print $(NF-13)}}\x27 /proc/{pid}/task/$t/stat); done; echo --; sleep 0.3; done")
    report += "\n== cluster clocks now / max (kHz)\n" + sh(
        "for p in /sys/devices/system/cpu/cpufreq/policy*; do echo $p $(cat $p/related_cpus) : $(cat $p/scaling_cur_freq) / "
        "$(cat $p/cpuinfo_max_freq) $(cat $p/scaling_governor); done")
    report += "\n== gpu\n" + sh("cat /sys/class/kgsl/kgsl-3d0/gpubusy /sys/class/kgsl/kgsl-3d0/gpuclk 2>&1")
    out = env.captures_dir() / f"gowj-profile-{args[0]}-{time.strftime('%Y%m%d-%H%M%S')}.txt"
    out.write_text(report, encoding="utf-8")
    print(report[:6000])
    print("written:", out)


if __name__ == "__main__":
    main()
