# Makes a scrubbed copy of the committed tree for the GitHub repository (fresh history, no private notes).
#
#   .\tools\release\Export-Snapshot.ps1                       exports HEAD to <bulk_root>\export\snapshot-<time>
#   .\tools\release\Export-Snapshot.ps1 -Ref <commit> -NoNotes   leave the working-notes files out
#
# Only committed files travel (git archive): private/, toolchain/, out/ and anything ignored never do.
# The scrub replaces the owner's first name in comments and notes, then the same searches run again on the copy
# and the export fails if anything is left. Nothing is uploaded here: pushing needs the owner's go-ahead.
param(
    [string]$Ref = 'HEAD',
    [switch]$NoNotes
)
$ErrorActionPreference = 'Stop'
$R = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$config = Get-Content (Join-Path $R 'tools\toolchain.local.json') -Raw | ConvertFrom-Json
$git = Join-Path $R $config.git
$out = Join-Path $config.bulk_root ("export\snapshot-" + (Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Force -Path $out | Out-Null
$tar = Join-Path $out '..\snapshot.tar'
& $git -C $R archive --format=tar -o $tar $Ref
if ($LASTEXITCODE -ne 0) { throw 'git archive failed' }
& tar -xf $tar -C $out
Remove-Item $tar

# Working notes: per-game NOTES, dated morning/resume notes, the build log, disk reports, raw evidence logs.
$notes = @('docs\*_NOTES.md', 'docs\MORNING_*.md', 'docs\*_RESUME_*.md', 'docs\BUILD_LOG*.md', 'docs\DISK_REPORT.md', 'docs\evidence')
if ($NoNotes) { foreach ($n in $notes) { Get-Item (Join-Path $out $n) -ErrorAction SilentlyContinue | Remove-Item -Recurse -Force } }

$enc = New-Object System.Text.UTF8Encoding($false)
$rules = @(
    @('\(owner, ', '(owner, '),
    @("(^|[.!?:]\s+|`"`"`"|#\s+|//\s+)the owner's\b", '$1The owner''s'),
    @("\bMatt's\b", "the owner's"),
    @('(^|[.!?]\s+|"""|#\s+|//\s+)the owner\b', '$1The owner'),
    @('\bMatt\b', 'the owner'),
    @('(?i)\bmatt-', 'owner-')
)
$text = '\.(md|txt|py|ps1|cmd|java|cpp|cc|c|h|hpp|toml|in|json|xml|cmake|sh|gradle|kts)$|CMakeLists\.txt$'
$changed = 0
Get-ChildItem $out -Recurse -File | Where-Object { $_.Name -match $text -and $_.FullName -notmatch '\\sdk\\rexglue' } | ForEach-Object {
    $t = [IO.File]::ReadAllText($_.FullName)
    $n = $t
    foreach ($rule in $rules) { $n = [regex]::Replace($n, $rule[0], $rule[1], 'Multiline') }
    if ($n -ne $t) { [IO.File]::WriteAllText($_.FullName, $n, $enc); $changed++ }
}

# The same checks as the upload plan: anything left fails the export.
# Case-sensitive unless the pattern says (?i). Loopback addresses (127.0.0.1:5037, the adb server) are fine.
# Words that must not appear but can't be written here either (hosting names, profile names) are kept one regex per
# line in private\scrub-patterns.txt (git-ignored).
$checks = @('\bMatt\b', '(?i)\bmatt-', '(?i)\\Users\\(?!<user>)[A-Za-z]', '(?i)/Users/(?!<user>)[A-Za-z]', '(?i)D:\\Emulation',
            '\b(?!127\.)\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}:\d{2,5}\b')
$private = Join-Path $R 'private\scrub-patterns.txt'
if (-not (Test-Path $private)) { throw "private\scrub-patterns.txt is missing: the export can't check for the private words." }
$checks += @(Get-Content $private | Where-Object { $_.Trim() -and -not $_.StartsWith('#') })
$left = @()
Get-ChildItem $out -Recurse -File | Where-Object { $_.Name -match $text } | ForEach-Object {
    $t = [IO.File]::ReadAllText($_.FullName)
    foreach ($c in $checks) { if ([regex]::IsMatch($t, $c)) { $left += "$($_.FullName.Substring($out.Length + 1)): $c" } }
}
"Exported $Ref to $out ($changed files scrubbed$(if ($NoNotes) { ', working notes left out' }))."
if ($left) { $left | Select-Object -First 40; throw "$($left.Count) leftover match(es): fix them before this snapshot goes anywhere." }
'Checks clean.'
