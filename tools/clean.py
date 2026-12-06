"""Tiered cleanup and disk report for the two Emergence Native storage roots.

  --build                 delete build/ trees (always rebuildable)
  --cache                 delete cache/ and tmp/ (re-fetchable or derived)
  --generated             delete generated game C++ and engine binaries under private/work/
  --scratch               delete scratch/ experiments on the fast root
  --archive-older-than N  move APKs and captures older than N days from out/ to the bulk root
                          (the newest APK of each app always stays in out/)
  --report                print sizes per top-level folder for both roots; deletes nothing
  --dry-run               show what the other options would do without doing it

Never touched: private/development.p12, private/keys/, <bulk>/backup/keys/, <bulk>/game-inputs/,
anything named saves/, docs/, and committed source. Deletion is only possible inside a short
allow-list of disposable folders, and only inside the two configured roots.
"""
import argparse
import hashlib
import os
import shutil
import stat
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import env  # noqa: E402

FAST = env.fast_root().resolve()
# The only folders (relative to the fast root) whose contents may ever be deleted.
DISPOSABLE = ("build", "cache", "tmp", "private/work", "scratch")
PROTECTED_NAMES = {"saves", "keys", "game-inputs", "docs", ".git"}
PROTECTED_FILES = {"development.p12"}
CAPTURE_PATTERNS = ("thor-capabilities-*.txt", "runtime-tests-*.txt", "*.logcat.txt", "*-capture-*", "screenshots")


def inside(path, root):
    try:
        path.resolve().relative_to(root)
        return True
    except ValueError:
        return False


def is_link(p):
    return p.is_symlink() or (hasattr(p, "is_junction") and p.is_junction())


def assert_deletable(target):
    """Refuse anything that is not strictly inside a disposable folder of the fast root."""
    t = target.resolve()
    if not inside(t, FAST):
        raise SystemExit(f"REFUSED: {t} is outside the fast root.")
    rel = t.relative_to(FAST).as_posix()
    if not any(rel.startswith(d + "/") for d in DISPOSABLE):
        raise SystemExit(f"REFUSED: {rel} is not inside a disposable folder {DISPOSABLE}.")
    parts = set(t.relative_to(FAST).parts)
    if parts & PROTECTED_NAMES or t.name in PROTECTED_FILES:
        raise SystemExit(f"REFUSED: {rel} is protected.")


def contains_protected(target):
    """The signing key anywhere, or owner saves/keys folders anywhere under private/."""
    private = inside(target, FAST / "private")
    for dirpath, dirnames, filenames in os.walk(target):
        if PROTECTED_FILES & set(filenames):
            return os.path.join(dirpath, (PROTECTED_FILES & set(filenames)).pop())
        hit = {"saves", "keys"} & set(dirnames) if private else None
        if hit:
            return os.path.join(dirpath, hit.pop())
    return None


def _force(func, path, _exc):
    os.chmod(path, stat.S_IWRITE)
    func(path)


def remove(target, dry):
    assert_deletable(target)
    if is_link(target):
        size = 0
    else:
        size = env.tree_bytes(target) if target.is_dir() else target.stat().st_size
        if target.is_dir():
            bad = contains_protected(target)
            if bad:
                print(f"  SKIPPED {target} (contains protected item {bad})")
                return 0
    if dry:
        print(f"  would delete {target.relative_to(FAST)}  ({size / 2**20:,.1f} MB)")
        return size
    try:
        if is_link(target):
            target.rmdir() if target.is_dir() else target.unlink()
        elif target.is_dir():
            shutil.rmtree(target, onerror=_force)
        else:
            try:
                target.unlink()
            except PermissionError:
                _force(os.unlink, target, None)
    except OSError as error:
        # Typically a file another program still has open (for example tmp/adb.log while an
        # ADB server started from a project shell is running). Left in place, reported.
        print(f"  LEFT IN PLACE {target.relative_to(FAST)}: in use ({error.strerror})")
        return 0
    print(f"  deleted {target.relative_to(FAST)}  ({size / 2**20:,.1f} MB)")
    return size


def empty_folder(rel, dry):
    folder = FAST / rel
    freed = 0
    if folder.is_dir():
        for child in sorted(folder.iterdir()):
            freed += remove(child, dry)
    return freed


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def move_verified(src, dest_dir, dry):
    """Copy to the bulk root, verify every file's SHA-256, then delete the source."""
    dest = dest_dir / src.name
    if dest.exists():
        dest = dest_dir / f"{src.stem}-{time.strftime('%H%M%S')}{src.suffix}"
    print(f"  {'would move' if dry else 'moved'} out/{src.name} -> \"{dest}\"")
    if dry:
        return
    dest_dir.mkdir(parents=True, exist_ok=True)
    if src.is_dir():
        shutil.copytree(src, dest)
        pairs = [(f, dest / f.relative_to(src)) for f in src.rglob("*") if f.is_file()]
    else:
        shutil.copy2(src, dest)
        pairs = [(src, dest)]
    for a, b in pairs:
        if sha256(a) != sha256(b):
            raise SystemExit(f"Verification failed for {a}; the source was kept.")
    if src.is_dir():
        shutil.rmtree(src, onerror=_force)
    else:
        src.unlink()


def archive(days, dry):
    bulk = env.bulk_root(required=True).resolve()
    out = FAST / "out"
    if not out.is_dir():
        return
    cutoff = time.time() - days * 86400
    stamp = time.strftime("%Y-%m-%d")
    apks = sorted(out.glob("*.apk"), key=lambda f: f.stat().st_mtime)
    newest = {}
    for f in apks:  # app name is the part before the first '-'
        newest[f.name.split("-")[0]] = f
    keep = set(newest.values())
    for f in apks:
        if f in keep or f.stat().st_mtime > cutoff:
            continue
        move_verified(f, bulk / "archive" / "apks" / stamp, dry)
        sig = f.with_name(f.name + ".idsig")
        if sig.exists():
            move_verified(sig, bulk / "archive" / "apks" / stamp, dry)
    for sig in out.glob("*.idsig"):  # orphaned v4 signature files
        if not sig.with_name(sig.name[:-6]).exists() and sig.stat().st_mtime <= cutoff:
            move_verified(sig, bulk / "archive" / "apks" / stamp, dry)
    seen = set()
    for pattern in CAPTURE_PATTERNS:
        for f in out.glob(pattern):
            if f in seen or f.stat().st_mtime > cutoff:
                continue
            seen.add(f)
            move_verified(f, bulk / "captures" / stamp, dry)


def report():
    lines = []
    stop = False

    def section(title, root):
        rows = []
        total = 0
        loose = 0
        for child in sorted(root.iterdir(), key=lambda p: p.name.lower()):
            if child.is_dir() and not is_link(child):
                size = env.tree_bytes(child)
                rows.append((child.name + "/", size))
            else:
                size = child.stat().st_size if child.is_file() else 0
                loose += size
            total += size
        if loose:
            rows.append(("(loose files)", loose))
        lines.append(f"{title}: {root}")
        for name, size in rows:
            lines.append(f"  {name:22} {size / 2**20:>12,.1f} MB")
        lines.append(f"  {'TOTAL':22} {total / 2**20:>12,.1f} MB  ({total / 2**30:.2f} GB)")
        free = shutil.disk_usage(root).free
        lines.append(f"  {'drive free':22} {free / 2**30:>12,.1f} GB")
        return total / 2**30

    fast_gb = section("FAST root", FAST)
    if fast_gb >= env.FAST_STOP_GB:
        lines.append(f"  STOP: over the {env.FAST_STOP_GB} GB limit. Ask the owner before writing more.")
        stop = True
    elif fast_gb >= env.FAST_WARN_GB:
        lines.append(f"  WARNING: over the {env.FAST_WARN_GB} GB warning level.")
    else:
        lines.append(f"  within budget (warn {env.FAST_WARN_GB} GB, stop {env.FAST_STOP_GB} GB)")
    lines.append("")
    bulk = env.bulk_root(required=False)
    if bulk is None:
        lines.append(f"BULK root: \"{env.load()['bulk_root']}\" is NOT PRESENT (drive unplugged?)")
    else:
        bulk_gb = section("BULK root", bulk)
        lines.append(f"  WARNING: over the {env.BULK_WARN_GB} GB warning level." if bulk_gb >= env.BULK_WARN_GB
                     else f"  within budget (warn {env.BULK_WARN_GB} GB)")
    print("\n".join(lines))
    return 2 if stop else 0


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--build", action="store_true")
    p.add_argument("--cache", action="store_true")
    p.add_argument("--generated", action="store_true")
    p.add_argument("--scratch", action="store_true")
    p.add_argument("--archive-older-than", type=int, metavar="N")
    p.add_argument("--report", action="store_true")
    p.add_argument("--dry-run", action="store_true")
    a = p.parse_args()
    if not (a.build or a.cache or a.generated or a.scratch or a.report or a.archive_older_than is not None):
        p.print_help()
        return 1
    if a.archive_older_than is not None and a.archive_older_than < 0:
        raise SystemExit("--archive-older-than needs a non-negative number of days.")
    freed = 0
    if a.build:
        print("build trees:")
        freed += empty_folder("build", a.dry_run)
    if a.cache:
        print("caches and temp:")
        freed += empty_folder("cache", a.dry_run) + empty_folder("tmp", a.dry_run)
    if a.generated:
        print("generated game code and engine binaries:")
        freed += empty_folder("private/work", a.dry_run)
    if a.scratch:
        print("scratch experiments:")
        freed += empty_folder("scratch", a.dry_run)
    if a.archive_older_than is not None:
        print(f"archive items older than {a.archive_older_than} day(s):")
        archive(a.archive_older_than, a.dry_run)
    if a.build or a.cache or a.generated or a.scratch:
        print(f"{'would free' if a.dry_run else 'freed'} {freed / 2**20:,.1f} MB")
    return report() if a.report else 0


if __name__ == "__main__":
    raise SystemExit(main())
