# Builds the debug APK, starts an emulator if none is running, installs and launches the app, saves a screenshot.
$ErrorActionPreference = 'Continue'
$Root = $PSScriptRoot
$Sdk = "$env:LOCALAPPDATA\Android\Sdk"; $Adb = "$Sdk\platform-tools\adb.exe"
$cands = @("$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr") +
         (Get-ChildItem "$HOME\.jdks" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | ForEach-Object FullName)
foreach ($c in $cands) { if (Test-Path "$c\bin\java.exe") { $env:JAVA_HOME = $c; break } }
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$Shots = Join-Path $Root 'shots'; New-Item -ItemType Directory -Force -Path $Shots | Out-Null
& (Join-Path $Root 'gradlew.bat') -p $Root :app:assembleDebug --console=plain 2>&1 | Select-Object -Last 3
if (-not ((& $Adb devices) -match 'emulator-\d+\s+device')) {
  $avd = if (Test-Path "$HOME\.android\avd\Fintech_API37.ini") { 'Fintech_API37' } else { 'Pixel_9' }
  "starting emulator $avd"
  Start-Process "$Sdk\emulator\emulator.exe" -ArgumentList '-avd', $avd, '-no-snapshot', '-no-boot-anim', '-gpu', 'auto' | Out-Null
  & $Adb wait-for-device
  for ($i = 0; $i -lt 90; $i++) { if ((& $Adb shell getprop sys.boot_completed) -match '1') { break }; Start-Sleep -Seconds 3 }
}
& $Adb shell input keyevent 224; & $Adb shell wm dismiss-keyguard; & $Adb shell input keyevent 82
& $Adb install -r (Join-Path $Root 'app\build\outputs\apk\debug\app-debug.apk') 2>&1
& $Adb shell am start -n dev.arpit.bankingassistant/.MainActivity | Out-Null
Start-Sleep -Seconds 6
& cmd /c "`"$Adb`" exec-out screencap -p > `"$Shots\home.png`""
"done" | Set-Content (Join-Path $Root 'run.flag')
