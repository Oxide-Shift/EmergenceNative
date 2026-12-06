# Emergence Native reporting

The project's own inbox for the anonymous player count and for crash and setup reports players choose to send. It runs on the same VPS as the FightNight3OGX inbox as a separate service and shares nothing with it.

| | Emergence Native | FightNight3OGX (not managed here) |
|---|---|---|
| systemd unit | `emergence-reports` | `fightnight-crashes` |
| Port | TCP 18444 | TCP 18443 |
| Code | `/opt/emergence-reports/inbox.py` | `/opt/fightnight-crashes/` |
| Data | `/var/lib/emergence-reports/` | `/var/lib/fightnight-crashes/` |

Installed 2026-11-28. Retention: crash and setup reports 90 days (with device maker and model, sent only after the player chooses Send), installs 180 days (no maker or model). No access log; no address is stored.

```powershell
tools\py.cmd tools\reporting\test_inbox.py          # local test, no server needed
.\tools\reporting\Install-Reports.ps1               # install or update on the VPS; keeps database, certificate, reader key
.\tools\reporting\Read-Reports.ps1 [-Devices|-Setup|-Recent]
.\tools\reporting\Backup-Reports.ps1                # consistent copy to <bulk_root>\backup\reports\<date>\
```

The reader key lives only on the server and in `%LOCALAPPDATA%\EmergenceNative\report-reader.key`. The app ships only the public certificate (`frontend/assets/report-inbox.pem`, valid to late 2031; plan a rotation with an app update before then). Backups contain the TLS key, the reader key and crash reports: private. A restored server must keep that identity or installed apps stop trusting it.

Every record carries `game`: `gow1`, `gow2`, `gow3`, `gowj`, or `shell` for the mother app. One install has one ID whatever games it has, so the total is never double-counted; `/v1/devices` adds one row per game (installs with it set up, and playing it now). Read routes keep the FightNight3OGX paths and row shapes plus the `game` column, so Recomp Stats reads this inbox with its existing inbox kind. Setup failure codes run from -101 (see `SETUP_REASONS` in `inbox.py`).

The app side is `frontend/src/.../Reports.java`.
