# Guided setup for Pixel Dock on Windows 10/11 (PowerShell). Safe to re-run.
#   powershell -ExecutionPolicy Bypass -File scripts\setup.ps1          check tools, make local.properties, build, install
#   powershell -ExecutionPolicy Bypass -File scripts\setup.ps1 -Check   only check tools + phone
# NOTE: written for Windows but not yet tested on a real Windows PC. If a step fails, AGENTS.md has fixes.
# Secrets you type are written ONLY to local.properties (git-ignored). Press Enter to skip any of them.
param([switch]$Check)
$ErrorActionPreference = "Continue"
Set-Location (Join-Path $PSScriptRoot "..")
$script:Fail = $false
function Ok($m)  { Write-Host "  [ok] $m" -ForegroundColor Green }
function Bad($m, $fix) { Write-Host "  [x] $m`n      fix: $fix" -ForegroundColor Red; $script:Fail = $true }

Write-Host "1/4 Checking tools"
# Java 17
$java = $null
if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) { $java = "$env:JAVA_HOME\bin\java.exe" }
else {
  $cand = Get-ChildItem "C:\Program Files\Microsoft\jdk-17*","C:\Program Files\Eclipse Adoptium\jdk-17*","C:\Program Files\Java\jdk-17*" -ErrorAction SilentlyContinue | Select-Object -First 1
  if ($cand) { $env:JAVA_HOME = $cand.FullName; $java = "$($cand.FullName)\bin\java.exe" }
}
if ($java) { Ok "Java 17 ($env:JAVA_HOME)" } else { Bad "Java 17 not found" "winget install Microsoft.OpenJDK.17  (then open a new PowerShell window)" }
# adb
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
if (Test-Path "$sdk\platform-tools") { $env:PATH += ";$sdk\platform-tools" }
if (Get-Command adb -ErrorAction SilentlyContinue) { Ok "adb" } else { Bad "adb not found" "winget install Google.PlatformTools  (then open a new PowerShell window)" }
# Android SDK platform 35
if (Test-Path "$sdk\platforms\android-35") { Ok "Android SDK platform 35 ($sdk)" }
else { Bad "Android SDK 35 missing at $sdk" "install Android Studio (winget install Google.AndroidStudio), open it once and let it install the SDK; or download 'command line tools' from developer.android.com/studio and run: sdkmanager --sdk_root=`"$sdk`" `"platforms;android-35`" `"build-tools;35.0.0`"" }

Write-Host "2/4 Checking the phone"
if (Get-Command adb -ErrorAction SilentlyContinue) {
  adb start-server 2>$null | Out-Null
  $state = (adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\S" } | Select-Object -First 1) -replace "^\S+\s+",""
  switch -Regex ($state) {
    "^device"       { Ok "phone connected: $((adb shell getprop ro.product.model).Trim())" }
    "unauthorized"  { Bad "phone found but not allowed" "unlock the phone and tap Allow on the 'Allow USB debugging?' popup, then re-run" }
    "^$"            { Bad "no phone found" "turn on Developer options + USB debugging, use a data cable, plug in. Some phones also need their maker's USB driver on Windows (Google USB driver or the maker's page)." }
    default         { Bad "phone state: $state" "unplug, re-plug and re-run" }
  }
}
if ($script:Fail) { Write-Host "`nFix the [x] items above, then run setup.ps1 again."; exit 1 }
if ($Check) { Write-Host "All good."; exit 0 }

Write-Host "3/4 Settings (local.properties, never committed)"
if (-not (Test-Path local.properties)) {
  $lines = Get-Content local.properties.example
  $sdkFwd = $sdk -replace "\\","/"
  $lines = $lines | ForEach-Object { if ($_ -match "^sdk\.dir=") { "sdk.dir=$sdkFwd" } else { $_ } }
  function SetP($k,$v) { $script:lines = $script:lines | ForEach-Object { if ($_ -match "^$([regex]::Escape($k))=") { "$k=$v" } else { $_ } } }
  Write-Host "  Everything below is optional. Press Enter to skip a feature."
  $v = Read-Host "  Spotify Client ID (from developer.spotify.com)"; if ($v) { SetP "spotify.clientId" $v }
  $v = Read-Host "  Smart bulb device ID (Tuya / Smart Life)";      if ($v) { SetP "tuya.devId" $v }
  $s = Read-Host "  Smart bulb local key (hidden as you type)" -AsSecureString
  $v = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))
  if ($v) { SetP "tuya.localKey" ($v -replace "\\","\\\\") }
  $lines = $lines | Where-Object { $_ -notmatch "=YOUR_" }
  [IO.File]::WriteAllLines("$PWD\local.properties", $lines)
  Ok "wrote local.properties"
} else { Ok "local.properties already exists, leaving it alone" }

Write-Host "4/4 Building, testing and installing (first run downloads a lot; a few minutes)"
for ($i = 1; $i -le 3; $i++) {
  & .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --no-daemon -q
  if ($LASTEXITCODE -eq 0) { break }
  Write-Host "build attempt $i failed" -ForegroundColor Yellow
}
if ($LASTEXITCODE -ne 0) { Write-Host "Build failed. See AGENTS.md > Troubleshooting."; exit 1 }
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n dev.pixeldock/.MainActivity
Write-Host "`nDone. Pixel Dock should be open on your phone. Put it on its side in a stand."
Write-Host "Live game FPS is Mac-only today; see docs/WINDOWS-COLLECTOR.md."
