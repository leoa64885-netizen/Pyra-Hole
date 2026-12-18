package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.core.security.PathSecurityUtil
import com.example.data.storage.MediaStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts real video frames at exact timestamps and embedded album/video artwork,
 * exporting them as genuine PNG or JPEG images into Pictures/Pyra Hole.
 */
object ThumbnailExtractor {

    suspend fun getDurationMs(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun extractFrame(context: Context, uri: Uri, timeMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun extractEmbeddedArtwork(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return@withContext null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun exportBitmap(
        context: Context,
        bitmap: Bitmap,
        baseName: String,
        asPng: Boolean = false
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = if (asPng) "png" else "jpg"
            val mime = if (asPng) "image/png" else "image/jpeg"
            val format = if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val quality = if (asPng) 100 else 92
            val fileName = PathSecurityUtil.sanitizeFileName(baseName, ext, "PyraHole_Frame")
            val relPath = "${Environment.DIRECTORY_PICTURES}/${MediaStorageManager.FOLDER_NAME}"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create MediaStore image entry.")
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    if (!bitmap.compress(format, quality, out)) {
                        throw IllegalStateException("Failed to encode image.")
                    }
                    out.flush()
                } ?: throw IllegalStateException("Could not open image output stream.")
                val doneValues = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, doneValues, null, null)
                uri
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    MediaStorageManager.FOLDER_NAME
                ).apply { mkdirs() }
                val file = PathSecurityUtil.resolveInsideDirectory(dir, fileName)
                FileOutputStream(file).use { out ->
                    if (!bitmap.compress(format, quality, out)) {
                        throw IllegalStateException("Failed to encode image.")
                    }
                    out.flush()
                }
                Uri.fromFile(file)
            }
        }
    }
}
