@echo off
setlocal enabledelayedexpansion
TITLE Stop PYRA HOLE Backend Server
cd /d "%~dp0"

set SERVER_PORT=8765
if exist ".env" (
    for /f "tokens=1,2 delims==" %%a in ('findstr /b "PORT=" ".env"') do set SERVER_PORT=%%b
)

echo Stopping PYRA HOLE Backend Server...
set STOPPED=0

REM 1. Prefer stopping the exact PID recorded by server.py in server.pid
if exist "server.pid" (
    set /p PYRA_PID=<server.pid
    if not "!PYRA_PID!"=="" (
        for /f "tokens=1" %%n in ('tasklist /FI "PID eq !PYRA_PID!" /NH ^| findstr /i "python"') do (
            echo Terminating PYRA HOLE server %%n (PID !PYRA_PID!)...
            taskkill /PID !PYRA_PID! /T /F >nul 2>&1
            set STOPPED=1
        )
    )
    del /q "server.pid" >nul 2>&1
)

REM 2. Fallback: verify process running server.py via WMIC/CIM if server.pid was missing
if !STOPPED! equ 0 (
    for /f "usebackq delims=" %%p in (`powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.Name -match 'python' -and $_.CommandLine -like '*server.py*' } | Select-Object -ExpandProperty ProcessId" 2^>nul`) do (
        echo Terminating PYRA HOLE server (PID %%p)...
        taskkill /PID %%p /T /F >nul 2>&1
        set STOPPED=1
    )
)

if !STOPPED! equ 1 (
    echo [OK] PYRA HOLE server stopped cleanly.
) else (
    echo [INFO] No running PYRA HOLE server process was found on port %SERVER_PORT%.
)
timeout /t 2 >nul
