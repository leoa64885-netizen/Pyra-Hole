package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clipboard.ClipboardHelper
import com.example.data.detector.PlatformDetector
import com.example.data.detector.UrlValidationResult
import com.example.data.extraction.BackendConfig
import com.example.data.extraction.RemoteExtractionService
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.AnimationQualityTier
import com.example.domain.model.ExtractionErrorType
import com.example.domain.model.ExtractionRequest
import com.example.domain.model.ExtractionStage
import com.example.domain.model.RequestSource
import com.example.graphics.AccretionDiskRenderer
import com.example.graphics.EnergyParticleSystem
import com.example.graphics.EventHorizonRenderer
import com.example.graphics.GravitationalLensingRenderer
import com.example.graphics.LightingController
import com.example.performance.AdaptiveGraphicsManager
import com.example.performance.AdaptivePerformanceManager
import com.example.ui.animation.BlackHoleAnimationController
import com.example.ui.animation.BlackHoleVisualState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Pyra Hole", appName)
    }

    @Test
    fun `platform detector validates urls and extracts from share text`() {
        val valid = PlatformDetector.validateAndNormalizeUrl(
            "Watch this clip https://www.youtube.com/shorts/abc123XYZ99"
        )
        assertTrue(valid is UrlValidationResult.Valid)
        val result = valid as UrlValidationResult.Valid
        assertEquals("YouTube", result.platform.displayName)
        assertFalse(result.platform.isDirectMedia)

        val direct = PlatformDetector.validateAndNormalizeUrl("https://cdn.example.org/video/clip.mp4")
        assertTrue(direct is UrlValidationResult.Valid)
        assertTrue((direct as UrlValidationResult.Valid).platform.isDirectMedia)

        val noScheme = PlatformDetector.validateAndNormalizeUrl("Watch this www.youtube.com/watch?v=dQw4w9WgXcQ!")
        assertTrue(noScheme is UrlValidationResult.Valid)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", (noScheme as UrlValidationResult.Valid).normalizedUrl)

        val invalid = PlatformDetector.validateAndNormalizeUrl("not a valid link")
        assertTrue(invalid is UrlValidationResult.Invalid)
    }

    @Test
    fun `clipboard helper auto-detects embedded and multi-item media urls`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val clip = ClipData.newPlainText("title", "Check out this reel").apply {
            addItem(ClipData.Item("https://www.instagram.com/reel/abc987/?igsh=123)."))
        }
        manager.setPrimaryClip(clip)

        val detected = ClipboardHelper.readValidMediaUrl(context)
        assertTrue(detected != null)
        assertEquals("Instagram", detected?.platform?.displayName)
        assertEquals("https://www.instagram.com/reel/abc987/?igsh=123", detected?.normalizedUrl)
    }

    @Test
    fun `remote extraction service requires configured backend and never fakes files`() = runTest {
        val service = RemoteExtractionService(backendUrlProvider = { "" })

        val req = ExtractionRequest(
            rawInput = "https://www.instagram.com/reel/test123/",
            normalizedUrl = "https://www.instagram.com/reel/test123/",
            source = RequestSource.CLIPBOARD
        )
        val submitted = service.submitUrl(req)
        assertTrue(submitted.isSuccess)

        val analyzed = service.analyzeUrl(submitted.getOrThrow().normalizedUrl)
        assertTrue(analyzed.isFailure)
        val err = service.handleExtractionError(analyzed.exceptionOrNull()!!)
        assertEquals(ExtractionErrorType.BACKEND_UNAVAILABLE, err.type)

        assertEquals("http://192.168.1.50:8765", BackendConfig.normalizeBackendUrl("192.168.1.50"))
    }

    @Test
    fun `remote extraction service communicates over real http with health analyze zero-ip rewrite and quality unavailable handling`() =
        runTest {
            val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
            val port = server.address.port
            server.createContext("/health") { exchange ->
                val body = """{"ok":true,"status":"running","app":"Pyra Hole Backend","version":"1.0.0","yt_dlp_available":true,"ffmpeg_available":true}"""
                    .toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.createContext("/api/analyze") { exchange ->
                val body = """
                    {
                      "ok": true,
                      "title": "Sample HTTP Video",
                      "thumbnailUrl": "https://example.com/thumb.jpg",
                      "platform": "YouTube",
                      "durationSeconds": 95,
                      "mimeType": "video/mp4",
                      "fileExtension": "mp4",
                      "fileSizeBytes": 8400000,
                      "availableQualities": ["720p"],
                      "recommendedQuality": "720p",
                      "formats": [
                        {
                          "quality": "720p",
                          "label": "720p HD",
                          "tierResolution": 720,
                          "mimeType": "video/mp4",
                          "fileExtension": "mp4",
                          "fileSizeBytes": 8400000,
                          "downloadableUrl": "http://0.0.0.0:$port/api/stream?url=https%3A%2F%2Fexample.com%2Fv&quality=720p"
                        }
                      ],
                      "downloadableUrl": "http://0.0.0.0:$port/api/stream?url=https%3A%2F%2Fexample.com%2Fv&quality=720p"
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            try {
                val baseUrl = "http://127.0.0.1:$port"
                val service = RemoteExtractionService(backendUrlProvider = { baseUrl })

                val healthResult = service.checkHealth(baseUrl)
                assertTrue(healthResult.isSuccess)
                assertTrue(healthResult.getOrThrow().isReachable)
                assertTrue(healthResult.getOrThrow().ytDlpAvailable)

                val req2160 = ExtractionRequest(
                    rawInput = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                    normalizedUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                    source = RequestSource.CLIPBOARD,
                    preferredQuality = com.example.data.preferences.VideoQualityOption.P2160
                )
                assertTrue(service.analyzeUrl(req2160.normalizedUrl).isSuccess)

                // Requesting 2160p when only 720p exists raises QualityUnavailableException (never silently converts)
                val extract2160 = service.extractMedia(req2160)
                assertTrue(extract2160.isFailure)
                val qErr = extract2160.exceptionOrNull() as com.example.data.extraction.QualityUnavailableException
                assertEquals(listOf("720p"), qErr.payload.availableQualities)
                assertFalse(qErr.payload.formats[0].downloadableUrl.contains("0.0.0.0"))
                assertTrue(qErr.payload.formats[0].downloadableUrl.contains("127.0.0.1:$port/api/stream"))

                // Confirming genuine 720p produces reachable stream URL
                val req720 = req2160.copy(preferredQuality = com.example.data.preferences.VideoQualityOption.P720)
                val extract720 = service.extractMedia(req720)
                assertTrue(extract720.isSuccess)
                assertEquals("720p", extract720.getOrThrow().selectedQuality)
                assertTrue(extract720.getOrThrow().downloadableUrl.startsWith("http://127.0.0.1:$port/api/stream"))
            } finally {
                server.stop(0)
            }
        }

    @Test
    fun `animation controller drives independent ring speeds and state transitions`() {
        val controller = BlackHoleAnimationController()
        controller.updateState(BlackHoleVisualState.PROCESSING)
        controller.processingStage = ExtractionStage.DOWNLOADING
        controller.processingProgress = 0.5f

        repeat(20) { controller.stepFrame(0.016f) }

        assertTrue(controller.mainRingAngleDeg > 0f)
        assertTrue(controller.secondaryRingAngleDeg < 0f)
        assertTrue(controller.mainRingAngleDeg != -controller.secondaryRingAngleDeg)
        val processingEnergy = controller.energyIntensity

        controller.updateState(BlackHoleVisualState.ERROR)
        repeat(45) { controller.stepFrame(0.016f) }

        assertTrue(controller.energyIntensity < processingEnergy)
    }

    @Test
    fun `extraction speed smoothly scales particle spawn rate and orbital velocity`() {
        val slowCtrl = BlackHoleAnimationController()
        slowCtrl.updateState(BlackHoleVisualState.PROCESSING)
        slowCtrl.processingStage = ExtractionStage.DOWNLOADING
        slowCtrl.processingProgress = 0.4f
        slowCtrl.transferSpeedBytesPerSec = 120_000L

        val fastCtrl = BlackHoleAnimationController()
        fastCtrl.updateState(BlackHoleVisualState.PROCESSING)
        fastCtrl.processingStage = ExtractionStage.DOWNLOADING
        fastCtrl.processingProgress = 0.4f
        fastCtrl.transferSpeedBytesPerSec = 10_485_760L

        var maxFastPulse = 0f
        var minFastPulse = Float.MAX_VALUE
        var maxSlowPulse = 0f
        var minSlowPulse = Float.MAX_VALUE

        repeat(60) {
            slowCtrl.stepFrame(0.016f)
            fastCtrl.stepFrame(0.016f)
            maxFastPulse = maxOf(maxFastPulse, fastCtrl.ringPulseFactor)
            minFastPulse = minOf(minFastPulse, fastCtrl.ringPulseFactor)
            maxSlowPulse = maxOf(maxSlowPulse, slowCtrl.ringPulseFactor)
            minSlowPulse = minOf(minSlowPulse, slowCtrl.ringPulseFactor)
        }

        assertTrue(fastCtrl.particleSpawnDensity > slowCtrl.particleSpawnDensity)
        assertTrue(fastCtrl.particleSpawnClock > slowCtrl.particleSpawnClock)
        assertTrue(fastCtrl.particleTimeRad > slowCtrl.particleTimeRad)
        assertTrue(fastCtrl.mainRingAngleDeg > slowCtrl.mainRingAngleDeg)
        assertTrue(kotlin.math.abs(fastCtrl.secondaryRingAngleDeg) > kotlin.math.abs(slowCtrl.secondaryRingAngleDeg))
        assertTrue((maxFastPulse - minFastPulse) > (maxSlowPulse - minSlowPulse))
        assertTrue(maxFastPulse > 1.15f)
    }

    @Test
    fun `minimalist analytical glsl es 300 shader assets are bundled cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shaderFiles = listOf(
            "shaders/fullscreen_quad.vert",
            "shaders/black_hole_scene.frag",
            "shaders/particles.vert",
            "shaders/particles.frag",
            "shaders/blit.frag"
        )
        for (path in shaderFiles) {
            val content = context.assets.open(path).bufferedReader().use { it.readText() }
            assertTrue("Missing #version 300 es in $path", content.contains("#version 300 es"))
            assertTrue("Missing main() in $path", content.contains("void main()"))
        }

        val sceneFrag = context.assets.open("shaders/black_hole_scene.frag").bufferedReader().use { it.readText() }
        assertTrue("Scene shader should evaluate disk analytically", sceneFrag.contains("evalAnalyticalDisk"))
        assertTrue("Scene shader should declare uRingPulse", sceneFrag.contains("uniform float uRingPulse"))
        assertTrue("Scene shader should declare uExtractionSpeed", sceneFrag.contains("uniform float uExtractionSpeed"))
        assertFalse("Scene shader should not depend on noise texture", sceneFrag.contains("uNoiseTex"))

        val quadVert = context.assets.open("shaders/fullscreen_quad.vert").bufferedReader().use { it.readText() }
        assertTrue("Fullscreen quad should bind explicit location 0", quadVert.contains("layout(location = 0)"))

        val blitFrag = context.assets.open("shaders/blit.frag").bufferedReader().use { it.readText() }
        assertTrue("Blit shader should use mediump precision", blitFrag.contains("precision mediump float"))
    }

    @Test
    fun `adaptive graphics four modes and sub-renderers scale cleanly`() {
        assertEquals(4, AnimationQualityMode.entries.size)
        val lite = AdaptiveGraphicsManager.profileForTier(AnimationQualityTier.LITE)
        val balanced = AdaptiveGraphicsManager.profileForTier(AnimationQualityTier.BALANCED)
        val high = AdaptiveGraphicsManager.profileForTier(AnimationQualityTier.HIGH)

        assertTrue(lite.renderScale < balanced.renderScale)
        assertEquals(1.0f, balanced.renderScale, 0.001f)
        assertEquals(1.0f, high.renderScale, 0.001f)
        assertEquals(0, lite.particleCount)
        assertEquals(10, balanced.particleCount)
        assertEquals(22, high.particleCount)
        assertTrue(high.particleCount <= EnergyParticleSystem.MAX_PARTICLES)
        assertEquals(30, lite.targetFps)
        assertEquals(60, balanced.targetFps)
        assertEquals(60, high.targetFps)

        val controller = BlackHoleAnimationController()
        val horizon = EventHorizonRenderer()
        val disk = AccretionDiskRenderer()
        val lensing = GravitationalLensingRenderer()
        val lighting = LightingController()

        controller.updateState(BlackHoleVisualState.PROCESSING)
        controller.processingStage = ExtractionStage.DOWNLOADING
        repeat(15) { controller.stepFrame(0.016f) }

        horizon.updateFromController(controller)
        disk.updateFromController(controller)
        lensing.updateFromController(controller, enableGravitationalLens = true)
        lighting.updateFromController(controller, 0f)

        assertTrue(horizon.photonRingIntensity > 1.0f)
        assertTrue(disk.diskIntensity > 1.0f)
        assertTrue(lensing.lensingStrength > 1.0f)
    }

    @Test
    fun `adaptive performance hysteresis avoids oscillation and respects cooldowns`() {
        val heldDuringCooldown = AdaptivePerformanceManager.evaluateAutoTierTransition(
            currentTier = AnimationQualityTier.HIGH,
            droppedRatio = 0.30f,
            avgGpuMs = 15.8f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 40f,
            isConstrained = false,
            nowMs = 3_000L,
            lastTierChangeMs = 0L,
            smoothStreakStartMs = 0L
        )
        assertEquals(AnimationQualityTier.HIGH, heldDuringCooldown.first)

        val downgraded = AdaptivePerformanceManager.evaluateAutoTierTransition(
            currentTier = AnimationQualityTier.HIGH,
            droppedRatio = 0.08f,
            avgGpuMs = 15.5f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 45f,
            isConstrained = false,
            nowMs = 6_000L,
            lastTierChangeMs = 0L,
            smoothStreakStartMs = 0L
        )
        assertEquals(AnimationQualityTier.BALANCED, downgraded.first)

        val constrainedHold = AdaptivePerformanceManager.evaluateAutoTierTransition(
            currentTier = AnimationQualityTier.BALANCED,
            droppedRatio = 0.0f,
            avgGpuMs = 6.0f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 20f,
            isConstrained = true,
            nowMs = 25_000L,
            lastTierChangeMs = 6_000L,
            smoothStreakStartMs = 6_000L
        )
        assertEquals(AnimationQualityTier.BALANCED, constrainedHold.first)

        val upgraded = AdaptivePerformanceManager.evaluateAutoTierTransition(
            currentTier = AnimationQualityTier.BALANCED,
            droppedRatio = 0.01f,
            avgGpuMs = 7.2f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 24f,
            isConstrained = false,
            nowMs = 20_000L,
            lastTierChangeMs = 6_000L,
            smoothStreakStartMs = 6_000L
        )
        assertEquals(AnimationQualityTier.HIGH, upgraded.first)
    }
}
