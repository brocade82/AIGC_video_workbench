# Shared by the launcher and its offline verification; loading this file does not build anything.
function Get-BackendSourceFingerprint([string]$BackendPath) {
    $base = [IO.Path]::GetFullPath($BackendPath).TrimEnd('\', '/')
    $files = @()
    foreach ($directory in @('src\main', '.mvn')) {
        $path = Join-Path $base $directory
        if (Test-Path -LiteralPath $path) {
            $files += @(Get-ChildItem -LiteralPath $path -File -Recurse)
        }
    }
    foreach ($name in @('pom.xml', 'mvnw.cmd')) {
        $path = Join-Path $base $name
        if (Test-Path -LiteralPath $path) { $files += Get-Item -LiteralPath $path }
    }
    if (-not (Test-Path -LiteralPath (Join-Path $base 'pom.xml'))) {
        throw "后端 pom.xml 不存在：$base"
    }
    $manifest = New-Object Text.StringBuilder
    foreach ($file in ($files | Sort-Object FullName)) {
        $relative = $file.FullName.Substring($base.Length + 1).Replace('\', '/')
        $digest = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash
        [void]$manifest.AppendLine($relative + ':' + $digest)
    }
    $sha = [Security.Cryptography.SHA256]::Create()
    try {
        return [BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($manifest.ToString()))).Replace('-', '')
    } finally { $sha.Dispose() }
}

function Get-BackendBuildStatus([string]$BackendPath, [string]$JarPath, [string]$StatePath) {
    $fingerprint = Get-BackendSourceFingerprint $BackendPath
    $reason = ''
    if (-not (Test-Path -LiteralPath $JarPath)) { $reason = '后端 JAR 不存在' }
    elseif (-not (Test-Path -LiteralPath $StatePath)) { $reason = '首次校验后端构建，需要确认 JAR 与当前源码一致' }
    else {
        try {
            $state = Get-Content -LiteralPath $StatePath -Raw -Encoding UTF8 | ConvertFrom-Json
            $jarInfo = Get-Item -LiteralPath $JarPath
            if ($state.SourceFingerprint -ne $fingerprint) { $reason = '后端源码或配置已变化' }
            elseif ([string]$state.JarWriteTicks -ne $jarInfo.LastWriteTimeUtc.Ticks.ToString() -or
                [string]$state.JarLength -ne $jarInfo.Length.ToString()) { $reason = '后端 JAR 已被其他构建替换' }
        } catch { $reason = '后端构建校验记录无效' }
    }
    return [pscustomobject]@{ NeedsBuild = [bool]$reason; Reason = $reason; SourceFingerprint = $fingerprint }
}

function Ensure-BackendJar([string]$BackendPath, [string]$JarPath, [string]$StatePath) {
    $status = Get-BackendBuildStatus -BackendPath $BackendPath -JarPath $JarPath -StatePath $StatePath
    if (-not $status.NeedsBuild) {
        Write-Host '后端构建校验通过，使用当前 JAR。'
        return
    }
    $maven = Get-MavenPath
    Write-Host ("{0}，正在重新打包阶段三四……" -f $status.Reason)
    # clean removes obsolete classes when a Java source or resource has been deleted.
    Push-Location -LiteralPath $BackendPath
    try {
        & $maven '-o' 'clean' 'package' '-DskipTests'
        if ($LASTEXITCODE -ne 0) { Invoke-Checked $maven @('clean', 'package', '-DskipTests') }
    } finally { Pop-Location }
    if (-not (Test-Path -LiteralPath $JarPath)) { throw "未生成后端 JAR：$JarPath" }
    if ((Get-BackendSourceFingerprint $BackendPath) -ne $status.SourceFingerprint) {
        throw '打包期间后端源码发生变化，请完成修改后重新启动。'
    }
    $jarInfo = Get-Item -LiteralPath $JarPath
    New-Item -ItemType Directory -Path (Split-Path -Parent $StatePath) -Force | Out-Null
    @{
        SourceFingerprint = $status.SourceFingerprint
        JarWriteTicks = $jarInfo.LastWriteTimeUtc.Ticks.ToString()
        JarLength = $jarInfo.Length.ToString()
    } | ConvertTo-Json | Set-Content -LiteralPath $StatePath -Encoding UTF8
    Write-Host '后端重新打包完成，将启动最新版本。'
}
