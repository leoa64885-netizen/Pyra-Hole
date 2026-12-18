# PYRA HOLE Backend — API Documentation

Base URL (Local Wi-Fi): `http://<LAPTOP_LAN_IP>:8765`  
All JSON responses use `application/json; charset=utf-8`. `GET /api/stream` streams raw binary media bytes.

---

## 1. `GET /health`

Checks whether the backend server is reachable and reports installed extraction tools and supported quality tiers.

### Response (`200 OK`)
```json
{
  "ok": true,
  "status": "running",
  "app": "Pyra Hole Backend",
  "version": "1.0.0",
  "port": 8765,
  "lan_only": true,
  "supported_qualities": ["720p", "1080p", "1440p", "2160p"],
  "yt_dlp_available": true,
  "yt_dlp_version": "2024.12.13",
  "ffmpeg_available": true
}
```

---

## 2. `GET /api/analyze?url={encoded_url}`

Validates a public HTTP/HTTPS media URL, extracts genuine metadata and available resolution tiers (`720p`, `1080p`, `1440p`, `2160p`, or native lower resolution if `<720p`), and builds reachable stream URLs (never `0.0.0.0`). If `yt-dlp` times out, fails, or returns no playable formats, a genuine `4xx`/`5xx` error JSON is returned (never fake success or fabricated qualities).

### Success Response (`200 OK`)
```json
{
  "ok": true,
  "title": "Sample Video Title",
  "thumbnailUrl": "https://i.ytimg.com/vi/.../maxresdefault.jpg",
  "platform": "YouTube",
  "durationSeconds": 184,
  "mimeType": "video/mp4",
  "fileExtension": "mp4",
  "fileSizeBytes": 42819200,
  "availableQualities": ["2160p", "1440p", "1080p", "720p"],
  "recommendedQuality": "1080p",
  "formats": [
    {
      "quality": "2160p",
      "label": "2160p 4K",
      "tierResolution": 2160,
      "width": 3840,
      "height": 2160,
      "mimeType": "video/mp4",
      "fileExtension": "mp4",
      "fileSizeBytes": 165000000,
      "requiresMuxing": true,
      "downloadableUrl": "http://192.168.1.42:8765/api/stream?url=...&quality=2160p"
    }
  ],
  "downloadableUrl": "http://192.168.1.42:8765/api/stream?url=...&quality=1080p"
}
```

### Error Responses (`400`, `403`, `404`, `422`, `502`, `504`)
```json
{
  "ok": false,
  "error_code": "ANALYZE_TIMEOUT",
  "error": "Media analysis timed out while contacting the source."
}
```

---

## 3. `GET /api/stream?url={encoded_url}&quality={quality}`

Downloads/muxes (via `yt-dlp` + `FFmpeg`) the exact requested quality tier (never silently upscaled) and streams binary bytes with `Accept-Ranges: bytes`.
