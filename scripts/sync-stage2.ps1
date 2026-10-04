$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Source = Join-Path $Root "ai文旅自动生成项目"
$Target = Join-Path $Root "stage2_text_engine"
if (-not (Test-Path (Join-Path $Source "backend\user_materials.py"))) {
    throw "阶段二来源项目不完整：$Source"
}
# 同步源码；保留现有虚拟环境、密钥、测试及素材/索引。
foreach ($folder in @("backend", "frontend")) {
    $destination = Join-Path $Target $folder
    New-Item -ItemType Directory -Path $destination -Force | Out-Null
    Get-ChildItem -LiteralPath (Join-Path $Source $folder) -File |
        Where-Object { $_.Extension -in @(".py", ".txt", ".html", ".css", ".js") } |
        ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $destination -Force }
}
foreach ($file in @("run.py", "README.md", "api_docs.md", "requirements.md", ".env.example")) {
    Copy-Item -LiteralPath (Join-Path $Source $file) -Destination (Join-Path $Target $file) -Force
}
if (-not (Test-Path (Join-Path $Target "zj_wenlv_rag"))) {
    Copy-Item -LiteralPath (Join-Path $Source "zj_wenlv_rag") -Destination $Target -Recurse
}
Write-Host "阶段二源码已同步；.env、.venv 和现有素材保持不变。"
