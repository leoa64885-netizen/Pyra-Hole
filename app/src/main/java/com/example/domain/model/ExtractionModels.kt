package com.example.domain.model

import android.net.Uri
import com.example.data.preferences.VideoQualityOption

enum class RequestSource {
    CLIPBOARD,
    SHARE_INTENT
}

data class MediaPlatform(
    val id: String,
    val displayName: String,
    val isSupported: Boolean = true,
    val isDirectMedia: Boolean = false
)

enum class ExtractionStage(val label: String, val baseProgress: Float) {
    DETECTING_URL("Detecting URL", 0.12f),
    IDENTIFYING_PLATFORM("Identifying Platform", 0.28f),
    ANALYZING_MEDIA("Analyzing Media", 0.48f),
    PREPARING_DOWNLOAD("Preparing Download", 0.65f),
    DOWNLOADING("Downloading", 0.80f),
    SAVING_TO_DEVICE("Saving to Device", 0.95f),
    COMPLETED("Completed", 1.0f)
}

data class ExtractionRequest(
    val rawInput: String,
    val normalizedUrl: String,
    val source: RequestSource,
    val preferredQuality: VideoQualityOption = VideoQualityOption.P1080
)

data class BackendFormatOption(
    val quality: String,
    val label: String,
    val resolutionNum: Int,
    val mimeType: String,
    val fileExtension: String,
    val fileSizeBytes: Long?,
    val downloadableUrl: String
)

data class BackendHealthStatus(
    val isReachable: Boolean,
    val baseUrl: String,
    val serverName: String = "",
    val version: String = "",
    val ytDlpAvailable: Boolean = false,
    val ytDlpVersion: String = "",
    val ffmpegAvailable: Boolean = false,
    val message: String = ""
)

data class ExtractedMedia(
    val id: String,
    val sourceUrl: String,
    val title: String,
    val platform: MediaPlatform,
    val downloadableUrl: String,
    val mimeType: String,
    val fileExtension: String,
    val estimatedSizeBytes: Long? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0L,
    val selectedQuality: String = "1080p",
    val availableQualities: List<String> = emptyList()
)

data class ExtractionProgress(
    val stage: ExtractionStage,
    val progressFraction: Float,
    val statusText: String,
    val platformName: String = "",
    val mediaTitle: String = "",
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = -1L,
    val transferSpeedBytesPerSec: Long = 0L,
    val isIndeterminate: Boolean = false
)

enum class ExtractionErrorType {
    INVALID_URL,
    UNSUPPORTED_PLATFORM,
    BACKEND_UNAVAILABLE,
    NETWORK_FAILURE,
    STORAGE_ERROR,
    PERMISSION_DENIED,
    INVALID_MEDIA_TYPE,
    CANCELLED,
    UNKNOWN
}

data class ExtractionError(
    val type: ExtractionErrorType,
    val title: String,
    val message: String,
    val actionHint: String,
    val canRetry: Boolean = true
)

sealed class DownloadResult {
    data class Success(
        val contentUri: Uri,
        val displayName: String,
        val sizeBytes: Long,
        val relativeLocation: String,
        val mimeType: String,
        val selectedQuality: String = ""
    ) : DownloadResult()

    data object Cancelled : DownloadResult()

    data class Failure(val error: ExtractionError) : DownloadResult()
}

data class LocalVideoItem(
    val id: Long,
    val contentUri: Uri,
    val title: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val dateAddedSeconds: Long,
    val mimeType: String,
    val relativePath: String
)

enum class AnimationQualityMode(val label: String, val description: String) {
    AUTO("Auto", "Adapts render scale, detail, and embers to live FPS, GPU load, CPU, thermals, and battery saver"),
    LITE("Lite", "Lowest GPU workload, soft core silhouette, 0 particles, 30 FPS target"),
    BALANCED("Balanced (Recommended)", "Default 60 FPS target, clean halo & accretion disk, 10 subtle embers"),
    HIGH("High", "Full native resolution, enhanced halo & disk detail, 22 subtle embers, 60 FPS target")
}

enum class AnimationQualityTier(
    val label: String,
    val targetFps: Int,
    val ringCount: Int,
    val maxParticles: Int,
    val enableLighting: Boolean,
    val enableGravitationalLens: Boolean
) {
    LITE("Lite", 30, 1, 0, false, false),
    BALANCED("Balanced", 60, 2, 10, true, true),
    HIGH("High", 60, 3, 22, true, true)
}

data class PerformanceSnapshot(
    val configuredMode: AnimationQualityMode = AnimationQualityMode.BALANCED,
    val effectiveTier: AnimationQualityTier = AnimationQualityTier.BALANCED,
    val effectiveRenderScale: Float = 1.0f,
    val displayRefreshHz: Float = 60f,
    val actualFps: Float = 60f,
    val avgFrameTimeMs: Float = 16.6f,
    val gpuFrameTimeMs: Float = 0f,
    val frameTimeJitterMs: Float = 0f,
    val droppedFrameRatio: Float = 0f,
    val cpuUsagePercent: Float = 0f,
    val memoryUsedMb: Int = 0,
    val memoryBudgetMb: Int = 0,
    val thermalStatusLabel: String = "Nominal",
    val isBatterySaver: Boolean = false,
    val isMemoryConstrained: Boolean = false,
    val isThermallyThrottled: Boolean = false
)
