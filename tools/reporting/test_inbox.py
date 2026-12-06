"""Local test of the report inbox: the real server and handlers on 127.0.0.1, without TLS.

  tools\\py.cmd tools\\reporting\\test_inbox.py

Everything is created under tmp/ and removed afterwards.
"""
import json
import shutil
import sys
import threading
import urllib.error
import urllib.request
import uuid
from contextlib import closing
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))
import env  # noqa: E402
import inbox  # noqa: E402


class Plain:
    """Stands in for the TLS context: the test talks plain HTTP on 127.0.0.1 (no openssl on this PC).
    The TLS wrapping itself is checked by the installer's health check on the server."""
    @staticmethod
    def wrap_socket(sock, server_side=True):
        return sock


def main():
    work = env.ROOT / "tmp" / "inbox-test"
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir(parents=True)
    try:
        db = work / "reports.sqlite3"
        with closing(inbox.sqlite3.connect(db)) as c, c:
            inbox.initialize(c)
        server = inbox.SecureInbox(("127.0.0.1", 0), Plain())
        server.reader = "r" * 43
        server.database = db
        port = server.server_address[1]
        threading.Thread(target=server.serve_forever, daemon=True).start()

        def call(method, path, body=None, key=None):
            req = urllib.request.Request(f"http://127.0.0.1:{port}{path}", method=method,
                                         data=None if body is None else json.dumps(body).encode())
            if body is not None:
                req.add_header("Content-Type", "application/json")
            if key:
                req.add_header("Authorization", "Bearer " + key)
            try:
                with urllib.request.urlopen(req, timeout=5) as r:
                    raw = r.read()
                    return r.status, (json.loads(raw) if raw else None), r.headers.get(inbox.HEADER)
            except urllib.error.HTTPError as e:
                return e.code, None, e.headers.get(inbox.HEADER)

        checks = []

        def expect(name, got, want):
            checks.append((name, got == want, got, want))

        expect("health", call("GET", "/v1/health")[::2], (200, "1"))
        expect("read without key", call("GET", "/v1/devices")[0], 401)
        expect("read with wrong key", call("GET", "/v1/devices", key="x" * 43)[0], 401)

        def device(playing=None, games=("gow3",), kind="thor"):
            return dict(id=str(uuid.uuid4()), version="0.3", version_code=3, android=33, device=kind, displays=2,
                        playing=playing is not None, game=playing, games=list(games))
        a, b, c3 = device("gow3"), device(None, ("gow3", "gowj"), "phone"), device(None, ())
        for d in (a, b, c3, a):  # the same install twice counts once
            expect("checkin", call("POST", "/v1/checkin", d)[0], 204)
        expect("checkin with maker and model accepted (since 2026-12-04)", call("POST", "/v1/checkin", dict(a, model="AYN Thor"))[0], 204)
        expect("playing without a game refused", call("POST", "/v1/checkin", dict(b, playing=True))[0], 400)
        expect("unknown game refused", call("POST", "/v1/checkin", dict(b, games=["gow4"]))[0], 400)
        rows = call("GET", "/v1/devices", key=server.reader)[1]
        by = {(r["grouping"], r["name"]): r for r in rows}
        expect("installs counted once each", by[("all", "all")]["ever"], 3)
        expect("playing now", by[("all", "all")]["playing_now"], 1)
        expect("gow3 installs", by[("game", "gow3")]["ever"], 2)
        expect("gow3 playing", by[("game", "gow3")]["playing_now"], 1)
        expect("gowj installs", by[("game", "gowj")]["ever"], 1)
        expect("gowj playing", by[("game", "gowj")]["playing_now"], 0)
        expect("gow1 installs", by[("game", "gow1")]["ever"], 0)
        # The language the app runs in: optional (older builds do not send it), one of a fixed list, kept per install.
        expect("no language rows yet", [r for r in rows if r["grouping"] == "language"], [])
        expect("checkin with language", call("POST", "/v1/checkin", dict(a, language="es"))[0], 204)
        expect("checkin with another language", call("POST", "/v1/checkin", dict(b, language="pt"))[0], 204)
        expect("later checkin without language keeps it", call("POST", "/v1/checkin", a)[0], 204)
        expect("unknown language refused", call("POST", "/v1/checkin", dict(a, language="xx"))[0], 400)
        expect("free-form language refused", call("POST", "/v1/checkin", dict(a, language="Español de México"))[0], 400)
        by = {(r["grouping"], r["name"]): r for r in call("GET", "/v1/devices", key=server.reader)[1]}
        expect("spanish installs", by[("language", "es")]["ever"], 1)
        expect("portuguese installs", by[("language", "pt")]["ever"], 1)
        expect("total unchanged by language", by[("all", "all")]["ever"], 3)
        # The chip and its GPU: optional, plain names only, kept per install, counted by name.
        expect("no gpu rows yet", [r for r in rows if r["grouping"] in ("gpu", "soc")], [])
        expect("checkin with chip and gpu", call("POST", "/v1/checkin", dict(a, language="es", soc="QTI SM8550", gpu="Adreno (TM) 740"))[0], 204)
        expect("checkin with gpu only", call("POST", "/v1/checkin", dict(b, gpu="Mali-G715"))[0], 204)
        expect("later checkin without them keeps them", call("POST", "/v1/checkin", a)[0], 204)
        expect("gpu with odd signs refused", call("POST", "/v1/checkin", dict(a, gpu="Adreno <script>"))[0], 400)
        expect("long gpu refused", call("POST", "/v1/checkin", dict(a, gpu="A" * 65))[0], 400)
        expect("empty soc refused", call("POST", "/v1/checkin", dict(a, soc=""))[0], 400)
        by = {(r["grouping"], r["name"]): r for r in call("GET", "/v1/devices", key=server.reader)[1]}
        expect("adreno 740 installs", by[("gpu", "Adreno (TM) 740")]["ever"], 1)
        expect("mali installs", by[("gpu", "Mali-G715")]["ever"], 1)
        expect("chip installs", by[("soc", "QTI SM8550")]["ever"], 1)
        expect("total unchanged by gpu", by[("all", "all")]["ever"], 3)

        crash = dict(id=str(uuid.uuid4()), version="0.3", android=33, game="gow3", component="game", exit=139,
                     pc="+0x01a2b3c4", event="loading checkpoint", renderer="turnip", engine="tu6-0.2",
                     context=dict(manufacturer="AYN", model="Thor", abi="arm64-v8a", elapsed_ms=120000),
                     details=dict(device=dict(display_count=2, total_ram_mib=11400), failure=dict(signal_from_exit=11)))
        expect("crash", call("POST", "/v1/crashes", crash)[0], 201)
        expect("crash retry", call("POST", "/v1/crashes", crash)[0], 201)
        expect("same id, different report refused", call("POST", "/v1/crashes", dict(crash, exit=1))[0], 400)
        expect("shell crash must be component shell", call("POST", "/v1/crashes", dict(crash, id=str(uuid.uuid4()), game="shell"))[0], 400)
        expect("nested value refused", call("POST", "/v1/crashes", dict(crash, id=str(uuid.uuid4()), context=dict(x=[1])))[0], 400)
        expect("oversized refused", call("POST", "/v1/crashes", dict(crash, id=str(uuid.uuid4()), event="x" * 9000))[0], 413)
        shell = dict(crash, id=str(uuid.uuid4()), game="shell", component="shell", exit=1, pc="unknown", event="LAUNCHER")
        expect("shell crash", call("POST", "/v1/crashes", shell)[0], 201)
        d = call("GET", "/v1/digest", key=server.reader)[1]
        expect("digest groups by game", sorted((r["game"], r["reports"]) for r in d), [("gow3", 1), ("shell", 1)])
        recent = call("GET", "/v1/crashes?exit=139", key=server.reader)[1]
        expect("recent crash keeps maker and model", (len(recent), recent[0]["context"]["model"], recent[0]["game"]), (1, "Thor", "gow3"))
        expect("recent crash carries its id (player reports link to it)", recent[0].get("id"), crash.get("id"))

        setup = dict(id=str(uuid.uuid4()), version="0.3", android=33, game="gowj", reason=-103, stage="title_update",
                     details=dict(device=dict(free_storage_mib=900), files=dict(found=4211)))
        expect("setup failure", call("POST", "/v1/setup-failures", setup)[0], 201)
        s = call("GET", "/v1/import-digest", key=server.reader)[1]
        expect("setup digest", [(r["game"], r["reason"], r["reports"]) for r in s], [("gowj", -103, 1)])
        expect("setup rows", len(call("GET", "/v2/imports", key=server.reader)[1]), 1)
        expect("unknown route", call("POST", "/v1/reports", crash)[0], 404)

        # Retention: 91-day-old reports and 181-day-old installs go when the next one arrives.
        old = inbox.time.time() - 91 * 86400
        inbox.accept(db, dict(crash, id=str(uuid.uuid4())), now=int(old))
        inbox.checkin(db, device(), now=int(inbox.time.time() - 181 * 86400))
        inbox.accept(db, dict(crash, id=str(uuid.uuid4())))
        inbox.checkin(db, device())
        with closing(inbox.sqlite3.connect(db)) as c:
            expect("old reports pruned", c.execute("SELECT count(*) FROM crashes").fetchone()[0], 3)
            expect("old installs pruned", c.execute("SELECT count(*) FROM devices").fetchone()[0], 4)
        server.shutdown()
        server.server_close()
    finally:
        shutil.rmtree(work, ignore_errors=True)
    failed = [c for c in checks if not c[1]]
    for name, ok, got, want in checks:
        if not ok:
            print(f"FAIL {name}: got {got!r}, expected {want!r}")
    print(f"{len(checks) - len(failed)} of {len(checks)} checks passed")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
