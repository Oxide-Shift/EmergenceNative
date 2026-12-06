"""Generate Gears of War: Judgment C++ from the owner's own game files.

Run only with the owner's go-ahead, every time. Reads the owner's inputs from the bulk drive,
writes everything it produces under private/work/gowj/ on the fast drive. Modelled on
tools/owner_codegen.py (Gears 3). See docs/OWNER_CODEGEN_GOWJ.md.

  tools\\py.cmd tools\\gowj_codegen.py --check                              look only, change nothing
  tools\\py.cmd tools\\gowj_codegen.py --owner-authorized-private-codegen   run the code generator

Inputs (on the bulk drive):
  <bulk>/game-inputs/gowj/disc/default.xex           from the owner's disc (required)
  <bulk>/game-inputs/gowj/tu-package/default.xexp    from the owner's title update (optional)
The files are copied to a staging folder first, so the generator (whose runtime treats the
game folder as its user folder) can never write into the owner's inputs. A default.xexp left
in the staging folder from an earlier run is removed when the bulk drive no longer has one,
so the loader never applies an update the record does not mention.
"""
import argparse
import hashlib
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
WORK = R / "private/work/gowj"
TEMPLATE = R / "games/gowj/codegen/gowj_manifest.toml.in"
TOOL = R / "build/sdk-host/out/win-amd64/rexglue.exe"


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def fwd(p):
    return str(p).replace("\\", "/")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--check", action="store_true", help="report what is present; change nothing")
    p.add_argument("--owner-authorized-private-codegen", action="store_true")
    p.add_argument("--force", action="store_true", help="pass --force to rexglue (write output despite validation errors)")
    a = p.parse_args()
    if not (a.check or a.owner_authorized_private_codegen):
        raise SystemExit("Needs the owner's go-ahead. Read docs/OWNER_CODEGEN_GOWJ.md, then run with --check or "
                         "--owner-authorized-private-codegen.")

    bulk = env.bulk_root(required=True)
    inputs = bulk / "game-inputs/gowj"
    xex = inputs / "disc/default.xex"
    xexp = inputs / "tu-package/default.xexp"
    problems = []
    if not TOOL.is_file():
        problems.append(f"Host generator missing: {TOOL}\n  Build it: tools\\py.cmd tools\\build_sdk.py configure --target host, "
                        "then build --target host")
    if not xex.is_file():
        problems.append(f'Missing the disc\'s default.xex: "{xex}"')
    if not TEMPLATE.is_file():
        problems.append(f"Missing manifest template: {TEMPLATE}")
    print(f'Bulk root:   "{bulk}"')
    print(f"Generator:   {TOOL}  [{'present' if TOOL.is_file() else 'MISSING'}]")
    print(f'Input:       "{xex}"  [{xex.stat().st_size:,} bytes]' if xex.is_file() else f'Input:       "{xex}"  [MISSING]')
    print(f'Input:       "{xexp}"  [{xexp.stat().st_size:,} bytes]' if xexp.is_file()
          else f'Input:       "{xexp}"  [not present: generating from the disc version alone]')
    print(f"Output:      {WORK}")
    fast_gb = env.check_budget()
    print(f"Fast root:   {fast_gb:.1f} GB used of the {env.FAST_STOP_GB} GB budget; "
          f"{shutil.disk_usage(R).free / 2**30:.0f} GB free on the drive")
    if problems:
        raise SystemExit("\nNot ready:\n- " + "\n- ".join(problems))
    if a.check:
        print("\nReady. Nothing was changed. Run again with --owner-authorized-private-codegen to generate.")
        return

    e = env.tool_env()
    stage = WORK / "input"
    generated = WORK / "generated"
    stage.mkdir(parents=True, exist_ok=True)
    record = []
    for f in (xex, xexp):
        dest = stage / f.name
        if not f.is_file():
            if dest.is_file():
                dest.unlink()
            record.append(f"{f.name}  not present")
            continue
        digest = sha256(f)
        if not dest.is_file() or sha256(dest) != digest:
            shutil.copy2(f, dest)
            if sha256(dest) != digest:
                raise SystemExit(f"Copy of {f.name} to the staging folder did not verify.")
        record.append(f"{f.name}  {f.stat().st_size} bytes  sha256 {digest}")
    manifest = WORK / "gowj_manifest.toml"
    text = TEMPLATE.read_text(encoding="utf-8")
    text = (text.replace("@GAME_ROOT@", fwd(stage)).replace("@XEX_PATH@", fwd(stage / "default.xex"))
                .replace("@OUT_DIR@", fwd(generated)))
    if "@" in "".join(l for l in text.splitlines() if not l.lstrip().startswith("#")):
        raise SystemExit("The manifest template still has unfilled @PLACEHOLDERS@.")
    manifest.write_text(text, encoding="utf-8", newline="\n")
    log = WORK / "codegen.log"
    if log.is_file():
        log.unlink()  # rexglue appends; one run per log keeps the counts below honest
    cmd = [str(TOOL), "codegen", str(manifest), "--log-file", str(log)] + (["--force"] if a.force else [])
    (WORK / "inputs.txt").write_text(time.strftime("%Y-%m-%d %H:%M:%S") + "\n" + "\n".join(record) + "\n"
                                     + subprocess.list2cmdline(cmd) + "\n", encoding="utf-8")
    print("\nRunning:", subprocess.list2cmdline(cmd))
    start = time.time()
    rc = subprocess.run(cmd, cwd=WORK, env=e, timeout=7200).returncode
    size = env.tree_bytes(generated) / 2**20 if generated.exists() else 0
    files = sum(1 for _ in generated.rglob("*") if _.is_file()) if generated.exists() else 0
    print(f"\nrexglue exit code {rc} after {time.time() - start:.0f} s; {files} generated files, {size:,.0f} MB")
    print(f"Log: {log}")
    log_text = log.read_text(encoding="utf-8", errors="replace") if log.is_file() else ""
    finished = "Codegen summary:" in log_text and (generated / "codegen.stamp").is_file()
    if rc != 0 and finished:
        # Known defect of the MinGW-built tool (see docs/OWNER_CODEGEN.md): after a complete run
        # it can crash while the process shuts down (0xC0000374). The summary line and the stamp
        # are written before that, so the output is complete. Windows may leave a dump in
        # %LOCALAPPDATA%\CrashDumps\rexglue.exe.*.dmp; delete it.
        print(f"NOTE: the generator finished (summary and stamp present) and then crashed while exiting "
              f"(code {rc:#x}). The generated files are complete. Check %LOCALAPPDATA%\\CrashDumps for a "
              f"rexglue.exe dump and delete it.")
        rc = 0
    lines = log_text.splitlines()
    for word in ("Unresolved", "warn", "error"):
        hits = [l for l in lines if re.search(word, l, re.IGNORECASE)]
        print(f"Log lines containing '{word}' (any case): {len(hits)}")
        for l in hits[:10]:
            print("   ", l[:200])
    for l in lines:
        if "Codegen summary:" in l or "XEX patch" in l:
            print(l[:200])
    print("Read the log before any compile step. Remove this game's output by deleting private\\work\\gowj.")
    env.check_budget()
    raise SystemExit(rc)


if __name__ == "__main__":
    main()
