param([switch]$WhatIf)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$RuntimeDir = Join-Path $Root '.workbench-launcher'
$StopRequest = Join-Path $RuntimeDir 'stop.request'
$PortServices = @{
    8080  = '阶段二 Python API'
    8081  = '阶段三四 Java 后端'
    5173  = '工作台 Vite 前端'
    18189 = '旧版 ComfyUI SSH 隧道'
    18190 = '新版 ComfyUI SSH 隧道'
    18191 = '图片生成 ComfyUI SSH 隧道'
}
$TrackedIds = @('Stage2', 'Backend', 'Frontend', 'CloudOld', 'CloudNew', 'CloudImages',
    'Stage2.viewer', 'Backend.viewer', 'Controller')
$CurrentPath = Join-Path $PSScriptRoot 'start-workbench.ps1'
$Processes = @(Get-CimInstance Win32_Process)
$ByPid = @{}
foreach ($process in $Processes) { $ByPid[[int]$process.ProcessId] = $process }
$Targets = @{}
# Do not kill the closer, a controller invoking it, or their parent shells via /T.
# Each service and managed child is still discovered separately below.
$ProtectedIds = @{}
$ancestorId = $PID
while ($ancestorId -gt 0 -and $ByPid.ContainsKey($ancestorId) -and -not $ProtectedIds.ContainsKey($ancestorId)) {
    $ProtectedIds[$ancestorId] = $true
    $ancestorId = [int]$ByPid[$ancestorId].ParentProcessId
}

function Add-ProcessTree([int]$ProcessId, [string]$Reason) {
    $queue = New-Object 'System.Collections.Generic.Queue[int]'
    $queue.Enqueue($ProcessId)
    while ($queue.Count -gt 0) {
        $id = $queue.Dequeue()
        if ($ProtectedIds.ContainsKey($id) -or $Targets.ContainsKey($id) -or -not $ByPid.ContainsKey($id)) { continue }
        $item = $ByPid[$id]
        if ($item.Name -in @('explorer.exe', 'idea64.exe', 'Code.exe', 'devenv.exe')) { continue }
        try {
            $live = Get-Process -Id $id -ErrorAction Stop
            $started = $live.StartTime.ToUniversalTime().Ticks.ToString()
        } catch { continue }
        $Targets[$id] = [pscustomobject]@{
            Id = $id
            Name = $item.Name
            ParentId = [int]$item.ParentProcessId
            StartTicks = $started
            Reason = $Reason
        }
        foreach ($child in $Processes) {
            if ([int]$child.ParentProcessId -eq $id) { $queue.Enqueue([int]$child.ProcessId) }
        }
    }
}

function Add-ProjectLaunchWrappers([int]$ProcessId, [string]$Reason) {
    # Include intermediary cmd/node/pnpm shells created by npm/Vite, but stop at
    # IDEs and interactive shells so their unrelated sessions remain open.
    $current = $ProcessId
    $seen = @{}
    while ($ByPid.ContainsKey($current) -and -not $seen.ContainsKey($current)) {
        $seen[$current] = $true
        $item = $ByPid[$current]
        $parentId = [int]$item.ParentProcessId
        if ($ProtectedIds.ContainsKey($parentId)) { break }
        if (-not $ByPid.ContainsKey($parentId)) { break }
        $parent = $ByPid[$parentId]
        if ($parent.Name -in @('explorer.exe', 'idea64.exe', 'Code.exe', 'devenv.exe', 'powershell.exe', 'pwsh.exe')) { break }

        $wrapper = $parent.Name -in @('cmd.exe', 'node.exe', 'nodejs.exe', 'pnpm.exe', 'npm.exe')
        if (-not $wrapper) { break }

        Add-ProcessTree $parentId $Reason
        $current = $parentId
    }
}

function Get-JsonEndpoint([string]$Uri) {
    try {
        $response = Invoke-RestMethod -Uri $Uri -TimeoutSec 2
        if ($response -is [string]) { $response = $response | ConvertFrom-Json }
        return $response
    } catch { return $null }
}

function Get-PortPids([int]$Port) {
    try {
        return @(Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction Stop |
            Select-Object -ExpandProperty OwningProcess -Unique)
    } catch { return @() }
}

function Test-ComfyForward([string]$CommandLine) {
    # Match this project's SSH tunnels, including a custom local port.
    if ($CommandLine -notmatch '(?i)-L\s+"?127\.0\.0\.1:(\d+):127\.0\.0\.1:(\d+)') { return $false }
    $localPort = [int]$Matches[1]
    $remotePort = [int]$Matches[2]
    $knownLocalPort = $localPort -in @(18189, 18190, 18191)
    $knownCloudHost = $CommandLine -match '10\.11\.154\.(?:191|192)'
    return $remotePort -eq 8188 -and ($knownLocalPort -or $knownCloudHost)
}

function Stop-VerifiedProcess($Target) {
    # Re-check the process creation time immediately before acting, preventing PID reuse.
    try {
        $live = Get-Process -Id $Target.Id -ErrorAction Stop
        if ($live.StartTime.ToUniversalTime().Ticks.ToString() -ne $Target.StartTicks) {
            Write-Warning ("PID {0} 已被其他进程复用，保留该进程。" -f $Target.Id)
            return $false
        }
    } catch { return $true }

    if ($WhatIf) {
        Write-Host ("[WhatIf] 将关闭 {0} PID {1}（{2}）及其子进程" -f $Target.Name, $Target.Id, $Target.Reason)
        return $true
    }

    $info = New-Object Diagnostics.ProcessStartInfo
    $info.FileName = Join-Path $env:SystemRoot 'System32\taskkill.exe'
    $info.Arguments = '/PID ' + $Target.Id + ' /T /F'
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $killer = [Diagnostics.Process]::Start($info)
    $stdout = $killer.StandardOutput.ReadToEndAsync()
    $stderr = $killer.StandardError.ReadToEndAsync()
    if (-not $killer.WaitForExit(10000)) {
        try { $killer.Kill() } catch { }
        Write-Warning ("关闭 PID {0} 等待超时。" -f $Target.Id)
        return $false
    }
    if ($killer.ExitCode -ne 0) {
        $message = $stderr.Result.Trim()
        if ($message) { Write-Warning ("PID {0}：{1}" -f $Target.Id, $message) }
        return $false
    }
    Write-Host ("[已关闭] {0} PID {1}（{2}）及其子进程" -f $Target.Name, $Target.Id, $Target.Reason) -ForegroundColor Green
    return $true
}

try {
    Write-Host "AIGC 项目进程关闭器`n项目：$Root"
    if ($WhatIf) { Write-Host '预览模式：只列出目标，不会发送关闭请求或结束进程。' -ForegroundColor Yellow }

    $stage2 = Get-JsonEndpoint 'http://127.0.0.1:8080/api/health'
    if ($stage2.status -eq 'ok' -and $stage2.schema_version -eq '2.1') {
        foreach ($id in (Get-PortPids 8080)) {
            Add-ProcessTree $id $PortServices[8080]
            Add-ProjectLaunchWrappers $id $PortServices[8080]
        }
    }
    $backend = Get-JsonEndpoint 'http://127.0.0.1:8081/api/workbench/system/status'
    if ($backend.service -eq 'travel-video-workbench') {
        foreach ($id in (Get-PortPids 8081)) {
            Add-ProcessTree $id $PortServices[8081]
            Add-ProjectLaunchWrappers $id $PortServices[8081]
        }
    }
    try {
        $page = Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:5173/' -TimeoutSec 2
        if ($page.Content -match '<title>\s*AIGC 文旅短视频工作台\s*</title>' -and $page.Content -match '/src/main\.ts') {
            foreach ($id in (Get-PortPids 5173)) {
                Add-ProcessTree $id $PortServices[5173]
                Add-ProjectLaunchWrappers $id $PortServices[5173]
            }
        }
    } catch { }

    foreach ($process in $Processes) {
        $command = [string]$process.CommandLine
        $normalized = $command.Replace('/', '\')
        $inProject = $normalized.IndexOf($Root.TrimEnd('\'), [StringComparison]::OrdinalIgnoreCase) -ge 0
        $name = [string]$process.Name
        $isApp = $name -in @('java.exe', 'javaw.exe', 'python.exe', 'pythonw.exe', 'node.exe', 'nodejs.exe',
            'npm.exe', 'pnpm.exe', 'cmd.exe', 'uv.exe', 'uvicorn.exe', 'ffmpeg.exe')
        $isProjectShell = $name -in @('powershell.exe', 'pwsh.exe') -and
            $command -match '(?i)(scripts[\\/](?:start-workbench|workbench-console|workbench-worker|run-stage2|run-demo)\.ps1|stage34_media_backend[\\/](?:connect-comfyui(?:-new|-images)?\.ps1))'
        if ($process.ProcessId -ne $PID -and $inProject -and ($isApp -or $isProjectShell)) {
            Add-ProcessTree ([int]$process.ProcessId) '命令行属于本项目目录'
            Add-ProjectLaunchWrappers ([int]$process.ProcessId) '命令行属于本项目目录'
        }
        if ($process.Name -eq 'ssh.exe' -and (Test-ComfyForward $command)) {
            Add-ProcessTree ([int]$process.ProcessId) 'SSH ComfyUI 转发参数属于本项目'
        }
    }

    foreach ($id in $TrackedIds) {
        $stateFile = Join-Path $RuntimeDir ($id + '.json')
        if (-not (Test-Path -LiteralPath $stateFile)) { continue }
        try {
            $state = Get-Content -LiteralPath $stateFile -Raw -Encoding UTF8 | ConvertFrom-Json
            $tracked = $ByPid[[int]$state.ProcessId]
            if (-not $tracked -or $tracked.Name -notin @('powershell.exe', 'pwsh.exe')) { continue }
            $live = Get-Process -Id ([int]$state.ProcessId) -ErrorAction Stop
            $line = [string]$tracked.CommandLine
            if ($live.StartTime.ToUniversalTime().Ticks.ToString() -eq [string]$state.StartTicks -and
                ($line.IndexOf($CurrentPath, [StringComparison]::OrdinalIgnoreCase) -ge 0 -or
                 $line.IndexOf((Join-Path $PSScriptRoot 'workbench-worker.ps1'), [StringComparison]::OrdinalIgnoreCase) -ge 0)) {
                Add-ProcessTree ([int]$state.ProcessId) '一键启动记录的进程'
            }
        } catch { }
    }

    if (-not $WhatIf) {
        New-Item -ItemType Directory -Path $RuntimeDir -Force | Out-Null
        'shutdown' | Set-Content -LiteralPath $StopRequest -Encoding UTF8
    }
    if ($Targets.Count -eq 0) {
        Write-Host '没有发现正在运行的本项目服务、SSH 隧道或受管启动进程。' -ForegroundColor Yellow
    } else {
        $ordered = @($Targets.Values | Sort-Object @{Expression = {
            $depth = 0; $parent = $_.ParentId; $seen = @{}
            while ($parent -gt 0 -and $ByPid.ContainsKey($parent) -and -not $seen.ContainsKey($parent)) {
                $seen[$parent] = $true; $depth++; $parent = [int]$ByPid[$parent].ParentProcessId
            }
            $depth
        }; Descending = $true }, Id)
        $failed = @()
        foreach ($target in $ordered) {
            if (-not (Stop-VerifiedProcess $target)) {
                $failed += ("{0} PID {1}" -f $target.Name, $target.Id)
            }
        }
        if ($failed.Count) { Write-Warning ('以下进程未能确认关闭：' + ($failed -join ', ')) }
    }

    if (-not $WhatIf) {
        foreach ($id in $TrackedIds) {
            $stateFile = Join-Path $RuntimeDir ($id + '.json')
            if (Test-Path -LiteralPath $stateFile) {
                try { Remove-Item -LiteralPath $stateFile -ErrorAction Stop } catch { Write-Warning ("无法清理状态文件：$stateFile") }
            }
        }
        Start-Sleep -Milliseconds 500
        $remaining = @()
        foreach ($port in $PortServices.Keys) {
            $ids = @(Get-PortPids ([int]$port))
            foreach ($id in $ids) {
                $remaining += ("{0} (PID {1})" -f $PortServices[$port], $id)
            }
        }
        if ($remaining.Count) { Write-Warning ('仍有本项目服务在运行：' + ($remaining -join ', ')) }
        else { Write-Host '本项目已识别的前后端进程与 ComfyUI SSH 隧道均已关闭。' -ForegroundColor Green }
    }
} catch {
    Write-Host ("关闭脚本出错：" + $_.Exception.Message) -ForegroundColor Red
    throw
}

Start-Sleep -Milliseconds 300
