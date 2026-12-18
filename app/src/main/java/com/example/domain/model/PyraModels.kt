package com.example.domain.model

import com.example.core.error.AppError

enum class CompatibilityLevel(val label: String) {
    FULL("Direct Support"),
    PARTIAL("Partial / Public Streams"),
    METADATA_ONLY("Metadata Only"),
    UNSUPPORTED("Restricted / Unsupported")
}

data class MediaStreamOption(
    val id: String,
    val label: String,
    val qualityTag: String,
    val resolutionHeight: Int,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val containerFormat: String,
    val mimeType: String,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val fileSizeBytes: Long? = null,
    val bitrateBps: Long? = null,
    val url: String,
    val isAudioOnly: Boolean = false,
    val isVideoOnly: Boolean = false,
    val supportsByteRanges: Boolean = false,
    val companionAudioUrl: String? = null
)

data class MediaSubtitleOption(
    val language: String,
    val label: String,
    val format: String,
    val url: String
)

data class MediaAnalysisResult(
    val sourceUrl: String,
    val platformId: String,
    val platformName: String,
    val compatibility: CompatibilityLevel,
    val title: String,
    val creator: String? = null,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long? = null,
    val streams: List<MediaStreamOption> = emptyList(),
    val subtitles: List<MediaSubtitleOption> = emptyList(),
    val limitationNotice: String? = null,
    val analyzedAtMs: Long = System.currentTimeMillis()
) {
    val hasDownloadableStreams: Boolean get() = streams.isNotEmpty()
}

data class AdapterStatus(
    val platformId: String,
    val displayName: String,
    val domains: List<String>,
    val level: CompatibilityLevel,
    val note: String
)

enum class DownloadStatus(val label: String) {
    QUEUED("Queued"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    VERIFYING("Verifying"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class SpeedLimitOption(val label: String, val bytesPerSec: Long) {
    UNLIMITED("Unlimited", 0L),
    KB512("512 KB/s", 512L * 1024L),
    MB1("1 MB/s", 1024L * 1024L),
    MB2("2 MB/s", 2L * 1024L * 1024L),
    MB5("5 MB/s", 5L * 1024L * 1024L)
}

enum class LibraryCategory(val label: String) {
    ALL("All"),
    VIDEO("Videos"),
    AUDIO("Audio"),
    IMAGE("Images"),
    SUBTITLE("Subtitles"),
    PLAYLIST("Playlists"),
    OTHER("Other")
}

enum class LibrarySortOption(val label: String) {
    DATE_DESC("Newest"),
    NAME_ASC("Name"),
    SIZE_DESC("Largest"),
    DURATION_DESC("Longest")
}

enum class MediaToolType(val label: String, val subtitle: String, val route: String) {
    CONVERTER("Converter", "Convert video & audio formats", "tool_converter"),
    COMPRESSOR("Compressor", "Reduce file size with presets", "tool_compressor"),
    METADATA("Metadata", "Inspect codecs, bitrate & specs", "tool_metadata"),
    PLAYER("Player", "Media3 audio/video playback", "tool_player"),
    BROWSER("Browser", "Explore local & SAF folders", "tool_browser"),
    THUMBNAILS("Thumbnails", "Extract video frames & artwork", "tool_thumbnails"),
    SUBTITLES("Subtitles", "SRT, VTT & ASS cue manager", "tool_subtitles"),
    EDITOR("Editor", "Trim, merge, crop, rotate & text", "tool_editor")
}

data class AnalysisUiState(
    val isAnalyzing: Boolean = false,
    val urlInput: String = "",
    val detectedPlatformName: String = "",
    val statusText: String = "",
    val result: MediaAnalysisResult? = null,
    val selectedStreamId: String? = null,
    val autoQuality: Boolean = true,
    val error: AppError? = null
)

data class MediaMetadataInfo(
    val displayName: String,
    val uriString: String,
    val locationLabel: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Float,
    val bitrateBps: Long,
    val mimeType: String,
    val videoCodec: String?,
    val audioCodec: String?,
    val audioChannels: Int,
    val sampleRateHz: Int,
    val rotationDegrees: Int,
    val containerFormat: String,
    val creationDate: String?,
    val hasEmbeddedArtwork: Boolean
)

data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class ProcessingProgress(
    val jobId: Long = 0L,
    val toolName: String = "",
    val isRunning: Boolean = false,
    val progressFraction: Float = 0f,
    val statusText: String = "",
    val outputUriString: String? = null,
    val outputSizeBytes: Long? = null,
    val inputSizeBytes: Long? = null,
    val error: AppError? = null
)

data class DeviceCapabilitiesReport(
    val androidVersion: String,
    val apiLevel: Int,
    val glEsVersion: String,
    val hasHardwareGl3: Boolean,
    val availableStorageBytes: Long,
    val totalStorageBytes: Long,
    val hasBiometricHardware: Boolean,
    val notificationsGranted: Boolean,
    val supportsScopedStorage: Boolean
)
