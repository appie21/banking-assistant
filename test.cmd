@echo off
cd /d "%~dp0"
call gradlew.bat test --console=plain > test.log 2>&1
echo done> test.flag
