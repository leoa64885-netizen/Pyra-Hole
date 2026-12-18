package com.example.data.extraction

import com.example.domain.model.BackendHealthStatus
import com.example.domain.model.ExtractedMedia
import com.example.domain.model.ExtractionError
import com.example.domain.model.ExtractionProgress
import com.example.domain.model.ExtractionRequest
import com.example.domain.model.MediaPlatform
import kotlinx.coroutines.flow.Flow
import java.net.URI

/**
 * Dynamic backend server configuration helpers.
 * Supports local Wi-Fi LAN server addresses (default port 8765) as well as HTTPS cloud hosts.
 * Never hardcodes temporary developer IP addresses.
 */
object BackendConfig {
    const val DEFAULT_PORT: Int = 8765

    fun normalizeBackendUrl(rawInput: String?): String? {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        val withScheme = if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }

        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (host == "0.0.0.0") return null
        val port = uri.port
        val resolvedPort = when {
            port in 1..65535 -> port
            scheme == "http" -> DEFAULT_PORT
            else -> -1
        }

        val basePath = uri.path?.trimEnd('/').orEmpty()
        val authority = if (resolvedPort > 0) "$host:$resolvedPort" else host
        return "$scheme://$authority$basePath"
    }
}

interface ExtractionService {
    suspend fun checkHealth(rawBaseUrl: String): Result<BackendHealthStatus>

    suspend fun submitUrl(request: ExtractionRequest): Result<ExtractionRequest>

    fun detectPlatform(url: String): MediaPlatform

    suspend fun analyzeUrl(url: String): Result<MediaPlatform>

    suspend fun extractMedia(request: ExtractionRequest): Result<ExtractedMedia>

    fun observeProgress(): Flow<ExtractionProgress>

    fun handleExtractionError(throwable: Throwable): ExtractionError

    fun cancelCurrentExtraction()
}
