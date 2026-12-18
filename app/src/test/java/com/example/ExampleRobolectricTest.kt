package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clipboard.ClipboardHelper
import com.example.data.detector.PlatformDetector
import com.example.data.detector.UrlValidationResult
import com.example.data.extraction.OnDeviceExtractionEngine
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
import kotlinx.coroutines.flow.first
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
    fun `on-device extraction engine rejects unsafe urls locally without backend`() = runTest {
        val engine = OnDeviceExtractionEngine()
        assertEquals(12, engine.getAllAdapterStatuses().size)

        val blocked = engine.analyze("http://127.0.0.1:8080/internal.mp4")
        assertTrue(blocked.isFailure)
        val err = engine.mapError(blocked.exceptionOrNull()!!)
        assertEquals(com.example.core.error.ErrorCategory.VALIDATION, err.category)

        val badScheme = engine.analyze("file:///data/data/com.example/secret")
        assertTrue(badScheme.isFailure)
    }

    @Test
    fun `room database persists download records and extraction history locally`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.database.PyraDatabase::class.java
        ).allowMainThreadQueries().build()
        try {
            val id = db.downloadDao().insert(
                com.example.data.database.DownloadRecordEntity(
                    sourceUrl = "https://example.com/sample.mp4",
                    streamUrl = "https://example.com/sample.mp4",
                    platformId = "direct_media",
                    platformName = "Direct Media",
                    title = "Test Clip",
                    qualityLabel = "720p",
                    containerFormat = "mp4",
                    mimeType = "video/mp4",
                    status = "QUEUED"
                )
            )
            val saved = db.downloadDao().getById(id)
            assertEquals("Test Clip", saved?.title)
            assertEquals("QUEUED", saved?.status)

            db.extractionHistoryDao().insert(
                com.example.data.database.ExtractionHistoryEntity(
                    url = "https://example.com/sample.mp4",
                    platformId = "direct_media",
                    platformName = "Direct Media",
                    title = "Test Clip",
                    thumbnailUrl = null,
                    streamCount = 1,
                    compatibility = "Direct Support"
                )
            )
            assertEquals(1, db.extractionHistoryDao().observeRecent().first().size)
        } finally {
            db.close()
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

        val scaleRestored = AdaptivePerformanceManager.evaluateAutoAdaptation(
            currentTier = AnimationQualityTier.BALANCED,
            currentRenderScale = 0.78f,
            droppedRatio = 0.01f,
            avgGpuMs = 7.2f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 24f,
            isConstrained = false,
            nowMs = 20_000L,
            lastChangeMs = 6_000L,
            smoothStreakStartMs = 6_000L
        )
        assertEquals(AnimationQualityTier.BALANCED, scaleRestored.nextTier)
        assertEquals(1.0f, scaleRestored.nextRenderScale, 0.001f)

        val upgraded = AdaptivePerformanceManager.evaluateAutoAdaptation(
            currentTier = AnimationQualityTier.BALANCED,
            currentRenderScale = 1.0f,
            droppedRatio = 0.01f,
            avgGpuMs = 7.2f,
            targetBudgetMs = 16.6f,
            cpuUsagePercent = 24f,
            isConstrained = false,
            nowMs = 34_000L,
            lastChangeMs = 20_000L,
            smoothStreakStartMs = 20_000L
        )
        assertEquals(AnimationQualityTier.HIGH, upgraded.nextTier)
    }
}
