package com.example.data.media

import com.example.domain.model.SubtitleCue
import java.util.Locale

enum class SubtitleFormat(val ext: String, val label: String) {
    SRT("srt", "SubRip (SRT)"),
    VTT("vtt", "WebVTT (VTT)"),
    ASS("ass", "SubStation Alpha (ASS)")
}

/**
 * Real parser, validator, formatter, and converter for SRT, VTT, and ASS subtitle files.
 */
object SubtitleManager {

    private val srtTimeRegex = Regex("(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})")
    private val vttShortTimeRegex = Regex("(\\d{2}):(\\d{2})\\.(\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2})\\.(\\d{3})")

    fun detectFormat(fileName: String, content: String): SubtitleFormat {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            ext == "vtt" || content.trimStart().startsWith("WEBVTT") -> SubtitleFormat.VTT
            ext == "ass" || ext == "ssa" || content.contains("[Events]") -> SubtitleFormat.ASS
            else -> SubtitleFormat.SRT
        }
    }

    fun parse(content: String, format: SubtitleFormat): List<SubtitleCue> {
        return when (format) {
            SubtitleFormat.SRT, SubtitleFormat.VTT -> parseSrtOrVtt(content)
            SubtitleFormat.ASS -> parseAss(content)
        }
    }

    private fun parseSrtOrVtt(content: String): List<SubtitleCue> {
        val normalized = content.replace("\r\n", "\n").replace("\r", "\n")
        val blocks = normalized.split(Regex("\n{2,}"))
        val cues = mutableListOf<SubtitleCue>()
        var idx = 1

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines[0].startsWith("WEBVTT") || lines[0].startsWith("NOTE")) continue

            val timeLineIndex = lines.indexOfFirst { it.contains("-->") }
            if (timeLineIndex < 0) continue
            val timeLine = lines[timeLineIndex]
            val (startMs, endMs) = parseTimestampRange(timeLine) ?: continue
            val textLines = lines.drop(timeLineIndex + 1).joinToString("\n")
                .replace(Regex("<[^>]+>"), "")
                .trim()
            if (textLines.isBlank()) continue
            cues.add(SubtitleCue(index = idx++, startMs = startMs, endMs = endMs, text = textLines))
        }
        return cues
    }

    private fun parseAss(content: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        var idx = 1
        var inEvents = false
        for (rawLine in content.lines()) {
            val line = rawLine.trim()
            if (line.equals("[Events]", ignoreCase = true)) {
                inEvents = true
                continue
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                inEvents = false
                continue
            }
            if (!inEvents || !line.startsWith("Dialogue:", ignoreCase = true)) continue
            val parts = line.substringAfter(':').split(',', limit = 10)
            if (parts.size < 10) continue
            val startMs = parseAssTime(parts[1].trim()) ?: continue
            val endMs = parseAssTime(parts[2].trim()) ?: continue
            val text = parts[9]
                .replace(Regex("\\{[^}]*\\}"), "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .trim()
            if (text.isNotBlank()) {
                cues.add(SubtitleCue(index = idx++, startMs = startMs, endMs = endMs, text = text))
            }
        }
        return cues
    }

    fun exportToSrt(cues: List<SubtitleCue>): String = buildString {
        cues.forEachIndexed { i, cue ->
            append(i + 1).append('\n')
            append(formatSrtTime(cue.startMs)).append(" --> ").append(formatSrtTime(cue.endMs)).append('\n')
            append(cue.text).append("\n\n")
        }
    }

    fun exportToVtt(cues: List<SubtitleCue>): String = buildString {
        append("WEBVTT\n\n")
        cues.forEachIndexed { i, cue ->
            append(i + 1).append('\n')
            append(formatVttTime(cue.startMs)).append(" --> ").append(formatVttTime(cue.endMs)).append('\n')
            append(cue.text).append("\n\n")
        }
    }

    private fun parseTimestampRange(line: String): Pair<Long, Long>? {
        srtTimeRegex.find(line)?.let { m ->
            val g = m.groupValues
            val start = toMs(g[1].toLong(), g[2].toLong(), g[3].toLong(), g[4].toLong())
            val end = toMs(g[5].toLong(), g[6].toLong(), g[7].toLong(), g[8].toLong())
            return start to end
        }
        vttShortTimeRegex.find(line)?.let { m ->
            val g = m.groupValues
            val start = toMs(0L, g[1].toLong(), g[2].toLong(), g[3].toLong())
            val end = toMs(0L, g[4].toLong(), g[5].toLong(), g[6].toLong())
            return start to end
        }
        return null
    }

    private fun parseAssTime(time: String): Long? {
        val m = Regex("(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})").matchEntire(time) ?: return null
        val g = m.groupValues
        return toMs(g[1].toLong(), g[2].toLong(), g[3].toLong(), g[4].toLong() * 10L)
    }

    private fun toMs(h: Long, m: Long, s: Long, ms: Long): Long =
        h * 3_600_000L + m * 60_000L + s * 1_000L + ms

    fun formatSrtTime(ms: Long): String {
        val h = ms / 3_600_000L
        val m = (ms % 3_600_000L) / 60_000L
        val s = (ms % 60_000L) / 1_000L
        val milli = ms % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli)
    }

    fun formatVttTime(ms: Long): String = formatSrtTime(ms).replace(',', '.')
}
