$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Stage2 = Join-Path $Root "stage2_text_engine"
Push-Location $Stage2
try {
    if (-not (Test-Path ".venv\Scripts\python.exe")) {
        python -m venv .venv
    }
    & ".venv\Scripts\python.exe" -m pip install -r backend\requirements.txt
    Write-Host "Stage2 dependencies installed. Configure LLM_API_KEY then run scripts\run-stage2.ps1"
} finally {
    Pop-Location
}
