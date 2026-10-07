param(
    [ValidateSet('Frontend', 'Stage2', 'Backend')][string]$Component,
    [ValidateSet('OldAndNew', 'NewAndImages', 'All')][string]$CloudMode = 'NewAndImages'
)
$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$RuntimeDir = Join-Path $Root '.workbench-launcher'
. (Join-Path $PSScriptRoot 'workbench-logs.ps1')
$policy = Get-WorkbenchLogPolicy $Root
$child = $null
$exitCode = 1
try {
    Invoke-WorkbenchLogMaintenance $policy
    $info = New-Object Diagnostics.ProcessStartInfo
    $info.FileName = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
    $info.Arguments = '-NoLogo -NoProfile -OutputFormat Text -ExecutionPolicy Bypass -File "' +
        (Join-Path $PSScriptRoot 'start-workbench.ps1') + '" -Component ' + $Component + ' -CloudMode ' + $CloudMode
    $info.WorkingDirectory = $Root
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = New-Object Text.UTF8Encoding($false)
    $info.StandardErrorEncoding = $info.StandardOutputEncoding
    $child = [Diagnostics.Process]::Start($info)
    $streams = @(
        @{ Reader = $child.StandardOutput; Task = $child.StandardOutput.ReadLineAsync(); Path = (Join-Path $RuntimeDir ($Component + '.out.log')); Done = $false },
        @{ Reader = $child.StandardError; Task = $child.StandardError.ReadLineAsync(); Path = (Join-Path $RuntimeDir ($Component + '.err.log')); Done = $false }
    )
    $nextMaintenance = [DateTime]::UtcNow.AddSeconds($policy.MaintenanceSeconds)
    while (@($streams | Where-Object { -not $_.Done }).Count) {
        foreach ($stream in $streams) {
            # Drain at most 200 lines per stream so stderr and housekeeping are not starved.
            for ($count = 0; $count -lt 200 -and -not $stream.Done -and $stream.Task.IsCompleted; $count++) {
                $line = $stream.Task.GetAwaiter().GetResult()
                if ($null -eq $line) { $stream.Done = $true; break }
                Write-WorkbenchLogLine $stream.Path $line $policy
                $stream.Task = $stream.Reader.ReadLineAsync()
            }
        }
        if ([DateTime]::UtcNow -ge $nextMaintenance) {
            Invoke-WorkbenchLogMaintenance $policy
            $nextMaintenance = [DateTime]::UtcNow.AddSeconds($policy.MaintenanceSeconds)
        }
        Start-Sleep -Milliseconds 50
    }
    $child.WaitForExit()
    $exitCode = $child.ExitCode
} catch {
    New-Item -ItemType Directory -Path $RuntimeDir -Force | Out-Null
    $_.Exception.Message | Set-Content -LiteralPath (Join-Path $RuntimeDir ($Component + '.failed')) -Encoding UTF8
    Write-WorkbenchLogLine (Join-Path $RuntimeDir ($Component + '.err.log')) ('ERROR 日志工作进程失败：' + $_.Exception.Message) $policy
    # A logging failure must not leave an unmanaged server behind.
    if ($child -and -not $child.HasExited) {
        & (Join-Path $env:SystemRoot 'System32\taskkill.exe') /PID $child.Id /T /F | Out-Null
    }
} finally { if ($child) { $child.Dispose() } }
exit $exitCode
