@echo off
setlocal
cd /d "%~dp0"
if errorlevel 1 (
    echo Failed to change to the server workspace: "%~dp0"
    pause
    exit /b 1
)

powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-server.ps1" %*
set "serverExitCode=%ERRORLEVEL%"
if not "%serverExitCode%"=="0" (
    echo.
    echo Server launcher exited with code %serverExitCode%.
    pause
)
exit /b %serverExitCode%
