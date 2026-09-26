$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Stage2 = Join-Path $Root "stage2_text_engine"
Push-Location $Stage2
try {
    if (-not (Test-Path ".venv\Scripts\python.exe")) {
        throw "Stage2 venv missing. Run scripts\setup-stage2.ps1 first."
    }
    $rootEnv = Join-Path $Root ".env"
    $stage2Env = Join-Path $Stage2 ".env"
    if (-not $env:LLM_API_KEY -and -not (Test-Path $rootEnv) -and -not (Test-Path $stage2Env)) {
        Write-Host "LLM_API_KEY not set. Stage2 will start, but /api/generate needs a key."
    }
    & ".venv\Scripts\python.exe" run.py
} finally {
    Pop-Location
}
