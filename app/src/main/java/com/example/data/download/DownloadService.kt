package com.example.data.download

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.data.storage.MediaStorageManager
import com.example.data.storage.PendingVideoDestination
import com.example.domain.model.DownloadResult
import com.example.domain.model.ExtractedMedia
import com.example.domain.model.ExtractionError
import com.example.domain.model.ExtractionErrorType
import com.example.domain.model.ExtractionProgress
import com.example.domain.model.ExtractionStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

interface DownloadService {
    suspend fun downloadMedia(media: ExtractedMedia): DownloadResult
    fun cancelDownload()
    fun observeProgress(): Flow<ExtractionProgress>
}

class OkHttpDownloadService(
    private val context: Context,
    private val mediaStorageManager: MediaStorageManager
) : DownloadService {

    companion object {
        private const val CHANNEL_ID = "black_hole_downloads"
        private const val NOTIFICATION_ID = 2041
        private const val MIN_VALID_BYTES = 1024L
        private val ALLOWED_MIME_PREFIXES = listOf("video/", "audio/", "application/octet-stream")
        private val ALLOWED_EXTENSIONS = setOf("mp4", "webm", "mov", "mkv", "m4v", "mp3", "m4a")
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _progress = MutableStateFlow(
        ExtractionProgress(
            stage = ExtractionStage.PREPARING_DOWNLOAD,
            progressFraction = 0f,
            statusText = "Waiting..."
        )
    )

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var cancelledByUser: Boolean = false

    override suspend fun downloadMedia(media: ExtractedMedia): DownloadResult =
        withContext(Dispatchers.IO) {
            val remoteUrl = media.downloadableUrl
            if (remoteUrl.isBlank()) {
                return@withContext DownloadResult.Failure(
                    ExtractionError(
                        type = ExtractionErrorType.BACKEND_UNAVAILABLE,
                        title = "Missing Stream URL",
                        message = "The backend did not return a downloadable stream URL.",
                        actionHint = "Verify the backend server status in Settings and tap Retry.",
                        canRetry = true
                    )
                )
            }

            val ext = media.fileExtension.lowercase().takeIf { it in ALLOWED_EXTENSIONS }
                ?: return@withContext DownloadResult.Failure(
                    ExtractionError(
                        type = ExtractionErrorType.INVALID_MEDIA_TYPE,
                        title = "Unsupported Media Format",
                        message = "Only supported video/audio formats can be saved.",
                        actionHint = "Verify the source link points to a valid media stream.",
                        canRetry = false
                    )
                )

            cancelledByUser = false
            var pendingDestination: PendingVideoDestination? = null

            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    return@withContext DownloadResult.Failure(
                        ExtractionError(
                            type = ExtractionErrorType.PERMISSION_DENIED,
                            title = "Storage Permission Needed",
                            message = "Android 9 and below require storage permission to write into Movies/${MediaStorageManager.FOLDER_NAME}.",
                            actionHint = "Grant storage permission and tap Retry.",
                            canRetry = true
                        )
                    )
                }

                _progress.value = ExtractionProgress(
                    stage = ExtractionStage.DOWNLOADING,
                    progressFraction = 0f,
                    statusText = "Connecting to media stream...",
                    platformName = media.platform.displayName,
                    mediaTitle = media.title,
                    isIndeterminate = true
                )

                val request = Request.Builder()
                    .url(remoteUrl)
                    .get()
                    .build()

                val call = client.newCall(request)
                activeCall = call

                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errBody = runCatching { response.body?.string() }.getOrNull().orEmpty()
                        val serverMsg = runCatching {
                            org.json.JSONObject(errBody).optString("error")
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        return@withContext DownloadResult.Failure(
                            ExtractionError(
                                type = ExtractionErrorType.NETWORK_FAILURE,
                                title = "Download Rejected (${response.code})",
                                message = serverMsg ?: "The media server returned an error status (${response.code}).",
                                actionHint = "Check that the backend is running with FFmpeg and tap Retry."
                            )
                        )
                    }

                    val body = response.body ?: return@withContext DownloadResult.Failure(
                        ExtractionError(
                            type = ExtractionErrorType.NETWORK_FAILURE,
                            title = "Empty Media Response",
                            message = "No media stream bytes were returned by the server.",
                            actionHint = "Tap Retry or test another media link."
                        )
                    )

                    val contentType = body.contentType()?.toString()?.lowercase()
                        ?: response.header("Content-Type")?.lowercase()
                        ?: media.mimeType
                    val mimeAllowed = ALLOWED_MIME_PREFIXES.any { contentType.startsWith(it) }
                    if (!mimeAllowed) {
                        return@withContext DownloadResult.Failure(
                            ExtractionError(
                                type = ExtractionErrorType.INVALID_MEDIA_TYPE,
                                title = "Invalid Media Content",
                                message = "The URL returned non-media content ($contentType).",
                                actionHint = "Make sure the URL points directly to a video file.",
                                canRetry = false
                            )
                        )
                    }

                    val resolvedMime = if (contentType.startsWith("video/") || contentType.startsWith("audio/")) {
                        contentType.substringBefore(';').trim()
                    } else {
                        media.mimeType
                    }

                    val totalBytes = body.contentLength()
                    pendingDestination = mediaStorageManager.createPendingDestination(
                        rawTitle = media.title,
                        extension = ext,
                        mimeType = resolvedMime
                    )

                    val destination = pendingDestination!!
                    var bytesReadTotal = 0L
                    var bytesAtLastWindow = 0L
                    var lastEmitMs = System.currentTimeMillis()
                    var smoothedSpeedBytesPerSec = 0f
                    val buffer = ByteArray(16 * 1024)

                    body.byteStream().use { input ->
                        mediaStorageManager.openOutputStream(destination).use { output ->
                            while (true) {
                                if (cancelledByUser || !coroutineContext.isActive) {
                                    throw CancellationException("Download cancelled")
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                bytesReadTotal += read

                                val now = System.currentTimeMillis()
                                val windowMs = now - lastEmitMs
                                if (windowMs >= 120L) {
                                    val deltaBytes = bytesReadTotal - bytesAtLastWindow
                                    val instantBps = (deltaBytes * 1000f) / windowMs.coerceAtLeast(1L)
                                    smoothedSpeedBytesPerSec = if (smoothedSpeedBytesPerSec <= 1f) {
                                        instantBps
                                    } else {
                                        smoothedSpeedBytesPerSec * 0.65f + instantBps * 0.35f
                                    }
                                    bytesAtLastWindow = bytesReadTotal
                                    lastEmitMs = now

                                    val speedBpsLong = smoothedSpeedBytesPerSec.toLong().coerceAtLeast(0L)
                                    val hasKnownLength = totalBytes > 0L
                                    val fraction = if (hasKnownLength) {
                                        (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                                    } else {
                                        0f
                                    }
                                    val status = formatTransferStatus(bytesReadTotal, totalBytes, speedBpsLong)
                                    _progress.value = ExtractionProgress(
                                        stage = ExtractionStage.DOWNLOADING,
                                        progressFraction = fraction,
                                        statusText = status,
                                        platformName = media.platform.displayName,
                                        mediaTitle = destination.displayName,
                                        bytesTransferred = bytesReadTotal,
                                        totalBytes = totalBytes,
                                        transferSpeedBytesPerSec = speedBpsLong,
                                        isIndeterminate = !hasKnownLength
                                    )
                                    updateNotification(
                                        title = destination.displayName,
                                        status = status,
                                        percent = (fraction * 100).toInt(),
                                        indeterminate = !hasKnownLength
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    if (bytesReadTotal < MIN_VALID_BYTES) {
                        mediaStorageManager.abortPendingDestination(destination)
                        return@withContext DownloadResult.Failure(
                            ExtractionError(
                                type = ExtractionErrorType.INVALID_MEDIA_TYPE,
                                title = "Incomplete Media File",
                                message = "The downloaded file was too small to be valid video data.",
                                actionHint = "Tap Retry or verify the source stream URL."
                            )
                        )
                    }

                    _progress.value = ExtractionProgress(
                        stage = ExtractionStage.SAVING_TO_DEVICE,
                        progressFraction = 0.98f,
                        statusText = "Saving to Movies/${MediaStorageManager.FOLDER_NAME}...",
                        platformName = media.platform.displayName,
                        mediaTitle = destination.displayName,
                        bytesTransferred = bytesReadTotal,
                        totalBytes = totalBytes
                    )

                    val savedUri = mediaStorageManager.commitPendingDestination(destination)
                    clearNotification()

                    _progress.value = ExtractionProgress(
                        stage = ExtractionStage.COMPLETED,
                        progressFraction = 1.0f,
                        statusText = "Saved ${destination.displayName}",
                        platformName = media.platform.displayName,
                        mediaTitle = destination.displayName,
                        bytesTransferred = bytesReadTotal,
                        totalBytes = bytesReadTotal
                    )

                    DownloadResult.Success(
                        contentUri = savedUri,
                        displayName = destination.displayName,
                        sizeBytes = bytesReadTotal,
                        relativeLocation = destination.relativeLocation,
                        mimeType = destination.mimeType,
                        selectedQuality = media.selectedQuality
                    )
                }
            } catch (e: CancellationException) {
                pendingDestination?.let { mediaStorageManager.abortPendingDestination(it) }
                clearNotification()
                DownloadResult.Cancelled
            } catch (e: UnknownHostException) {
                pendingDestination?.let { mediaStorageManager.abortPendingDestination(it) }
                clearNotification()
                DownloadResult.Failure(
                    ExtractionError(
                        type = ExtractionErrorType.NETWORK_FAILURE,
                        title = "Network Unreachable",
                        message = "Could not connect to the media server.",
                        actionHint = "Check your internet connection and tap Retry."
                    )
                )
            } catch (e: SocketTimeoutException) {
                pendingDestination?.let { mediaStorageManager.abortPendingDestination(it) }
                clearNotification()
                DownloadResult.Failure(
                    ExtractionError(
                        type = ExtractionErrorType.NETWORK_FAILURE,
                        title = "Download Timed Out",
                        message = "The media server stopped responding during download.",
                        actionHint = "Tap Retry when your connection stabilizes."
                    )
                )
            } catch (e: UnknownServiceException) {
                pendingDestination?.let { mediaStorageManager.abortPendingDestination(it) }
                clearNotification()
                DownloadResult.Failure(
                    ExtractionError(
                        type = ExtractionErrorType.NETWORK_FAILURE,
                        title = "HTTP Stream Blocked",
                        message = "Cleartext HTTP streams are blocked in release builds. Use a debug build for LAN HTTP or configure an HTTPS backend.",
                        actionHint = "Switch to HTTPS in Settings or use a debug build on Wi-Fi.",
                        canRetry = false
                    )
                )
            } catch (e: IOException) {
                pendingDestination?.let { mediaStorageManager.abortPendingDestination(it) }
                clearNotification()
                if (cancelledByUser) {
                    DownloadResult.Cancelled
                } else {
                    DownloadResult.Failure(
                        ExtractionError(
                            type = ExtractionErrorType.NETWORK_FAILURE,
                            title = "Download Interrupted",
                            message = "The file stream was interrupted before completion.",
                            actionHint = "Tap Retry to restart the download."
                        )
                    )
                }
            } catch (e: Exception) {
                pendingDestination?.let { mediaStorageManager.abortPendingDestination(it) }
                clearNotification()
                DownloadResult.Failure(
                    ExtractionError(
                        type = ExtractionErrorType.STORAGE_ERROR,
                        title = "Unable to Save Video",
                        message = "Could not write the media file to device storage.",
                        actionHint = "Check available device storage and tap Retry."
                    )
                )
            } finally {
                activeCall = null
            }
        }

    override fun cancelDownload() {
        cancelledByUser = true
        activeCall?.cancel()
    }

    override fun observeProgress(): Flow<ExtractionProgress> = _progress.asStateFlow()

    private fun formatTransferStatus(
        bytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long = 0L
    ): String {
        val mbRead = bytes / (1024f * 1024f)
        val base = if (totalBytes > 0L) {
            val mbTotal = totalBytes / (1024f * 1024f)
            String.format("%.1f MB / %.1f MB", mbRead, mbTotal)
        } else {
            String.format("%.1f MB transferred", mbRead)
        }
        return when {
            speedBytesPerSec >= 1_048_576L -> {
                val mbps = speedBytesPerSec / (1024f * 1024f)
                String.format("%s · %.1f MB/s", base, mbps)
            }
            speedBytesPerSec >= 1024L -> {
                val kbps = speedBytesPerSec / 1024L
                "$base · $kbps KB/s"
            }
            else -> base
        }
    }

    private fun updateNotification(title: String, status: String, percent: Int, indeterminate: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Media Downloads",
                    NotificationManager.IMPORTANCE_LOW
                )
                manager.createNotificationChannel(channel)
            }
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(status)
                .setProgress(100, percent.coerceIn(0, 100), indeterminate)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun clearNotification() {
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(NOTIFICATION_ID)
        }
    }
}
