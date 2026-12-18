package com.example.graphics

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import com.example.performance.AdaptiveGraphicsManager
import com.example.performance.GraphicsQualityProfile
import com.example.ui.animation.BlackHoleAnimationController
import com.example.ui.animation.BlackHoleVisualState
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Ultra-lightweight OpenGL ES 3.0 GLSurfaceView.Renderer:
 * - Single analytical shader pass + minimal orbital particles (0-22)
 * - Direct screen FBO 0 rendering at 100% scale (zero offscreen passes), or single
 *   hardware-bilinear scaled FBO pass when adaptive downscaling is active
 * - Zero per-frame heap allocations or uniform string lookups
 * - Smooth parameter interpolation across adaptive quality changes
 */
class BlackHoleRenderer(
    private val context: Context,
    private val controller: BlackHoleAnimationController,
    private val adaptiveGraphicsManager: AdaptiveGraphicsManager,
    private val onFallbackRequired: (String) -> Unit
) : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "BlackHoleRenderer"
    }

    private var sceneProgram: BlackHoleShaderProgram? = null
    private val eventHorizonRenderer = EventHorizonRenderer()
    private val accretionDiskRenderer = AccretionDiskRenderer()
    private val gravitationalLensingRenderer = GravitationalLensingRenderer()
    private val lightingController = LightingController()
    private val particleSystem = EnergyParticleSystem()
    private val postProcessingController = PostProcessingController()

    private var surfaceWidth: Int = 1
    private var surfaceHeight: Int = 1
    private var lastFrameNs: Long = 0L
    private var isInitialized: Boolean = false

    // Cached scene uniform locations (resolved once on EGL context creation)
    private var uResolutionLoc = -1
    private var uHoleCenterPxLoc = -1
    private var uHoleScaleLoc = -1
    private var uVisualStateLoc = -1
    private var uSplashProgressLoc = -1
    private var uDetailLevelLoc = -1
    private var uHorizonRadiusLoc = -1
    private var uPhotonRingIntensityLoc = -1
    private var uRimLightAngleLoc = -1
    private var uMainDiskPhaseLoc = -1
    private var uSecondaryOrbitPhaseLoc = -1
    private var uTurbulencePhaseLoc = -1
    private var uDiskTiltRadLoc = -1
    private var uDiskRollRadLoc = -1
    private var uDopplerStrengthLoc = -1
    private var uDiskIntensityLoc = -1
    private var uLensingStrengthLoc = -1
    private var uHaloIntensityLoc = -1
    private var uWavePhaseLoc = -1
    private var uWaveStrengthLoc = -1
    private var uEnergyIntensityLoc = -1
    private var uRingPulseLoc = -1
    private var uExtractionSpeedLoc = -1

    @Volatile
    private var targetProfile: GraphicsQualityProfile = adaptiveGraphicsManager.profile.value

    // Smoothly interpolated quality state so auto scaling never pops visually
    private var smoothedDetailLevel: Float = targetProfile.detailLevel
    private var smoothedParticleFraction: Float = targetProfile.particleCount.toFloat()

    // Target normalized screen slot where the black hole sits smoothly
    @Volatile
    var targetCenterXNorm: Float = 0.5f
    @Volatile
    var targetCenterYNorm: Float = 0.44f
    @Volatile
    var targetScale: Float = 0.90f
    @Volatile
    var isPressed: Boolean = false

    // Smoothly interpolated viewport coordinates inside GL thread
    private var currentCenterXNorm: Float = 0.5f
    private var currentCenterYNorm: Float = 0.44f
    private var currentScale: Float = 0.90f
    private var pressScale: Float = 1f

    fun updateGraphicsProfile(profile: GraphicsQualityProfile) {
        targetProfile = profile
    }

    fun resetFrameClock() {
        lastFrameNs = 0L
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        isInitialized = false
        lastFrameNs = 0L

        runCatching {
            val version = GLES30.glGetString(GLES30.GL_VERSION).orEmpty()
            val renderer = GLES30.glGetString(GLES30.GL_RENDERER).orEmpty()
            adaptiveGraphicsManager.onGlContextInitialized(renderer, version)

            releaseGpuObjectsOnly()

            val prog = BlackHoleShaderProgram.fromAssets(
                context = context,
                vertexAssetPath = "shaders/fullscreen_quad.vert",
                fragmentAssetPath = "shaders/black_hole_scene.frag",
                debugName = "BlackHoleScene"
            )
            sceneProgram = prog

            // Resolve all uniform locations once
            uResolutionLoc = prog.resolveUniform("uResolution")
            uHoleCenterPxLoc = prog.resolveUniform("uHoleCenterPx")
            uHoleScaleLoc = prog.resolveUniform("uHoleScale")
            uVisualStateLoc = prog.resolveUniform("uVisualState")
            uSplashProgressLoc = prog.resolveUniform("uSplashProgress")
            uDetailLevelLoc = prog.resolveUniform("uDetailLevel")
            uHorizonRadiusLoc = prog.resolveUniform("uHorizonRadius")
            uPhotonRingIntensityLoc = prog.resolveUniform("uPhotonRingIntensity")
            uRimLightAngleLoc = prog.resolveUniform("uRimLightAngle")
            uMainDiskPhaseLoc = prog.resolveUniform("uMainDiskPhase")
            uSecondaryOrbitPhaseLoc = prog.resolveUniform("uSecondaryOrbitPhase")
            uTurbulencePhaseLoc = prog.resolveUniform("uTurbulencePhase")
            uDiskTiltRadLoc = prog.resolveUniform("uDiskTiltRad")
            uDiskRollRadLoc = prog.resolveUniform("uDiskRollRad")
            uDopplerStrengthLoc = prog.resolveUniform("uDopplerStrength")
            uDiskIntensityLoc = prog.resolveUniform("uDiskIntensity")
            uLensingStrengthLoc = prog.resolveUniform("uLensingStrength")
            uHaloIntensityLoc = prog.resolveUniform("uHaloIntensity")
            uWavePhaseLoc = prog.resolveUniform("uWavePhase")
            uWaveStrengthLoc = prog.resolveUniform("uWaveStrength")
            uEnergyIntensityLoc = prog.resolveUniform("uEnergyIntensity")
            uRingPulseLoc = prog.resolveUniform("uRingPulse")
            uExtractionSpeedLoc = prog.resolveUniform("uExtractionSpeed")

            // Bind static uniforms once per program compile
            prog.use()
            prog.setFloat("uEdgeFeather", 0.08f)
            lightingController.bindStaticScenePalette(prog)

            particleSystem.initialize(context, lightingController)
            postProcessingController.initialize(context, lightingController)

            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            isInitialized = true
        }.onFailure { err ->
            Log.e(TAG, "GLES 3.0 shader initialization failed, activating fallback", err)
            release()
            onFallbackRequired(err.message ?: "GLES shader init error")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        if (!isInitialized) return

        postProcessingController.ensureRenderTarget(
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight,
            renderScale = targetProfile.renderScale
        )
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!isInitialized) return
        val sceneProg = sceneProgram ?: return

        val frameStartNs = System.nanoTime()
        val dtSec = if (lastFrameNs == 0L) {
            0.016f
        } else {
            ((frameStartNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        }
        lastFrameNs = frameStartNs

        // Step time-based animation smoothly on the GL render thread
        controller.stepFrame(dtSec)

        // Smooth viewport center & scale interpolation between screens (frame-rate independent)
        val lerpAlpha = (1f - kotlin.math.exp(-11f * dtSec)).coerceIn(0f, 1f)
        currentCenterXNorm += (targetCenterXNorm - currentCenterXNorm) * lerpAlpha
        currentCenterYNorm += (targetCenterYNorm - currentCenterYNorm) * lerpAlpha
        currentScale += (targetScale - currentScale) * lerpAlpha
        val targetPress = if (isPressed) 0.94f else 1f
        pressScale += (targetPress - pressScale) * (1f - kotlin.math.exp(-16f * dtSec)).coerceIn(0f, 1f)

        // Smooth adaptive quality transitions (~0.35s)
        val profile = targetProfile
        val qualLerp = (1f - kotlin.math.exp(-3.5f * dtSec)).coerceIn(0f, 1f)
        smoothedDetailLevel += (profile.detailLevel - smoothedDetailLevel) * qualLerp
        smoothedParticleFraction += (profile.particleCount.toFloat() - smoothedParticleFraction) * qualLerp

        postProcessingController.ensureRenderTarget(
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight,
            renderScale = profile.renderScale
        )

        val sceneW = postProcessingController.sceneWidth.toFloat()
        val sceneH = postProcessingController.sceneHeight.toFloat()

        // OpenGL screen coordinates have Y=0 at bottom, Compose window coords have Y=0 at top
        val holeCenterX = currentCenterXNorm * sceneW
        val holeCenterY = (1f - currentCenterYNorm) * sceneH
        val effectiveScale = (currentScale * pressScale).coerceIn(0.45f, 1.35f)

        eventHorizonRenderer.updateFromController(controller)
        accretionDiskRenderer.updateFromController(controller)
        gravitationalLensingRenderer.updateFromController(
            controller = controller,
            enableGravitationalLens = profile.tier.enableGravitationalLens
        )
        lightingController.updateFromController(controller, 0f)

        // Single analytical black hole scene pass (direct to FBO 0 when renderScale == 1.0f)
        postProcessingController.beginScenePass()

        sceneProg.use()
        sceneProg.setVec2Loc(uResolutionLoc, sceneW, sceneH)
        sceneProg.setVec2Loc(uHoleCenterPxLoc, holeCenterX, holeCenterY)
        sceneProg.setFloatLoc(uHoleScaleLoc, effectiveScale)
        sceneProg.setIntLoc(uVisualStateLoc, controller.visualState.ordinal)
        sceneProg.setFloatLoc(uSplashProgressLoc, controller.splashProgress)
        sceneProg.setFloatLoc(uDetailLevelLoc, smoothedDetailLevel)

        sceneProg.setFloatLoc(uHorizonRadiusLoc, eventHorizonRenderer.horizonRadiusScale)
        sceneProg.setFloatLoc(uPhotonRingIntensityLoc, eventHorizonRenderer.photonRingIntensity)
        sceneProg.setFloatLoc(uRimLightAngleLoc, eventHorizonRenderer.rimLightAngleRad)

        sceneProg.setFloatLoc(uMainDiskPhaseLoc, accretionDiskRenderer.mainDiskPhaseRad)
        sceneProg.setFloatLoc(uSecondaryOrbitPhaseLoc, accretionDiskRenderer.secondaryOrbitPhaseRad)
        sceneProg.setFloatLoc(uTurbulencePhaseLoc, accretionDiskRenderer.turbulencePhase)
        sceneProg.setFloatLoc(uDiskTiltRadLoc, accretionDiskRenderer.diskTiltRad)
        sceneProg.setFloatLoc(uDiskRollRadLoc, accretionDiskRenderer.diskRollRad)
        sceneProg.setFloatLoc(uDopplerStrengthLoc, accretionDiskRenderer.dopplerStrength)
        sceneProg.setFloatLoc(uDiskIntensityLoc, accretionDiskRenderer.diskIntensity)

        sceneProg.setFloatLoc(uLensingStrengthLoc, gravitationalLensingRenderer.lensingStrength)
        sceneProg.setFloatLoc(uHaloIntensityLoc, gravitationalLensingRenderer.haloIntensity)
        sceneProg.setFloatLoc(uWavePhaseLoc, gravitationalLensingRenderer.wavePhase)
        sceneProg.setFloatLoc(uWaveStrengthLoc, gravitationalLensingRenderer.waveStrength)
        sceneProg.setFloatLoc(uEnergyIntensityLoc, lightingController.energyIntensity)
        sceneProg.setFloatLoc(uRingPulseLoc, controller.haloPulseFactor)
        sceneProg.setFloatLoc(uExtractionSpeedLoc, controller.smoothedExtractionSpeed)

        postProcessingController.drawFullscreenQuadFast()

        // Minimal orbital particle specks (0 in LITE, dynamic spawn rate/density scaled by active extraction speed)
        val particleReveal = computeParticleReveal(controller)
        particleSystem.draw(
            maxTierCount = smoothedParticleFraction.toInt().coerceIn(0, EnergyParticleSystem.MAX_PARTICLES),
            spawnDensity = controller.particleSpawnDensity,
            viewportWidth = sceneW,
            viewportHeight = sceneH,
            holeCenterX = holeCenterX,
            holeCenterY = holeCenterY,
            holeScale = effectiveScale,
            particleTime = controller.particleTimeRad,
            spawnClock = controller.particleSpawnClock,
            diskTiltRad = accretionDiskRenderer.diskTiltRad,
            diskRollRad = accretionDiskRenderer.diskRollRad,
            horizonRadiusScale = eventHorizonRenderer.horizonRadiusScale,
            particleReveal = particleReveal,
            energyIntensity = lightingController.energyIntensity,
            densityPixelScale = profile.particleSizeScale * profile.renderScale,
            detailLevel = smoothedDetailLevel
        )

        // Blits scaled FBO to screen only if renderScale < 0.99f (zero-op when native 1.0x)
        postProcessingController.presentToScreen(
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight
        )

        val renderDurationNs = System.nanoTime() - frameStartNs
        adaptiveGraphicsManager.onGlFrameTimingSample(renderDurationNs, dtSec)
    }

    private fun computeParticleReveal(controller: BlackHoleAnimationController): Float {
        return when (controller.visualState) {
            BlackHoleVisualState.SPLASH -> ((controller.splashProgress - 0.62f) / 0.24f).coerceIn(0f, 1f)
            BlackHoleVisualState.ERROR -> 0.35f
            else -> 1f
        }
    }

    private fun releaseGpuObjectsOnly() {
        sceneProgram?.release()
        sceneProgram = null
        particleSystem.release()
        postProcessingController.release()
    }

    fun release() {
        isInitialized = false
        releaseGpuObjectsOnly()
    }
}
