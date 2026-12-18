package com.example.data.storage

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.example.domain.model.LocalVideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

data class PendingVideoDestination(
    val contentUri: Uri?,
    val displayName: String,
    val relativeLocation: String,
    val mimeType: String,
    val legacyFile: File? = null
)

sealed class DeleteVideoOutcome {
    data object Deleted : DeleteVideoOutcome()
    data class RequiresUserConsent(val intentSender: IntentSender) : DeleteVideoOutcome()
    data class Failed(val reason: String) : DeleteVideoOutcome()
}

class MediaStorageManager(private val context: Context) {

    companion object {
        const val FOLDER_NAME = "Pyra Hole"
        val RELATIVE_MOVIES_PATH: String = "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"
        val RELATIVE_MUSIC_PATH: String = "${Environment.DIRECTORY_MUSIC}/$FOLDER_NAME"
        private val ALLOWED_MEDIA_EXTENSIONS = setOf("mp4", "webm", "mov", "mkv", "m4v", "mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")
    }

    private val thumbnailCache = object : LruCache<String, Bitmap>(32) {}

    fun sanitizeFileName(rawTitle: String, extension: String): String {
        val safeExt = extension.lowercase().takeIf { it in ALLOWED_MEDIA_EXTENSIONS } ?: "mp4"
        val cleaned = rawTitle
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(64)
            .ifBlank { "PyraHole_Video" }
        return "$cleaned.$safeExt"
    }

    suspend fun createPendingDestination(
        rawTitle: String,
        extension: String,
        mimeType: String
    ): PendingVideoDestination = withContext(Dispatchers.IO) {
        val baseFileName = sanitizeFileName(rawTitle, extension)
        val isAudio = extension.lowercase() in AUDIO_EXTENSIONS || mimeType.startsWith("audio/")
        val uniqueFileName = resolveUniqueFileName(baseFileName, isAudio)
        val relPath = if (isAudio) RELATIVE_MUSIC_PATH else RELATIVE_MOVIES_PATH

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                if (isAudio) {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, uniqueFileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                } else {
                    put(MediaStore.Video.Media.DISPLAY_NAME, uniqueFileName)
                    put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Video.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val collection = if (isAudio) {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Unable to allocate MediaStore entry.")
            PendingVideoDestination(
                contentUri = uri,
                displayName = uniqueFileName,
                relativeLocation = relPath,
                mimeType = mimeType
            )
        } else {
            val baseDir = Environment.getExternalStoragePublicDirectory(
                if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            )
            val targetDir = File(baseDir, FOLDER_NAME)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                throw IllegalStateException("Unable to create folder $relPath.")
            }
            val targetFile = File(targetDir, uniqueFileName)
            PendingVideoDestination(
                contentUri = null,
                displayName = uniqueFileName,
                relativeLocation = relPath,
                mimeType = mimeType,
                legacyFile = targetFile
            )
        }
    }

    fun openOutputStream(destination: PendingVideoDestination): OutputStream {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uri = destination.contentUri
                ?: throw IllegalStateException("Missing MediaStore URI.")
            context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Unable to open output stream.")
        } else {
            val file = destination.legacyFile
                ?: throw IllegalStateException("Missing destination file.")
            FileOutputStream(file)
        }
    }

    suspend fun commitPendingDestination(destination: PendingVideoDestination): Uri =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = destination.contentUri
                    ?: throw IllegalStateException("Missing MediaStore URI.")
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                val updatedRows = context.contentResolver.update(uri, values, null, null)
                if (updatedRows <= 0 || !isUriAccessible(context.contentResolver, uri)) {
                    throw IllegalStateException("MediaStore did not confirm saving the downloaded file.")
                }
                uri
            } else {
                val file = destination.legacyFile
                    ?: throw IllegalStateException("Missing saved file.")
                if (!file.exists() || file.length() <= 0L) {
                    throw IllegalStateException("Saved file is empty or missing.")
                }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf(destination.mimeType),
                    null
                )
                Uri.fromFile(file)
            }
        }

    suspend fun abortPendingDestination(destination: PendingVideoDestination) =
        withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    destination.contentUri?.let { uri ->
                        context.contentResolver.delete(uri, null, null)
                    }
                } else {
                    destination.legacyFile?.let { file ->
                        if (file.exists()) file.delete()
                    }
                }
            }
        }

    suspend fun querySavedVideos(): List<LocalVideoItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<LocalVideoItem>()
        val resolver = context.contentResolver
        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.TITLE)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.MIME_TYPE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
                add(MediaStore.Video.Media.IS_PENDING)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Video.Media.DATA)
            }
        }.toTypedArray()

        val selection: String
        val selectionArgs: Array<String>
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Video.Media.IS_PENDING} = 0"
            selectionArgs = arrayOf("%$FOLDER_NAME%")
        } else {
            @Suppress("DEPRECATION")
            selection = "${MediaStore.Video.Media.DATA} LIKE ?"
            selectionArgs = arrayOf("%/$FOLDER_NAME/%")
        }

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        runCatching {
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else {
                    -1
                }
                val dataCol = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    @Suppress("DEPRECATION")
                    cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: "Video_$id.mp4"
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.')
                    val size = cursor.getLong(sizeCol)
                    val duration = cursor.getLong(durationCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val mime = cursor.getString(mimeCol) ?: "video/mp4"
                    val relPath = if (relPathCol >= 0) {
                        cursor.getString(relPathCol) ?: RELATIVE_MOVIES_PATH
                    } else {
                        RELATIVE_MOVIES_PATH
                    }

                    if (dataCol >= 0) {
                        val filePath = cursor.getString(dataCol)
                        if (filePath.isNullOrBlank() || !File(filePath).exists()) {
                            continue
                        }
                    }

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    )

                    if (isUriAccessible(resolver, contentUri)) {
                        items.add(
                            LocalVideoItem(
                                id = id,
                                contentUri = contentUri,
                                title = title,
                                displayName = displayName,
                                sizeBytes = size,
                                durationMs = duration,
                                dateAddedSeconds = dateAdded,
                                mimeType = mime,
                                relativePath = relPath
                            )
                        )
                    }
                }
            }
        }
        items
    }

    suspend fun loadThumbnail(uri: Uri, sizePx: Int = 320): Bitmap? = withContext(Dispatchers.IO) {
        val key = "${uri}_$sizePx"
        thumbnailCache.get(key)?.let { return@withContext it }

        val bitmap = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }.getOrNull()

        if (bitmap != null) {
            thumbnailCache.put(key, bitmap)
        }
        bitmap
    }

    suspend fun deleteVideo(item: LocalVideoItem): DeleteVideoOutcome = withContext(Dispatchers.IO) {
        try {
            val deletedRows = context.contentResolver.delete(item.contentUri, null, null)
            thumbnailCache.remove("${item.contentUri}_320")
            if (deletedRows > 0) {
                DeleteVideoOutcome.Deleted
            } else {
                DeleteVideoOutcome.Failed("Video file could not be found or was already removed.")
            }
        } catch (securityException: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                securityException is RecoverableSecurityException
            ) {
                DeleteVideoOutcome.RequiresUserConsent(securityException.userAction.actionIntent.intentSender)
            } else {
                DeleteVideoOutcome.Failed("Permission is required to remove this video.")
            }
        } catch (e: Exception) {
            DeleteVideoOutcome.Failed("Could not delete this video file.")
        }
    }

    fun isVideoAvailable(uri: Uri): Boolean {
        return isUriAccessible(context.contentResolver, uri)
    }

    fun buildOpenVideoIntent(item: LocalVideoItem): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.contentUri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun isUriAccessible(resolver: ContentResolver, uri: Uri): Boolean {
        return runCatching {
            resolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    private fun resolveUniqueFileName(desiredName: String, isAudio: Boolean = false): String {
        val base = desiredName.substringBeforeLast('.')
        val ext = desiredName.substringAfterLast('.', "mp4")

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(
                    if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
                ),
                FOLDER_NAME
            )
            var candidate = desiredName
            var counter = 1
            while (File(dir, candidate).exists()) {
                candidate = "$base ($counter).$ext"
                counter++
            }
            return candidate
        }

        val collectionUri = if (isAudio) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val existingNames = mutableSetOf<String>()
        runCatching {
            context.contentResolver.query(
                collectionUri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                arrayOf("%$FOLDER_NAME%"),
                null
            )?.use { cursor ->
                val col = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    cursor.getString(col)?.let { existingNames.add(it) }
                }
            }
        }

        var candidate = desiredName
        var counter = 1
        while (candidate in existingNames) {
            candidate = "$base ($counter).$ext"
            counter++
        }
        return candidate
    }

    data class StorageInfo(
        val totalBytes: Long,
        val availableBytes: Long,
        val usedBytes: Long,
        val fileCount: Int
    )

    suspend fun getStorageInfo(): StorageInfo = withContext(Dispatchers.IO) {
        val videos = querySavedVideos()
        val usedBytes = videos.sumOf { it.sizeBytes }
        val fileCount = videos.size

        val stat = runCatching {
            android.os.StatFs(Environment.getExternalStorageDirectory().absolutePath)
        }.getOrNull()

        val total = if (stat != null) stat.blockCountLong * stat.blockSizeLong else 0L
        val avail = if (stat != null) stat.availableBlocksLong * stat.blockSizeLong else 0L

        StorageInfo(
            totalBytes = total,
            availableBytes = avail,
            usedBytes = usedBytes,
            fileCount = fileCount
        )
    }
}
