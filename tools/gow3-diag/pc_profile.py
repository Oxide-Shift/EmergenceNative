"""Sampling profiler for the PC reference build: which game functions the busy threads are in.

The Windows build keeps its symbols, and every recompiled game function is one (sub_82XXXXXX),
so stopping each thread for a moment and reading its program counter says where the time goes,
without any tool installed. Use it while the game does the thing in question (a level loading,
a streaming pause while walking).

  pc_profile.py [--seconds N] [--threads K] [--top M] [--interval MS]

Takes the process started by pc.py (private/work/gow3-pc/pid.txt). First it measures for one
second which K threads use the most CPU, then samples those every MS milliseconds for N seconds
and prints, per thread, the share of samples per function. A sample outside the game's own
modules (a thread that is waiting inside Windows) is listed under the module's name.
"""
import argparse
import bisect
import ctypes
import ctypes.wintypes as wt
import subprocess
import sys
import time
from collections import Counter
from pathlib import Path

R = Path(__file__).resolve().parents[2]
WORK = R / "private/work/gow3-pc"
BUILD = R / "build/gow3-host"
NM = R / "toolchain/llvm-mingw/bin/llvm-nm.exe"

k32 = ctypes.WinDLL("kernel32", use_last_error=True)
psapi = ctypes.WinDLL("psapi", use_last_error=True)
k32.OpenProcess.restype = wt.HANDLE
k32.OpenThread.restype = wt.HANDLE
k32.CreateToolhelp32Snapshot.restype = wt.HANDLE


class THREADENTRY32(ctypes.Structure):
    _fields_ = [("dwSize", wt.DWORD), ("cntUsage", wt.DWORD), ("th32ThreadID", wt.DWORD),
                ("th32OwnerProcessID", wt.DWORD), ("tpBasePri", wt.LONG), ("tpDeltaPri", wt.LONG),
                ("dwFlags", wt.DWORD)]


class MODULEINFO(ctypes.Structure):
    _fields_ = [("lpBaseOfDll", ctypes.c_void_p), ("SizeOfImage", wt.DWORD), ("EntryPoint", ctypes.c_void_p)]


def threads_of(pid):
    snap = k32.CreateToolhelp32Snapshot(0x4, 0)
    entry = THREADENTRY32()
    entry.dwSize = ctypes.sizeof(entry)
    out = []
    ok = k32.Thread32First(snap, ctypes.byref(entry))
    while ok:
        if entry.th32OwnerProcessID == pid:
            out.append(entry.th32ThreadID)
        ok = k32.Thread32Next(snap, ctypes.byref(entry))
    k32.CloseHandle(snap)
    return out


def cpu_time(handle):
    times = [wt.FILETIME() for _ in range(4)]
    k32.GetThreadTimes(handle, *[ctypes.byref(t) for t in times])
    return sum((t.dwHighDateTime << 32 | t.dwLowDateTime) for t in times[2:]) / 1e7


def thread_name(handle):
    text = ctypes.c_wchar_p()
    try:
        if k32.GetThreadDescription(handle, ctypes.byref(text)) >= 0 and text.value:
            return text.value
    except (AttributeError, OSError):
        pass
    return ""


def modules_of(process):
    handles = (wt.HMODULE * 512)()
    needed = wt.DWORD()
    psapi.EnumProcessModulesEx(process, handles, ctypes.sizeof(handles), ctypes.byref(needed), 3)
    out = []
    for i in range(needed.value // ctypes.sizeof(wt.HMODULE)):
        info = MODULEINFO()
        psapi.GetModuleInformation(process, wt.HMODULE(handles[i]), ctypes.byref(info), ctypes.sizeof(info))
        name = ctypes.create_unicode_buffer(260)
        psapi.GetModuleBaseNameW(process, wt.HMODULE(handles[i]), name, 260)
        out.append((info.lpBaseOfDll or 0, info.SizeOfImage, name.value))
    return sorted(out)


def symbols_of(path):
    """(sorted offsets from the image base, names) of the functions in a module of this build."""
    text = subprocess.run([str(NM), "--defined-only", "-n", str(path)], capture_output=True, text=True).stdout
    rows = []
    for line in text.splitlines():
        parts = line.split()
        if len(parts) == 3 and parts[1] in "TtWw":
            rows.append((int(parts[0], 16), parts[2]))
    if not rows:
        return [], []
    base = rows[0][0] & ~0xFFFFFFF  # image base as linked (0x140000000 for the exe)
    return [a - base for a, _ in rows], [n for _, n in rows]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--seconds", type=float, default=10)
    ap.add_argument("--threads", type=int, default=5)
    ap.add_argument("--top", type=int, default=14)
    ap.add_argument("--interval", type=float, default=4)
    ap.add_argument("--all", action="store_true", help="sample the first --threads threads even when they are idle now")
    ap.add_argument("--hitches", action="store_true",
                    help="count only samples taken inside the long frames of the engine's hitch log "
                         "(start the game with --gpu.vulkan.hitch_log_ms=N)")
    args = ap.parse_args()
    pid = int((WORK / "pid.txt").read_text().strip())
    process = k32.OpenProcess(0x0410, False, pid)
    if not process:
        raise SystemExit("the PC game is not running (pc.py launch)")
    modules = modules_of(process)
    starts = [m[0] for m in modules]
    tables = {}
    handles = {}
    for tid in threads_of(pid):
        h = k32.OpenThread(0x0002 | 0x0008 | 0x0040 | 0x0800, False, tid)  # suspend, get context, query
        if h:
            handles[tid] = h
    before = {tid: cpu_time(h) for tid, h in handles.items()}
    time.sleep(1.0)
    used = sorted(((cpu_time(h) - before[tid], tid) for tid, h in handles.items()), reverse=True)
    chosen = [tid for cpu, tid in used[:args.threads] if cpu > 0.02 or args.all]
    print("busiest threads in one second:", ", ".join(f"{thread_name(handles[t]) or t} {c * 100:.0f}%"
                                                         for c, t in used[:args.threads]))
    # CONTEXT for x64: 1232 bytes, 16-byte aligned; ContextFlags at 0x30, Rip at 0xF8.
    raw = ctypes.create_string_buffer(1232 + 16)
    address = ctypes.addressof(raw)
    aligned = (address + 15) & ~15
    context = (ctypes.c_char * 1232).from_address(aligned)
    counts = {tid: Counter() for tid in chosen}
    timed = []
    end = time.time() + args.seconds
    samples = 0
    while time.time() < end:
        for tid in chosen:
            h = handles[tid]
            if k32.SuspendThread(h) == 0xFFFFFFFF:
                continue
            ctypes.memset(aligned, 0, 1232)
            ctypes.c_uint32.from_address(aligned + 0x30).value = 0x100001  # CONTEXT_AMD64 | CONTROL
            ok = k32.GetThreadContext(h, ctypes.c_void_p(aligned))
            rip = ctypes.c_uint64.from_address(aligned + 0xF8).value if ok else 0
            k32.ResumeThread(h)
            if rip:
                counts[tid][rip] += 1
                timed.append((time.time(), tid, rip))
        samples += 1
        time.sleep(args.interval / 1000)
    del context
    print(f"{samples} rounds of samples over {args.seconds:.0f} s\n")
    if args.hitches:
        # Keep the samples that fall inside a long frame. The log has local times of day.
        sys.path.insert(0, str(Path(__file__).resolve().parent))
        import hitches
        log = sorted((WORK / "logs").glob("gow3_*.log"), key=lambda p: p.stat().st_mtime)[-1]
        windows = [(h["t"] - h["ms"] / 1000, h["t"]) for h in hitches.parse(log.read_text(encoding="utf-8", errors="replace"))]

        def time_of_day(stamp):
            lt = time.localtime(stamp)
            return lt.tm_hour * 3600 + lt.tm_min * 60 + lt.tm_sec + stamp % 1

        counts = {tid: Counter() for tid in chosen}
        inside = 0
        for stamp, tid, rip in timed:
            tod = time_of_day(stamp)
            if any(a <= tod <= b for a, b in windows):
                counts[tid][rip] += 1
                inside += 1
        in_range = [w for w in windows if time_of_day(timed[0][0]) <= w[1] <= time_of_day(timed[-1][0]) + 1] if timed else []
        print(f"hitch log {log.name}: {len(in_range)} long frames during the sampling, "
              f"{sum(b - a for a, b in in_range):.1f} s in total; {inside} samples inside them\n")
    for tid in chosen:
        by_name = Counter()
        for rip, n in counts[tid].items():
            i = bisect.bisect_right(starts, rip) - 1
            if i < 0 or rip >= modules[i][0] + modules[i][1]:
                by_name["(outside any module)"] += n
                continue
            base, _size, name = modules[i]
            path = BUILD / name
            if not path.is_file():
                by_name[f"[{name}]"] += n  # Windows or driver code: usually a waiting thread
                continue
            if name not in tables:
                tables[name] = symbols_of(path)
            offsets, names = tables[name]
            j = bisect.bisect_right(offsets, rip - base) - 1
            by_name[names[j] if j >= 0 else f"[{name}]"] += n
        total = sum(by_name.values()) or 1
        waiting = sum(n for name, n in by_name.items() if name.startswith("["))
        if len(chosen) > 8 and (total - waiting) * 50 < total:
            continue  # a thread that only waited: not worth a block when many threads are sampled
        print(f"thread {thread_name(handles[tid]) or tid}: {total} samples")
        for name, n in by_name.most_common(args.top):
            print(f"  {100 * n / total:5.1f}%  {name[:110]}")
        print()


if __name__ == "__main__":
    main()
