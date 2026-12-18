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
    fun `home, info, and processing screens follow minimalist link-free and progress-bar-only contracts`() {
        val javaRoot = listOf(
            File("src/main/java/com/example"),
            File("app/src/main/java/com/example"),
            File("../app/src/main/java/com/example")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("Unable to locate source directory from ${File(".").absolutePath}")

        val supportSrc = File(javaRoot, "ui/screens/SupportScreen.kt").readText()
        assertFalse("Info section must not render Project Links", supportSrc.contains("Project Links"))
        assertFalse("Info section must not link to GitHub", supportSrc.contains("GitHub Repository"))

        val homeSrc = File(javaRoot, "ui/screens/HomeScreen.kt").readText()
        assertFalse("Home screen must not contain manual URL extract button", homeSrc.contains("manual_url_button"))
        assertFalse("Home screen must not contain Extract Media button", homeSrc.contains("confirm_extract_button"))
        assertFalse("Home screen must not contain TextField URL bar", homeSrc.contains("OutlinedTextField"))
        assertTrue("Home screen still exposes central sphere button", homeSrc.contains("black_hole_button"))
        assertTrue("Home screen anchors sphere independently with fixed BiasAlignment", homeSrc.contains("BiasAlignment"))
        assertTrue("Home screen renders compact Downloaded bottom navigation tab", homeSrc.contains("Downloaded") && homeSrc.contains("library_button"))
        assertFalse("Home screen must not render intermediate detected link preview card", homeSrc.contains("detected_link_card"))

        val processingSrc = File(javaRoot, "ui/screens/ProcessingScreen.kt").readText()
        assertTrue("Processing screen places bar and percent in a single row", processingSrc.contains("processing_progress_row"))
        assertTrue("Processing screen renders progress bar", processingSrc.contains("processing_progress_bar"))
        assertTrue("Processing screen renders right-side percent", processingSrc.contains("processing_progress_percent"))
        assertFalse("Processing screen must not show stage label text", processingSrc.contains("progress.stage.label"))
        assertFalse("Processing screen must not show verbose status text", processingSrc.contains("progress.statusText"))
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
    fun `backend config normalizes local ips and remote extraction respects genuine qualities without mock mode`() {
        assertEquals("http://192.168.1.42:8765", com.example.data.extraction.BackendConfig.normalizeBackendUrl("192.168.1.42"))
        assertEquals("http://192.168.1.42:8765", com.example.data.extraction.BackendConfig.normalizeBackendUrl("http://192.168.1.42/"))
        assertEquals("http://192.168.1.42:9000", com.example.data.extraction.BackendConfig.normalizeBackendUrl("192.168.1.42:9000"))
        assertEquals("https://api.pyrahole.example", com.example.data.extraction.BackendConfig.normalizeBackendUrl("https://api.pyrahole.example/"))
        assertEquals(null, com.example.data.extraction.BackendConfig.normalizeBackendUrl("0.0.0.0:8765"))
        assertEquals(null, com.example.data.extraction.BackendConfig.normalizeBackendUrl("   "))

        val service = com.example.data.extraction.RemoteExtractionService(backendUrlProvider = { "http://192.168.1.42:8765" })
        val formatsOnly720 = listOf(
            com.example.domain.model.BackendFormatOption(
                quality = "720p",
                label = "720p HD",
                resolutionNum = 720,
                mimeType = "video/mp4",
                fileExtension = "mp4",
                fileSizeBytes = 10_000_000L,
                downloadableUrl = "http://192.168.1.42:8765/api/stream?quality=720p"
            )
        )
        // Exact match returns null when 2160p is unavailable (never silently converts requested quality)
        val exact = service.findExactGenuineFormat(formatsOnly720, com.example.data.preferences.VideoQualityOption.P2160)
        assertEquals(null, exact)
        val exact720 = service.findExactGenuineFormat(formatsOnly720, com.example.data.preferences.VideoQualityOption.P720)
        assertEquals("720p", exact720?.quality)

        // Fallback helper picks genuine 720p, never fake 4K
        val chosen = service.selectBestGenuineFormat(formatsOnly720, com.example.data.preferences.VideoQualityOption.P2160)
        assertEquals("720p", chosen?.quality)

        val javaRoot = listOf(
            File("src/main/java/com/example"),
            File("app/src/main/java/com/example"),
            File("../app/src/main/java/com/example")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("Unable to locate source directory")

        val srcRoot = listOf(
            File("src"),
            File("app/src"),
            File("../app/src")
        ).firstOrNull { it.exists() && it.isDirectory }
            ?: throw AssertionError("Unable to locate app src directory")
        val mainNetConfig = File(srcRoot, "main/res/xml/network_security_config.xml").readText()
        val debugNetConfig = File(srcRoot, "debug/res/xml/network_security_config.xml").readText()
        assertTrue("Release network security config must disable global cleartext", mainNetConfig.contains("cleartextTrafficPermitted=\"false\""))
        assertTrue("Debug network security config must allow local LAN cleartext", debugNetConfig.contains("cleartextTrafficPermitted=\"true\""))

        val processingSrc = File(javaRoot, "ui/screens/ProcessingScreen.kt").readText()
        assertTrue("Processing screen should respect isIndeterminate", processingSrc.contains("progress.isIndeterminate"))

        assertFalse("MockExtractionService.kt must be deleted", File(javaRoot, "data/extraction/MockExtractionService.kt").exists())
        val vmSrc = File(javaRoot, "ui/viewmodel/MainViewModel.kt").readText()
        assertFalse("MainViewModel must not reference MockExtractionService", vmSrc.contains("MockExtractionService"))
        assertFalse("MainViewModel must not contain runMockSimulationSteps", vmSrc.contains("runMockSimulationSteps"))
        assertTrue("MainViewModel must use RemoteExtractionService", vmSrc.contains("RemoteExtractionService"))
    }
}
