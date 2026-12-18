"""
PYRA HOLE — Local & Cloud-Ready Python Media Extraction Backend
Endpoints:
  GET /health
  GET /api/analyze?url={encoded_url}
  GET /api/stream?url={encoded_url}&quality={quality}
"""

from __future__ import annotations

import hashlib
import ipaddress
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, quote, urlparse

BASE_DIR = Path(__file__).resolve().parent
PID_FILE = BASE_DIR / "server.pid"


def load_dotenv_file(env_path: Path) -> None:
    """Load simple KEY=VALUE pairs from .env without requiring external packages."""
    if not env_path.exists() or not env_path.is_file():
        return
    try:
        for raw_line in env_path.read_text(encoding="utf-8").splitlines():
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, val = line.split("=", 1)
            key = key.strip()
            val = val.strip().strip('"').strip("'")
            if key and key not in os.environ:
                os.environ[key] = val
    except Exception:
        pass


load_dotenv_file(BASE_DIR / ".env")

APP_NAME = "Pyra Hole Backend"
APP_VERSION = "1.0.0"
HOST = os.environ.get("HOST", "0.0.0.0").strip() or "0.0.0.0"
PORT = int(os.environ.get("PORT", "8765"))
ANALYZE_TIMEOUT = max(5, int(os.environ.get("ANALYZE_TIMEOUT", "25")))
DOWNLOAD_TIMEOUT = max(30, int(os.environ.get("DOWNLOAD_TIMEOUT", "300")))
MAX_FILE_SIZE_MB = max(10, int(os.environ.get("MAX_FILE_SIZE_MB", "2048")))
CACHE_TTL_SECONDS = max(60, int(os.environ.get("CACHE_TTL_SECONDS", "3600")))
MAX_CONCURRENT_DOWNLOADS = max(1, int(os.environ.get("MAX_CONCURRENT_DOWNLOADS", "3")))
ALLOW_LAN_ONLY = os.environ.get("ALLOW_LAN_ONLY", "true").strip().lower() in {"1", "true", "yes", "on"}

_raw_download_dir = Path(os.environ.get("DOWNLOAD_DIR", "downloads"))
DOWNLOAD_DIR = _raw_download_dir if _raw_download_dir.is_absolute() else (BASE_DIR / _raw_download_dir)
CACHE_DIR = DOWNLOAD_DIR / "cache"
CACHE_DIR.mkdir(parents=True, exist_ok=True)

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)

CORE_PLATFORM_HOSTS: list[tuple[str, str, tuple[str, ...]]] = [
    ("youtube", "YouTube", ("youtube.com", "youtu.be", "youtube-nocookie.com", "music.youtube.com")),
    ("instagram", "Instagram", ("instagram.com", "instagr.am")),
    ("tiktok", "TikTok", ("tiktok.com", "vm.tiktok.com", "vt.tiktok.com")),
    ("facebook", "Facebook", ("facebook.com", "fb.watch", "fb.com", "m.facebook.com")),
    ("x", "X (Twitter)", ("x.com", "twitter.com", "t.co")),
    ("vimeo", "Vimeo", ("vimeo.com",)),
    ("dailymotion", "Dailymotion", ("dailymotion.com", "dai.ly")),
    ("reddit", "Reddit", ("reddit.com", "redd.it")),
    ("pinterest", "Pinterest", ("pinterest.com", "pin.it")),
    ("snapchat", "Snapchat", ("snapchat.com",)),
    ("twitch", "Twitch", ("twitch.tv", "clips.twitch.tv")),
    ("rumble", "Rumble", ("rumble.com",)),
    ("streamable", "Streamable", ("streamable.com",)),
    ("threads", "Threads", ("threads.net",)),
    ("linkedin", "LinkedIn", ("linkedin.com", "lnkd.in")),
    ("terabox", "Terabox", ("terabox.com", "teraboxapp.com", "1024terabox.com")),
]

DRM_HOSTS = (
    "netflix.com",
    "primevideo.com",
    "amazon.com/gp/video",
    "disneyplus.com",
    "hotstar.com",
    "hulu.com",
    "max.com",
    "hbomax.com",
    "tv.apple.com",
    "peacocktv.com",
    "paramountplus.com",
)

DIRECT_VIDEO_EXTS = (".mp4", ".mov", ".webm", ".mkv", ".m4v")
DIRECT_AUDIO_EXTS = (".mp3", ".m4a", ".aac", ".wav")
SUPPORTED_QUALITY_TIERS = ["720p", "1080p", "1440p", "2160p"]
ALLOWED_STREAM_QUALITIES = {"720p", "1080p", "1440p", "2160p", "480p", "360p", "240p", "best", "original"}
STANDARD_TIERS = (2160, 1440, 1080, 720)
TIER_LABELS = {
    2160: "2160p 4K",
    1440: "1440p QHD",
    1080: "1080p Full HD",
    720: "720p HD",
}

analyze_cache: dict[str, tuple[float, dict[str, Any]]] = {}
analyze_cache_lock = threading.Lock()
stream_locks: dict[str, threading.Lock] = {}
stream_locks_lock = threading.Lock()
download_semaphore = threading.Semaphore(MAX_CONCURRENT_DOWNLOADS)


class BackendRequestError(Exception):
    def __init__(self, status_code: int, error_code: str, message: str):
        super().__init__(message)
        self.status_code = status_code
        self.error_code = error_code
        self.message = message


def local_ip() -> str:
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.settimeout(1.0)
        sock.connect(("8.8.8.8", 80))
        ip = sock.getsockname()[0]
        sock.close()
        return ip
    except Exception:
        return "127.0.0.1"


def is_client_ip_allowed(client_ip: str) -> bool:
    if not ALLOW_LAN_ONLY:
        return True
    try:
        addr = ipaddress.ip_address(client_ip)
        if isinstance(addr, ipaddress.IPv6Address) and addr.ipv4_mapped:
            addr = addr.ipv4_mapped
        return addr.is_loopback or addr.is_private or addr.is_link_local
    except ValueError:
        return False


def _is_forbidden_target_ip(ip_str: str) -> bool:
    try:
        addr = ipaddress.ip_address(ip_str)
        if isinstance(addr, ipaddress.IPv6Address) and addr.ipv4_mapped:
            addr = addr.ipv4_mapped
        return (
            addr.is_private
            or addr.is_loopback
            or addr.is_link_local
            or addr.is_multicast
            or addr.is_reserved
            or addr.is_unspecified
        )
    except ValueError:
        return True


def validate_media_url(raw_url: str, resolve_dns: bool = True) -> str:
    url = str(raw_url or "").strip()
    if not url or len(url) > 2048:
        raise BackendRequestError(400, "INVALID_URL", "A valid http:// or https:// media URL is required.")
    parsed = urlparse(url)
    if parsed.scheme.lower() not in {"http", "https"} or not parsed.hostname:
        raise BackendRequestError(400, "INVALID_URL", "Only http:// and https:// URLs with a valid hostname are supported.")

    host = parsed.hostname.lower().strip(".")
    if host in {"localhost", "localhost.localdomain"} or host.endswith(".local"):
        raise BackendRequestError(400, "INVALID_URL", "Local or internal network URLs cannot be processed.")

    try:
        ipaddress.ip_address(host)
        if _is_forbidden_target_ip(host):
            raise BackendRequestError(400, "INVALID_URL", "Private or loopback IP addresses are not permitted.")
    except ValueError:
        if resolve_dns:
            try:
                infos = socket.getaddrinfo(host, None)
                for info in infos:
                    resolved_ip = info[4][0]
                    if _is_forbidden_target_ip(resolved_ip):
                        raise BackendRequestError(400, "INVALID_URL", "URL resolves to a restricted internal IP address.")
            except BackendRequestError:
                raise
            except socket.gaierror as exc:
                raise BackendRequestError(502, "UNREACHABLE_HOST", f"Could not resolve hostname '{host}'.") from exc

    return url


def detect_platform(url: str) -> tuple[str, str, bool]:
    parsed = urlparse(url)
    host = (parsed.hostname or "").lower().removeprefix("www.")
    path = (parsed.path or "").lower()
    full = f"{host}{path}"

    if any(drm in full for drm in DRM_HOSTS):
        return ("drm", "DRM Platform", False)

    for key, display, hosts in CORE_PLATFORM_HOSTS:
        if any(host == h or host.endswith("." + h) for h in hosts):
            return (key, display, True)

    if path.endswith(DIRECT_VIDEO_EXTS):
        return ("direct_video", "Direct Media", True)
    if path.endswith(DIRECT_AUDIO_EXTS):
        return ("direct_audio", "Direct Audio", True)

    return ("web", host or "Web Media", True)


def check_tooling() -> dict[str, Any]:
    yt_dlp_path = shutil.which("yt-dlp")
    ffmpeg_path = shutil.which("ffmpeg")
    yt_dlp_version = ""
    if yt_dlp_path:
        try:
            proc = subprocess.run(
                [yt_dlp_path, "--version"],
                capture_output=True,
                text=True,
                timeout=4,
            )
            if proc.returncode == 0:
                yt_dlp_version = proc.stdout.strip()
        except Exception:
            pass
    return {
        "yt_dlp_available": bool(yt_dlp_path),
        "yt_dlp_version": yt_dlp_version,
        "ffmpeg_available": bool(ffmpeg_path),
    }


def _to_int(val: Any) -> int:
    try:
        return int(float(val))
    except Exception:
        return 0


def _sanitize_ascii_filename(title: str, ext: str = "mp4") -> str:
    safe_ext = re.sub(r"[^a-z0-9]", "", ext.lower()) or "mp4"
    clean = re.sub(r"[^A-Za-z0-9._ -]+", "_", title or "PyraHole_Media")
    clean = re.sub(r"\s+", " ", clean).strip(" .")[:64] or "PyraHole_Media"
    return f"{clean}.{safe_ext}"


def normalize_requested_quality(raw_quality: str | None) -> str:
    q = str(raw_quality or "1080p").strip().lower()
    if q in ALLOWED_STREAM_QUALITIES:
        return q
    match = re.search(r"(\d{3,4})", q)
    if match:
        candidate = f"{match.group(1)}p"
        if candidate in ALLOWED_STREAM_QUALITIES:
            return candidate
    return "1080p"


def build_ytdlp_format_selector(url: str, quality: str) -> str:
    """Select genuine streams up to the requested resolution cap without upscaling."""
    if quality in {"best", "original"}:
        return "bv*[vcodec^=avc1]+ba[acodec^=mp4a]/bv*+ba/b[ext=mp4]/b"

    cap = _to_int(re.sub(r"\D", "", quality)) or 1080
    long_sides = {
        2160: 3840,
        1440: 2560,
        1080: 1920,
        720: 1280,
        480: 854,
        360: 640,
        240: 426,
    }
    tiers = [t for t in (2160, 1440, 1080, 720, 480, 360, 240) if t <= cap]
    if not tiers:
        tiers = [cap]

    parts: list[str] = []
    for idx, tier in enumerate(tiers):
        lower = tiers[idx + 1] if idx + 1 < len(tiers) else 0
        long_cap = long_sides.get(tier, int(tier * 16 / 9))
        land = f"[width<=?{long_cap}][width>?{lower}][height<=?{tier}][height>?{lower}]"
        port = f"[width<=?{tier}][width>?{lower}][height<=?{long_cap}][height>?{lower}]"
        parts.extend([
            f"bv{land}[vcodec^=avc1]+ba[acodec^=mp4a]",
            f"bv{port}[vcodec^=avc1]+ba[acodec^=mp4a]",
            f"bv{land}+ba",
            f"bv{port}+ba",
            f"b{land}[ext=mp4]",
            f"b{port}[ext=mp4]",
            f"b{land}",
            f"b{port}",
        ])
    parts.append(f"bestvideo[height<=?{cap}]+bestaudio/best[height<=?{cap}]/best")
    return "/".join(parts)


def extract_genuine_qualities(info: dict[str, Any], url: str, base_url: str) -> list[dict[str, Any]]:
    """Inspect yt-dlp metadata formats and map only genuinely available resolutions."""
    raw_formats = info.get("formats") or []

    best_audio_size = 0
    for fmt in raw_formats:
        if fmt.get("vcodec") in (None, "none") and fmt.get("acodec") not in (None, "none"):
            sz = _to_int(fmt.get("filesize") or fmt.get("filesize_approx"))
            if sz > best_audio_size:
                best_audio_size = sz

    bucket_best: dict[str, tuple[tuple[int, int, float], dict[str, Any]]] = {}

    for fmt in raw_formats:
        vcodec = fmt.get("vcodec")
        if vcodec in (None, "none"):
            continue
        width = _to_int(fmt.get("width"))
        height = _to_int(fmt.get("height"))
        if width <= 0 and height <= 0:
            continue
        short_side = min(width, height) if (width > 0 and height > 0) else max(width, height)
        if short_side <= 0:
            continue

        if short_side >= 2160:
            tier_key, tier_label, tier_num = "2160p", TIER_LABELS[2160], 2160
        elif short_side >= 1440:
            tier_key, tier_label, tier_num = "1440p", TIER_LABELS[1440], 1440
        elif short_side >= 1080:
            tier_key, tier_label, tier_num = "1080p", TIER_LABELS[1080], 1080
        elif short_side >= 720:
            tier_key, tier_label, tier_num = "720p", TIER_LABELS[720], 720
        else:
            tier_key, tier_label, tier_num = f"{short_side}p", f"{short_side}p", short_side

        is_avc = 1 if str(vcodec).startswith("avc1") else 0
        has_audio = fmt.get("acodec") not in (None, "none")
        tbr = float(fmt.get("tbr") or 0.0)
        score = (is_avc, 1 if has_audio else 0, tbr)

        raw_size = _to_int(fmt.get("filesize") or fmt.get("filesize_approx"))
        est_size = raw_size + (0 if has_audio else best_audio_size) if raw_size > 0 else 0

        existing = bucket_best.get(tier_key)
        if existing is None or score > existing[0]:
            bucket_best[tier_key] = (
                score,
                {
                    "quality": tier_key,
                    "label": tier_label,
                    "tierResolution": tier_num,
                    "width": width or None,
                    "height": height or None,
                    "mimeType": "video/mp4",
                    "fileExtension": "mp4",
                    "fileSizeBytes": est_size if est_size > 0 else None,
                    "requiresMuxing": not has_audio,
                    "downloadableUrl": f"{base_url}/api/stream?url={quote(url, safe='')}&quality={quote(tier_key)}",
                },
            )

    high_tiers = [bucket_best[k][1] for k in ("2160p", "1440p", "1080p", "720p") if k in bucket_best]
    if high_tiers:
        return high_tiers

    lower_tiers = [
        item[1]
        for _, item in sorted(bucket_best.items(), key=lambda kv: kv[1][1]["tierResolution"], reverse=True)
    ]
    if lower_tiers:
        return lower_tiers

    # Only accept a single top-level media URL if extractor genuinely reported a direct stream URL/dimensions
    top_w = _to_int(info.get("width"))
    top_h = _to_int(info.get("height"))
    top_short = min(top_w, top_h) if (top_w > 0 and top_h > 0) else max(top_w, top_h)
    direct_stream_url = str(info.get("url") or "").strip()
    if not direct_stream_url and top_short <= 0:
        raise BackendRequestError(
            422,
            "NO_FORMATS_FOUND",
            "No downloadable video or audio formats were found for this link.",
        )

    fallback_q = (
        "2160p" if top_short >= 2160 else
        "1440p" if top_short >= 1440 else
        "1080p" if top_short >= 1080 else
        "720p" if top_short >= 720 else
        (f"{top_short}p" if top_short > 0 else "original")
    )
    fallback_label = TIER_LABELS.get(top_short, fallback_q if top_short > 0 else "Original Stream")
    top_size = _to_int(info.get("filesize") or info.get("filesize_approx"))
    return [{
        "quality": fallback_q,
        "label": fallback_label,
        "tierResolution": top_short,
        "width": top_w or None,
        "height": top_h or None,
        "mimeType": "video/mp4",
        "fileExtension": "mp4",
        "fileSizeBytes": top_size if top_size > 0 else None,
        "requiresMuxing": False,
        "downloadableUrl": f"{base_url}/api/stream?url={quote(url, safe='')}&quality={quote(fallback_q)}",
    }]


def map_ytdlp_error(stderr_text: str) -> BackendRequestError:
    lower = stderr_text.lower()
    if any(k in lower for k in ("drm", "widevine", "fairplay", "playready", "protected")):
        return BackendRequestError(422, "DRM_PROTECTED", "DRM-protected media cannot be extracted.")
    if any(k in lower for k in ("sign in", "login", "cookies", "members-only", "private video", "subscription", "403 forbidden")):
        return BackendRequestError(403, "ACCESS_RESTRICTED", "This video requires authentication, permission, or is restricted by the platform.")
    if "unsupported url" in lower:
        return BackendRequestError(422, "UNSUPPORTED_PLATFORM", "This URL or platform is not supported by the extractor.")
    if "video unavailable" in lower or "not available" in lower or "404" in lower:
        return BackendRequestError(404, "MEDIA_NOT_FOUND", "The requested video is unavailable or removed.")
    last_line = next((line.strip() for line in reversed(stderr_text.splitlines()) if line.strip()), "Media analysis failed.")
    return BackendRequestError(502, "EXTRACTION_FAILED", last_line)


def probe_direct_media(url: str, platform_name: str, base_url: str) -> dict[str, Any]:
    parsed = urlparse(url)
    filename = Path(parsed.path).name or "Direct Media"
    ext = Path(parsed.path).suffix.lstrip(".").lower() or "mp4"
    mime = "audio/mpeg" if ext == "mp3" else ("audio/mp4" if ext in {"m4a", "aac"} else f"video/{'quicktime' if ext == 'mov' else ext}")
    size_bytes = None
    try:
        req = urllib.request.Request(url, method="HEAD", headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(req, timeout=10) as resp:
            cl = resp.headers.get("Content-Length")
            if cl and cl.isdigit():
                size_bytes = int(cl)
            ct = resp.headers.get("Content-Type")
            if ct and (ct.startswith("video/") or ct.startswith("audio/")):
                mime = ct.split(";")[0].strip()
    except Exception:
        pass

    formats = [{
        "quality": "original",
        "label": "Original Stream",
        "tierResolution": 0,
        "width": None,
        "height": None,
        "mimeType": mime,
        "fileExtension": ext,
        "fileSizeBytes": size_bytes,
        "requiresMuxing": False,
        "downloadableUrl": f"{base_url}/api/stream?url={quote(url, safe='')}&quality=original",
    }]
    return {
        "ok": True,
        "title": Path(filename).stem or "Direct Media",
        "thumbnailUrl": "",
        "platform": platform_name,
        "durationSeconds": 0,
        "mimeType": mime,
        "fileExtension": ext,
        "fileSizeBytes": size_bytes,
        "availableQualities": ["original"],
        "recommendedQuality": "original",
        "formats": formats,
        "downloadableUrl": formats[0]["downloadableUrl"],
    }


def analyze_media(url: str, host_header: str | None) -> dict[str, Any]:
    cleaned_host = (host_header or "").strip()
    if not cleaned_host or cleaned_host.startswith("0.0.0.0"):
        base_url = f"http://{local_ip()}:{PORT}"
    else:
        base_url = f"http://{cleaned_host}"

    pkey, pname, supported = detect_platform(url)
    if not supported:
        raise BackendRequestError(
            422,
            "DRM_PROTECTED",
            "DRM-protected or subscription streaming platforms are not supported.",
        )

    if pkey in {"direct_video", "direct_audio"}:
        return probe_direct_media(url, pname, base_url)

    with analyze_cache_lock:
        cached = analyze_cache.get(url)
        if cached and (time.time() - cached[0]) < 300:
            payload = dict(cached[1])
            formats = []
            for f in payload["formats"]:
                f_copy = dict(f)
                f_copy["downloadableUrl"] = f"{base_url}/api/stream?url={quote(url, safe='')}&quality={quote(f_copy['quality'])}"
                formats.append(f_copy)
            payload["formats"] = formats
            payload["downloadableUrl"] = f"{base_url}/api/stream?url={quote(url, safe='')}&quality={quote(payload['recommendedQuality'])}"
            return payload

    yt_dlp_bin = shutil.which("yt-dlp")
    if not yt_dlp_bin:
        raise BackendRequestError(500, "MISSING_DEPENDENCY", "yt-dlp is not installed on the backend server.")

    cmd = [
        yt_dlp_bin,
        "--dump-single-json",
        "--no-playlist",
        "--no-warnings",
        "--socket-timeout", "10",
        "--retries", "1",
        "--extractor-retries", "1",
        "--no-check-formats",
        url,
    ]
    try:
        completed = subprocess.run(
            cmd,
            stdin=subprocess.DEVNULL,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=ANALYZE_TIMEOUT,
        )
    except subprocess.TimeoutExpired as exc:
        raise BackendRequestError(504, "ANALYZE_TIMEOUT", "Media analysis timed out while contacting the source.") from exc

    if completed.returncode != 0:
        raise map_ytdlp_error(completed.stderr or completed.stdout)

    try:
        info = json.loads(completed.stdout)
    except json.JSONDecodeError as exc:
        raise BackendRequestError(502, "EXTRACTION_FAILED", "Invalid metadata returned by extractor.") from exc

    if not isinstance(info, dict):
        raise BackendRequestError(502, "EXTRACTION_FAILED", "Unexpected metadata format returned by extractor.")

    formats = extract_genuine_qualities(info, url, base_url)
    available_qualities = [f["quality"] for f in formats]
    recommended_quality = "1080p" if "1080p" in available_qualities else available_qualities[0]
    recommended_fmt = next((f for f in formats if f["quality"] == recommended_quality), formats[0])

    resolved_platform = pname if pkey != "web" else str(info.get("extractor_key") or info.get("extractor") or pname)
    payload = {
        "ok": True,
        "title": str(info.get("title") or "Pyra Hole Video").strip(),
        "thumbnailUrl": str(info.get("thumbnail") or ""),
        "platform": resolved_platform,
        "durationSeconds": _to_int(info.get("duration")),
        "mimeType": recommended_fmt["mimeType"],
        "fileExtension": recommended_fmt["fileExtension"],
        "fileSizeBytes": recommended_fmt["fileSizeBytes"],
        "availableQualities": available_qualities,
        "recommendedQuality": recommended_quality,
        "formats": formats,
        "downloadableUrl": recommended_fmt["downloadableUrl"],
    }

    with analyze_cache_lock:
        analyze_cache[url] = (time.time(), payload)
    return payload


def cleanup_cache() -> None:
    now = time.time()
    for item in CACHE_DIR.iterdir():
        try:
            age = now - item.stat().st_mtime
            if (".part" in item.name and age > 900) or age > CACHE_TTL_SECONDS:
                item.unlink(missing_ok=True)
        except Exception:
            pass


def safe_cache_paths(url: str, quality: str, ext: str = "mp4") -> tuple[str, Path, str]:
    safe_ext = re.sub(r"[^a-z0-9]", "", ext.lower()) or "mp4"
    key = hashlib.sha256(f"{url}|{quality}".encode("utf-8")).hexdigest()[:32]
    target = (CACHE_DIR / f"{key}.{safe_ext}").resolve()
    if target.parent != CACHE_DIR.resolve():
        raise BackendRequestError(400, "INVALID_PATH", "Invalid cache path.")
    return key, target, f"{key}.%(ext)s"


def download_or_get_cached_media(url: str, quality: str) -> Path:
    cleanup_cache()
    pkey, _, supported = detect_platform(url)
    if not supported:
        raise BackendRequestError(422, "DRM_PROTECTED", "DRM-protected content is not supported.")

    norm_quality = normalize_requested_quality(quality)
    ext = Path(urlparse(url).path).suffix.lstrip(".").lower() if pkey in {"direct_video", "direct_audio"} else "mp4"
    key, target, template_name = safe_cache_paths(url, norm_quality, ext or "mp4")

    if target.exists() and target.stat().st_size > 0:
        return target

    with stream_locks_lock:
        lock = stream_locks.setdefault(key, threading.Lock())

    with lock:
        if target.exists() and target.stat().st_size > 0:
            return target

        acquired = download_semaphore.acquire(timeout=30)
        if not acquired:
            raise BackendRequestError(503, "SERVER_BUSY", "Too many concurrent downloads. Please retry shortly.")

        try:
            if pkey in {"direct_video", "direct_audio"}:
                _download_direct_stream(url, target)
                return target

            yt_dlp_bin = shutil.which("yt-dlp")
            if not yt_dlp_bin:
                raise BackendRequestError(500, "MISSING_DEPENDENCY", "yt-dlp is not installed on the backend server.")

            selector = build_ytdlp_format_selector(url, norm_quality)
            cmd = [
                yt_dlp_bin,
                "--no-playlist",
                "--no-warnings",
                "--concurrent-fragments", "8",
                "--max-filesize", f"{MAX_FILE_SIZE_MB}M",
                "--format-sort", "res,vcodec:h264",
                "-f", selector,
                "--merge-output-format", "mp4",
                "--remux-video", "mp4",
                "-o", str(CACHE_DIR / template_name),
                url,
            ]
            try:
                proc = subprocess.run(
                    cmd,
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=DOWNLOAD_TIMEOUT,
                )
            except subprocess.TimeoutExpired as exc:
                raise BackendRequestError(504, "DOWNLOAD_TIMEOUT", "Media download timed out on the backend.") from exc

            if proc.returncode != 0 or not target.exists() or target.stat().st_size == 0:
                target.unlink(missing_ok=True)
                raise map_ytdlp_error(proc.stderr or proc.stdout)

            max_bytes = MAX_FILE_SIZE_MB * 1024 * 1024
            if target.stat().st_size > max_bytes:
                target.unlink(missing_ok=True)
                raise BackendRequestError(413, "FILE_TOO_LARGE", f"Media exceeds server limit of {MAX_FILE_SIZE_MB} MB.")

            return target
        finally:
            download_semaphore.release()


def _download_direct_stream(url: str, target: Path) -> None:
    tmp_path = target.with_suffix(target.suffix + ".part")
    max_bytes = MAX_FILE_SIZE_MB * 1024 * 1024
    written = 0
    try:
        req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(req, timeout=DOWNLOAD_TIMEOUT) as resp:
            ct = (resp.headers.get("Content-Type") or "").lower()
            if ct and not (ct.startswith("video/") or ct.startswith("audio/") or ct.startswith("application/octet-stream")):
                raise BackendRequestError(422, "INVALID_MEDIA_TYPE", f"Direct URL returned non-media content ({ct}).")
            with tmp_path.open("wb") as out:
                while True:
                    chunk = resp.read(262144)
                    if not chunk:
                        break
                    written += len(chunk)
                    if written > max_bytes:
                        raise BackendRequestError(413, "FILE_TOO_LARGE", f"Media exceeds limit of {MAX_FILE_SIZE_MB} MB.")
                    out.write(chunk)
        tmp_path.replace(target)
    except BackendRequestError:
        tmp_path.unlink(missing_ok=True)
        raise
    except Exception as exc:
        tmp_path.unlink(missing_ok=True)
        raise BackendRequestError(502, "STREAM_FAILED", f"Failed to fetch direct media stream: {exc}") from exc


class PyraHoleRequestHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, format: str, *args: Any) -> None:
        print(f"[{time.strftime('%H:%M:%S')}] {self.client_address[0]} - {format % args}")

    def _send_json(self, payload: dict[str, Any], status: int = 200) -> None:
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _enforce_client_access(self) -> bool:
        client_ip = self.client_address[0]
        if not is_client_ip_allowed(client_ip):
            self._send_json(
                {
                    "ok": False,
                    "error_code": "FORBIDDEN_CLIENT",
                    "error": "Access restricted to local Wi-Fi / LAN clients.",
                },
                status=403,
            )
            return False
        return True

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, Range")
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_HEAD(self) -> None:
        self.do_GET()

    def do_GET(self) -> None:
        if not self._enforce_client_access():
            return

        parsed = urlparse(self.path)
        path = parsed.path
        query = {k: v[0] for k, v in parse_qs(parsed.query).items() if v}

        if path == "/health":
            tools = check_tooling()
            self._send_json(
                {
                    "ok": True,
                    "status": "running",
                    "app": APP_NAME,
                    "version": APP_VERSION,
                    "port": PORT,
                    "lan_only": ALLOW_LAN_ONLY,
                    "supported_qualities": SUPPORTED_QUALITY_TIERS,
                    **tools,
                },
                status=200,
            )
            return

        if path == "/api/analyze":
            raw_url = query.get("url", "")
            try:
                valid_url = validate_media_url(raw_url)
                result = analyze_media(valid_url, self.headers.get("Host"))
                self._send_json(result, status=200)
            except BackendRequestError as err:
                self._send_json({"ok": False, "error_code": err.error_code, "error": err.message}, status=err.status_code)
            except Exception:
                self._send_json({"ok": False, "error_code": "INTERNAL_ERROR", "error": "Unexpected server error during analysis."}, status=500)
            return

        if path == "/api/stream":
            raw_url = query.get("url", "")
            raw_quality = query.get("quality", "1080p")
            try:
                valid_url = validate_media_url(raw_url)
                file_path = download_or_get_cached_media(valid_url, raw_quality)
                self._serve_media_file(file_path, title_hint=query.get("title", "PyraHole_Video"))
            except BackendRequestError as err:
                self._send_json({"ok": False, "error_code": err.error_code, "error": err.message}, status=err.status_code)
            except Exception:
                self._send_json({"ok": False, "error_code": "INTERNAL_ERROR", "error": "Unexpected server error during streaming."}, status=500)
            return

        self._send_json({"ok": False, "error_code": "NOT_FOUND", "error": "Endpoint not found."}, status=404)

    def _serve_media_file(self, file_path: Path, title_hint: str) -> None:
        ext = file_path.suffix.lstrip(".").lower() or "mp4"
        mime_type = (
            "audio/mpeg" if ext == "mp3" else
            "audio/mp4" if ext in {"m4a", "aac"} else
            f"video/{'quicktime' if ext == 'mov' else ext}"
        )
        total_size = file_path.stat().st_size
        start, end = 0, total_size - 1
        range_header = self.headers.get("Range", "").strip()
        range_match = re.match(r"bytes=(\d*)-(\d*)$", range_header)

        if range_match and (range_match.group(1) or range_match.group(2)):
            if range_match.group(1):
                start = int(range_match.group(1))
                if range_match.group(2):
                    end = min(int(range_match.group(2)), total_size - 1)
            else:
                start = max(total_size - int(range_match.group(2)), 0)

            if start > end or start >= total_size:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{total_size}")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{total_size}")
        else:
            self.send_response(200)

        content_length = end - start + 1
        safe_name = _sanitize_ascii_filename(title_hint, ext)
        self.send_header("Content-Type", mime_type)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(content_length))
        self.send_header("Content-Disposition", f'attachment; filename="{safe_name}"')
        self.send_header("Cache-Control", "no-store")
        self.end_headers()

        if self.command == "HEAD":
            return

        remaining = content_length
        try:
            with file_path.open("rb") as fh:
                fh.seek(start)
                while remaining > 0:
                    chunk = fh.read(min(1024 * 1024, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
        except (BrokenPipeError, ConnectionResetError):
            pass


def _ensure_stdio_streams() -> None:
    """When launched headless on Windows (pythonw.exe), stdout/stderr are None; redirect to server.log."""
    if sys.stdout is None or sys.stderr is None:
        log_path = BASE_DIR / "server.log"
        log_file = log_path.open("a", encoding="utf-8", buffering=1)
        if sys.stdout is None:
            sys.stdout = log_file
        if sys.stderr is None:
            sys.stderr = log_file


def run_server() -> None:
    _ensure_stdio_streams()
    cleanup_cache()
    PID_FILE.write_text(str(os.getpid()), encoding="utf-8")
    ip = local_ip()
    tools = check_tooling()
    server = ThreadingHTTPServer((HOST, PORT), PyraHoleRequestHandler)
    print("=" * 60)
    print(f"  {APP_NAME} v{APP_VERSION}")
    print(f"  Listening on : http://{HOST}:{PORT}")
    print(f"  LAN Address  : http://{ip}:{PORT}")
    print(f"  Health Check : http://{ip}:{PORT}/health")
    print(f"  Qualities    : {', '.join(SUPPORTED_QUALITY_TIERS)}")
    print(f"  LAN-Only Mode: {ALLOW_LAN_ONLY}")
    print(f"  yt-dlp       : {'OK (' + tools['yt_dlp_version'] + ')' if tools['yt_dlp_available'] else 'MISSING'}")
    print(f"  FFmpeg       : {'OK' if tools['ffmpeg_available'] else 'MISSING (muxing HD/4K may fail)'}")
    print("=" * 60)
    sys.stdout.flush()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down Pyra Hole Backend...")
    finally:
        server.server_close()
        PID_FILE.unlink(missing_ok=True)


if __name__ == "__main__":
    run_server()
