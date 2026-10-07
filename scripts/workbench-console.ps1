# Loaded by start-workbench.ps1; this file is not a standalone entry point.
$LauncherFile = Join-Path $PSScriptRoot 'start-workbench.ps1'
$StopRequest = Join-Path $RuntimeDir 'stop.request'
$script:InputText = ''
$services = @(
    [pscustomobject]@{ Id = 'Stage2'; Name = '阶段二'; Port = 8080; Url = 'http://127.0.0.1:8080/api/health'; Interactive = $false },
    [pscustomobject]@{ Id = 'Backend'; Name = '阶段三四'; Port = 8081; Url = 'http://127.0.0.1:8081/api/workbench/system/status'; Interactive = $false },
    [pscustomobject]@{ Id = 'Frontend'; Name = '前端'; Port = 5173; Url = 'http://127.0.0.1:5173/@vite/client'; Interactive = $false }
)
if ($CloudMode -in @('OldAndNew', 'All')) {
    $services += [pscustomobject]@{ Id = 'CloudOld'; Name = '云连接 - 旧视频'; Port = 18189; Url = 'http://127.0.0.1:18189/system_stats'; Interactive = $true }
}
$services += [pscustomobject]@{ Id = 'CloudNew'; Name = '云连接 - 新视频'; Port = 18190; Url = 'http://127.0.0.1:18190/system_stats'; Interactive = $true }
if ($CloudMode -in @('NewAndImages', 'All')) {
    $services += [pscustomobject]@{ Id = 'CloudImages'; Name = '云连接 - 图片生成'; Port = 18191; Url = 'http://127.0.0.1:18191/system_stats'; Interactive = $true }
}

function Save-WindowState($Process, [string]$Id) {
    @{ ProcessId = $Process.Id; StartTicks = $Process.StartTime.ToUniversalTime().Ticks.ToString() } |
        ConvertTo-Json | Set-Content -LiteralPath (Join-Path $RuntimeDir ($Id + '.json')) -Encoding UTF8
}

function Get-ManagedProcess([string]$Id) { return Get-Worker ([pscustomobject]@{ Id = $Id }) }

function Read-ConsoleCommand {
    # Reading keys without Read-Host keeps status checks and log streaming running.
    try {
        if ([Console]::IsInputRedirected) { return $null }
        while ([Console]::KeyAvailable) {
            $key = [Console]::ReadKey($true)
            if ($key.Key -eq [ConsoleKey]::Enter) {
                [Console]::WriteLine()
                $value = $script:InputText.Trim().ToLowerInvariant()
                $script:InputText = ''
                return $value
            }
            if ($key.Key -eq [ConsoleKey]::Backspace) {
                if ($script:InputText.Length) {
                    $script:InputText = $script:InputText.Substring(0, $script:InputText.Length - 1)
                    [Console]::Write("`b `b")
                }
            } elseif (-not [char]::IsControl($key.KeyChar)) {
                $script:InputText += $key.KeyChar
                [Console]::Write($key.KeyChar)
            }
        }
    } catch { }
    return $null
}

function Request-WorkbenchStop {
    New-Item -ItemType Directory -Path $RuntimeDir -Force | Out-Null
    'q' | Set-Content -LiteralPath $StopRequest -Encoding UTF8
}

function Handle-ControllerCommand {
    $command = Read-ConsoleCommand
    if ($command -in @('q', 'quit', 'exit')) { Request-WorkbenchStop; return $true }
    if ($command -eq 's') {
        foreach ($service in $services) {
            $status = if ($lastStatus.ContainsKey($service.Id)) { $lastStatus[$service.Id] } else { '等待检查' }
            Write-Host ("{0}：{1}" -f $service.Name, $status)
        }
    }
    return $false
}

function Stop-WorkbenchServices {
    # Every shutdown entry uses the same project/process identity checks.
    & (Join-Path $PSScriptRoot 'stop-workbench.ps1')
}

function Test-FullShutdownRequested {
    if (-not (Test-Path -LiteralPath $StopRequest)) { return $false }
    return (Get-Content -LiteralPath $StopRequest -Raw -Encoding UTF8).Trim() -eq 'shutdown'
}

function Open-LogWindow($Service) {
    $id = $Service.Id + '.viewer'
    if (Get-ManagedProcess $id) { return }
    $process = Start-Process -FilePath $PowerShellExe -WorkingDirectory $Root -WindowStyle Normal -PassThru `
        -ArgumentList @('-NoLogo', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', ('"' + $LauncherFile + '"'),
            '-LogComponent', $Service.Id, '-CloudMode', $CloudMode)
    Save-WindowState $process $id
}

function Write-LiveLine([string]$Line) {
    if ($Line -match '(?i)\bERROR\b|\bException\b|Traceback|失败') { Write-Host $Line -ForegroundColor Red }
    elseif ($Line -match '(?i)\bWARN(?:ING)?\b|警告') { Write-Host $Line -ForegroundColor Yellow }
    else { Write-Host $Line }
}

function Show-ComponentLog {
    $service = $services | Where-Object { $_.Id -eq $LogComponent } | Select-Object -First 1
    $Host.UI.RawUI.WindowTitle = "AIGC - $($service.Name)实时日志"
    Write-Host ("{0}实时日志 | {1}" -f $service.Name, $Root) -ForegroundColor Cyan
    Write-Host '输入 q 并回车：关闭本项目的全部服务和云连接。关闭本日志窗口只关闭日志显示。'
    Write-Host '------------------------------------------------------------'
    $readers = @{}
    $everManaged = $false
    $externalNotice = $false
    $lastWorker = ''
    $lastHealth = ''
    $nextHealth = [DateTime]::MinValue
    $fileStamps = @{}
    try {
        while (-not (Test-Path -LiteralPath $StopRequest)) {
            $inputCommand = Read-ConsoleCommand
            if ($inputCommand -in @('q', 'quit', 'exit')) {
                Request-WorkbenchStop
                if (-not (Get-ManagedProcess 'Controller')) { Stop-WorkbenchServices }
                break
            }
            $worker = Get-ManagedProcess $service.Id
            $failureFile = Join-Path $RuntimeDir ($service.Id + '.failed')
            if (-not $worker -and -not $everManaged -and (Test-Path -LiteralPath $failureFile) -and -not (Test-ServiceReady $service)) {
                # A worker can fail before its log window opens; its error output still needs to be shown.
                $everManaged = $true
                Write-Host '阶段服务启动失败，下面显示最近一次启动的完整日志。' -ForegroundColor Red
            }
            if ($worker) {
                $everManaged = $true
                $workerStamp = $worker.StartTime.ToUniversalTime().Ticks.ToString()
                if ($lastWorker -ne $workerStamp) {
                    foreach ($reader in $readers.Values) { $reader.Dispose() }
                    $readers.Clear()
                    $lastWorker = $workerStamp
                }
            } elseif (-not $everManaged -and -not $externalNotice) {
                Write-Host '该服务没有本入口管理的运行进程；若由其他终端/IDEA启动，完整运行日志仍在原窗口。' -ForegroundColor Yellow
                Write-Host '本窗口持续监听服务状态。'
                Write-Host '下次用本入口启动阶段服务，即可在此实时查看标准输出与错误日志。'
                $externalNotice = $true
            }
            if ($everManaged) {
                foreach ($suffix in @('out', 'err')) {
                    $file = Join-Path $RuntimeDir ($service.Id + '.' + $suffix + '.log')
                    if (-not (Test-Path -LiteralPath $file)) { continue }
                    $fileInfo = Get-Item -LiteralPath $file
                    $stamp = $fileInfo.CreationTimeUtc.Ticks.ToString()
                    if ($readers.ContainsKey($suffix) -and ($fileInfo.Length -lt $readers[$suffix].BaseStream.Position -or $fileStamps[$suffix] -ne $stamp)) {
                        $readers[$suffix].Dispose()
                        $readers.Remove($suffix)
                    }
                    if (-not $readers.ContainsKey($suffix)) {
                        $stream = [IO.File]::Open($file, [IO.FileMode]::Open, [IO.FileAccess]::Read,
                            ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
                        $readers[$suffix] = New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8, $true)
                        $fileStamps[$suffix] = $stamp
                    }
                    for ($lineCount = 0; $lineCount -lt 200; $lineCount++) {
                        $line = $readers[$suffix].ReadLine()
                        if ($null -eq $line) { break }
                        if (-not (Test-SuccessfulPollingLine $line)) { Write-LiveLine $line }
                    }
                }
            }
            if ((Get-Date) -ge $nextHealth) {
                $health = if (Test-ServiceReady $service) { '在线' } elseif (Test-PortListening $service.Port) { '端口监听中，健康检查未通过' } else { '未运行' }
                if ($health -ne $lastHealth) {
                    Write-Host ("[{0}] {1}状态：{2}" -f (Get-Date -Format 'HH:mm:ss'), $service.Name, $health) -ForegroundColor Cyan
                    $lastHealth = $health
                }
                $nextHealth = (Get-Date).AddSeconds(5)
            }
            Start-Sleep -Milliseconds 200
        }
    } finally {
        foreach ($reader in $readers.Values) { $reader.Dispose() }
    }
}

if ($LogComponent) { Show-ComponentLog; exit 0 }
if ($StopOnly) {
    Stop-WorkbenchServices
    exit 0
}

$mutex = $null
$ownsMutex = $false
try {
    $Host.UI.RawUI.WindowTitle = 'AIGC 工作台总控 - q 回车一键关闭'
    Write-Host "AIGC 工作台总控`n项目目录：$Root`n云连接组合：$CloudMode" -ForegroundColor Cyan
    if ($CheckOnly) {
        Write-Host '仅检查，不启动/停止服务。'
        foreach ($service in $services) {
            $status = if (Test-ServiceReady $service) { '已在线' } elseif (Test-PortListening $service.Port) { '端口被占用，健康检查未通过' } else { '未启动' }
            Write-Host ("{0}（{1}）：{2}" -f $service.Name, $service.Port, $status)
        }
        Write-Host ('阶段二虚拟环境：' + (Test-Path -LiteralPath $PythonExe))
        Write-Host ('后端 JAR：' + (Test-Path -LiteralPath $Jar))
        $buildStatus = Get-BackendBuildStatus -BackendPath $BackendDir -JarPath $Jar `
            -StatePath (Join-Path $RuntimeDir 'Backend.build.json')
        $buildMessage = if ($buildStatus.NeedsBuild) { $buildStatus.Reason + '；下次启动后端时会重新打包' } else { '与当前源码一致' }
        Write-Host ('后端构建：' + $buildMessage)
        exit 0
    }
    $hash = [Security.Cryptography.SHA256]::Create()
    try { $key = [BitConverter]::ToString($hash.ComputeHash([Text.Encoding]::UTF8.GetBytes($Root.ToUpperInvariant()))).Replace('-', '').Substring(0, 24) }
    finally { $hash.Dispose() }
    $mutex = New-Object Threading.Mutex($false, ('Local\AIGCWorkbench-' + $key))
    try { $ownsMutex = $mutex.WaitOne(0) } catch [Threading.AbandonedMutexException] { $ownsMutex = $true }
    if (-not $ownsMutex) { Write-Host '总控窗口已经打开，请使用已有窗口。'; exit 0 }
    New-Item -ItemType Directory -Path $RuntimeDir -Force | Out-Null
    $logPolicy = Get-WorkbenchLogPolicy $Root
    Invoke-WorkbenchLogMaintenance $logPolicy
    $nextLogMaintenance = [DateTime]::UtcNow.AddSeconds($logPolicy.MaintenanceSeconds)
    if (Test-Path -LiteralPath $StopRequest) { Remove-Item -LiteralPath $StopRequest }
    Save-WindowState (Get-Process -Id $PID) 'Controller'
    Write-Host '阶段二、阶段三四会分别打开实时日志 PowerShell 窗口。'
    Write-Host '输入 q 并回车：一键关闭；输入 s 并回车：显示当前状态。' -ForegroundColor Yellow
    Write-Host 'SSH 密码请在对应云连接窗口输入。请保持总控窗口运行。'
    Write-Host "日志目录：$RuntimeDir`n"
    if (-not (Get-Setting 'DB_PASSWORD')) { Write-Warning '未配置 DB_PASSWORD，请检查项目 .env。' }
    if (-not (Test-PortListening 3306)) { Write-Warning 'MySQL 3306 未监听，阶段三四完整模式需要 MySQL。' }
    $lastStatus = @{}
    $lastReportedStates = @{}
    foreach ($service in $services) {
        $null = Handle-ControllerCommand
        if (Test-Path -LiteralPath $StopRequest) { break }
        $worker = Get-ManagedProcess $service.Id
        if ($worker) { Write-Host ("[复用进程] {0}（PID {1}）" -f $service.Name, $worker.Id) }
        elseif (Test-ServiceReady $service) { Write-Host ("[复用外部服务] {0}：{1}" -f $service.Name, $service.Port) }
        elseif (Test-PortListening $service.Port) {
            $lastStatus[$service.Id] = '端口被占用，健康检查未通过，保留现有进程'
            Write-Warning ("{0}：{1}" -f $service.Name, $lastStatus[$service.Id])
        } else {
            try { $null = Launch-Worker $service; Write-Host ("[已启动] {0}，等待就绪……" -f $service.Name) }
            catch { $lastStatus[$service.Id] = $_.Exception.Message; Write-Warning ("{0}：{1}" -f $service.Name, $_.Exception.Message) }
        }
        if (-not $NoLogWindows -and $service.Id -in @('Stage2', 'Backend')) { Open-LogWindow $service }
    }
    $browserOpened = [bool]$NoBrowser
    $deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
    $timeoutShown = $false
    $nextPoll = [DateTime]::MinValue
    :control while (-not (Test-Path -LiteralPath $StopRequest)) {
        if (Handle-ControllerCommand) { break }
        if ((Get-Date) -ge $nextPoll) {
            $ready = @{}
            foreach ($service in $services) {
                $null = Handle-ControllerCommand
                if (Test-Path -LiteralPath $StopRequest) { break control }
                $ready[$service.Id] = Test-ServiceReady $service
                $failureFile = Join-Path $RuntimeDir ($service.Id + '.failed')
                $status = if ($ready[$service.Id]) { '在线' }
                    elseif (Test-Path -LiteralPath $failureFile) { (Get-Content -LiteralPath $failureFile -Raw -Encoding UTF8).Trim() }
                    elseif (Get-ManagedProcess $service.Id) { '启动中 / 健康检查未通过' }
                    elseif (Test-PortListening $service.Port) { '端口被占用，健康检查未通过，保留现有进程' }
                    else { '未运行，请查看对应日志' }
                $connectionError = $script:ServiceConnectionErrors[$service.Id]
                $lastStatus[$service.Id] = $status
                Write-WorkbenchServiceStatus $service.Name $ready[$service.Id] $status $connectionError $lastReportedStates $logPolicy
            }
            if (-not $browserOpened -and $ready['Frontend'] -and $ready['Stage2'] -and $ready['Backend']) {
                try { Start-Process 'http://127.0.0.1:5173' }
                catch { Write-Warning '请手动打开 http://127.0.0.1:5173' }
                $browserOpened = $true
            }
            if (-not $timeoutShown -and (Get-Date) -gt $deadline) {
                if (@($ready.Values | Where-Object { -not $_ }).Count) { Write-Warning '部分服务尚未就绪。总控继续监听，可查看日志；q 回车随时关闭。' }
                $timeoutShown = $true
            }
            $nextPoll = (Get-Date).AddSeconds(3)
        }
        if ([DateTime]::UtcNow -ge $nextLogMaintenance) {
            Invoke-WorkbenchLogMaintenance $logPolicy
            $nextLogMaintenance = [DateTime]::UtcNow.AddSeconds($logPolicy.MaintenanceSeconds)
        }
        Start-Sleep -Milliseconds 200
    }
} catch {
    Write-Host ("总控错误：" + $_.Exception.Message) -ForegroundColor Red
} finally {
    if ($ownsMutex) {
        # A separate one-click closer has already taken responsibility for shutdown.
        if (-not (Test-FullShutdownRequested)) {
            Request-WorkbenchStop
            Stop-WorkbenchServices
        }
        $controllerState = Join-Path $RuntimeDir 'Controller.json'
        if (Test-Path -LiteralPath $controllerState) { Remove-Item -LiteralPath $controllerState }
        $mutex.ReleaseMutex()
    }
    if ($mutex) { $mutex.Dispose() }
}
