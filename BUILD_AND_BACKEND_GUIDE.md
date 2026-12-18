# PYRA HOLE — Build, APK & Backend Integration Guide

## 1. Architecture Overview

The application is structured cleanly into decoupled layers inside `app/src/main/java/com/example/`:

- **Domain (`domain/model/ExtractionModels.kt`)**: Immutable state models for platforms, extraction stages, progress, errors, backend health status, local media items, and adaptive performance telemetry.
- **Detection & Clipboard (`data/detector/PlatformDetector.kt`, `data/clipboard/ClipboardHelper.kt`)**: Foreground-only clipboard URL detection, URL normalization, and 45+ domain rules.
- **Remote Backend Extraction (`data/extraction/ExtractionService.kt`, `RemoteExtractionService.kt`)**: OkHttp REST client communicating with the Python backend (`/health`, `/api/analyze`, `/api/stream`), with dynamic user-configurable LAN IP/URL in Settings (`BackendConfig.DEFAULT_PORT = 8765`).
- **Download & Scoped Storage (`data/download/DownloadService.kt`, `data/storage/MediaStorageManager.kt`, `VideoLibraryRepository.kt`)**: OkHttp byte-stream downloader with MIME validation, cancellation, duplicate filename handling, and Android `MediaStore` integration (`Movies/Pyra Hole`).
- **OpenGL ES 3.0 Graphics Engine (`graphics/`)**: Custom GLSL ES 3.00 shaders in `app/src/main/assets/shaders/` (see `RENDERING_ARCHITECTURE.md`).
- **UI & ViewModel (`ui/viewmodel/MainViewModel.kt`, `ui/screens/`, `MainActivity.kt`)**: Jetpack Compose screens with one-tap central sphere clipboard processing, Settings backend configuration + health testing, and Video Library management.

---

## 2. Python Backend Integration

The standalone Python extraction and streaming backend lives in the root **`backend/`** directory:
- `backend/server.py` — HTTP server exposing `GET /health`, `GET /api/analyze?url=...`, and `GET /api/stream?url=...&quality=...` with genuine `720p`/`1080p`/`1440p`/`2160p` support and zero fake fallbacks.
- `backend/requirements.txt` & `backend/.env.example` — Dependencies and configurable `HOST`, `PORT`, `ANALYZE_TIMEOUT`, `DOWNLOAD_DIR`, and `ALLOW_LAN_ONLY`.
- `backend/start-server.bat`, `backend/start-background.bat`, `backend/stop-server.bat` — Windows laptop foreground/background launchers and targeted PID shutdown script.
- `backend/README.md` & `backend/API_DOCS.md` — Setup instructions and JSON schema contract.

Run `backend/start-server.bat` on your Windows laptop and enter the printed LAN IP and port (e.g. `192.168.1.42:8765`) in **Settings → Backend Server** inside the app.

---

## 3. Build & APK Generation Instructions

### Command Line (Gradle)
- **Debug Build**: `./gradlew :app:assembleDebug`
- **Release APK**: `./gradlew :app:assembleRelease`
- **Run Unit Tests**: `./gradlew :app:testDebugUnitTest --tests com.example.ExampleUnitTest`

---

## 4. Network Security & Release Distribution Warning

For development testing with AI Studio's Publish / QR release installer, `app/src/main/res/xml/network_security_config.xml` sets `<base-config cleartextTrafficPermitted="true">` so the published APK can connect to configurable local Wi-Fi backends (such as `http://192.168.1.4:8765`).

**Why general `<base-config>` is required:** Android's XML Network Security Config does not support wildcard IP ranges, CIDR subnets (`192.168.0.0/16`), or dynamic runtime preferences from Settings. To reduce exposure during development testing, `BackendConfig.LocalLanHttpPolicyInterceptor` in `OkHttp` still blocks cleartext HTTP to external/public hosts and enforces `HTTPS` for external services.

> **IMPORTANT — MUST REVERT BEFORE PUBLIC PRODUCTION DISTRIBUTION:**
> Enabling `cleartextTrafficPermitted="true"` in a release build weakens OS-level network security. Before publishing PYRA HOLE publicly (e.g., to Google Play or general end users), you **MUST** set `<base-config cleartextTrafficPermitted="false">` in `app/src/main/res/xml/network_security_config.xml` and host your backend over HTTPS.
