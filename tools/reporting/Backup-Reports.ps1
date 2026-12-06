# Private backup of the Emergence Native report inbox: a consistent copy of the database plus the server's
# identity (certificate, TLS key, reader key), pulled over the VPS SSH profile (vps_ssh in tools\toolchain.local.json)
# into the bulk root:
#   <bulk_root>\backup\reports\<date>\emergence-reports-<time>.tar.gz
# Existing app builds trust that certificate, so a restored server must keep this identity.
# The archive holds private keys and crash reports: keep it off the repository and off shared folders.
# Restore: stop the service, unpack into /var/lib/emergence-reports (owner emergence-reports, mode 0700), start it.
$ErrorActionPreference = 'Stop'
$state = '/var/lib/emergence-reports'
$config = Get-Content (Join-Path $PSScriptRoot '../toolchain.local.json') -Raw | ConvertFrom-Json
$profileName = $config.vps_ssh
if (-not $profileName) { throw 'Set vps_ssh (the SSH profile for the VPS) in tools\toolchain.local.json.' }
if (-not (Test-Path $config.bulk_root)) { throw "Bulk storage is not available: $($config.bulk_root). Plug in the drive and run this again." }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$target = Join-Path $config.bulk_root ("backup\reports\" + (Get-Date -Format 'yyyy-MM-dd'))
New-Item -ItemType Directory -Force -Path $target | Out-Null
$remote = @"
set -eu
umask 077
work=`$(mktemp -d /tmp/emergence-backup.XXXXXXXX)
python3 - "`$work" <<'PY'
import sqlite3, sys
from contextlib import closing
with closing(sqlite3.connect("file:$state/reports.sqlite3?mode=ro", uri=True)) as src, closing(sqlite3.connect(sys.argv[1] + "/reports.sqlite3")) as dst:
    src.backup(dst)
PY
cp -p $state/server.pem $state/server.key $state/reader.key "`$work/"
tar -C "`$work" -czf "`$work.tar.gz" .
rm -rf "`$work"
echo "`$work.tar.gz"
"@
# Sent as one base64 argument: piping text into ssh from Windows PowerShell puts a byte-order mark in front of it.
$packed = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($remote -replace "`r", '')))
$archive = [string](& ssh -o BatchMode=yes -o StrictHostKeyChecking=yes $profileName "echo $packed | base64 -d | sh")
$archive = $archive.Trim()
if ($LASTEXITCODE -ne 0 -or $archive -notmatch '^/tmp/emergence-backup\.[A-Za-z0-9]+\.tar\.gz$') { throw 'The server could not prepare the backup.' }
$local = Join-Path $target "emergence-reports-$stamp.tar.gz"
& scp -q -o StrictHostKeyChecking=yes ("${profileName}:" + $archive) $local
$copied = $LASTEXITCODE
& ssh -o BatchMode=yes -o StrictHostKeyChecking=yes $profileName "rm -f $archive"
if ($copied -ne 0) { throw 'The backup could not be copied to this PC.' }
Write-Output ("Saved " + $local + " (" + (Get-Item $local).Length + " bytes)")
