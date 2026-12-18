package com.example.ui.viewmodel

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.view.Window
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.clipboard.ClipboardHelper
import com.example.data.detector.PlatformDetector
import com.example.data.detector.UrlValidationResult
import com.example.data.download.DownloadService
import com.example.data.download.OkHttpDownloadService
import com.example.data.extraction.BackendConfig
import com.example.data.extraction.ExtractionService
import com.example.data.extraction.QualityUnavailableException
import com.example.data.extraction.RemoteExtractionService
import com.example.data.notification.PyraNotificationHelper
import com.example.data.preferences.AppThemeAccent
import com.example.data.preferences.PreferencesRepository
import com.example.data.preferences.VideoQualityOption
import com.example.data.storage.DeleteVideoOutcome
import com.example.data.storage.MediaStorageManager
import com.example.data.storage.VideoLibraryRepository
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.BackendFormatOption
import com.example.domain.model.BackendHealthStatus
import com.example.domain.model.DownloadResult
import com.example.domain.model.ExtractionError
import com.example.domain.model.ExtractionErrorType
import com.example.domain.model.ExtractionProgress
import com.example.domain.model.ExtractionRequest
import com.example.domain.model.ExtractionStage
import com.example.domain.model.LocalVideoItem
import com.example.domain.model.PerformanceSnapshot
import com.example.domain.model.RequestSource
import com.example.performance.AdaptiveGraphicsManager
import com.example.performance.AdaptivePerformanceManager
import com.example.performance.GraphicsCapabilities
import com.example.performance.GraphicsQualityProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed class PipelineDestination {
    data object Idle : PipelineDestination()
    data object Processing : PipelineDestination()
    data class SelectQuality(
        val title: String,
        val requestedQualityLabel: String,
        val availableFormats: List<BackendFormatOption>
    ) : PipelineDestination()
    data class CompletedReal(val result: DownloadResult.Success) : PipelineDestination()
    data class Error(val error: ExtractionError) : PipelineDestination()
}

sealed class BackendConnectionState {
    data object Idle : BackendConnectionState()
    data object Checking : BackendConnectionState()
    data class Connected(val status: BackendHealthStatus) : BackendConnectionState()
    data class Failed(val message: String) : BackendConnectionState()
}

data class HomeUiState(
    val showSplash: Boolean = true,
    val isActivating: Boolean = false,
    val homeNotice: String? = null,
    val showPermissionRationale: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val mediaStorageManager = MediaStorageManager(appContext)
    private val libraryRepository = VideoLibraryRepository(mediaStorageManager)
    private val preferencesRepository = PreferencesRepository(appContext)
    private val extractionService: ExtractionService = RemoteExtractionService(
        backendUrlProvider = { preferencesRepository.backendUrl.first() }
    )
    private val downloadService: DownloadService = OkHttpDownloadService(appContext, mediaStorageManager)
    val performanceManager = AdaptivePerformanceManager(appContext)
    val adaptiveGraphicsManager = AdaptiveGraphicsManager(appContext, performanceManager)

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _pipelineState = MutableStateFlow<PipelineDestination>(PipelineDestination.Idle)
    val pipelineState: StateFlow<PipelineDestination> = _pipelineState.asStateFlow()

    private val _progressState = MutableStateFlow(
        ExtractionProgress(
            stage = ExtractionStage.DETECTING_URL,
            progressFraction = 0f,
            statusText = "Ready"
        )
    )
    val progressState: StateFlow<ExtractionProgress> = _progressState.asStateFlow()

    private val _backendConnectionState = MutableStateFlow<BackendConnectionState>(BackendConnectionState.Idle)
    val backendConnectionState: StateFlow<BackendConnectionState> = _backendConnectionState.asStateFlow()

    val libraryState = libraryRepository.state
    val performanceSnapshot: StateFlow<PerformanceSnapshot> = performanceManager.snapshot
    val graphicsProfile: StateFlow<GraphicsQualityProfile> = adaptiveGraphicsManager.profile
    val graphicsCapabilities: StateFlow<GraphicsCapabilities> = adaptiveGraphicsManager.capabilities

    val themeAccent: StateFlow<AppThemeAccent> = preferencesRepository.themeAccent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppThemeAccent.ORANGE)

    val videoQuality: StateFlow<VideoQualityOption> = preferencesRepository.videoQuality
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VideoQualityOption.P1080)

    val backendUrl: StateFlow<String> = preferencesRepository.backendUrl
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    fun setThemeAccent(accent: AppThemeAccent) {
        viewModelScope.launch {
            preferencesRepository.setThemeAccent(accent)
        }
    }

    fun setVideoQuality(quality: VideoQualityOption) {
        viewModelScope.launch {
            preferencesRepository.setVideoQuality(quality)
        }
    }

    fun saveAndTestBackendUrl(rawInput: String) {
        viewModelScope.launch {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) {
                preferencesRepository.setBackendUrl("")
                _backendConnectionState.value = BackendConnectionState.Failed(
                    "Enter your laptop's Wi-Fi IP or backend URL (e.g. 192.168.1.42:8765)."
                )
                return@launch
            }
            val normalized = BackendConfig.normalizeBackendUrl(trimmed)
            if (normalized == null) {
                _backendConnectionState.value = BackendConnectionState.Failed(
                    "Invalid server address. Use an IP or URL like 192.168.1.42 or http://192.168.1.42:8765."
                )
                return@launch
            }
            preferencesRepository.setBackendUrl(normalized)
            _backendConnectionState.value = BackendConnectionState.Checking
            extractionService.checkHealth(normalized)
                .onSuccess { health ->
                    _backendConnectionState.value = BackendConnectionState.Connected(health)
                }
                .onFailure { err ->
                    val mapped = extractionService.handleExtractionError(err)
                    _backendConnectionState.value = BackendConnectionState.Failed(mapped.message)
                }
        }
    }

    fun checkSavedBackendHealth() {
        viewModelScope.launch {
            val current = preferencesRepository.backendUrl.first().trim()
            if (current.isEmpty()) {
                _backendConnectionState.value = BackendConnectionState.Idle
                return@launch
            }
            _backendConnectionState.value = BackendConnectionState.Checking
            extractionService.checkHealth(current)
                .onSuccess { health ->
                    _backendConnectionState.value = BackendConnectionState.Connected(health)
                }
                .onFailure { err ->
                    val mapped = extractionService.handleExtractionError(err)
                    _backendConnectionState.value = BackendConnectionState.Failed(mapped.message)
                }
        }
    }

    private val _storageInfo = MutableStateFlow<MediaStorageManager.StorageInfo?>(null)
    val storageInfo: StateFlow<MediaStorageManager.StorageInfo?> = _storageInfo.asStateFlow()

    fun loadStorageInfo() {
        viewModelScope.launch {
            _storageInfo.value = mediaStorageManager.getStorageInfo()
        }
    }

    private val _uiEvents = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val uiEvents: SharedFlow<UiEvent> = _uiEvents.asSharedFlow()

    sealed class UiEvent {
        data class ShowSnackbar(val message: String) : UiEvent()
        data class LaunchVideoIntent(val intent: Intent) : UiEvent()
        data class RequestDeleteConsent(val intentSender: IntentSender, val item: LocalVideoItem) : UiEvent()
    }

    private var activeJob: Job? = null
    private var lastRequest: ExtractionRequest? = null
    private var pendingPayload: RemoteExtractionService.AnalyzedMediaPayload? = null
    private var pendingDeleteItem: LocalVideoItem? = null
    private var isClipListenerRegistered: Boolean = false

    private val primaryClipListener = ClipboardManager.OnPrimaryClipChangedListener {
        // Foreground clip notification hook; extraction triggers only on user tap
    }

    init {
        preferencesRepository.animationQualityMode
            .onEach { mode -> adaptiveGraphicsManager.setConfiguredMode(mode) }
            .launchIn(viewModelScope)

        performanceManager.snapshot
            .onEach { snap -> adaptiveGraphicsManager.refreshProfileForTier(snap.effectiveTier) }
            .launchIn(viewModelScope)

        extractionService.observeProgress()
            .onEach { progress ->
                if (activeJob?.isActive == true && progress.stage.ordinal < ExtractionStage.DOWNLOADING.ordinal) {
                    _progressState.value = progress
                }
            }
            .launchIn(viewModelScope)

        downloadService.observeProgress()
            .onEach { progress ->
                if (activeJob?.isActive == true && progress.stage.ordinal >= ExtractionStage.DOWNLOADING.ordinal) {
                    _progressState.value = progress
                }
            }
            .launchIn(viewModelScope)

        viewModelScope.launch {
            val seen = preferencesRepository.hasSeenPermissionRationale.first()
            if (!seen) {
                delay(2000L)
                _homeState.update { it.copy(showPermissionRationale = true) }
            }
        }
    }

    fun onSplashFinished() {
        _homeState.update { it.copy(showSplash = false) }
    }

    fun dismissPermissionRationale(accepted: Boolean) {
        _homeState.update { it.copy(showPermissionRationale = false) }
        viewModelScope.launch {
            preferencesRepository.markPermissionRationaleShown()
        }
        if (!accepted) {
            _homeState.update {
                it.copy(homeNotice = "Notifications declined. Downloads still save to Movies/Pyra Hole.")
            }
        }
    }

    fun onAppForegrounded(window: Window?) {
        adaptiveGraphicsManager.startMonitoring(window)
        if (!isClipListenerRegistered) {
            isClipListenerRegistered = ClipboardHelper.registerClipChangedListener(appContext, primaryClipListener)
        }
    }

    fun onAppBackgrounded() {
        if (isClipListenerRegistered) {
            ClipboardHelper.unregisterClipChangedListener(appContext, primaryClipListener)
            isClipListenerRegistered = false
        }
        adaptiveGraphicsManager.stopMonitoring()
    }

    fun clearHomeNotice() {
        _homeState.update { it.copy(homeNotice = null) }
    }

    fun onBlackHoleTapped() {
        if (_homeState.value.isActivating || activeJob?.isActive == true) return

        val liveDetection = ClipboardHelper.readValidMediaUrl(appContext)
        if (liveDetection != null) {
            startExtraction(liveDetection.normalizedUrl, RequestSource.CLIPBOARD)
        } else {
            val rawClipboardText = runCatching {
                val clipboard = appContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
            }.getOrNull()

            val notice = if (rawClipboardText.isNullOrBlank()) {
                "No copied link found in clipboard."
            } else {
                "Unsupported or invalid link in clipboard."
            }

            _homeState.update {
                it.copy(homeNotice = notice)
            }
        }
    }

    fun onSharedTextReceived(sharedText: String) {
        val extractedUrl = PlatformDetector.extractFirstHttpUrl(sharedText) ?: sharedText
        _homeState.update { it.copy(showSplash = false) }
        startExtraction(extractedUrl, RequestSource.SHARE_INTENT)
    }

    fun startExtraction(rawInput: String, source: RequestSource) {
        val initialValidation = PlatformDetector.validateAndNormalizeUrl(rawInput)
        if (initialValidation is UrlValidationResult.Invalid) {
            val invalidRequest = ExtractionRequest(rawInput, rawInput, source, videoQuality.value)
            lastRequest = invalidRequest
            _pipelineState.value = PipelineDestination.Error(
                ExtractionError(
                    type = ExtractionErrorType.INVALID_URL,
                    title = "Invalid Media Link",
                    message = initialValidation.reason,
                    actionHint = "Copy a valid http:// or https:// media URL and try again.",
                    canRetry = false
                )
            )
            return
        }

        val normalized = (initialValidation as UrlValidationResult.Valid).normalizedUrl
        // Prevent duplicate concurrent jobs for the same request
        if (_homeState.value.isActivating || activeJob?.isActive == true) {
            return
        }

        val request = ExtractionRequest(
            rawInput = rawInput,
            normalizedUrl = normalized,
            source = source,
            preferredQuality = videoQuality.value
        )
        lastRequest = request

        activeJob = viewModelScope.launch {
            _homeState.update { it.copy(isActivating = true, homeNotice = null) }
            delay(400L) // Smooth activation contraction & gravitational wave
            _homeState.update { it.copy(isActivating = false) }

            _progressState.value = ExtractionProgress(
                stage = ExtractionStage.DETECTING_URL,
                progressFraction = 0.08f,
                statusText = "Detecting URL..."
            )
            _pipelineState.value = PipelineDestination.Processing

            try {
                val submitted = extractionService.submitUrl(request).getOrElse { err ->
                    _pipelineState.value = PipelineDestination.Error(extractionService.handleExtractionError(err))
                    return@launch
                }

                extractionService.analyzeUrl(submitted.normalizedUrl).getOrElse { err ->
                    _pipelineState.value = PipelineDestination.Error(extractionService.handleExtractionError(err))
                    return@launch
                }

                val extracted = extractionService.extractMedia(submitted).getOrElse { err ->
                    if (err is QualityUnavailableException) {
                        pendingPayload = err.payload
                        _pipelineState.value = PipelineDestination.SelectQuality(
                            title = err.payload.title,
                            requestedQualityLabel = err.requestedQuality.label,
                            availableFormats = err.payload.formats
                        )
                        return@launch
                    }
                    _pipelineState.value = PipelineDestination.Error(extractionService.handleExtractionError(err))
                    return@launch
                }

                runDownloadStage(extracted)
            } catch (t: Throwable) {
                val errObj = extractionService.handleExtractionError(t)
                PyraNotificationHelper.showDownloadFailedNotification(appContext, errObj.message)
                _pipelineState.value = PipelineDestination.Error(errObj)
            }
        }
    }

    fun confirmQualitySelection(format: BackendFormatOption) {
        val req = lastRequest
        val payload = pendingPayload
        val remote = extractionService as? RemoteExtractionService
        if (req == null || payload == null || remote == null) {
            _pipelineState.value = PipelineDestination.Idle
            return
        }
        pendingPayload = null
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _pipelineState.value = PipelineDestination.Processing
            try {
                val extracted = remote.buildExtractedMedia(req, payload, format)
                runDownloadStage(extracted)
            } catch (t: Throwable) {
                val errObj = extractionService.handleExtractionError(t)
                PyraNotificationHelper.showDownloadFailedNotification(appContext, errObj.message)
                _pipelineState.value = PipelineDestination.Error(errObj)
            }
        }
    }

    private suspend fun runDownloadStage(extracted: com.example.domain.model.ExtractedMedia) {
        when (val result = downloadService.downloadMedia(extracted)) {
            is DownloadResult.Success -> {
                delay(300L)
                libraryRepository.refreshLibrary()
                PyraNotificationHelper.showDownloadCompleteNotification(appContext, result.displayName)
                _pipelineState.value = PipelineDestination.CompletedReal(result)
            }
            is DownloadResult.Cancelled -> {
                _pipelineState.value = PipelineDestination.Error(
                    ExtractionError(
                        type = ExtractionErrorType.CANCELLED,
                        title = "Download Cancelled",
                        message = "The download was stopped before completion. Partial files were cleaned up.",
                        actionHint = "Tap Retry to download again or return Home."
                    )
                )
            }
            is DownloadResult.Failure -> {
                PyraNotificationHelper.showDownloadFailedNotification(appContext, result.error.message)
                _pipelineState.value = PipelineDestination.Error(result.error)
            }
        }
    }

    fun cancelProcessing() {
        extractionService.cancelCurrentExtraction()
        downloadService.cancelDownload()
        pendingPayload = null
        activeJob?.cancel()
        activeJob = null
        _homeState.update { it.copy(isActivating = false) }
        _pipelineState.value = PipelineDestination.Idle
    }

    fun retryLastRequest() {
        val req = lastRequest
        if (req != null) {
            startExtraction(req.normalizedUrl, req.source)
        } else {
            _pipelineState.value = PipelineDestination.Idle
        }
    }

    fun resetPipelineToHome() {
        pendingPayload = null
        _pipelineState.value = PipelineDestination.Idle
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            libraryRepository.refreshLibrary()
        }
    }

    suspend fun loadThumbnail(uri: Uri): Bitmap? {
        return libraryRepository.loadThumbnail(uri)
    }

    fun copyVideoTitle(item: LocalVideoItem) {
        val copied = ClipboardHelper.copyToClipboard(appContext, "Video Title", item.title)
        viewModelScope.launch {
            _uiEvents.emit(
                UiEvent.ShowSnackbar(
                    if (copied) "Title copied: ${item.title}" else "Unable to copy title."
                )
            )
        }
    }

    fun openVideo(item: LocalVideoItem) {
        if (!libraryRepository.isVideoAvailable(item)) {
            viewModelScope.launch {
                _uiEvents.emit(UiEvent.ShowSnackbar("File is no longer available on device. Refreshing library."))
                libraryRepository.refreshLibrary()
            }
            return
        }
        val intent = mediaStorageManager.buildOpenVideoIntent(item)
        viewModelScope.launch {
            _uiEvents.emit(UiEvent.LaunchVideoIntent(intent))
        }
    }

    fun openUriDirectly(uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        viewModelScope.launch {
            _uiEvents.emit(UiEvent.LaunchVideoIntent(intent))
        }
    }

    fun deleteVideo(item: LocalVideoItem) {
        viewModelScope.launch {
            when (val outcome = libraryRepository.deleteVideo(item)) {
                is DeleteVideoOutcome.Deleted -> {
                    _uiEvents.emit(UiEvent.ShowSnackbar("Deleted ${item.displayName}"))
                }
                is DeleteVideoOutcome.RequiresUserConsent -> {
                    pendingDeleteItem = item
                    _uiEvents.emit(UiEvent.RequestDeleteConsent(outcome.intentSender, item))
                }
                is DeleteVideoOutcome.Failed -> {
                    _uiEvents.emit(UiEvent.ShowSnackbar(outcome.reason))
                    libraryRepository.refreshLibrary()
                }
            }
        }
    }

    fun onDeleteConsentResult(granted: Boolean) {
        val item = pendingDeleteItem
        pendingDeleteItem = null
        if (granted && item != null) {
            deleteVideo(item)
        }
    }

    fun setAnimationQualityMode(mode: AnimationQualityMode) {
        viewModelScope.launch {
            preferencesRepository.setAnimationQualityMode(mode)
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (isClipListenerRegistered) {
            ClipboardHelper.unregisterClipChangedListener(appContext, primaryClipListener)
            isClipListenerRegistered = false
        }
        performanceManager.stopMonitoring()
    }
}
