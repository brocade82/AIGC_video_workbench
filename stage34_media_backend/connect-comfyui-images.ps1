param(
    [string]$CloudHost = '10.11.154.191',
    [int]$SshPort = 20044,
    [string]$LoginName = 'lijinsong',
    [int]$LocalPort = 18191,
    [int]$RemotePort = 8188
)

$ErrorActionPreference = 'Stop'
$apiBase = 'http://127.0.0.1:' + $LocalPort
$occupied = Get-NetTCPConnection -LocalPort $LocalPort -State Listen -ErrorAction SilentlyContinue
if ($occupied) {
    try {
        $health = Invoke-RestMethod -Uri ($apiBase + '/system_stats') -TimeoutSec 5
        if ($health -is [string]) { $health = $health | ConvertFrom-Json }
        $models = Invoke-RestMethod -Uri ($apiBase + '/object_info/CheckpointLoaderSimple') -TimeoutSec 5
        if ($models -is [string]) { $models = $models | ConvertFrom-Json }
        if ($health.system.comfyui_version -and $models.CheckpointLoaderSimple) {
            Write-Host "Image ComfyUI is ready at $apiBase"
            exit 0
        }
    } catch { }
    throw "Local port $LocalPort is occupied and is not the expected image ComfyUI service."
}

$connectionDir = Join-Path $PSScriptRoot 'data/connections'
New-Item -ItemType Directory -Force -Path $connectionDir | Out-Null
$knownHostsFile = Join-Path $connectionDir 'image_cloud_known_hosts'
Write-Host "Connecting to image ComfyUI: $LoginName@$CloudHost SSH $SshPort -> $apiBase -> cloud $RemotePort"
Write-Host 'Enter your SSH password when prompted. Keep this window open while using AI image generation.'
Write-Host 'The password is not stored in this script or in the backend configuration.'

& ssh.exe -N -L ("127.0.0.1:" + $LocalPort + ":127.0.0.1:" + $RemotePort) `
    -o ExitOnForwardFailure=yes `
    -o ServerAliveInterval=30 `
    -o ServerAliveCountMax=3 `
    -o ConnectTimeout=8 `
    -o StrictHostKeyChecking=accept-new `
    -o ("UserKnownHostsFile=" + $knownHostsFile) `
    -o NumberOfPasswordPrompts=1 `
    -p $SshPort ("$LoginName@$CloudHost")
if ($LASTEXITCODE -ne 0) { throw "Image SSH tunnel exited with code $LASTEXITCODE" }
