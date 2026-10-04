param([string]$Test = "")
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$Backend = Join-Path $Root "stage34_media_backend"
if (Test-Path "E:\Program Files\Java\jdk-17\bin\java.exe") {
    $env:JAVA_HOME = "E:\Program Files\Java\jdk-17"
}
if ($env:JAVA_HOME) { $env:PATH = "$env:JAVA_HOME\bin;$env:PATH" }
$Maven = if (Get-Command mvn -ErrorAction SilentlyContinue) { "mvn" } elseif (Test-Path "E:\apache-maven-3.9.11\bin\mvn.cmd") { "E:\apache-maven-3.9.11\bin\mvn.cmd" } else { throw "未找到 Maven" }
$TestTemp = Join-Path $Backend "target\test-tmp"
New-Item -ItemType Directory -Path $TestTemp -Force | Out-Null
$TempArgument = $TestTemp.Replace("\", "/")
# Windows 上 JUnit 和 JDK 本地 socket 均使用项目内的临时目录。
$Arguments = @("-q", "-DargLine=-Djava.io.tmpdir=$TempArgument -Djdk.net.unixdomain.tmpdir=$TempArgument", "test")
if ($Test) { $Arguments = @("-Dtest=$Test") + $Arguments }
Push-Location $Backend
try {
    & $Maven @Arguments
    if ($LASTEXITCODE -ne 0) { throw "后端测试失败，请查看 target/surefire-reports" }
} finally { Pop-Location }
