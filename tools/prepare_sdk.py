"""Apply or restore only our recorded patch series; refuse unexpected base revisions.

  prepare_sdk.py              apply the whole series
  prepare_sdk.py --through N  leave exactly the first N patches applied
  prepare_sdk.py --restore    reverse the series (clean pinned submodule)

The series is a stack. The script first works out how many patches are applied (the topmost
applied patch is the one that reverses cleanly), then applies or reverses only the difference,
so an up-to-date tree is not touched and nothing is rebuilt needlessly. If the tree matches no
prefix of the series (hand edits), it stops without changing anything.

Several sessions share this tree (one per game). Whoever prepares it holds it until they
restore it: name yourself with --holder NAME or the environment variable EN_SDK_HOLDER (for
example "gow3", "gowj", "gow1", "gow2"). The holder is written to tmp/sdk-tree-holder.txt; a
prepare or a restore by anyone else is refused while it is there, with the holder's name and
since when, so two builds cannot pull the tree from under each other. --take overrides it (only
after the holder has said it is done, or is gone). Without a name the script still refuses to
touch a tree somebody else holds.
"""
import argparse
import os
import subprocess
import time
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

R = env.ROOT
S = R / "sdk/upstream"
BASE = "ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d"


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--restore", action="store_true")
    p.add_argument("--through", type=int, help="leave exactly the first N patches applied")
    p.add_argument("--holder", default=os.environ.get("EN_SDK_HOLDER", ""), help="who holds the tree while it is prepared")
    p.add_argument("--take", action="store_true", help="take the tree although another holder is recorded")
    a = p.parse_args()
    git, e = env.git(), env.tool_env()
    lock = R / "tmp/sdk-tree-holder.txt"
    held_by = lock.read_text(encoding="utf-8").strip() if lock.is_file() else ""
    if held_by and held_by.split(" ")[0] != (a.holder or "?") and not a.take:
        raise SystemExit(f"The shared SDK tree is held by {held_by}. Nothing was changed. Ask that session; "
                         "use --take only when it has said it is done.")
    # Claim the tree before touching it: two prepares started together both saw no holder and
    # applied patches at the same time (2026-12-01, Judgment and Gears 1). Exclusive create, so
    # only one of them gets it; given up again below if this run fails with the tree clean.
    claimed_now = False
    if not held_by:
        lock.parent.mkdir(parents=True, exist_ok=True)
        try:
            with open(lock, "x", encoding="utf-8") as f:
                f.write(f"{a.holder or 'unnamed'} since {time.strftime('%Y-%m-%d %H:%M:%S')} (working)\n")
            claimed_now = True
        except FileExistsError:
            other = lock.read_text(encoding="utf-8").strip()
            raise SystemExit(f"The shared SDK tree was just taken by {other}. Nothing was changed.")
    try:
        run(a, git, e, lock)
    except BaseException:
        if claimed_now and lock.is_file():
            clean = not subprocess.run([git, "status", "--porcelain", "--untracked-files=all"], cwd=S,
                                       capture_output=True, text=True, env=e).stdout.strip()
            if clean:
                lock.unlink()
            else:
                print("The tree is left partly prepared and recorded as held by this run's holder: "
                      "restore it (prepare_sdk.py --restore --holder NAME) before anyone else uses it.")
        raise


def run(a, git, e, lock):

    def out(*args):
        return subprocess.check_output([git, *args], cwd=S, text=True, env=e)

    def check(patch, reverse):
        cmd = [git, "apply", "--check"] + (["--reverse"] if reverse else []) + [str(patch)]
        return subprocess.run(cmd, cwd=S, capture_output=True, env=e)

    def apply(patch, reverse):
        r = check(patch, reverse)
        if r.returncode:
            raise SystemExit(f"{patch.name}: cannot {'reverse' if reverse else 'apply'}; nothing further was changed.\n"
                             + r.stderr.decode(errors="replace"))
        subprocess.run([git, "apply"] + (["--reverse"] if reverse else []) + [str(patch)], cwd=S, check=True, env=e)
        print("Restored" if reverse else "Applied", patch.name)

    if out("rev-parse", "HEAD").strip() != BASE:
        raise SystemExit("Unexpected SDK commit: refusing to modify it.")
    series = [R / "sdk/patches" / x.strip() for x in (R / "sdk/patches/series").read_text().splitlines() if x.strip()]
    target = 0 if a.restore else (len(series) if a.through is None else max(0, min(a.through, len(series))))

    dirty = bool(out("status", "--porcelain", "--untracked-files=all").strip())
    applied = 0
    if dirty:
        for k in range(len(series), 0, -1):
            if check(series[k - 1], reverse=True).returncode == 0:
                applied = k
                break
        else:
            raise SystemExit("sdk/upstream has changes that match no patch in the series. "
                             "Review them (git -C sdk/upstream status); nothing was changed.")
        # "The highest patch that reverses" is only the tree's state when everything above it is
        # absent. With edits of one's own on top of the full series, the top patches stop
        # reversing, a lower one still does, and reversing from there leaves the patches above it
        # applied: the tree ends as a mix (2026-12-04, a draft applied over the series, then
        # --restore). So the patch after it must apply cleanly, or nothing is touched.
        if applied < len(series) and check(series[applied], reverse=False).returncode != 0:
            raise SystemExit(
                f"sdk/upstream is not the series applied up to a point: {series[applied - 1].name} reverses, "
                f"but {series[applied].name} neither reverses nor applies. It has edits outside the series "
                "(or a mixed state). Nothing was changed. Save your edits (git -C sdk/upstream diff > file), "
                "undo them, then run this again.")
    for k in range(applied, target, -1):
        apply(series[k - 1], reverse=True)
    for k in range(applied, target):
        apply(series[k], reverse=False)
    if applied == target:
        print(f"SDK patch series already at {target}/{len(series)}.")
    if target == 0 and out("status", "--porcelain", "--untracked-files=all").strip():
        raise SystemExit("Series reversed, but sdk/upstream still has other changes. Review them.")
    if target == 0:
        if lock.is_file():
            lock.unlink()
    else:
        lock.parent.mkdir(parents=True, exist_ok=True)
        lock.write_text(f"{a.holder or 'unnamed'} since {time.strftime('%Y-%m-%d %H:%M:%S')}\n", encoding="utf-8")
        if not a.holder:
            print("NOTE: no --holder given; the tree is recorded as held by 'unnamed'. Name yourself next time.")


if __name__ == "__main__":
    main()
