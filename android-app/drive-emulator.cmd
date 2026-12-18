@echo off
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0drive-emulator.ps1" > drive.log 2>&1
