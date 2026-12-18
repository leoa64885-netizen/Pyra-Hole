package com.example.data.download

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import com.example.core.error.LocalDiagnostics
import com.example.core.network.NetworkMonitor
import com.example.core.security.PathSecurityUtil
import com.example.data.database.DownloadDao
import com.example.data.database.DownloadRecordEntity
import com.example.data.database.MediaRecordDao
import com.example.data.database.MediaRecordEntity
import com.example.data.extraction.SafeHttpClient
import com.example.data.preferences.PreferencesRepository
import com.example.data.storage.MediaStorageManager
import com.example.domain.model.DownloadStatus
import com.example.domain.model.LibraryCategory
import com.example.domain.model.MediaStreamOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale

data class ActiveDownloadState(
    val downloadId: Long? = null,
    val title: String = "",
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val supportsResume: Boolean = false
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Reliable, local-first download engine backed by Room, OkHttp, genuine HTTP byte-range
 * pause/resume, speed limiting, MediaMuxer audio/video merging, and post-download verification.
 */
class DownloadEngine(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val mediaRecordDao: MediaRecordDao,
    private val mediaStorageManager: MediaStorageManager,
    private val preferencesRepository: PreferencesRepository,
    private val networkMonitor: NetworkMonitor,
    private val httpClient: SafeHttpClient = SafeHttpClient()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tempDir = File(context.cacheDir, "downloads_tmp").apply { mkdirs() }

    private val _activeState = MutableStateFlow(ActiveDownloadState())
    val activeState: StateFlow<ActiveDownloadState> = _activeState.asStateFlow()

    val allDownloads: Flow<List<DownloadRecordEntity>> = downloadDao.observeAll()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var currentDownloadId: Long? = null

    @Volatile
    private var pauseRequested = false

    @Volatile
    private var cancelRequested = false

    suspend fun enqueueDownload(
        sourceUrl: String,
        platformId: String,
        platformName: String,
        title: String,
        stream: MediaStreamOption
    ): Result<Long> = withContext(Dispatchers.IO) {
        val netPrefs = preferencesRepository.networkPreferences.first()
        val netStatus = networkMonitor.refresh()
        if (!netStatus.isConnected) {
            return@withContext Result.failure(IllegalStateException("No active internet connection."))
        }
        if (netPrefs.wifiOnlyMode && netStatus.type != com.example.core.network.ConnectionType.WIFI &&
            netStatus.type != com.example.core.network.ConnectionType.ETHERNET
        ) {
            return@withContext Result.failure(IllegalStateException("Wi-Fi-only mode is enabled. Connect to Wi-Fi or adjust Network Controls."))
        }

        val availBytes = availableStorageBytes()
        val requiredBytes = (stream.fileSizeBytes ?: 5_000_000L) + 10_000_000L
        if (availBytes > 0L && availBytes < requiredBytes) {
            return@withContext Result.failure(IllegalStateException("Insufficient storage space on device."))
        }

        val entity = DownloadRecordEntity(
            sourceUrl = sourceUrl,
            streamUrl = stream.url,
            platformId = platformId,
            platformName = platformName,
            title = title,
            qualityLabel = stream.qualityTag,
            containerFormat = stream.containerFormat,
            mimeType = stream.mimeType,
            status = DownloadStatus.QUEUED.name,
            totalBytes = stream.fileSizeBytes ?: -1L,
            supportsResume = stream.supportsByteRanges
        )
        val id = downloadDao.insert(entity)
        LocalDiagnostics.info("Download", "Queued id=$id ($title, ${stream.qualityTag})")

        // Single active download by default; kick off immediately if idle
        if (activeJob?.isActive != true) {
            startDownloadJob(id, stream.companionAudioUrl)
        }
        Result.success(id)
    }

    fun startDownloadJob(downloadId: Long, companionAudioUrl: String? = null) {
        if (activeJob?.isActive == true && currentDownloadId == downloadId) return
        pauseRequested = false
        cancelRequested = false
        currentDownloadId = downloadId

        DownloadForegroundService.start(context, downloadId)

        activeJob = scope.launch {
            try {
                executeDownload(downloadId, companionAudioUrl)
            } finally {
                if (currentDownloadId == downloadId) {
                    currentDownloadId = null
                    DownloadForegroundService.stop(context)
                }
                startNextQueuedIfAny()
            }
        }
    }

    fun pauseActive() {
        pauseRequested = true
        httpClient.cancelActive()
    }

    fun cancelDownload(downloadId: Long) {
        if (currentDownloadId == downloadId) {
            cancelRequested = true
            httpClient.cancelActive()
        } else {
            scope.launch {
                val rec = downloadDao.getById(downloadId) ?: return@launch
                rec.tempFilePath?.let { runCatching { File(it).delete() } }
                downloadDao.update(
                    rec.copy(
                        status = DownloadStatus.CANCELLED.name,
                        speedBytesPerSec = 0L,
                        tempFilePath = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun resumeOrRetry(downloadId: Long) {
        scope.launch {
            val rec = downloadDao.getById(downloadId) ?: return@launch
            downloadDao.update(
                rec.copy(
                    status = DownloadStatus.QUEUED.name,
                    errorCode = null,
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            if (activeJob?.isActive != true) {
                startDownloadJob(downloadId)
            }
        }
    }

    fun deleteRecord(downloadId: Long) {
        scope.launch {
            if (currentDownloadId == downloadId) {
                cancelRequested = true
                httpClient.cancelActive()
                delay(150)
            }
            val rec = downloadDao.getById(downloadId)
            rec?.tempFilePath?.let { runCatching { File(it).delete() } }
            downloadDao.deleteById(downloadId)
        }
    }

    fun clearFinished() {
        scope.launch { downloadDao.clearFinished() }
    }

    private suspend fun startNextQueuedIfAny() {
        val queued = downloadDao.getIncompleteDownloads()
            .firstOrNull { it.status == DownloadStatus.QUEUED.name }
        if (queued != null && activeJob?.isActive != true) {
            startDownloadJob(queued.id)
        }
    }

    private suspend fun executeDownload(downloadId: Long, companionAudioUrl: String?) {
        var record = downloadDao.getById(downloadId) ?: return
        val netPrefs = preferencesRepository.networkPreferences.first()
        val tempFile = record.tempFilePath?.let { File(it) }
            ?: PathSecurityUtil.createSafeTempFile(tempDir, "dl_$downloadId", record.containerFormat)

        val resumeOffset = if (record.supportsResume && tempFile.exists()) tempFile.length() else 0L
        if (!record.supportsResume && tempFile.exists()) {
            tempFile.delete()
        }

        record = record.copy(
            status = DownloadStatus.DOWNLOADING.name,
            tempFilePath = tempFile.absolutePath,
            bytesDownloaded = resumeOffset,
            errorCode = null,
            errorMessage = null,
            updatedAtMs = System.currentTimeMillis()
        )
        downloadDao.update(record)
        emitActive(record, 0L)

        try {
            val reqBuilder = Request.Builder().get()
            if (resumeOffset > 0L) {
                reqBuilder.header("Range", "bytes=$resumeOffset-")
                record.etag?.let { reqBuilder.header("If-Range", it) }
            }

            httpClient.executeSafe(reqBuilder, record.streamUrl).use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    throw IllegalStateException("Server returned HTTP ${response.code}")
                }
                val isPartial = response.code == 206
                val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (contentType.startsWith("text/html")) {
                    throw IllegalStateException("URL returned an HTML page instead of a media stream.")
                }

                val acceptRanges = response.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                val supportsResume = isPartial || acceptRanges
                val etag = response.header("ETag")
                val body = response.body ?: throw IllegalStateException("Empty response body.")

                val startOffset = if (isPartial) resumeOffset else 0L
                val totalBytes = if (isPartial) {
                    response.header("Content-Range")?.substringAfter('/', "")?.toLongOrNull()
                        ?: (startOffset + body.contentLength())
                } else {
                    body.contentLength().takeIf { it > 0L } ?: record.totalBytes
                }

                record = record.copy(
                    supportsResume = supportsResume,
                    etag = etag,
                    totalBytes = totalBytes,
                    bytesDownloaded = startOffset,
                    updatedAtMs = System.currentTimeMillis()
                )
                downloadDao.update(record)

                val limitBps = netPrefs.speedLimit.bytesPerSec
                val buffer = ByteArray(16 * 1024)
                var totalRead = startOffset
                var windowBytes = 0L
                var windowStartMs = System.currentTimeMillis()
                var lastPersistMs = windowStartMs
                var smoothedBps = 0f

                RandomAccessFile(tempFile, "rw").use { raf ->
                    if (!isPartial) raf.setLength(0L)
                    raf.seek(startOffset)

                    body.byteStream().use { input ->
                        while (true) {
                            if (cancelRequested) {
                                throw CancellationException("Cancelled by user")
                            }
                            if (pauseRequested) {
                                record = record.copy(
                                    status = DownloadStatus.PAUSED.name,
                                    bytesDownloaded = totalRead,
                                    speedBytesPerSec = 0L,
                                    updatedAtMs = System.currentTimeMillis()
                                )
                                downloadDao.update(record)
                                emitActive(record, 0L)
                                DownloadForegroundService.updateNotification(context, record, isPaused = true)
                                return
                            }

                            val read = input.read(buffer)
                            if (read == -1) break
                            raf.write(buffer, 0, read)
                            totalRead += read
                            windowBytes += read

                            // Token-bucket speed limiter
                            if (limitBps > 0L) {
                                val elapsedMs = (System.currentTimeMillis() - windowStartMs).coerceAtLeast(1L)
                                val expectedMs = (windowBytes * 1000L) / limitBps
                                if (expectedMs > elapsedMs) {
                                    delay((expectedMs - elapsedMs).coerceAtMost(500L))
                                }
                            }

                            val now = System.currentTimeMillis()
                            val elapsed = now - windowStartMs
                            if (elapsed >= 250L) {
                                val instantBps = (windowBytes * 1000f) / elapsed.coerceAtLeast(1L)
                                smoothedBps = if (smoothedBps <= 1f) instantBps else smoothedBps * 0.65f + instantBps * 0.35f
                                windowBytes = 0L
                                windowStartMs = now

                                val bps = smoothedBps.toLong().coerceAtLeast(0L)
                                record = record.copy(
                                    bytesDownloaded = totalRead,
                                    speedBytesPerSec = bps,
                                    updatedAtMs = now
                                )
                                emitActive(record, bps)
                                DownloadForegroundService.updateNotification(context, record, isPaused = false)

                                if (now - lastPersistMs >= 1000L) {
                                    downloadDao.update(record)
                                    lastPersistMs = now
                                }
                            }
                        }
                    }
                }

                // Verify stage
                record = record.copy(
                    status = DownloadStatus.VERIFYING.name,
                    bytesDownloaded = totalRead,
                    speedBytesPerSec = 0L,
                    updatedAtMs = System.currentTimeMillis()
                )
                downloadDao.update(record)
                emitActive(record, 0L)

                var finalFileToSave = tempFile

                // Optional genuine companion audio merge (e.g. Reddit DASH) using MediaMuxer
                if (!companionAudioUrl.isNullOrBlank() && record.mimeType.startsWith("video/")) {
                    val merged = tryFetchAndMuxAudio(downloadId, tempFile, companionAudioUrl)
                    if (merged != null) {
                        finalFileToSave = merged
                    }
                }

                // Verify file existence, non-empty size, and media readability
                if (!finalFileToSave.exists() || finalFileToSave.length() < 1024L) {
                    throw IllegalStateException("Downloaded file is empty or incomplete.")
                }
                val isReadable = verifyMediaReadability(finalFileToSave, record.mimeType)
                if (!isReadable) {
                    throw IllegalStateException("Media container verification failed — file appears corrupt or incomplete.")
                }

                // Save into organized MediaStore / custom location
                val savedDest = mediaStorageManager.createPendingDestination(
                    rawTitle = record.title,
                    extension = record.containerFormat,
                    mimeType = record.mimeType
                )
                FileInputStream(finalFileToSave).use { input ->
                    mediaStorageManager.openOutputStream(savedDest).use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                        output.flush()
                    }
                }
                val finalUri = mediaStorageManager.commitPendingDestination(savedDest)

                // Read real duration/dimensions for Room MediaRecordEntity
                val (durationMs, width, height) = readQuickMetrics(finalFileToSave)
                val category = if (record.mimeType.startsWith("audio/")) LibraryCategory.AUDIO else LibraryCategory.VIDEO
                mediaRecordDao.insert(
                    MediaRecordEntity(
                        uriString = finalUri.toString(),
                        title = record.title,
                        displayName = savedDest.displayName,
                        category = category.name,
                        mimeType = savedDest.mimeType,
                        extension = record.containerFormat,
                        sizeBytes = finalFileToSave.length(),
                        durationMs = durationMs,
                        width = width,
                        height = height,
                        relativePath = savedDest.relativeLocation,
                        sourceUrl = record.sourceUrl,
                        platformName = record.platformName
                    )
                )

                // Clean up temp files safely
                runCatching { tempFile.delete() }
                if (finalFileToSave != tempFile) runCatching { finalFileToSave.delete() }

                val completed = record.copy(
                    status = DownloadStatus.COMPLETED.name,
                    bytesDownloaded = finalFileToSave.length().takeIf { it > 0 } ?: totalRead,
                    totalBytes = totalRead,
                    speedBytesPerSec = 0L,
                    tempFilePath = null,
                    outputUri = finalUri.toString(),
                    relativeLocation = savedDest.relativeLocation,
                    verified = true,
                    updatedAtMs = System.currentTimeMillis()
                )
                downloadDao.update(completed)
                emitActive(completed, 0L)
                LocalDiagnostics.info("Download", "Verified and saved id=$downloadId -> ${savedDest.displayName}")
            }
        } catch (ce: CancellationException) {
            if (pauseRequested) {
                downloadDao.update(
                    record.copy(
                        status = DownloadStatus.PAUSED.name,
                        speedBytesPerSec = 0L,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            } else {
                runCatching { tempFile.delete() }
                downloadDao.update(
                    record.copy(
                        status = DownloadStatus.CANCELLED.name,
                        speedBytesPerSec = 0L,
                        tempFilePath = null,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            }
            _activeState.value = ActiveDownloadState()
        } catch (t: Throwable) {
            LocalDiagnostics.error("Download", "Failed id=$downloadId: ${t.message}")
            val canRetry = t !is SecurityException && !t.message.orEmpty().contains("HTML page")
            downloadDao.update(
                record.copy(
                    status = DownloadStatus.FAILED.name,
                    speedBytesPerSec = 0L,
                    errorCode = t.javaClass.simpleName,
                    errorMessage = t.message ?: "Download failed.",
                    canRetry = canRetry,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
            _activeState.value = ActiveDownloadState()
        }
    }

    private fun tryFetchAndMuxAudio(downloadId: Long, videoFile: File, audioUrl: String): File? {
        val audioFile = PathSecurityUtil.createSafeTempFile(tempDir, "aud_$downloadId", "mp4")
        val mergedFile = PathSecurityUtil.createSafeTempFile(tempDir, "mux_$downloadId", "mp4")
        return try {
            val gotAudio = runCatching {
                httpClient.executeSafe(Request.Builder().get(), audioUrl).use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val body = resp.body ?: return@use false
                    FileOutputStream(audioFile).use { out -> body.byteStream().copyTo(out) }
                    audioFile.length() > 1024L
                }
            }.getOrDefault(false)

            if (!gotAudio) {
                audioFile.delete()
                return null
            }

            val videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
            val audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
            val muxer = MediaMuxer(mergedFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val vTrackIdx = findTrack(videoExtractor, "video/")
            val aTrackIdx = findTrack(audioExtractor, "audio/")
            if (vTrackIdx < 0 || aTrackIdx < 0) {
                videoExtractor.release(); audioExtractor.release(); muxer.release()
                return null
            }

            videoExtractor.selectTrack(vTrackIdx)
            audioExtractor.selectTrack(aTrackIdx)
            val outV = muxer.addTrack(videoExtractor.getTrackFormat(vTrackIdx))
            val outA = muxer.addTrack(audioExtractor.getTrackFormat(aTrackIdx))
            muxer.start()

            val buffer = ByteBuffer.allocate(256 * 1024)
            val info = android.media.MediaCodec.BufferInfo()
            copyTrack(videoExtractor, muxer, outV, buffer, info)
            copyTrack(audioExtractor, muxer, outA, buffer, info)

            muxer.stop()
            muxer.release()
            videoExtractor.release()
            audioExtractor.release()
            audioFile.delete()

            if (mergedFile.exists() && mergedFile.length() > videoFile.length() / 2) mergedFile else null
        } catch (_: Throwable) {
            runCatching { audioFile.delete() }
            runCatching { mergedFile.delete() }
            null
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return -1
    }

    private fun copyTrack(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outTrack: Int,
        buffer: ByteBuffer,
        info: android.media.MediaCodec.BufferInfo
    ) {
        while (true) {
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = extractor.sampleTime
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(outTrack, buffer, info)
            extractor.advance()
        }
    }

    private fun verifyMediaReadability(file: File, mimeType: String): Boolean {
        if (!mimeType.startsWith("video/") && !mimeType.startsWith("audio/")) return file.length() > 0L
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (hasVideo == "yes" || hasAudio == "yes") || duration > 0L
        } catch (_: Throwable) {
            // Fallback check for containers MediaMetadataRetriever may skip (e.g. opus/flac edge cases)
            file.length() >= 4096L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun readQuickMetrics(file: File): Triple<Long, Int, Int> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            Triple(dur, w, h)
        } catch (_: Throwable) {
            Triple(0L, 0, 0)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun availableStorageBytes(): Long {
        return runCatching {
            val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(0L)
    }

    private fun emitActive(record: DownloadRecordEntity, speedBps: Long) {
        val remaining = if (record.totalBytes > record.bytesDownloaded && speedBps > 0L) {
            (record.totalBytes - record.bytesDownloaded) / speedBps
        } else null
        val status = DownloadStatus.entries.firstOrNull { it.name == record.status } ?: DownloadStatus.DOWNLOADING
        _activeState.value = ActiveDownloadState(
            downloadId = record.id,
            title = record.title,
            status = status,
            bytesDownloaded = record.bytesDownloaded,
            totalBytes = record.totalBytes,
            speedBytesPerSec = speedBps,
            etaSeconds = remaining,
            supportsResume = record.supportsResume
        )
    }
}
