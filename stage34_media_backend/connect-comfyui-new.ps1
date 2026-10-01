$ErrorActionPreference = 'Stop'

$apiUrl = 'http://127.0.0.1:18190/system_stats'
try {
    $health = Invoke-RestMethod -Uri $apiUrl -TimeoutSec 3
    if ($health.system.comfyui_version) {
        Write-Host "New ComfyUI tunnel is ready at http://127.0.0.1:18190"
        exit 0
    }
} catch {
    # Start the tunnel below when no healthy ComfyUI endpoint is listening.
}

Write-Host 'Connecting to the new cloud ComfyUI instance. Enter the SSH password when prompted.'
Write-Host 'Keep this window open while the Stage 3/4 backend uses the new instance.'
& ssh.exe -N -L 127.0.0.1:18190:127.0.0.1:8188 `
    -o ExitOnForwardFailure=yes `
    -o ServerAliveInterval=30 `
    -o ConnectTimeout=8 `
    -p 20084 root@10.11.154.192
if ($LASTEXITCODE -ne 0) {
    throw "SSH tunnel exited with code $LASTEXITCODE"
}
