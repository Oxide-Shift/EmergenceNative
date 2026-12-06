"""Shared storage/toolchain configuration for every Emergence Native script.

Two storage roots, nothing anywhere else:
  fast_root  SSD; this repository (builds, caches, temp, toolchain, private/work, out)
  bulk_root  slow external disk; write-once files (game inputs, archives, captures, key backup)

Both come from tools/toolchain.local.json (gitignored). No drive path is hard-coded here.
Every script builds its child-process environment with tool_env(), so tool caches and
temp files are always redirected under the fast root, whatever shell started the script.

Run `python tools/env.py` to print the resolved configuration.
"""
import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CONFIG = ROOT / "tools" / "toolchain.local.json"

FAST_WARN_GB = 60
FAST_STOP_GB = 80
BULK_WARN_GB = 500

# Keys whose values are paths. Relative values are resolved against the repository root.
PATH_KEYS = ("fast_root", "bulk_root", "ndk", "sdk", "jdk", "python", "git", "host_cc",
             "cmake", "ninja", "vulkan_headers", "vma")


def load():
    """Return the local configuration with every path key resolved to an absolute Path."""
    if not CONFIG.is_file():
        raise SystemExit(f"Missing {CONFIG}. Copy tools/toolchain.example.json to that name "
                         "and adjust it, or run tools/bootstrap.py.")
    raw = json.loads(CONFIG.read_text(encoding="utf-8"))
    cfg = dict(raw)
    for key in PATH_KEYS:
        if key in raw:
            p = Path(raw[key])
            cfg[key] = p if p.is_absolute() else (ROOT / p)
    cfg.setdefault("fast_root", ROOT)
    if Path(cfg["fast_root"]).resolve() != ROOT.resolve():
        raise SystemExit(f"fast_root in {CONFIG.name} ({cfg['fast_root']}) is not this repository "
                         f"({ROOT}). Fix the config; scripts refuse to guess.")
    if "bulk_root" not in cfg:
        raise SystemExit(f"bulk_root is missing from {CONFIG.name}.")
    return cfg


def fast_root():
    return ROOT


def bulk_root(required=True):
    """The bulk root, or None when it is unplugged and required=False."""
    root = Path(load()["bulk_root"])
    if root.is_dir():
        return root
    if required:
        raise SystemExit(f"Bulk storage is not available: \"{root}\" does not exist.\n"
                         "Plug in the external drive (or fix bulk_root in tools/toolchain.local.json) "
                         "and run this again. Nothing was changed.")
    return None


def captures_dir():
    """Device logs/reports go to the bulk root when present, otherwise to out/ on the fast root."""
    bulk = bulk_root(required=False)
    dest = (bulk / "captures") if bulk else (ROOT / "out")
    dest.mkdir(parents=True, exist_ok=True)
    return dest


def tool_env(extra=None):
    """Environment for child processes: all temp and cache locations live under the fast root."""
    cache = ROOT / "cache"
    tmp = ROOT / "tmp"
    redirects = {
        "TEMP": tmp, "TMP": tmp, "TMPDIR": tmp,
        "GRADLE_USER_HOME": cache / "gradle",
        "PIP_CACHE_DIR": cache / "pip",
        "CCACHE_DIR": cache / "ccache",
        "XDG_CACHE_HOME": cache / "xdg",
        "XDG_CONFIG_HOME": cache / "xdg-config",
        "ANDROID_USER_HOME": cache / "android-user",
        "ANDROID_EMULATOR_HOME": cache / "android-user",
        "ANDROID_AVD_HOME": cache / "android-user" / "avd",
        "PYTHONPYCACHEPREFIX": cache / "pycache",
        "CLANG_MODULE_CACHE_PATH": cache / "clang-modules",
        "NUGET_PACKAGES": cache / "nuget",
        "npm_config_cache": cache / "npm",
    }
    for d in (cache, tmp):
        d.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    env.update({k: str(v) for k, v in redirects.items()})
    env["PYTHONDONTWRITEBYTECODE"] = "1"
    env["PIP_DISABLE_PIP_VERSION_CHECK"] = "1"
    cfg = load()
    front = []
    if "git" in cfg:
        front.append(str(Path(cfg["git"]).parent))
    if "python" in cfg:
        front.append(str(Path(cfg["python"]).parent))
    env["PATH"] = os.pathsep.join(front + [env.get("PATH", "")])
    if extra:
        env.update(extra)
    return env


def java_tmp_flag():
    return "-Djava.io.tmpdir=" + str(ROOT / "tmp")


def git():
    cfg = load()
    return str(cfg["git"]) if "git" in cfg else "git"


def tree_bytes(path):
    """Total size of regular files below path, without following links or junctions."""
    total = 0
    stack = [str(path)]
    while stack:
        try:
            with os.scandir(stack.pop()) as it:
                for e in it:
                    try:
                        if e.is_symlink() or (hasattr(e, "is_junction") and e.is_junction()):
                            continue
                        if e.is_dir(follow_symlinks=False):
                            stack.append(e.path)
                        else:
                            total += e.stat(follow_symlinks=False).st_size
                    except OSError:
                        pass
        except OSError:
            pass
    return total


def check_budget(quiet=False):
    """Warn at 60 GB and stop at 80 GB on the fast root. Call before anything that writes a lot."""
    gb = tree_bytes(ROOT) / 2**30
    if gb >= FAST_STOP_GB:
        raise SystemExit(f"STOP: the fast root is {gb:.1f} GB (limit {FAST_STOP_GB} GB). Ask the owner, "
                         "then free space with tools/clean.py (--build, --cache, --generated) before continuing.")
    if gb >= FAST_WARN_GB and not quiet:
        print(f"WARNING: the fast root is {gb:.1f} GB (warn at {FAST_WARN_GB} GB). "
              "Run tools/clean.py --report.", file=sys.stderr)
    return gb


def trim_logs(directory, keep=12):
    """Keep only the newest `keep` files in a log directory."""
    directory = Path(directory)
    if not directory.is_dir():
        return
    files = sorted((f for f in directory.iterdir() if f.is_file()), key=lambda f: f.stat().st_mtime)
    for old in files[:-keep] if keep else files:
        old.unlink()


if __name__ == "__main__":
    c = load()
    for k, v in c.items():
        print(f"{k:16} {v}")
    b = bulk_root(required=False)
    print(f"{'bulk present':16} {'yes' if b else 'NO (unplugged?)'}")
    print(f"{'captures to':16} {captures_dir()}")
