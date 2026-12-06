# Installs or updates the Emergence Native report inbox on the project VPS. Run on the maintainer PC with the
# existing VPS SSH profile (vps_ssh in tools\toolchain.local.json). Safe to run again: the database, certificate
# and reader key are kept. The FightNight3OGX inbox on the same server is not touched.
$ErrorActionPreference = 'Stop'
$profileName = (Get-Content (Join-Path $PSScriptRoot '../toolchain.local.json') -Raw | ConvertFrom-Json).vps_ssh
if (-not $profileName) { throw 'Set vps_ssh (the SSH profile for the VPS) in tools\toolchain.local.json.' }
$state = '/var/lib/emergence-reports'
# The inbox's address is not kept in the source: it is the host part of private\frontend-assets\report-inbox.txt.
$address = ([uri](Get-Content (Join-Path $PSScriptRoot '../../private/frontend-assets/report-inbox.txt') -Raw).Trim()).Host
$port = 18444
$work = [string](& ssh -o BatchMode=yes -o StrictHostKeyChecking=yes $profileName 'mktemp -d /tmp/emergence-reports.XXXXXXXX')
$work = $work.Trim()
if ($LASTEXITCODE -ne 0 -or $work -notmatch '^/tmp/emergence-reports\.[A-Za-z0-9]+$') { throw 'Could not create the private installation directory on the VPS.' }
& scp -q -o StrictHostKeyChecking=yes "$PSScriptRoot/install.sh" "$PSScriptRoot/inbox.py" ("${profileName}:" + $work + '/')
if ($LASTEXITCODE -ne 0) { throw 'Inbox upload failed.' }
# A Windows checkout may have converted shell source to CRLF.
& ssh -o StrictHostKeyChecking=yes $profileName "sed -i 's/\r$//' $work/install.sh $work/inbox.py && EN_INBOX_ADDRESS=$address sh $work/install.sh; code=`$?; rm -f $work/install.sh $work/inbox.py; rmdir $work; exit `$code"
if ($LASTEXITCODE -ne 0) { throw 'Installation stopped. See the server message above.' }
# The reader key stays in local app data, never in the repository.
$localReader = Join-Path $env:LOCALAPPDATA 'EmergenceNative'
New-Item -ItemType Directory -Force -Path $localReader | Out-Null
& scp -q -o StrictHostKeyChecking=yes ("${profileName}:$state/reader.key") (Join-Path $localReader 'report-reader.key')
if ($LASTEXITCODE -ne 0) { throw 'Inbox is online. Could not save the private reader key on this PC.' }
# Only the public certificate goes into the app.
$cert = Join-Path $PSScriptRoot '../../private/frontend-assets/report-inbox.pem'
& scp -q -o StrictHostKeyChecking=yes ("${profileName}:$state/server.pem") $cert
if ($LASTEXITCODE -ne 0) { throw 'Could not copy the public HTTPS certificate into the app assets.' }
& curl.exe --silent --show-error --fail --max-time 12 --cacert $cert "https://${address}:$port/v1/health"
if ($LASTEXITCODE -ne 0) { throw "Inbox is running on the VPS but cannot be reached from this PC. Open inbound TCP $port in the provider firewall." }
Write-Output "Emergence Native reporting is online on TCP $port."
