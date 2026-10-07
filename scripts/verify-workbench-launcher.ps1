# Offline regression checks. Real shutdown is exercised only against one isolated test worker.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'workbench-build.ps1')
$checks = 0

function Assert-Launcher([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
    $script:checks++
    Write-Host ("[通过] " + $Message)
}

$scriptFiles = @('start-workbench.ps1', 'workbench-console.ps1', 'stop-workbench.ps1', 'workbench-build.ps1')
foreach ($name in $scriptFiles) {
    $tokens = $null; $errors = $null
    [void][Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot $name), [ref]$tokens, [ref]$errors)
    Assert-Launcher (@($errors).Count -eq 0) ("脚本语法：$name")
}
foreach ($name in @('一键启动.bat', '一键关闭.bat')) {
    $wrapper = Get-Content -LiteralPath (Join-Path $projectRoot ('stage34_media_backend\' + $name)) -Raw -Encoding UTF8
    Assert-Launcher ($wrapper.Contains(('call "%~dp0..\' + $name + '" %*'))) ("阶段三四入口转发到根目录并保留参数：$name")
    Assert-Launcher (Test-Path -LiteralPath (Join-Path $projectRoot $name)) ("根目录入口存在：$name")
}

$fixtureParent = Join-Path $projectRoot '.workbench-launcher'
$fixture = Join-Path $fixtureParent ('verification-' + [Guid]::NewGuid().ToString('N') + ' 中文目录')
$backend = Join-Path $fixture 'backend'
$jar = Join-Path $backend 'target\backend.jar'
$state = Join-Path $fixture 'Backend.build.json'
$source = Join-Path $backend 'src\main\App.java'
$script:fakeMaven = Join-Path $backend 'fake-maven.cmd'
$worker = $null

try {
    New-Item -ItemType Directory -Path (Split-Path -Parent $source), (Split-Path -Parent $jar) -Force | Out-Null
    'pom' | Set-Content -LiteralPath (Join-Path $backend 'pom.xml') -Encoding UTF8
    'class App {}' | Set-Content -LiteralPath $source -Encoding UTF8
    $status = Get-BackendBuildStatus $backend $jar $state
    Assert-Launcher $status.NeedsBuild '缺少 JAR 时需要构建'
    'old jar' | Set-Content -LiteralPath $jar -Encoding UTF8
    Assert-Launcher (Get-BackendBuildStatus $backend $jar $state).NeedsBuild '首次校验不直接信任旧 JAR'

    # This command only writes test artifacts under its own directory; Maven is never invoked.
    @'
@echo off
echo built jar>"%~dp0target\backend.jar"
echo build>>"%~dp0build.count"
exit /b 0
'@ | Set-Content -LiteralPath $script:fakeMaven -Encoding ASCII
    function Get-MavenPath { return $script:fakeMaven }
    function Invoke-Checked([string]$Executable, [string[]]$Arguments) {
        & $Executable @Arguments
        if ($LASTEXITCODE -ne 0) { throw '模拟构建失败' }
    }
    Ensure-BackendJar $backend $jar $state
    Assert-Launcher (-not (Get-BackendBuildStatus $backend $jar $state).NeedsBuild) '打包后保存源码与 JAR 的校验记录'
    Ensure-BackendJar $backend $jar $state
    $buildCount = @(Get-Content -LiteralPath (Join-Path $backend 'build.count')).Count
    Assert-Launcher ($buildCount -eq 1) '源码未变化时不重复打包'

    $originalTime = (Get-Item -LiteralPath $source).LastWriteTimeUtc
    'class App { int changed; }' | Set-Content -LiteralPath $source -Encoding UTF8
    (Get-Item -LiteralPath $source).LastWriteTimeUtc = $originalTime
    Assert-Launcher (Get-BackendBuildStatus $backend $jar $state).NeedsBuild '即使时间戳未变也能识别源码内容变化'
    Ensure-BackendJar $backend $jar $state
    $extra = Join-Path $backend 'src\main\Extra.java'
    'class Extra {}' | Set-Content -LiteralPath $extra -Encoding UTF8
    Assert-Launcher (Get-BackendBuildStatus $backend $jar $state).NeedsBuild '新增源码会触发构建'
    Ensure-BackendJar $backend $jar $state
    Remove-Item -LiteralPath $extra
    Assert-Launcher (Get-BackendBuildStatus $backend $jar $state).NeedsBuild '删除源码会触发构建'
    Ensure-BackendJar $backend $jar $state
    'another jar' | Set-Content -LiteralPath $jar -Encoding UTF8
    Assert-Launcher (Get-BackendBuildStatus $backend $jar $state).NeedsBuild 'JAR 被替换会触发校验与构建'
    Ensure-BackendJar $backend $jar $state
    'local settings' | Set-Content -LiteralPath (Join-Path $backend '.env') -Encoding UTF8
    Assert-Launcher (-not (Get-BackendBuildStatus $backend $jar $state).NeedsBuild) '.env 不参与打包，不会导致不必要的构建'

    'broken record' | Set-Content -LiteralPath $state -Encoding UTF8
    Assert-Launcher (Get-BackendBuildStatus $backend $jar $state).NeedsBuild '损坏的校验记录不会放行旧 JAR'
    '@echo off', 'exit /b 1' | Set-Content -LiteralPath $script:fakeMaven -Encoding ASCII
    $buildFailed = $false
    try { Ensure-BackendJar $backend $jar $state } catch { $buildFailed = $true }
    Assert-Launcher $buildFailed '构建失败会抛出错误，不会继续启动旧 JAR'

    $testScripts = Join-Path $fixture 'scripts'
    New-Item -ItemType Directory -Path $testScripts -Force | Out-Null
    $closer = Join-Path $testScripts 'stop-workbench.ps1'
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'stop-workbench.ps1') -Destination $closer
    $workerScript = Join-Path $fixture 'worker.cjs'
    'setInterval(() => {}, 1000)' | Set-Content -LiteralPath $workerScript -Encoding ASCII
    $node = (Get-Command node.exe -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
    $worker = Start-Process -FilePath $node -ArgumentList @(('"' + $workerScript + '"')) -WindowStyle Hidden -PassThru
    $script:testWorkerId = $worker.Id
    $script:fixtureRoot = $fixture

    & {
        # Hide all real services from the copied closer, including the global SSH matching rules.
        function Get-CimInstance([string]$ClassName) {
            return @(CimCmdlets\Get-CimInstance -ClassName $ClassName | Where-Object {
                $_.ProcessId -eq $script:testWorkerId -or $_.ProcessId -eq $PID
            })
        }
        function Invoke-RestMethod { throw '离线测试禁用网络' }
        function Invoke-WebRequest { throw '离线测试禁用网络' }
        function Get-NetTCPConnection { return @() }

        . $closer -WhatIf
        Assert-Launcher ($Targets.Count -eq 1 -and $Targets.ContainsKey($script:testWorkerId)) '关闭预览只识别隔离测试进程'
        Assert-Launcher (-not $Targets.ContainsKey($PID)) '关闭器不会将自身列入关闭目标'
        Assert-Launcher (-not (Test-Path -LiteralPath (Join-Path $script:fixtureRoot '.workbench-launcher'))) 'WhatIf 不写关闭请求或状态文件'
        Assert-Launcher ([bool](Get-Process -Id $script:testWorkerId -ErrorAction SilentlyContinue)) 'WhatIf 不会结束进程'

        . $closer
        Assert-Launcher (-not (Get-Process -Id $script:testWorkerId -ErrorAction SilentlyContinue)) '实际关闭能结束隔离测试进程'
        Assert-Launcher ([bool](Get-Process -Id $PID -ErrorAction SilentlyContinue)) '关闭调用者仍然运行，能够完成后续清理'

        # Simulate a managed controller with a service child and a cmd parent.
        $ProtectedIds[10] = $true
        $ProtectedIds[11] = $true
        $Processes = @(
            [pscustomobject]@{ ProcessId = 10; ParentProcessId = 11; Name = 'powershell.exe' },
            [pscustomobject]@{ ProcessId = 11; ParentProcessId = 0; Name = 'cmd.exe' },
            [pscustomobject]@{ ProcessId = 20; ParentProcessId = 10; Name = 'java.exe' },
            [pscustomobject]@{ ProcessId = 21; ParentProcessId = 20; Name = 'ffmpeg.exe' }
        )
        $ByPid = @{}; $Targets = @{}
        foreach ($item in $Processes) { $ByPid[[int]$item.ProcessId] = $item }
        function Get-Process { return [pscustomobject]@{ StartTime = [DateTime]::UtcNow } }
        Add-ProcessTree 10 'controller'
        Add-ProcessTree 11 'parent shell'
        Assert-Launcher ($Targets.Count -eq 0) '父启动窗口不会被进程树关闭误伤'
        Add-ProcessTree 20 'backend'
        Add-ProjectLaunchWrappers 20 'backend'
        Assert-Launcher ($Targets.Count -eq 2 -and $Targets.ContainsKey(20) -and $Targets.ContainsKey(21)) '受保护父窗口下的服务及子进程仍能关闭'
    }
    Write-Host ("离线验证完成：{0} 项检查通过。" -f $script:checks) -ForegroundColor Green
} finally {
    if ($worker) {
        $live = Get-Process -Id $worker.Id -ErrorAction SilentlyContinue
        if ($live -and $live.StartTime.ToUniversalTime().Ticks -eq $worker.StartTime.ToUniversalTime().Ticks) {
            Stop-Process -Id $worker.Id -Force -ErrorAction SilentlyContinue
        }
    }
    # Delete only the unique fixture created by this verification run.
    $resolvedFixture = [IO.Path]::GetFullPath($fixture)
    $resolvedParent = [IO.Path]::GetFullPath($fixtureParent).TrimEnd('\') + '\'
    if ($resolvedFixture.StartsWith($resolvedParent, [StringComparison]::OrdinalIgnoreCase) -and
        (Split-Path -Leaf $resolvedFixture) -like 'verification-*') {
        Remove-Item -LiteralPath $resolvedFixture -Recurse -Force -ErrorAction SilentlyContinue
    }
}
