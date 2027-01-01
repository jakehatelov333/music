#requires -Version 7.0
<#
.SYNOPSIS
在独立目录离线打包并启动后端，默认使用适合本地使用的低内存预算。
.DESCRIPTION
不停止已有服务，不清理目录，不读取或复制 .env。未指定 JarPath 时复制源码离线打包；
打包不代替工作流的测试验收。依赖凭据由后端在原项目工作目录正常加载。
#>
[CmdletBinding()]
param(
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$JarPath,
    [ValidateSet('LowMemory', 'Default')][string]$Mode = 'LowMemory',
    [ValidateSet('G1', 'Serial')][string]$Collector = 'G1',
    [ValidateRange(1024, 65535)][int]$Port = 8080,
    [ValidateRange(128, 4096)][int]$HeapMiB = 256,
    [switch]$Diagnostics,
    [switch]$ReadOnlyProbe,
    [switch]$Plan
)
$ErrorActionPreference = 'Stop'
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$serverDir = Join-Path $repoRoot 'vibe-music-server'
if (!$JavaHome) { throw 'Provide -JavaHome pointing to a JDK 17-21 installation.' }
$javaExe = Join-Path $JavaHome 'bin/java.exe'
if (!(Test-Path -LiteralPath $javaExe -PathType Leaf)) { throw "Java executable not found: $javaExe" }
$versionText = (& $javaExe -version 2>&1 | Out-String)
if ($LASTEXITCODE -ne 0 -or $versionText -notmatch 'version "(17|18|19|20|21)\.') {
    throw 'This launcher requires a verified JDK 17-21.'
}
$jvmArgs = [Collections.Generic.List[string]]::new()
# 与原本本地 spring-boot:run 的快速启动编译设置保持一致。
$jvmArgs.Add('-XX:TieredStopAtLevel=1')
$jvmArgs.Add('-Dspring.devtools.restart.enabled=false')
$jvmArgs.Add('-Dspring.devtools.livereload.enabled=false')
if ($Mode -eq 'LowMemory') {
    $jvmArgs.Add('-Xms32m')
    $jvmArgs.Add("-Xmx${HeapMiB}m")
    $jvmArgs.Add($(if ($Collector -eq 'Serial') { '-XX:+UseSerialGC' } else { '-XX:+UseG1GC' }))
    $jvmArgs.Add('-XX:MinHeapFreeRatio=20')
    $jvmArgs.Add('-XX:MaxHeapFreeRatio=40')
    # 按四核预算计算内部 GC/解析器/网络池的默认规模，不设置系统 CPU 亲和性。
    $jvmArgs.Add('-XX:ActiveProcessorCount=4')
}
if ($Diagnostics) {
    $jvmArgs.Add('-XX:NativeMemoryTracking=summary')
    $jvmArgs.Add('-Xlog:gc')
}
if ($JarPath) {
    $JarPath = (Resolve-Path -LiteralPath $JarPath).Path
    if ($JarPath -match '[\r\n"]') { throw 'Unsupported characters in JarPath.' }
}
if ($Plan) {
    [pscustomobject]@{ Mode=$Mode; Collector=$Collector; Port=$Port; Java=$javaExe; Jar=$JarPath;
        BuildIsolatedSnapshot=(!$JarPath); JvmArguments=@($jvmArgs);
        Profile=$(if ($Mode -eq 'LowMemory') { 'low-memory' } else { 'default' });
        ReadOnlyProbe=[bool]$ReadOnlyProbe } | ConvertTo-Json -Depth 4
    return
}
# 先探测端口，避免为已有服务重复构建或启动。
$portProbe = [Net.Sockets.TcpClient]::new()
try {
    $portBusy = $portProbe.ConnectAsync('127.0.0.1', $Port).Wait(400) -and $portProbe.Connected
} catch { $portBusy = $false } finally { $portProbe.Dispose() }
if ($portBusy) { throw "Port $Port is already in use; existing service was preserved." }
$runDir = Join-Path $repoRoot ('out/backend-runs/' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Path $runDir | Out-Null
if (!$JarPath) {
    $maven = (Get-Command mvn.cmd -ErrorAction Stop).Source
    $snapshot = Join-Path $runDir 'server-worktree'
    New-Item -ItemType Directory -Path $snapshot | Out-Null
    Copy-Item -LiteralPath (Join-Path $serverDir 'pom.xml') -Destination (Join-Path $snapshot 'pom.xml')
    Copy-Item -LiteralPath (Join-Path $serverDir 'src') -Destination (Join-Path $snapshot 'src') -Recurse
    $previousJavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME','Process')
    $previousPath = $env:PATH
    Push-Location $snapshot
    try {
        $env:JAVA_HOME = $JavaHome
        $env:PATH = (Join-Path $JavaHome 'bin') + [IO.Path]::PathSeparator + $previousPath
        & $maven -o -B -ntp package -DskipTests -Donline=false *> (Join-Path $runDir 'package.log')
        if ($LASTEXITCODE -ne 0) { throw "Offline packaging failed; see $runDir/package.log" }
    } finally {
        Pop-Location
        $env:PATH = $previousPath
        [Environment]::SetEnvironmentVariable('JAVA_HOME', $(if ($null -eq $previousJavaHome) { [NullString]::Value } else { $previousJavaHome }), 'Process')
    }
    $JarPath = Join-Path $snapshot 'target/vibe-music-server-0.0.1-SNAPSHOT.jar'
}
if ($Mode -eq 'LowMemory') {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $jarArchive = [IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        if (!$jarArchive.GetEntry('BOOT-INF/classes/application-low-memory.yml')) {
            throw 'The supplied JAR does not contain the low-memory profile; rebuild current source.'
        }
    } finally { $jarArchive.Dispose() }
}
$appArgs = [Collections.Generic.List[string]]::new()
$appArgs.Add("--server.port=$Port")
if ($Mode -eq 'LowMemory') { $appArgs.Add('--spring.profiles.active=low-memory') }
else { $appArgs.Add('--spring.profiles.active=default') }
if ($ReadOnlyProbe) {
    # 隔离测量不执行管理员初始化或业务清理；正常启动保留原后台任务。
    $appArgs.Add('--app.admin-init.username=')
    $appArgs.Add('--app.admin-init.password=')
    foreach ($delay in @('song-upload.cleanup.initial-delay-ms','album-upload.cleanup.initial-delay-ms',
        'media-cleanup.retry-initial-delay-ms','account-cleanup.retry-initial-delay-ms',
        'ai.pending-action-sweep-initial-delay-ms','ai.trace.cleanup-initial-delay-ms')) {
        $appArgs.Add("--${delay}=86400000")
    }
}
$argsFile = Join-Path $runDir 'java.args'
$javaArgLines = @($jvmArgs) + @('-jar', ('"' + $JarPath.Replace('\','/') + '"')) + @($appArgs)
Set-Content -LiteralPath $argsFile -Value $javaArgLines -Encoding utf8NoBOM
$stdoutFile = Join-Path $runDir 'backend.log'
$stderrFile = Join-Path $runDir 'backend.err.log'
$backendProcess = Start-Process -FilePath $javaExe -ArgumentList ('"@' + $argsFile.Replace('\','/') + '"') `
    -WorkingDirectory $serverDir -WindowStyle Hidden -PassThru `
    -RedirectStandardOutput $stdoutFile -RedirectStandardError $stderrFile
$launch = [pscustomobject]@{ ProcessId=$backendProcess.Id; Port=$Port; Mode=$Mode; Collector=$Collector; Jar=$JarPath;
    Java=$javaExe; RunDirectory=$runDir; Diagnostics=[bool]$Diagnostics; ReadOnlyProbe=[bool]$ReadOnlyProbe }
$launch | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runDir 'launch.json') -Encoding utf8NoBOM
$deadline = [DateTime]::UtcNow.AddSeconds(90)
do {
    $backendProcess.Refresh()
    if ($backendProcess.HasExited) { throw "Backend exited with code $($backendProcess.ExitCode); see $runDir" }
    try {
        $health = Invoke-RestMethod -Uri "http://127.0.0.1:$Port/banner/getBannerList" -TimeoutSec 2 -NoProxy
        if ($health.code -eq 0) { $launch | ConvertTo-Json; return }
    } catch { }
    Start-Sleep -Milliseconds 500
} while ([DateTime]::UtcNow -lt $deadline)
throw "Backend did not become ready; process $($backendProcess.Id) and logs preserved at $runDir"
