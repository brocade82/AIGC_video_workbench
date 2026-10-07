param(
    [ValidateSet('', 'Frontend', 'Stage2', 'Backend', 'CloudOld', 'CloudNew', 'CloudImages')]
    [string]$Component = '',
    [ValidateSet('OldAndNew', 'NewAndImages', 'All')]
    [string]$CloudMode = 'NewAndImages',
    [ValidateSet('', 'Stage2', 'Backend')]
    [string]$LogComponent = '',
    [switch]$StopOnly,
    [switch]$NoLogWindows,
    [switch]$CheckOnly,
    [switch]$NoBrowser,
    [ValidateRange(1, 3600)]
    [int]$StartupTimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$RuntimeDir = Join-Path $Root '.workbench-launcher'
$PowerShellExe = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
$Stage2Dir = Join-Path $Root 'stage2_text_engine'
$BackendDir = Join-Path $Root 'stage34_media_backend'
$FrontendDir = Join-Path $Root 'workbench_ui'
$PythonExe = Join-Path $Stage2Dir '.venv\Scripts\python.exe'
$Jar = Join-Path $BackendDir 'target\travel-video-backend-0.0.1-SNAPSHOT.jar'
$env:PYTHONUTF8 = '1'
$env:PYTHONUNBUFFERED = '1'
$ProgressPreference = 'SilentlyContinue'
[Console]::OutputEncoding = New-Object Text.UTF8Encoding($false)
$OutputEncoding = [Console]::OutputEncoding
. (Join-Path $PSScriptRoot 'workbench-build.ps1')
. (Join-Path $PSScriptRoot 'workbench-logs.ps1')
$script:ServiceConnectionErrors = @{}

if ($CheckOnly -and ($Component -or $LogComponent -or $StopOnly)) {
    throw '-CheckOnly 不能与 -Component、-LogComponent 或 -StopOnly 同时使用。'
}

function Find-CommandPath([string[]]$Names) {
    foreach ($name in $Names) {
        $command = Get-Command $name -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($command) { return $command.Source }
    }
    return $null
}

function Get-JavaPath {
    # Use the project's known JDK 17 first; newer JDKs can break its Lombok build.
    $candidates = @('E:\Program Files\Java\jdk-17\bin\java.exe')
    if ($env:JAVA_HOME) { $candidates += Join-Path $env:JAVA_HOME 'bin\java.exe' }
    $candidates += Find-CommandPath @('java.exe')
    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) { return $candidate }
    }
    throw '未找到 Java，请安装 JDK 17 并配置 JAVA_HOME。'
}

function Get-MavenPath {
    $maven = Find-CommandPath @('mvn.cmd', 'mvn.exe')
    if ($maven) { return $maven }
    if (Test-Path -LiteralPath 'E:\apache-maven-3.9.11\bin\mvn.cmd') {
        return 'E:\apache-maven-3.9.11\bin\mvn.cmd'
    }
    if (Test-Path -LiteralPath (Join-Path $BackendDir '.mvn\wrapper\maven-wrapper.properties')) {
        return Join-Path $BackendDir 'mvnw.cmd'
    }
    throw '未找到 Maven，请安装 Maven 并加入 PATH。'
}

function Invoke-Checked([string]$Executable, [string[]]$Arguments) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "命令执行失败（退出码 $LASTEXITCODE）：$Executable" }
}

function Get-Setting([string]$Name) {
    $value = [Environment]::GetEnvironmentVariable($Name)
    if ($value) { return $value }
    foreach ($file in @((Join-Path $BackendDir '.env'), (Join-Path $Root '.env'))) {
        if (-not (Test-Path -LiteralPath $file)) { continue }
        $match = Get-Content -LiteralPath $file -Encoding UTF8 |
            Where-Object { $_ -match ('^\s*' + [regex]::Escape($Name) + '\s*=') } |
            Select-Object -Last 1
        if ($null -ne $match) { return ($match -split '=', 2)[1].Trim() }
    }
    return ''
}

function Set-DefaultSetting([string]$Name, [string]$Value) {
    if (-not (Get-Setting $Name)) { [Environment]::SetEnvironmentVariable($Name, $Value, 'Process') }
}

function Start-Component {
    switch ($Component) {
        'Stage2' {
            Set-Location -LiteralPath $Stage2Dir
            if (-not (Test-Path -LiteralPath $PythonExe)) {
                $python = Find-CommandPath @('python.exe', 'py.exe')
                if (-not $python) { throw '未找到 Python，请安装 Python 3 并加入 PATH。' }
                Write-Host '首次运行：创建阶段二虚拟环境……'
                Invoke-Checked $python @('-m', 'venv', '.venv')
            }
            $probe = "import importlib.util,sys; modules=['fastapi','uvicorn','openai','numpy','sentence_transformers','langchain_community','langchain_text_splitters','langchain_huggingface','langchain_chroma','chromadb','multipart','dotenv','requests','PIL']; sys.exit(0 if all(importlib.util.find_spec(m) for m in modules) else 1)"
            & $PythonExe -c $probe
            if ($LASTEXITCODE -ne 0) {
                Write-Host '首次运行：安装阶段二依赖，可能需要几分钟……'
                Invoke-Checked $PythonExe @('-m', 'pip', 'install', '-r', 'backend\requirements.txt')
            }
            & $PythonExe -c "import importlib.util,sys; sys.exit(0 if importlib.util.find_spec('edge_tts') else 1)"
            if ($LASTEXITCODE -ne 0) { Invoke-Checked $PythonExe @('-m', 'pip', 'install', 'edge-tts') }
            Invoke-Checked $PythonExe @('run.py', '--no-reload', '--host', '127.0.0.1', '--port', '8080')
        }
        'Frontend' {
            Set-Location -LiteralPath $FrontendDir
            $node = Find-CommandPath @('node.exe')
            if (-not $node) { throw '未找到 Node.js，请安装 Node.js 并加入 PATH。' }
            $vite = Join-Path $FrontendDir 'node_modules\vite\bin\vite.js'
            if (-not (Test-Path -LiteralPath $vite)) {
                $manager = Find-CommandPath @('pnpm.cmd', 'npm.cmd')
                if (-not $manager) { throw '未找到 pnpm 或 npm。' }
                Write-Host '首次运行：安装前端依赖……'
                Invoke-Checked $manager @('install')
            }
            Invoke-Checked $node @($vite, '--host', '127.0.0.1', '--port', '5173', '--strictPort')
        }
        'Backend' {
            Set-Location -LiteralPath $BackendDir
            $java = Get-JavaPath
            $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $java)
            $env:PATH = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:PATH
            Ensure-BackendJar -BackendPath $BackendDir -JarPath $Jar `
                -StatePath (Join-Path $RuntimeDir 'Backend.build.json')
            if ($CloudMode -in @('OldAndNew', 'All')) {
                Set-DefaultSetting 'COMFYUI_CLOUD_BASE_URL' 'http://127.0.0.1:18189'
            }
            Set-DefaultSetting 'COMFYUI_NEW_CLOUD_BASE_URL' 'http://127.0.0.1:18190'
            if ($CloudMode -in @('NewAndImages', 'All')) {
                Set-DefaultSetting 'IMAGE_API_BASE_URL' 'http://127.0.0.1:18191'
            }
            $ffmpeg = Join-Path $Root 'tools\ffmpeg.exe'
            if ((Test-Path -LiteralPath $ffmpeg) -and -not (Get-Setting 'FFMPEG_PATH')) {
                $env:FFMPEG_PATH = $ffmpeg
            }
            # Full MySQL/API mode; the application's existing .env files are loaded by Spring.
            Invoke-Checked $java @('-jar', $Jar)
        }
        'CloudOld' { & (Join-Path $BackendDir 'connect-comfyui.ps1') }
        'CloudNew' { & (Join-Path $BackendDir 'connect-comfyui-new.ps1') }
        'CloudImages' { & (Join-Path $BackendDir 'connect-comfyui-images.ps1') }
    }
}

function Test-ServiceReady($Service) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $Service.Url -TimeoutSec 1
        if ($Service.Id -eq 'Frontend') { $ready = $response.Content -match 'vite' }
        else {
            $body = $response.Content | ConvertFrom-Json
            if ($body -is [string]) { $body = $body | ConvertFrom-Json }
            $ready = switch ($Service.Id) {
                'Stage2' { $body.status -eq 'ok' -and [bool]$body.schema_version }
                'Backend' { $body.service -eq 'travel-video-workbench' }
                default { [bool]$body.system.comfyui_version }
            }
        }
        $script:ServiceConnectionErrors[$Service.Id] = if ($ready) { '' } else { '响应不符合预期的服务格式' }
        return $ready
    } catch { $script:ServiceConnectionErrors[$Service.Id] = $_.Exception.Message; return $false }
}

function Test-PortListening([int]$Port) {
    $listeners = [System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
    return [bool]($listeners | Where-Object { $_.Port -eq $Port })
}

function Get-Worker($Service) {
    $stateFile = Join-Path $RuntimeDir ($Service.Id + '.json')
    if (-not (Test-Path -LiteralPath $stateFile)) { return $null }
    try {
        $state = Get-Content -LiteralPath $stateFile -Raw -Encoding UTF8 | ConvertFrom-Json
        $process = Get-Process -Id $state.ProcessId -ErrorAction Stop
        if ($process.StartTime.ToUniversalTime().Ticks.ToString() -ne $state.StartTicks) { return $null }
        $details = Get-CimInstance Win32_Process -Filter ("ProcessId = " + $process.Id)
        $command = $details.CommandLine
        if ($command -match '-EncodedCommand\s+"?([A-Za-z0-9+/=]+)') {
            $command = [Text.Encoding]::Unicode.GetString([Convert]::FromBase64String($Matches[1])).Replace("''", "'")
        }
        $workerPath = Join-Path $PSScriptRoot 'workbench-worker.ps1'
        if ($command -and ($command.IndexOf($PSCommandPath, [StringComparison]::OrdinalIgnoreCase) -ge 0 -or
            $command.IndexOf($workerPath, [StringComparison]::OrdinalIgnoreCase) -ge 0)) {
            return $process
        }
    } catch { }
    return $null
}

function Launch-Worker($Service) {
    $failureFile = Join-Path $RuntimeDir ($Service.Id + '.failed')
    if (Test-Path -LiteralPath $failureFile) { Remove-Item -LiteralPath $failureFile }
    # -File passes the quoted path directly, preserving Chinese, spaces and apostrophes.
    $options = @{
        FilePath = $PowerShellExe
        ArgumentList = @('-NoLogo', '-NoProfile', '-OutputFormat', 'Text', '-ExecutionPolicy', 'Bypass',
            '-File', ('"' + $PSCommandPath + '"'), '-Component', $Service.Id, '-CloudMode', $CloudMode)
        WorkingDirectory = $Root
        PassThru = $true
        WindowStyle = 'Hidden'
    }
    if ($Service.Interactive) {
        # SSH needs a visible console for passwords and first-use host-key confirmation.
        $options.WindowStyle = 'Normal'
    } else {
        $options.ArgumentList = @('-NoLogo', '-NoProfile', '-ExecutionPolicy', 'Bypass',
            '-File', ('"' + (Join-Path $PSScriptRoot 'workbench-worker.ps1') + '"'),
            '-Component', $Service.Id, '-CloudMode', $CloudMode)
    }
    $process = Start-Process @options
    @{
        ProcessId = $process.Id
        StartTicks = $process.StartTime.ToUniversalTime().Ticks.ToString()
    } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $RuntimeDir ($Service.Id + '.json')) -Encoding UTF8
    return $process
}

if ($Component) {
    try {
        if ($Component -like 'Cloud*') { $Host.UI.RawUI.WindowTitle = "AIGC - $Component" }
        Start-Component
        exit 0
    } catch {
        $_.Exception.Message | Set-Content -LiteralPath (Join-Path $RuntimeDir ($Component + '.failed')) -Encoding UTF8
        Write-Host ("启动失败：" + $_.Exception.Message) -ForegroundColor Red
        if ($Component -like 'Cloud*') { Read-Host '按回车关闭此窗口' | Out-Null }
        exit 1
    }
}

# The controller and independent log windows share these startup/state functions.
. (Join-Path $PSScriptRoot 'workbench-console.ps1')
