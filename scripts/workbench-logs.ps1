# Loading this file has no side effects. All paths are relative to the owning project.
function Get-WorkbenchLogPolicy([string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot)) {
    $settings = Get-Content -LiteralPath (Join-Path $ProjectRoot 'scripts\workbench-log-settings.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    foreach ($field in @('maxFileMegabytes', 'backupCount', 'retentionDays', 'maxTotalMegabytes', 'maintenanceIntervalSeconds')) {
        if ($null -eq $settings.$field -or [int]$settings.$field -lt 1) { throw "日志配置无效：$field" }
    }
    return [pscustomobject]@{
        Root = [IO.Path]::GetFullPath($ProjectRoot)
        MaxBytes = [long]$settings.maxFileMegabytes * 1MB
        BackupCount = [int]$settings.backupCount
        RetentionDays = [int]$settings.retentionDays
        TotalBytes = [long]$settings.maxTotalMegabytes * 1MB
        MaintenanceSeconds = [int]$settings.maintenanceIntervalSeconds
    }
}

function Test-SuccessfulPollingLine([string]$Line) {
    # Suppress only successful read-only polling; failed requests and task output remain visible.
    return $Line -match '(?i)"GET\s+/(?:api/health|api/workbench/(?:system/status|projects|image-jobs|text-engine/health)|system_stats)(?:[/?][^\s"]*)?\s+HTTP/[^"\s]+"\s+2\d\d\b'
}

function Write-WorkbenchServiceStatus([string]$Name, [bool]$Ready, [string]$Status,
    [string]$ConnectionError, [hashtable]$PreviousStates, $Policy) {
    $errorText = if ($Ready) { '' } else { $ConnectionError }
    $previous = $PreviousStates[$Name]
    if ($previous -and $previous.Status -eq $Status -and $previous.Error -eq $errorText) { return }
    $color = if ($Ready) { 'Green' } else { 'Yellow' }
    Write-Host ("[{0}] {1}：{2}" -f (Get-Date -Format 'HH:mm:ss'), $Name, $Status) -ForegroundColor $color
    $level = if ($Ready) { 'INFO' } else { 'ERROR' }
    $event = '{0:yyyy-MM-dd HH:mm:ss} [{1}] {2}：{3}' -f (Get-Date), $level, $Name, $Status
    if ($Ready -and $previous -and -not $previous.Ready) { $event += '；连接恢复' }
    if (-not $Ready -and $errorText) {
        $event += '；连接失败：' + $errorText
        Write-Warning ('连接失败：' + $errorText)
    }
    Write-WorkbenchLogLine (Join-Path $Policy.Root '.workbench-launcher\Status.log') $event $Policy
    $PreviousStates[$Name] = [pscustomobject]@{ Status = $Status; Error = $errorText; Ready = $Ready }
}

function Enter-WorkbenchLogLock($Policy) {
    $sha = [Security.Cryptography.SHA256]::Create()
    try { $key = [BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($Policy.Root.ToUpperInvariant()))).Replace('-', '').Substring(0, 24) }
    finally { $sha.Dispose() }
    $mutex = New-Object Threading.Mutex($false, ('Local\AIGCWorkbenchLogs-' + $key))
    try { $held = $mutex.WaitOne(5000) } catch [Threading.AbandonedMutexException] { $held = $true }
    if (-not $held) { $mutex.Dispose(); throw '等待日志写入锁超时。' }
    return $mutex
}

function Write-WorkbenchLogLine([string]$Path, [string]$Line, $Policy) {
    if (Test-SuccessfulPollingLine $Line) { return }
    $encoding = New-Object Text.UTF8Encoding($false)
    $bytes = $encoding.GetBytes($Line + "`r`n")
    if ($bytes.Length -gt $Policy.MaxBytes) {
        $safeLength = [Math]::Max(0, [Math]::Min($Line.Length, [int](($Policy.MaxBytes - 100) / 4)))
        $bytes = $encoding.GetBytes($Line.Substring(0, $safeLength) + ' [单条日志过长，已截断]' + "`r`n")
    }
    $mutex = Enter-WorkbenchLogLock $Policy
    try {
        New-Item -ItemType Directory -Path (Split-Path -Parent $Path) -Force | Out-Null
        if ((Test-Path -LiteralPath $Path) -and (Get-Item -LiteralPath $Path).Length + $bytes.Length -gt $Policy.MaxBytes) {
            for ($index = $Policy.BackupCount; $index -ge 1; $index--) {
                $archive = $Path + '.' + $index
                if (Test-Path -LiteralPath $archive) {
                    if ($index -eq $Policy.BackupCount) { Remove-Item -LiteralPath $archive -Force }
                    else { Move-Item -LiteralPath $archive -Destination ($Path + '.' + ($index + 1)) -Force }
                }
            }
            Move-Item -LiteralPath $Path -Destination ($Path + '.1') -Force
        }
        $stream = [IO.File]::Open($Path, [IO.FileMode]::Append, [IO.FileAccess]::Write,
            ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
        try { $stream.Write($bytes, 0, $bytes.Length); $stream.Flush() }
        finally { $stream.Dispose() }
    } finally { $mutex.ReleaseMutex(); $mutex.Dispose() }
}

function Invoke-WorkbenchLogMaintenance($Policy) {
    $mutex = Enter-WorkbenchLogLock $Policy
    try {
        $files = @()
        foreach ($relative in @('.workbench-launcher', 'logs', 'stage34_media_backend\logs', 'stage2_text_engine\logs')) {
            $directory = Join-Path $Policy.Root $relative
            if (Test-Path -LiteralPath $directory) {
                $files += @(Get-ChildItem -LiteralPath $directory -File | Where-Object { $_.Name -match '\.log(?:\.\d+)?$' })
            }
        }
        $cutoff = [DateTime]::UtcNow.AddDays(-$Policy.RetentionDays)
        $candidates = @($files | Where-Object {
            $_.Name -notmatch '^(?:Stage2|Backend|Frontend)\.(?:out|err)\.log$' -and
            $_.Name -notin @('Status.log', 'stage2.progress.log', 'application.log')
        } | Sort-Object LastWriteTimeUtc)
        $total = [long](($files | Measure-Object Length -Sum).Sum)
        foreach ($file in $candidates) {
            if ($file.LastWriteTimeUtc -lt $cutoff -or $total -gt $Policy.TotalBytes) {
                try { Remove-Item -LiteralPath $file.FullName -Force -ErrorAction Stop; $total -= $file.Length }
                catch [IO.IOException] { } # A current writer may be rolling this archive; try next time.
                catch [UnauthorizedAccessException] { }
            }
        }
    } finally { $mutex.ReleaseMutex(); $mutex.Dispose() }
}
