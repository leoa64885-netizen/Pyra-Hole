import json
import socket
import subprocess
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from unittest.mock import MagicMock, patch

import server


class TestPyraHoleBackend(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.httpd = ThreadingHTTPServer(("127.0.0.1", 0), server.PyraHoleRequestHandler)
        cls.port = cls.httpd.server_address[1]
        cls.base_url = f"http://127.0.0.1:{cls.port}"
        cls.thread = threading.Thread(target=cls.httpd.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.httpd.shutdown()
        cls.httpd.server_close()

    def _get(self, path: str, headers: dict[str, str] | None = None):
        req = urllib.request.Request(f"{self.base_url}{path}", headers=headers or {})
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                return resp.status, dict(resp.headers), resp.read()
        except urllib.error.HTTPError as err:
            return err.code, dict(err.headers), err.read()

    def test_health_endpoint(self):
        status, headers, body = self._get("/health")
        self.assertEqual(status, 200)
        self.assertIn("application/json", headers.get("Content-Type", ""))
        data = json.loads(body.decode("utf-8"))
        self.assertTrue(data["ok"])
        self.assertEqual(data["status"], "running")
        self.assertEqual(data["app"], "Pyra Hole Backend")
        self.assertEqual(data["supported_qualities"], ["720p", "1080p", "1440p", "2160p"])
        self.assertIn("ffmpeg_available", data)
        self.assertIn("yt_dlp_available", data)

    def test_url_validation_and_ssrf_protection(self):
        for bad in (
            "",
            "ftp://example.com/video.mp4",
            "http://127.0.0.1:8765/health",
            "http://192.168.1.10/secret.mp4",
            "http://localhost/video.mp4",
        ):
            with self.assertRaises(server.BackendRequestError):
                server.validate_media_url(bad, resolve_dns=False)

        self.assertEqual(
            server.validate_media_url("https://www.youtube.com/watch?v=dQw4w9WgXcQ", resolve_dns=False),
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        )

    def test_drm_rejection_on_analyze(self):
        status, _, body = self._get("/api/analyze?url=https%3A%2F%2Fwww.netflix.com%2Ftitle%2F80057281")
        data = json.loads(body.decode("utf-8"))
        self.assertEqual(status, 422)
        self.assertFalse(data["ok"])
        self.assertEqual(data["error_code"], "DRM_PROTECTED")

    def test_analyze_timeout_never_returns_fake_qualities(self):
        orig_getaddrinfo = socket.getaddrinfo

        def selective_dns(host, port, *args, **kwargs):
            if "youtube.com" in host:
                return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("142.250.72.14", 0))]
            return orig_getaddrinfo(host, port, *args, **kwargs)

        with patch("server.socket.getaddrinfo", side_effect=selective_dns), \
             patch("server.shutil.which", return_value="/usr/bin/yt-dlp"), \
             patch("server.subprocess.run", side_effect=subprocess.TimeoutExpired(cmd="yt-dlp", timeout=25)):
            status, _, body = self._get(
                "/api/analyze?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Dtimeout123"
            )
            self.assertEqual(status, 504)
            data = json.loads(body.decode("utf-8"))
            self.assertFalse(data["ok"])
            self.assertEqual(data["error_code"], "ANALYZE_TIMEOUT")
            self.assertNotIn("formats", data)

    def test_empty_formats_never_returns_fake_best(self):
        empty_info = {"id": "empty1", "title": "Broken Page", "formats": []}
        fake_proc = MagicMock(returncode=0, stdout=json.dumps(empty_info), stderr="")
        orig_getaddrinfo = socket.getaddrinfo

        def selective_dns(host, port, *args, **kwargs):
            if "youtube.com" in host:
                return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("142.250.72.14", 0))]
            return orig_getaddrinfo(host, port, *args, **kwargs)

        with patch("server.socket.getaddrinfo", side_effect=selective_dns), \
             patch("server.shutil.which", return_value="/usr/bin/yt-dlp"), \
             patch("server.subprocess.run", return_value=fake_proc):
            status, _, body = self._get(
                "/api/analyze?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Dnoformats1"
            )
            self.assertEqual(status, 422)
            data = json.loads(body.decode("utf-8"))
            self.assertFalse(data["ok"])
            self.assertEqual(data["error_code"], "NO_FORMATS_FOUND")

    def test_genuine_quality_detection_never_upscales(self):
        fake_info_720 = {
            "id": "abc",
            "title": "720p Source",
            "formats": [
                {"format_id": "18", "width": 640, "height": 360, "vcodec": "avc1", "acodec": "mp4a", "filesize": 5_000_000},
                {"format_id": "136", "width": 1280, "height": 720, "vcodec": "avc1", "acodec": "none", "filesize": 12_000_000},
                {"format_id": "140", "vcodec": "none", "acodec": "mp4a", "filesize": 2_000_000},
            ],
        }
        formats = server.extract_genuine_qualities(fake_info_720, "https://example.com/v", self.base_url)
        qualities = [f["quality"] for f in formats]
        self.assertEqual(qualities, ["720p"])
        self.assertEqual(formats[0]["fileSizeBytes"], 14_000_000)
        self.assertTrue(formats[0]["requiresMuxing"])

        fake_info_portrait = {
            "id": "short1",
            "formats": [
                {"format_id": "1", "width": 1080, "height": 1920, "vcodec": "avc1", "acodec": "mp4a", "filesize": 8_000_000},
            ],
        }
        p_formats = server.extract_genuine_qualities(fake_info_portrait, "https://example.com/s", self.base_url)
        self.assertEqual([f["quality"] for f in p_formats], ["1080p"])

        fake_info_4k = {
            "id": "4k",
            "formats": [
                {"format_id": "313", "width": 3840, "height": 2160, "vcodec": "vp9", "acodec": "none"},
                {"format_id": "271", "width": 2560, "height": 1440, "vcodec": "vp9", "acodec": "none"},
                {"format_id": "137", "width": 1920, "height": 1080, "vcodec": "avc1", "acodec": "none"},
                {"format_id": "136", "width": 1280, "height": 720, "vcodec": "avc1", "acodec": "none"},
            ],
        }
        f4k = server.extract_genuine_qualities(fake_info_4k, "https://example.com/4k", self.base_url)
        self.assertEqual([f["quality"] for f in f4k], ["2160p", "1440p", "1080p", "720p"])

    def test_stream_serves_real_media_bytes_and_headers(self):
        test_url = "https://example.com/sample-test-video.mp4"
        _, target, _ = server.safe_cache_paths(test_url, "1080p", "mp4")
        sample_bytes = b"\x00\x00\x00\x18ftypmp42" + (b"A" * 4096)
        target.write_bytes(sample_bytes)
        try:
            status_bad, _, body_bad = self._get("/api/stream?url=http%3A%2F%2F127.0.0.1%2Fx.mp4&quality=1080p")
            self.assertEqual(status_bad, 400)
            self.assertFalse(json.loads(body_bad.decode("utf-8"))["ok"])

            _, safe_path, _ = server.safe_cache_paths("../../etc/passwd", "../../../evil", "mp4")
            self.assertEqual(safe_path.parent, server.CACHE_DIR.resolve())

            orig_getaddrinfo = socket.getaddrinfo

            def selective_dns(host, port, *args, **kwargs):
                if host == "example.com":
                    return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("93.184.216.34", 0))]
                return orig_getaddrinfo(host, port, *args, **kwargs)

            with patch("server.socket.getaddrinfo", side_effect=selective_dns):
                status, headers, body = self._get(
                    "/api/stream?url=https%3A%2F%2Fexample.com%2Fsample-test-video.mp4&quality=1080p&title=DemoClip"
                )
                self.assertEqual(status, 200)
                self.assertEqual(headers.get("Content-Type"), "video/mp4")
                self.assertEqual(headers.get("Accept-Ranges"), "bytes")
                self.assertEqual(int(headers.get("Content-Length", "0")), len(sample_bytes))
                self.assertIn("DemoClip.mp4", headers.get("Content-Disposition", ""))
                self.assertEqual(body, sample_bytes)

                req = urllib.request.Request(
                    f"{self.base_url}/api/stream?url=https%3A%2F%2Fexample.com%2Fsample-test-video.mp4&quality=1080p",
                    headers={"Range": "bytes=0-15"},
                )
                with urllib.request.urlopen(req, timeout=5) as resp:
                    self.assertEqual(resp.status, 206)
                    self.assertEqual(resp.headers.get("Content-Range"), f"bytes 0-15/{len(sample_bytes)}")
                    self.assertEqual(resp.read(), sample_bytes[:16])
        finally:
            target.unlink(missing_ok=True)

    def test_not_found_endpoint(self):
        status, _, body = self._get("/api/nonexistent")
        self.assertEqual(status, 404)
        self.assertEqual(json.loads(body.decode("utf-8"))["error_code"], "NOT_FOUND")

    def test_analyze_endpoint_never_exposes_0_0_0_0_and_returns_real_contract(self):
        yt_info = {
            "id": "dQw4w9WgXcQ",
            "title": "Sample Real Video",
            "thumbnail": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            "duration": 212,
            "extractor": "youtube",
            "formats": [
                {"format_id": "137", "width": 1920, "height": 1080, "vcodec": "avc1", "acodec": "none", "filesize": 25_000_000},
                {"format_id": "136", "width": 1280, "height": 720, "vcodec": "avc1", "acodec": "none", "filesize": 12_000_000},
                {"format_id": "140", "vcodec": "none", "acodec": "mp4a", "filesize": 3_000_000},
            ],
        }
        fake_proc = MagicMock(returncode=0, stdout=json.dumps(yt_info), stderr="")
        orig_getaddrinfo = socket.getaddrinfo

        def selective_dns(host, port, *args, **kwargs):
            if "youtube.com" in host:
                return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("142.250.72.14", 0))]
            return orig_getaddrinfo(host, port, *args, **kwargs)

        with patch("server.socket.getaddrinfo", side_effect=selective_dns), \
             patch("server.shutil.which", return_value="/usr/bin/yt-dlp"), \
             patch("server.subprocess.run", return_value=fake_proc):
            status, _, body = self._get(
                "/api/analyze?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3DdQw4w9WgXcQ",
                headers={"Host": "0.0.0.0:8765"},
            )
            self.assertEqual(status, 200)
            data = json.loads(body.decode("utf-8"))
            self.assertTrue(data["ok"])
            self.assertEqual(data["title"], "Sample Real Video")
            self.assertEqual(data["platform"], "YouTube")
            self.assertEqual(data["durationSeconds"], 212)
            self.assertEqual(data["availableQualities"], ["1080p", "720p"])
            self.assertEqual(data["recommendedQuality"], "1080p")
            self.assertNotIn("0.0.0.0", data["downloadableUrl"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
