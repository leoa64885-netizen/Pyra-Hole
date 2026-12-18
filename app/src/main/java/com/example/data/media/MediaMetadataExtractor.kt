package com.example.data.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.domain.model.MediaMetadataInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Extracts genuine technical metadata from local videos, audio, and images
 * using Android's MediaMetadataRetriever and MediaExtractor.
 */
object MediaMetadataExtractor {

    suspend fun inspect(context: Context, uri: Uri): Result<MediaMetadataInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Media"
                var sizeBytes = 0L
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }

                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                var durationMs = 0L
                var width = 0
                var height = 0
                var bitrateBps = 0L
                var rotation = 0
                var creationDate: String? = null
                var hasArtwork = false

                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                    rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    creationDate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.takeIf { it.isNotBlank() }
                    hasArtwork = retriever.embeddedPicture != null
                } catch (_: Throwable) {
                    // Continue to MediaExtractor fallback
                } finally {
                    runCatching { retriever.release() }
                }

                var videoCodec: String? = null
                var audioCodec: String? = null
                var fps = 0f
                var audioChannels = 0
                var sampleRateHz = 0

                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val trackMime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (trackMime.startsWith("video/") && videoCodec == null) {
                            videoCodec = trackMime
                            if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                                fps = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                                    .recoverCatching { fmt.getFloat(MediaFormat.KEY_FRAME_RATE) }
                                    .getOrDefault(0f)
                            }
                            if (width == 0 && fmt.containsKey(MediaFormat.KEY_WIDTH)) width = fmt.getInteger(MediaFormat.KEY_WIDTH)
                            if (height == 0 && fmt.containsKey(MediaFormat.KEY_HEIGHT)) height = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                        } else if (trackMime.startsWith("audio/") && audioCodec == null) {
                            audioCodec = trackMime
                            if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                audioChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRateHz = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                        }
                    }
                } catch (_: Throwable) {
                    // Non-container or image file
                } finally {
                    runCatching { extractor.release() }
                }

                val ext = displayName.substringAfterLast('.', "").uppercase()
                    .ifBlank { mimeType.substringAfter('/').uppercase() }

                MediaMetadataInfo(
                    displayName = displayName,
                    uriString = uri.toString(),
                    locationLabel = uri.authority ?: "Local Device",
                    sizeBytes = sizeBytes,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    fps = fps,
                    bitrateBps = bitrateBps,
                    mimeType = mimeType,
                    videoCodec = videoCodec,
                    audioCodec = audioCodec,
                    audioChannels = audioChannels,
                    sampleRateHz = sampleRateHz,
                    rotationDegrees = rotation,
                    containerFormat = ext,
                    creationDate = creationDate,
                    hasEmbeddedArtwork = hasArtwork
                )
            }
        }
}
