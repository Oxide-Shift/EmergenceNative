# Publishes a signed pack set to the project's pack host (service emergence-packs on the server).
#
#   .\tools\release\Publish-Packs.ps1                 dry run: checks the set in out\packs and prints what would change
#   .\tools\release\Publish-Packs.ps1 -Go             uploads to every server and switches players to the new set
#   .\tools\release\Publish-Packs.ps1 -Set <folder> -Key <public.pem>
#
# Every publish needs the owner's go-ahead: it makes the packs downloadable by anyone with the address.
# Order on the server: new pack files first, the index last (by rename), so a player never reads an index
# naming files that aren't there yet. The previous index is kept as index.prev.json and the files both
# indexes name are kept; anything else in the folder is removed.
# The server address comes from private\frontend-assets\update-index.txt (never in the source).
param(
    [string]$Set = (Join-Path $PSScriptRoot '..\..\out\packs'),
    [string]$Key = (Join-Path $PSScriptRoot '..\..\private\keys\pack-release-public.pem'),
    [string]$Ssh,   # SSH profile for one server; default: every server in update-index.txt (see pack_hosts)
    [string]$Url,   # that server's index address; default: the first line of update-index.txt
    [switch]$Go
)
$ErrorActionPreference = 'Stop'
$R = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
# Every server the launcher knows gets the same set, so the backup address never serves an older list (the launcher
# refuses one older than it has seen). pack_hosts in tools\toolchain.local.json maps each address's host to its SSH profile.
if (-not $Ssh -and -not $Url) {
    $hosts = (Get-Content (Join-Path $R 'tools\toolchain.local.json') -Raw | ConvertFrom-Json).pack_hosts
    $all = @(Get-Content (Join-Path $R 'private\frontend-assets\update-index.txt') | ForEach-Object { $_.Trim() } | Where-Object { $_ -like 'https://*' })
    if ($all.Count -gt 1) {
        foreach ($one in $all) {
            $h = ([uri]$one).Host
            $profile = if ($hosts) { $hosts.$h } else { $null }
            if (-not $profile) { throw "No SSH profile for one of the addresses in update-index.txt; add its host to pack_hosts in tools\toolchain.local.json." }
            "=== server $([array]::IndexOf($all, $one) + 1) of $($all.Count) ($profile)"
            & $PSCommandPath -Set $Set -Key $Key -Ssh $profile -Url $one -Go:$Go
            if (-not $?) { throw "Stopped at server $([array]::IndexOf($all, $one) + 1); the ones before it are updated." }
        }
        return
    }
}
if (-not $Ssh) { $Ssh = (Get-Content (Join-Path $R 'tools\toolchain.local.json') -Raw | ConvertFrom-Json).vps_ssh }
if (-not $Ssh) { throw 'Set vps_ssh (the SSH profile for the server) in tools\toolchain.local.json, or pass -Ssh.' }
$Set = (Resolve-Path $Set).Path
$jdk = (& "$R\tools\py.cmd" -c "import sys; sys.path.insert(0, r'$R\tools'); import env; print(env.load()['jdk'])").Trim()
$java = Join-Path $jdk 'bin\java.exe'
$sign = Join-Path $R 'tools\packsign\PackSign.java'
$url = if ($Url) { $Url } else { @(Get-Content (Join-Path $R 'private\frontend-assets\update-index.txt'))[0].Trim() }
$cert = Join-Path $R 'private\frontend-assets\packs-host.pem'
$remote = '/var/lib/emergence-packs/www/packs'
$staging = '/var/lib/emergence-packs/staging'

function Test-Signed([string]$file) {
    & $java "-Djava.io.tmpdir=$R\tmp" $sign verify $Key $file | Out-Null
    return $LASTEXITCODE -eq 0
}

# 1. The set is whole and signed with the key the release app trusts.
$index = Join-Path $Set 'index.json'
if (-not (Test-Path $index) -or -not (Test-Path "$index.sig")) { throw "No index.json(.sig) in $Set" }
if (-not (Test-Signed $index)) { throw "index.json is not signed with $(Split-Path $Key -Leaf). Build the set with --key private\keys\pack-release-private.pem." }
$ix = Get-Content $index -Raw | ConvertFrom-Json
$files = @('index.json', 'index.json.sig')
foreach ($p in $ix.packs) {
    if ($p.url -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]*\.zip$') { throw "Pack address must be a bare file name: $($p.url)" }
    $f = Join-Path $Set $p.url
    if (-not (Test-Path $f) -or -not (Test-Path "$f.sig")) { throw "Missing $($p.url) or its .sig" }
    if ((Get-Item $f).Length -ne $p.size) { throw "$($p.url): size differs from the index" }
    if ((Get-FileHash $f -Algorithm SHA256).Hash -ne $p.sha256.ToUpper()) { throw "$($p.url): SHA-256 differs from the index" }
    if (-not (Test-Signed $f)) { throw "$($p.url) is not signed with the release key" }
    $files += $p.url, "$($p.url).sig"
}
# A launcher hosted here rather than on GitHub (a hotfix between GitHub releases): a bare file name, resolved by the
# launcher against the index address, checked like a pack (its integrity comes from the signed index's SHA-256).
if ($ix.launcher -and $ix.launcher.url -and $ix.launcher.url -notmatch '^https?://') {
    $lu = $ix.launcher.url
    if ($lu -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]*\.apk$') { throw "Launcher address must be a URL or a bare .apk name: $lu" }
    $f = Join-Path $Set $lu
    if (-not (Test-Path $f)) { throw "Missing $lu" }
    if ((Get-Item $f).Length -ne $ix.launcher.size) { throw "${lu}: size differs from the index" }
    if ((Get-FileHash $f -Algorithm SHA256).Hash -ne $ix.launcher.sha256.ToUpper()) { throw "${lu}: SHA-256 differs from the index" }
    $files += $lu
    "Launcher $($ix.launcher.version) hosted here: $lu"
}
$mb = [math]::Round((($ix.packs | Measure-Object size -Sum).Sum) / 1MB)
"Set checked: $($ix.packs.Count) packs, $mb MB, generated $($ix.generated), all signed with $(Split-Path $Key -Leaf)."
$ix.packs | ForEach-Object { "  {0,-8} {1,-8} {2}  {3:N1} MB" -f $_.kind, $_.id, $_.build, ($_.size / 1MB) }

# 2. What the server has now.
$now = & curl.exe --silent --max-time 15 --cacert $cert $url
$live = $null
if ($LASTEXITCODE -eq 0 -and $now) { try { $live = $now | ConvertFrom-Json } catch {} }
if ($live) {
    "Live now: generated $($live.generated)"
    $live.packs | ForEach-Object { "  {0,-8} {1,-8} {2}" -f $_.kind, $_.id, $_.build }
} else { "Live now: nothing published." }

# Everything a player will see must fit their screen (owner, 2026-12-28). A set whose launcher, words or notice differ
# from the live ones needs a passed run of tools\release\fit_check.py --set <this set>, made with exactly these.
function Read-Words($i) {
    $l = if ($i -and $i.PSObject.Properties['launcher']) { $i.launcher } else { $null }
    $n = if ($i -and $i.PSObject.Properties['notice'] -and $i.notice) { $i.notice.id } else { '' }
    $news = if ($l -and $l.PSObject.Properties['news']) { $l.news } else { '' }
    $old = if ($l -and $l.PSObject.Properties['notes']) { $l.notes } else { '' }
    [pscustomobject]@{ Apk = if ($l) { "$($l.sha256)".ToLower() } else { '' }; News = "$news"; Old = "$old"; Notice = $n }
}
$new = Read-Words $ix; $was = Read-Words $live
if ($new.Old -and $new.Old -ne $was.Old) { throw 'The launcher entry has words in "notes", which launchers up to 43 show in a box that cannot scroll. Build the set with set_index.py, which puts them into "news".' }
if ($new.Apk -and ($new.Apk -ne $was.Apk -or $new.News -ne $was.News -or $new.Notice -ne $was.Notice)) {
    $report = Join-Path $R "out\fit\$($new.Apk).json"
    $fit = if (Test-Path $report) { Get-Content $report -Raw -Encoding utf8 | ConvertFrom-Json } else { $null }
    $why = if (-not $fit) { 'has not been checked' } elseif (-not $fit.passed) { 'did not pass' } elseif ($fit.news -ne $new.News -or $fit.notice -ne $new.Notice) { 'was checked with other words' } else { '' }
    if ($why) {
        $say = "Screen sizes: this launcher $why. Run tools\release\fit_check.py --set $Set first."
        if ($Go) { throw $say } else { $say }
    } else { "Screen sizes: passed ($($fit.right) looked at, $($fit.at))." }
}

# A notice shows once per player. One that was sent before and is not the live one would be shown to them again.
$note = if ($ix.PSObject.Properties['notice'] -and $ix.notice) { $ix.notice.id } else { '' }
"Notice in this set: $(if ($note) { $note } else { 'none' })"
$sentFile = Join-Path $PSScriptRoot 'notices-sent.txt'
$liveNote = if ($live -and $live.PSObject.Properties['notice'] -and $live.notice) { $live.notice.id } else { '' }
if ($note -and $note -ne $liveNote -and (@(Get-Content $sentFile) -ccontains $note)) {
    throw "The notice '$note' was sent to players before and is not the live one: they would see it again. Build the set without it (set_index.py --no-notice) or give a new notice its own id."
}
if ($note -and (@(Get-Content $sentFile) -cnotcontains $note)) { "This notice is new: add '$note' to tools\release\notices-sent.txt after publishing." }
if (-not $Go) { "Dry run. Add -Go to publish (owner's go-ahead required)."; return }

# 3. Upload to staging, then put files in place with the index last.
$list = ($files | Sort-Object -Unique)
ssh -o BatchMode=yes $Ssh "rm -rf $staging && install -d -m 755 $staging $remote"
if ($LASTEXITCODE) { throw 'Could not prepare the server.' }
$paths = $list | ForEach-Object { Join-Path $Set $_ }
scp -o BatchMode=yes @paths "${Ssh}:$staging/"
if ($LASTEXITCODE) { throw 'Upload failed; nothing was switched.' }
$script = @"
set -e
cd $staging
for f in *; do case "`$f" in index.json|index.json.sig) ;; *) chmod 644 "`$f"; mv -f "`$f" $remote/ ;; esac; done
[ -f $remote/index.json ] && cp -f $remote/index.json $remote/index.prev.json && cp -f $remote/index.json.sig $remote/index.prev.json.sig || true
chmod 644 index.json index.json.sig
mv -f index.json.sig $remote/index.json.sig.new && mv -f index.json $remote/index.json.new
mv -f $remote/index.json.sig.new $remote/index.json.sig && mv -f $remote/index.json.new $remote/index.json
keep=`$(python3 -c "import json,sys
names=set()
for f in ('$remote/index.json','$remote/index.prev.json'):
    try:
        j=json.load(open(f))
        for p in j['packs']: names.update([p['url'], p['url']+'.sig'])
        u=(j.get('launcher') or {}).get('url','')
        if u and '/' not in u: names.add(u)
    except Exception: pass
print(' '.join(sorted(names)))")
cd $remote
for f in *; do case " index.json index.json.sig index.prev.json index.prev.json.sig `$keep " in *" `$f "*) ;; *) rm -f "`$f" ;; esac; done
rm -rf $staging
ls -la $remote
"@
# Sent as a file, not piped: Windows PowerShell pipes text to ssh with a byte-order mark and CRLF line ends,
# which broke `set -e` and the last line on the first publish (2026-12-06; the switch itself went through).
$local = Join-Path $env:TEMP "en-publish-$PID.sh"
[IO.File]::WriteAllText($local, ($script -replace "`r", ''), (New-Object System.Text.UTF8Encoding $false))
scp -o BatchMode=yes $local "${Ssh}:/var/lib/emergence-packs/publish.sh"
$sent = $LASTEXITCODE
Remove-Item $local -ErrorAction SilentlyContinue
if ($sent) { throw 'Could not send the switch script; the new files wait in staging, nothing was switched.' }
ssh -o BatchMode=yes $Ssh 'bash /var/lib/emergence-packs/publish.sh; s=$?; rm -f /var/lib/emergence-packs/publish.sh; exit $s'
if ($LASTEXITCODE) { throw 'Switching on the server failed; check the folder by hand.' }

# 4. Read it back the way the app does.
$back = & curl.exe --silent --max-time 15 --cacert $cert $url | ConvertFrom-Json
if ($back.generated -ne $ix.generated) { throw 'The server does not serve the new index.' }
"Published: index generated $($back.generated) is live."
