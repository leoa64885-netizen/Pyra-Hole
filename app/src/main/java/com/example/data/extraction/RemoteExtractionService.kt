package com.example.data.extraction

import com.example.data.detector.PlatformDetector
import com.example.data.detector.UrlValidationResult
import com.example.data.preferences.VideoQualityOption
import com.example.domain.model.BackendFormatOption
import com.example.domain.model.BackendHealthStatus
import com.example.domain.model.ExtractedMedia
import com.example.domain.model.ExtractionError
import com.example.domain.model.ExtractionErrorType
import com.example.domain.model.ExtractionProgress
import com.example.domain.model.ExtractionRequest
import com.example.domain.model.ExtractionStage
import com.example.domain.model.MediaPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.UUID
import java.util.concurrent.TimeUnit

class ExtractionException(val error: ExtractionError) : Exception(error.message)

internal class QualityUnavailableException(
    val payload: RemoteExtractionService.AnalyzedMediaPayload,
    val requestedQuality: VideoQualityOption
) : Exception("${requestedQuality.label} is not available for ${payload.title}")

class RemoteExtractionService(
    private val backendUrlProvider: suspend () -> String,
    private val client: OkHttpClient = defaultOkHttpClient()
) : ExtractionService {

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    internal data class AnalyzedMediaPayload(
        val sourceUrl: String,
        val title: String,
        val thumbnailUrl: String?,
        val platformName: String,
        val durationSeconds: Long,
        val mimeType: String,
        val fileExtension: String,
        val fileSizeBytes: Long?,
        val availableQualities: List<String>,
        val formats: List<BackendFormatOption>,
        val defaultDownloadableUrl: String
    )

    private val _progress = MutableStateFlow(
        ExtractionProgress(
            stage = ExtractionStage.DETECTING_URL,
            progressFraction = 0f,
            statusText = "Ready"
        )
    )

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var cancelled: Boolean = false

    @Volatile
    private var lastAnalyzedPayload: AnalyzedMediaPayload? = null

    override suspend fun checkHealth(rawBaseUrl: String): Result<BackendHealthStatus> =
        withContext(Dispatchers.IO) {
            val baseUrl = BackendConfig.normalizeBackendUrl(rawBaseUrl)
                ?: return@withContext Result.failure(
                    ExtractionException(
                        ExtractionError(
                            type = ExtractionErrorType.INVALID_URL,
                            title = "Invalid Server Address",
                            message = "Enter a valid IP or URL such as 192.168.1.25 or http://192.168.1.25:8765.",
                            actionHint = "Check the laptop IP address printed by start-server.bat.",
                            canRetry = false
                        )
                    )
                )

            val healthClient = client.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()

            val req = Request.Builder()
                .url("$baseUrl/health")
                .get()
                .build()

            runCatching {
                healthClient.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val jsonErr = runCatching { JSONObject(bodyStr).optString("error") }.getOrNull()
                        throw ExtractionException(
                            ExtractionError(
                                type = ExtractionErrorType.BACKEND_UNAVAILABLE,
                                title = "Server Returned ${resp.code}",
                                message = jsonErr?.takeIf { it.isNotBlank() }
                                    ?: "Health check failed with HTTP ${resp.code}.",
                                actionHint = "Verify PYRA HOLE backend is running and LAN-only rules permit this device."
                            )
                        )
                    }
                    val json = JSONObject(bodyStr)
                    val ok = json.optBoolean("ok", false)
                    if (!ok) {
                        throw ExtractionException(
                            ExtractionError(
                                type = ExtractionErrorType.BACKEND_UNAVAILABLE,
                                title = "Server Unhealthy",
                                message = json.optString("error", "Backend reported an unhealthy state."),
                                actionHint = "Check the Python server console window on your laptop."
                            )
                        )
                    }
                    val ytDlp = json.optBoolean("yt_dlp_available", false)
                    val ffmpeg = json.optBoolean("ffmpeg_available", false)
                    val version = json.optString("version", "1.0.0")
                    val ytVer = json.optString("yt_dlp_version", "")
                    val serverName = json.optString("app", "Pyra Hole Backend")
                    BackendHealthStatus(
                        isReachable = true,
                        baseUrl = baseUrl,
                        serverName = serverName,
                        version = version,
                        ytDlpAvailable = ytDlp,
                        ytDlpVersion = ytVer,
                        ffmpegAvailable = ffmpeg,
                        message = buildString {
                            append("Connected to $serverName v$version")
                            if (ytDlp) append(" · yt-dlp ready") else append(" · yt-dlp missing")
                            if (ffmpeg) append(" · FFmpeg ready") else append(" · FFmpeg missing")
                        }
                    )
                }
            }.recoverCatching { throwable ->
                throw ExtractionException(handleExtractionError(throwable))
            }
        }

    override suspend fun submitUrl(request: ExtractionRequest): Result<ExtractionRequest> {
        cancelled = false
        lastAnalyzedPayload = null
        _progress.value = ExtractionProgress(
            stage = ExtractionStage.DETECTING_URL,
            progressFraction = ExtractionStage.DETECTING_URL.baseProgress,
            statusText = "Validating URL..."
        )
        ensureNotCancelled()

        return when (val validation = PlatformDetector.validateAndNormalizeUrl(request.normalizedUrl)) {
            is UrlValidationResult.Valid -> Result.success(
                request.copy(normalizedUrl = validation.normalizedUrl)
            )
            is UrlValidationResult.Invalid -> Result.failure(
                ExtractionException(
                    ExtractionError(
                        type = ExtractionErrorType.INVALID_URL,
                        title = "Invalid Media Link",
                        message = validation.reason,
                        actionHint = "Copy a valid http:// or https:// video link and try again.",
                        canRetry = false
                    )
                )
            )
        }
    }

    override fun detectPlatform(url: String): MediaPlatform {
        return PlatformDetector.detectPlatform(url)
    }

    override suspend fun analyzeUrl(url: String): Result<MediaPlatform> = withContext(Dispatchers.IO) {
        ensureNotCancelled()
        val platform = detectPlatform(url)
        _progress.value = ExtractionProgress(
            stage = ExtractionStage.IDENTIFYING_PLATFORM,
            progressFraction = ExtractionStage.IDENTIFYING_PLATFORM.baseProgress,
            statusText = "Identified ${platform.displayName}",
            platformName = platform.displayName
        )

        if (!platform.isSupported) {
            return@withContext Result.failure(
                ExtractionException(
                    ExtractionError(
                        type = ExtractionErrorType.UNSUPPORTED_PLATFORM,
                        title = "Unsupported Source",
                        message = "Could not recognize a supported media host for this link.",
                        actionHint = "Copy a link from a supported public platform and try again.",
                        canRetry = false
                    )
                )
            )
        }

        val configuredRaw = backendUrlProvider().trim()
        val baseUrl = BackendConfig.normalizeBackendUrl(configuredRaw)
            ?: return@withContext Result.failure(
                ExtractionException(
                    ExtractionError(
                        type = ExtractionErrorType.BACKEND_UNAVAILABLE,
                        title = "Backend Server Not Configured",
                        message = "No Python backend server URL is configured in Settings.",
                        actionHint = "Open Settings → Backend Server, enter your laptop's Wi-Fi IP (e.g. 192.168.1.42:8765), and tap Save & Test.",
                        canRetry = false
                    )
                )
            )

        _progress.value = ExtractionProgress(
            stage = ExtractionStage.ANALYZING_MEDIA,
            progressFraction = ExtractionStage.ANALYZING_MEDIA.baseProgress,
            statusText = "Analyzing media on Pyra Hole server...",
            platformName = platform.displayName,
            isIndeterminate = true
        )

        val encodedUrl = URLEncoder.encode(url, "UTF-8")
        val req = Request.Builder()
            .url("$baseUrl/api/analyze?url=$encodedUrl")
            .get()
            .build()

        val call = client.newCall(req)
        activeCall = call

        try {
            call.execute().use { response ->
                ensureNotCancelled()
                val bodyStr = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(bodyStr) }.getOrNull()

                if (!response.isSuccessful || json == null || !json.optBoolean("ok", false)) {
                    val errorCode = json?.optString("error_code").orEmpty()
                    val errorMessage = json?.optString("error")
                        ?.takeIf { it.isNotBlank() }
                        ?: "Backend server returned HTTP ${response.code}."
                    return@withContext Result.failure(
                        ExtractionException(mapBackendError(response.code, errorCode, errorMessage))
                    )
                }

                val payload = parseAnalyzePayload(url, baseUrl, platform, json)
                lastAnalyzedPayload = payload

                val resolvedPlatform = platform.copy(
                    displayName = payload.platformName.ifBlank { platform.displayName }
                )
                Result.success(resolvedPlatform)
            }
        } catch (t: Throwable) {
            Result.failure(ExtractionException(handleExtractionError(t)))
        } finally {
            activeCall = null
        }
    }

    override suspend fun extractMedia(request: ExtractionRequest): Result<ExtractedMedia> =
        withContext(Dispatchers.IO) {
            ensureNotCancelled()
            val payload = lastAnalyzedPayload?.takeIf { it.sourceUrl == request.normalizedUrl }
                ?: return@withContext Result.failure(
                    ExtractionException(
                        ExtractionError(
                            type = ExtractionErrorType.BACKEND_UNAVAILABLE,
                            title = "Analysis Missing",
                            message = "Could not retrieve analyzed formats for this media URL.",
                            actionHint = "Tap Retry to analyze the link again."
                        )
                    )
                )

            val isSingleUnboundedStream = payload.formats.size == 1 &&
                payload.formats[0].quality.lowercase() in setOf("original", "best")

            val chosenFormat = if (isSingleUnboundedStream) {
                payload.formats[0]
            } else {
                findExactGenuineFormat(payload.formats, request.preferredQuality)
                    ?: return@withContext Result.failure(
                        QualityUnavailableException(payload, request.preferredQuality)
                    )
            }

            Result.success(buildExtractedMedia(request, payload, chosenFormat))
        }

    internal fun buildExtractedMedia(
        request: ExtractionRequest,
        payload: AnalyzedMediaPayload,
        chosenFormat: BackendFormatOption?
    ): ExtractedMedia {
        val selectedQuality = chosenFormat?.quality ?: payload.availableQualities.firstOrNull() ?: "best"
        val rawStreamUrl = chosenFormat?.downloadableUrl ?: payload.defaultDownloadableUrl
        val encodedTitle = URLEncoder.encode(payload.title, "UTF-8")
        val finalStreamUrl = if (rawStreamUrl.contains("?")) {
            "$rawStreamUrl&title=$encodedTitle"
        } else {
            "$rawStreamUrl?title=$encodedTitle"
        }

        val resolvedPlatform = detectPlatform(request.normalizedUrl).copy(
            displayName = payload.platformName
        )

        _progress.value = ExtractionProgress(
            stage = ExtractionStage.PREPARING_DOWNLOAD,
            progressFraction = ExtractionStage.PREPARING_DOWNLOAD.baseProgress,
            statusText = "Preparing $selectedQuality stream...",
            platformName = resolvedPlatform.displayName,
            mediaTitle = payload.title
        )

        return ExtractedMedia(
            id = UUID.randomUUID().toString(),
            sourceUrl = request.normalizedUrl,
            title = payload.title,
            platform = resolvedPlatform,
            downloadableUrl = finalStreamUrl,
            mimeType = chosenFormat?.mimeType ?: payload.mimeType,
            fileExtension = chosenFormat?.fileExtension ?: payload.fileExtension,
            estimatedSizeBytes = chosenFormat?.fileSizeBytes ?: payload.fileSizeBytes,
            thumbnailUrl = payload.thumbnailUrl,
            durationSeconds = payload.durationSeconds,
            selectedQuality = selectedQuality,
            availableQualities = payload.availableQualities
        )
    }

    override fun observeProgress(): Flow<ExtractionProgress> = _progress.asStateFlow()

    override fun handleExtractionError(throwable: Throwable): ExtractionError {
        if (throwable is ExtractionException) return throwable.error
        if (throwable is CancellationException || cancelled) {
            return ExtractionError(
                type = ExtractionErrorType.CANCELLED,
                title = "Extraction Cancelled",
                message = "The media extraction process was cancelled.",
                actionHint = "Tap Retry or return Home to submit another link.",
                canRetry = true
            )
        }
        return when (throwable) {
            is ConnectException -> ExtractionError(
                type = ExtractionErrorType.BACKEND_UNAVAILABLE,
                title = "Cannot Reach Backend Server",
                message = "Connection refused by your backend server. Ensure start-server.bat is running and both devices are on the same Wi-Fi.",
                actionHint = "Verify your laptop's IP and port 8765 in Settings → Backend Server."
            )
            is UnknownHostException -> ExtractionError(
                type = ExtractionErrorType.NETWORK_FAILURE,
                title = "Backend Host Unreachable",
                message = "Could not resolve the configured backend server address.",
                actionHint = "Check your Wi-Fi connection and verify the server IP in Settings."
            )
            is SocketTimeoutException -> ExtractionError(
                type = ExtractionErrorType.NETWORK_FAILURE,
                title = "Server Timed Out",
                message = "The backend server took too long to respond while analyzing the media.",
                actionHint = "Confirm your laptop has internet access and tap Retry."
            )
            is UnknownServiceException -> ExtractionError(
                type = ExtractionErrorType.NETWORK_FAILURE,
                title = "HTTP Connection Blocked",
                message = "Cleartext HTTP connections are disabled in release builds. Use a debug build on local Wi-Fi or configure an HTTPS backend URL.",
                actionHint = "Enter an https:// backend URL in Settings or install the debug build for LAN HTTP.",
                canRetry = false
            )
            is IOException -> ExtractionError(
                type = ExtractionErrorType.NETWORK_FAILURE,
                title = "Network Error",
                message = throwable.message?.takeIf { it.isNotBlank() }
                    ?: "Communication with the backend server was interrupted.",
                actionHint = "Check your Wi-Fi connection and tap Retry."
            )
            else -> ExtractionError(
                type = ExtractionErrorType.UNKNOWN,
                title = "Extraction Failed",
                message = throwable.message?.takeIf { it.isNotBlank() }
                    ?: "An unexpected error occurred while processing this link.",
                actionHint = "Verify the link is public and try again."
            )
        }
    }

    override fun cancelCurrentExtraction() {
        cancelled = true
        activeCall?.cancel()
    }

    private fun ensureNotCancelled() {
        if (cancelled) {
            throw CancellationException("Extraction cancelled by user")
        }
    }

    internal fun parseAnalyzePayload(
        sourceUrl: String,
        baseUrl: String,
        fallbackPlatform: MediaPlatform,
        json: JSONObject
    ): AnalyzedMediaPayload {
        val title = json.optString("title", "").trim().ifBlank { "Pyra Hole Video" }
        val thumbnailUrl = json.optString("thumbnailUrl", "").trim().takeIf { it.isNotBlank() }
        val platformName = json.optString("platform", "").trim()
            .ifBlank { fallbackPlatform.displayName }
        val durationSeconds = json.optLong("durationSeconds", 0L).coerceAtLeast(0L)
        val fileExtension = json.optString("fileExtension", "").trim()
            .ifBlank { "mp4" }
        val mimeType = json.optString("mimeType", "").trim()
            .ifBlank { if (fileExtension == "mp3") "audio/mpeg" else "video/$fileExtension" }
        val fileSizeBytes = if (json.has("fileSizeBytes") && !json.isNull("fileSizeBytes")) {
            json.optLong("fileSizeBytes").takeIf { it > 0L }
        } else {
            null
        }

        val formatsJson = json.optJSONArray("formats")
        val formats = mutableListOf<BackendFormatOption>()
        if (formatsJson != null) {
            for (i in 0 until formatsJson.length()) {
                val item = formatsJson.optJSONObject(i) ?: continue
                val q = item.optString("quality", "").trim()
                if (q.isBlank()) continue
                val resNum = item.optInt(
                    "tierResolution",
                    q.filter { it.isDigit() }.toIntOrNull() ?: 0
                )
                val rawFmtUrl = item.optString("downloadableUrl", "").trim()
                    .ifBlank {
                        "$baseUrl/api/stream?url=${URLEncoder.encode(sourceUrl, "UTF-8")}&quality=${URLEncoder.encode(q, "UTF-8")}"
                    }
                val fmtStreamUrl = sanitizeClientUrl(rawFmtUrl, baseUrl)
                val fmtExt = item.optString("fileExtension", "").trim().ifBlank { fileExtension }
                val fmtMime = item.optString("mimeType", "").trim().ifBlank { mimeType }
                val fmtSize = if (item.has("fileSizeBytes") && !item.isNull("fileSizeBytes")) {
                    item.optLong("fileSizeBytes").takeIf { it > 0L }
                } else {
                    null
                }
                formats.add(
                    BackendFormatOption(
                        quality = q,
                        label = item.optString("label", "").trim().ifBlank { q },
                        resolutionNum = resNum,
                        mimeType = fmtMime,
                        fileExtension = fmtExt,
                        fileSizeBytes = fmtSize,
                        downloadableUrl = fmtStreamUrl
                    )
                )
            }
        }

        val availableQualities = mutableListOf<String>()
        val qualitiesJson = json.optJSONArray("availableQualities")
        if (qualitiesJson != null) {
            for (i in 0 until qualitiesJson.length()) {
                qualitiesJson.optString(i).trim().takeIf { it.isNotBlank() }?.let(availableQualities::add)
            }
        }
        if (availableQualities.isEmpty()) {
            availableQualities.addAll(formats.map { it.quality })
        }

        val rawDefaultUrl = json.optString("downloadableUrl", "").trim()
            .ifBlank { formats.firstOrNull()?.downloadableUrl.orEmpty() }
        if (formats.isEmpty() || rawDefaultUrl.isBlank()) {
            throw ExtractionException(
                ExtractionError(
                    type = ExtractionErrorType.INVALID_MEDIA_TYPE,
                    title = "No Playable Formats Found",
                    message = "The backend could not identify genuine downloadable formats for this link.",
                    actionHint = "Verify the link points to a public, non-DRM video and tap Retry."
                )
            )
        }
        val defaultDownloadableUrl = sanitizeClientUrl(rawDefaultUrl, baseUrl)

        return AnalyzedMediaPayload(
            sourceUrl = sourceUrl,
            title = title,
            thumbnailUrl = thumbnailUrl,
            platformName = platformName,
            durationSeconds = durationSeconds,
            mimeType = mimeType,
            fileExtension = fileExtension,
            fileSizeBytes = fileSizeBytes,
            availableQualities = availableQualities,
            formats = formats,
            defaultDownloadableUrl = defaultDownloadableUrl
        )
    }

    internal fun findExactGenuineFormat(
        formats: List<BackendFormatOption>,
        preferred: VideoQualityOption
    ): BackendFormatOption? {
        return formats.firstOrNull { it.quality.equals(preferred.apiValue, ignoreCase = true) }
    }

    internal fun selectBestGenuineFormat(
        formats: List<BackendFormatOption>,
        preferred: VideoQualityOption
    ): BackendFormatOption? {
        if (formats.isEmpty()) return null
        findExactGenuineFormat(formats, preferred)?.let { return it }

        val capped = formats
            .filter { it.resolutionNum in 1..preferred.resolutionNum }
            .maxByOrNull { it.resolutionNum }
        if (capped != null) return capped

        return formats.minByOrNull {
            if (it.resolutionNum > 0) kotlin.math.abs(it.resolutionNum - preferred.resolutionNum) else Int.MAX_VALUE
        } ?: formats.first()
    }

    private fun sanitizeClientUrl(candidateUrl: String, reachableBaseUrl: String): String {
        val parsed = runCatching { URI(candidateUrl) }.getOrNull() ?: return candidateUrl
        if (parsed.host == "0.0.0.0") {
            val baseUri = runCatching { URI(reachableBaseUrl) }.getOrNull() ?: return candidateUrl
            val portPart = if (baseUri.port > 0) ":${baseUri.port}" else ""
            val queryPart = parsed.rawQuery?.let { "?$it" }.orEmpty()
            return "${baseUri.scheme}://${baseUri.host}$portPart${parsed.rawPath.orEmpty()}$queryPart"
        }
        return candidateUrl
    }

    private fun mapBackendError(httpCode: Int, errorCode: String, message: String): ExtractionError {
        return when (errorCode) {
            "DRM_PROTECTED" -> ExtractionError(
                type = ExtractionErrorType.UNSUPPORTED_PLATFORM,
                title = "DRM-Protected Content",
                message = message,
                actionHint = "Only non-DRM, public media that you have permission to download is supported.",
                canRetry = false
            )
            "UNSUPPORTED_PLATFORM" -> ExtractionError(
                type = ExtractionErrorType.UNSUPPORTED_PLATFORM,
                title = "Unsupported Media Link",
                message = message,
                actionHint = "Copy a link from YouTube, Instagram, TikTok, Facebook, X, or another supported site.",
                canRetry = false
            )
            "INVALID_URL" -> ExtractionError(
                type = ExtractionErrorType.INVALID_URL,
                title = "Invalid Link",
                message = message,
                actionHint = "Verify the URL starts with http:// or https:// and is publicly reachable.",
                canRetry = false
            )
            "ACCESS_RESTRICTED" -> ExtractionError(
                type = ExtractionErrorType.UNSUPPORTED_PLATFORM,
                title = "Access Restricted",
                message = message,
                actionHint = "This media is private, age-gated, or requires authorization.",
                canRetry = false
            )
            "MEDIA_NOT_FOUND" -> ExtractionError(
                type = ExtractionErrorType.INVALID_URL,
                title = "Video Unavailable",
                message = message,
                actionHint = "Check that the video link has not been deleted or made private.",
                canRetry = false
            )
            "FORBIDDEN_CLIENT" -> ExtractionError(
                type = ExtractionErrorType.BACKEND_UNAVAILABLE,
                title = "Backend Access Denied",
                message = message,
                actionHint = "Connect both your phone and Windows laptop to the same Wi-Fi network.",
                canRetry = true
            )
            "ANALYZE_TIMEOUT", "DOWNLOAD_TIMEOUT" -> ExtractionError(
                type = ExtractionErrorType.NETWORK_FAILURE,
                title = "Backend Timed Out",
                message = message,
                actionHint = "Check your laptop's internet speed and tap Retry."
            )
            else -> ExtractionError(
                type = if (httpCode >= 500) ExtractionErrorType.BACKEND_UNAVAILABLE else ExtractionErrorType.UNKNOWN,
                title = "Backend Extraction Failed",
                message = message,
                actionHint = "Verify yt-dlp and FFmpeg on the backend server and tap Retry."
            )
        }
    }
}
