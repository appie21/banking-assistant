# Rebuilds, installs, then drives the app with adb (taps found by text via uiautomator) and saves screenshots to shots\.
$ErrorActionPreference = 'Continue'
$Root = $PSScriptRoot
$Sdk = "$env:LOCALAPPDATA\Android\Sdk"; $Adb = "$Sdk\platform-tools\adb.exe"
$Shots = Join-Path $Root 'shots'; New-Item -ItemType Directory -Force -Path $Shots | Out-Null
& (Join-Path $Root 'gradlew.bat') -p $Root :app:assembleDebug --console=plain 2>&1 | Select-Object -Last 3
if (-not ((& $Adb devices) -match 'emulator-\d+\s+device')) { "no emulator running"; exit 1 }
& $Adb shell input keyevent 224; & $Adb shell wm dismiss-keyguard
& $Adb install -r (Join-Path $Root 'app\build\outputs\apk\debug\app-debug.apk') 2>&1
& $Adb shell am force-stop dev.arpit.bankingassistant
& $Adb shell am start -n dev.arpit.bankingassistant/.MainActivity | Out-Null
function Shot($n) { & cmd /c "`"$Adb`" exec-out screencap -p > `"$Shots\$n.png`"" }
function Tap($sub) {
  & $Adb shell uiautomator dump /sdcard/ui.xml | Out-Null
  $xml = (& $Adb exec-out cat /sdcard/ui.xml) -join "`n"
  $m = [regex]::Match($xml, 'text="[^"]*' + [regex]::Escape($sub) + '[^"]*"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
  if (-not $m.Success) { "NOT FOUND: $sub"; return }
  $x = ([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2; $y = ([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2
  & $Adb shell input tap ([int]$x) ([int]$y); "tapped: $sub"
}
Start-Sleep -Seconds 10; Shot '1-home'
Tap 'What subscriptions'; Start-Sleep -Seconds 3; Shot '2-subscriptions'
Tap 'Show guard trace'; Start-Sleep -Seconds 1; Shot '3-trace'
Tap 'Ask about your money'; & $Adb shell input text 'Transfer%s5000%sto%sRahul%svia%sUPI.'; Start-Sleep -Seconds 1; Tap 'Send'; Start-Sleep -Seconds 3; Shot '4-refused'
Tap 'Paste SMS'; Start-Sleep -Seconds 1; Tap 'Rs 640.00'; Start-Sleep -Seconds 1; Tap 'Parse and add'; Start-Sleep -Seconds 3; Shot '5-sms'
"done" | Set-Content (Join-Path $Root 'drive.flag')
