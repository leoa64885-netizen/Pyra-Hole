package com.example.core.security

import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Prevents path traversal, unsafe filenames, and orphaned temporary files.
 */
object PathSecurityUtil {

    private val SAFE_MEDIA_EXTENSIONS = setOf(
        "mp4", "webm", "mov", "mkv", "m4v", "3gp", "ts",
        "mp3", "m4a", "aac", "wav", "ogg", "flac", "opus",
        "jpg", "jpeg", "png", "webp",
        "srt", "vtt", "ass", "ssa"
    )

    private val DANGEROUS_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    fun sanitizeFileName(rawTitle: String, extension: String, fallback: String = "PyraHole_Media"): String {
        val cleanExt = sanitizeExtension(extension)
        val base = rawTitle
            .replace("..", "_")
            .replace(DANGEROUS_CHARS, "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.', '_')
            .take(72)
            .ifBlank { fallback }
        return "$base.$cleanExt"
    }

    fun sanitizeExtension(rawExt: String?, defaultExt: String = "mp4"): String {
        val cleaned = rawExt.orEmpty().trim().trimStart('.').lowercase(Locale.US)
        return if (cleaned in SAFE_MEDIA_EXTENSIONS) cleaned else defaultExt
    }

    /**
     * Resolves [childName] strictly inside [baseDir], throwing SecurityException on any traversal attempt.
     */
    fun resolveInsideDirectory(baseDir: File, childName: String): File {
        if (childName.isBlank() || childName.contains('\u0000')) {
            throw SecurityException("Invalid filename.")
        }
        val canonicalBase = baseDir.canonicalFile
        val resolved = File(canonicalBase, childName).canonicalFile
        val basePrefix = canonicalBase.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        if (!resolved.path.startsWith(basePrefix)) {
            throw SecurityException("Path traversal blocked.")
        }
        return resolved
    }

    fun createSafeTempFile(baseDir: File, prefix: String, extension: String): File {
        if (!baseDir.exists()) baseDir.mkdirs()
        val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(20).ifBlank { "tmp" }
        val safeExt = sanitizeExtension(extension, "tmp")
        val uniqueName = "${safePrefix}_${UUID.randomUUID()}.$safeExt"
        return resolveInsideDirectory(baseDir, uniqueName)
    }

    fun cleanupStaleTempFiles(dir: File, maxAgeMs: Long = 24L * 60L * 60L * 1000L): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var deleted = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) {
                if (runCatching { file.delete() }.getOrDefault(false)) deleted++
            }
        }
        return deleted
    }
}
