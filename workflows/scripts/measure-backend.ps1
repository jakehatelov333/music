#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][int]$ProcessId,
    [Parameter(Mandatory)][ValidateRange(1024,65535)][int]$Port,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [Parameter(Mandatory)][string]$JavaHome,
    [ValidateRange(1,10000)][int]$Requests = 1200,
    [ValidateRange(1,100)][int]$Rate = 40,
    [ValidateRange(1,60)][int]$IdleSeconds = 10
)
$ErrorActionPreference = 'Stop'
$OutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Path $OutputDirectory -ErrorAction Stop | Out-Null
$node = (Get-Command node.exe -ErrorAction Stop).Source
$jcmd = Join-Path $JavaHome 'bin/jcmd.exe'
$backend = Get-Process -Id $ProcessId -ErrorAction Stop
if ($backend.ProcessName -ne 'java') { throw 'The specified process is not Java.' }
$portOwner = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction Stop | Select-Object -First 1
if ($portOwner.OwningProcess -ne $ProcessId) { throw 'The measured Java process does not own the specified port.' }
function Save-Diagnostics([string]$Phase) {
    & $jcmd $ProcessId GC.heap_info *> (Join-Path $OutputDirectory "$Phase-heap.log")
    if ($LASTEXITCODE -ne 0) { throw 'Heap diagnostics failed.' }
    & $jcmd $ProcessId VM.native_memory summary scale=KB *> (Join-Path $OutputDirectory "$Phase-native.log")
    if ($LASTEXITCODE -ne 0) { throw 'Native memory diagnostics failed.' }
}
& $jcmd $ProcessId VM.flags *> (Join-Path $OutputDirectory 'vm-flags.log')
if ($LASTEXITCODE -ne 0) { throw 'VM flags could not be collected.' }
Save-Diagnostics 'before'
$samples = [Collections.Generic.List[object]]::new()
function Sample-Backend([string]$Phase) {
    $backend.Refresh()
    if ($backend.HasExited) { throw 'The backend exited during measurement.' }
    $samples.Add([pscustomobject]@{ Timestamp=[DateTimeOffset]::UtcNow.ToString('O'); Phase=$Phase;
        WorkingSetBytes=$backend.WorkingSet64; PrivateBytes=$backend.PrivateMemorySize64;
        Threads=$backend.Threads.Count; CpuSeconds=$backend.TotalProcessorTime.TotalSeconds })
}
for ($index=0; $index -lt $IdleSeconds * 4; $index++) { Sample-Backend 'idle-before'; Start-Sleep -Milliseconds 250 }
$loadFile = Join-Path $OutputDirectory 'load.json'
$loadScript = Join-Path $PSScriptRoot 'backend-read-load.mjs'
$loadProcess = Start-Process -FilePath $node -WindowStyle Hidden -PassThru `
    -ArgumentList @(('"'+$loadScript+'"'), "http://127.0.0.1:$Port", ('"'+$loadFile+'"'), $Requests, $Rate) `
    -RedirectStandardOutput (Join-Path $OutputDirectory 'load.stdout.log') `
    -RedirectStandardError (Join-Path $OutputDirectory 'load.stderr.log')
do { Sample-Backend 'read-load'; Start-Sleep -Milliseconds 250; $loadProcess.Refresh() } while (!$loadProcess.HasExited)
$loadProcess.WaitForExit()
if ($loadProcess.ExitCode -ne 0) { throw "Read load failed; see $OutputDirectory/load.stderr.log" }
Save-Diagnostics 'after-load'
for ($index=0; $index -lt $IdleSeconds * 4; $index++) { Sample-Backend 'idle-after'; Start-Sleep -Milliseconds 250 }
Save-Diagnostics 'after-idle'
$samples | Export-Csv -LiteralPath (Join-Path $OutputDirectory 'process-samples.csv') -NoTypeInformation -Encoding utf8NoBOM
function Median($Values) { $sorted = @($Values | Sort-Object); return [double]$sorted[[math]::Floor($sorted.Count/2)] }
$summaries = foreach ($phase in @('idle-before','read-load','idle-after')) {
    $rows = @($samples | Where-Object Phase -eq $phase)
    [pscustomobject]@{ Phase=$phase; Samples=$rows.Count;
        MedianPrivateMiB=[math]::Round((Median $rows.PrivateBytes)/1MB,2);
        PeakPrivateMiB=[math]::Round(($rows.PrivateBytes | Measure-Object -Maximum).Maximum/1MB,2);
        MedianWorkingSetMiB=[math]::Round((Median $rows.WorkingSetBytes)/1MB,2);
        PeakWorkingSetMiB=[math]::Round(($rows.WorkingSetBytes | Measure-Object -Maximum).Maximum/1MB,2);
        MedianThreads=Median $rows.Threads; PeakThreads=($rows.Threads | Measure-Object -Maximum).Maximum;
        CpuSeconds=[math]::Round($rows[-1].CpuSeconds-$rows[0].CpuSeconds,4) }
}
$report = [pscustomobject]@{ ProcessId=$ProcessId; Port=$Port; SampleIntervalMs=250;
    Phases=@($summaries); Load=(Get-Content -LiteralPath $loadFile -Raw | ConvertFrom-Json) }
$report | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $OutputDirectory 'report.json') -Encoding utf8NoBOM
$summaries | Format-Table -AutoSize
$report.Load | Select-Object count,failureCount,medianMs,p95Ms,elapsedMs
