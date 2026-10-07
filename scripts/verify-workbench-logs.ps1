$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'workbench-logs.ps1')
$checks = 0
function Assert-Logs([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
    $script:checks++
    Write-Host ("[通过] " + $Message)
}
$parent = Join-Path $projectRoot '.workbench-launcher'
$fixture = Join-Path $parent ('log-verification-' + [Guid]::NewGuid().ToString('N') + ' 中文目录')
try {
    $testScripts = Join-Path $fixture 'scripts'
    New-Item -ItemType Directory -Path $testScripts -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'workbench-log-settings.json') -Destination $testScripts
    $policy = Get-WorkbenchLogPolicy $fixture
    $policy.MaxBytes = 512
    $policy.BackupCount = 3
    $log = Join-Path $fixture '.workbench-launcher\Stage2.out.log'
    $ok = 'INFO: 127.0.0.1 - "GET /api/health HTTP/1.1" 200 OK'
    $failed = 'INFO: 127.0.0.1 - "GET /api/health HTTP/1.1" 503 Service Unavailable'
    Write-WorkbenchLogLine $log $ok $policy
    Assert-Logs (-not (Test-Path -LiteralPath $log)) '成功状态轮询不创建日志'
    Write-WorkbenchLogLine $log $failed $policy
    Assert-Logs ((Get-Content -LiteralPath $log -Raw -Encoding UTF8).Contains('503')) '失败的状态请求会保存日志'
    for ($index = 0; $index -lt 30; $index++) { Write-WorkbenchLogLine $log (('中文任务进度' * 12) + $index) $policy }
    Write-WorkbenchLogLine $log ('连接失败' * 1000) $policy
    $logs = @(Get-ChildItem -LiteralPath (Split-Path -Parent $log) -File)
    Assert-Logs ($logs.Count -le 4) '滚动日志最多保留指定数量的备份'
    Assert-Logs (@($logs | Where-Object { $_.Length -gt 512 }).Count -eq 0) '中文和过长单条日志都遵守字节上限'
    Assert-Logs ((Get-Content -LiteralPath $log -Raw -Encoding UTF8).Contains('已截断')) '过长记录保留明确的截断提示'
    $expired = $log + '.3'
    (Get-Item -LiteralPath $expired).LastWriteTimeUtc = [DateTime]::UtcNow.AddDays(-8)
    Invoke-WorkbenchLogMaintenance $policy
    Assert-Logs (-not (Test-Path -LiteralPath $expired)) '自动清理超过保留期限的备份'
    $dataFile = Join-Path $fixture 'logs\keep.json'
    New-Item -ItemType Directory -Path (Split-Path -Parent $dataFile) -Force | Out-Null
    '项目数据' | Set-Content -LiteralPath $dataFile -Encoding UTF8
    (Get-Item -LiteralPath $dataFile).LastWriteTimeUtc = [DateTime]::UtcNow.AddDays(-30)
    $policy.TotalBytes = 700
    Invoke-WorkbenchLogMaintenance $policy
    $remaining = @(Get-ChildItem -LiteralPath (Split-Path -Parent $log) -File)
    Assert-Logs (($remaining | Measure-Object Length -Sum).Sum -le 700) '总量超限时优先删除旧备份'
    Assert-Logs (Test-Path -LiteralPath $log) '总量清理保留当前日志'
    Assert-Logs (Test-Path -LiteralPath $dataFile) '日志清理不会删除项目数据'

    $previous = @{}
    $statusLog = Join-Path $fixture '.workbench-launcher\Status.log'
    $policy.MaxBytes = 4096
    Write-WorkbenchServiceStatus '阶段二' $true '在线' '' $previous $policy
    $length = (Get-Item -LiteralPath $statusLog).Length
    1..20 | ForEach-Object { Write-WorkbenchServiceStatus '阶段二' $true '在线' '' $previous $policy }
    Assert-Logs ((Get-Item -LiteralPath $statusLog).Length -eq $length) '重复在线状态不继续追加日志'
    Write-WorkbenchServiceStatus '阶段二' $false '未连接' '连接超时' $previous $policy
    $length = (Get-Item -LiteralPath $statusLog).Length
    1..20 | ForEach-Object { Write-WorkbenchServiceStatus '阶段二' $false '未连接' '连接超时' $previous $policy }
    Assert-Logs ((Get-Item -LiteralPath $statusLog).Length -eq $length) '相同连接失败只记录一次'
    Write-WorkbenchServiceStatus '阶段二' $true '在线' '' $previous $policy
    $events = Get-Content -LiteralPath $statusLog -Raw -Encoding UTF8
    Assert-Logs ($events.Contains('连接失败：连接超时') -and $events.Contains('连接恢复')) '连接失败原因和恢复都有记录'

    # Exercise the real process pump with a stub component; no service or external API is started.
    foreach ($name in @('workbench-worker.ps1', 'workbench-logs.ps1')) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination $testScripts
    }
    $stub = @'
param($Component, $CloudMode)
[Console]::OutputEncoding = New-Object Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding
1..300 | ForEach-Object { [Console]::WriteLine('INFO "GET /api/health HTTP/1.1" 200 OK') }
[Console]::WriteLine('任务完成：中文正常输出')
[Console]::Error.WriteLine('ERROR 连接失败：诊断信息')
exit 7
'@
    [IO.File]::WriteAllText((Join-Path $testScripts 'start-workbench.ps1'), $stub, (New-Object Text.UTF8Encoding($true)))
    $powershell = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
    & $powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $testScripts 'workbench-worker.ps1') -Component Backend
    Assert-Logs ($LASTEXITCODE -eq 7) '日志工作进程保留子进程退出码'
    $stdout = Get-Content -LiteralPath (Join-Path $fixture '.workbench-launcher\Backend.out.log') -Raw -Encoding UTF8
    $stderr = Get-Content -LiteralPath (Join-Path $fixture '.workbench-launcher\Backend.err.log') -Raw -Encoding UTF8
    Assert-Logs (-not $stdout.Contains('GET /api/health')) '实际管道捕获过滤连续成功的健康检查'
    Assert-Logs ($stdout.Contains('中文正常输出')) '实际管道捕获保留中文任务信息'
    Assert-Logs ($stderr.Contains('连接失败')) '实际管道捕获保留错误输出'
    Write-Host ("日志验证完成：{0} 项检查通过。" -f $script:checks) -ForegroundColor Green
} finally {
    $resolved = [IO.Path]::GetFullPath($fixture)
    $prefix = [IO.Path]::GetFullPath($parent).TrimEnd('\') + '\'
    if ($resolved.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase) -and
        (Split-Path -Leaf $resolved) -like 'log-verification-*') {
        Remove-Item -LiteralPath $resolved -Recurse -Force -ErrorAction SilentlyContinue
    }
}
