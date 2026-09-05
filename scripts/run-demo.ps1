$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Backend = Join-Path $Root "stage34_media_backend"
$Ffmpeg = Join-Path $Root "tools\ffmpeg.exe"

if (Test-Path "E:\Program Files\Java\jdk-17\bin\java.exe") {
    $env:JAVA_HOME = "E:\Program Files\Java\jdk-17"
} elseif (-not $env:JAVA_HOME) {
    throw "JAVA_HOME is not configured"
}
$JavaExe = Join-Path $env:JAVA_HOME "bin\java.exe"
if (-not (Test-Path $JavaExe)) {
    throw "Java executable not found: $JavaExe"
}

Push-Location $Backend
try {
    $dist = Join-Path $Root "workbench_ui\dist\index.html"
    if (-not (Test-Path $dist)) {
        Write-Host "Building Vue production bundle..."
        Push-Location (Join-Path $Root "workbench_ui")
        try {
            & pnpm install
            & pnpm build
        } finally {
            Pop-Location
        }
    }
    $jar = Join-Path $Backend "target\travel-video-backend-0.0.1-SNAPSHOT.jar"
    if (-not (Test-Path $jar)) {
        Write-Host "Building backend jar..."
        & mvn -o package -DskipTests
        if ($LASTEXITCODE -ne 0) {
            Write-Host "Offline build failed, trying online build..."
            & mvn package -DskipTests
        }
    }
    if (-not (Test-Path $Ffmpeg)) {
        throw "FFmpeg binary not found at $Ffmpeg"
    }
    $env:FFMPEG_PATH = $Ffmpeg
    Write-Host "Starting demo backend at http://127.0.0.1:8081"
    & $JavaExe -jar $jar --spring.profiles.active=demo
} finally {
    Pop-Location
}
