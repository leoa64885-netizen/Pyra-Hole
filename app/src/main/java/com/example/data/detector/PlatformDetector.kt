package com.example.data.detector

import android.net.Uri
import android.util.Patterns
import com.example.domain.model.MediaPlatform
import java.util.Locale

sealed class UrlValidationResult {
    data class Valid(val normalizedUrl: String, val platform: MediaPlatform) : UrlValidationResult()
    data class Invalid(val reason: String) : UrlValidationResult()
}

object PlatformDetector {

    private val directVideoExtensions = setOf("mp4", "webm", "mov", "mkv", "m4v")
    private val directAudioExtensions = setOf("mp3", "m4a", "aac")

    private val platformRules: List<Pair<List<String>, MediaPlatform>> = listOf(
        listOf("youtube.com", "youtu.be", "music.youtube.com") to MediaPlatform("youtube", "YouTube"),
        listOf("instagram.com", "instagr.am") to MediaPlatform("instagram", "Instagram"),
        listOf("tiktok.com", "vm.tiktok.com", "vt.tiktok.com") to MediaPlatform("tiktok", "TikTok"),
        listOf("facebook.com", "fb.com", "fb.watch") to MediaPlatform("facebook", "Facebook"),
        listOf("twitter.com", "x.com", "t.co") to MediaPlatform("x", "X (Twitter)"),
        listOf("terabox.com", "teraboxapp.com", "1024terabox.com") to MediaPlatform("terabox", "Terabox"),
        listOf("vimeo.com") to MediaPlatform("vimeo", "Vimeo"),
        listOf("pinterest.com", "pin.it") to MediaPlatform("pinterest", "Pinterest"),
        listOf("linkedin.com", "lnkd.in") to MediaPlatform("linkedin", "LinkedIn"),
        listOf("tumblr.com") to MediaPlatform("tumblr", "Tumblr"),
        listOf("snapchat.com", "t.snapchat.com") to MediaPlatform("snapchat", "Snapchat"),
        listOf("reddit.com", "redd.it") to MediaPlatform("reddit", "Reddit"),
        listOf("soundcloud.com") to MediaPlatform("soundcloud", "SoundCloud"),
        listOf("spotify.com", "open.spotify.com") to MediaPlatform("spotify", "Spotify"),
        listOf("twitch.tv", "clips.twitch.tv") to MediaPlatform("twitch", "Twitch"),
        listOf("mixcloud.com") to MediaPlatform("mixcloud", "Mixcloud"),
        listOf("bandcamp.com") to MediaPlatform("bandcamp", "Bandcamp"),
        listOf("bitchute.com") to MediaPlatform("bitchute", "BitChute"),
        listOf("rumble.com") to MediaPlatform("rumble", "Rumble"),
        listOf("ok.ru", "odnoklassniki.ru") to MediaPlatform("odnoklassniki", "Odnoklassniki"),
        listOf("vk.com") to MediaPlatform("vk", "VK"),
        listOf("metacafe.com") to MediaPlatform("metacafe", "Metacafe"),
        listOf("buzzfeed.com") to MediaPlatform("buzzfeed", "BuzzFeed"),
        listOf("flickr.com") to MediaPlatform("flickr", "Flickr"),
        listOf("imgur.com") to MediaPlatform("imgur", "Imgur"),
        listOf("9gag.com") to MediaPlatform("9gag", "9GAG"),
        listOf("streamable.com") to MediaPlatform("streamable", "Streamable"),
        listOf("ted.com") to MediaPlatform("ted", "TED"),
        listOf("archive.org") to MediaPlatform("archive", "Internet Archive"),
        listOf("threads.net") to MediaPlatform("threads", "Threads"),
        listOf("t.me", "telegram.me") to MediaPlatform("telegram", "Telegram"),
        listOf("capcut.com") to MediaPlatform("capcut", "CapCut"),
        listOf("bilibili.com", "b23.tv") to MediaPlatform("bilibili", "Bilibili"),
        listOf("douyin.com") to MediaPlatform("douyin", "Douyin"),
        listOf("xiaohongshu.com", "xhslink.com") to MediaPlatform("xiaohongshu", "Xiaohongshu"),
        listOf("dailymotion.com", "dai.ly") to MediaPlatform("dailymotion", "Dailymotion"),
        listOf("wistia.com") to MediaPlatform("wistia", "Wistia"),
        listOf("sharechat.com") to MediaPlatform("sharechat", "ShareChat"),
        listOf("ifunny.co") to MediaPlatform("ifunny", "iFunny"),
        listOf("bloomberg.com") to MediaPlatform("bloomberg", "Bloomberg"),
        listOf("cnn.com") to MediaPlatform("cnn", "CNN"),
        listOf("bbc.com", "bbc.co.uk") to MediaPlatform("bbc", "BBC"),
        listOf("foxnews.com") to MediaPlatform("foxnews", "Fox News"),
        listOf("nytimes.com") to MediaPlatform("nytimes", "The New York Times"),
        listOf("espn.com") to MediaPlatform("espn", "ESPN"),
        listOf("forbes.com") to MediaPlatform("forbes", "Forbes"),
        listOf("vice.com") to MediaPlatform("vice", "Vice"),
        listOf("vox.com") to MediaPlatform("vox", "Vox")
    )

    fun extractFirstHttpUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val trimmed = rawText.trim()
        val trailingChars = charArrayOf('.', ',', ';', ')', ']', '!', '?', '"', '\'', '>')

        val matcher = Patterns.WEB_URL.matcher(trimmed)
        var fallbackHostCandidate: String? = null

        while (matcher.find()) {
            val candidate = matcher.group().trimEnd(*trailingChars)
            if (candidate.startsWith("http://", ignoreCase = true) ||
                candidate.startsWith("https://", ignoreCase = true)
            ) {
                return candidate
            }
            if (fallbackHostCandidate == null && looksLikeMediaHostUrl(candidate)) {
                fallbackHostCandidate = "https://$candidate"
            }
        }

        if (fallbackHostCandidate != null) {
            return fallbackHostCandidate
        }

        val firstToken = trimmed.split(Regex("\\s+")).firstOrNull()?.trimEnd(*trailingChars).orEmpty()
        return when {
            firstToken.startsWith("http://", ignoreCase = true) ||
                firstToken.startsWith("https://", ignoreCase = true) -> firstToken
            looksLikeMediaHostUrl(firstToken) -> "https://$firstToken"
            else -> null
        }
    }

    private fun looksLikeMediaHostUrl(candidate: String): Boolean {
        if (!candidate.contains('.') || candidate.contains('@')) return false
        val lower = candidate.lowercase(Locale.US)
        if (lower.startsWith("www.")) return true
        val hostPart = lower.substringBefore('/').substringBefore('?')
        return platformRules.any { (domains, _) ->
            domains.any { domain -> hostPart == domain || hostPart.endsWith(".$domain") }
        }
    }

    fun validateAndNormalizeUrl(rawInput: String?): UrlValidationResult {
        val candidate = extractFirstHttpUrl(rawInput)
            ?: return UrlValidationResult.Invalid("No valid HTTP or HTTPS media link found.")

        val uri = runCatching { Uri.parse(candidate) }.getOrNull()
            ?: return UrlValidationResult.Invalid("The provided URL format could not be parsed.")

        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            return UrlValidationResult.Invalid("Only http:// and https:// URLs are supported.")
        }

        val host = uri.host?.lowercase(Locale.US)
        if (host.isNullOrBlank() || (!host.contains('.') && host != "localhost")) {
            return UrlValidationResult.Invalid("The link does not contain a valid domain.")
        }

        val platform = detectPlatform(candidate)
        return UrlValidationResult.Valid(candidate, platform)
    }

    fun detectPlatform(url: String): MediaPlatform {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val host = uri?.host?.lowercase(Locale.US)?.removePrefix("www.") ?: ""
        val path = uri?.path?.lowercase(Locale.US) ?: ""
        val ext = path.substringAfterLast('.', "")

        if (ext in directVideoExtensions || ext in directAudioExtensions) {
            return MediaPlatform(
                id = "direct_media",
                displayName = "Direct Media (${ext.uppercase(Locale.US)})",
                isSupported = true,
                isDirectMedia = true
            )
        }

        for ((domains, platform) in platformRules) {
            if (domains.any { domain -> host == domain || host.endsWith(".$domain") }) {
                return platform
            }
        }

        return MediaPlatform(
            id = "web",
            displayName = if (host.isNotBlank()) host else "Unknown Source",
            isSupported = host.isNotBlank(),
            isDirectMedia = false
        )
    }
}
