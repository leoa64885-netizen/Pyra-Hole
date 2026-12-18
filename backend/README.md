# PYRA HOLE — Python Backend Server (`backend/`)

Standalone Python extraction and streaming backend for the **PYRA HOLE** Android application, powered by `yt-dlp` and `FFmpeg`.

---

## Folder Contents

- `server.py` — HTTP backend implementing `/health`, `/api/analyze`, and `/api/stream` with genuine resolution detection (`720p`, `1080p`, `1440p`, `2160p`), FFmpeg muxing, Range streaming, SSRF/path-traversal protection, PID file tracking, and LAN-only access control.
- `requirements.txt` — Required Python package (`yt-dlp`).
- `.env.example` — Environment configuration template (`HOST`, `PORT`, `ALLOW_LAN_ONLY`, timeouts, limits, `DOWNLOAD_DIR`).
- `start-server.bat` — Windows foreground launcher (checks Python & FFmpeg, installs `requirements.txt`, creates `.env`, prints LAN IP, runs `server.py`).
- `start-background.bat` — Windows background launcher (runs `server.py` silently, logging to `server.log`).
- `stop-server.bat` — Stops only the PYRA HOLE backend process tracked by `server.pid` / `server.py`.
- `API_DOCS.md` — Endpoint schemas and error codes.
- `test_server.py` — Automated Python unit and HTTP contract test suite.

---

## Windows Laptop Setup

### Prerequisites
1. **Python 3.10 or newer**: Download from [python.org](https://www.python.org/downloads/) and check **"Add Python to PATH"** during setup.
2. **FFmpeg** (required for HD/QHD/4K streams with separate video & audio):
   Open Windows PowerShell or Command Prompt and run:
   ```bat
   winget install Gyan.FFmpeg
   ```
   Restart your terminal after installing FFmpeg so it is available in `PATH`.

### Starting the Server
1. Open the **`backend`** folder on your Windows laptop.
2. Double-click **`start-server.bat`** (foreground console with live logs) or **`start-background.bat`** (background mode, logs to `server.log`).
3. Note the printed **LAN Address**:
   ```text
   LAN Address   : http://192.168.1.42:8765
   Health Check  : http://192.168.1.42:8765/health
   ```
4. To stop the server anytime, press `Ctrl+C` (foreground) or double-click **`stop-server.bat`**.

---

## Finding Your Laptop's LAN IP Manually

1. Open **Command Prompt** (`cmd`).
2. Run:
   ```bat
   ipconfig
   ```
3. Look under **Wireless LAN adapter Wi-Fi** for **IPv4 Address** (e.g. `192.168.1.42`).

### Windows Firewall Note
- Keep your Windows laptop and Android phone on the **same Wi-Fi network** (avoid Guest Wi-Fi / AP isolation).
- If Windows Defender Firewall prompts when Python launches, allow access on **Private networks** (TCP port `8765`).

---

## Connecting the PYRA HOLE Android App

1. Open **PYRA HOLE** on your Android phone (use a **debug build** for local HTTP Wi-Fi connections, or configure HTTPS for production builds).
2. Tap the **Settings** icon (top-right).
3. Under **Backend Server**, enter your laptop's IP and port (e.g. `192.168.1.42:8765`).
4. Tap **Save & Test Connection** and verify it reports **Connected** (`yt-dlp ready · FFmpeg ready`).
5. Copy any supported public video link, return Home, and tap the **central black-hole sphere once**.
