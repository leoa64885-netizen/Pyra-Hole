package com.example

import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.AnimationQualityTier
import com.example.domain.model.ExtractionStage
import com.example.graphics.AccretionDiskRenderer
import com.example.graphics.EnergyParticleSystem
import com.example.graphics.EventHorizonRenderer
import com.example.graphics.GravitationalLensingRenderer
import com.example.graphics.LightingController
import com.example.performance.AdaptiveGraphicsManager
import com.example.performance.AdaptivePerformanceManager
import com.example.ui.animation.BlackHoleAnimationController
import com.example.ui.animation.BlackHoleVisualState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExampleUnitTest {

    @Test
    fun `animation controller steps independent ring speeds and states without snapshot locks`() {
        val controller = BlackHoleAnimationController()
        controller.updateState(BlackHoleVisualState.PROCESSING)
        controller.processingStage = ExtractionStage.DOWNLOADING
        controller.processingProgress = 0.6f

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
        slowCtrl.transferSpeedBytesPerSec = 120_000L // ~117 KB/s

        val fastCtrl = BlackHoleAnimationController()
        fastCtrl.updateState(BlackHoleVisualState.PROCESSING)
        fastCtrl.processingStage = ExtractionStage.DOWNLOADING
        fastCtrl.processingProgress = 0.4f
        fastCtrl.transferSpeedBytesPerSec = 10_485_760L // 10 MB/s

        val slowDisk = AccretionDiskRenderer()
        val fastDisk = AccretionDiskRenderer()
        val slowHorizon = EventHorizonRenderer()
        val fastHorizon = EventHorizonRenderer()
        val slowLensing = GravitationalLensingRenderer()
        val fastLensing = GravitationalLensingRenderer()

        var maxFastRingPulse = 0f
        var minFastRingPulse = Float.MAX_VALUE
        var maxSlowRingPulse = 0f
        var minSlowRingPulse = Float.MAX_VALUE

        repeat(60) {
            slowCtrl.stepFrame(0.016f)
            fastCtrl.stepFrame(0.016f)
            maxFastRingPulse = maxOf(maxFastRingPulse, fastCtrl.ringPulseFactor)
            minFastRingPulse = minOf(minFastRingPulse, fastCtrl.ringPulseFactor)
            maxSlowRingPulse = maxOf(maxSlowRingPulse, slowCtrl.ringPulseFactor)
            minSlowRingPulse = minOf(minSlowRingPulse, slowCtrl.ringPulseFactor)
        }

        slowDisk.updateFromController(slowCtrl)
        fastDisk.updateFromController(fastCtrl)
        slowHorizon.updateFromController(slowCtrl)
        fastHorizon.updateFromController(fastCtrl)
        slowLensing.updateFromController(slowCtrl, enableGravitationalLens = true)
        fastLensing.updateFromController(fastCtrl, enableGravitationalLens = true)

        assertTrue(fastCtrl.smoothedExtractionSpeed > slowCtrl.smoothedExtractionSpeed)
        assertTrue(fastCtrl.particleSpawnDensity > slowCtrl.particleSpawnDensity)
        assertTrue(fastCtrl.particleSpawnClock > slowCtrl.particleSpawnClock)
        assertTrue(fastCtrl.particleTimeRad > slowCtrl.particleTimeRad)
        assertTrue(fastCtrl.mainRingAngleDeg > slowCtrl.mainRingAngleDeg)
        assertTrue(kotlin.math.abs(fastCtrl.secondaryRingAngleDeg) > kotlin.math.abs(slowCtrl.secondaryRingAngleDeg))
        assertTrue((maxFastRingPulse - minFastRingPulse) > (maxSlowRingPulse - minSlowRingPulse))
        assertTrue(maxFastRingPulse > 1.15f)
        assertTrue(fastDisk.diskIntensity > slowDisk.diskIntensity)
        assertTrue(fastHorizon.photonRingIntensity > slowHorizon.photonRingIntensity)
        assertTrue(fastLensing.waveStrength > slowLensing.waveStrength)
    }

    @Test
    fun `active extraction sphere pulse and stage transitions remain smooth and jitter-free`() {
        val controller = BlackHoleAnimationController()
        controller.updateState(BlackHoleVisualState.PROCESSING)
        controller.processingStage = ExtractionStage.ANALYZING_MEDIA
        controller.transferSpeedBytesPerSec = 8_000_000L

        var prevScale = controller.sphereScale
        var prevPulse = controller.ringPulseFactor
        var prevHaloPulse = controller.haloPulseFactor
        var maxScaleStep = 0f
        var maxPulseStep = 0f
        var maxHaloStep = 0f

        repeat(180) { frame ->
            if (frame == 45) controller.processingStage = ExtractionStage.PREPARING_DOWNLOAD
            if (frame == 90) controller.processingStage = ExtractionStage.DOWNLOADING
            controller.stepFrame(0.016f)

            maxScaleStep = maxOf(maxScaleStep, kotlin.math.abs(controller.sphereScale - prevScale))
            maxPulseStep = maxOf(maxPulseStep, kotlin.math.abs(controller.ringPulseFactor - prevPulse))
            maxHaloStep = maxOf(maxHaloStep, kotlin.math.abs(controller.haloPulseFactor - prevHaloPulse))

            assertTrue("Sphere scale should stay poised without harsh bounce", controller.sphereScale in 0.98f..1.02f)
            assertTrue("Halo pulse should stay within smooth bounds", controller.haloPulseFactor in 0.78f..1.35f)

            prevScale = controller.sphereScale
            prevPulse = controller.ringPulseFactor
            prevHaloPulse = controller.haloPulseFactor
        }

        assertTrue("Per-frame sphere scale delta should be tiny ($maxScaleStep)", maxScaleStep < 0.0025f)
        assertTrue("Per-frame ring pulse delta should be smooth ($maxPulseStep)", maxPulseStep < 0.025f)
        assertTrue("Halo pulse should be even more damped than ring pulse ($maxHaloStep <= $maxPulseStep)", maxHaloStep <= maxPulseStep)
    }

    @Test
    fun `minimalist analytical glsl shaders are present and exclude heavy raymarch or bloom passes`() {
        val assetRoot = listOf(
            File("src/main/assets/shaders"),
            File("app/src/main/assets/shaders")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("Unable to locate shaders directory from ${File(".").absolutePath}")

        val expectedFiles = listOf(
            "fullscreen_quad.vert",
            "black_hole_scene.frag",
            "particles.vert",
            "particles.frag",
            "blit.frag"
        )
        for (name in expectedFiles) {
            val file = File(assetRoot, name)
            assertTrue("Missing shader $name", file.exists())
            val src = file.readText()
            assertTrue("Missing #version 300 es in $name", src.contains("#version 300 es"))
            assertTrue("Missing void main() in $name", src.contains("void main()"))
        }

        // Removed heavy multi-pass bloom/blur/composite shaders must not exist
        assertFalse(File(assetRoot, "bloom_extract.frag").exists())
        assertFalse(File(assetRoot, "blur.frag").exists())
        assertFalse(File(assetRoot, "composite.frag").exists())

        val sceneFrag = File(assetRoot, "black_hole_scene.frag").readText()
        assertTrue("Scene shader should use analytical plane intersection", sceneFrag.contains("evalAnalyticalDisk"))
        assertTrue("Scene shader should modulate pulsation via uRingPulse", sceneFrag.contains("uniform float uRingPulse"))
        assertTrue("Scene shader should modulate wave/disk via uExtractionSpeed", sceneFrag.contains("uniform float uExtractionSpeed"))
        assertFalse("Scene shader must not contain noise texture lookups", sceneFrag.contains("uNoiseTex"))
        assertFalse("Scene shader must not contain ray-march step loops", sceneFrag.contains("uRaySteps"))

        val blitFrag = File(assetRoot, "blit.frag").readText()
        assertTrue("Blit shader should use mediump precision", blitFrag.contains("precision mediump float"))
        assertTrue("Blit shader should sample uSceneTexture", blitFrag.contains("uSceneTexture"))

        val particlesVert = File(assetRoot, "particles.vert").readText()
        assertTrue(particlesVert.contains("uniform float uSpawnClock"))
        assertTrue(particlesVert.contains("uniform float uActiveRankLimit"))
    }

    @Test
    fun `four quality modes and three tiers scale cleanly without ULTRA`() {
        assertEquals(
            listOf(
                AnimationQualityMode.AUTO,
                AnimationQualityMode.LITE,
                AnimationQualityMode.BALANCED,
                AnimationQualityMode.HIGH
            ),
            AnimationQualityMode.entries
        )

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
    fun `adaptive performance scales resolution gradually before tier drop and respects hysteresis`() {
        // Inside 5s downgrade cooldown -> stays HIGH @ 1.0f
        val held = AdaptivePerformanceManager.evaluateAutoAdaptation(
            currentTier = AnimationQualityTier.HIGH,
            currentRenderScale = 1.0f,
            droppedRatio = 0.30f,
            avgGpuMs = 15.8f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 40f,
            isConstrained = false,
            nowMs = 3_000L,
            lastChangeMs = 0L,
            smoothStreakStartMs = 0L
        )
        assertEquals(AnimationQualityTier.HIGH, held.nextTier)
        assertEquals(1.0f, held.nextRenderScale, 0.001f)

        // Past 5s downgrade cooldown at 1.0f -> smoothly scales renderScale down to 0.78f first
        val scaledDown = AdaptivePerformanceManager.evaluateAutoAdaptation(
            currentTier = AnimationQualityTier.HIGH,
            currentRenderScale = 1.0f,
            droppedRatio = 0.25f,
            avgGpuMs = 15.6f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 45f,
            isConstrained = false,
            nowMs = 6_000L,
            lastChangeMs = 0L,
            smoothStreakStartMs = 0L
        )
        assertEquals(AnimationQualityTier.HIGH, scaledDown.nextTier)
        assertEquals(0.78f, scaledDown.nextRenderScale, 0.001f)

        // Still struggling at 0.78f after another 5s -> steps down HIGH -> BALANCED
        val downgradedTier = AdaptivePerformanceManager.evaluateAutoAdaptation(
            currentTier = AnimationQualityTier.HIGH,
            currentRenderScale = 0.78f,
            droppedRatio = 0.25f,
            avgGpuMs = 15.6f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 45f,
            isConstrained = false,
            nowMs = 12_000L,
            lastChangeMs = 6_000L,
            smoothStreakStartMs = 6_000L
        )
        assertEquals(AnimationQualityTier.BALANCED, downgradedTier.nextTier)

        // Thermal/power constraint holds BALANCED even when smooth
        val constrained = AdaptivePerformanceManager.evaluateAutoAdaptation(
            currentTier = AnimationQualityTier.BALANCED,
            currentRenderScale = 1.0f,
            droppedRatio = 0.0f,
            avgGpuMs = 5.5f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 18f,
            isConstrained = true,
            nowMs = 30_000L,
            lastChangeMs = 12_000L,
            smoothStreakStartMs = 12_000L
        )
        assertEquals(AnimationQualityTier.BALANCED, constrained.nextTier)

        // Smooth >= 12s & unconstrained -> upgrades BALANCED -> HIGH
        val upgraded = AdaptivePerformanceManager.evaluateAutoAdaptation(
            currentTier = AnimationQualityTier.BALANCED,
            currentRenderScale = 1.0f,
            droppedRatio = 0.01f,
            avgGpuMs = 7.2f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 24f,
            isConstrained = false,
            nowMs = 26_000L,
            lastChangeMs = 12_000L,
            smoothStreakStartMs = 12_000L
        )
        assertEquals(AnimationQualityTier.HIGH, upgraded.nextTier)
    }

    @Test
    fun `local-first routes, screens, and manifest comply with privacy and Play policies`() {
        val javaRoot = listOf(
            File("src/main/java/com/example"),
            File("app/src/main/java/com/example"),
            File("../app/src/main/java/com/example")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("Unable to locate source directory from ${File(".").absolutePath}")

        val srcRoot = listOf(
            File("src"),
            File("app/src"),
            File("../app/src")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("Unable to locate app src directory")

        val supportSrc = File(javaRoot, "ui/screens/SupportScreen.kt").readText()
        assertFalse("Info section must not render Project Links", supportSrc.contains("Project Links"))
        assertFalse("Info section must not link to GitHub", supportSrc.contains("GitHub Repository"))

        val routesSrc = File(javaRoot, "ui/navigation/AppRoutes.kt").readText()
        listOf(
            "HOME", "DOWNLOADS", "LIBRARY", "SETTINGS", "TOOLS",
            "TOOL_CONVERTER", "TOOL_COMPRESSOR", "TOOL_METADATA", "TOOL_PLAYER",
            "TOOL_BROWSER", "TOOL_THUMBNAILS", "TOOL_SUBTITLES", "TOOL_EDITOR",
            "VAULT", "DIAGNOSTICS", "ADAPTER_STATUS", "ONBOARDING"
        ).forEach { route ->
            assertTrue("Missing route $route", routesSrc.contains(route))
        }

        val manifest = File(srcRoot, "main/AndroidManifest.xml").readText()
        assertTrue("Backup must be disabled for vault privacy", manifest.contains("android:allowBackup=\"false\""))
        assertFalse("Broad READ_MEDIA_IMAGES must not be declared", manifest.contains("READ_MEDIA_IMAGES"))
        assertFalse("Broad READ_MEDIA_VIDEO must not be declared", manifest.contains("READ_MEDIA_VIDEO"))
        assertFalse("Broad READ_EXTERNAL_STORAGE must not be declared", manifest.contains("READ_EXTERNAL_STORAGE"))

        assertFalse("RemoteExtractionService.kt must be deleted", File(javaRoot, "data/extraction/RemoteExtractionService.kt").exists())
        assertFalse("Legacy ExtractionService.kt must be deleted", File(javaRoot, "data/extraction/ExtractionService.kt").exists())
        assertFalse("Legacy DownloadService.kt must be deleted", File(javaRoot, "data/download/DownloadService.kt").exists())
        assertFalse("MockExtractionService.kt must not exist", File(javaRoot, "data/extraction/MockExtractionService.kt").exists())

        val vmSrc = File(javaRoot, "ui/viewmodel/MainViewModel.kt").readText()
        assertFalse("MainViewModel must not reference RemoteExtractionService", vmSrc.contains("RemoteExtractionService"))
        assertFalse("MainViewModel must not reference MockExtractionService", vmSrc.contains("MockExtractionService"))
        assertTrue("MainViewModel must use extractionEngine", vmSrc.contains("extractionEngine"))
    }

    @Test
    fun `knowledge center hub and visual tutorial screens are fully wired and structured`() {
        val javaRoot = listOf(
            File("src/main/java/com/example"),
            File("app/src/main/java/com/example"),
            File("../app/src/main/java/com/example")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("Unable to locate source directory")

        val routesSrc = File(javaRoot, "ui/navigation/AppRoutes.kt").readText()
        assertTrue(routesSrc.contains("HOW_TO_USE"))
        assertTrue(routesSrc.contains("INFO_AUTO_DETECT"))
        assertTrue(routesSrc.contains("INFO_EXTRACTION"))
        assertTrue(routesSrc.contains("INFO_GRAPHICS"))
        assertTrue(routesSrc.contains("INFO_STORAGE"))

        val howToUseSrc = File(javaRoot, "ui/screens/HowToUseScreen.kt").readText()
        assertTrue(howToUseSrc.contains("How to Use"))
        assertTrue(howToUseSrc.contains("01"))
        assertTrue(howToUseSrc.contains("05"))

        val detailsSrc = File(javaRoot, "ui/screens/InfoDetailScreens.kt").readText()
        assertTrue(detailsSrc.contains("AutoDetectDetailScreen"))
        assertTrue(detailsSrc.contains("ExtractionDetailScreen"))
        assertTrue(detailsSrc.contains("GraphicsDetailScreen"))
        assertTrue(detailsSrc.contains("StorageDetailScreen"))
    }

    @Test
    fun `video quality options and theme accents are fully supported`() {
        val qualities = com.example.data.preferences.VideoQualityOption.entries
        assertTrue(qualities.contains(com.example.data.preferences.VideoQualityOption.P360))
        assertTrue(qualities.contains(com.example.data.preferences.VideoQualityOption.P480))
        assertTrue(qualities.contains(com.example.data.preferences.VideoQualityOption.P720))
        assertTrue(qualities.contains(com.example.data.preferences.VideoQualityOption.P1080))
        assertTrue(qualities.contains(com.example.data.preferences.VideoQualityOption.P1440))
        assertTrue(qualities.contains(com.example.data.preferences.VideoQualityOption.P2160))

        val accents = com.example.data.preferences.AppThemeAccent.entries
        assertTrue(accents.contains(com.example.data.preferences.AppThemeAccent.ORANGE))
        assertTrue(accents.contains(com.example.data.preferences.AppThemeAccent.BLUE))
        assertTrue(accents.contains(com.example.data.preferences.AppThemeAccent.PURPLE))
        assertTrue(accents.contains(com.example.data.preferences.AppThemeAccent.RED))
    }

    @Test
    fun `url security validator blocks ssrf, private ips, bad schemes, and embedded credentials`() {
        val validator = com.example.core.security.UrlSecurityValidator
        assertTrue(validator.validateSyntaxAndHost("https://example.com/video.mp4") is com.example.core.security.UrlSafetyResult.Safe)
        assertTrue(validator.validateSyntaxAndHost("http://cdn.example.org/clip.webm") is com.example.core.security.UrlSafetyResult.Safe)
        assertTrue(validator.validateSyntaxAndHost("http://cdn.example.org/clip.webm", allowHttp = false) is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("file:///etc/passwd") is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("javascript:alert(1)") is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("http://127.0.0.1/secret") is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("http://localhost:8080/api") is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("http://169.254.169.254/latest/meta-data/") is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("http://192.168.1.1/admin") is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("https://user:pass@example.com/video.mp4") is com.example.core.security.UrlSafetyResult.Unsafe)
        assertTrue(validator.validateSyntaxAndHost("   ") is com.example.core.security.UrlSafetyResult.Unsafe)
    }

    @Test
    fun `path security util sanitizes names and blocks traversal`() {
        val util = com.example.core.security.PathSecurityUtil
        assertEquals("safe_name.mp4", util.sanitizeFileName("../safe/name", "mp4"))
        assertEquals("fallback.mp4", util.sanitizeFileName("   ", "exe", fallback = "fallback"))
        assertEquals("m4a", util.sanitizeExtension(".M4A"))
        assertEquals("mp4", util.sanitizeExtension("sh"))

        val tempDir = File(System.getProperty("java.io.tmpdir"), "pyra_test_base").apply { mkdirs() }
        val inside = util.resolveInsideDirectory(tempDir, "video.mp4")
        assertTrue(inside.canonicalPath.startsWith(tempDir.canonicalPath))

        var blocked = false
        try {
            util.resolveInsideDirectory(tempDir, "../../outside.mp4")
        } catch (_: SecurityException) {
            blocked = true
        }
        assertTrue("Path traversal must throw SecurityException", blocked)
        tempDir.deleteRecursively()
    }

    @Test
    fun `pin security helper hashes with salt and verifies in constant time`() {
        val helper = com.example.core.security.PinSecurityHelper
        assertFalse(helper.isValidPinFormat("123"))
        assertFalse(helper.isValidPinFormat("12ab"))
        assertTrue(helper.isValidPinFormat("2580"))
        assertTrue(helper.isValidPinFormat("12345678"))

        val hash1 = helper.hashPin("4829")
        val hash2 = helper.hashPin("4829")
        assertTrue("Salted hashes should differ", hash1.hashBase64 != hash2.hashBase64)
        assertTrue(helper.verifyPin("4829", hash1.hashBase64, hash1.saltBase64))
        assertFalse(helper.verifyPin("4820", hash1.hashBase64, hash1.saltBase64))
        assertFalse(helper.verifyPin("4829", "", hash1.saltBase64))
    }

    @Test
    fun `subtitle manager parses and converts srt vtt and ass formats`() {
        val mgr = com.example.data.media.SubtitleManager
        val sampleSrt = """
            1
            00:00:01,000 --> 00:00:03,500
            Hello <i>world</i>

            2
            00:00:04,000 --> 00:00:06,250
            Second line
        """.trimIndent()

        val cues = mgr.parse(sampleSrt, com.example.data.media.SubtitleFormat.SRT)
        assertEquals(2, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals("Hello world", cues[0].text)

        val vtt = mgr.exportToVtt(cues)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.000 --> 00:00:03.500"))
        val reparsed = mgr.parse(vtt, com.example.data.media.SubtitleFormat.VTT)
        assertEquals(2, reparsed.size)

        val sampleAss = """
            [Script Info]
            Title: Test
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:02.10,0:00:05.20,Default,,0,0,0,,{\an8}Line one\NLine two
        """.trimIndent()
        val assCues = mgr.parse(sampleAss, com.example.data.media.SubtitleFormat.ASS)
        assertEquals(1, assCues.size)
        assertEquals(2100L, assCues[0].startMs)
        assertEquals("Line one\nLine two", assCues[0].text)
    }

    @Test
    fun `on-device extraction engine registers all 12 adapters and selects genuine streams`() {
        val engine = com.example.data.extraction.OnDeviceExtractionEngine()
        val statuses = engine.getAllAdapterStatuses()
        assertEquals("All 12 extraction adapters must be registered", 12, statuses.size)

        assertEquals("direct_media", engine.selectAdapter("https://example.com/sample.mp4")?.platformId)
        assertEquals("youtube", engine.selectAdapter("https://www.youtube.com/watch?v=dQw4w9WgXcQ")?.platformId)
        assertEquals("reddit", engine.selectAdapter("https://www.reddit.com/r/videos/comments/abc/test")?.platformId)
        assertEquals("vimeo", engine.selectAdapter("https://vimeo.com/123456")?.platformId)
        assertEquals("tiktok", engine.selectAdapter("https://www.tiktok.com/@user/video/123")?.platformId)
        assertEquals("instagram", engine.selectAdapter("https://www.instagram.com/reel/abc/")?.platformId)
        assertEquals("facebook", engine.selectAdapter("https://www.facebook.com/watch/?v=123")?.platformId)
        assertEquals("x", engine.selectAdapter("https://x.com/user/status/123")?.platformId)
        assertEquals("pinterest", engine.selectAdapter("https://www.pinterest.com/pin/123/")?.platformId)
        assertEquals("dailymotion", engine.selectAdapter("https://www.dailymotion.com/video/x123")?.platformId)
        assertEquals("twitch", engine.selectAdapter("https://www.twitch.tv/videos/123")?.platformId)
        assertEquals("soundcloud", engine.selectAdapter("https://soundcloud.com/artist/track")?.platformId)

        val streams = listOf(
            com.example.domain.model.MediaStreamOption(
                id = "s480", label = "480p", qualityTag = "480p", resolutionHeight = 480,
                containerFormat = "mp4", mimeType = "video/mp4", url = "https://example.com/480.mp4"
            ),
            com.example.domain.model.MediaStreamOption(
                id = "s720", label = "720p", qualityTag = "720p", resolutionHeight = 720,
                containerFormat = "mp4", mimeType = "video/mp4", url = "https://example.com/720.mp4"
            )
        )
        assertEquals("s720", engine.selectAutoStream(streams, 1080)?.id)
        assertEquals("s480", engine.selectAutoStream(streams, 480)?.id)
    }

    @Test
    fun `html metadata parser extracts opengraph tags and decodes entities`() {
        val html = """
            <html><head>
              <meta property="og:title" content="Rocket &amp; Stars &quot;4K&quot;" />
              <meta property="og:description" content="Sample clip&#39;s summary" />
              <meta property="og:image" content="https://cdn.example.com/thumb.jpg" />
            </head></html>
        """.trimIndent()
        val parsed = com.example.data.extraction.HtmlMetadataParser.parseOpenGraph(html, "https://example.com/")
        assertEquals("Rocket & Stars \"4K\"", parsed.title)
        assertEquals("Sample clip's summary", parsed.description)
        assertEquals("https://cdn.example.com/thumb.jpg", parsed.imageUrl)
    }
}

