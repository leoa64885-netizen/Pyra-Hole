package com.example.performance

import android.app.ActivityManager
import android.content.Context
import android.view.Window
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.AnimationQualityTier
import com.example.domain.model.PerformanceSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class GraphicsQualityProfile(
    val tier: AnimationQualityTier,
    val renderScale: Float,
    val detailLevel: Float,
    val particleCount: Int,
    val particleSizeScale: Float,
    val targetFps: Int
)

data class GraphicsCapabilities(
    val isGlEs3Supported: Boolean = true,
    val glEsVersionString: String = "3.0",
    val gpuRenderer: String = "Hardware OpenGL ES 3.0",
    val forceFallbackCanvas: Boolean = false
)

/**
 * Coordinates OpenGL ES 3.0 GPU capabilities, minimalist shader detail scaling,
 * adaptive render scale, particle count (0/10/22), and telemetry routing into [AdaptivePerformanceManager].
 */
class AdaptiveGraphicsManager(
    context: Context,
    private val performanceManager: AdaptivePerformanceManager
) {
    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    private val _capabilities = MutableStateFlow(probeDeviceGlCapabilities())
    val capabilities: StateFlow<GraphicsCapabilities> = _capabilities.asStateFlow()

    val performanceSnapshot: StateFlow<PerformanceSnapshot> = performanceManager.snapshot

    private val _profile = MutableStateFlow(
        profileForSnapshot(performanceManager.snapshot.value)
    )
    val profile: StateFlow<GraphicsQualityProfile> = _profile.asStateFlow()

    private fun probeDeviceGlCapabilities(): GraphicsCapabilities {
        val reqVersion = activityManager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0x30000
        val major = (reqVersion shr 16) and 0xFFFF
        val minor = reqVersion and 0xFFFF
        val es3 = reqVersion >= 0x30000
        return GraphicsCapabilities(
            isGlEs3Supported = es3,
            glEsVersionString = "$major.$minor",
            gpuRenderer = if (es3) "OpenGL ES $major.$minor" else "OpenGL ES $major.$minor (Fallback)",
            forceFallbackCanvas = !es3
        )
    }

    fun onGlContextInitialized(rendererName: String, glVersion: String) {
        _capabilities.value = _capabilities.value.copy(
            isGlEs3Supported = true,
            gpuRenderer = rendererName.ifBlank { "OpenGL ES 3.0" },
            glEsVersionString = glVersion.ifBlank { "3.0" },
            forceFallbackCanvas = false
        )
    }

    fun onGlFallbackRequired(reason: String) {
        _capabilities.value = _capabilities.value.copy(
            forceFallbackCanvas = true,
            gpuRenderer = "Canvas Fallback ($reason)"
        )
    }

    fun onGlFrameTimingSample(durationNs: Long, frameDeltaSec: Float = 0.016f) {
        performanceManager.recordGlFrameSample(
            renderDurationNs = durationNs,
            frameDeltaSec = frameDeltaSec,
            targetFps = _profile.value.targetFps
        )
    }

    fun refreshProfileForTier(tier: AnimationQualityTier): GraphicsQualityProfile {
        val snapshot = performanceManager.snapshot.value
        val next = profileForSnapshot(
            snapshot.copy(
                effectiveTier = tier,
                effectiveRenderScale = if (snapshot.configuredMode == AnimationQualityMode.AUTO) {
                    snapshot.effectiveRenderScale
                } else {
                    profileForTier(tier).renderScale
                }
            )
        )
        if (_profile.value != next) {
            _profile.value = next
        }
        return next
    }

    fun startMonitoring(window: Window? = null) {
        performanceManager.startMonitoring(window)
        refreshProfileForTier(performanceManager.snapshot.value.effectiveTier)
    }

    fun stopMonitoring() {
        performanceManager.stopMonitoring()
    }

    fun setConfiguredMode(mode: AnimationQualityMode) {
        performanceManager.setConfiguredMode(mode)
        refreshProfileForTier(performanceManager.snapshot.value.effectiveTier)
    }

    companion object {
        fun profileForSnapshot(snapshot: PerformanceSnapshot): GraphicsQualityProfile {
            val base = profileForTier(snapshot.effectiveTier)
            return if (snapshot.configuredMode == AnimationQualityMode.AUTO) {
                base.copy(
                    renderScale = snapshot.effectiveRenderScale.coerceIn(0.62f, 1.0f)
                )
            } else {
                base
            }
        }

        fun profileForTier(tier: AnimationQualityTier): GraphicsQualityProfile {
            return when (tier) {
                AnimationQualityTier.LITE -> GraphicsQualityProfile(
                    tier = tier,
                    renderScale = 0.65f,
                    detailLevel = 0.35f,
                    particleCount = 0,
                    particleSizeScale = 0.90f,
                    targetFps = 30
                )
                AnimationQualityTier.BALANCED -> GraphicsQualityProfile(
                    tier = tier,
                    renderScale = 1.00f,
                    detailLevel = 0.70f,
                    particleCount = 10,
                    particleSizeScale = 0.96f,
                    targetFps = 60
                )
                AnimationQualityTier.HIGH -> GraphicsQualityProfile(
                    tier = tier,
                    renderScale = 1.00f,
                    detailLevel = 1.00f,
                    particleCount = 22,
                    particleSizeScale = 1.00f,
                    targetFps = 60
                )
            }
        }
    }
}
