@echo off
setlocal
cd /d "%~dp0"
call gradlew.bat bootRun -Pshow=rehearsal --console=plain
if errorlevel 1 pause
