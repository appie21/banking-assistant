@echo off
setlocal
cd /d "%~dp0"
if not defined ANTHROPIC_API_KEY set /p ANTHROPIC_API_KEY=Paste your Anthropic API key (used in this window only, not saved): 
call gradlew.bat :assistant:run "--args=policyeval" --console=plain
echo.
echo Results are in modules\assistant\policy-eval.md
pause
