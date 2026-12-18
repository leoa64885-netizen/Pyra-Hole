@echo off
setlocal enabledelayedexpansion
TITLE PYRA HOLE — Background Server Launcher
color 06

echo ============================================================
echo        PYRA HOLE — Background Backend Launcher
echo ============================================================
echo.

cd /d "%~dp0"

where python >nul 2>&1
if %errorlevel% neq 0 (
    echo [ERROR] Python is not installed or not in PATH.
    echo Please install Python 3.10+ from https://www.python.org/downloads/
    pause
    exit /b 1
)

if not exist ".venv\Scripts\python.exe" (
    echo [*] Creating Python virtual environment (.venv)...
    python -m venv .venv
    if !errorlevel! neq 0 (
        echo [ERROR] Failed to create virtual environment.
        pause
        exit /b 1
    )
)

call ".venv\Scripts\activate.bat"

echo [*] Verifying dependencies...
pip install -q -r requirements.txt
if %errorlevel% neq 0 (
    echo [ERROR] Failed to install dependencies from requirements.txt.
    pause
    exit /b 1
)

where ffmpeg >nul 2>&1
if %errorlevel% neq 0 (
    echo [WARNING] FFmpeg was NOT found in PATH! Install via: winget install Gyan.FFmpeg
) else (
    echo [OK] FFmpeg detected.
)

if not exist ".env" (
    if exist ".env.example" (
        copy ".env.example" ".env" >nul
    )
)

set SERVER_PORT=8765
if exist ".env" (
    for /f "tokens=1,2 delims==" %%a in ('findstr /b "PORT=" ".env"') do set SERVER_PORT=%%b
)

set LAN_IP=127.0.0.1
for /f "tokens=*" %%i in ('python -c "import socket; s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.connect(('8.8.8.8',80)); print(s.getsockname()[0]); s.close()" 2^>nul') do set LAN_IP=%%i

if exist "server.pid" (
    set /p OLD_PID=<server.pid
    if not "!OLD_PID!"=="" (
        taskkill /PID !OLD_PID! /T /F >nul 2>&1
    )
    del /q "server.pid" >nul 2>&1
)

echo [*] Starting PYRA HOLE Backend in the background...
if exist ".venv\Scripts\pythonw.exe" (
    start "" /B ".venv\Scripts\pythonw.exe" "%~dp0server.py"
) else (
    powershell -NoProfile -WindowStyle Hidden -Command "Start-Process -FilePath '%~dp0.venv\Scripts\python.exe' -ArgumentList '%~dp0server.py' -WorkingDirectory '%~dp0' -WindowStyle Hidden"
)

timeout /t 2 /nobreak >nul
python -c "import urllib.request; r=urllib.request.urlopen('http://127.0.0.1:%SERVER_PORT%/health', timeout=4); print('[OK] Health check:', r.status)" 2>nul
if %errorlevel% neq 0 (
    echo [WARNING] Server is still starting or failed. Check server.log for details.
)

echo.
echo ============================================================
echo   PYRA HOLE BACKEND RUNNING IN BACKGROUND
echo   LAN Address   : http://%LAN_IP%:%SERVER_PORT%
echo   Health Check  : http://%LAN_IP%:%SERVER_PORT%/health
echo   Log File      : %~dp0server.log
echo.
echo   Enter in PYRA HOLE App: Settings -^> Backend Server
echo   To stop server later: Double-click stop-server.bat
echo ============================================================
echo.
pause
