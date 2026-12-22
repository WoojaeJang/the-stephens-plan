@echo off
setlocal
cd /d "%~dp0"
powershell.exe -ExecutionPolicy RemoteSigned -File "%~dp0scripts\Start-PhoneAccess.ps1"
if errorlevel 1 pause
