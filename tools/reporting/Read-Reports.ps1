# Reads the Emergence Native report inbox from the maintainer PC with the private reader key.
#   .\tools\reporting\Read-Reports.ps1            crashes of the last 14 days, grouped (game, build, location)
#   .\tools\reporting\Read-Reports.ps1 -Devices   installs: overall, per version, per device type, per game
#   .\tools\reporting\Read-Reports.ps1 -Setup     failed game setups, grouped
#   .\tools\reporting\Read-Reports.ps1 -Recent    the individual crash reports (includes device maker and model)
#   .\tools\reporting\Read-Reports.ps1 -Feedback  players' ratings and ideas
param([switch]$Devices, [switch]$Setup, [switch]$Recent, [switch]$Stats, [switch]$Feedback)
$ErrorActionPreference = 'Stop'
$keyFile = Join-Path $env:LOCALAPPDATA 'EmergenceNative\report-reader.key'
if (-not (Test-Path $keyFile)) { throw 'Reader key not found. Run Install-Reports.ps1 on this PC first.' }
# The inbox's address is not kept in the source: it is the host part of private\frontend-assets\report-inbox.txt.
$address = ([uri]@(Get-Content (Join-Path $PSScriptRoot '../../private/frontend-assets/report-inbox.txt'))[0].Trim()).Host
$cert = Join-Path $PSScriptRoot '../../private/frontend-assets/report-inbox.pem'
$route = if ($Feedback) { 'v1/feedback' } elseif ($Stats) { 'v1/stats' } elseif ($Devices) { 'v1/devices' } elseif ($Setup) { 'v1/import-digest' } elseif ($Recent) { 'v1/crashes' } else { 'v1/digest' }
$key = (Get-Content $keyFile -Raw).Trim()
$json = & curl.exe --silent --show-error --fail --max-time 15 --cacert $cert -H "Authorization: Bearer $key" "https://${address}:18444/$route"
if ($LASTEXITCODE -ne 0) { throw 'The inbox did not answer.' }
$rows = $json | ConvertFrom-Json
if (-not $rows) { Write-Output 'Nothing to show.'; return }
if ($Recent -or $Feedback) { $rows | ConvertTo-Json -Depth 6 } else { $rows | Format-Table -AutoSize }
