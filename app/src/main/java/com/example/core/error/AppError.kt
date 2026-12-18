package com.example.core.error

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ErrorCategory(val label: String) {
    VALIDATION("Validation"),
    PLATFORM("Platform"),
    NETWORK("Network"),
    EXTRACTION("Extraction"),
    STORAGE("Storage"),
    PERMISSION("Permission"),
    MEDIA_PROCESSING("Media Processing"),
    SECURITY("Security"),
    PLAYER("Playback"),
    CANCELLED("Cancelled"),
    UNKNOWN("Unexpected")
}

data class AppError(
    val category: ErrorCategory,
    val technicalCode: String,
    val title: String,
    val message: String,
    val possibleCause: String,
    val suggestedSolution: String,
    val canRetry: Boolean,
    val diagnostics: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class DiagnosticEntry(
    val timestampMs: Long,
    val level: String,
    val tag: String,
    val message: String
) {
    fun formattedLine(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))
        return "[$time] $level/$tag: $message"
    }
}

/**
 * On-device, user-clearable diagnostic log buffer. Never uploaded automatically.
 */
object LocalDiagnostics {
    private const val MAX_ENTRIES = 200
    private val _entries = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticEntry>> = _entries.asStateFlow()

    fun info(tag: String, message: String) = append("I", tag, message)
    fun warn(tag: String, message: String) = append("W", tag, message)
    fun error(tag: String, message: String) = append("E", tag, message)

    private fun append(level: String, tag: String, message: String) {
        val sanitized = message
            .replace(Regex("(?i)(token|password|secret|key|auth)=[^&\\s]+"), "$1=[REDACTED]")
            .take(400)
        _entries.update { current ->
            (current + DiagnosticEntry(System.currentTimeMillis(), level, tag, sanitized))
                .takeLast(MAX_ENTRIES)
        }
    }

    fun exportText(): String = _entries.value.joinToString("\n") { it.formattedLine() }

    fun clear() {
        _entries.value = emptyList()
    }
}
