#requires -Version 7.0
<#
.SYNOPSIS
在新目录构建并启动本地管理端，不常驻开发插件或源码监听器。
.DESCRIPTION
保留原 pnpm dev 热更新入口。不会停止已有服务或清理目录；构建禁用压缩清理插件。
#>
[CmdletBinding()]
param(
    [string]$NodePath = (Get-Command node.exe -ErrorAction Stop).Source,
    [string]$BuildDirectory,
    [ValidateRange(1024,65535)][int]$Port = 8089,
    [switch]$Plan
)
$ErrorActionPreference = 'Stop'
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$projectDir = Join-Path $repoRoot 'vibe-music-admin'
$vite = Join-Path $projectDir 'node_modules/vite/bin/vite.js'
$previewConfig = Join-Path $PSScriptRoot 'admin-preview.config.mjs'
foreach ($file in @($NodePath, $vite, $previewConfig)) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Required file not found: $file" }
}
if ($BuildDirectory) {
    $BuildDirectory = (Resolve-Path -LiteralPath $BuildDirectory).Path
    foreach ($asset in @('index.html','platform-config.json')) {
        if (!(Test-Path -LiteralPath (Join-Path $BuildDirectory $asset) -PathType Leaf)) {
            throw "The supplied directory is not a complete admin build: missing $asset"
        }
    }
}
if ($Plan) {
    [pscustomobject]@{ Mode='Preview'; Port=$Port; Node=$NodePath; BuildDirectory=$BuildDirectory;
        BuildRequired=(!$BuildDirectory); WatchSource=$false; ApiProxy='http://localhost:8080' } | ConvertTo-Json
    return
}
$probe = [Net.Sockets.TcpClient]::new()
try { $busy = $probe.ConnectAsync('127.0.0.1',$Port).Wait(400) -and $probe.Connected }
catch { $busy=$false } finally { $probe.Dispose() }
if ($busy) { throw "Port $Port is already in use; existing service was preserved." }
$runDir = Join-Path $repoRoot ('out/admin-runs/' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Path $runDir | Out-Null
if (!$BuildDirectory) {
    $BuildDirectory = Join-Path $runDir 'build'
    $previous = @{}
    foreach ($key in @('VITE_COMPRESSION','npm_lifecycle_event')) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key,'Process')
    }
    Push-Location $projectDir
    try {
        $env:VITE_COMPRESSION='none'
        $env:npm_lifecycle_event=''
        & $NodePath --max-old-space-size=4096 $vite build --outDir $BuildDirectory --emptyOutDir false --manifest *> (Join-Path $runDir 'build.log')
        if ($LASTEXITCODE -ne 0) { throw "Admin build failed; see $runDir/build.log" }
    } finally {
        Pop-Location
        foreach ($key in $previous.Keys) {
            [Environment]::SetEnvironmentVariable($key, $(if ($null -eq $previous[$key]) { [NullString]::Value } else { $previous[$key] }), 'Process')
        }
    }
}
$arguments = @('--max-old-space-size=256', ('"'+$vite+'"'), 'preview', '--config', ('"'+$previewConfig+'"'),
    '--outDir', ('"'+$BuildDirectory+'"'), '--port', $Port, '--strictPort')
$server = Start-Process -FilePath $NodePath -ArgumentList $arguments -WorkingDirectory $projectDir -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runDir 'admin.log') -RedirectStandardError (Join-Path $runDir 'admin.err.log')
$launch = [pscustomobject]@{ ProcessId=$server.Id; Port=$Port; Mode='Preview'; Node=$NodePath;
    BuildDirectory=$BuildDirectory; RunDirectory=$runDir; WatchSource=$false }
$launch | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runDir 'launch.json') -Encoding utf8NoBOM
$deadline=[DateTime]::UtcNow.AddSeconds(30)
do {
    $server.Refresh()
    if ($server.HasExited) { throw "Admin preview exited; see $runDir" }
    try {
        $response=Invoke-WebRequest -Uri "http://127.0.0.1:$Port/" -NoProxy -TimeoutSec 2
        if ($response.StatusCode -eq 200 -and $response.Headers.'Content-Type' -match 'text/html') {
            $launch | ConvertTo-Json
            return
        }
    } catch { }
    Start-Sleep -Milliseconds 300
} while ([DateTime]::UtcNow -lt $deadline)
throw "Admin preview did not become ready; process $($server.Id) and logs preserved at $runDir"
