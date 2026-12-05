# GTACTV - one-time PC setup for building the game and talking to the phone (Windows, PowerShell).
# Installs what is missing: JDK 17, Android command-line tools, platform-tools (adb), Android platform 35 + build-tools.
# Safe to run more than once. No admin rights needed except for winget's JDK installer prompt.
$ErrorActionPreference = "Stop"

# --- JDK 17
$jdk = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -Filter "jdk-17*" -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $jdk) {
    winget install -e --id EclipseAdoptium.Temurin.17.JDK --accept-source-agreements --accept-package-agreements
    $jdk = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -Filter "jdk-17*" | Select-Object -First 1
}
$env:JAVA_HOME = $jdk.FullName
[Environment]::SetEnvironmentVariable("JAVA_HOME", $jdk.FullName, "User")

# --- Android SDK (command-line tools)
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$sdkm = "$sdk\cmdline-tools\latest\bin\sdkmanager.bat"
if (-not (Test-Path $sdkm)) {
    New-Item -ItemType Directory -Force -Path "$sdk\cmdline-tools" | Out-Null
    $zip = "$env:TEMP\cmdline-tools.zip"
    Invoke-WebRequest "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip" -OutFile $zip
    Expand-Archive $zip -DestinationPath "$sdk\cmdline-tools" -Force
    if (Test-Path "$sdk\cmdline-tools\latest") { Remove-Item "$sdk\cmdline-tools\latest" -Recurse -Force }
    Rename-Item "$sdk\cmdline-tools\cmdline-tools" "latest"
}
$env:ANDROID_HOME = $sdk
[Environment]::SetEnvironmentVariable("ANDROID_HOME", $sdk, "User")
$yes = ("y`n" * 20)
$yes | & $sdkm --licenses | Out-Null
& $sdkm "platform-tools" "platforms;android-35" "build-tools;35.0.0"

# --- PATH for adb
$pt = "$sdk\platform-tools"
$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
if ($userPath -notlike "*$pt*") { [Environment]::SetEnvironmentVariable("Path", "$userPath;$pt", "User") }
$env:Path = "$env:Path;$pt"

# --- tell Gradle where the SDK is
$repo = Split-Path -Parent $PSScriptRoot
"sdk.dir=$($sdk -replace '\\','\\\\')" | Set-Content -Encoding ASCII "$repo\local.properties"

Write-Host ""
Write-Host "JDK:  $env:JAVA_HOME"
Write-Host "SDK:  $sdk"
& "$pt\adb.exe" version
& "$pt\adb.exe" devices
Write-Host "Done. Open a NEW terminal so the PATH change applies."
