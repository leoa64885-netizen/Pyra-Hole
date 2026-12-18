package com.example.data.extraction.adapters

import com.example.core.error.AppError
import com.example.core.error.ErrorCategory
import com.example.data.extraction.ExtractionFailureException
import com.example.data.extraction.PlatformExtractorAdapter
import com.example.data.extraction.SafeHttpClient
import com.example.domain.model.CompatibilityLevel
import com.example.domain.model.MediaAnalysisResult
import com.example.domain.model.MediaStreamOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

class DirectMediaExtractor : PlatformExtractorAdapter {
    override val platformId = "direct_media"
    override val displayName = "Direct Media"
    override val supportedDomains = emptyList<String>()
    override val compatibilityLevel = CompatibilityLevel.FULL
    override val compatibilityNote = "Full on-device probing, byte-range resume, and verified saving for direct MP4, WebM, MOV, MKV, MP3, M4A, WAV, AAC, OGG, and FLAC links."

    companion object {
        val SUPPORTED_VIDEO_EXT = setOf("mp4", "webm", "mov", "mkv", "m4v")
        val SUPPORTED_AUDIO_EXT = setOf("mp3", "m4a", "wav", "aac", "ogg", "flac", "opus")
        val ALL_EXT = SUPPORTED_VIDEO_EXT + SUPPORTED_AUDIO_EXT

        fun isDirectMediaUri(uri: URI): Boolean {
            val ext = uri.path.orEmpty().lowercase(Locale.US).substringAfterLast('.', "")
            return ext in ALL_EXT
        }
    }

    override fun canHandle(uri: URI): Boolean = isDirectMediaUri(uri)

    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val finalProbe = probeStream(url, httpClient)
                    ?: throw ExtractionFailureException(
                        AppError(
                            category = ErrorCategory.EXTRACTION,
                            technicalCode = "DIRECT_PROBE_FAILED",
                            title = "Could Not Inspect Media",
                            message = "The direct media URL did not return a playable audio or video stream.",
                            possibleCause = "The link may be expired, require authentication, or point to an HTML webpage.",
                            suggestedSolution = "Verify the link opens a public media file directly and try again.",
                            canRetry = true
                        )
                    )

                MediaAnalysisResult(
                    sourceUrl = url,
                    platformId = platformId,
                    platformName = "Direct Media (${finalProbe.containerFormat.uppercase(Locale.US)})",
                    compatibility = CompatibilityLevel.FULL,
                    title = deriveFileNameTitle(finalProbe.url, finalProbe.containerFormat),
                    creator = runCatching { URI(finalProbe.url).host?.removePrefix("www.") }.getOrNull(),
                    streams = listOf(finalProbe)
                )
            }
        }

    private fun probeStream(url: String, httpClient: SafeHttpClient): MediaStreamOption? {
        // Prefer HEAD; fall back to GET with Range: bytes=0-0 if server rejects HEAD (405/403)
        val headResult = runCatching {
            httpClient.executeSafe(Request.Builder().head(), url).use { resp ->
                if (!resp.isSuccessful) return@use null
                parseResponse(resp.request.url.toString(), resp.header("Content-Type"), resp.header("Content-Length"), resp.header("Accept-Ranges"))
            }
        }.getOrNull()

        if (headResult != null) return headResult

        return runCatching {
            httpClient.executeSafe(Request.Builder().get().header("Range", "bytes=0-0"), url).use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return@use null
                val contentRange = resp.header("Content-Range")
                val totalFromRange = contentRange?.substringAfter('/', "")?.toLongOrNull()
                val contentLen = totalFromRange?.toString() ?: resp.header("Content-Length")
                val supportsRange = resp.code == 206 || resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                parseResponse(
                    finalUrl = resp.request.url.toString(),
                    contentType = resp.header("Content-Type"),
                    contentLength = contentLen,
                    acceptRanges = if (supportsRange) "bytes" else null
                )
            }
        }.getOrNull()
    }

    private fun parseResponse(
        finalUrl: String,
        contentType: String?,
        contentLength: String?,
        acceptRanges: String?
    ): MediaStreamOption? {
        val cleanMime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (cleanMime.startsWith("text/") || cleanMime.contains("html") || cleanMime.contains("json")) {
            return null
        }

        val uriExt = runCatching { URI(finalUrl).path.orEmpty().lowercase(Locale.US).substringAfterLast('.', "") }.getOrDefault("")
        val resolvedExt = when {
            uriExt in ALL_EXT -> uriExt
            cleanMime == "video/mp4" -> "mp4"
            cleanMime == "video/webm" -> "webm"
            cleanMime == "video/quicktime" -> "mov"
            cleanMime == "video/x-matroska" -> "mkv"
            cleanMime == "audio/mpeg" -> "mp3"
            cleanMime == "audio/mp4" || cleanMime == "audio/x-m4a" -> "m4a"
            cleanMime == "audio/wav" || cleanMime == "audio/x-wav" -> "wav"
            cleanMime == "audio/aac" -> "aac"
            cleanMime == "audio/ogg" -> "ogg"
            cleanMime == "audio/flac" -> "flac"
            else -> return null
        }

        val isAudio = resolvedExt in SUPPORTED_AUDIO_EXT || cleanMime.startsWith("audio/")
        val resolvedMime = when {
            cleanMime.startsWith("video/") || cleanMime.startsWith("audio/") -> cleanMime
            resolvedExt == "mp3" -> "audio/mpeg"
            resolvedExt == "m4a" -> "audio/mp4"
            resolvedExt == "wav" -> "audio/wav"
            resolvedExt == "mov" -> "video/quicktime"
            resolvedExt == "mkv" -> "video/x-matroska"
            else -> if (isAudio) "audio/$resolvedExt" else "video/$resolvedExt"
        }

        val size = contentLength?.toLongOrNull()?.takeIf { it > 0L }
        val supportsRanges = acceptRanges?.equals("bytes", ignoreCase = true) == true

        return MediaStreamOption(
            id = "direct_original",
            label = if (isAudio) "Original Audio (${resolvedExt.uppercase(Locale.US)})" else "Original Video (${resolvedExt.uppercase(Locale.US)})",
            qualityTag = "Original",
            resolutionHeight = 0,
            containerFormat = resolvedExt,
            mimeType = resolvedMime,
            fileSizeBytes = size,
            url = finalUrl,
            isAudioOnly = isAudio,
            supportsByteRanges = supportsRanges
        )
    }

    private fun deriveFileNameTitle(url: String, ext: String): String {
        val raw = runCatching {
            val path = URI(url).path.orEmpty().substringAfterLast('/')
            URLDecoder.decode(path, "UTF-8")
        }.getOrDefault("")
        val base = raw.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
        return base.ifBlank { "Direct ${ext.uppercase(Locale.US)} Media" }
    }
}
