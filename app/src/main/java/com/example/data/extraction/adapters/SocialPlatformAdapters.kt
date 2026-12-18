package com.example.data.extraction.adapters

import com.example.data.extraction.HtmlMetadataParser
import com.example.data.extraction.PlatformExtractorAdapter
import com.example.data.extraction.SafeHttpClient
import com.example.domain.model.CompatibilityLevel
import com.example.domain.model.MediaAnalysisResult
import com.example.domain.model.MediaStreamOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

private fun encode(url: String): String = URLEncoder.encode(url, "UTF-8")

/**
 * 1. Reddit Adapter — parses public Reddit .json post payloads for genuine video/audio streams.
 */
class RedditExtractor : PlatformExtractorAdapter {
    override val platformId = "reddit"
    override val displayName = "Reddit"
    override val supportedDomains = listOf("reddit.com", "redd.it")
    override val compatibilityLevel = CompatibilityLevel.PARTIAL
    override val compatibilityNote = "Extracts public Reddit video posts and real metadata via Reddit's public JSON endpoint. Audio/video tracks may be separate on DASH streams."

    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanUrl = url.substringBefore('?').trimEnd('/')
                val jsonUrl = if (cleanUrl.endsWith(".json")) cleanUrl else "$cleanUrl.json"
                val raw = httpClient.fetchJsonArrayOrObject(jsonUrl)
                val postData = raw?.let {
                    runCatching {
                        JSONArray(it).getJSONObject(0)
                            .getJSONObject("data")
                            .getJSONArray("children")
                            .getJSONObject(0)
                            .getJSONObject("data")
                    }.getOrNull()
                }

                if (postData != null) {
                    val title = postData.optString("title").ifBlank { "Reddit Post" }
                    val author = postData.optString("author").takeIf { it.isNotBlank() }?.let { "u/$it" }
                    val thumb = postData.optString("thumbnail").takeIf { it.startsWith("https://") }
                    val streams = mutableListOf<MediaStreamOption>()
                    var durationSec: Long? = null

                    val redditVideo = postData.optJSONObject("secure_media")?.optJSONObject("reddit_video")
                        ?: postData.optJSONObject("media")?.optJSONObject("reddit_video")
                        ?: postData.optJSONArray("crosspost_parent_list")?.optJSONObject(0)
                            ?.optJSONObject("secure_media")?.optJSONObject("reddit_video")

                    if (redditVideo != null) {
                        val fallbackUrl = HtmlMetadataParser.decodeHtmlEntities(redditVideo.optString("fallback_url"))
                        val width = redditVideo.optInt("width", 0).takeIf { it > 0 }
                        val height = redditVideo.optInt("height", 0).takeIf { it > 0 }
                        durationSec = redditVideo.optLong("duration", 0L).takeIf { it > 0L }
                        val hasAudioFlag = redditVideo.optBoolean("has_audio", true)
                        if (fallbackUrl.startsWith("https://")) {
                            val qualityTag = if (height != null) "${height}p" else "Original"
                            val audioCandidate = if (hasAudioFlag) {
                                fallbackUrl.substringBefore("DASH_") + "DASH_AUDIO_128.mp4"
                            } else null
                            streams.add(
                                MediaStreamOption(
                                    id = "reddit_$qualityTag",
                                    label = "$qualityTag MP4${if (hasAudioFlag) " (separate audio track)" else " (video only)"}",
                                    qualityTag = qualityTag,
                                    resolutionHeight = height ?: 0,
                                    width = width,
                                    height = height,
                                    containerFormat = "mp4",
                                    mimeType = "video/mp4",
                                    url = fallbackUrl,
                                    isVideoOnly = hasAudioFlag,
                                    supportsByteRanges = true,
                                    companionAudioUrl = audioCandidate
                                )
                            )
                        }
                    }

                    val directOverride = postData.optString("url_overridden_by_dest")
                    if (streams.isEmpty() && directOverride.startsWith("https://")) {
                        HtmlMetadataParser.buildDirectStreamIfMediaUrl("reddit_direct", directOverride, null)?.let(streams::add)
                    }

                    return@runCatching MediaAnalysisResult(
                        sourceUrl = url,
                        platformId = platformId,
                        platformName = displayName,
                        compatibility = if (streams.isNotEmpty()) CompatibilityLevel.FULL else CompatibilityLevel.METADATA_ONLY,
                        title = title,
                        creator = author,
                        thumbnailUrl = thumb,
                        durationSeconds = durationSec,
                        streams = streams,
                        limitationNotice = if (streams.isEmpty()) {
                            "No public downloadable video stream was exposed by this Reddit post."
                        } else null
                    )
                }

                // Fallback to OpenGraph metadata
                openGraphFallback(url, platformId, displayName, httpClient)
            }
        }
}

/**
 * 2. Vimeo Adapter — uses public oEmbed and attempts public unauthenticated player config for progressive MP4 streams.
 */
class VimeoExtractor : PlatformExtractorAdapter {
    override val platformId = "vimeo"
    override val displayName = "Vimeo"
    override val supportedDomains = listOf("vimeo.com", "player.vimeo.com")
    override val compatibilityLevel = CompatibilityLevel.PARTIAL
    override val compatibilityNote = "Retrieves real metadata via Vimeo oEmbed and discovers public progressive MP4 streams when exposed without login or DRM."

    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val oembed = httpClient.fetchJson("https://vimeo.com/api/oembed.json?url=${encode(url)}")
                val title = oembed?.optString("title")?.takeIf { it.isNotBlank() } ?: "Vimeo Video"
                val creator = oembed?.optString("author_name")?.takeIf { it.isNotBlank() }
                val thumb = oembed?.optString("thumbnail_url")?.takeIf { it.startsWith("https://") }
                val duration = oembed?.optLong("duration", 0L)?.takeIf { it > 0L }
                val videoId = oembed?.optString("video_id")?.takeIf { it.isNotBlank() }
                    ?: Regex("vimeo\\.com/(?:video/)?(\\d+)").find(url)?.groupValues?.getOrNull(1)

                val streams = mutableListOf<MediaStreamOption>()
                if (!videoId.isNullOrBlank()) {
                    val config = httpClient.fetchJson("https://player.vimeo.com/video/$videoId/config")
                    val progressive = config?.optJSONObject("request")?.optJSONObject("files")?.optJSONArray("progressive")
                    if (progressive != null) {
                        for (i in 0 until progressive.length()) {
                            val item = progressive.optJSONObject(i) ?: continue
                            val streamUrl = item.optString("url")
                            if (!streamUrl.startsWith("https://")) continue
                            val height = item.optInt("height", 0)
                            val width = item.optInt("width", 0).takeIf { it > 0 }
                            val fps = item.optInt("fps", 0).takeIf { it > 0 }
                            val qualityTag = item.optString("quality").ifBlank { if (height > 0) "${height}p" else "Original" }
                            streams.add(
                                MediaStreamOption(
                                    id = "vimeo_$qualityTag",
                                    label = "$qualityTag MP4${fps?.let { " · ${it}fps" }.orEmpty()}",
                                    qualityTag = qualityTag,
                                    resolutionHeight = height,
                                    width = width,
                                    height = height.takeIf { it > 0 },
                                    fps = fps,
                                    containerFormat = "mp4",
                                    mimeType = item.optString("mime").ifBlank { "video/mp4" },
                                    url = streamUrl,
                                    supportsByteRanges = true
                                )
                            )
                        }
                    }
                }

                val sorted = streams.sortedByDescending { it.resolutionHeight }
                MediaAnalysisResult(
                    sourceUrl = url,
                    platformId = platformId,
                    platformName = displayName,
                    compatibility = if (sorted.isNotEmpty()) CompatibilityLevel.FULL else CompatibilityLevel.METADATA_ONLY,
                    title = title,
                    creator = creator,
                    thumbnailUrl = thumb,
                    durationSeconds = duration,
                    streams = sorted,
                    limitationNotice = if (sorted.isEmpty()) {
                        "Vimeo metadata loaded, but this video does not expose unauthenticated progressive MP4 streams (may be private, embedded-restricted, or HLS/DRM-protected)."
                    } else null
                )
            }
        }
}

/**
 * 3. Dailymotion Adapter — real public player metadata API.
 */
class DailymotionExtractor : PlatformExtractorAdapter {
    override val platformId = "dailymotion"
    override val displayName = "Dailymotion"
    override val supportedDomains = listOf("dailymotion.com", "dai.ly")
    override val compatibilityLevel = CompatibilityLevel.PARTIAL
    override val compatibilityNote = "Retrieves real video metadata and any publicly exposed progressive streams from Dailymotion's public metadata API."

    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val id = Regex("(?:dailymotion\\.com/video/|dai\\.ly/)([a-zA-Z0-9]+)").find(url)?.groupValues?.getOrNull(1)
                if (!id.isNullOrBlank()) {
                    val json = httpClient.fetchJson("https://www.dailymotion.com/player/metadata/video/$id")
                    if (json != null) {
                        val title = json.optString("title").ifBlank { "Dailymotion Video" }
                        val creator = json.optJSONObject("owner")?.optString("screenname")?.takeIf { it.isNotBlank() }
                        val duration = json.optLong("duration", 0L).takeIf { it > 0L }
                        val thumb = json.optJSONObject("posters")?.let { p ->
                            p.optString("720").ifBlank { p.optString("480") }.takeIf { it.startsWith("https://") }
                        }
                        val streams = mutableListOf<MediaStreamOption>()
                        val qualities = json.optJSONObject("qualities")
                        if (qualities != null) {
                            qualities.keys().forEach { qKey ->
                                val arr = qualities.optJSONArray(qKey) ?: return@forEach
                                for (i in 0 until arr.length()) {
                                    val entry = arr.optJSONObject(i) ?: continue
                                    val type = entry.optString("type").lowercase(Locale.US)
                                    val streamUrl = entry.optString("url")
                                    if (type.contains("mp4") && streamUrl.startsWith("https://")) {
                                        val h = qKey.toIntOrNull() ?: 0
                                        val tag = if (h > 0) "${h}p" else "Auto"
                                        streams.add(
                                            MediaStreamOption(
                                                id = "dm_$tag",
                                                label = "$tag MP4",
                                                qualityTag = tag,
                                                resolutionHeight = h,
                                                height = h.takeIf { it > 0 },
                                                containerFormat = "mp4",
                                                mimeType = "video/mp4",
                                                url = streamUrl,
                                                supportsByteRanges = true
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        return@runCatching MediaAnalysisResult(
                            sourceUrl = url,
                            platformId = platformId,
                            platformName = displayName,
                            compatibility = if (streams.isNotEmpty()) CompatibilityLevel.FULL else CompatibilityLevel.METADATA_ONLY,
                            title = title,
                            creator = creator,
                            thumbnailUrl = thumb,
                            durationSeconds = duration,
                            streams = streams.sortedByDescending { it.resolutionHeight },
                            limitationNotice = if (streams.isEmpty()) {
                                "Metadata retrieved. Only adaptive HLS/protected streams were returned, which are not directly downloadable as a single MP4 on-device."
                            } else null
                        )
                    }
                }
                openGraphFallback(url, platformId, displayName, httpClient)
            }
        }
}

/**
 * 4. YouTube Adapter — real public oEmbed metadata; honestly reports signature/DRM restrictions.
 */
class YouTubeExtractor : PlatformExtractorAdapter {
    override val platformId = "youtube"
    override val displayName = "YouTube"
    override val supportedDomains = listOf("youtube.com", "youtu.be", "music.youtube.com")
    override val compatibilityLevel = CompatibilityLevel.METADATA_ONLY
    override val compatibilityNote = "Retrieves genuine title, channel, and thumbnail via YouTube oEmbed. Signature-ciphered/DRM streams cannot be bypassed on-device without violating platform restrictions."

    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val oembed = httpClient.fetchJson("https://www.youtube.com/oembed?url=${encode(url)}&format=json")
                if (oembed != null) {
                    MediaAnalysisResult(
                        sourceUrl = url,
                        platformId = platformId,
                        platformName = displayName,
                        compatibility = CompatibilityLevel.METADATA_ONLY,
                        title = oembed.optString("title").ifBlank { "YouTube Video" },
                        creator = oembed.optString("author_name").takeIf { it.isNotBlank() },
                        thumbnailUrl = oembed.optString("thumbnail_url").takeIf { it.startsWith("https://") },
                        streams = emptyList(),
                        limitationNotice = "YouTube metadata loaded successfully. Direct unauthenticated video streams are cipher/DRM-protected on YouTube and are not bypassed on-device. Use a direct authorized media URL to download."
                    )
                } else {
                    openGraphFallback(
                        url,
                        platformId,
                        displayName,
                        httpClient,
                        notice = "YouTube streams require authorized playback/cipher decoding not bypassed on-device."
                    )
                }
            }
        }
}

/**
 * 5. TikTok Adapter — real oEmbed + OpenGraph metadata.
 */
class TikTokExtractor : PlatformExtractorAdapter {
    override val platformId = "tiktok"
    override val displayName = "TikTok"
    override val supportedDomains = listOf("tiktok.com", "vm.tiktok.com", "vt.tiktok.com")
    override val compatibilityLevel = CompatibilityLevel.METADATA_ONLY
    override val compatibilityNote = "Retrieves real metadata via TikTok oEmbed and OpenGraph. Authenticated or signature-protected video files are not bypassed."

    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val oembed = httpClient.fetchJson("https://www.tiktok.com/oembed?url=${encode(url)}")
                if (oembed != null) {
                    MediaAnalysisResult(
                        sourceUrl = url,
                        platformId = platformId,
                        platformName = displayName,
                        compatibility = CompatibilityLevel.METADATA_ONLY,
                        title = oembed.optString("title").ifBlank { "TikTok Video" },
                        creator = oembed.optString("author_name").takeIf { it.isNotBlank() },
                        thumbnailUrl = oembed.optString("thumbnail_url").takeIf { it.startsWith("https://") },
                        streams = emptyList(),
                        limitationNotice = "TikTok metadata retrieved. TikTok does not expose direct unauthenticated MP4 links to on-device clients without signed session cookies."
                    )
                } else {
                    openGraphFallback(
                        url,
                        platformId,
                        displayName,
                        httpClient,
                        notice = "TikTok restricts unauthenticated direct stream downloads on-device."
                    )
                }
            }
        }
}

/**
 * 6. SoundCloud Adapter — real oEmbed metadata.
 */
class SoundCloudExtractor : PlatformExtractorAdapter {
    override val platformId = "soundcloud"
    override val displayName = "SoundCloud"
    override val supportedDomains = listOf("soundcloud.com")
    override val compatibilityLevel = CompatibilityLevel.METADATA_ONLY
    override val compatibilityNote = "Retrieves track title, artist, description, and artwork via SoundCloud oEmbed. Protected HLS streams require authorized SoundCloud API tokens."

    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val oembed = httpClient.fetchJson("https://soundcloud.com/oembed?format=json&url=${encode(url)}")
                if (oembed != null) {
                    MediaAnalysisResult(
                        sourceUrl = url,
                        platformId = platformId,
                        platformName = displayName,
                        compatibility = CompatibilityLevel.METADATA_ONLY,
                        title = oembed.optString("title").ifBlank { "SoundCloud Track" },
                        creator = oembed.optString("author_name").takeIf { it.isNotBlank() },
                        description = oembed.optString("description").takeIf { it.isNotBlank() },
                        thumbnailUrl = oembed.optString("thumbnail_url").takeIf { it.startsWith("https://") },
                        streams = emptyList(),
                        limitationNotice = "Track metadata retrieved. SoundCloud requires authorized client/API keys to resolve audio streams."
                    )
                } else {
                    openGraphFallback(
                        url,
                        platformId,
                        displayName,
                        httpClient,
                        notice = "SoundCloud audio streams require authorized API access."
                    )
                }
            }
        }
}

/**
 * Shared OpenGraph-based adapter for platforms exposing public og:video or metadata without bypassing login/DRM.
 */
open class OpenGraphPlatformAdapter(
    override val platformId: String,
    override val displayName: String,
    override val supportedDomains: List<String>,
    override val compatibilityLevel: CompatibilityLevel,
    override val compatibilityNote: String,
    private val defaultLimitation: String
) : PlatformExtractorAdapter {
    override suspend fun analyze(url: String, httpClient: SafeHttpClient): Result<MediaAnalysisResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                openGraphFallback(url, platformId, displayName, httpClient, defaultLimitation)
            }
        }
}

class InstagramExtractor : OpenGraphPlatformAdapter(
    platformId = "instagram",
    displayName = "Instagram",
    supportedDomains = listOf("instagram.com", "instagr.am"),
    compatibilityLevel = CompatibilityLevel.PARTIAL,
    compatibilityNote = "Reads public OpenGraph video and metadata when exposed. Private or login-gated Instagram posts are never bypassed.",
    defaultLimitation = "Instagram requires authentication for most media streams; only publicly exposed og:video streams can be downloaded on-device."
)

class FacebookExtractor : OpenGraphPlatformAdapter(
    platformId = "facebook",
    displayName = "Facebook",
    supportedDomains = listOf("facebook.com", "fb.com", "fb.watch"),
    compatibilityLevel = CompatibilityLevel.PARTIAL,
    compatibilityNote = "Reads public OpenGraph video and metadata when exposed. Private/group/login-gated videos are never bypassed.",
    defaultLimitation = "Facebook restricts unauthenticated direct streams for most posts; only publicly exposed og:video links can be downloaded."
)

class XTwitterExtractor : OpenGraphPlatformAdapter(
    platformId = "x",
    displayName = "X (Twitter)",
    supportedDomains = listOf("x.com", "twitter.com", "t.co"),
    compatibilityLevel = CompatibilityLevel.METADATA_ONLY,
    compatibilityNote = "Retrieves public post metadata via OpenGraph/oEmbed. Direct video streams are restricted behind authenticated X APIs.",
    defaultLimitation = "X restricts direct unauthenticated video extraction on-device."
)

class PinterestExtractor : OpenGraphPlatformAdapter(
    platformId = "pinterest",
    displayName = "Pinterest",
    supportedDomains = listOf("pinterest.com", "pin.it"),
    compatibilityLevel = CompatibilityLevel.PARTIAL,
    compatibilityNote = "Extracts publicly exposed OpenGraph video or preview metadata from public Pins.",
    defaultLimitation = "No public direct video stream was exposed by this Pin."
)

class TwitchExtractor : OpenGraphPlatformAdapter(
    platformId = "twitch",
    displayName = "Twitch",
    supportedDomains = listOf("twitch.tv", "clips.twitch.tv"),
    compatibilityLevel = CompatibilityLevel.METADATA_ONLY,
    compatibilityNote = "Retrieves public clip/channel metadata via OpenGraph. Live HLS and subscriber/auth-gated VODs are not bypassed.",
    defaultLimitation = "Twitch streams require signed playback tokens and are not directly downloadable on-device."
)

class GenericWebMediaExtractor : OpenGraphPlatformAdapter(
    platformId = "web",
    displayName = "Web Media",
    supportedDomains = emptyList(),
    compatibilityLevel = CompatibilityLevel.PARTIAL,
    compatibilityNote = "Scans standard public OpenGraph (og:video) tags for authorized direct media URLs.",
    defaultLimitation = "No direct public video or audio URL (og:video) was found on this page."
) {
    override fun canHandle(uri: URI): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.US)
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }
}

private fun openGraphFallback(
    url: String,
    platformId: String,
    displayName: String,
    httpClient: SafeHttpClient,
    notice: String? = null
): MediaAnalysisResult {
    val fetched = httpClient.fetchHtml(url)
    if (fetched == null) {
        return MediaAnalysisResult(
            sourceUrl = url,
            platformId = platformId,
            platformName = displayName,
            compatibility = CompatibilityLevel.UNSUPPORTED,
            title = "$displayName Link",
            streams = emptyList(),
            limitationNotice = notice ?: "Unable to read public metadata from $displayName (may require login, block automated requests, or be unavailable)."
        )
    }

    val (finalUrl, html) = fetched
    val og = HtmlMetadataParser.parseOpenGraph(html, finalUrl)
    val streams = mutableListOf<MediaStreamOption>()
    og.videoUrl?.let { vidUrl ->
        HtmlMetadataParser.buildDirectStreamIfMediaUrl(
            id = "${platformId}_og_video",
            url = vidUrl,
            mimeHint = og.videoMimeType,
            width = og.videoWidth,
            height = og.videoHeight
        )?.let(streams::add)
    }

    return MediaAnalysisResult(
        sourceUrl = url,
        platformId = platformId,
        platformName = displayName,
        compatibility = if (streams.isNotEmpty()) CompatibilityLevel.FULL else CompatibilityLevel.METADATA_ONLY,
        title = og.title ?: "$displayName Media",
        creator = og.creator ?: og.siteName,
        description = og.description,
        thumbnailUrl = og.imageUrl,
        streams = streams,
        limitationNotice = if (streams.isEmpty()) {
            notice ?: "Metadata found, but no public downloadable video/audio URL was exposed on this page."
        } else null
    )
}
