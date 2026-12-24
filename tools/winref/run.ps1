# Runs the reference tests on Windows. Output: one text file per test in <Out>; only our programs' own output.
param([string]$Root, [string]$Out, [string]$Part = "all")
$ErrorActionPreference = 'Continue'
New-Item -ItemType Directory -Force -Path $Out | Out-Null
Set-Location $Root
function Run-One($name, $timeout, $exe, $args_, $dir) {
    $o = Join-Path $Out "$name.txt"
    $e = Join-Path $Out "$name.err"
    $p = $null
    try {
        if ($args_) { $p = Start-Process -FilePath $exe -ArgumentList $args_ -WorkingDirectory $dir -RedirectStandardOutput $o -RedirectStandardError $e -PassThru -NoNewWindow }
        else { $p = Start-Process -FilePath $exe -WorkingDirectory $dir -RedirectStandardOutput $o -RedirectStandardError $e -PassThru -NoNewWindow }
    } catch { "start-error=$($_.Exception.Message)" | Out-File -Append -Encoding utf8 $o; return }
    $null = $p.Handle
    if (-not $p.WaitForExit($timeout * 1000)) { & taskkill /T /F /PID $p.Id 2>$null | Out-Null; "exit=TIMEOUT" | Out-File -Append -Encoding ascii $o }
    else { "exit=$($p.ExitCode)" | Out-File -Append -Encoding ascii $o }
    if ((Test-Path $e) -and (Get-Item $e).Length -eq 0) { Remove-Item $e }
    Write-Host "$name done"
}
foreach ($line in Get-Content (Join-Path $Root 'tests.list')) {
    if ($line -match '^\s*(#|$)') { continue }
    $f = $line.Split('|')
    $parts = $f[2].Split(' ', 2)
    $exe = Join-Path $Root $parts[0]
    $a = if ($parts.Count -gt 1) { $parts[1] -replace 'vnprobe\\', "$Root\vnprobe\" } else { $null }
    Run-One $f[0] ([int]$f[1]) $exe $a $Root
}
if (Test-Path "$Root\font-metrics.out") { Copy-Item "$Root\font-metrics.out" "$Out\font-metrics.out.txt" }
if ($Part -eq "probes") { exit 0 }
# VNprobe: 32 and 64 bit; it logs to D:\ when there is a D: drive, else next to itself.
foreach ($v in 'vnprobe', 'vnprobe64') {
    Run-One "$v-run" 900 "$Root\vnprobe\$v.exe" $null "$Root\vnprobe"
    foreach ($log in "D:\$v-log.txt", "$Root\vnprobe\$v-log.txt") { if (Test-Path $log) { Copy-Item $log "$Out\$v-log.txt" -Force } }
}
# Wine's conformance tests, one unit at a time.
$deadline = (Get-Date).AddMinutes(60)
foreach ($t in Get-ChildItem "$Root\winetests\*_test.exe" | Sort-Object Name) {
    $dll = $t.BaseName -replace '_test$', ''
    $units = & $t.FullName --list | Where-Object { $_ -match '^\s+(\S+)\s*$' } | ForEach-Object { $_.Trim() }
    foreach ($u in $units) {
        if ((Get-Date) -gt $deadline) { "skipped (time budget)" | Out-File -Encoding ascii "$Out\wt-$dll-$u.txt"; continue }
        Run-One "wt-$dll-$u" 90 $t.FullName $u "$Root\winetests"
    }
}
