package com.example.data.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import com.example.data.detector.PlatformDetector
import com.example.data.detector.UrlValidationResult
import com.example.domain.model.MediaPlatform

data class ClipboardUrlDetection(
    val rawClipboardText: String,
    val normalizedUrl: String,
    val platform: MediaPlatform,
    val clipTimestampMs: Long = 0L
)

/**
 * Privacy-respecting auto clipboard link detector.
 * Scans clipboard ONLY on foreground focus/resume, live foreground primary clip changes,
 * or explicit sphere tap—never polls in the background.
 */
object ClipboardHelper {

    private const val MAX_CLIP_LENGTH = 4096
    private const val MAX_ITEMS_TO_SCAN = 5

    fun readValidMediaUrl(context: Context): ClipboardUrlDetection? {
        return runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return null
            if (!manager.hasPrimaryClip()) return null

            val description = manager.primaryClipDescription
            val hasSupportedMime = description == null ||
                description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) ||
                description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST) ||
                description.hasMimeType("text/*")

            val clip = manager.primaryClip ?: return null
            if (clip.itemCount <= 0) return null

            val timestampMs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                description?.timestamp ?: 0L
            } else {
                0L
            }

            val itemsToScan = minOf(clip.itemCount, MAX_ITEMS_TO_SCAN)
            for (i in 0 until itemsToScan) {
                val item = clip.getItemAt(i) ?: continue
                val candidates = buildList {
                    item.uri?.toString()?.takeIf {
                        it.startsWith("http://", ignoreCase = true) ||
                            it.startsWith("https://", ignoreCase = true)
                    }?.let(::add)

                    if (hasSupportedMime) {
                        item.text?.toString()?.let(::add)
                        item.htmlText?.let(::add)
                        runCatching { item.coerceToText(context)?.toString() }.getOrNull()?.let(::add)
                    }
                }

                for (rawCandidate in candidates) {
                    val trimmed = rawCandidate.trim()
                    if (trimmed.isEmpty() || trimmed.length > MAX_CLIP_LENGTH) continue
                    when (val result = PlatformDetector.validateAndNormalizeUrl(trimmed)) {
                        is UrlValidationResult.Valid -> {
                            return ClipboardUrlDetection(
                                rawClipboardText = trimmed,
                                normalizedUrl = result.normalizedUrl,
                                platform = result.platform,
                                clipTimestampMs = timestampMs
                            )
                        }
                        is UrlValidationResult.Invalid -> Unit
                    }
                }
            }
            null
        }.getOrNull()
    }

    fun registerClipChangedListener(
        context: Context,
        listener: ClipboardManager.OnPrimaryClipChangedListener
    ): Boolean {
        return runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            manager.addPrimaryClipChangedListener(listener)
            true
        }.getOrDefault(false)
    }

    fun unregisterClipChangedListener(
        context: Context,
        listener: ClipboardManager.OnPrimaryClipChangedListener
    ) {
        runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return
            manager.removePrimaryClipChangedListener(listener)
        }
    }

    fun copyToClipboard(context: Context, label: String, text: String): Boolean {
        return runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            manager.setPrimaryClip(ClipData.newPlainText(label, text))
            true
        }.getOrDefault(false)
    }
}
