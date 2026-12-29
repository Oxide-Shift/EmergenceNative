"""Make a new update list from a published set without rebuilding any pack (owner-run, private output).

A notice for players, or a new launcher, changes only the list: the packs stay exactly the files players already
have. This copies a set folder, rewrites index.json (a new "generated" time, the notice from
tools/release/notice.json or none, and optionally a new launcher entry) and signs it. Publish the result with
tools/release/Publish-Packs.ps1 -Set <out> (owner's go-ahead required, as for any publish).

  py tools/release/set_index.py out/packs-release-0.7.1 out/packs-notice-1 --key private/keys/pack-release-private.pem
  ... --no-notice                      take the notice away
  ... --catalog                        refresh the driver offers from tools/release/driver-catalog.json
  ... --launcher-apk out/EmergenceNative-v0.7.2.apk --launcher-url https://... --launcher-notes "..."
"""
import argparse
import json
import os
import re
import shutil
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build_pack  # noqa: E402

R = build_pack.R


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("source", help="the set folder to start from (its packs are kept as they are)")
    ap.add_argument("out", help="the new set folder (must not exist)")
    ap.add_argument("--key", required=True, help="the private key the set is signed with")
    ap.add_argument("--notice", default=str(R / "tools/release/notice.json"))
    ap.add_argument("--no-notice", action="store_true", help="the new list carries no notice")
    ap.add_argument("--catalog", action="store_true",
                    help="take the driver offers from tools/release/driver-catalog.json as it is now, instead of the set's")
    ap.add_argument("--launcher-apk", default="")
    ap.add_argument("--launcher-url", default="")
    ap.add_argument("--launcher-notes", default="")
    ap.add_argument("--launcher-words", action="store_true",
                    help="keep the launcher entry but put its words where only launchers with the scrolling box read them")
    ap.add_argument("--launcher-version", default="",
                    help='"code:name", for example "37:0.7.4", when the APK was not built from this working copy '
                         "(a hotfix branch); default: this copy's frontend/AndroidManifest.xml")
    args = ap.parse_args()
    src, out, key = Path(args.source), Path(args.out), Path(args.key)
    if bool(args.launcher_apk) != bool(args.launcher_url):
        raise SystemExit("--launcher-apk and --launcher-url go together")
    # A bare .apk name is a launcher hosted beside the list (a hotfix between GitHub releases): the launcher resolves
    # it against the list's own address, and Publish-Packs uploads the file from the set folder.
    hosted = bool(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*\.apk", args.launcher_url or ""))
    if args.launcher_url and not hosted and not args.launcher_url.startswith("https://"):
        raise SystemExit("--launcher-url must be an https address or a bare .apk name")
    if not key.is_file():
        raise SystemExit(f"{key} does not exist")
    if out.exists():
        raise SystemExit(f"{out} already exists")
    public = key.with_name(key.name.replace("private", "public"))
    build_pack.java("verify", public, src / "index.json")   # stops here when the set is signed with another key
    index = json.loads((src / "index.json").read_text(encoding="utf-8"))
    out.mkdir(parents=True)
    for p in index["packs"]:
        for name in (p["url"], p["url"] + ".sig"):
            try:
                os.link(src / name, out / name)   # the same file, no second copy on the disk
            except OSError:
                shutil.copy2(src / name, out / name)
    if args.launcher_words:
        index["launcher"].update(build_pack.launcher_news(index["launcher"].get("news") or index["launcher"].get("notes", "")))
    kept = (index.get("launcher") or {}).get("url", "")
    if kept and not args.launcher_apk and not kept.startswith("https://"):
        shutil.copy2(src / kept, out / kept)   # the launcher hosted beside the list goes along
    was = index["generated"]
    index["generated"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    index.pop("notice", None)
    if not args.no_notice and Path(args.notice).is_file():
        index["notice"] = build_pack.check_notice(json.loads(Path(args.notice).read_text(encoding="utf-8")))
    if args.catalog:
        index["drivers"] = json.loads((R / "tools/release/driver-catalog.json").read_text(encoding="utf-8"))["drivers"]
    if args.launcher_apk:
        launcher = Path(args.launcher_apk)
        m = re.fullmatch(r"(\d+):([0-9][0-9A-Za-z.-]*)", args.launcher_version) if args.launcher_version else \
            re.search(r'android:versionCode="(\d+)"\s+android:versionName="([^"]+)"',
                      (R / "frontend/AndroidManifest.xml").read_text(encoding="utf-8"))
        if not m:
            raise SystemExit('--launcher-version must look like "37:0.7.4"')
        if hosted:
            shutil.copy2(launcher, out / args.launcher_url)
        index["launcher"] = {"version": m.group(2), "versionCode": int(m.group(1)), "size": launcher.stat().st_size,
                             "sha256": build_pack.sha256(launcher), "url": args.launcher_url,
                             **build_pack.launcher_news(args.launcher_notes)}
    (out / "index.json").write_text(json.dumps(index, indent=1), encoding="utf-8")
    build_pack.java("sign", key, out / "index.json")
    print(build_pack.java("verify", public, out / "index.json"), "index.json")
    l = index.get("launcher") or {}
    print(f"generated {was} -> {index['generated']}; {len(index['packs'])} packs unchanged; "
          f"launcher {l.get('version', 'none')} (code {l.get('versionCode', '-')}); "
          f"notice {index['notice']['id'] if 'notice' in index else 'none'}")
    print("PRIVATE output. Not published: tools/release/Publish-Packs.ps1 -Set", out)


if __name__ == "__main__":
    main()
