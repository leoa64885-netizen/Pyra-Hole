@echo off
setlocal enabledelayedexpansion
TITLE PYRA HOLE — Python Backend Server
color 06

echo ============================================================
echo              PYRA HOLE — Windows Backend Server
echo ============================================================
echo.

cd /d "%~dp0"

REM 1. Check Python installation
where python >nul 2>&1
if %errorlevel% neq 0 (
    echo [ERROR] Python is not installed or not in PATH.
    echo Please install Python 3.10+ from https://www.python.org/downloads/
    echo Make sure to check "Add Python to PATH" during installation.
    pause
    exit /b 1
)

for /f "tokens=*" %%v in ('python --version 2^>^&1') do set PYTHON_VER=%%v
echo [OK] Found %PYTHON_VER%

REM 2. Create or activate virtual environment
if not exist ".venv\Scripts\python.exe" (
    echo [*] Creating Python virtual environment (.venv)...
    python -m venv .venv
    if !errorlevel! neq 0 (
        echo [ERROR] Failed to create virtual environment.
        pause
        exit /b 1
    )
) else (
    echo [OK] Using existing .venv virtual environment.
)

call ".venv\Scripts\activate.bat"

REM 3. Install / upgrade dependencies
echo [*] Checking Python dependencies...
python -m pip install --upgrade pip >nul 2>&1
pip install -r requirements.txt
if %errorlevel% neq 0 (
    echo [ERROR] Failed to install dependencies from requirements.txt.
    pause
    exit /b 1
)

REM 4. Check FFmpeg availability
where ffmpeg >nul 2>&1
if %errorlevel% neq 0 (
    echo [WARNING] FFmpeg was NOT found in PATH!
    echo           720p/1080p/1440p/4K streams with separate video+audio require FFmpeg.
    echo           Install via: winget install Gyan.FFmpeg
    echo.
) else (
    echo [OK] FFmpeg detected.
)

REM Create .env from .env.example if missing
if not exist ".env" (
    if exist ".env.example" (
        copy ".env.example" ".env" >nul
        echo [OK] Created .env from .env.example
    )
)

REM 5. Detect laptop's local Wi-Fi / LAN IPv4 address
set LAN_IP=127.0.0.1
for /f "tokens=*" %%i in ('python -c "import socket; s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.connect(('8.8.8.8',80)); print(s.getsockname()[0]); s.close()" 2^>nul') do set LAN_IP=%%i

set SERVER_PORT=8765
if exist ".env" (
    for /f "tokens=1,2 delims==" %%a in ('findstr /b "PORT=" ".env"') do set SERVER_PORT=%%b
)

echo.
echo ============================================================
echo   PYRA HOLE BACKEND READY
echo   LAN Address   : http://%LAN_IP%:%SERVER_PORT%
echo   Health Check  : http://%LAN_IP%:%SERVER_PORT%/health
echo.
echo   Enter this address in PYRA HOLE Android App:
echo   Settings -^> Backend Server -^> %LAN_IP%:%SERVER_PORT%
echo ============================================================
echo Press Ctrl+C or run stop-server.bat to stop the server.
echo.

REM 6. Start backend server and keep running until stopped
python server.py
if %errorlevel% neq 0 (
    echo.
    echo [ERROR] PYRA HOLE backend exited with error code %errorlevel%.
)
pause
