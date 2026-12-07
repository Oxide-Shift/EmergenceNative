# Gears 1: harvest a play session's game logs by place - pop-in (hidden-but-visible answers), blinks, slow frames,
# and what the slow frames waited on (shader/pipeline compiles, texture creation, file reads).
# -Logs: folder of gow1_*.log (pull with: thor_pull.py old <dir> HH:MM-HH:MM after the player is done).
param([string]$Logs, [int]$Top = 25)
$Places = @{}
function Get-Place([string]$n) { if (-not $Places.ContainsKey($n)) { $Places[$n] =[pscustomobject]@{ place = $n; s = 0; cine = 0; f50 = 0; f100 = 0; wrong = 0; blinks = 0; hitch = 0; shN = 0; shMs = 0; plN = 0; plMs = 0; txMs = 0; frMs = 0; worst = 0 } }; $Places[$n] }
foreach ($f in Get-ChildItem $Logs -Filter 'gow1_*.log' | Sort-Object Name) {
    $place = '(start)'; $pending = New-Object System.Collections.ArrayList
    foreach ($line in [System.IO.File]::ReadLines($f.FullName)) {
        if ($line -match 'EN frames 5 s: presented \d+.*over 50 ms (\d+), over 100 ms (\d+), cinematic (\d+).*place "([^"]+)"') {
            $place = $Matches[4]; $p = Get-Place $place
            $p.s += 5; $p.f50 += [int]$Matches[1]; $p.f100 += [int]$Matches[2]; if ([int]$Matches[3] -gt 0) { $p.cine += 5 }
            foreach ($h in $pending) { $p.hitch++; $p.shN += $h[0]; $p.shMs += $h[1]; $p.plN += $h[2]; $p.plMs += $h[3]; $p.txMs += $h[4]; $p.frMs += $h[5]; if ($h[6] -gt $p.worst) { $p.worst = $h[6] } }
            $pending.Clear()
        } elseif ($line -match 'HITCH (\d+) ms: pipelines (\d+) \((\d+) ms.*?shaders (\d+) \((\d+) ms\).*?file reads \d+ \(\d+ KiB, (\d+) ms\).*?textures created \d+ \((\d+) ms\)') {
            $ms = [int]$Matches[1]; if ($ms -ge 50) { [void]$pending.Add(@([int]$Matches[4], [int]$Matches[5], [int]$Matches[2], [int]$Matches[3], [int]$Matches[7], [int]$Matches[6], $ms)) }
        } elseif ($line -match 'OCCLUSION answers judged 5 s: \d+ \| hidden but really visible[^:]*: ([\d ]+) \|') {
            $p = Get-Place $place; $p.wrong += (($Matches[1].Trim() -split ' +' | ForEach-Object { [int]$_ }) | Measure-Object -Sum).Sum
        } elseif ($line -match 'OCCLUSION blinks 5 s: (\d+)') {
            $p = Get-Place $place; $p.blinks += [int]$Matches[1]
        }
    }
}
$rows = $Places.Values | Where-Object { $_.s -gt 0 }
"places {0}, minutes played {1:N1} (cutscene windows {2:N1})" -f @($rows).Count, (($rows | Measure-Object s -Sum).Sum / 60), (($rows | Measure-Object cine -Sum).Sum / 60)
"Pop-in (hidden but really visible, a minute) and blinks, worst places first:"
$rows | Sort-Object { $_.wrong * 60 / $_.s } -Descending | Select-Object -First $Top | ForEach-Object {
    "  {0,-60} {1,5:N0}/min  blinks {2,5}  over 50 ms {3,4}  over 100 ms {4,3}  ({5} s)" -f $_.place, ($_.wrong * 60 / $_.s), $_.blinks, $_.f50, $_.f100, $_.s }
"Slow frames (50 ms+) and what they waited on, worst places first:"
$rows | Where-Object { $_.hitch -gt 0 } | Sort-Object hitch -Descending | Select-Object -First $Top | ForEach-Object {
    "  {0,-60} {1,4} slow, worst {2} ms | shaders {3} ({4} ms), pipelines {5} ({6} ms), textures created {7} ms, file reads {8} ms" -f $_.place, $_.hitch, $_.worst, $_.shN, $_.shMs, $_.plN, $_.plMs, $_.txMs, $_.frMs }
