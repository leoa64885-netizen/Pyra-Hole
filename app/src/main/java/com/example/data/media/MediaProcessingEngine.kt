package com.example.data.media

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.TransformationRequest
import androidx.media3.transformer.Transformer
import com.example.core.error.AppError
import com.example.core.error.ErrorCategory
import com.example.core.error.LocalDiagnostics
import com.example.core.security.PathSecurityUtil
import com.example.data.database.MediaRecordDao
import com.example.data.database.MediaRecordEntity
import com.example.data.database.ProcessingJobDao
import com.example.data.database.ProcessingJobEntity
import com.example.data.storage.MediaStorageManager
import com.example.domain.model.LibraryCategory
import com.example.domain.model.ProcessingProgress
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

enum class CompressionPreset(val label: String, val targetHeight: Int, val estimatedRatio: Float) {
    BALANCED("Balanced (720p)", 720, 0.55f),
    SMALL("Compact (480p)", 480, 0.30f),
    HIGH("High Quality (1080p)", 1080, 0.78f)
}

enum class AspectRatioPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    LANDSCAPE_16_9("16:9", 16f / 9f),
    PORTRAIT_9_16("9:16", 9f / 16f),
    SQUARE_1_1("1:1", 1f)
}

data class MediaEditSpec(
    val inputUris: List<Uri>,
    val outputBaseName: String,
    val outputExtension: String = "mp4",
    val removeVideo: Boolean = false,
    val removeAudio: Boolean = false,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val targetHeight: Int? = null,
    val rotationDegrees: Float = 0f,
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.ORIGINAL,
    val speedFactor: Float = 1f,
    val textOverlay: String = "",
    val videoMimeType: String = MimeTypes.VIDEO_H264,
    val audioMimeType: String = MimeTypes.AUDIO_AAC,
    val toolName: String = "Media Processing"
)

/**
 * Shared on-device media processing engine powered by AndroidX Media3 Transformer.
 * Supports real format conversion, compression, trim, merge, rotate, crop/aspect ratio,
 * resize, speed change, mute, audio extraction, and text overlays with live progress and cancellation.
 */
@OptIn(UnstableApi::class)
class MediaProcessingEngine(
    private val context: Context,
    private val mediaStorageManager: MediaStorageManager,
    private val mediaRecordDao: MediaRecordDao,
    private val processingJobDao: ProcessingJobDao
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tempDir = File(context.cacheDir, "processing").apply { mkdirs() }

    private val _progress = MutableStateFlow(ProcessingProgress())
    val progress: StateFlow<ProcessingProgress> = _progress.asStateFlow()

    private var activeTransformer: Transformer? = null
    private var progressPollJob: Job? = null
    private var currentTempFile: File? = null
    private var currentJobId: Long = 0L

    fun startProcessing(spec: MediaEditSpec) {
        if (spec.inputUris.isEmpty()) return
        cancel()

        mainScope.launch {
            val availBytes = runCatching {
                val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
                stat.availableBlocksLong * stat.blockSizeLong
            }.getOrDefault(0L)
            if (availBytes in 1..25_000_000L) {
                _progress.value = ProcessingProgress(
                    toolName = spec.toolName,
                    isRunning = false,
                    error = AppError(
                        category = ErrorCategory.STORAGE,
                        technicalCode = "LOW_STORAGE",
                        title = "Insufficient Storage",
                        message = "Not enough free storage space to process this media file.",
                        possibleCause = "Device storage is nearly full.",
                        suggestedSolution = "Free at least 100 MB of space and try again.",
                        canRetry = true
                    )
                )
                return@launch
            }

            val inputSize = withContext(Dispatchers.IO) {
                spec.inputUris.sumOf { uri ->
                    runCatching {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
                    }.getOrDefault(0L).coerceAtLeast(0L)
                }
            }

            val jobEntity = ProcessingJobEntity(
                toolType = spec.toolName,
                inputUri = spec.inputUris.first().toString(),
                inputName = spec.outputBaseName,
                inputSizeBytes = inputSize,
                status = "RUNNING"
            )
            currentJobId = withContext(Dispatchers.IO) { processingJobDao.insert(jobEntity) }

            val tempOut = PathSecurityUtil.createSafeTempFile(tempDir, "proc", spec.outputExtension)
            currentTempFile = tempOut

            _progress.value = ProcessingProgress(
                jobId = currentJobId,
                toolName = spec.toolName,
                isRunning = true,
                progressFraction = 0.02f,
                statusText = "Preparing ${spec.toolName.lowercase()}...",
                inputSizeBytes = inputSize
            )

            try {
                val videoEffects = buildList<Effect> {
                    if (spec.rotationDegrees != 0f) {
                        add(ScaleAndRotateTransformation.Builder().setRotationDegrees(spec.rotationDegrees).build())
                    }
                    spec.targetHeight?.let { h ->
                        if (h > 0) add(Presentation.createForHeight(h))
                    }
                    spec.aspectRatio.ratio?.let { r ->
                        add(Presentation.createForAspectRatio(r, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                    }
                    if (spec.speedFactor != 1f && spec.speedFactor in 0.25f..4f) {
                        add(SpeedChangeEffect(spec.speedFactor))
                    }
                    if (spec.textOverlay.isNotBlank()) {
                        val spannable = SpannableString(spec.textOverlay.trim()).apply {
                            setSpan(ForegroundColorSpan(Color.WHITE), 0, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                            setSpan(RelativeSizeSpan(1.1f), 0, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        val overlay = TextOverlay.createStaticTextOverlay(spannable)
                        add(OverlayEffect(ImmutableList.of<TextureOverlay>(overlay)))
                    }
                }

                val editedItems = spec.inputUris.mapIndexed { idx, uri ->
                    val mediaItemBuilder = MediaItem.Builder().setUri(uri)
                    if (idx == 0 && (spec.trimStartMs > 0L || spec.trimEndMs > spec.trimStartMs)) {
                        val clipBuilder = MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(spec.trimStartMs.coerceAtLeast(0L))
                        if (spec.trimEndMs > spec.trimStartMs) {
                            clipBuilder.setEndPositionMs(spec.trimEndMs)
                        }
                        mediaItemBuilder.setClippingConfiguration(clipBuilder.build())
                    }
                    EditedMediaItem.Builder(mediaItemBuilder.build())
                        .setRemoveAudio(spec.removeAudio)
                        .setRemoveVideo(spec.removeVideo)
                        .setEffects(Effects(emptyList(), if (spec.removeVideo) emptyList() else videoEffects))
                        .build()
                }

                val composition = Composition.Builder(EditedMediaItemSequence(editedItems)).build()
                val reqBuilder = TransformationRequest.Builder()
                if (!spec.removeVideo) reqBuilder.setVideoMimeType(spec.videoMimeType)
                if (!spec.removeAudio) reqBuilder.setAudioMimeType(spec.audioMimeType)

                val transformer = Transformer.Builder(context)
                    .setTransformationRequest(reqBuilder.build())
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            progressPollJob?.cancel()
                            activeTransformer = null
                            mainScope.launch {
                                finalizeSuccess(tempOut, spec, inputSize)
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            progressPollJob?.cancel()
                            activeTransformer = null
                            runCatching { tempOut.delete() }
                            val msg = exportException.message ?: "Media processing failed."
                            LocalDiagnostics.error("MediaEngine", "${spec.toolName} error: $msg")
                            mainScope.launch {
                                withContext(Dispatchers.IO) {
                                    processingJobDao.update(
                                        jobEntity.copy(
                                            id = currentJobId,
                                            status = "FAILED",
                                            errorMessage = msg,
                                            completedAtMs = System.currentTimeMillis()
                                        )
                                    )
                                }
                                _progress.value = ProcessingProgress(
                                    jobId = currentJobId,
                                    toolName = spec.toolName,
                                    isRunning = false,
                                    inputSizeBytes = inputSize,
                                    error = AppError(
                                        category = ErrorCategory.MEDIA_PROCESSING,
                                        technicalCode = "TRANSFORM_${exportException.errorCode}",
                                        title = "${spec.toolName} Failed",
                                        message = msg,
                                        possibleCause = "Unsupported input codec, resolution, or hardware encoder constraint.",
                                        suggestedSolution = "Try a different preset, shorter clip, or compatible MP4 input.",
                                        canRetry = true,
                                        diagnostics = exportException.errorCodeName
                                    )
                                )
                            }
                        }
                    })
                    .build()

                activeTransformer = transformer
                transformer.start(composition, tempOut.absolutePath)

                // Poll real Media3 Transformer progress
                val holder = ProgressHolder()
                progressPollJob = mainScope.launch {
                    while (activeTransformer === transformer) {
                        val state = transformer.getProgress(holder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            val frac = (holder.progress / 100f).coerceIn(0f, 0.99f)
                            _progress.value = _progress.value.copy(
                                progressFraction = frac,
                                statusText = "${spec.toolName}… ${holder.progress}%"
                            )
                        }
                        delay(200L)
                    }
                }
            } catch (t: Throwable) {
                runCatching { tempOut.delete() }
                _progress.value = ProcessingProgress(
                    jobId = currentJobId,
                    toolName = spec.toolName,
                    isRunning = false,
                    error = AppError(
                        category = ErrorCategory.MEDIA_PROCESSING,
                        technicalCode = "PROCESSING_INIT_ERROR",
                        title = "Could Not Start ${spec.toolName}",
                        message = t.message ?: "Unexpected initialization error.",
                        possibleCause = "Invalid source URI or unsupported media configuration.",
                        suggestedSolution = "Re-select a valid local media file and try again.",
                        canRetry = true
                    )
                )
            }
        }
    }

    private suspend fun finalizeSuccess(tempOut: File, spec: MediaEditSpec, inputSize: Long) {
        try {
            if (!tempOut.exists() || tempOut.length() <= 0L) {
                throw IllegalStateException("Output file was empty.")
            }
            val outputSize = tempOut.length()
            val mime = if (spec.removeVideo) "audio/mp4" else "video/mp4"
            val ext = if (spec.removeVideo) "m4a" else "mp4"
            val savedUri = withContext(Dispatchers.IO) {
                val dest = mediaStorageManager.createPendingDestination(
                    rawTitle = spec.outputBaseName,
                    extension = ext,
                    mimeType = mime
                )
                FileInputStream(tempOut).use { input ->
                    mediaStorageManager.openOutputStream(dest).use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                        output.flush()
                    }
                }
                val uri = mediaStorageManager.commitPendingDestination(dest)
                mediaRecordDao.insert(
                    MediaRecordEntity(
                        uriString = uri.toString(),
                        title = spec.outputBaseName,
                        displayName = dest.displayName,
                        category = if (spec.removeVideo) LibraryCategory.AUDIO.name else LibraryCategory.VIDEO.name,
                        mimeType = dest.mimeType,
                        extension = ext,
                        sizeBytes = outputSize,
                        relativePath = dest.relativeLocation
                    )
                )
                runCatching { tempOut.delete() }
                uri
            }

            _progress.value = ProcessingProgress(
                jobId = currentJobId,
                toolName = spec.toolName,
                isRunning = false,
                progressFraction = 1f,
                statusText = "Saved ${spec.outputBaseName}.$ext",
                outputUriString = savedUri.toString(),
                outputSizeBytes = outputSize,
                inputSizeBytes = inputSize
            )
            LocalDiagnostics.info("MediaEngine", "${spec.toolName} completed: $outputSize bytes")
        } catch (t: Throwable) {
            runCatching { tempOut.delete() }
            _progress.value = ProcessingProgress(
                jobId = currentJobId,
                toolName = spec.toolName,
                isRunning = false,
                error = AppError(
                    category = ErrorCategory.STORAGE,
                    technicalCode = "SAVE_OUTPUT_FAILED",
                    title = "Could Not Save Output",
                    message = t.message ?: "Failed to save processed file.",
                    possibleCause = "Storage permission revoked or disk full.",
                    suggestedSolution = "Check available storage and try again.",
                    canRetry = true
                )
            )
        }
    }

    fun cancel() {
        progressPollJob?.cancel()
        progressPollJob = null
        activeTransformer?.cancel()
        activeTransformer = null
        currentTempFile?.let { runCatching { it.delete() } }
        currentTempFile = null
        if (_progress.value.isRunning) {
            _progress.value = _progress.value.copy(
                isRunning = false,
                statusText = "Cancelled"
            )
        }
    }

    fun resetProgress() {
        _progress.value = ProcessingProgress()
    }
}
