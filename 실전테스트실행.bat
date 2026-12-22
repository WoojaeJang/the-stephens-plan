@echo off
setlocal
cd /d "%~dp0"
call gradlew.bat bootRun -Pshow=event-test --console=plain
if errorlevel 1 pause
