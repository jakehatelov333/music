#requires -Version 7.0
<#
.SYNOPSIS
Inspect the project or verify selected modules without cleanup commands.
.EXAMPLE
& ./workflows/scripts/check.ps1 -Mode Verify -Target client -Build
#>
[CmdletBinding()]
param(
    [ValidateSet('Inspect', 'Verify')]
    [string] $Mode = 'Inspect',
    [ValidateSet('all', 'client', 'admin', 'server')]
    [string] $Target = 'all',
    [switch] $Build,
    [switch] $Smoke,
    [switch] $Plan,
    [string] $JavaHome
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$repoRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$targets = if ($Target -eq 'all') { @('client', 'admin', 'server') } else { @($Target) }

if ($Plan) {
    if ($Mode -eq 'Inspect') {
        Write-Output 'Inspect: Git status, tool locations, local ports and HTTP smoke checks.'
    } else {
        foreach ($module in $targets) {
            switch ($module) {
                client { Write-Output 'client: vue-tsc --noEmit; node --test tests/*.test.mjs' }
                admin { Write-Output 'admin: tsc --noEmit; vue-tsc --noEmit --skipLibCheck; node --test tests/*.test.mjs' }
                server { Write-Output 'server: copy pom.xml + src; mvn -o -B -ntp test -Dtest=!RedisConnectionTest,!VibeMusicServerApplicationTests,!AgentOnlineEvalTest -Donline=false' }
            }
            if ($Build -and $module -ne 'server') {
                Write-Output ($module + ': vite build --outDir <new-run-directory> --emptyOutDir false; VITE_COMPRESSION=none')
            }
        }
        if ($Smoke) { Write-Output 'Also check local ports, pages and public API proxies.' }
    }
    exit 0
}

$runId = (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0, 8)
$runDir = Join-Path $repoRoot ('out/maintenance/' + $runId)
New-Item -ItemType Directory -Path $runDir | Out-Null
$checks = [System.Collections.Generic.List[object]]::new()
$report = [ordered]@{
    SchemaVersion = 1
    StartedAt = (Get-Date).ToString('o')
    FinishedAt = $null
    Mode = $Mode
    Target = $Target
    BuildRequested = [bool] $Build
    Repository = $repoRoot
    Git = $null
    Overall = 'running'
    Checks = @()
}

function Save-Report {
    $report.Checks = $checks.ToArray()
    $report | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $runDir 'report.json') -Encoding utf8
    $lines = [System.Collections.Generic.List[string]]::new()
    $lines.Add('# Local maintenance check')
    $lines.Add('')
    $lines.Add('- Started: ' + $report.StartedAt)
    $lines.Add('- Mode: ' + $Mode + '; target: ' + $Target)
    $lines.Add('- Overall: ' + $report.Overall)
    $lines.Add('')
    foreach ($check in $checks) {
        $lines.Add('- [' + $check.Status + '] ' + $check.Name + ': ' + $check.Detail)
        if ($check.Log) { $lines.Add('  Log: ' + $check.Log) }
    }
    Set-Content -LiteralPath (Join-Path $runDir 'report.md') -Value $lines.ToArray() -Encoding utf8
}

function Add-Check {
    param([string] $Name, [string] $Status, [string] $Detail, $ExitCode = $null, [string] $Log = '', [double] $Seconds = 0)
    $checks.Add([pscustomobject]@{
        Name = $Name; Status = $Status; Detail = $Detail
        ExitCode = $ExitCode; Seconds = [math]::Round($Seconds, 2); Log = $Log
    })
    Save-Report
    Write-Host ('[' + $Status.ToUpperInvariant() + '] ' + $Name + ': ' + $Detail)
}

function Find-Tool {
    param([string[]] $Names)
    foreach ($name in $Names) {
        $command = Get-Command $name -CommandType Application,ExternalScript -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($command) { return $command.Source }
    }
    return $null
}

function Invoke-CommandCheck {
    param(
        [string] $Name, [string] $Executable, [string[]] $Arguments,
        [string] $WorkingDirectory, [hashtable] $Environment = @{}
    )
    if (!$Executable) {
        Add-Check $Name 'blocked' 'Required executable is not available.'
        return $false
    }
    $logName = ('{0:D2}-' -f ($checks.Count + 1)) + ($Name -replace '[^A-Za-z0-9-]', '-') + '.log'
    $logPath = Join-Path $runDir $logName
    $savedEnvironment = @{}
    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    $commandExit = 1
    Push-Location -LiteralPath $WorkingDirectory
    try {
        foreach ($key in $Environment.Keys) {
            $savedEnvironment[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
            $value = if ($null -eq $Environment[$key]) { [NullString]::Value } else { $Environment[$key] }
            [Environment]::SetEnvironmentVariable($key, $value, 'Process')
        }
        $global:LASTEXITCODE = 0
        & $Executable @Arguments *> $logPath
        $commandExit = $LASTEXITCODE
    } catch {
        $_.Exception.Message | Add-Content -LiteralPath $logPath -Encoding utf8
    } finally {
        foreach ($key in $savedEnvironment.Keys) {
            # PowerShell can bind $null as an empty string; retain the absent/empty distinction.
            $value = if ($null -eq $savedEnvironment[$key]) { [NullString]::Value } else { $savedEnvironment[$key] }
            [Environment]::SetEnvironmentVariable($key, $value, 'Process')
        }
        Pop-Location
        $watch.Stop()
    }
    $status = if ($commandExit -eq 0) { 'passed' } else { 'failed' }
    Add-Check $Name $status ('Exit ' + $commandExit + '; see ' + $logName) $commandExit $logName $watch.Elapsed.TotalSeconds
    return ($commandExit -eq 0)
}

function Test-LocalServices {
    foreach ($port in @(3306, 6379, 9005, 8080, 8089, 8090)) {
        $client = [System.Net.Sockets.TcpClient]::new()
        try {
            $connected = $client.ConnectAsync('127.0.0.1', $port).Wait(800)
            if (!$connected) { throw 'Connection timed out.' }
            Add-Check ('port-' + $port) 'passed' 'Accepting TCP connections on localhost.'
        } catch {
            Add-Check ('port-' + $port) 'failed' 'Not reachable; this script does not start services.'
        } finally { $client.Dispose() }
    }
    $endpoints = @(
        @{ Name = 'minio-health'; Url = 'http://127.0.0.1:9005/minio/health/live'; Kind = 'health' },
        @{ Name = 'client-page'; Url = 'http://localhost:8090/'; Kind = 'html' },
        @{ Name = 'admin-page'; Url = 'http://localhost:8089/'; Kind = 'html' },
        @{ Name = 'server-api'; Url = 'http://localhost:8080/banner/getBannerList'; Kind = 'api' },
        @{ Name = 'client-api-proxy'; Url = 'http://localhost:8090/banner/getBannerList'; Kind = 'api' },
        @{ Name = 'admin-api-proxy'; Url = 'http://localhost:8089/api/banner/getBannerList'; Kind = 'api' }
    )
    foreach ($endpoint in $endpoints) {
        try {
            $response = Invoke-WebRequest -Uri $endpoint.Url -TimeoutSec 5 -NoProxy -MaximumRedirection 0
            if ($response.StatusCode -ne 200) { throw 'Expected HTTP 200.' }
            if ($endpoint.Kind -eq 'html' -and $response.Content -notmatch '<html') { throw 'Expected an HTML page.' }
            if ($endpoint.Kind -eq 'api') {
                $body = $response.Content | ConvertFrom-Json
                if ($null -eq $body.code -or $body.code -ne 0) { throw 'Expected API code 0.' }
            }
            Add-Check $endpoint.Name 'passed' ($endpoint.Url + ' returned the expected response.')
        } catch {
            Add-Check $endpoint.Name 'failed' ($endpoint.Url + ' failed the expected response check.')
        }
    }
}

function Test-Frontend {
    param([string] $Module)
    $projectDir = Join-Path $repoRoot ('vibe-music-' + $Module)
    if (!(Test-Path -LiteralPath (Join-Path $projectDir 'node_modules') -PathType Container)) {
        Add-Check ($Module + '-dependencies') 'blocked' 'node_modules is missing; install dependencies before verification.'
        return
    }
    $node = Find-Tool @('node.exe', 'node')
    $pnpm = Find-Tool @('pnpm.cmd', 'pnpm.ps1', 'pnpm')
    $modulePassed = $true
    if ($Module -eq 'admin') {
        $ok = Invoke-CommandCheck 'admin-typescript' $pnpm @('exec', 'tsc', '--noEmit') $projectDir
        $modulePassed = $modulePassed -and $ok
    }
    $vueArgs = @('exec', 'vue-tsc', '--noEmit')
    if ($Module -eq 'admin') { $vueArgs += '--skipLibCheck' }
    $ok = Invoke-CommandCheck ($Module + '-vue-types') $pnpm $vueArgs $projectDir
    $modulePassed = $modulePassed -and $ok
    $testFiles = @(Get-ChildItem -LiteralPath (Join-Path $projectDir 'tests') -Filter '*.test.mjs' -File | Sort-Object Name | ForEach-Object { $_.FullName })
    if ($testFiles.Count -eq 0) {
        Add-Check ($Module + '-tests') 'blocked' 'No test files found; not reporting an empty run as passed.'
        $modulePassed = $false
    } else {
        $ok = Invoke-CommandCheck ($Module + '-tests') $node (@('--test') + $testFiles) $projectDir
        $modulePassed = $modulePassed -and $ok
    }
    if ($Build) {
        if (!$modulePassed) {
            Add-Check ($Module + '-build') 'skipped' 'Type checks or tests did not pass.'
        } else {
            $buildDir = Join-Path $runDir ($Module + '-build')
            $null = Invoke-CommandCheck ($Module + '-build') $pnpm @('exec', 'vite', 'build', '--outDir', $buildDir, '--emptyOutDir', 'false') $projectDir @{
                VITE_COMPRESSION = 'none'; NODE_OPTIONS = '--max-old-space-size=4096'; npm_lifecycle_event = ''
            }
        }
    }
}

function Test-Server {
    $maven = Find-Tool @('mvn.cmd', 'mvn')
    if (!$maven) { Add-Check 'server-maven' 'blocked' 'Maven is not available.'; return }
    $candidates = [System.Collections.Generic.List[string]]::new()
    if ($JavaHome) {
        $candidates.Add($JavaHome)
    } else {
        if ($env:JAVA_HOME) { $candidates.Add($env:JAVA_HOME) }
        $javaOnPath = Find-Tool @('java.exe', 'java')
        if ($javaOnPath) { $candidates.Add((Split-Path (Split-Path $javaOnPath -Parent) -Parent)) }
    }
    $selectedJdk = $null
    foreach ($candidate in $candidates) {
        $javaExecutable = Join-Path $candidate 'bin/java.exe'
        if (!(Test-Path -LiteralPath $javaExecutable -PathType Leaf) -or !(Test-Path -LiteralPath (Join-Path $candidate 'bin/javac.exe') -PathType Leaf)) { continue }
        $version = (& $javaExecutable -version 2>&1 | Out-String)
        if ($LASTEXITCODE -eq 0 -and $version -match 'version "(\d+)') {
            $major = [int] $matches[1]
            if ($major -ge 17 -and $major -le 21) { $selectedJdk = $candidate; break }
        }
    }
    if (!$selectedJdk) {
        Add-Check 'server-java' 'blocked' 'Provide -JavaHome pointing to a JDK 17-21 installation; no Java configuration was changed.'
        return
    }
    Add-Check 'server-java' 'passed' ('Using JDK: ' + $selectedJdk)
    $sourceDir = Join-Path $repoRoot 'vibe-music-server'
    $snapshotDir = Join-Path $runDir 'server-worktree'
    New-Item -ItemType Directory -Path $snapshotDir | Out-Null
    Copy-Item -LiteralPath (Join-Path $sourceDir 'pom.xml') -Destination (Join-Path $snapshotDir 'pom.xml')
    Copy-Item -LiteralPath (Join-Path $sourceDir 'src') -Destination (Join-Path $snapshotDir 'src') -Recurse
    Add-Check 'server-snapshot' 'passed' 'Copied only pom.xml and src; excluded .env, target and local Maven configuration.'
    $null = Invoke-CommandCheck 'server-offline-tests' $maven @(
        '-o', '-B', '-ntp', 'test',
        '-Dtest=!RedisConnectionTest,!VibeMusicServerApplicationTests,!AgentOnlineEvalTest', '-Donline=false'
    ) $snapshotDir @{
        JAVA_HOME = $selectedJdk
        PATH = (Join-Path $selectedJdk 'bin') + [IO.Path]::PathSeparator + $env:PATH
        AI_EVAL_ONLINE = '0'
    }
}

try {
    $git = Find-Tool @('git.exe', 'git')
    if ($git) {
        $branch = & $git -C $repoRoot branch --show-current
        $commit = & $git -C $repoRoot rev-parse HEAD
        $workingTree = @(& $git -C $repoRoot status --short)
        $report.Git = [ordered]@{ Branch = $branch; Commit = $commit; WorkingTree = $workingTree }
        $null = Invoke-CommandCheck 'git-diff-check' $git @('-C', $repoRoot, 'diff', '--check') $repoRoot
    } else { Add-Check 'git' 'blocked' 'Git is not available.' }
    if ($Mode -eq 'Inspect') {
        foreach ($name in @('node', 'pnpm', 'mvn', 'java')) {
            $toolPath = Find-Tool @($name)
            if ($toolPath) { Add-Check ('tool-' + $name) 'passed' $toolPath }
            else { Add-Check ('tool-' + $name) 'blocked' 'Not available on PATH.' }
        }
        Test-LocalServices
    } else {
        foreach ($module in $targets) {
            if ($module -eq 'server') { Test-Server } else { Test-Frontend $module }
        }
        if ($Smoke) { Test-LocalServices }
    }
} catch {
    Add-Check 'runner' 'blocked' $_.Exception.Message
} finally {
    $report.FinishedAt = (Get-Date).ToString('o')
    $report.Overall = if (@($checks | Where-Object Status -eq 'failed').Count) { 'failed' }
        elseif (@($checks | Where-Object Status -eq 'blocked').Count) { 'blocked' }
        else { 'passed' }
    Save-Report
    Write-Host ('Report: ' + (Join-Path $runDir 'report.md'))
}

if ($report.Overall -eq 'failed') { exit 1 }
if ($report.Overall -eq 'blocked') { exit 2 }
exit 0
