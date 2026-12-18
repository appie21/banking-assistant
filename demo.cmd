@echo off
cd /d "%~dp0"
call gradlew.bat :assistant:run "--args=demo" -q --console=plain > demo.log 2>&1
echo done> demo.flag
