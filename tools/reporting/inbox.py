#!/usr/bin/env python3
"""Emergence Native private HTTPS report inbox (standard library only).

Three kinds of record, every one tagged with the game it concerns (gow1, gow2, gow3, gowj) or "shell" for
the mother app itself:

  POST /v1/checkin          anonymous player count: one row per install, no maker or model   (kept 180 days)
  POST /v1/crashes          a crash report the player chose to send                          (kept 90 days)
  POST /v1/setup-failures   a failed game setup the player chose to send                     (kept 90 days)
  POST /v1/player-reports   a problem the player reported (Report a problem: their note, the kind,
                            device, settings, sound, power, shader counts, the last session
                            summary and gzip+base64 logs), or the attachments of a crash report
                            they chose to send (kind "crash", crash_id set)                    (kept 90 days)
  POST /v1/feedback         ratings and ideas the player chose to send, with whether we may quote them (kept 2 years)
  POST /v1/sessions         a performance summary of one play session, sent automatically
                            unless the player turned it off: per-minute numbers, the worst
                            moments, map file names, missing shader hash pairs               (kept 180 days)

Reading needs the private reader key (Authorization: Bearer ...). The read routes keep the paths and row
shapes of the FightNight3OGX inbox, with a "game" column added, so the same tools can read both:

  GET /v1/devices   /v1/digest   /v1/import-digest   /v1/crashes   /v2/imports
  GET /v1/player-reports            the last 90 days, newest first, without the log files
  GET /v1/player-reports?id=UUID    one report in full, files included (base64 of gzip)
  GET /v1/stats     players and play time: now, the last 24 h / 7 / 30 days, all time, and one row per day
GET /v1/feedback  the players' ratings and ideas, newest first; ?since=2026-12-27T18:04:11Z&limit=500
GET /v1/health    public, no body

No address is logged or stored. Run:  inbox.py serve | digest | snapshot   [--database FILE] [--port N]
"""
import argparse
import calendar
import hmac
import json
import os
import re
import secrets
import sqlite3
import ssl
import threading
import time
import uuid
from contextlib import closing
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from socketserver import ThreadingMixIn
from urllib.parse import parse_qs, urlsplit

DB = Path("/var/lib/emergence-reports/reports.sqlite3")
PORT = 18444
HEADER = "X-Emergence-Inbox"
GAMES = ("gow1", "gow2", "gow3", "gowj")
COMPONENTS = ("shell", "game", "lower", "overlay")
DEVICE_TYPES = ("thor", "duo", "handheld", "phone", "tablet", "other")
# Languages the app or a game can be set to (Games.LANGUAGES in the app). A fixed list, so nothing free-form is stored.
LANGUAGES = ("en", "es", "pt", "fr", "de", "it", "pl", "ru", "ja", "ko", "zh")
REPORT_KEEP_DAYS = 90
CHECKIN_KEEP_DAYS = 180
NOW_SECONDS = 12 * 60          # apps check in every 5 minutes from 2026-12-04; older builds every 10, so this
                               # stays at 12 minutes until those are gone (then 7 * 60)
MAX_DEVICES = 200000
# Day-by-day history (added 2026-12-26). A day is a UTC day. Which installs were seen on a day is kept only as
# long as it takes to count them once; the counts themselves hold no ids and are kept for good.
DAY_IDS_KEEP_DAYS = 3
SAMPLE_SECONDS = 300           # how often the number playing at once is noted, at the earliest
SAMPLE_GAP_MAX = 900           # a longer silence than this counts as nobody playing
HOURS_KEEP_DAYS = 9            # the hour-by-hour record: a week and a little
MAX_REPORTS = 50000
# Setup failure codes the app may send. Readers label them by position: -101 is the first.
SETUP_REASONS = {-101: "game app missing", -102: "no game files chosen", -103: "wrong title update",
                 -104: "game files incomplete", -105: "storage", -106: "file access",
                 -107: "engine and files do not match"}
VERSION = re.compile(r"[0-9]{1,3}(?:\.[0-9]{1,3}){1,2}(?:-[a-z0-9.]{1,20})?")
WORD = re.compile(r"[a-z][a-z0-9_]{0,31}")
PRINTABLE = re.compile(r"[\x20-\x7e]*")
# A chip or GPU name as the device itself reports it ("QTI SM8550", "Adreno (TM) 740"): plain signs only.
HARDWARE = re.compile(r"[A-Za-z0-9 ()._+-]{1,64}")


def _uuid(value):
    if not isinstance(value, str) or str(uuid.UUID(value, version=4)) != value:
        raise ValueError("id")


def _text(value, limit, name, pattern=PRINTABLE):
    if not isinstance(value, str) or len(value) > limit or not pattern.fullmatch(value):
        raise ValueError(name)


def _number(value, low, high, name):
    if type(value) is not int or not low <= value <= high:
        raise ValueError(name)


def _facts(value, name, keys=24):
    """A flat map of short technical facts: lower-case keys, values that are text, whole numbers, flags or null."""
    if not isinstance(value, dict) or len(value) > keys:
        raise ValueError(name)
    for key, item in value.items():
        _text(key, 32, name, WORD)
        if item is None or type(item) is bool:
            continue
        if type(item) is int:
            _number(item, -2**53, 2**53, name)
        else:
            _text(item, 160, name)


def validate_checkin(r):
    # "language" (the language the app runs in) arrived later: builds before it send nothing and are still counted.
    # "soc" and "gpu" (the chip and its graphics chip, for the list of devices that run the games) later still.
    # "maker" and "model" (the device's own names) were added 2026-12-04 at the owner's request.
    if not isinstance(r, dict) or set(r) - {"language", "soc", "gpu", "maker", "model"} != {"id", "version", "version_code",
                                                             "android", "device", "displays", "playing", "game", "games"}:
        raise ValueError("schema")
    if "language" in r and r["language"] not in LANGUAGES:
        raise ValueError("language")
    for name in ("soc", "gpu", "maker", "model"):
        if name in r:
            _text(r[name], 64, name, HARDWARE)
    _uuid(r["id"])
    _text(r["version"], 32, "version", VERSION)
    _number(r["version_code"], 1, 2**31 - 1, "version_code")
    _number(r["android"], 30, 100, "android")
    _number(r["displays"], 1, 16, "displays")
    if r["device"] not in DEVICE_TYPES:
        raise ValueError("device")
    if type(r["playing"]) is not bool:
        raise ValueError("playing")
    if r["game"] is not None and r["game"] not in GAMES:
        raise ValueError("game")
    if r["playing"] != (r["game"] is not None):
        raise ValueError("playing without a game")
    if not isinstance(r["games"], list) or len(set(r["games"])) != len(r["games"]) or set(r["games"]) - set(GAMES):
        raise ValueError("games")


def validate_crash(r):
    if not isinstance(r, dict) or set(r) != {"id", "version", "android", "game", "component", "exit", "pc", "event",
                                              "renderer", "engine", "context", "details"}:
        raise ValueError("schema")
    _uuid(r["id"])
    _text(r["version"], 32, "version", VERSION)
    _number(r["android"], 30, 100, "android")
    if r["game"] not in GAMES + ("shell",) or r["component"] not in COMPONENTS:
        raise ValueError("game")
    if (r["game"] == "shell") != (r["component"] == "shell"):
        raise ValueError("component")
    _number(r["exit"], -255, 255, "exit")
    _text(r["pc"], 64, "pc")
    _text(r["event"], 64, "event")
    _text(r["renderer"], 40, "renderer")
    _text(r["engine"], 40, "engine")
    _facts(r["context"], "context")
    if not isinstance(r["details"], dict) or set(r["details"]) - {"device", "failure"}:
        raise ValueError("details")
    for section in r["details"].values():
        _facts(section, "details", 40)


def validate_setup(r):
    if not isinstance(r, dict) or set(r) != {"id", "version", "android", "game", "reason", "stage", "details"}:
        raise ValueError("schema")
    _uuid(r["id"])
    _text(r["version"], 32, "version", VERSION)
    _number(r["android"], 30, 100, "android")
    if r["game"] not in GAMES:
        raise ValueError("game")
    _number(r["reason"], -120, -101, "reason")  # same numbering as FightNight3OGX import failures; see SETUP_REASONS
    _text(r["stage"], 32, "stage", WORD)
    if not isinstance(r["details"], dict) or set(r["details"]) - {"device", "files"}:
        raise ValueError("details")
    for section in r["details"].values():
        _facts(section, "details", 40)


SESSION_KEEP_DAYS = 180
MAX_SESSIONS = 200000
SHADER_KEY = re.compile(r"[0-9A-F]{16}:[0-9A-F]{16}:[0-9]{1,2}")
SESSION_FACTS = {"minutes_played", "minutes_active", "day_utc", "startup_ms", "slow_frames", "device_lost", "set", "runtime", "graphics",
                 "test_options", "soc", "gpu", "ram_mib", "android", "cinematic_switches", "suspends",
                 "output_w", "output_h", "scale_x", "scale_y"}   # the last four since launcher 0.6.3
HASH = re.compile(r"[0-9A-F]{16}")
BASE64 = re.compile(r"[A-Za-z0-9+/]*={0,2}")


def validate_session(r):
    """A performance summary of one play session, sent automatically (the player can turn it off): numbers and
    short words only. Places are map file names; shaders are pairs of shader hashes with a topology number."""
    if not isinstance(r, dict) or set(r) != {"id", "version", "game", "session", "minutes", "worst", "missing", "shaders"}:
        raise ValueError("schema")
    _uuid(r["id"])
    _text(r["version"], 32, "version", VERSION)
    if r["game"] not in GAMES:
        raise ValueError("game")
    s = r["session"]
    if not isinstance(s, dict) or set(s) - SESSION_FACTS:
        raise ValueError("session")
    _facts(s, "session")
    for name in ("soc", "gpu"):
        if name in s and s[name] != "":
            _text(s[name], 64, name, HARDWARE)
    if not isinstance(r["minutes"], list) or len(r["minutes"]) > 240:
        raise ValueError("minutes")
    for m in r["minutes"]:
        if not isinstance(m, dict) or len(m) > 48:   # 16 until launcher 0.6.3 added the ms_<part> sums and the device facts
            raise ValueError("minute")
        for key, item in m.items():
            _text(key, 32, "minute", WORD)
            if key == "place":
                _text(item, 64, "place", HARDWARE)
            elif type(item) is int:
                _number(item, 0, 10**7, "minute")
            elif type(item) is float:
                if not 0 <= item <= 10**6:
                    raise ValueError("minute")
            else:
                raise ValueError("minute")
    if not isinstance(r["worst"], list) or len(r["worst"]) > 5:
        raise ValueError("worst")
    for w in r["worst"]:
        # "parts" since launcher 0.6.3: the ms of every timed part of that frame, not only the largest ("cause").
        if not isinstance(w, dict) or set(w) - {"parts"} != {"at_s", "ms", "draws", "passes", "cause", "place"}:
            raise ValueError("worst")
        if "parts" in w:
            if not isinstance(w["parts"], dict) or len(w["parts"]) > 48:
                raise ValueError("parts")
            for key, item in w["parts"].items():
                _text(key, 32, "parts", re.compile(r"[a-z_]{1,32}"))
                if type(item) is float:   # the draw stages (draw_<stage>) are estimates in tenths of a ms
                    if not 0 <= item <= 10**7:
                        raise ValueError("parts")
                else:
                    _number(item, 0, 10**7, "parts")
        for key in ("at_s", "ms", "draws", "passes"):
            _number(w[key], 0, 10**7, "worst")
        _text(w["cause"], 32, "cause", re.compile(r"[a-z_]{0,32}"))
        if w["place"] != "":
            _text(w["place"], 64, "place", HARDWARE)
    # Shader pairs the engine looked for and could not find (from the log).
    if not isinstance(r["missing"], list) or len(r["missing"]) > 400:
        raise ValueError("missing")
    for item in r["missing"]:
        _text(item, 40, "missing", SHADER_KEY)
    # New records from the device's shader store since the last report: combination records (two shader hashes
    # and render state, 68 bytes each, deflated and base64) and the hashes of new shaders. No shader code.
    s = r["shaders"]
    if not isinstance(s, dict) or set(s) != {"pipelines", "pipeline_count", "shader_hashes"}:
        raise ValueError("shaders")
    _text(s["pipelines"], 160000, "pipelines", BASE64)
    _number(s["pipeline_count"], 0, 1500, "pipeline_count")
    if not isinstance(s["shader_hashes"], list) or len(s["shader_hashes"]) > 2000:
        raise ValueError("shader_hashes")
    for item in s["shader_hashes"]:
        _text(item, 16, "shader_hashes", HASH)


PLAYER_KINDS = ("graphics", "sound", "performance", "crash", "controls", "other")
PLAYER_FACTS = ("device", "display", "app", "packs", "audio", "power", "storage", "shaders")
PLAYER_FILES = ("game_log", "previous_log", "launcher_log", "logcat", "trace")
MAX_PLAYER_REPORTS = 20000
PLAYER_BODY = 3 * 1024 * 1024


def validate_player_report(r):
    """Report a problem: the player's own note (any language, no control characters), the kind, technical facts as
    short flat maps, the last session's summary, and compressed logs. Logs are gzip then base64, at most 1.2 MB each."""
    if not isinstance(r, dict) or set(r) != {"id", "version", "game", "kind", "crash_id", "note", "at", "facts", "session", "files"}:
        raise ValueError("schema")
    _uuid(r["id"])
    _text(r["version"], 32, "version", VERSION)
    if r["game"] not in GAMES + ("shell",) or r["kind"] not in PLAYER_KINDS:
        raise ValueError("game")
    if r["crash_id"] is not None:
        _uuid(r["crash_id"])
    if not isinstance(r["note"], str) or len(r["note"]) > 2000 or re.search(r"[\x00-\x08\x0b-\x1f\x7f]", r["note"]):
        raise ValueError("note")
    _number(r["at"], 1_700_000_000, 4_000_000_000, "at")
    if not isinstance(r["facts"], dict) or set(r["facts"]) - set(PLAYER_FACTS):
        raise ValueError("facts")
    for section in r["facts"].values():
        _facts(section, "facts", 90)
    if r["session"] is not None:
        if not isinstance(r["session"], dict) or len(json.dumps(r["session"])) > 200_000:
            raise ValueError("session")
        validate_session(dict(r["session"], shaders={"pipelines": "", "pipeline_count": 0, "shader_hashes": []}))
    f = r["files"]
    if not isinstance(f, dict):
        raise ValueError("files")
    for key, item in f.items():
        if key in PLAYER_FILES:
            _text(item, 1_200_000, key, BASE64)
        elif key.endswith("_bytes") and key[:-6] in PLAYER_FILES:
            _number(item, 0, 50_000_000, key)
        elif key == "game_log_name":
            _text(item, 40, key, re.compile(r"[a-z0-9_]{1,30}\.log"))
        else:
            raise ValueError("files")


def accept_player_report(path, r, now=None):
    validate_player_report(r)
    now = int(time.time()) if now is None else now
    with closing(sqlite3.connect(path, timeout=3)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("DELETE FROM player_reports WHERE received < ?", (now - REPORT_KEEP_DAYS * 86400,))
        if db.execute("SELECT 1 FROM player_reports WHERE id=?", (r["id"],)).fetchone():
            return  # a retry of a report already received
        if db.execute("SELECT COUNT(*) FROM player_reports").fetchone()[0] >= MAX_PLAYER_REPORTS:
            raise OverflowError("inbox full")
        db.execute("INSERT INTO player_reports (id, received, version, game, kind, crash_id, body) VALUES (?,?,?,?,?,?,?)",
                   (r["id"], now, r["version"], r["game"], r["kind"], r["crash_id"], json.dumps(r, sort_keys=True)))


def player_report_rows(path, report_id=None, game=None, days=REPORT_KEEP_DAYS):
    """Newest first. Without an id the log files are left out (each row lists which files it has and their sizes)."""
    with _read(path) as db:
        rows = [dict(r) for r in db.execute("""
            SELECT datetime(received,'unixepoch') AS received_utc, body FROM player_reports
            WHERE received>=? AND (? IS NULL OR id=?) AND (? IS NULL OR game=?) ORDER BY received DESC LIMIT 300""",
            (int(time.time()) - days * 86400, report_id, report_id, game, game))]
    for row in rows:
        row.update(json.loads(row.pop("body")))
        if report_id is None:
            files = row.pop("files", {})
            row["files"] = {k: files.get(k + "_bytes", 0) for k in PLAYER_FILES if k in files}
    return rows


FEEDBACK_KEEP_DAYS = 730
MAX_FEEDBACK = 50000
FEEDBACK_TROUBLE = ("slowdowns", "picture", "crashes", "controls", "sound")
FEEDBACK_NEXT = ("online", "fps", "picture", "polish", "controls", "series")
FEEDBACK_MODES = ("horde", "coop", "versus")


def _choices(value, allowed, most, name):
    if not isinstance(value, list) or len(value) > most or len(set(value)) != len(value) or set(value) - set(allowed):
        raise ValueError(name)


def validate_feedback(r):
    """The feedback form: three ratings (1 to 5, or null when skipped), what got in the way, what should come next, the
    player's own words, whether we may quote them, and a few technical facts. The id is made for this one submission."""
    if not isinstance(r, dict) or set(r) != {"id", "version", "at", "public", "overall", "setup", "run", "trouble", "next", "modes",
                                             "note", "minutes", "facts"}:
        raise ValueError("schema")
    _uuid(r["id"])
    _text(r["version"], 32, "version", VERSION)
    _number(r["at"], 1_700_000_000, 4_000_000_000, "at")
    if type(r["public"]) is not bool:
        raise ValueError("public")
    for key in ("overall", "setup", "run"):
        if r[key] is not None:
            _number(r[key], 1, 5, key)
    _choices(r["trouble"], FEEDBACK_TROUBLE, 5, "trouble")
    _choices(r["next"], FEEDBACK_NEXT, 2, "next")
    _choices(r["modes"], FEEDBACK_MODES, 3, "modes")
    if not isinstance(r["note"], str) or len(r["note"]) > 2000 or re.search(r"[\x00-\x08\x0b-\x1f\x7f]", r["note"]):
        raise ValueError("note")
    if not isinstance(r["minutes"], dict) or set(r["minutes"]) - set(GAMES):
        raise ValueError("minutes")
    for value in r["minutes"].values():
        _number(value, 0, 10_000_000, "minutes")
    _facts(r["facts"], "facts")
    if not (r["overall"] or r["setup"] or r["run"] or r["next"] or r["note"].strip()):
        raise ValueError("empty")


def accept_feedback(path, r, now=None):
    validate_feedback(r)
    now = int(time.time()) if now is None else now
    with closing(sqlite3.connect(path, timeout=3)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("DELETE FROM feedback WHERE received < ?", (now - FEEDBACK_KEEP_DAYS * 86400,))
        if db.execute("SELECT 1 FROM feedback WHERE id=?", (r["id"],)).fetchone():
            return  # a retry of one already received
        if db.execute("SELECT COUNT(*) FROM feedback").fetchone()[0] >= MAX_FEEDBACK:
            raise OverflowError("inbox full")
        db.execute("INSERT INTO feedback (id, received, body) VALUES (?,?,?)", (r["id"], now, json.dumps(r, sort_keys=True)))


def _iso(seconds):
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(seconds))


def feedback_rows(path, since=None, limit=500):
    """Newest first. since ("2026-12-27T18:04:11Z"): that second and later, so the reader drops the ids it already has."""
    start = 0
    if since is not None:
        if not re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ", since):
            raise ValueError("since")
        start = calendar.timegm(time.strptime(since, "%Y-%m-%dT%H:%M:%SZ"))
    _number(limit, 1, 5000, "limit")
    with _read(path) as db:
        tests = {r[0] for r in db.execute("SELECT id FROM feedback_tests")}
        found = db.execute("SELECT received, body FROM feedback WHERE received>=? ORDER BY received DESC, id LIMIT ?", (start, limit)).fetchall()
    rows = []
    for received, body in found:
        row = json.loads(body)
        row.update(received_utc=_iso(received), at=_iso(row["at"]), test=row["id"] in tests)
        rows.append(row)
    return rows


def accept_session(path, r, now=None):
    validate_session(r)
    now = int(time.time()) if now is None else now
    with closing(sqlite3.connect(path, timeout=3)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("DELETE FROM sessions WHERE received < ?", (now - SESSION_KEEP_DAYS * 86400,))
        if db.execute("SELECT 1 FROM sessions WHERE id=?", (r["id"],)).fetchone():
            return  # a retry of a summary already received
        if db.execute("SELECT COUNT(*) FROM sessions").fetchone()[0] >= MAX_SESSIONS:
            raise OverflowError("inbox full")
        db.execute("INSERT INTO sessions (id, received, version, game, body) VALUES (?,?,?,?,?)",
                   (r["id"], now, r["version"], r["game"], json.dumps(r, sort_keys=True)))
        minutes, day = _minutes(r), _played_day(r, now)
        for game in ("", r["game"]):
            _bump(db, day, game, "sessions")
            _bump(db, day, game, "minutes", minutes)


def session_rows(path, game=None, days=14):
    with _read(path) as db:
        rows = [dict(r) for r in db.execute("""
            SELECT datetime(received,'unixepoch') AS received_utc, body FROM sessions
            WHERE received>=? AND (? IS NULL OR game=?) ORDER BY received DESC LIMIT 500""",
            (int(time.time()) - days * 86400, game, game))]
    for row in rows:
        row.update(json.loads(row.pop("body")))
    return rows


def initialize(db):
    db.execute("""CREATE TABLE IF NOT EXISTS sessions (
        id TEXT PRIMARY KEY, received INTEGER NOT NULL, version TEXT, game TEXT, body TEXT NOT NULL)""")
    db.execute("CREATE INDEX IF NOT EXISTS sessions_received ON sessions(received)")
    db.execute("""CREATE TABLE IF NOT EXISTS devices (
        id TEXT PRIMARY KEY, first_seen INTEGER NOT NULL, last_seen INTEGER NOT NULL, last_playing INTEGER,
        playing_game TEXT, version TEXT, version_code INTEGER, android INTEGER, device TEXT, displays INTEGER,
        games TEXT NOT NULL DEFAULT '')""")
    if "language" not in [c[1] for c in db.execute("PRAGMA table_info(devices)")]:
        db.execute("ALTER TABLE devices ADD COLUMN language TEXT")   # added later; older rows have none
    for column in ("soc", "gpu", "maker", "model"):
        if column not in [c[1] for c in db.execute("PRAGMA table_info(devices)")]:
            db.execute(f"ALTER TABLE devices ADD COLUMN {column} TEXT")
    db.execute("CREATE INDEX IF NOT EXISTS devices_last_seen ON devices(last_seen)")
    db.execute("""CREATE TABLE IF NOT EXISTS crashes (
        id TEXT PRIMARY KEY, received INTEGER NOT NULL, version TEXT, android INTEGER, game TEXT, component TEXT,
        exit INTEGER, pc TEXT, event TEXT, renderer TEXT, engine TEXT, context TEXT NOT NULL, details TEXT NOT NULL)""")
    db.execute("CREATE INDEX IF NOT EXISTS crashes_received ON crashes(received)")
    db.execute("""CREATE TABLE IF NOT EXISTS setup_failures (
        id TEXT PRIMARY KEY, received INTEGER NOT NULL, version TEXT, android INTEGER, game TEXT, reason INTEGER,
        stage TEXT, details TEXT NOT NULL)""")
    db.execute("CREATE INDEX IF NOT EXISTS setup_failures_received ON setup_failures(received)")
    db.execute("""CREATE TABLE IF NOT EXISTS player_reports (
        id TEXT PRIMARY KEY, received INTEGER NOT NULL, version TEXT, game TEXT, kind TEXT, crash_id TEXT, body TEXT NOT NULL)""")
    db.execute("CREATE INDEX IF NOT EXISTS player_reports_received ON player_reports(received)")
    db.execute("CREATE TABLE IF NOT EXISTS feedback (id TEXT PRIMARY KEY, received INTEGER NOT NULL, body TEXT NOT NULL)")
    db.execute("CREATE INDEX IF NOT EXISTS feedback_received ON feedback(received)")
    # Our own test forms, marked by hand on the server: they are listed with "test": true and counted by nobody.
    db.execute("CREATE TABLE IF NOT EXISTS feedback_tests (id TEXT PRIMARY KEY) WITHOUT ROWID")
    # One row per day and game ('' = all games together): counts only.
    db.execute("""CREATE TABLE IF NOT EXISTS days (
        day TEXT NOT NULL, game TEXT NOT NULL, opened INTEGER NOT NULL DEFAULT 0, played INTEGER NOT NULL DEFAULT 0,
        new INTEGER NOT NULL DEFAULT 0, peak_playing INTEGER NOT NULL DEFAULT 0, peak_hour INTEGER,
        playing_seconds INTEGER NOT NULL DEFAULT 0, minutes REAL NOT NULL DEFAULT 0, sessions INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY (day, game)) WITHOUT ROWID""")
    db.execute("""CREATE TABLE IF NOT EXISTS day_ids (
        day TEXT NOT NULL, game TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL,
        PRIMARY KEY (day, game, kind, id)) WITHOUT ROWID""")
    db.execute("CREATE TABLE IF NOT EXISTS meta (name TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID")
    # Play time from check-ins (seconds between an install's playing check-ins) and sessions begun, per day; and the
    # same with the readings of who is playing, per hour.
    for column in ("seconds", "starts"):
        if column not in [c[1] for c in db.execute("PRAGMA table_info(days)")]:
            db.execute(f"ALTER TABLE days ADD COLUMN {column} INTEGER NOT NULL DEFAULT 0")
    db.execute("""CREATE TABLE IF NOT EXISTS hours (
        hour TEXT NOT NULL, game TEXT NOT NULL, playing_max INTEGER NOT NULL DEFAULT 0,
        playing_seconds INTEGER NOT NULL DEFAULT 0, seconds INTEGER NOT NULL DEFAULT 0, starts INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY (hour, game)) WITHOUT ROWID""")
    if not db.execute("SELECT 1 FROM meta WHERE name='minutes_since'").fetchone():
        db.execute("INSERT INTO meta (name, value) VALUES ('minutes_since', ?)", (str(int(time.time())),))
    if not db.execute("SELECT 1 FROM meta WHERE name='history_since'").fetchone():
        # First start with history: play time and new installs can be rebuilt from what is still kept (sessions and
        # installs, 180 days); who opened or played on which past day cannot, so those counts begin today.
        for received, game, body in db.execute("SELECT received, game, body FROM sessions").fetchall():
            try:
                minutes = _minutes(json.loads(body))
            except ValueError:
                minutes = 0.0
            for g in ("", game):
                _bump(db, _day(received), g, "sessions")
                _bump(db, _day(received), g, "minutes", minutes)
        for (first_seen,) in db.execute("SELECT first_seen FROM devices").fetchall():
            _bump(db, _day(first_seen), "", "new")
        db.execute("INSERT INTO meta (name, value) VALUES ('history_since', ?)", (_day(int(time.time())),))


def _day(seconds):
    return time.strftime("%Y-%m-%d", time.gmtime(seconds))


def _played_day(r, now):
    """The UTC day a summary's play belongs to: the day the app says the session began (day_utc), when that is a
    real date at most 30 days back and not ahead; otherwise the day the summary arrived."""
    day = (r.get("session") or {}).get("day_utc")
    try:
        if type(day) is str and len(day) == 10 and time.strftime("%Y-%m-%d", time.strptime(day, "%Y-%m-%d")) == day \
                and _day(now - 30 * 86400) <= day <= _day(now):
            return day
    except ValueError:
        pass
    return _day(now)


def _minutes(r):
    """Minutes of play in a session summary. minutes_played is the clock time from the game's first log line to its
    last, so a device that slept with the game open adds hours: the time away is taken off (each minute row says how
    long a suspend that began in it lasted). The rows describe the first four hours only, so a longer session that had
    suspends counts as four hours less its time away. A launcher that sends minutes_active has done this sum itself.
    Anything that is not a sane number counts as none."""
    s = r.get("session") or {}
    m = s.get("minutes_active")
    if type(m) not in (int, float):
        m = s.get("minutes_played")
        if type(m) not in (int, float):
            return 0.0
        if m > 240 and s.get("suspends"):
            m = 240
        m -= sum(row["suspended_ms"] for row in r.get("minutes") or []
                 if isinstance(row, dict) and type(row.get("suspended_ms")) is int) / 60000
    return float(min(max(m, 0), 24 * 60))


def _hour(seconds):
    return time.strftime("%Y-%m-%dT%H", time.gmtime(seconds))


def _play(db, start, end, game):
    """Books the seconds from start to end as play, to the hours and days they fall in (a stretch across midnight
    is split), for the game and for all games together."""
    while start < end:
        stop = min(end, (start // 3600 + 1) * 3600)
        for g in ("", game):
            _bump(db, _day(start), g, "seconds", stop - start)
            db.execute("INSERT INTO hours (hour, game) VALUES (?,?) ON CONFLICT(hour, game) DO NOTHING", (_hour(start), g))
            db.execute("UPDATE hours SET seconds=seconds+? WHERE hour=? AND game=?", (stop - start, _hour(start), g))
        start = stop


def _bump(db, day, game, column, amount=1):
    assert column in ("opened", "played", "new", "minutes", "sessions", "seconds", "starts")
    db.execute("INSERT INTO days (day, game) VALUES (?,?) ON CONFLICT(day, game) DO NOTHING", (day, game))
    db.execute(f"UPDATE days SET {column}={column}+? WHERE day=? AND game=?", (amount, day, game))


def _first(db, day, game, kind, install):
    """True the first time this install is seen doing this (o = opened the app, p = had a game running) on this day."""
    return db.execute("INSERT INTO day_ids (day, game, kind, id) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",
                      (day, game, kind, install)).rowcount == 1


def _sample(db, now):
    """Notes how many installs are playing at this moment, overall and per game: the day's peak with its hour, and
    the player-seconds that give the day's average. Runs inside a check-in, at most every SAMPLE_SECONDS."""
    last = db.execute("SELECT value FROM meta WHERE name='sampled'").fetchone()
    last = int(last[0]) if last else 0
    if now - last < SAMPLE_SECONDS:
        return
    db.execute("INSERT INTO meta (name, value) VALUES ('sampled', ?) ON CONFLICT(name) DO UPDATE SET value=excluded.value", (str(now),))
    span = min(now - last, SAMPLE_GAP_MAX) if last else SAMPLE_SECONDS
    playing = dict(db.execute("SELECT playing_game, count(*) FROM devices WHERE last_playing>=? AND playing_game IS NOT NULL "
                              "GROUP BY playing_game", (now - NOW_SECONDS,)).fetchall())
    playing[""] = sum(playing.values())
    day, hour = _day(now), time.gmtime(now).tm_hour
    for game in ("",) + GAMES:
        n = playing.get(game, 0)
        db.execute("INSERT INTO days (day, game) VALUES (?,?) ON CONFLICT(day, game) DO NOTHING", (day, game))
        db.execute("""UPDATE days SET playing_seconds=playing_seconds+?, peak_hour=CASE WHEN ?>peak_playing THEN ? ELSE peak_hour END,
                      peak_playing=max(peak_playing, ?) WHERE day=? AND game=?""", (n * span, n, hour, n, day, game))
        db.execute("INSERT INTO hours (hour, game) VALUES (?,?) ON CONFLICT(hour, game) DO NOTHING", (_hour(now), game))
        db.execute("UPDATE hours SET playing_seconds=playing_seconds+?, playing_max=max(playing_max, ?) WHERE hour=? AND game=?",
                   (n * span, n, _hour(now), game))
    db.execute("DELETE FROM hours WHERE hour < ?", (_hour(now - HOURS_KEEP_DAYS * 86400),))


def tick(path, every=60):
    """The service's own clock for the readings, so the peak and the average do not depend on a check-in arriving."""
    while True:
        time.sleep(every)
        try:
            with closing(sqlite3.connect(path, timeout=3)) as db, db:
                db.execute("BEGIN IMMEDIATE")
                _sample(db, int(time.time()))
        except sqlite3.Error:
            pass


def checkin(path, r, now=None):
    validate_checkin(r)
    now = int(time.time()) if now is None else now
    row = dict(id=r["id"], now=now, playing=now if r["playing"] else None, game=r["game"], version=r["version"],
               version_code=r["version_code"], android=r["android"], device=r["device"], displays=r["displays"],
               games=",".join(g for g in GAMES if g in r["games"]), language=r.get("language"), soc=r.get("soc"), gpu=r.get("gpu"),
               maker=r.get("maker"), model=r.get("model"))
    with closing(sqlite3.connect(path, timeout=3)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        db.execute("DELETE FROM devices WHERE last_seen < ?", (now - CHECKIN_KEEP_DAYS * 86400,))
        known = db.execute("SELECT last_playing, playing_game FROM devices WHERE id=?", (r["id"],)).fetchone()
        if not known and db.execute("SELECT COUNT(*) FROM devices").fetchone()[0] >= MAX_DEVICES:
            raise OverflowError("device table full")
        db.execute("""INSERT INTO devices (id,first_seen,last_seen,last_playing,playing_game,version,version_code,
                android,device,displays,games,language,soc,gpu,maker,model)
            VALUES (:id,:now,:now,:playing,:game,:version,:version_code,:android,:device,:displays,:games,:language,
                    :soc,:gpu,:maker,:model)
            ON CONFLICT(id) DO UPDATE SET last_seen=:now, last_playing=coalesce(:playing,last_playing),
              playing_game=coalesce(:game,playing_game), version=:version, version_code=:version_code,
              android=:android, device=:device, displays=:displays, games=:games,
              language=coalesce(:language,language), soc=coalesce(:soc,soc), gpu=coalesce(:gpu,gpu),
              maker=coalesce(:maker,maker), model=coalesce(:model,model)""", row)
        day = _day(now)
        db.execute("DELETE FROM day_ids WHERE day < ?", (_day(now - DAY_IDS_KEEP_DAYS * 86400),))
        if not known:
            _bump(db, day, "", "new")
        if _first(db, day, "", "o", r["id"]):
            _bump(db, day, "", "opened")
        if r["playing"]:
            for game in ("", r["game"]):
                if _first(db, day, game, "p", r["id"]):
                    _bump(db, day, game, "played")
            # Play time: the stretch since this install's previous playing check-in, when that was recent enough to be
            # the same sitting. There are extra check-ins (soon after a game starts, when the app comes to the front),
            # so a flat amount per check-in would count too much. A longer silence, or another game, begins a session.
            before = known[0] if known else None
            if before is not None and 0 <= now - before <= NOW_SECONDS and known[1] == r["game"]:
                _play(db, before, now, r["game"])
            else:
                for game in ("", r["game"]):
                    _bump(db, day, game, "starts")
                    db.execute("INSERT INTO hours (hour, game) VALUES (?,?) ON CONFLICT(hour, game) DO NOTHING", (_hour(now), game))
                    db.execute("UPDATE hours SET starts=starts+1 WHERE hour=? AND game=?", (_hour(now), game))
        _sample(db, now)


def accept(path, r, setup=False, now=None):
    (validate_setup if setup else validate_crash)(r)
    table = "setup_failures" if setup else "crashes"
    now = int(time.time()) if now is None else now
    row = {k: (json.dumps(v, sort_keys=True) if k in ("context", "details") else v) for k, v in r.items()}
    with closing(sqlite3.connect(path, timeout=3)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        for name in ("crashes", "setup_failures"):
            db.execute(f"DELETE FROM {name} WHERE received < ?", (now - REPORT_KEEP_DAYS * 86400,))
        if db.execute(f"SELECT 1 FROM {table} WHERE id=?", (r["id"],)).fetchone():
            match = " AND ".join(f"{k} IS :{k}" for k in sorted(row))
            if not db.execute(f"SELECT 1 FROM {table} WHERE {match}", row).fetchone():
                raise ValueError("different report for existing id")
            return  # a retry of a report already received
        if db.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] >= MAX_REPORTS:
            raise OverflowError("inbox full")
        fields = sorted(row)
        db.execute(f"INSERT INTO {table} (received,{','.join(fields)}) VALUES (:received,{','.join(':' + k for k in fields)})",
                   dict(row, received=now))


def _read(path):
    db = sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)
    db.row_factory = sqlite3.Row
    return closing(db)


def device_rows(path, now=None):
    """Unique installs: ever (kept 180 days), active in 30/7/1 days, open now, playing now; overall, per app
    version, per device type and per game (installs that have the game set up; playing = playing that game)."""
    now = int(time.time()) if now is None else now
    w = dict(d30=now - 30 * 86400, d7=now - 7 * 86400, d1=now - 86400, now=now - NOW_SECONDS)
    counts = """count(*) AS ever, coalesce(sum(last_seen>=:d30),0) AS active_30d, coalesce(sum(last_seen>=:d7),0) AS active_7d,
        coalesce(sum(last_seen>=:d1),0) AS active_24h, coalesce(sum(last_seen>=:now),0) AS open_now,
        coalesce(sum({playing}),0) AS playing_now, coalesce(sum(first_seen>=:d7),0) AS new_7d"""
    anyone = counts.format(playing="coalesce(last_playing,0)>=:now")
    with _read(path) as db:
        rows = [dict(r) for r in db.execute(f"SELECT 'all' AS grouping, 'all' AS name, {anyone} FROM devices", w)]
        for column in ("version", "device"):
            rows += [dict(r) for r in db.execute(
                f"SELECT '{column}' AS grouping, {column} AS name, {anyone} FROM devices WHERE last_seen>=:d30 "
                f"GROUP BY {column} ORDER BY active_30d DESC, name", w)]
        # Which language people run the app in; installs from builds that did not say are left out, not guessed.
        rows += [dict(r) for r in db.execute(
            f"SELECT 'language' AS grouping, language AS name, {anyone} FROM devices WHERE last_seen>=:d30 "
            f"AND language IS NOT NULL GROUP BY language ORDER BY active_30d DESC, name", w)]
        # Which devices by name (maker and model, from 2026-12-04), then which chips and GPUs; the same rule, nothing
        # guessed for installs that did not say.
        rows += [dict(r) for r in db.execute(
            f"SELECT 'model' AS grouping, maker || ' ' || model AS name, {anyone} FROM devices WHERE last_seen>=:d30 "
            f"AND model IS NOT NULL GROUP BY maker, model ORDER BY active_30d DESC, name", w)]
        for column in ("gpu", "soc"):
            rows += [dict(r) for r in db.execute(
                f"SELECT '{column}' AS grouping, {column} AS name, {anyone} FROM devices WHERE last_seen>=:d30 "
                f"AND {column} IS NOT NULL GROUP BY {column} ORDER BY active_30d DESC, name", w)]
        for game in GAMES:
            this = counts.format(playing="coalesce(last_playing,0)>=:now AND playing_game=:game")
            rows += [dict(r) for r in db.execute(
                f"SELECT 'game' AS grouping, :game AS name, {this} FROM devices WHERE instr(','||games||',', ','||:game||',')>0",
                dict(w, game=game))]
        # Who is playing what, on what (added 2026-12-04): one row per game and device type, per game and GPU, and
        # per game and chip, among installs that played that game in the last 30 days. playing_now is the live
        # count; active_24h / active_7d here mean "played this game on this kind of device" in that window
        # (last_playing, not last_seen). Name is "<game> / <device type, GPU or chip>".
        played = """count(*) AS ever, coalesce(sum(last_playing>=:d30),0) AS active_30d,
            coalesce(sum(last_playing>=:d7),0) AS active_7d, coalesce(sum(last_playing>=:d1),0) AS active_24h,
            coalesce(sum(last_seen>=:now),0) AS open_now, coalesce(sum(last_playing>=:now),0) AS playing_now,
            coalesce(sum(first_seen>=:d7),0) AS new_7d"""
        for column, grouping in (("device", "playing_device"), ("gpu", "playing_gpu"), ("soc", "playing_soc"),
                                 ("maker || ' ' || model", "playing_model")):
            rows += [dict(r) for r in db.execute(
                f"SELECT '{grouping}' AS grouping, playing_game || ' / ' || {column} AS name, {played} FROM devices "
                f"WHERE playing_game IS NOT NULL AND {column} IS NOT NULL AND last_playing>=:d30 "
                f"GROUP BY playing_game, {column} ORDER BY playing_now DESC, active_24h DESC, name", w)]
        return rows


def stats_rows(path, now=None, days=400):
    """Players and play time. "Unique" is distinct anonymous installs. Days are UTC days, newest first.
    opened = had the app open; played = had a game running. Per-day opened, played, peak and average exist from
    history_since on (null before it); minutes, sessions and new installs go back as far as the inbox's own records."""
    now = int(time.time()) if now is None else now
    w = dict(d30=now - 30 * 86400, d7=now - 7 * 86400, d1=now - 86400, now=now - NOW_SECONDS)
    today = _day(now)

    def playtime(rows):
        minutes, sessions = sum(r["minutes"] for r in rows), sum(r["sessions"] for r in rows)
        return dict(hours=round(minutes / 60, 1), sessions=sessions, avg_session_minutes=round(minutes / sessions, 1) if sessions else None)

    with _read(path) as db:
        since = db.execute("SELECT value FROM meta WHERE name='history_since'").fetchone()
        since = since[0] if since else today
        every = [dict(r) for r in db.execute("SELECT * FROM days ORDER BY day DESC, game")]
        people = """count(*) AS installs, coalesce(sum(last_seen>=:d1),0) AS opened_24h, coalesce(sum(last_seen>=:d7),0) AS opened_7d,
            coalesce(sum(last_seen>=:d30),0) AS opened_30d, coalesce(sum(last_seen>=:now),0) AS open_now"""
        played = """coalesce(sum(last_playing>=:d1),0) AS played_24h, coalesce(sum(last_playing>=:d7),0) AS played_7d,
            coalesce(sum(last_playing>=:d30),0) AS played_30d, coalesce(sum(last_playing>=:now),0) AS playing_now"""
        overall = dict(db.execute(f"SELECT {people}, {played} FROM devices", w).fetchone())
        per_game = {}
        for g in GAMES:   # by the game an install played last, as in /v1/devices
            per_game[g] = dict(db.execute(f"SELECT {played} FROM devices WHERE playing_game=:g", dict(w, g=g)).fetchone())
        hourly = [dict(r) for r in db.execute("SELECT * FROM hours WHERE hour>=? ORDER BY hour DESC, game", (_hour(now - 167 * 3600),))]
        minutes_since = db.execute("SELECT value FROM meta WHERE name='minutes_since'").fetchone()
        minutes_since = int(minutes_since[0]) if minutes_since else now

    def window(game, first_day=None):
        return [r for r in every if r["game"] == game and (first_day is None or r["day"] >= first_day)]

    def time_block(game):
        return dict(all_time=playtime(window(game)), last_30d=playtime(window(game, _day(now - 29 * 86400))),
                    last_7d=playtime(window(game, _day(now - 6 * 86400))))

    def day_row(r):
        counted = r["day"] >= since
        seconds = (now - calendar.timegm(time.strptime(today, "%Y-%m-%d"))) if r["day"] == today else 86400
        out = dict(played=r["played"] if counted else None, peak_playing=r["peak_playing"] if counted else None,
                   peak_hour=r["peak_hour"] if counted else None,
                   avg_playing=round(r["playing_seconds"] / max(seconds, 1), 2) if counted else None,
                   minutes=round(r["minutes"], 1), sessions=r["sessions"])
        if r["game"] == "":
            out.update(opened=r["opened"] if counted else None, new=r["new"])
        # The common shape (2026-12-26): "minutes" and "sessions" are from check-ins and cover every counted player;
        # what the session summaries of sharing players add up to moves to minutes_reported / sessions_reported.
        out.update(minutes_reported=out["minutes"], sessions_reported=out["sessions"],
                   minutes=round(r["seconds"] / 60, 1) if counted else None, sessions=r["starts"] if counted else None)
        return out

    by_day = {}
    for r in every:
        by_day.setdefault(r["day"], {})[r["game"]] = day_row(r)
    listed = []
    for day in sorted(by_day, reverse=True)[:days]:
        row = dict(day=day, partial=day == today or day == since, **by_day[day].get("", day_row(dict(
            day=day, game="", opened=0, played=0, new=0, peak_playing=0, peak_hour=None, playing_seconds=0, minutes=0.0, sessions=0,
            seconds=0, starts=0))))
        row["games"] = {g: by_day[day][g] for g in GAMES if g in by_day[day]}
        listed.append(row)
    overall["installs_all_time"] = sum(r["new"] for r in window(""))

    # ── The common shape, beside the first one: counts only ──
    def spans(game, column, scale=1):
        """d1 and d7 are rolling (from the hours), d30 and all are whole UTC days including today."""
        hrs = [h for h in hourly if h["game"] == game]
        d1 = sum(h[column] for h in hrs if h["hour"] >= _hour(now - 23 * 3600))
        d7 = sum(h[column] for h in hrs)
        day_column = {"seconds": "seconds", "starts": "starts"}[column]
        d30 = sum(r[day_column] for r in window(game, _day(now - 29 * 86400)))
        total = sum(r[day_column] for r in window(game))
        return {k: round(v / scale, 1) if scale != 1 else v for k, v in (("d1", d1), ("d7", d7), ("d30", d30), ("all", total))}

    def reported(game, column):
        out = {"d7": sum(r[column] for r in window(game, _day(now - 6 * 86400))),
               "d30": sum(r[column] for r in window(game, _day(now - 29 * 86400))), "all": sum(r[column] for r in window(game))}
        return {k: round(v, 1) for k, v in out.items()}

    def common_time(game):
        return dict(minutes=spans(game, "seconds", 60), sessions=spans(game, "starts"),
                    minutes_reported=reported(game, "minutes"), sessions_reported=reported(game, "sessions"))

    def hour_rows(game):
        this = _hour(now)
        return [dict(hour=h["hour"] + ":00Z", playing_max=h["playing_max"],
                     playing_avg=round(h["playing_seconds"] / (max(now % 3600, 1) if h["hour"] == this else 3600), 2),
                     minutes=round(h["seconds"] / 60, 1), sessions=h["starts"]) for h in hourly if h["game"] == game]

    def best(game):
        rows = [r for r in window(game) if r["peak_playing"] > 0]
        top = max(rows, key=lambda r: (r["peak_playing"], r["day"]), default=None)
        return dict(playing=top["peak_playing"], at="%sT%02d:00Z" % (top["day"], top["peak_hour"] or 0)) if top else dict(playing=0, at=None)

    overall.update(installs_ever=overall["installs"],
                   opened=dict(d1=overall["opened_24h"], d7=overall["opened_7d"], d30=overall["opened_30d"]),
                   played=dict(d1=overall["played_24h"], d7=overall["played_7d"], d30=overall["played_30d"]), peak=best(""))
    block = time_block("")
    block.update(common_time(""))
    games = {}
    for g in GAMES:
        p = per_game[g]
        games[g] = dict(players=p, played=dict(d1=p["played_24h"], d7=p["played_7d"], d30=p["played_30d"]),
                        playing_now=p["playing_now"], peak=best(g), playtime=dict(time_block(g), **common_time(g)), hours=hour_rows(g))
    return dict(made=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(now)), sample_minutes=SAMPLE_SECONDS // 60, history_since=since,
                minutes_since=time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(minutes_since)), players=overall,
                playtime=block, games=games, days=listed, hours=hour_rows(""))


def crash_rows(path, version=None, code=None, days=14):
    with _read(path) as db:
        rows = [dict(r) for r in db.execute("""
            SELECT id, datetime(received,'unixepoch') AS received_utc, version, game, component, exit, event, 0 AS round, pc,
                   android, 0 AS height, renderer, engine, context, details FROM crashes
            WHERE received>=? AND (? IS NULL OR version=?) AND (? IS NULL OR exit=?)
            ORDER BY received DESC, rowid DESC LIMIT 200""", (int(time.time()) - days * 86400, version, version, code, code))]
    for row in rows:
        row["context"] = json.loads(row["context"])
        row["details"] = json.loads(row["details"])
    return rows


def setup_rows(path, version=None, code=None, days=14):
    with _read(path) as db:
        rows = [dict(r) for r in db.execute("""
            SELECT datetime(received,'unixepoch') AS received_utc, version, android, game, reason, stage, NULL AS format,
                   NULL AS bytes, game AS title, NULL AS region, NULL AS revision, NULL AS sha256, details FROM setup_failures
            WHERE received>=? AND (? IS NULL OR version=?) AND (? IS NULL OR reason=?)
            ORDER BY received DESC, rowid DESC LIMIT 200""", (int(time.time()) - days * 86400, version, version, code, code))]
    for row in rows:
        row["details"] = json.loads(row["details"])
    return rows


def digest(path, days=14, setup=False):
    start = int(time.time()) - days * 86400
    with _read(path) as db:
        if setup:
            return [dict(r) for r in db.execute("""
                SELECT version, android, game, reason, stage, NULL AS format, NULL AS bytes, game AS title, NULL AS region,
                       NULL AS revision, NULL AS sha256, count(*) AS reports, datetime(max(received),'unixepoch') AS last_seen_utc
                FROM setup_failures WHERE received>=? GROUP BY version, android, game, reason, stage
                ORDER BY reports DESC, last_seen_utc DESC""", (start,))]
        return [dict(r) for r in db.execute("""
            SELECT version, game, component, engine, exit, pc, group_concat(DISTINCT event) AS events, count(*) AS reports,
                   0 AS highest_round, datetime(max(received),'unixepoch') AS last_seen_utc
            FROM crashes WHERE received>=?
            GROUP BY version, game, component, engine, exit, pc, CASE WHEN pc='unknown' THEN event ELSE '' END
            ORDER BY reports DESC, last_seen_utc DESC""", (start,))]


class Inbox(BaseHTTPRequestHandler):
    server_version = "inbox"
    sys_version = ""

    def log_message(self, *unused):  # no access log
        pass

    def respond(self, status, rows=None):
        body = b"" if rows is None else json.dumps(rows).encode("utf8")
        self.send_response(status)
        self.send_header(HEADER, "1")
        self.send_header("Cache-Control", "no-store")
        if rows is not None:
            self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/v1/health":
            return self.respond(200)
        route = urlsplit(self.path)
        if route.path not in ("/v1/devices", "/v1/digest", "/v1/import-digest", "/v1/crashes", "/v2/imports", "/v1/sessions",
                              "/v1/player-reports", "/v1/stats", "/v1/feedback"):
            return self.respond(404)
        expected = "Bearer " + self.server.reader
        if not hmac.compare_digest(self.headers.get("Authorization", "").encode("utf8"), expected.encode("ascii")):
            return self.respond(401)
        path = self.server.database.resolve()
        try:
            if route.path == "/v1/devices":
                return self.respond(200, device_rows(path))
            if route.path == "/v1/stats":
                return self.respond(200, stats_rows(path))
            if route.path == "/v1/feedback":
                f = parse_qs(route.query, strict_parsing=True, max_num_fields=2) if route.query else {}
                if set(f) - {"since", "limit"} or any(len(v) != 1 for v in f.values()):
                    raise ValueError("filter")
                return self.respond(200, feedback_rows(path, f.get("since", [None])[0], int(f.get("limit", ["500"])[0])))
            if route.path == "/v1/player-reports":
                f = parse_qs(route.query, strict_parsing=True, max_num_fields=2) if route.query else {}
                if set(f) - {"id", "game"} or any(len(v) != 1 for v in f.values()):
                    raise ValueError("filter")
                if "id" in f:
                    _uuid(f["id"][0])
                if "game" in f and f["game"][0] not in GAMES + ("shell",):
                    raise ValueError("filter")
                return self.respond(200, player_report_rows(path, f.get("id", [None])[0], f.get("game", [None])[0]))
            if route.path == "/v1/sessions":
                f = parse_qs(route.query, strict_parsing=True, max_num_fields=1) if route.query else {}
                if set(f) - {"game"} or any(len(v) != 1 for v in f.values()) or f.get("game", ["gow1"])[0] not in GAMES:
                    raise ValueError("filter")
                return self.respond(200, session_rows(path, f.get("game", [None])[0]))
            if route.path in ("/v1/crashes", "/v2/imports"):
                f = parse_qs(route.query, strict_parsing=True, max_num_fields=2) if route.query else {}
                if set(f) - {"version", "exit"} or any(len(v) != 1 for v in f.values()):
                    raise ValueError("filter")
                code = int(f["exit"][0]) if "exit" in f else None
                rows = (setup_rows if route.path == "/v2/imports" else crash_rows)(path, f.get("version", [None])[0], code)
                return self.respond(200, rows)
            return self.respond(200, digest(path, 14, route.path == "/v1/import-digest"))
        except ValueError:
            return self.respond(400)
        except sqlite3.Error:
            return self.respond(503)

    def do_POST(self):
        limits = {"/v1/checkin": (512, 120), "/v1/crashes": (8192, 12), "/v1/setup-failures": (4096, 12),
                  "/v1/sessions": (262144, 20), "/v1/player-reports": (PLAYER_BODY, 6),
                  "/v1/feedback": (24576, 6)}
        if self.path not in limits:
            return self.respond(404)
        if self.headers.get_content_type() != "application/json":
            return self.respond(415)
        size_limit, per_minute = limits[self.path]
        # Check-ins have their own, higher budget so many players behind one carrier address are still counted.
        if not self.server.allow(self.path + self.client_address[0], per_minute):
            return self.respond(429)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= size_limit:
                return self.respond(413)
            body = json.loads(self.rfile.read(size))
            if self.path == "/v1/checkin":
                checkin(self.server.database, body)
                return self.respond(204)
            if self.path == "/v1/sessions":
                accept_session(self.server.database, body)
                return self.respond(201)
            if self.path == "/v1/feedback":
                accept_feedback(self.server.database, body)
                return self.respond(201)
            if self.path == "/v1/player-reports":
                accept_player_report(self.server.database, body)
                return self.respond(201)
            accept(self.server.database, body, self.path == "/v1/setup-failures")
        except (ValueError, KeyError, TypeError, AttributeError, RecursionError):
            return self.respond(400)
        except (sqlite3.Error, OverflowError):
            return self.respond(503)
        self.respond(201)


class SecureInbox(ThreadingMixIn, HTTPServer):
    daemon_threads = True
    request_queue_size = 32

    def __init__(self, address, tls):
        self.tls = tls
        self.slots = threading.BoundedSemaphore(32)
        self.limits = {}
        self.rate_lock = threading.Lock()
        super().__init__(address, Inbox)

    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            request.close()
            return
        try:
            super().process_request(request, address)
        except BaseException:
            self.slots.release()
            raise

    def process_request_thread(self, request, address):
        try:
            request.settimeout(6)
            with self.tls.wrap_socket(request, server_side=True) as conn:
                self.finish_request(conn, address)
        except (ConnectionError, OSError):
            pass
        finally:
            request.close()
            self.slots.release()

    def allow(self, key, limit):
        """Short-lived burst limit held in memory only. No address is logged or written to disk."""
        now = int(time.monotonic()) // 60
        with self.rate_lock:
            if len(self.limits) >= 4096:
                self.limits = {k: v for k, v in self.limits.items() if v[0] == now}
                if len(self.limits) >= 4096 and key not in self.limits:
                    return False
            minute, count = self.limits.get(key, (now, 0))
            count = count + 1 if minute == now else 1
            self.limits[key] = now, count
            return count <= limit


def by_name(tls, folder):
    """Clients that ask for this server by name get domain.pem/domain.key from the folder, when both are there.
    A client that uses the bare address sends no name and keeps getting the certificate it has pinned."""
    cert, key = os.path.join(folder, "domain.pem"), os.path.join(folder, "domain.key")
    if not (os.path.isfile(cert) and os.path.isfile(key)):
        return
    named = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    named.minimum_version = ssl.TLSVersion.TLSv1_2
    named.load_cert_chain(cert, key)

    def pick(sock, name, _):
        if name:
            sock.context = named
    tls.sni_callback = pick


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("command", choices=["serve", "digest", "snapshot"])
    parser.add_argument("--database", type=Path, default=DB)
    parser.add_argument("--port", type=int, default=PORT)
    parser.add_argument("--days", type=int, default=14)
    args = parser.parse_args()
    path = args.database.resolve()
    if args.command == "snapshot":
        print(json.dumps({"devices": device_rows(path), "crashes": crash_rows(path), "setup": setup_rows(path)}))
        return
    if args.command == "digest":
        print(json.dumps({"crashes": digest(path, args.days), "setup": digest(path, args.days, True)}, indent=2))
        return
    os.umask(0o077)
    with closing(sqlite3.connect(args.database)) as db, db:
        initialize(db)
    key = args.database.parent / "reader.key"
    if not key.exists():
        with key.open("x", encoding="ascii") as output:
            output.write(secrets.token_urlsafe(32))
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.minimum_version = ssl.TLSVersion.TLSv1_2
    tls.load_cert_chain(args.database.parent / "server.pem", args.database.parent / "server.key")
    by_name(tls, args.database.parent)
    with SecureInbox(("0.0.0.0", args.port), tls) as server:
        server.reader = key.read_text(encoding="ascii").strip()
        if len(server.reader) < 40:
            raise ValueError("Invalid private reader key")
        server.database = args.database
        threading.Thread(target=tick, args=(args.database,), daemon=True).start()
        server.serve_forever()


if __name__ == "__main__":
    main()
