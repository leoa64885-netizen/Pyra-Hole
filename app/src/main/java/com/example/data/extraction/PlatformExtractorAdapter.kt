package com.example.data.extraction

import com.example.core.error.AppError
import com.example.core.error.ErrorCategory
import com.example.core.error.LocalDiagnostics
import com.example.core.security.UrlSafetyResult
import com.example.core.security.UrlSecurityValidator
import com.example.domain.model.AdapterStatus
import com.example.domain.model.CompatibilityLevel
import com.example.domain.model.MediaAnalysisResult
import com.example.domain.model.MediaStreamOption
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

interface PlatformExtractorAdapter {
    val platformId: String
    val displayName: String
    val supportedDomains: List<String>
    val compatibilityLevel: CompatibilityLevel
    val compatibilityNote: String

    fun canHandle(uri: URI): Boolean {
        val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: return false
        return supportedDomains.any { domain -> host == domain || host.endsWith(".$domain") }
    }

    fun status(): AdapterStatus = AdapterStatus(
        platformId = platformId,
        displayName = displayName,
        domains = supportedDomains,
        level = compatibilityLevel,
        note = compatibilityNote
    )

    suspend fun analyze(
        url: String,
        httpClient: SafeHttpClient
    ): Result<MediaAnalysisResult>
}

class ExtractionFailureException(val appError: AppError) : Exception(appError.message)

/**
 * Shared OkHttp wrapper that enforces URL safety and SSRF checks on the initial request
 * and every redirect hop, prevents leaking credentials, and supports cancellation.
 */
class SafeHttpClient {

    companion object {
        private const val MAX_HTML_BYTES = 1_500_000L
        private const val MAX_REDIRECTS = 6
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }

    val rawClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    @Volatile
    private var activeCall: Call? = null

    fun cancelActive() {
        activeCall?.cancel()
    }

    fun executeSafe(requestBuilder: Request.Builder, url: String, allowHttp: Boolean = true): Response {
        var currentUrl = url
        var redirects = 0

        while (true) {
            when (val safety = UrlSecurityValidator.validateWithDns(currentUrl, allowHttp = allowHttp)) {
                is UrlSafetyResult.Unsafe -> {
                    throw ExtractionFailureException(
                        AppError(
                            category = ErrorCategory.SECURITY,
                            technicalCode = safety.code,
                            title = "Blocked Unsafe Link",
                            message = safety.reason,
                            possibleCause = "The link or redirect targets a disallowed scheme or private network address.",
                            suggestedSolution = "Use a public HTTPS media URL.",
                            canRetry = false
                        )
                    )
                }
                is UrlSafetyResult.Safe -> {
                    currentUrl = safety.normalizedUrl
                }
            }

            val req = requestBuilder
                .url(currentUrl)
                .header("User-Agent", USER_AGENT)
                .build()

            val call = rawClient.newCall(req)
            activeCall = call
            val response = try {
                call.execute()
            } finally {
                if (activeCall === call) activeCall = null
            }

            if (response.code in listOf(301, 302, 303, 307, 308)) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank() || redirects >= MAX_REDIRECTS) {
                    throw IOException("Too many redirects or invalid redirect target.")
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
                redirects++
                continue
            }
            return response
        }
    }

    fun fetchJson(url: String): JSONObject? {
        return runCatching {
            executeSafe(Request.Builder().get().header("Accept", "application/json"), url).use { resp ->
                if (!resp.isSuccessful) {
                    LocalDiagnostics.warn("SafeHttp", "JSON fetch HTTP ${resp.code} for host ${URI(url).host}")
                    return null
                }
                val body = resp.body?.string()?.take(MAX_HTML_BYTES.toInt()) ?: return null
                JSONObject(body)
            }
        }.onFailure { err ->
            LocalDiagnostics.warn("SafeHttp", "JSON fetch failed: ${err.message}")
        }.getOrNull()
    }

    fun fetchJsonArrayOrObject(url: String): String? {
        return runCatching {
            executeSafe(Request.Builder().get().header("Accept", "application/json"), url).use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()?.take(MAX_HTML_BYTES.toInt())
            }
        }.getOrNull()
    }

    fun fetchHtml(url: String): Pair<String, String>? {
        return runCatching {
            executeSafe(Request.Builder().get().header("Accept", "text/html,application/xhtml+xml"), url).use { resp ->
                if (!resp.isSuccessful) return null
                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (ct.isNotEmpty() && !ct.contains("html") && !ct.contains("xml") && !ct.contains("text")) {
                    return null
                }
                val body = resp.body?.source()?.let { source ->
                    source.request(MAX_HTML_BYTES)
                    val buffer = source.buffer.clone()
                    val size = minOf(buffer.size, MAX_HTML_BYTES)
                    buffer.readUtf8(size)
                }.orEmpty()
                resp.request.url.toString() to body
            }
        }.getOrNull()
    }
}

data class OpenGraphMetadata(
    val title: String? = null,
    val description: String? = null,
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val videoMimeType: String? = null,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val siteName: String? = null,
    val creator: String? = null
)

object HtmlMetadataParser {
    private val metaTagPattern = Pattern.compile("<meta\\s+[^>]*>", Pattern.CASE_INSENSITIVE)
    private val attrPattern = Pattern.compile(
        "([a-zA-Z0-9:_-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')",
        Pattern.CASE_INSENSITIVE
    )
    private val titleTagPattern = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE or Pattern.DOTALL)

    fun parseOpenGraph(html: String, baseUrl: String): OpenGraphMetadata {
        val props = mutableMapOf<String, String>()
        val matcher = metaTagPattern.matcher(html)
        while (matcher.find()) {
            val tag = matcher.group() ?: continue
            var key: String? = null
            var content: String? = null
            val attrMatcher = attrPattern.matcher(tag)
            while (attrMatcher.find()) {
                val name = attrMatcher.group(1)?.lowercase(Locale.US) ?: continue
                val value = attrMatcher.group(2) ?: attrMatcher.group(3) ?: ""
                if (name == "property" || name == "name") {
                    key = value.lowercase(Locale.US)
                } else if (name == "content") {
                    content = decodeHtmlEntities(value).trim()
                }
            }
            if (!key.isNullOrBlank() && !content.isNullOrBlank() && !props.containsKey(key)) {
                props[key] = content
            }
        }

        val fallbackTitle = titleTagPattern.matcher(html).let { tm ->
            if (tm.find()) decodeHtmlEntities(tm.group(1).orEmpty()).trim().takeIf { it.isNotBlank() } else null
        }

        val rawVideo = props["og:video:secure_url"] ?: props["og:video:url"] ?: props["og:video"]
            ?: props["twitter:player:stream"]
        val resolvedVideo = rawVideo?.let { resolveSafeUrl(baseUrl, it) }
        val resolvedImage = (props["og:image:secure_url"] ?: props["og:image"] ?: props["twitter:image"])
            ?.let { resolveSafeUrl(baseUrl, it) }

        return OpenGraphMetadata(
            title = props["og:title"] ?: props["twitter:title"] ?: fallbackTitle,
            description = props["og:description"] ?: props["description"],
            imageUrl = resolvedImage,
            videoUrl = resolvedVideo,
            videoMimeType = props["og:video:type"],
            videoWidth = props["og:video:width"]?.toIntOrNull(),
            videoHeight = props["og:video:height"]?.toIntOrNull(),
            siteName = props["og:site_name"],
            creator = props["author"] ?: props["twitter:creator"]
        )
    }

    fun resolveSafeUrl(baseUrl: String, candidate: String): String? {
        return runCatching {
            val resolved = URI(baseUrl).resolve(candidate.trim()).toString()
            if (UrlSecurityValidator.validateSyntaxAndHost(resolved) is UrlSafetyResult.Safe) resolved else null
        }.getOrNull()
    }

    fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("&#x([0-9a-fA-F]+);")) { match ->
                match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
            }
            .replace(Regex("&#([0-9]+);")) { match ->
                match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
            }
    }

    fun buildDirectStreamIfMediaUrl(
        id: String,
        url: String,
        mimeHint: String?,
        width: Int? = null,
        height: Int? = null
    ): MediaStreamOption? {
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        val ext = path.substringAfterLast('.', "")
        val allowedVideo = setOf("mp4", "webm", "mov", "mkv", "m4v")
        val allowedAudio = setOf("mp3", "m4a", "wav", "aac", "ogg", "flac")
        val mime = mimeHint?.lowercase(Locale.US).orEmpty()

        val resolvedExt = when {
            ext in allowedVideo || ext in allowedAudio -> ext
            mime.startsWith("video/mp4") -> "mp4"
            mime.startsWith("video/webm") -> "webm"
            mime.startsWith("audio/mpeg") -> "mp3"
            mime.startsWith("audio/mp4") -> "m4a"
            mime.startsWith("audio/wav") -> "wav"
            else -> return null
        }
        val isAudio = resolvedExt in allowedAudio
        val resolvedMime = when {
            mime.startsWith("video/") || mime.startsWith("audio/") -> mime.substringBefore(';').trim()
            resolvedExt == "mp3" -> "audio/mpeg"
            resolvedExt == "m4a" -> "audio/mp4"
            resolvedExt == "wav" -> "audio/wav"
            else -> if (isAudio) "audio/$resolvedExt" else "video/$resolvedExt"
        }
        val resHeight = height ?: 0
        val qualityTag = when {
            isAudio -> "Original Audio"
            resHeight > 0 -> "${resHeight}p"
            else -> "Original"
        }
        return MediaStreamOption(
            id = id,
            label = if (isAudio) "Original Audio (${resolvedExt.uppercase(Locale.US)})" else "$qualityTag (${resolvedExt.uppercase(Locale.US)})",
            qualityTag = qualityTag,
            resolutionHeight = resHeight,
            width = width,
            height = height,
            containerFormat = resolvedExt,
            mimeType = resolvedMime,
            url = url,
            isAudioOnly = isAudio
        )
    }
}
