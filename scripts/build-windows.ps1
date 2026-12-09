# 生成 Windows 便携包（Readabook.exe + 内置运行时，免安装）
# 用法：pwsh scripts/build-windows.ps1 -JdkHome C:\tools\jdk-21 -JreHome C:\tools\jre-21
# 说明：jpackage 属于 JDK；运行镜像用 JRE 复用，避免再跑 jlink 裁剪。
param(
  [Parameter(Mandatory = $true)][string]$JdkHome,
  [Parameter(Mandatory = $true)][string]$JreHome
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Push-Location $root
try {
  $env:JAVA_HOME = $JdkHome
  & "$root\gradlew.bat" clean jar copyRuntimeLibs
  $lib = "$root\build\runtime-libs"
  $out = "$root\build\windows-app"
  Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue

  & "$JdkHome\bin\jpackage.exe" --type app-image --name Readabook --app-version 1.0.0 `
    --input $lib --main-jar read-abook-1.0.0.jar --main-class com.readabook.MainKt `
    --icon "$root\assets\app.ico" --runtime-image $JreHome --dest $out

  # 中文读取不依赖控制台编码，但统一写入参数避免默认字符集差异
  $cfg = "$out\Readabook\app\Readabook.cfg"
  (Get-Content $cfg) -replace '^\[JavaOptions\]$', "[JavaOptions]`njava-options=-Dfile.encoding=UTF-8" |
    Set-Content $cfg -Encoding ascii

  Copy-Item "$root\README.md", "$root\LICENSE", "$root\NOTICE", "$root\TRADEMARK.md" "$out\Readabook" -Force
  "done: $out\Readabook\Readabook.exe"
}
finally { Pop-Location }
