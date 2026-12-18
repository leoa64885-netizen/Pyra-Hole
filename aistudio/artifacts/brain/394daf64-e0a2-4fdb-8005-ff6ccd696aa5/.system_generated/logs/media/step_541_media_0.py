import hashlib
import json
import os
import re
import signal
import socket
import subprocess
import sys
import threading
import time
import urllib.request
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, quote, urlparse

HOST = "0.0.0.0"
PORT = 8765
BASE_DIR = Path(__file__).resolve().parent
DOWNLOAD_DIR = BASE_DIR / "downloads"
DOWNLOAD_DIR.mkdir(exist_ok=True)

jobs = {}
jobs_lock = threading.Lock()
analyze_cache = {}
analyze_cache_lock = threading.Lock()
ANALYZE_TIMEOUT = int(os.environ.get("ANALYZE_TIMEOUT", "10"))


def local_ip():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


def normalize_quality(value):
    """User ne jo quality select ki, wohi download ho (max 1080p).

    "best" bhi 1080 hi hai, taake Best aur 1080p ek hi cache/prefetch
    share karein aur download dobara start na ho.
    """
    q = str(value or "best").strip().lower()
    if "4k" in q:
        return "1080"
    nums = [int(n) for n in re.findall(r"\d+", q)]
    if not nums:
        return "1080"
    # "1080x1920" / "854x480" jaisi resolution mein chhoti side hi quality hai.
    cap = min(nums[:2]) if "x" in q and len(nums) >= 2 else nums[0]
    if cap >= 1080:
        return "1080"
    if cap in {720, 480, 360, 240, 144}:
        return str(cap)
    return "1080"


# --- V17: SaveClip core platforms ---
# Sirf woh platforms jin se data asaani se fetch ho jata hai.
# DRM wale platforms par fake "Best" quality nahi bhejni, warna app
# download try karke 502 par atak jati hai. Un par saaf error milega.
CORE_PLATFORM_HOSTS = [
    ("youtube", "YouTube", ("youtube.com", "youtu.be", "youtube-nocookie.com")),
    ("instagram", "Instagram", ("instagram.com", "instagr.am")),
    ("tiktok", "TikTok", ("tiktok.com",)),
    ("facebook", "Facebook", ("facebook.com", "fb.watch", "fb.com", "m.facebook.com")),
    ("x", "X", ("x.com", "twitter.com")),
    ("vimeo", "Vimeo", ("vimeo.com",)),
    ("dailymotion", "Dailymotion", ("dailymotion.com", "dai.ly")),
    ("reddit", "Reddit", ("reddit.com", "redd.it")),
    ("snapchat", "Snapchat", ("snapchat.com",)),
]
DRM_HOSTS = (
    "netflix.com", "primevideo.com", "amazon.com/gp/video", "disneyplus.com",
    "hotstar.com", "hulu.com", "max.com", "hbomax.com", "tv.apple.com",
    "peacocktv.com", "paramountplus.com",
)
DIRECT_MEDIA_EXTS = (".mp4", ".mov", ".webm", ".mkv", ".m4v", ".mp3", ".m4a", ".wav", ".ogg", ".aac")


class UnsupportedPlatformError(Exception):
    pass


def detect_platform(url):
    """(key, display_name, supported) wapas karo. Unknown web link try hoga."""
    parsed = urlparse(str(url or ""))
    host = (parsed.hostname or "").lower()
    path = (parsed.path or "").lower()
    full = f"{host}{path}"
    if any(d in full for d in DRM_HOSTS):
        return ("drm", "DRM Platform", False)
    for key, display, hosts in CORE_PLATFORM_HOSTS:
        if any(host == h or host.endswith("." + h) for h in hosts):
            return (key, display, True)
    if path.endswith(DIRECT_MEDIA_EXTS):
        return ("direct", "Direct Media", True)
    return ("web", "Web Media", True)


def unsupported_result(url):
    # HTTP 200 + error field: SaveClip app yehi error screen par dikhati hai.
    # Non-200 hota to Retrofit generic failure dikhata, asal wajah chhup jati.
    return {
        "ok": False, "success": False, "status": "error",
        "title": "Video", "author": "", "platform": detect_platform(url)[1],
        "thumbnailUrl": "", "durationMs": 0, "formats": [],
        "error": ("Ye platform supported nahi hai. DRM wali video download nahi hoti. "
                  "YouTube, Instagram, TikTok, Facebook, X, Vimeo, Dailymotion, "
                  "Reddit ya direct MP4/MP3 link use karein."),
    }


def make_format(url, quality):
    # Instagram/TikTok par best quality combined MP4 mein hoti hai jis ki
    # resolution yt-dlp ko maloom nahi hoti; alag DASH video sirf 360x640
    # hota hai. Is liye in par combined MP4 pehle choose karo.
    if "instagram.com" in url or "instagr.am" in url:
        return "b[ext=mp4][protocol^=http]/b[ext=mp4]/bv*+ba/b"
    if "tiktok.com" in url:
        # TikTok par sab se oonchi resolution wali combined MP4 lo (1080p tak).
        # Sirf b[ext=mp4] kabhi low/watermarked format utha leta tha.
        cap = int(normalize_quality(quality))
        tiers = [t for t in (1080, 720, 480, 360) if t <= cap]
        long_side = {1080: 1920, 720: 1280, 480: 854, 360: 640}
        parts = []
        for tier in tiers:
            parts.append(f"b[width<={tier}][height<={long_side[tier]}][ext=mp4]")
            parts.append(f"b[width<={long_side[tier]}][height<={tier}][ext=mp4]")
        parts.append("b[ext=mp4]")
        return "/".join(parts)
    cap = int(normalize_quality(quality))
    # Portrait video (Reel/Short) 1080p = 1080x1920 hoti hai, landscape
    # 1920x1080. Dono orientation allow karo, lekin chhoti side cap se
    # zyada na ho: square 1440x1440 ya 4K kabhi select nahi hogi.
    # "?": jis format ki width/height maloom nahi (kuch Facebook/direct
    # formats), woh sirf is wajah se reject nahi hoga.
    long_side = {1080: 1920, 720: 1280, 480: 854,
                 360: 640, 240: 426, 144: 256}
    # Har quality tier alag rakho: pehle exact cap wali tier, phir us se
    # neeche wali. Warna landscape filter chhoti portrait video utha
    # leta tha aur asal 1080x1920 wali reh jati thi.
    tiers = [t for t in (1080, 720, 480, 360, 240, 144) if t <= cap]
    parts = []
    for i, tier in enumerate(tiers):
        lower = tiers[i + 1] if i + 1 < len(tiers) else 0
        land = (f"[width<=?{long_side[tier]}][width>?{lower}]"
                f"[height<=?{tier}][height>?{lower}]")
        port = (f"[width<=?{tier}][width>?{lower}]"
                f"[height<=?{long_side[tier]}][height>?{lower}]")
        # Video-only + best audio (FFmpeg merge), H.264/AAC pehle taake
        # mobile par playable ho, phir koi bhi codec usi tier mein.
        parts += [
            f"bv{land}[vcodec^=avc1]+ba[acodec^=mp4a]",
            f"bv{port}[vcodec^=avc1]+ba[acodec^=mp4a]",
            f"bv{land}+ba",
            f"bv{port}+ba",
        ]
    for i, tier in enumerate(tiers):
        lower = tiers[i + 1] if i + 1 < len(tiers) else 0
        land = (f"[width<=?{long_side[tier]}][width>?{lower}]"
                f"[height<=?{tier}][height>?{lower}]")
        port = (f"[width<=?{tier}][width>?{lower}]"
                f"[height<=?{long_side[tier]}][height>?{lower}]")
        # Combined format (Facebook/Snapchat/direct): pehle audio ke
        # saath merge try, phir akela combined. Cap se upar wala
        # unrestricted fallback bilkul nahi hai.
        parts += [f"bv*{land}+ba", f"bv*{port}+ba",
                  f"b{land}", f"b{port}"]
    return "/".join(parts)



def _fmt_duration(seconds):
    try:
        total = int(float(seconds))
    except Exception:
        return ""
    h, rem = divmod(total, 3600)
    m, sec = divmod(rem, 60)
    return f"{h}:{m:02d}:{sec:02d}" if h else f"{m}:{sec:02d}"


def _fmt_size(size):
    try:
        value = float(size)
    except Exception:
        return ""
    if value <= 0:
        return ""
    for unit in ("B", "KB", "MB", "GB"):
        if value < 1024 or unit == "GB":
            return f"{value:.1f} {unit}" if unit != "B" else f"{int(value)} B"
        value /= 1024
    return ""


def _int(value):
    try:
        return int(float(value))
    except Exception:
        return 0


def compat_result(result, url, host=None):
    """Android org.json parsing ke liye: koi null nahi, saare aam naam maujood."""
    data = dict(result.get("data") or {})
    base_url = f"http://{host}" if host else f"http://{local_ip()}:{PORT}"
    is_youtube = "youtube.com" in url or "youtu.be" in url
    formats = [dict(f) for f in (data.get("formats") or [])]
    if not is_youtube and formats:
        # Awais ki setting: YouTube ke ilawa sab highest resolution
        # (max 1080p), selector nahi. Portrait mein height 1920 hoti
        # hai, is liye chhoti side se compare karo.
        best = max(formats, key=lambda f: min(
            _int(f.get("width")) or _int(f.get("height")),
            _int(f.get("height")) or _int(f.get("width"))))
        best = dict(best)
        best.update(quality="best", label="Best", name="Best", resolution="best")
        formats = [best]
    clean = []
    for f in formats:
        quality = str(f.get("quality") or f.get("label") or "best")
        size = _int(f.get("filesize") or f.get("fileSize") or f.get("size"))
        height = _int(f.get("height"))
        fmt_id = str(f.get("format_id") or f.get("formatId") or quality)
        ext = str(f.get("ext") or "mp4")
        clean.append({
            **f,
            "id": fmt_id, "format_id": fmt_id, "formatId": fmt_id, "value": quality,
            "quality": quality, "label": str(f.get("label") or quality),
            "name": str(f.get("name") or quality), "text": str(f.get("label") or quality),
            "displayName": str(f.get("label") or quality),
            "height": height, "width": _int(f.get("width")),
            "resolution": str(f.get("resolution") or quality),
            "url": f"{base_url}/api/stream?quality={quote(quality)}&url={quote(url, safe='')}",
            "downloadUrl": f"{base_url}/api/stream?quality={quote(quality)}&url={quote(url, safe='')}",
            "mediaType": "VIDEO",
            "ext": "mp4", "extension": "mp4", "mimeType": "video/mp4", "type": "video",
            "filesize": size, "fileSize": size, "size": size, "sizeBytes": size,
            "sizeText": _fmt_size(size), "filesizeText": _fmt_size(size),
            "fps": _int(f.get("fps")),
            "vcodec": str(f.get("vcodec") or ""), "videoCodec": str(f.get("vcodec") or ""),
            "acodec": str(f.get("acodec") or ""), "audioCodec": str(f.get("acodec") or ""),
            "hasVideo": True, "hasAudio": True,
            "bitrate": f.get("tbr") or 0, "tbr": f.get("tbr") or 0,
        })
    if not clean:
        clean = [{"id": "best", "format_id": "best", "formatId": "best", "value": "best",
                  "url": f"{base_url}/api/stream?quality=best&url={quote(url, safe='')}",
                  "downloadUrl": f"{base_url}/api/stream?quality=best&url={quote(url, safe='')}",
                  "mediaType": "VIDEO",
                  "quality": "best", "label": "Best", "name": "Best", "text": "Best",
                  "displayName": "Best", "height": 0, "width": 0, "resolution": "best",
                  "ext": "mp4", "extension": "mp4", "mimeType": "video/mp4", "type": "video",
                  "filesize": 0, "fileSize": 0, "size": 0, "sizeBytes": 0,
                  "sizeText": "", "filesizeText": "", "fps": 0, "vcodec": "",
                  "videoCodec": "", "acodec": "", "audioCodec": "",
                  "hasVideo": True, "hasAudio": True, "bitrate": 0, "tbr": 0}]
    clean.append({
        "id": "audio", "format_id": "audio", "formatId": "audio", "value": "audio",
        "url": f"{base_url}/api/stream?quality=audio&url={quote(url, safe='')}",
        "downloadUrl": f"{base_url}/api/stream?quality=audio&url={quote(url, safe='')}",
        "mediaType": "AUDIO", "quality": "Audio MP3", "label": "Audio MP3",
        "name": "Audio MP3", "text": "Audio MP3", "displayName": "Audio MP3",
        "height": 0, "width": 0, "resolution": "Audio",
        "ext": "mp3", "extension": "mp3", "mimeType": "audio/mpeg", "type": "audio",
        "filesize": 0, "fileSize": 0, "size": 0, "sizeBytes": 0,
        "sizeText": "", "filesizeText": "", "fps": 0, "vcodec": "",
        "videoCodec": "", "acodec": "", "audioCodec": "",
        "hasVideo": False, "hasAudio": True, "bitrate": 0, "tbr": 0,
    })
    qualities = [f["quality"] for f in clean]
    duration = _int(data.get("duration"))
    duration_text = str(data.get("duration_string") or _fmt_duration(duration))
    thumbnail = str(data.get("thumbnail") or data.get("thumbnail_url") or "")
    title = str(data.get("title") or "Video")
    uploader = str(data.get("uploader") or data.get("channel") or "")
    data.update({
        "id": str(data.get("id") or ""), "videoId": str(data.get("id") or ""),
        "title": title, "videoTitle": title,
        "thumbnail": thumbnail, "thumbnail_url": thumbnail, "thumbnailUrl": thumbnail,
        "duration": duration, "duration_string": duration_text,
        "durationString": duration_text, "durationText": duration_text,
        "author": uploader,
        "durationMs": duration * 1000,
        "uploader": uploader, "channel": uploader,
        "uploaderName": uploader, "channelName": uploader,
        "extractor": str(data.get("extractor") or data.get("platform") or ""),
        "platform": (detect_platform(url)[1] if detect_platform(url)[0] != "web"
                     else str(data.get("platform") or data.get("extractor") or "Web Media")),
        "webpage_url": str(data.get("webpage_url") or url),
        "webpageUrl": str(data.get("webpage_url") or url),
        "sourceUrl": url, "originalUrl": url, "url": url,
        "formats": clean, "qualityOptions": clean, "formatOptions": clean,
        "options": clean, "downloadOptions": clean,
        "qualities": qualities, "available_qualities": qualities,
        "availableQualities": qualities,
    })
    out = {**result, **data, "data": data, "video": data,
           "video_info": data, "videoInfo": data, "result": data,
           "ok": True, "success": True, "status": "success",
           "message": "OK", "error": "", "code": 200}
    return out


def job_payload(job):
    progress = job.get("progress") or 0
    status = job.get("status") or "queued"
    payload = {k: v for k, v in job.items() if k not in {"filepath", "_process"}}
    payload.update({
        "ok": True, "success": True, "error": job.get("error") or "",
        "jobId": job.get("job_id"), "id": job.get("job_id"),
        "state": status, "progress": progress, "progressPercent": progress,
        "percentage": progress, "percent": progress,
        "completed": status == "completed", "done": status == "completed",
        "fileName": job.get("file") or "", "filename": job.get("file") or "",
        "message": status,
    })
    if status == "completed":
        payload["downloadUrl"] = f"/api/file/{job.get('job_id')}"
        payload["fileUrl"] = payload["downloadUrl"]
        payload["download_url"] = payload["downloadUrl"]
    return payload


def fallback_analyze(url, host=None):
    is_youtube = "youtube.com" in url or "youtu.be" in url
    heights = [1080, 720, 480] if is_youtube else []
    formats = [{
        "quality": f"{height}p",
        "label": f"{height}p",
        "name": f"{height}p",
        "height": height,
        "width": None,
        "resolution": f"{height}p",
        "format_id": None,
        "formatId": None,
        "ext": "mp4",
        "filesize": None,
        "fileSize": None,
        "size": None,
        "fps": None,
        "vcodec": None,
        "acodec": None,
    } for height in heights]
    if not formats:
        formats = [{
            "quality": "best", "label": "Best", "name": "Best",
            "height": None, "width": None, "resolution": "best",
            "format_id": None, "formatId": None, "ext": "mp4",
            "filesize": None, "fileSize": None, "size": None,
            "fps": None, "vcodec": None, "acodec": None,
        }]
    qualities = [item["quality"] for item in formats]
    data = {
        "id": None,
        "title": "Video",
        "thumbnail": None,
        "thumbnail_url": None,
        "duration": None,
        "duration_string": None,
        "uploader": None,
        "channel": None,
        "extractor": None,
        "platform": detect_platform(url)[1],
        "webpage_url": url,
        "url": url,
        "formats": formats,
        "qualities": qualities,
        "available_qualities": qualities,
        "availableQualities": qualities,
    }
    return compat_result({
        "ok": True, "success": True, "status": "success", "fallback": True,
        **data, "data": data, "video": data,
    }, url, host)



snapchat_cache = {}
snapchat_cache_lock = threading.Lock()


def is_snapchat(url):
    return "snapchat.com" in url


def _snapchat_flight_text(html):
    chunks = re.findall(r'self\.__next_f\.push\(\[1,"((?:[^"\\]|\\.)*)"\]\)', html)
    parts = []
    for chunk in chunks:
        try:
            parts.append(json.loads('"' + chunk + '"'))
        except Exception:
            pass
    return "".join(parts)


def parse_snapchat_html(html, page_url):
    """Snapchat App Router page se spotlight video data nikaalo."""
    text = _snapchat_flight_text(html) or html
    marker = '"kind":"spotlight","video":'
    videos = []
    pos = text.find(marker)
    while pos >= 0:
        try:
            video, _ = json.JSONDecoder().raw_decode(text, pos + len(marker))
            if isinstance(video, dict):
                videos.append(video)
        except Exception:
            pass
        pos = text.find(marker, pos + len(marker))
    if not videos:
        # Fallback: page mein kahin bhi videoUrl ho
        unescaped = html.replace("\\u0026", "&").replace("\\/", "/")
        match = re.search(r'"videoUrl"\s*:\s*"(https://[^"]+)"', unescaped)
        if match:
            return {"videoUrl": match.group(1), "caption": "Snapchat Video"}
        match = re.search(r'property="og:video(?::secure_url)?" content="([^"]+)"', html)
        if match:
            return {"videoUrl": match.group(1).replace("&amp;", "&"),
                    "caption": "Snapchat Video"}
        raise RuntimeError("Snapchat page mein video link nahi mila")
    wanted_id = urlparse(page_url).path.rstrip("/").split("/")[-1]
    for video in videos:
        if video.get("id") == wanted_id and video.get("videoUrl"):
            return video
    for video in videos:
        if video.get("videoUrl"):
            return video
    raise RuntimeError("Snapchat video ka direct link nahi mila")


def snapchat_resolve(url):
    with snapchat_cache_lock:
        cached = snapchat_cache.get(url)
        if cached and time.time() - cached[0] < 600:
            return cached[1]
    request = urllib.request.Request(url, headers={
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                      "AppleWebKit/537.36 (KHTML, like Gecko) "
                      "Chrome/131.0 Safari/537.36",
        "Accept-Language": "en-US,en;q=0.9",
    })
    with urllib.request.urlopen(request, timeout=20) as response:
        html = response.read().decode("utf-8", "replace")
    video = parse_snapchat_html(html, url)
    print(f"Snapchat custom extractor: video mil gaya "
          f"({video.get('postingUsername') or 'unknown'})")
    with snapchat_cache_lock:
        snapchat_cache[url] = (time.time(), video)
    return video


def snapchat_analyze(url, host):
    video = snapchat_resolve(url)
    duration = video.get("durationMs") or video.get("duration") or 0
    if isinstance(duration, (int, float)) and duration > 10000:
        duration = duration / 1000
    data = {
        "id": video.get("id") or "",
        "title": video.get("caption") or video.get("title") or "Snapchat Video",
        "thumbnail": video.get("thumbnailUrl") or video.get("posterUrl") or "",
        "thumbnail_url": video.get("thumbnailUrl") or video.get("posterUrl") or "",
        "duration": duration,
        "duration_string": "",
        "uploader": video.get("postingUsername") or "",
        "channel": video.get("postingUsername") or "",
        "extractor": "snapchat",
        "platform": "Snapchat",
        "webpage_url": url,
        "url": url,
        "formats": [{
            "quality": "best", "label": "Best", "name": "Best",
            "height": video.get("height") or 0,
            "width": video.get("width") or 0,
            "resolution": "best", "format_id": "best", "formatId": "best",
            "ext": "mp4", "filesize": 0, "fileSize": 0, "size": 0,
            "fps": 0, "vcodec": "", "acodec": "",
        }],
        "qualities": ["best"],
        "available_qualities": ["best"],
        "availableQualities": ["best"],
    }
    return compat_result({
        "ok": True, "success": True, "status": "success",
        **data, "data": data, "video": data,
    }, url, host)


def analyze_video(url, login=False, host=None):
    cache_key = (url, login)
    with analyze_cache_lock:
        cached = analyze_cache.get(cache_key)
        if cached and time.time() - cached[0] < 600:
            print("Analyze cache se jawab diya")
            return compat_result(cached[1], url, host)
    pkey, pname, supported = detect_platform(url)
    print(f"Platform: {pname} ({'supported' if supported else 'unsupported'})")
    if not supported:
        raise UnsupportedPlatformError(pname)
    if pkey == "direct":
        name = Path(urlparse(url).path).name or "Direct Media"
        return compat_result({"ok": True, "success": True, "status": "success",
            "data": {"title": name, "platform": pname, "formats": [
                {"quality": "best", "label": "Best", "height": 0,
                 "resolution": "Original", "ext": "mp4"}]}}, url, host)
    if is_snapchat(url):
        print("Snapchat custom extractor se analyze...")
        return snapchat_analyze(url, host)
    started = time.time()
    print("Analyze start...")
    command = [
        "yt-dlp",
        "--dump-single-json",
        "--no-playlist",
        "--no-warnings",
        "--socket-timeout", "6",
        "--retries", "1",
        "--extractor-retries", "1",
        "--no-check-formats",
        "--ignore-no-formats-error",
    ]
    if login:
        command += ["--cookies-from-browser", "chrome"]
    command.append(url)
    completed = subprocess.run(
        command,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=ANALYZE_TIMEOUT,
    )
    if completed.returncode != 0:
        lines = [line.strip() for line in completed.stderr.splitlines() if line.strip()]
        raise RuntimeError(lines[-1] if lines else "Video analyze nahi hui")
    info = json.loads(completed.stdout)

    # Quality chhoti side se banti hai: portrait 1080x1920 bhi 1080p hai,
    # 1920p nahi. Max 1080p, aur H.264 ko preference taake playable ho.
    best_by_quality = {}
    for fmt in info.get("formats") or []:
        height = fmt.get("height")
        width = fmt.get("width")
        if fmt.get("vcodec") in (None, "none"):
            continue
        quality = min(height or width or 0, width or height or 0)
        if not quality or quality > 1080:
            continue
        score = (str(fmt.get("vcodec")).startswith("avc1"),
                 fmt.get("tbr") or fmt.get("filesize")
                 or fmt.get("filesize_approx") or 0)
        old = best_by_quality.get(quality)
        if old is None or score > old[0]:
            best_by_quality[quality] = (score, fmt)

    formats = []
    for quality in sorted(best_by_quality, reverse=True):
        fmt = best_by_quality[quality][1]
        height = fmt.get("height")
        label = f"{quality}p"
        size = fmt.get("filesize") or fmt.get("filesize_approx")
        formats.append({
            "quality": label,
            "label": label,
            "name": label,
            "height": quality,
            "width": fmt.get("width"),
            "resolution": f"{fmt.get('width')}x{height}" if fmt.get("width") else label,
            "format_id": fmt.get("format_id"),
            "formatId": fmt.get("format_id"),
            "ext": fmt.get("ext") or "mp4",
            "filesize": size,
            "fileSize": size,
            "size": size,
            "fps": fmt.get("fps"),
            "vcodec": fmt.get("vcodec"),
            "acodec": fmt.get("acodec"),
        })

    if not formats:
        formats = [{
            "quality": "best",
            "label": "Best",
            "name": "Best",
            "height": info.get("height"),
            "width": info.get("width"),
            "resolution": "best",
            "format_id": info.get("format_id"),
            "formatId": info.get("format_id"),
            "ext": info.get("ext") or "mp4",
            "filesize": info.get("filesize") or info.get("filesize_approx"),
            "fileSize": info.get("filesize") or info.get("filesize_approx"),
            "size": info.get("filesize") or info.get("filesize_approx"),
            "fps": info.get("fps"),
            "vcodec": info.get("vcodec"),
            "acodec": info.get("acodec"),
        }]

    qualities = [item["quality"] for item in formats]
    data = {
        "id": info.get("id"),
        "title": info.get("title") or "Video",
        "thumbnail": info.get("thumbnail"),
        "thumbnail_url": info.get("thumbnail"),
        "duration": info.get("duration"),
        "duration_string": info.get("duration_string"),
        "uploader": info.get("uploader"),
        "channel": info.get("channel") or info.get("uploader"),
        "extractor": info.get("extractor"),
        "platform": info.get("extractor"),
        "webpage_url": info.get("webpage_url") or url,
        "url": url,
        "formats": formats,
        "qualities": qualities,
        "available_qualities": qualities,
        "availableQualities": qualities,
    }
    raw_result = {
        "ok": True, "success": True, "status": "success",
        **data, "data": data, "video": data,
    }
    result = compat_result(raw_result, url, host)
    with analyze_cache_lock:
        analyze_cache[cache_key] = (time.time(), raw_result)
    print(f"Analyze complete: {time.time() - started:.1f} seconds")
    return result


def stop_process(process):
    if process.poll() is not None:
        return
    try:
        if sys.platform == "win32":
            subprocess.run(
                ["taskkill", "/PID", str(process.pid), "/T", "/F"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                timeout=10,
            )
        else:
            os.killpg(os.getpgid(process.pid), signal.SIGTERM)
    except Exception:
        try:
            process.terminate()
        except Exception:
            pass


def run_download(job_id, url, quality, login):
    with jobs_lock:
        if jobs[job_id].get("status") == "cancelled":
            return
        jobs[job_id].update(status="downloading", progress=0)

    command = [
        "yt-dlp",
        "--no-playlist",
        "--newline",
        "--concurrent-fragments", "16", "--buffer-size", "1M",
        "-f", make_format(url, quality),
        "--merge-output-format", "mp4", "--remux-video", "mp4",
        "-o", str(DOWNLOAD_DIR / "%(title)s [%(id)s].%(ext)s"),
        "--print", "after_move:filepath",
    ]
    if login:
        command += ["--cookies-from-browser", "chrome"]
    command.append(url)

    try:
        popen_kwargs = {}
        if sys.platform == "win32":
            popen_kwargs["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
        else:
            popen_kwargs["start_new_session"] = True
        process = subprocess.Popen(
            command,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            **popen_kwargs,
        )
        with jobs_lock:
            jobs[job_id]["_process"] = process
            cancelled = jobs[job_id].get("status") == "cancelled"
        if cancelled:
            stop_process(process)
        filepath = None
        last_lines = []
        for line in process.stdout:
            line = line.strip()
            if not line:
                continue
            last_lines.append(line)
            last_lines = last_lines[-20:]
            match = re.search(r"(\d+(?:\.\d+)?)%", line)
            if match:
                with jobs_lock:
                    jobs[job_id]["progress"] = float(match.group(1))
            if Path(line).exists() and Path(line).is_file():
                filepath = line
        return_code = process.wait()
        with jobs_lock:
            if jobs[job_id].get("status") == "cancelled":
                jobs[job_id]["_process"] = None
                return
        if return_code == 0 and filepath:
            with jobs_lock:
                jobs[job_id].update(
                    status="completed",
                    progress=100,
                    file=Path(filepath).name,
                    filepath=filepath,
                    error=None,
                )
        else:
            with jobs_lock:
                jobs[job_id].update(
                    status="failed",
                    error="\n".join(last_lines[-5:]) or "Download failed",
                )
    except Exception as exc:
        with jobs_lock:
            jobs[job_id].update(status="failed", error=str(exc))



stream_locks = {}
stream_locks_lock = threading.Lock()
active_downloads = {}  # cache_key -> {process, url, quality, prefetch, progress}
active_downloads_lock = threading.Lock()
prefetch_attempts = {}
prefetch_lock = threading.Lock()


def cleanup_old_cache():
    """24 ghante se purani cache files aur adhoori .part files auto delete."""
    cache_dir = DOWNLOAD_DIR / "cache"
    if not cache_dir.exists():
        return
    now = time.time()
    for item in cache_dir.iterdir():
        try:
            age = now - item.stat().st_mtime
            if (item.suffix == ".part" and age > 3600) or age > 86400:
                item.unlink()
                print(f"Purani cache file delete: {item.name}")
        except Exception:
            pass



def tiktok_hd_download(url, target):
    """TikTok ki sab se oonchi quality (hdplay) direct download karo.
    Kaamyaab ho to True, warna False taake yt-dlp fallback chale."""
    try:
        api = "https://www.tikwm.com/api/?hd=1&url=" + quote(url, safe="")
        req = urllib.request.Request(api, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(req, timeout=20) as resp:
            data = json.loads(resp.read().decode("utf-8", "replace"))
        info = data.get("data") or {}
        video_url = info.get("hdplay") or info.get("play")
        if not video_url:
            print("TikTok HD link nahi mila, yt-dlp try kar raha hun")
            return False
        print("TikTok full HD link mil gaya, download kar raha hun")
        req = urllib.request.Request(video_url, headers={
            "User-Agent": "Mozilla/5.0",
            "Referer": "https://www.tiktok.com/",
        })
        with urllib.request.urlopen(req, timeout=60) as resp, open(target, "wb") as out:
            while True:
                chunk = resp.read(262144)
                if not chunk:
                    break
                out.write(chunk)
        if target.exists() and target.stat().st_size > 0:
            print(f"TikTok HD download tayyar: {target.stat().st_size // 1048576} MB")
            return True
        return False
    except Exception as exc:
        print(f"TikTok HD fail ({exc}), yt-dlp try kar raha hun")
        try:
            if target.exists():
                target.unlink()
        except Exception:
            pass
        return False


def cache_target(url, quality):
    is_audio = str(quality).strip().lower() in {"audio", "audio mp3", "mp3"}
    normalized = "audio" if is_audio else normalize_quality(quality)
    key = hashlib.sha256(f"{url}|{normalized}".encode()).hexdigest()[:24]
    cache_dir = DOWNLOAD_DIR / "cache"
    cache_dir.mkdir(exist_ok=True)
    ext = "mp3" if is_audio else "mp4"
    return cache_dir / f"{key}.{ext}", key, normalized, is_audio


def download_to_cache(url, quality, is_prefetch=False):
    """SaveClip app format url kholti hai; pehle PC par download, phir file bhejo."""
    is_audio = str(quality).strip().lower() in {"audio", "audio mp3", "mp3"}
    normalized = "audio" if is_audio else normalize_quality(quality)
    key = hashlib.sha256(f"{url}|{normalized}".encode()).hexdigest()[:24]
    cache_dir = DOWNLOAD_DIR / "cache"
    cache_dir.mkdir(exist_ok=True)
    ext = "mp3" if is_audio else "mp4"
    target = cache_dir / f"{key}.{ext}"
    if target.exists() and target.stat().st_size > 0:
        return target

    with stream_locks_lock:
        lock = stream_locks.setdefault(key, threading.Lock())
    with lock:
        if target.exists() and target.stat().st_size > 0:
            return target
        print(f"App download start: quality={normalized}")
        if "tiktok.com" in url and not is_audio:
            if tiktok_hd_download(url, target):
                return target
        download_url = url
        if is_snapchat(url):
            download_url = snapchat_resolve(url)["videoUrl"]
        if is_audio:
            command = [
                "yt-dlp", "--no-playlist", "--newline",
                "--concurrent-fragments", "16", "--buffer-size", "1M",
                "-f", "ba/b", "-x", "--audio-format", "mp3",
                "-o", str(cache_dir / f"{key}.%(ext)s"),
            ]
        else:
            command = [
                "yt-dlp", "--no-playlist", "--newline",
                "--concurrent-fragments", "16", "--buffer-size", "1M",
                "--format-sort", "res,vcodec:h264",
                "-f", make_format(download_url, normalized),
                "--merge-output-format", "mp4", "--remux-video", "mp4",
                "-o", str(cache_dir / f"{key}.%(ext)s"),
            ]
        command.append(download_url)
        attempts = [command]
        if "instagram.com" in url or "facebook.com" in url:
            for browser in ("chrome", "edge", "firefox"):
                attempts.append(command[:-1] + ["--cookies-from-browser", browser, download_url])
        last_error = "Download fail ho gaya"
        for attempt_no, command in enumerate(attempts):
            if attempt_no:
                print(f"Login cookies ke saath dobara try kar raha hun (attempt {attempt_no + 1})...")
            result = _run_download_command(command, key, url, normalized, is_prefetch, target)
            if result is not None:
                return result
            last_error = _run_download_command.last_error
            print(f"Download attempt fail: {last_error}")
        raise RuntimeError(last_error)


def _run_download_command(command, key, url, normalized, is_prefetch, target):
        process = subprocess.Popen(
            command,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
        )
        with active_downloads_lock:
            active_downloads[key] = {
                "process": process, "url": url, "quality": normalized,
                "prefetch": is_prefetch, "progress": 0,
            }
        last_lines = []
        last_percent = -10
        for line in process.stdout:
            line = line.strip()
            if not line:
                continue
            last_lines.append(line)
            last_lines = last_lines[-20:]
            match = re.search(r"(\d+(?:\.\d+)?)%", line)
            if match:
                with active_downloads_lock:
                    if key in active_downloads:
                        active_downloads[key]["progress"] = float(match.group(1))
            if match and float(match.group(1)) >= last_percent + 10:
                last_percent = float(match.group(1))
                print(f"Download progress: {line}")
        return_code = process.wait()
        with active_downloads_lock:
            active_downloads.pop(key, None)
        if return_code != 0 or not target.exists():
            _run_download_command.last_error = (
                last_lines[-1] if last_lines else "Download fail ho gaya")
            return None
        print(f"App download tayyar: {target.name}")
        return target


def prefetch(url):
    """Analyze ke foran baad sab se zyada use hone wali quality background mein download karo."""
    is_youtube = "youtube.com" in url or "youtu.be" in url
    quality = "1080"
    target, _, _, _ = cache_target(url, quality)
    if target.exists() and target.stat().st_size > 0:
        return
    with prefetch_lock:
        last = prefetch_attempts.get(url, 0)
        if time.time() - last < 600:
            print("Prefetch pehle se chal raha hai, dobara nahi chalaya")
            return
        prefetch_attempts[url] = time.time()
    def _run():
        try:
            print(f"Prefetch start: quality={quality}")
            download_to_cache(url, quality, is_prefetch=True)
            print("Prefetch complete")
        except Exception as exc:
            print(f"Prefetch fail: {exc}")
    threading.Thread(target=_run, daemon=True).start()



def cancel_competing_prefetch(url, keep_quality):
    """App ne download start kiya hai: doosri quality ka prefetch bandwidth
    kha raha ho to band kar do, taake poori speed app wale download ko mile.
    Same quality wala prefetch chal raha hai to use rehne do (head start hai)."""
    with active_downloads_lock:
        victims = [
            info for info in active_downloads.values()
            if info["prefetch"] and info["url"] == url
            and info["quality"] != keep_quality
        ]
    for info in victims:
        print(f"Prefetch band kiya (quality={info['quality']}), "
              "bandwidth app download ko di")
        try:
            info["process"].kill()
        except Exception:
            pass

class Handler(BaseHTTPRequestHandler):
    def send_json(self, data, status=200):
        body = json.dumps(data).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()

    def do_GET(self):
        parsed_url = urlparse(self.path)
        path = parsed_url.path
        query = {k: v[0] for k, v in parse_qs(parsed_url.query).items() if v}
        if path in {"/stream", "/api/stream"}:
            stream_url = query.get("url", "").strip()
            stream_quality = query.get("quality", "best")
            parsed_stream = urlparse(stream_url)
            if parsed_stream.scheme not in {"http", "https"} or not parsed_stream.netloc:
                self.send_json({"ok": False, "error": "Sahi video link bhejein"}, 400)
                return
            target, cache_key, normalized_q, want_audio = cache_target(stream_url, stream_quality)
            cancel_competing_prefetch(stream_url, normalized_q)
            if not (target.exists() and target.stat().st_size > 0):
                # Cache miss: PC download complete hone ka wait nahi, data
                # app ko foran bhejna start karo (saath cache mein bhi save).
                with stream_locks_lock:
                    lock = stream_locks.setdefault(cache_key, threading.Lock())
                if want_audio and lock.acquire(blocking=False):
                    try:
                        if want_audio:
                            pipe_command = [
                                "yt-dlp", "--no-playlist",
                                "--concurrent-fragments", "16",
                                "-f", "ba/b", "-x", "--audio-format", "mp3",
                                "-o", "-",
                            ]
                        else:
                            pipe_command = [
                                "yt-dlp", "--no-playlist",
                                "--concurrent-fragments", "16",
                                "-f", make_format(stream_url, normalized_q),
                                "--merge-output-format", "mp4",
                                "-o", "-",
                            ]
                        pipe_url = stream_url
                        if is_snapchat(stream_url):
                            pipe_url = snapchat_resolve(stream_url)["videoUrl"]
                        pipe_command.append(pipe_url)
                        print(f"Direct stream start: quality={normalized_q}")
                        print(f"Format: {make_format(stream_url, normalized_q)}")
                        process = subprocess.Popen(
                            pipe_command,
                            stdin=subprocess.DEVNULL,
                            stdout=subprocess.PIPE,
                            stderr=subprocess.PIPE,
                        )
                        def _log_stderr():
                            for line in process.stderr:
                                text = line.decode("utf-8", "replace").strip()
                                if text:
                                    print(f"yt-dlp: {text}")
                        threading.Thread(target=_log_stderr, daemon=True).start()
                        first = process.stdout.read(65536)
                        if first:
                            self.send_response(200)
                            self.send_header("Content-Type", "audio/mpeg" if want_audio else "video/mp4")
                            self.send_header("Content-Disposition",
                                             f'attachment; filename="{"audio.mp3" if want_audio else "video.mp4"}"')
                            self.end_headers()
                            sent = 0
                            try:
                                chunk = first
                                while chunk:
                                    self.wfile.write(chunk)
                                    sent += len(chunk)
                                    chunk = process.stdout.read(262144)
                                process.wait()
                                print(f"Direct stream complete: {sent // 1048576} MB "
                                      "(cache mein save nahi ki, disk free rahegi)")
                            except (BrokenPipeError, ConnectionResetError):
                                process.kill()
                                print("App ne download band kar diya")
                            return
                        process.wait()
                        print("Direct stream se data nahi aaya, normal download try kar raha hun")
                    finally:
                        lock.release()
            try:
                file_path = download_to_cache(stream_url, stream_quality)
            except Exception as exc:
                self.send_json({"ok": False, "error": str(exc)}, 502)
                return
            is_audio = file_path.suffix.lower() == ".mp3"
            size = file_path.stat().st_size
            start, end = 0, size - 1
            range_match = re.match(r"bytes=(\d*)-(\d*)$", self.headers.get("Range", "").strip())
            if range_match and (range_match.group(1) or range_match.group(2)):
                if range_match.group(1):
                    start = int(range_match.group(1))
                    if range_match.group(2):
                        end = min(int(range_match.group(2)), end)
                else:
                    start = max(size - int(range_match.group(2)), 0)
                if start > end or start >= size:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{size}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                self.send_response(206)
                self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
            else:
                self.send_response(200)
            self.send_header("Content-Type", "audio/mpeg" if is_audio else "video/mp4")
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(end - start + 1))
            self.send_header(
                "Content-Disposition",
                f'attachment; filename="{"audio.mp3" if is_audio else "video.mp4"}"',
            )
            self.end_headers()
            remaining = end - start + 1
            sent_ok = False
            try:
                with file_path.open("rb") as f:
                    f.seek(start)
                    while remaining > 0:
                        chunk = f.read(min(1024 * 1024, remaining))
                        if not chunk:
                            break
                        self.wfile.write(chunk)
                        remaining -= len(chunk)
                sent_ok = remaining == 0
            except (BrokenPipeError, ConnectionResetError):
                print("App ne download beech mein band kar diya, cache file rakhi hai")
            if sent_ok and start == 0 and end == size - 1:
                try:
                    file_path.unlink()
                    print(f"Download complete, cache file auto delete: {file_path.name}")
                except Exception:
                    pass
            cleanup_old_cache()
            return
        if path in {"/analyze", "/api/analyze", "/download", "/api/download"} and query.get("url"):
            self._handle_action(path, query)
            return
        if path in {"/status", "/api/status"} and (query.get("job_id") or query.get("jobId") or query.get("id")):
            job_id = query.get("job_id") or query.get("jobId") or query.get("id")
            with jobs_lock:
                job = jobs.get(job_id)
            if not job:
                self.send_json({"ok": False, "success": False, "error": "Job nahi mila"}, 404)
            else:
                self.send_json(job_payload(job))
            return
        if path in {"/health", "/api/health"}:
            self.send_json({"ok": True, "message": "Downloader backend chal raha hai"})
            return

        if path.startswith("/status/") or path.startswith("/api/status/"):
            job_id = path.rstrip("/").split("/")[-1]
            with jobs_lock:
                job = jobs.get(job_id)
                if not job:
                    self.send_json({"ok": False, "error": "Job nahi mila"}, 404)
                    return
            self.send_json(job_payload(job))
            return

        if path.startswith("/file/") or path.startswith("/api/file/"):
            job_id = path.rstrip("/").split("/")[-1]
            with jobs_lock:
                job = jobs.get(job_id)
                filepath = job.get("filepath") if job else None
            if not filepath or not Path(filepath).exists():
                self.send_json({"ok": False, "error": "File tayyar nahi hai"}, 404)
                return
            file_path = Path(filepath)
            size = file_path.stat().st_size
            start, end = 0, size - 1
            range_header = self.headers.get("Range", "")
            range_match = re.match(r"bytes=(\d*)-(\d*)$", range_header.strip())
            if range_match and (range_match.group(1) or range_match.group(2)):
                if range_match.group(1):
                    start = int(range_match.group(1))
                    if range_match.group(2):
                        end = min(int(range_match.group(2)), end)
                else:
                    start = max(size - int(range_match.group(2)), 0)
                if start > end or start >= size:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{size}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                self.send_response(206)
                self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
            else:
                self.send_response(200)
            # Emoji/Urdu titles header mein direct nahi ja sakte, is liye
            # ascii fallback ke saath UTF-8 filename bhi bheja jata hai.
            ascii_name = (
                file_path.name.encode("ascii", "ignore").decode().replace('"', "")
                or "video.mp4"
            )
            self.send_header("Content-Type", "video/mp4")
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(end - start + 1))
            self.send_header(
                "Content-Disposition",
                f"attachment; filename=\"{ascii_name}\"; "
                f"filename*=UTF-8''{quote(file_path.name)}",
            )
            self.end_headers()
            remaining = end - start + 1
            with file_path.open("rb") as f:
                f.seek(start)
                while remaining > 0:
                    chunk = f.read(min(1024 * 1024, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
            return

        self.send_json({"ok": False, "error": "Route nahi mila"}, 404)

    def _read_body(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        try:
            data = json.loads(raw or b"{}")
        except Exception:
            form = parse_qs(raw.decode("utf-8", "replace"))
            data = {key: values[0] for key, values in form.items() if values}
        if isinstance(data, dict) and isinstance(data.get("data"), dict):
            merged = dict(data["data"]); merged.update({k: v for k, v in data.items() if k != "data"})
            return merged
        return data if isinstance(data, dict) else {}

    def do_POST(self):
        path = urlparse(self.path).path
        if path in {"/status", "/api/status", "/cancel", "/api/cancel"}:
            data = self._read_body()
            job_id = str(data.get("job_id") or data.get("jobId") or data.get("id") or "")
            with jobs_lock:
                job = jobs.get(job_id)
                if not job:
                    self.send_json({"ok": False, "success": False, "error": "Job nahi mila"}, 404)
                    return
                if "cancel" in path and job.get("status") not in {"completed", "failed", "cancelled"}:
                    job["status"] = "cancelled"
                    process = job.get("_process")
                else:
                    process = None
            if process is not None:
                stop_process(process)
            with jobs_lock:
                job = jobs.get(job_id)
            self.send_json(job_payload(job))
            return
        if path.startswith("/cancel/") or path.startswith("/api/cancel/"):
            job_id = path.rstrip("/").split("/")[-1]
            with jobs_lock:
                job = jobs.get(job_id)
                if not job:
                    self.send_json({"ok": False, "error": "Job nahi mila"}, 404)
                    return
                if job.get("status") in {"completed", "failed", "cancelled"}:
                    self.send_json(
                        {"ok": True, "job_id": job_id, "status": job["status"]}
                    )
                    return
                job["status"] = "cancelled"
                process = job.get("_process")
            if process is not None:
                stop_process(process)
            self.send_json({"ok": True, "job_id": job_id, "status": "cancelled"})
            return
        if path not in {"/download", "/api/download", "/analyze", "/api/analyze"}:
            self.send_json({"ok": False, "success": False, "error": "Route nahi mila"}, 404)
            return

        try:
            data = self._read_body()
        except Exception:
            self.send_json({"ok": False, "success": False, "error": "Request ghalat hai"}, 400)
            return
        self._handle_action(path, data)

    def _handle_action(self, path, data):
        print(f"Request {path} keys: {sorted(data.keys())}")
        url = str(
            data.get("url") or data.get("link") or data.get("video_url")
            or data.get("videoUrl") or data.get("video_link") or data.get("videoLink")
            or data.get("input") or data.get("text") or ""
        ).strip()
        quality = normalize_quality(
            data.get("quality") or data.get("selected_quality")
            or data.get("selectedQuality") or data.get("resolution")
            or data.get("height") or data.get("format_id") or data.get("formatId")
            or data.get("format") or data.get("value")
        )
        login = data.get("login") in {True, "true", "True", 1, "1"}
        parsed = urlparse(url)
        if parsed.scheme not in {"http", "https"} or not parsed.netloc:
            self.send_json(
                {"ok": False, "success": False, "error": "Sahi video link bhejein"},
                400,
            )
            return

        if path in {"/analyze", "/api/analyze"}:
            try:
                result = analyze_video(url, login, self.headers.get('Host'))
                prefetch(url)
                print(f"App ko analyze jawab: title={result.get('title')!r} "
                      f"qualities={result.get('qualities')}")
                self.send_json(result)
            except UnsupportedPlatformError:
                print("Unsupported platform, app ko saaf error bhej raha hun")
                self.send_json(unsupported_result(url))
            except subprocess.TimeoutExpired:
                print("Analyze timeout, default qualities bhej raha hun")
                with analyze_cache_lock:
                    analyze_cache[(url, login)] = (time.time(), {
                        "ok": True, "success": True, "status": "success",
                        "data": {"title": "Video", "formats": [
                            {"quality": q, "label": q, "height": int(q[:-1]),
                             "resolution": q, "ext": "mp4"}
                            for q in (["1080p", "720p", "480p"]
                                      if "youtube" in url or "youtu.be" in url
                                      else ["best"])
                        ]},
                    })
                prefetch(url)
                self.send_json(fallback_analyze(url, self.headers.get('Host')))
            except Exception as exc:
                print(f"Analyze fail ({exc}), default qualities bhej raha hun")
                prefetch(url)
                self.send_json(fallback_analyze(url, self.headers.get('Host')))
            return

        job_id = uuid.uuid4().hex
        with jobs_lock:
            jobs[job_id] = {
                "job_id": job_id,
                "status": "queued",
                "progress": 0,
                "url": url,
                "quality": quality,
                "file": None,
                "error": None,
                "_process": None,
            }
        threading.Thread(
            target=run_download,
            args=(job_id, url, quality, login),
            daemon=True,
        ).start()
        with jobs_lock:
            job = dict(jobs[job_id])
        self.send_json(job_payload(job))

    def log_message(self, format, *args):
        print(f"{self.client_address[0]} - {format % args}")


if __name__ == "__main__":
    cleanup_old_cache()
    print("SaveClip backend v26 start ho gaya hai")
    print(f"Mobile app mein ye address use karein: http://{local_ip()}:{PORT}")
    print("Band karne ke liye Ctrl + C dabayein")
    ThreadingHTTPServer((HOST, PORT), Handler).serve_forever()
