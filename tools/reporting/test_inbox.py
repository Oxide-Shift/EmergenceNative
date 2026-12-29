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
        # Day-by-day history and /v1/stats: every install counts once a day, minutes add up, the peak is the most at once.
        expect("stats without key", call("GET", "/v1/stats")[0], 401)
        before = call("GET", "/v1/stats", key=server.reader)[1]

        def summed(stats, field, game=None):
            return sum(((d["games"].get(game) or {}) if game else d).get(field) or 0 for d in stats["days"])
        base = int(inbox.time.time())
        p1, p2, p3 = device("gow2"), device("gow2"), device("gow3")
        for i, d in enumerate((p1, p2, p3, p1)):          # 400 s apart, so each check-in also notes who is playing
            inbox.checkin(db, d, now=base + 400 * (i + 1))

        def session(game, minutes):
            return dict(id=str(uuid.uuid4()), version="0.7.3", game=game, session={"minutes_played": minutes},
                        minutes=[], worst=[], missing=[], shaders=dict(pipelines="", pipeline_count=0, shader_hashes=[]))
        expect("session summary accepted", call("POST", "/v1/sessions", session("gow2", 30))[0], 201)
        inbox.accept_session(db, session("gow2", 90))
        again = session("gow3", 60)
        inbox.accept_session(db, again)
        inbox.accept_session(db, again)                    # a retry must not count twice
        after = call("GET", "/v1/stats", key=server.reader)[1]
        slept = session("gowj", 600)                       # ten hours on the clock, of which the device slept 100 minutes
        slept["session"]["suspends"] = 2                   # in the four hours the rows describe: 240 - 100 = 140 minutes
        slept["minutes"] = [dict(suspend_at_s=30, suspended_ms=100 * 60000)]
        expect("stats: time asleep is not play", inbox._minutes(slept), 140.0)
        expect("stats: the day played is taken", inbox._played_day(dict(session=dict(day_utc=inbox._day(base - 2 * 86400))), base), inbox._day(base - 2 * 86400))
        expect("stats: a day ahead is not", inbox._played_day(dict(session=dict(day_utc=inbox._day(base + 3 * 86400))), base), inbox._day(base))
        expect("stats: nor one too far back or not a date", [inbox._played_day(dict(session=dict(day_utc=d)), base) for d in (inbox._day(base - 40 * 86400), "2026-13-45", 7)], [inbox._day(base)] * 3)
        dated = session("gow1", 5)
        dated["session"]["day_utc"] = inbox._day(base - 86400)
        expect("stats: a summary with the day is accepted", call("POST", "/v1/sessions", dated)[0], 201)
        expect("stats: a launcher's own sum is taken", inbox._minutes(dict(session=dict(minutes_played=600, minutes_active=75))), 75.0)
        expect("stats: hours added", round(after["playtime"]["all_time"]["hours"] - before["playtime"]["all_time"]["hours"], 1), 3.0)
        expect("stats: sessions added", after["playtime"]["all_time"]["sessions"] - before["playtime"]["all_time"]["sessions"], 3)
        expect("stats: gow2 hours", round(after["games"]["gow2"]["playtime"]["all_time"]["hours"]
                                           - before["games"]["gow2"]["playtime"]["all_time"]["hours"], 1), 2.0)
        expect("stats: an install that played twice counts once", summed(after, "played") - summed(before, "played"), 3)
        expect("stats: opened", summed(after, "opened") - summed(before, "opened"), 3)
        expect("stats: new installs", summed(after, "new") - summed(before, "new"), 3)
        expect("stats: gow2 players", summed(after, "played", "gow2") - summed(before, "played", "gow2"), 2)
        expect("stats: gow2 peak is two at once", max((d["games"].get("gow2") or {}).get("peak_playing") or 0 for d in after["days"]), 2)
        expect("stats: an average was noted", any((d.get("avg_playing") or 0) > 0 for d in after["days"]), True)
        expect("stats: played in 24 h", after["players"]["played_24h"] - before["players"]["played_24h"], 3)
        # Play time from check-ins: the stretch since the install's previous playing check-in; a long silence starts a session.
        q, t0 = device("gowj"), base + 5000
        for at in (t0, t0 + 300, t0 + 330, t0 + 600, t0 + 2000):    # 330: an extra check-in must not add a flat amount
            inbox.checkin(db, q, now=at)
        common = call("GET", "/v1/stats", key=server.reader)[1]
        expect("common: ten minutes from check-ins", round(common["playtime"]["minutes"]["all"] - after["playtime"]["minutes"]["all"], 1), 10.0)
        expect("common: two sittings", common["games"]["gowj"]["playtime"]["sessions"]["all"], 2)
        expect("common: reported minutes kept apart", common["playtime"]["minutes_reported"]["all"], round(after["playtime"]["all_time"]["hours"] * 60 + 5, 1))   # + the dated five-minute summary
        expect("common: sample minutes", common["sample_minutes"], 5)
        expect("common: all-time peak", common["players"]["peak"]["playing"] >= 2 and common["players"]["peak"]["at"].endswith(":00Z"), True)
        expect("common: opened and played windows", sorted(common["players"]["played"]) + sorted(common["players"]["opened"]), ["d1", "d30", "d7"] * 2)
        expect("common: hours listed newest first", [h["hour"] for h in common["hours"]], sorted((h["hour"] for h in common["hours"]), reverse=True))
        expect("common: an hour has the play in it", any(h["minutes"] > 0 and h["playing_max"] > 0 for h in common["games"]["gowj"]["hours"]), True)
        with closing(inbox.sqlite3.connect(db)) as c, c:
            night = 1800000000 - 1800000000 % 86400            # a UTC midnight
            inbox._play(c, night - 120, night + 180, "gow1")
            got = dict(c.execute("SELECT day, seconds FROM days WHERE game='gow1' AND day IN (?,?)", (inbox._day(night - 1), inbox._day(night))).fetchall())
            expect("common: a stretch across midnight is split", [got.get(inbox._day(night - 1)), got.get(inbox._day(night))], [120, 180])
        with closing(inbox.sqlite3.connect(db)) as c:
            expect("stats: no ids in the kept counts", [r[1] for r in c.execute("PRAGMA table_info(days)") if r[1] == "id"], [])
        # The feedback form.
        form = dict(id=str(uuid.uuid4()), version="0.7.5", at=1798400000, public=True, overall=5, setup=4, run=3, trouble=["slowdowns"],
                    next=["online", "series"], modes=["horde"], note="Gr\u00f6\u00dfe\nzwei Zeilen", minutes=dict(gow2=310), facts=dict(maker="AYN", android=33, driver=None))
        expect("feedback: accepted", call("POST", "/v1/feedback", form)[0], 201)
        expect("feedback: a retry is fine", call("POST", "/v1/feedback", form)[0], 201)
        expect("feedback: skipped ratings", call("POST", "/v1/feedback", dict(form, id=str(uuid.uuid4()), overall=None, setup=None, run=None, public=False))[0], 201)
        bad = [dict(form, overall=6), dict(form, overall=True), dict(form, public=1), dict(form, next=["online", "fps", "series"]), dict(form, next=["online", "online"]),
               dict(form, trouble=["nonsense"]), dict(form, modes="horde"), dict(form, note="x" * 2001), dict(form, note="\x07"), dict(form, minutes=dict(gow9=1)),
               dict(form, minutes=dict(gow1=-1)), dict(form, extra=1), {k: v for k, v in form.items() if k != "public"}, dict(form, trouble=[["x"]]),
               dict(form, overall=None, setup=None, run=None, next=[], note="  ")]
        for i, r in enumerate(bad):
            try:
                inbox.validate_feedback(dict(r, id=str(uuid.uuid4()))); got = "accepted"
            except (ValueError, KeyError, TypeError):
                got = "refused"
            expect(f"feedback: bad form {i}", got, "refused")
        expect("feedback: private without the key", call("GET", "/v1/feedback")[0], 401)
        rows = call("GET", "/v1/feedback", key=server.reader)[1]
        expect("feedback: read back once each", [len(rows), sorted(r["public"] for r in rows), any(r["note"] == form["note"] for r in rows)], [2, [False, True], True])
        expect("feedback: times in ISO", [rows[0]["at"], len(rows[0]["received_utc"]), rows[0]["received_utc"][-1]], ["2026-12-27T19:33:20Z", 20, "Z"])
        expect("feedback: since a later time", call("GET", "/v1/feedback?since=2099-01-01T00:00:00Z", key=server.reader)[1], [])
        expect("feedback: since includes its own second", len(call("GET", "/v1/feedback?since=" + rows[-1]["received_utc"], key=server.reader)[1]), 2)
        with closing(inbox.sqlite3.connect(db)) as c, c:
            c.execute("INSERT INTO feedback_tests VALUES (?)", (form["id"],))
        expect("feedback: our own tests are marked", {r["id"] == form["id"]: r["test"] for r in call("GET", "/v1/feedback", key=server.reader)[1]}, {True: True, False: False})
        expect("feedback: limit", len(call("GET", "/v1/feedback?limit=1", key=server.reader)[1]), 1)
        expect("feedback: bad filters", [call("GET", "/v1/feedback?" + q, key=server.reader)[0] for q in ("limit=0", "limit=x", "since=yesterday", "since=2026-13-45T00:00:00Z", "id=1")], [400] * 5)
        old = inbox.time.time() - 91 * 86400
        inbox.accept(db, dict(crash, id=str(uuid.uuid4())), now=int(old))
        inbox.checkin(db, device(), now=int(inbox.time.time() - 181 * 86400))
        inbox.accept(db, dict(crash, id=str(uuid.uuid4())))
        inbox.checkin(db, device())
        with closing(inbox.sqlite3.connect(db)) as c:
            expect("old reports pruned", c.execute("SELECT count(*) FROM crashes").fetchone()[0], 3)
            expect("old installs pruned", c.execute("SELECT count(*) FROM devices").fetchone()[0], 8)   # 4 + the four of the history tests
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
