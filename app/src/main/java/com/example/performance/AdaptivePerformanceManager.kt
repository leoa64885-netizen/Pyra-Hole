package com.example.performance

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PerformanceHintManager
import android.os.PowerManager
import android.os.Process
import android.view.Choreographer
import android.view.Display
import android.view.FrameMetrics
import android.view.Window
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.AnimationQualityTier
import com.example.domain.model.PerformanceSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.lang.ref.WeakReference
import kotlin.math.abs

data class AutoAdaptationDecision(
    val nextTier: AnimationQualityTier,
    val nextRenderScale: Float,
    val nextLastChangeMs: Long,
    val nextSmoothStreakStartMs: Long
)

/**
 * Monitors real-time frame time, frame-time jitter, dropped frames, GL GPU render time,
 * process CPU workload, memory pressure, thermal status, Battery Saver, and display
 * refresh rate with hysteresis to adapt resolution scale and tier smoothly in AUTO mode.
 */
class AdaptivePerformanceManager(private val context: Context) {

    companion object {
        const val DOWNGRADE_COOLDOWN_MS = 5_000L
        const val UPGRADE_COOLDOWN_MS = 12_000L
        const val JANK_THRESHOLD_RATIO = 0.20f
        const val SMOOTH_THRESHOLD_RATIO = 0.05f

        /**
         * Pure hysteresis evaluator used both at runtime and in unit tests.
         * Steps internal render scale smoothly before reducing visual tier, and restores
         * native resolution before upgrading visual tier.
         */
        fun evaluateAutoAdaptation(
            currentTier: AnimationQualityTier,
            currentRenderScale: Float,
            droppedRatio: Float,
            avgGpuMs: Float,
            targetBudgetMs: Float,
            cpuUsagePercent: Float,
            isConstrained: Boolean,
            nowMs: Long,
            lastChangeMs: Long,
            smoothStreakStartMs: Long
        ): AutoAdaptationDecision {
            val gpuOverloaded = avgGpuMs > (targetBudgetMs * 0.90f)
            val cpuOverloaded = cpuUsagePercent >= 88f
            val shouldDowngrade = droppedRatio >= JANK_THRESHOLD_RATIO || gpuOverloaded || cpuOverloaded

            if (shouldDowngrade) {
                if (nowMs - lastChangeMs >= DOWNGRADE_COOLDOWN_MS) {
                    // Step 1: Gradually reduce resolution scale before dropping visual tier
                    if (currentTier != AnimationQualityTier.LITE && currentRenderScale > 0.80f) {
                        return AutoAdaptationDecision(
                            nextTier = currentTier,
                            nextRenderScale = 0.78f,
                            nextLastChangeMs = nowMs,
                            nextSmoothStreakStartMs = nowMs
                        )
                    }
                    val lowered = stepDown(currentTier)
                    if (lowered != currentTier) {
                        val nextScale = if (lowered == AnimationQualityTier.LITE) 0.65f else 0.78f
                        return AutoAdaptationDecision(
                            nextTier = lowered,
                            nextRenderScale = nextScale,
                            nextLastChangeMs = nowMs,
                            nextSmoothStreakStartMs = nowMs
                        )
                    }
                }
                return AutoAdaptationDecision(currentTier, currentRenderScale, lastChangeMs, nowMs)
            }

            val gpuComfortable = avgGpuMs <= (targetBudgetMs * 0.62f)
            val isSmooth = droppedRatio <= SMOOTH_THRESHOLD_RATIO && gpuComfortable && !isConstrained
            if (isSmooth) {
                if (nowMs - smoothStreakStartMs >= UPGRADE_COOLDOWN_MS &&
                    nowMs - lastChangeMs >= UPGRADE_COOLDOWN_MS
                ) {
                    if (currentRenderScale < 0.98f && currentTier != AnimationQualityTier.LITE) {
                        return AutoAdaptationDecision(
                            nextTier = currentTier,
                            nextRenderScale = 1.0f,
                            nextLastChangeMs = nowMs,
                            nextSmoothStreakStartMs = nowMs
                        )
                    }
                    val raised = stepUp(currentTier)
                    if (raised != currentTier) {
                        return AutoAdaptationDecision(
                            nextTier = raised,
                            nextRenderScale = 1.0f,
                            nextLastChangeMs = nowMs,
                            nextSmoothStreakStartMs = nowMs
                        )
                    }
                }
                return AutoAdaptationDecision(currentTier, currentRenderScale, lastChangeMs, smoothStreakStartMs)
            }

            return AutoAdaptationDecision(currentTier, currentRenderScale, lastChangeMs, nowMs)
        }

        fun evaluateAutoTierTransition(
            currentTier: AnimationQualityTier,
            droppedRatio: Float,
            avgGpuMs: Float,
            targetBudgetMs: Float,
            cpuUsagePercent: Float,
            isConstrained: Boolean,
            nowMs: Long,
            lastTierChangeMs: Long,
            smoothStreakStartMs: Long
        ): Triple<AnimationQualityTier, Long, Long> {
            val res = evaluateAutoAdaptation(
                currentTier = currentTier,
                currentRenderScale = 0.78f,
                droppedRatio = droppedRatio,
                avgGpuMs = avgGpuMs,
                targetBudgetMs = targetBudgetMs,
                cpuUsagePercent = cpuUsagePercent,
                isConstrained = isConstrained,
                nowMs = nowMs,
                lastChangeMs = lastTierChangeMs,
                smoothStreakStartMs = smoothStreakStartMs
            )
            return Triple(res.nextTier, res.nextLastChangeMs, res.nextSmoothStreakStartMs)
        }

        fun stepDown(tier: AnimationQualityTier): AnimationQualityTier = when (tier) {
            AnimationQualityTier.HIGH -> AnimationQualityTier.BALANCED
            AnimationQualityTier.BALANCED -> AnimationQualityTier.LITE
            AnimationQualityTier.LITE -> AnimationQualityTier.LITE
        }

        fun stepUp(tier: AnimationQualityTier): AnimationQualityTier = when (tier) {
            AnimationQualityTier.LITE -> AnimationQualityTier.BALANCED
            AnimationQualityTier.BALANCED -> AnimationQualityTier.HIGH
            AnimationQualityTier.HIGH -> AnimationQualityTier.HIGH
        }
    }

    private val _snapshot = MutableStateFlow(PerformanceSnapshot())
    val snapshot: StateFlow<PerformanceSnapshot> = _snapshot.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager

    private var configuredMode: AnimationQualityMode = AnimationQualityMode.BALANCED
    private var autoTier: AnimationQualityTier = AnimationQualityTier.BALANCED
    private var autoRenderScale: Float = 1.0f
    private var isMonitoring = false

    private var lastUiFrameNanos = 0L
    private var uiFramesInWindow = 0
    private var uiDroppedInWindow = 0
    private var uiAccumFrameMs = 0f

    // GL render-thread timing accumulators
    private val glLock = Any()
    private var glFramesInWindow = 0
    private var glDroppedInWindow = 0
    private var glRenderAccumMs = 0f
    private var glIntervalAccumMs = 0f
    private var glJitterAccumMs = 0f
    private var prevGlIntervalMs = 0f

    private var windowStartMs = 0L
    private var lastTierChangeMs = 0L
    private var smoothStreakStartMs = 0L
    private var lastCpuTimeMs = 0L
    private var lastCpuWallMs = 0L

    private var currentThermalStatus: Int = 0
    private var isLowMemoryTrimmed: Boolean = false
    private var currentRefreshHz: Float = 60f
    private var attachedWindowRef: WeakReference<Window>? = null

    private val choreographerCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isMonitoring) return

            if (lastUiFrameNanos > 0L) {
                val deltaMs = (frameTimeNanos - lastUiFrameNanos) / 1_000_000f
                if (deltaMs in 1f..250f) {
                    val budgetMs = (1000f / currentRefreshHz.coerceAtLeast(30f)) * 1.45f
                    uiFramesInWindow++
                    uiAccumFrameMs += deltaMs
                    if (deltaMs > budgetMs) {
                        uiDroppedInWindow++
                    }
                }
            }
            lastUiFrameNanos = frameTimeNanos

            val nowMs = System.currentTimeMillis()
            if (nowMs - windowStartMs >= 2_000L) {
                evaluateWindow(nowMs)
            }

            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val frameMetricsListener = Window.OnFrameMetricsAvailableListener { _, frameMetrics, dropCount ->
        if (!isMonitoring) return@OnFrameMetricsAvailableListener
        val totalDurationNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val budgetMs = (1000f / currentRefreshHz.coerceAtLeast(30f)) * 1.35f
        if ((totalDurationNs > 0L && (totalDurationNs / 1_000_000f) > budgetMs) || dropCount > 0) {
            uiDroppedInWindow++
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val gpuNs = frameMetrics.getMetric(FrameMetrics.GPU_DURATION)
            if (gpuNs > 0L) {
                synchronized(glLock) {
                    val gpuMs = (gpuNs / 1_000_000f).coerceIn(0.2f, 100f)
                    if (glFramesInWindow == 0) {
                        glRenderAccumMs += gpuMs
                        glFramesInWindow++
                    }
                }
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                currentRefreshHz = readDisplayRefreshRate()
                recomputeEffectiveTier()
            }
        }
    }

    private val thermalListener: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        PowerManager.OnThermalStatusChangedListener { status ->
            currentThermalStatus = status
            recomputeEffectiveTier()
        }
    } else {
        null
    }

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            isLowMemoryTrimmed = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
            recomputeEffectiveTier()
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {
            isLowMemoryTrimmed = true
            recomputeEffectiveTier()
        }
    }

    fun recordGlFrameSample(renderDurationNs: Long, frameDeltaSec: Float, targetFps: Int) {
        val renderMs = (renderDurationNs / 1_000_000f).coerceIn(0.2f, 200f)
        val intervalMs = (frameDeltaSec * 1000f).coerceIn(1f, 250f)
        val effectiveBudgetMs = 1000f / targetFps.coerceAtLeast(24).coerceAtMost(currentRefreshHz.toInt().coerceAtLeast(30))

        synchronized(glLock) {
            glFramesInWindow++
            glRenderAccumMs += renderMs
            glIntervalAccumMs += intervalMs
            if (prevGlIntervalMs > 0f) {
                glJitterAccumMs += abs(intervalMs - prevGlIntervalMs)
            }
            prevGlIntervalMs = intervalMs

            if (intervalMs > (effectiveBudgetMs * 1.42f) || renderMs > (effectiveBudgetMs * 0.95f)) {
                glDroppedInWindow++
            }
        }
    }

    fun startMonitoring(window: Window? = null) {
        if (isMonitoring) {
            if (window != null) attachFrameMetrics(window)
            return
        }
        isMonitoring = true
        lastUiFrameNanos = 0L
        uiFramesInWindow = 0
        uiDroppedInWindow = 0
        uiAccumFrameMs = 0f
        synchronized(glLock) {
            glFramesInWindow = 0
            glDroppedInWindow = 0
            glRenderAccumMs = 0f
            glIntervalAccumMs = 0f
            glJitterAccumMs = 0f
            prevGlIntervalMs = 0f
        }
        windowStartMs = System.currentTimeMillis()
        smoothStreakStartMs = windowStartMs
        lastCpuWallMs = windowStartMs
        lastCpuTimeMs = Process.getElapsedCpuTime()

        currentRefreshHz = readDisplayRefreshRate()
        // Never assume GPU performance from RAM capacity alone; start AUTO cleanly at BALANCED
        autoTier = AnimationQualityTier.BALANCED
        autoRenderScale = 1.0f

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            currentThermalStatus = powerManager?.currentThermalStatus ?: 0
            (thermalListener as? PowerManager.OnThermalStatusChangedListener)?.let {
                runCatching { powerManager?.addThermalStatusListener(it) }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val hintManager = context.getSystemService(PerformanceHintManager::class.java)
                val targetNs = (1_000_000_000f / currentRefreshHz.coerceAtLeast(30f)).toLong()
                hintManager?.createHintSession(intArrayOf(Process.myTid()), targetNs)?.close()
            }
        }

        runCatching { displayManager?.registerDisplayListener(displayListener, mainHandler) }
        runCatching { context.registerComponentCallbacks(memoryCallbacks) }
        if (window != null) attachFrameMetrics(window)

        recomputeEffectiveTier()
        Choreographer.getInstance().postFrameCallback(choreographerCallback)
    }

    fun stopMonitoring() {
        if (!isMonitoring) return
        isMonitoring = false
        Choreographer.getInstance().removeFrameCallback(choreographerCallback)
        detachFrameMetrics()
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (thermalListener as? PowerManager.OnThermalStatusChangedListener)?.let {
                runCatching { powerManager?.removeThermalStatusListener(it) }
            }
        }
        runCatching { context.unregisterComponentCallbacks(memoryCallbacks) }
    }

    fun setConfiguredMode(mode: AnimationQualityMode) {
        configuredMode = mode
        if (mode == AnimationQualityMode.AUTO) {
            autoTier = AnimationQualityTier.BALANCED
            autoRenderScale = 1.0f
            smoothStreakStartMs = System.currentTimeMillis()
        }
        recomputeEffectiveTier()
    }

    private fun attachFrameMetrics(window: Window) {
        detachFrameMetrics()
        attachedWindowRef = WeakReference(window)
        runCatching {
            window.addOnFrameMetricsAvailableListener(frameMetricsListener, mainHandler)
        }
    }

    private fun detachFrameMetrics() {
        attachedWindowRef?.get()?.let { window ->
            runCatching { window.removeOnFrameMetricsAvailableListener(frameMetricsListener) }
        }
        attachedWindowRef = null
    }

    private fun evaluateWindow(nowMs: Long) {
        val uiFrames = uiFramesInWindow
        val uiDropped = uiDroppedInWindow
        val uiAvgMs = if (uiFrames > 0) uiAccumFrameMs / uiFrames else 16.6f

        uiFramesInWindow = 0
        uiDroppedInWindow = 0
        uiAccumFrameMs = 0f

        var glFrames = 0
        var glDropped = 0
        var glRenderMs = 0f
        var glIntervalMs = 0f
        var glJitterMs = 0f

        synchronized(glLock) {
            glFrames = glFramesInWindow
            glDropped = glDroppedInWindow
            glRenderMs = if (glFrames > 0) glRenderAccumMs / glFrames else 0f
            glIntervalMs = if (glFrames > 0) glIntervalAccumMs / glFrames else 0f
            glJitterMs = if (glFrames > 1) glJitterAccumMs / (glFrames - 1) else 0f

            glFramesInWindow = 0
            glDroppedInWindow = 0
            glRenderAccumMs = 0f
            glIntervalAccumMs = 0f
            glJitterAccumMs = 0f
        }

        windowStartMs = nowMs

        val cpuNowMs = Process.getElapsedCpuTime()
        val wallDeltaMs = (nowMs - lastCpuWallMs).coerceAtLeast(1L)
        val cpuDeltaMs = (cpuNowMs - lastCpuTimeMs).coerceAtLeast(0L)
        val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cpuPercent = ((cpuDeltaMs.toFloat() / (wallDeltaMs * coreCount).toFloat()) * 100f)
            .coerceIn(0f, 100f)
        lastCpuTimeMs = cpuNowMs
        lastCpuWallMs = nowMs

        val effectiveAvgMs = if (glFrames >= 5 && glIntervalMs > 0f) glIntervalMs else uiAvgMs
        val effectiveDroppedRatio = if (glFrames >= 5) {
            (glDropped.toFloat() / glFrames.toFloat()).coerceIn(0f, 1f)
        } else if (uiFrames > 0) {
            (uiDropped.toFloat() / uiFrames.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val actualFps = (1000f / effectiveAvgMs.coerceAtLeast(4f)).coerceIn(1f, currentRefreshHz)

        if (configuredMode == AnimationQualityMode.AUTO) {
            val activeTargetFps = autoTier.targetFps.coerceAtMost(currentRefreshHz.toInt().coerceAtLeast(30))
            val budgetMs = 1000f / activeTargetFps.coerceAtLeast(24)
            val decision = evaluateAutoAdaptation(
                currentTier = autoTier,
                currentRenderScale = autoRenderScale,
                droppedRatio = effectiveDroppedRatio,
                avgGpuMs = glRenderMs,
                targetBudgetMs = budgetMs,
                cpuUsagePercent = cpuPercent,
                isConstrained = isThermalOrPowerConstrained(),
                nowMs = nowMs,
                lastChangeMs = lastTierChangeMs,
                smoothStreakStartMs = smoothStreakStartMs
            )
            autoTier = decision.nextTier
            autoRenderScale = decision.nextRenderScale
            lastTierChangeMs = decision.nextLastChangeMs
            smoothStreakStartMs = decision.nextSmoothStreakStartMs
        }

        recomputeEffectiveTier(
            actualFps = actualFps,
            avgFrameMs = effectiveAvgMs,
            gpuFrameMs = glRenderMs,
            jitterMs = glJitterMs,
            droppedRatio = effectiveDroppedRatio,
            cpuUsagePercent = cpuPercent
        )
    }

    private fun recomputeEffectiveTier(
        refreshHz: Float = currentRefreshHz,
        actualFps: Float = _snapshot.value.actualFps,
        avgFrameMs: Float = _snapshot.value.avgFrameTimeMs,
        gpuFrameMs: Float = _snapshot.value.gpuFrameTimeMs,
        jitterMs: Float = _snapshot.value.frameTimeJitterMs,
        droppedRatio: Float = _snapshot.value.droppedFrameRatio,
        cpuUsagePercent: Float = _snapshot.value.cpuUsagePercent
    ) {
        val batterySaver = powerManager?.isPowerSaveMode ?: false
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        val memoryConstrained = isLowMemoryTrimmed || memoryInfo.lowMemory

        val runtime = Runtime.getRuntime()
        val usedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).toInt().coerceAtLeast(0)
        val budgetMb = (runtime.maxMemory() / (1024L * 1024L)).toInt().coerceAtLeast(1)

        val thermalSevere = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        val thermalModerate = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE

        val desiredBaseTier = when (configuredMode) {
            AnimationQualityMode.AUTO -> autoTier
            AnimationQualityMode.LITE -> AnimationQualityTier.LITE
            AnimationQualityMode.BALANCED -> AnimationQualityTier.BALANCED
            AnimationQualityMode.HIGH -> AnimationQualityTier.HIGH
        }

        val capTier = when {
            thermalSevere || (batterySaver && memoryConstrained) -> AnimationQualityTier.LITE
            thermalModerate || batterySaver || memoryConstrained -> AnimationQualityTier.BALANCED
            else -> AnimationQualityTier.HIGH
        }

        val effective = if (desiredBaseTier.ordinal > capTier.ordinal) capTier else desiredBaseTier
        val isThrottled = effective.ordinal < desiredBaseTier.ordinal

        val resolvedScale = when {
            effective == AnimationQualityTier.LITE -> 0.65f
            configuredMode == AnimationQualityMode.AUTO -> autoRenderScale.coerceIn(0.65f, 1.0f)
            else -> 1.0f
        }

        _snapshot.update {
            it.copy(
                configuredMode = configuredMode,
                effectiveTier = effective,
                effectiveRenderScale = resolvedScale,
                displayRefreshHz = refreshHz,
                actualFps = actualFps,
                avgFrameTimeMs = avgFrameMs,
                gpuFrameTimeMs = gpuFrameMs,
                frameTimeJitterMs = jitterMs,
                droppedFrameRatio = droppedRatio,
                cpuUsagePercent = cpuUsagePercent,
                memoryUsedMb = usedMb,
                memoryBudgetMb = budgetMb,
                thermalStatusLabel = thermalLabel(currentThermalStatus),
                isBatterySaver = batterySaver,
                isMemoryConstrained = memoryConstrained,
                isThermallyThrottled = isThrottled
            )
        }
    }

    private fun isThermalOrPowerConstrained(): Boolean {
        val batterySaver = powerManager?.isPowerSaveMode ?: false
        val thermalWarm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        return batterySaver || thermalWarm || isLowMemoryTrimmed
    }

    private fun readDisplayRefreshRate(): Float {
        return runCatching {
            val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
            display?.refreshRate?.takeIf { it > 0f } ?: 60f
        }.getOrDefault(60f)
    }

    private fun thermalLabel(status: Int): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "Nominal"
        return when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "Nominal"
            PowerManager.THERMAL_STATUS_LIGHT -> "Warm"
            PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "High"
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Critical"
            else -> "Nominal"
        }
    }
}
