@echo off
cd /d "%~dp0"
call gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain > build.log 2>&1
echo done> build.flag
