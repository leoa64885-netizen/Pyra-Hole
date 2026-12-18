package com.example.data.extraction

import com.example.core.error.AppError
import com.example.core.error.ErrorCategory
import com.example.core.error.LocalDiagnostics
import com.example.core.security.UrlSafetyResult
import com.example.core.security.UrlSecurityValidator
import com.example.data.extraction.adapters.DailymotionExtractor
import com.example.data.extraction.adapters.DirectMediaExtractor
import com.example.data.extraction.adapters.FacebookExtractor
import com.example.data.extraction.adapters.GenericWebMediaExtractor
import com.example.data.extraction.adapters.InstagramExtractor
import com.example.data.extraction.adapters.PinterestExtractor
import com.example.data.extraction.adapters.RedditExtractor
import com.example.data.extraction.adapters.SoundCloudExtractor
import com.example.data.extraction.adapters.TikTokExtractor
import com.example.data.extraction.adapters.TwitchExtractor
import com.example.data.extraction.adapters.VimeoExtractor
import com.example.data.extraction.adapters.XTwitterExtractor
import com.example.data.extraction.adapters.YouTubeExtractor
import com.example.domain.model.AdapterStatus
import com.example.domain.model.MediaAnalysisResult
import com.example.domain.model.MediaStreamOption
import kotlinx.coroutines.CancellationException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException

/**
 * Fully independent, on-device extraction coordinator.
 * Zero laptop/Python/LAN server or cloud API dependencies.
 */
class OnDeviceExtractionEngine(
    private val httpClient: SafeHttpClient = SafeHttpClient()
) {
    private val specificAdapters: List<PlatformExtractorAdapter> = listOf(
        DirectMediaExtractor(),
        YouTubeExtractor(),
        FacebookExtractor(),
        InstagramExtractor(),
        TikTokExtractor(),
        XTwitterExtractor(),
        RedditExtractor(),
        VimeoExtractor(),
        PinterestExtractor(),
        DailymotionExtractor(),
        TwitchExtractor(),
        SoundCloudExtractor()
    )

    private val fallbackAdapter = GenericWebMediaExtractor()

    fun getAllAdapterStatuses(): List<AdapterStatus> = specificAdapters.map { it.status() }

    fun selectAdapter(url: String): PlatformExtractorAdapter? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        return specificAdapters.firstOrNull { it.canHandle(uri) }
            ?: if (fallbackAdapter.canHandle(uri)) fallbackAdapter else null
    }

    suspend fun analyze(rawUrl: String): Result<MediaAnalysisResult> {
        val safety = UrlSecurityValidator.validateSyntaxAndHost(rawUrl, allowHttp = true)
        if (safety is UrlSafetyResult.Unsafe) {
            return Result.failure(
                ExtractionFailureException(
                    AppError(
                        category = ErrorCategory.VALIDATION,
                        technicalCode = safety.code,
                        title = "Invalid Media URL",
                        message = safety.reason,
                        possibleCause = "The entered or shared text is not a safe public HTTP/HTTPS link.",
                        suggestedSolution = "Paste or share a valid public https:// media URL.",
                        canRetry = false
                    )
                )
            )
        }

        val normalized = (safety as UrlSafetyResult.Safe).normalizedUrl
        val adapter = selectAdapter(normalized)
            ?: return Result.failure(
                ExtractionFailureException(
                    AppError(
                        category = ErrorCategory.PLATFORM,
                        technicalCode = "NO_ADAPTER",
                        title = "Unsupported Link",
                        message = "No extractor adapter can handle this URL.",
                        possibleCause = "The link format or domain is not supported.",
                        suggestedSolution = "Use a supported platform or direct MP4/WebM/MP3 link.",
                        canRetry = false
                    )
                )
            )

        LocalDiagnostics.info("Extraction", "Analyzing with adapter=${adapter.platformId}")

        return adapter.analyze(normalized, httpClient)
            .onSuccess { result ->
                LocalDiagnostics.info(
                    "Extraction",
                    "Analyzed ${adapter.platformId}: ${result.streams.size} stream(s), level=${result.compatibility.name}"
                )
            }
            .recoverCatching { throwable ->
                throw ExtractionFailureException(mapError(throwable))
            }
    }

    fun selectAutoStream(streams: List<MediaStreamOption>, preferredHeight: Int): MediaStreamOption? {
        if (streams.isEmpty()) return null
        val exact = streams.firstOrNull { it.resolutionHeight == preferredHeight && !it.isAudioOnly }
        if (exact != null) return exact
        val capped = streams
            .filter { !it.isAudioOnly && it.resolutionHeight in 1..preferredHeight }
            .maxByOrNull { it.resolutionHeight }
        if (capped != null) return capped
        return streams.firstOrNull { !it.isAudioOnly } ?: streams.first()
    }

    fun cancelActive() {
        httpClient.cancelActive()
    }

    fun mapError(throwable: Throwable): AppError {
        return when (throwable) {
            is ExtractionFailureException -> throwable.appError
            is CancellationException -> AppError(
                category = ErrorCategory.CANCELLED,
                technicalCode = "ANALYSIS_CANCELLED",
                title = "Analysis Cancelled",
                message = "Media analysis was stopped by user request.",
                possibleCause = "Cancelled before completion.",
                suggestedSolution = "Tap Analyze to start again.",
                canRetry = true
            )
            is UnknownHostException -> AppError(
                category = ErrorCategory.NETWORK,
                technicalCode = "DNS_FAILURE",
                title = "Host Unreachable",
                message = "Could not resolve the media host name.",
                possibleCause = "You may be offline or the domain no longer exists.",
                suggestedSolution = "Check your Wi-Fi or mobile data connection and tap Retry.",
                canRetry = true,
                diagnostics = throwable.message.orEmpty()
            )
            is SocketTimeoutException -> AppError(
                category = ErrorCategory.NETWORK,
                technicalCode = "TIMEOUT",
                title = "Connection Timed Out",
                message = "The media host took too long to respond.",
                possibleCause = "Slow or unstable network connection.",
                suggestedSolution = "Retry when your connection stabilizes.",
                canRetry = true,
                diagnostics = throwable.message.orEmpty()
            )
            else -> AppError(
                category = ErrorCategory.EXTRACTION,
                technicalCode = "EXTRACTION_ERROR",
                title = "Analysis Failed",
                message = throwable.message?.takeIf { it.isNotBlank() }
                    ?: "An unexpected error occurred while inspecting this link.",
                possibleCause = "The source page may be unavailable, private, or changed format.",
                suggestedSolution = "Verify the link opens publicly in a browser and try again.",
                canRetry = true,
                diagnostics = throwable.javaClass.simpleName + ": " + throwable.message.orEmpty()
            )
        }
    }
}
