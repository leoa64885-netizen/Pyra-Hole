package com.example.graphics

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.view.Choreographer
import android.view.Surface
import com.example.performance.AdaptiveGraphicsManager
import com.example.performance.GraphicsQualityProfile
import com.example.ui.animation.BlackHoleAnimationController

/**
 * Custom OpenGL ES 3.0 GLSurfaceView hosting [BlackHoleRenderer] with Choreographer-driven
 * frame pacing (`RENDERMODE_WHEN_DIRTY`), API 30+ `Surface.setFrameRate` integration,
 * zero GL-thread blocking, and clean GPU resource release.
 */
class BlackHoleGLSurfaceView(
    context: Context,
    controller: BlackHoleAnimationController,
    private val adaptiveGraphicsManager: AdaptiveGraphicsManager,
    onFallbackRequired: (String) -> Unit
) : GLSurfaceView(context) {

    private val renderer: BlackHoleRenderer

    private var isRenderingActive: Boolean = true
    private var isResumed: Boolean = true
    private var isAttached: Boolean = false
    private var targetFps: Int = adaptiveGraphicsManager.profile.value.targetFps
    private var lastAppliedSurfaceFps: Int = -1
    private var lastRequestedFrameNanos: Long = 0L

    private val choreographer: Choreographer = Choreographer.getInstance()

    private val framePacingCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!shouldScheduleFrames()) return

            val refreshHz = adaptiveGraphicsManager.performanceSnapshot.value.displayRefreshHz
                .coerceAtLeast(30f)
            val effectiveTargetFps = targetFps.coerceAtMost(refreshHz.toInt().coerceAtLeast(30))

            // If target matches display refresh (e.g. 60fps on 60Hz or 120fps on 120Hz), render every vsync
            val renderEveryVsync = effectiveTargetFps >= (refreshHz - 2f)
            val minIntervalNs = if (renderEveryVsync) {
                0L
            } else {
                // 2ms tolerance prevents tiny vsync jitter from skipping down to half rate
                (1_000_000_000L / effectiveTargetFps.coerceAtLeast(24)) - 2_000_000L
            }

            if (lastRequestedFrameNanos == 0L ||
                minIntervalNs <= 0L ||
                (frameTimeNanos - lastRequestedFrameNanos) >= minIntervalNs
            ) {
                lastRequestedFrameNanos = frameTimeNanos
                requestRender()
            }

            choreographer.postFrameCallback(this)
        }
    }

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true

        renderer = BlackHoleRenderer(
            context = context.applicationContext,
            controller = controller,
            adaptiveGraphicsManager = adaptiveGraphicsManager,
            onFallbackRequired = { reason ->
                post { onFallbackRequired(reason) }
            }
        )
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    private fun shouldScheduleFrames(): Boolean = isRenderingActive && isResumed && isAttached

    private fun syncChoreographerState() {
        choreographer.removeFrameCallback(framePacingCallback)
        if (shouldScheduleFrames()) {
            lastRequestedFrameNanos = 0L
            choreographer.postFrameCallback(framePacingCallback)
        }
    }

    private fun applySurfaceFrameRateHint(desiredFps: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (lastAppliedSurfaceFps == desiredFps) return
        val surface = holder?.surface ?: return
        if (!surface.isValid) return
        lastAppliedSurfaceFps = desiredFps
        runCatching {
            surface.setFrameRate(
                desiredFps.toFloat(),
                Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
            )
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isAttached = true
        applySurfaceFrameRateHint(targetFps)
        syncChoreographerState()
    }

    override fun onDetachedFromWindow() {
        isAttached = false
        choreographer.removeFrameCallback(framePacingCallback)
        super.onDetachedFromWindow()
    }

    override fun onResume() {
        super.onResume()
        isResumed = true
        queueEvent { renderer.resetFrameClock() }
        syncChoreographerState()
    }

    override fun onPause() {
        isResumed = false
        choreographer.removeFrameCallback(framePacingCallback)
        super.onPause()
    }

    fun updateViewportTarget(
        centerXNorm: Float,
        centerYNorm: Float,
        scale: Float,
        isPressed: Boolean
    ) {
        renderer.targetCenterXNorm = centerXNorm
        renderer.targetCenterYNorm = centerYNorm
        renderer.targetScale = scale
        renderer.isPressed = isPressed
    }

    fun updateGraphicsProfile(profile: GraphicsQualityProfile) {
        targetFps = profile.targetFps
        applySurfaceFrameRateHint(profile.targetFps)
        queueEvent {
            renderer.updateGraphicsProfile(profile)
        }
    }

    fun setRenderingActive(active: Boolean) {
        if (isRenderingActive == active) return
        isRenderingActive = active
        if (active) {
            queueEvent { renderer.resetFrameClock() }
        }
        syncChoreographerState()
    }

    fun releaseResources() {
        isRenderingActive = false
        choreographer.removeFrameCallback(framePacingCallback)
        queueEvent {
            renderer.release()
        }
    }
}
