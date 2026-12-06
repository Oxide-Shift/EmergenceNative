"""Developer helper: (re)write the last patch of sdk/patches from the current sdk/upstream tree.

  refresh_patch.py write N [NAME] [--header FILE]

Edit files under sdk/upstream with the whole series applied (build with
`build_sdk.py build --no-prepare`), then run this. The patch becomes "everything in the tree
that patches 1..N-1 do not explain". N is the last patch of the series (rewritten, header kept
unless --header is given) or one past it (a new patch: NAME and --header are required).

The comparison uses a temporary git index under tmp/, built from the pinned commit plus patches
1..N-1. The submodule's own index and HEAD are never changed and nothing is committed.
"""
import argparse
import os
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
S = R / "sdk/upstream"
P = R / "sdk/patches"


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("action", choices=["write"])
    p.add_argument("number", type=int)
    p.add_argument("name", nargs="?")
    p.add_argument("--header", type=Path)
    a = p.parse_args()
    git = env.git()
    series = [x.strip() for x in (P / "series").read_text().splitlines() if x.strip()]
    if a.number not in (len(series), len(series) + 1):
        raise SystemExit("Only the last patch of the series, or a new one after it, can be written.")
    existing = series[a.number - 1] if a.number <= len(series) else None
    if not existing and not (a.name and a.header):
        raise SystemExit("A new patch needs a NAME and --header FILE (Subject/Base/Provenance/License lines).")

    index = R / "tmp" / "refresh-patch.index"
    index.parent.mkdir(parents=True, exist_ok=True)
    index.unlink(missing_ok=True)
    e = env.tool_env({"GIT_INDEX_FILE": str(index)})

    def g(*args, capture=False):
        cmd = [git, "-c", "core.autocrlf=false", *args]
        if capture:
            return subprocess.check_output(cmd, cwd=S, env=e)
        subprocess.run(cmd, cwd=S, check=True, env=e)

    try:
        g("read-tree", "HEAD")
        for name in series[:a.number - 1]:
            g("apply", "--cached", str(P / name))
        g("add", "-N", ".")
        diff = g("diff", "--no-color", capture=True)
    finally:
        index.unlink(missing_ok=True)
    if not diff.strip():
        raise SystemExit("The tree has no changes beyond patches 1..%d." % (a.number - 1))
    if a.header:
        header = a.header.read_bytes().replace(b"\r\n", b"\n").rstrip(b"\n") + b"\n"
    else:
        old = (P / existing).read_bytes()
        header = old[:old.index(b"\ndiff --git")] + b"\n"
    target = P / existing if existing else P / f"{a.number:04d}-{a.name}.patch"
    target.write_bytes(header + b"\n" + diff)
    if not existing:
        (P / "series").write_text("".join(x + "\n" for x in series + [target.name]), newline="\n")
    print("Wrote", target.name, len(diff), "bytes.")


if __name__ == "__main__":
    main()
