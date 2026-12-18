package com.example.ui.animation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.model.AnimationQualityTier
import com.example.domain.model.ExtractionStage
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

enum class BlackHoleVisualState {
    SPLASH,
    IDLE,
    ACTIVATION,
    PROCESSING,
    COMPLETION,
    ERROR
}

enum class OrbitalPlane {
    MAIN_ACCRETION,
    SECONDARY_RING,
    OUTER_FILAMENT
}

data class OrbitalParticle(
    val initialAngleRad: Float,
    val radiusFactor: Float,
    val speedFactor: Float,
    val sizeDp: Float,
    val alpha: Float,
    val trailLengthRad: Float,
    val plane: OrbitalPlane,
    val verticalJitter: Float
)

/**
 * Lock-free, zero-allocation animation physics controller.
 * Uses plain @Volatile primitive fields for GL thread updates (avoiding Compose SnapshotState
 * global lock overhead on every frame) and exposes [canvasFrameTick] solely for Canvas fallback.
 */
@Stable
class BlackHoleAnimationController(
    initialTier: AnimationQualityTier = AnimationQualityTier.BALANCED
) {
    companion object {
        /**
         * Normalizes real download throughput (bytes/sec) and pre-download stage progress rate
         * into a smooth 0..1 extraction intensity scalar for orbital velocity and particle spawn rate.
         */
        fun computeTargetExtractionSpeed(
            transferSpeedBytesPerSec: Long,
            stage: ExtractionStage?,
            progressVelocity: Float
        ): Float {
            if (transferSpeedBytesPerSec > 0L) {
                val mbps = transferSpeedBytesPerSec.toFloat() / (1024f * 1024f)
                val logNorm = ln(1f + mbps * 1.6f) / ln(1f + 12f * 1.6f)
                return logNorm.coerceIn(0.18f, 1.0f)
            }

            val stageBase = when (stage) {
                ExtractionStage.DETECTING_URL -> 0.22f
                ExtractionStage.IDENTIFYING_PLATFORM -> 0.34f
                ExtractionStage.ANALYZING_MEDIA -> 0.48f
                ExtractionStage.PREPARING_DOWNLOAD -> 0.58f
                ExtractionStage.DOWNLOADING -> 0.68f
                ExtractionStage.SAVING_TO_DEVICE -> 0.42f
                ExtractionStage.COMPLETED -> 0.25f
                null -> 0.25f
            }
            val progressBoost = (progressVelocity * 0.45f).coerceIn(0f, 0.32f)
            return (stageBase + progressBoost).coerceIn(0.18f, 1.0f)
        }

        private fun expAlpha(dt: Float, rate: Float): Float {
            return (1f - exp(-rate * dt.coerceAtLeast(0f))).coerceIn(0f, 1f)
        }
    }

    @Volatile var visualState: BlackHoleVisualState = BlackHoleVisualState.IDLE
    @Volatile var qualityTier: AnimationQualityTier = initialTier
    @Volatile var processingProgress: Float = 0f
    @Volatile var processingStage: ExtractionStage? = null
    @Volatile var transferSpeedBytesPerSec: Long = 0L
    @Volatile var splashProgress: Float = 1f
    var isLifecycleActive by mutableStateOf(true)

    // Snapshot trigger used strictly when Canvas fallback loop is active
    var canvasFrameTick by mutableLongStateOf(0L)
        private set

    // Plain primitive fields updated on GL thread without Compose Snapshot overhead
    @Volatile var mainRingAngleDeg: Float = 0f
        private set
    @Volatile var secondaryRingAngleDeg: Float = 0f
        private set
    @Volatile var outerFilamentAngleDeg: Float = 0f
        private set
    @Volatile var haloAngleDeg: Float = 0f
        private set
    @Volatile var turbulencePhase: Float = 0f
        private set
    @Volatile var totalElapsedSec: Float = 0f
        private set
    @Volatile var particleTimeRad: Float = 0f
        private set
    @Volatile var particleSpawnClock: Float = 0f
        private set
    @Volatile var particleSpawnDensity: Float = 0.60f
        private set
    @Volatile var smoothedExtractionSpeed: Float = 0f
        private set
    @Volatile var ringPulseFactor: Float = 1.0f
        private set
    @Volatile var haloPulseFactor: Float = 1.0f
        private set
    @Volatile var pulsePhase: Float = 0f
        private set
    @Volatile var waveProgress: Float = 0f
        private set
    @Volatile var ambientWavePhase: Float = 0f
        private set
    @Volatile var precessionPhase: Float = 0f
        private set
    @Volatile var hotspotAngleRad: Float = 0.55f
        private set
    @Volatile var sphereScale: Float = 1f
        private set
    @Volatile var energyIntensity: Float = 0.88f
        private set

    private var stateElapsedSec = 0f
    private var lastTrackedProgress = 0f
    private var decayedProgressVelocity = 0f
    private var smoothedPulseFreq = 1.05f
    private var smoothedWaveFreq = 0.32f
    private var smoothedStageSpeedBoost = 1.0f
    private var smoothedStageEnergy = 1.0f

    // Deterministic orbital table used by the Canvas fallback path (max 24 minimalist embers)
    val particles: List<OrbitalParticle> = List(24) { index ->
        val goldenAngle = index * 2.3999632f
        val band = index % 10
        val plane = when {
            band < 6 -> OrbitalPlane.MAIN_ACCRETION
            band < 9 -> OrbitalPlane.SECONDARY_RING
            else -> OrbitalPlane.OUTER_FILAMENT
        }
        val radiusFactor = when (plane) {
            OrbitalPlane.MAIN_ACCRETION -> 1.18f + ((index * 17) % 100) / 100f * 0.56f
            OrbitalPlane.SECONDARY_RING -> 1.32f + ((index * 29) % 100) / 100f * 0.42f
            OrbitalPlane.OUTER_FILAMENT -> 1.56f + ((index * 37) % 100) / 100f * 0.34f
        }
        val keplerBoost = 1.45f / sqrt(radiusFactor)
        val planeSign = if (plane == OrbitalPlane.SECONDARY_RING) -1f else 1f
        val speedFactor = planeSign * keplerBoost * (0.82f + ((index * 31) % 100) / 100f * 0.44f)
        val sizeDp = 1.15f + ((index * 13) % 10) / 10f * 1.45f
        val alpha = 0.38f + ((index * 23) % 100) / 100f * 0.54f
        val trailLengthRad = (0.22f + ((index * 19) % 100) / 100f * 0.34f) * planeSign
        val verticalJitter = (((index * 41) % 100) / 100f - 0.5f) * 0.06f

        OrbitalParticle(
            initialAngleRad = goldenAngle,
            radiusFactor = radiusFactor,
            speedFactor = speedFactor,
            sizeDp = sizeDp,
            alpha = alpha,
            trailLengthRad = trailLengthRad,
            plane = plane,
            verticalJitter = verticalJitter
        )
    }

    fun updateState(newState: BlackHoleVisualState) {
        if (visualState != newState) {
            visualState = newState
            stateElapsedSec = 0f
            if (newState == BlackHoleVisualState.ACTIVATION ||
                newState == BlackHoleVisualState.COMPLETION
            ) {
                waveProgress = 0f
            }
            if (newState != BlackHoleVisualState.PROCESSING) {
                lastTrackedProgress = 0f
                decayedProgressVelocity = 0f
            }
        }
    }

    fun stepFrame(deltaSec: Float) {
        val dt = deltaSec.coerceIn(0f, 0.05f)
        stateElapsedSec += dt
        totalElapsedSec += dt

        val twoPi = (2.0 * PI).toFloat()

        // Track smooth rate of progress changes for pre-download & active stages
        val curProgress = processingProgress.coerceIn(0f, 1f)
        if (dt > 0.0001f && curProgress > lastTrackedProgress) {
            val instantRate = ((curProgress - lastTrackedProgress) / dt).coerceIn(0f, 2f)
            decayedProgressVelocity = (decayedProgressVelocity * 0.65f + instantRate * 0.35f).coerceIn(0f, 1.5f)
        } else {
            decayedProgressVelocity *= exp(-1.8f * dt)
        }
        lastTrackedProgress = curProgress

        val targetSpeedNorm = when (visualState) {
            BlackHoleVisualState.PROCESSING -> computeTargetExtractionSpeed(
                transferSpeedBytesPerSec = transferSpeedBytesPerSec,
                stage = processingStage,
                progressVelocity = decayedProgressVelocity
            )
            BlackHoleVisualState.ACTIVATION -> 0.85f
            BlackHoleVisualState.COMPLETION -> 0.30f
            else -> 0.0f
        }
        smoothedExtractionSpeed += (targetSpeedNorm - smoothedExtractionSpeed) * expAlpha(dt, 3.0f)

        // Smoothly glide pulse & gravitational wave frequencies across state and speed shifts
        val targetPulseFreq = when (visualState) {
            BlackHoleVisualState.PROCESSING -> 1.45f + 2.25f * smoothedExtractionSpeed
            BlackHoleVisualState.ACTIVATION -> 3.10f
            else -> 1.05f
        }
        val targetWaveFreq = when (visualState) {
            BlackHoleVisualState.PROCESSING -> 0.34f + 0.62f * smoothedExtractionSpeed
            else -> 0.32f
        }
        smoothedPulseFreq += (targetPulseFreq - smoothedPulseFreq) * expAlpha(dt, 2.8f)
        smoothedWaveFreq += (targetWaveFreq - smoothedWaveFreq) * expAlpha(dt, 2.6f)

        pulsePhase = (pulsePhase + dt * smoothedPulseFreq) % twoPi
        precessionPhase = (precessionPhase + dt * (0.42f + 0.48f * smoothedExtractionSpeed)) % twoPi
        ambientWavePhase = (ambientWavePhase + dt * smoothedWaveFreq) % 1f

        val targetStageSpeedBoost = when (processingStage) {
            ExtractionStage.DETECTING_URL -> 0.90f
            ExtractionStage.IDENTIFYING_PLATFORM -> 0.98f
            ExtractionStage.ANALYZING_MEDIA -> 1.08f
            ExtractionStage.PREPARING_DOWNLOAD -> 1.14f
            ExtractionStage.DOWNLOADING -> 1.20f
            ExtractionStage.SAVING_TO_DEVICE -> 0.96f
            ExtractionStage.COMPLETED -> 0.80f
            null -> 1.0f
        }

        val targetStageEnergyMultiplier = when (processingStage) {
            ExtractionStage.DETECTING_URL -> 0.94f
            ExtractionStage.IDENTIFYING_PLATFORM -> 0.99f
            ExtractionStage.ANALYZING_MEDIA -> 1.05f
            ExtractionStage.PREPARING_DOWNLOAD -> 1.10f
            ExtractionStage.DOWNLOADING -> 1.14f
            ExtractionStage.SAVING_TO_DEVICE -> 0.98f
            ExtractionStage.COMPLETED -> 0.92f
            null -> 1.0f
        }
        smoothedStageSpeedBoost += (targetStageSpeedBoost - smoothedStageSpeedBoost) * expAlpha(dt, 3.2f)
        smoothedStageEnergy += (targetStageEnergyMultiplier - smoothedStageEnergy) * expAlpha(dt, 3.2f)

        var mainSpeedDeg = 0f
        var secondarySpeedDeg = 0f
        var outerSpeedDeg = 0f
        var haloSpeedDeg = 0f
        var turbulenceSpeed = 0f
        var particleSpeedRad = 0f
        var spawnRateHz = 0.55f
        var targetSpawnDensity = 0.65f
        var targetScale = 1f
        var targetEnergy = 0.88f
        var targetRingPulse = 1.0f

        when (visualState) {
            BlackHoleVisualState.SPLASH -> {
                val active = ((splashProgress - 0.34f) / 0.66f).coerceIn(0f, 1f)
                val ringSpeed = 38f * active
                mainSpeedDeg = ringSpeed
                secondarySpeedDeg = -ringSpeed * 1.48f
                outerSpeedDeg = ringSpeed * 0.58f
                haloSpeedDeg = -ringSpeed * 0.35f
                turbulenceSpeed = 0.85f * active
                particleSpeedRad = 0.95f * active
                spawnRateHz = 0.60f * active
                targetSpawnDensity = 0.65f * active
                targetScale = 1f
                targetEnergy = 0.65f + 0.32f * active
            }

            BlackHoleVisualState.IDLE -> {
                mainSpeedDeg = 22f
                secondarySpeedDeg = -31f
                outerSpeedDeg = 11f
                haloSpeedDeg = -14f
                turbulenceSpeed = 0.52f
                particleSpeedRad = 0.58f
                spawnRateHz = 0.45f
                targetSpawnDensity = 0.58f
                targetScale = 1f + 0.006f * sin(pulsePhase)
                targetEnergy = 0.88f + 0.05f * sin(pulsePhase * 0.8f)
                targetRingPulse = 1f + 0.045f * sin(pulsePhase)
            }

            BlackHoleVisualState.ACTIVATION -> {
                val t = (stateElapsedSec / 0.42f).coerceIn(0f, 1f)
                waveProgress = t
                mainSpeedDeg = 128f * (0.45f + t)
                secondarySpeedDeg = -172f * (0.45f + t)
                outerSpeedDeg = 68f * (0.45f + t)
                haloSpeedDeg = -54f
                turbulenceSpeed = 1.45f
                particleSpeedRad = 1.95f
                spawnRateHz = 1.45f
                targetSpawnDensity = 0.95f
                targetScale = 1f - 0.045f * sin(t * PI.toFloat())
                targetEnergy = 1.16f
                targetRingPulse = 1.10f + 0.16f * sin(t * PI.toFloat())
            }

            BlackHoleVisualState.PROCESSING -> {
                // Smoothly damped extraction velocity & organic dual-harmonic gravitational breathing
                val speedVelocityFactor = 0.68f + 2.30f * smoothedExtractionSpeed
                val combinedBoost = speedVelocityFactor * (1f + curProgress * 0.18f) * smoothedStageSpeedBoost
                mainSpeedDeg = 52f * combinedBoost
                secondarySpeedDeg = -80f * combinedBoost
                outerSpeedDeg = 28f * combinedBoost
                haloSpeedDeg = -34f * combinedBoost
                turbulenceSpeed = 0.90f * combinedBoost
                particleSpeedRad = 0.95f * speedVelocityFactor * smoothedStageSpeedBoost
                spawnRateHz = 0.55f + 1.40f * smoothedExtractionSpeed
                targetSpawnDensity = (0.44f + 0.56f * smoothedExtractionSpeed).coerceIn(0.35f, 1.0f)

                val fundamental = sin(pulsePhase)
                val harmonicSwell = sin(pulsePhase * 2f - (PI * 0.5).toFloat())
                val breathWave = 0.86f * fundamental + 0.14f * harmonicSwell

                val pulseAmp = 0.085f + 0.195f * smoothedExtractionSpeed
                targetRingPulse = 1.0f + pulseAmp * breathWave
                targetScale = 0.996f + (0.004f + 0.007f * smoothedExtractionSpeed) * breathWave
                targetEnergy = (0.95f + 0.19f * smoothedExtractionSpeed + (0.045f + 0.085f * smoothedExtractionSpeed) * breathWave) *
                    smoothedStageEnergy
            }

            BlackHoleVisualState.COMPLETION -> {
                val t = (stateElapsedSec / 1.10f).coerceIn(0f, 1f)
                waveProgress = t
                val decel = (1f - t * 0.78f).coerceAtLeast(0.22f)
                mainSpeedDeg = 44f * decel
                secondarySpeedDeg = -60f * decel
                outerSpeedDeg = 20f * decel
                haloSpeedDeg = -18f * decel
                turbulenceSpeed = 0.60f * decel
                particleSpeedRad = 0.85f * decel
                spawnRateHz = 0.55f * decel
                targetSpawnDensity = (0.65f - 0.20f * t).coerceIn(0.35f, 0.75f)
                targetScale = 1f + 0.020f * sin(t * PI.toFloat())
                targetEnergy = 0.96f - 0.10f * t
                targetRingPulse = 1.0f + 0.11f * (1f - t) * sin(pulsePhase)
            }

            BlackHoleVisualState.ERROR -> {
                val decel = (1f - (stateElapsedSec / 0.7f)).coerceIn(0.18f, 1f)
                mainSpeedDeg = 10f * decel
                secondarySpeedDeg = -14f * decel
                outerSpeedDeg = 5f * decel
                haloSpeedDeg = -7f * decel
                turbulenceSpeed = 0.25f * decel
                particleSpeedRad = 0.26f * decel
                spawnRateHz = 0.22f * decel
                targetSpawnDensity = 0.25f
                targetScale = 0.96f
                targetEnergy = 0.36f
                targetRingPulse = 0.86f
            }
        }

        mainRingAngleDeg = (mainRingAngleDeg + mainSpeedDeg * dt) % 360f
        secondaryRingAngleDeg = (secondaryRingAngleDeg + secondarySpeedDeg * dt) % 360f
        outerFilamentAngleDeg = (outerFilamentAngleDeg + outerSpeedDeg * dt) % 360f
        haloAngleDeg = (haloAngleDeg + haloSpeedDeg * dt) % 360f
        turbulencePhase += turbulenceSpeed * dt
        particleTimeRad = (particleTimeRad + particleSpeedRad * dt) % (twoPi * 64f)
        particleSpawnClock = (particleSpawnClock + spawnRateHz * dt) % 1000f
        hotspotAngleRad = (hotspotAngleRad + (mainSpeedDeg * PI.toFloat() / 180f) * 0.28f * dt) % twoPi

        ringPulseFactor += (targetRingPulse - ringPulseFactor) * expAlpha(dt, 6.0f)
        haloPulseFactor += (ringPulseFactor - haloPulseFactor) * expAlpha(dt, 4.2f)
        particleSpawnDensity += (targetSpawnDensity - particleSpawnDensity) * expAlpha(dt, 3.5f)
        sphereScale += (targetScale - sphereScale) * expAlpha(dt, 4.8f)
        energyIntensity += (targetEnergy - energyIntensity) * expAlpha(dt, 4.8f)
    }

    internal fun notifyCanvasTick(frameNs: Long) {
        canvasFrameTick = frameNs
    }
}

@Composable
fun rememberBlackHoleAnimationController(
    visualState: BlackHoleVisualState,
    qualityTier: AnimationQualityTier,
    processingProgress: Float = 0f,
    processingStage: ExtractionStage? = null,
    transferSpeedBytesPerSec: Long = 0L,
    runComposeLoop: Boolean = true
): BlackHoleAnimationController {
    val controller = remember { BlackHoleAnimationController(qualityTier) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> controller.isLifecycleActive = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> controller.isLifecycleActive = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(visualState) {
        controller.updateState(visualState)
    }

    LaunchedEffect(qualityTier) {
        controller.qualityTier = qualityTier
    }

    LaunchedEffect(processingProgress) {
        controller.processingProgress = processingProgress
    }

    LaunchedEffect(processingStage) {
        controller.processingStage = processingStage
    }

    LaunchedEffect(transferSpeedBytesPerSec) {
        controller.transferSpeedBytesPerSec = transferSpeedBytesPerSec
    }

    // Compose frame loop runs ONLY when Canvas fallback is active
    LaunchedEffect(controller.isLifecycleActive, qualityTier, runComposeLoop) {
        if (!runComposeLoop || !controller.isLifecycleActive) return@LaunchedEffect

        var lastFrameNs = 0L
        var lastRenderNs = 0L
        val minFrameIntervalNs = when (qualityTier) {
            AnimationQualityTier.LITE -> 1_000_000_000L / 30L
            AnimationQualityTier.BALANCED -> 1_000_000_000L / 60L
            AnimationQualityTier.HIGH -> 1_000_000_000L / 60L
        }

        while (controller.isLifecycleActive && runComposeLoop) {
            withFrameNanos { frameNs ->
                if (lastFrameNs == 0L) {
                    lastFrameNs = frameNs
                    lastRenderNs = frameNs
                    controller.notifyCanvasTick(frameNs)
                } else if (minFrameIntervalNs == 0L || (frameNs - lastRenderNs) >= (minFrameIntervalNs - 2_000_000L)) {
                    val deltaSec = (frameNs - lastFrameNs) / 1_000_000_000f
                    controller.stepFrame(deltaSec)
                    controller.notifyCanvasTick(frameNs)
                    lastFrameNs = frameNs
                    lastRenderNs = frameNs
                }
            }
        }
    }

    return controller
}
