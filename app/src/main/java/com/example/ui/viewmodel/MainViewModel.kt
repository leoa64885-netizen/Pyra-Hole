package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.view.Window
import androidx.biometric.BiometricManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PyraHoleApplication
import com.example.core.error.AppError
import com.example.core.error.LocalDiagnostics
import com.example.core.network.ConnectionType
import com.example.core.network.NetworkStatus
import com.example.core.security.PinSecurityHelper
import com.example.data.clipboard.ClipboardHelper
import com.example.data.database.DownloadRecordEntity
import com.example.data.database.ExtractionHistoryEntity
import com.example.data.database.FolderRecordEntity
import com.example.data.database.MediaRecordEntity
import com.example.data.database.ProcessingJobEntity
import com.example.data.database.SubtitleRecordEntity
import com.example.data.database.VaultItemEntity
import com.example.data.detector.PlatformDetector
import com.example.data.detector.UrlValidationResult
import com.example.data.download.ActiveDownloadState
import com.example.data.media.MediaEditSpec
import com.example.data.media.MediaMetadataExtractor
import com.example.data.preferences.AppThemeAccent
import com.example.data.preferences.NetworkPreferences
import com.example.data.preferences.SecurityPreferences
import com.example.data.preferences.VideoQualityOption
import com.example.data.storage.DeleteVideoOutcome
import com.example.data.storage.MediaStorageManager
import com.example.data.update.UpdateInfo
import com.example.data.update.UpdateManager
import com.example.domain.model.AdapterStatus
import com.example.domain.model.AnalysisUiState
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.DeviceCapabilitiesReport
import com.example.domain.model.LibraryCategory
import com.example.domain.model.LocalVideoItem
import com.example.domain.model.MediaMetadataInfo
import com.example.domain.model.MediaStreamOption
import com.example.domain.model.PerformanceSnapshot
import com.example.domain.model.ProcessingProgress
import com.example.domain.model.SpeedLimitOption
import kotlinx.coroutines.Job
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
import java.io.File

data class HomeUiState(
    val showSplash: Boolean = true,
    val isActivating: Boolean = false,
    val clipboardSuggestionUrl: String? = null,
    val clipboardSuggestionPlatform: String? = null,
    val pendingMobileWarningStream: PendingDownloadPrompt? = null,
    val notice: String? = null
)

data class PendingDownloadPrompt(
    val sourceUrl: String,
    val platformId: String,
    val platformName: String,
    val title: String,
    val stream: MediaStreamOption,
    val reason: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val container = (application as PyraHoleApplication).container
    private val db = container.database
    val preferencesRepository = container.preferencesRepository
    val mediaStorageManager = container.mediaStorageManager
    val libraryRepository = container.libraryRepository
    val extractionEngine = container.extractionEngine
    val downloadEngine = container.downloadEngine
    val mediaProcessingEngine = container.mediaProcessingEngine
    val vaultManager = container.vaultManager
    val networkMonitor = container.networkMonitor
    val performanceManager = container.performanceManager
    val adaptiveGraphicsManager = container.adaptiveGraphicsManager

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    private val _analysisState = MutableStateFlow(AnalysisUiState())
    val analysisState: StateFlow<AnalysisUiState> = _analysisState.asStateFlow()

    private val _activeMediaUri = MutableStateFlow<Uri?>(null)
    val activeMediaUri: StateFlow<Uri?> = _activeMediaUri.asStateFlow()

    private val _activeMediaTitle = MutableStateFlow("Media Player")
    val activeMediaTitle: StateFlow<String> = _activeMediaTitle.asStateFlow()

    private val _inspectedMetadata = MutableStateFlow<MediaMetadataInfo?>(null)
    val inspectedMetadata: StateFlow<MediaMetadataInfo?> = _inspectedMetadata.asStateFlow()

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val _storageInfo = MutableStateFlow<MediaStorageManager.StorageInfo?>(null)
    val storageInfo: StateFlow<MediaStorageManager.StorageInfo?> = _storageInfo.asStateFlow()

    private val _updateInfo = MutableStateFlow(UpdateManager.checkLocalStatus())
    val updateInfo: StateFlow<UpdateInfo> = _updateInfo.asStateFlow()

    private val _uiEvents = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<UiEvent> = _uiEvents.asSharedFlow()

    sealed class UiEvent {
        data class ShowSnackbar(val message: String) : UiEvent()
        data class ShareMedia(val uri: Uri, val mimeType: String) : UiEvent()
        data class RequestDeleteConsent(val intentSender: IntentSender) : UiEvent()
        data class Navigate(val route: String) : UiEvent()
    }

    val downloads: StateFlow<List<DownloadRecordEntity>> = downloadEngine.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeDownload: StateFlow<ActiveDownloadState> = downloadEngine.activeState

    val mediaRecords: StateFlow<List<MediaRecordEntity>> = db.mediaRecordDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderRecordEntity>> = db.folderDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val extractionHistory: StateFlow<List<ExtractionHistoryEntity>> = db.extractionHistoryDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val processingJobs: StateFlow<List<ProcessingJobEntity>> = db.processingJobDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val subtitleRecords: StateFlow<List<SubtitleRecordEntity>> = db.subtitleDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vaultItems: StateFlow<List<VaultItemEntity>> = vaultManager.items
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val libraryState = libraryRepository.state
    val networkStatus: StateFlow<NetworkStatus> = networkMonitor.status
    val processingProgress: StateFlow<ProcessingProgress> = mediaProcessingEngine.progress
    val performanceSnapshot: StateFlow<PerformanceSnapshot> = performanceManager.snapshot
    val graphicsProfile = adaptiveGraphicsManager.profile
    val graphicsCapabilities = adaptiveGraphicsManager.capabilities
    val diagnosticLogs = LocalDiagnostics.entries
    val adapterStatuses: List<AdapterStatus> = extractionEngine.getAllAdapterStatuses()

    val themeAccent: StateFlow<AppThemeAccent> = preferencesRepository.themeAccent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppThemeAccent.ORANGE)

    val videoQuality: StateFlow<VideoQualityOption> = preferencesRepository.videoQuality
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VideoQualityOption.P1080)

    val networkPreferences: StateFlow<NetworkPreferences> = preferencesRepository.networkPreferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NetworkPreferences())

    val securityPreferences: StateFlow<SecurityPreferences> = preferencesRepository.securityPreferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SecurityPreferences())

    val keepExtractionHistory: StateFlow<Boolean> = preferencesRepository.keepExtractionHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val onboardingCompleted: StateFlow<Boolean> = preferencesRepository.onboardingCompleted
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val customFolderUri: StateFlow<String?> = preferencesRepository.customFolderUri
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val customFolderLabel: StateFlow<String?> = preferencesRepository.customFolderLabel
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val libraryGridView: StateFlow<Boolean> = preferencesRepository.libraryGridView
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private var analysisJob: Job? = null
    private var lastBackgroundMs: Long = 0L
    private var pendingDeleteItem: LocalVideoItem? = null

    init {
        preferencesRepository.animationQualityMode
            .onEach { adaptiveGraphicsManager.setConfiguredMode(it) }
            .launchIn(viewModelScope)

        performanceManager.snapshot
            .onEach { snap -> adaptiveGraphicsManager.refreshProfileForTier(snap.effectiveTier) }
            .launchIn(viewModelScope)

        viewModelScope.launch {
            val done = preferencesRepository.onboardingCompleted.first()
            _homeState.update { it.copy(showSplash = !done) }
            val sec = preferencesRepository.securityPreferences.first()
            if (sec.appLockEnabled && sec.hasPinConfigured) {
                _isAppLocked.value = true
            }
            refreshLibrary()
            loadStorageInfo()
        }
    }

    fun onSplashFinished() {
        _homeState.update { it.copy(showSplash = false) }
    }

    fun replayIntro() {
        _homeState.update { it.copy(showSplash = true) }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            preferencesRepository.setOnboardingCompleted(true)
            preferencesRepository.markPermissionRationaleShown()
        }
    }

    fun onAppForegrounded(window: Window?) {
        adaptiveGraphicsManager.startMonitoring(window)
        networkMonitor.refresh()
        val sec = securityPreferences.value
        if (sec.appLockEnabled && sec.hasPinConfigured && lastBackgroundMs > 0L) {
            val elapsedSec = (System.currentTimeMillis() - lastBackgroundMs) / 1000L
            if (elapsedSec >= sec.autoLockSeconds) {
                _isAppLocked.value = true
                _isVaultUnlocked.value = false
                vaultManager.wipeTempPreviews()
            }
        }
    }

    fun onAppBackgrounded() {
        lastBackgroundMs = System.currentTimeMillis()
        adaptiveGraphicsManager.stopMonitoring()
    }

    fun onUrlInputChanged(text: String) {
        val detected = PlatformDetector.extractFirstHttpUrl(text)?.let { PlatformDetector.detectPlatform(it).displayName }.orEmpty()
        _analysisState.update {
            it.copy(
                urlInput = text,
                detectedPlatformName = detected,
                error = null
            )
        }
    }

    /**
     * Explicit user-driven clipboard check (never continuously polls in background).
     */
    fun checkClipboardSuggestion(showFeedbackIfEmpty: Boolean = false) {
        val detected = ClipboardHelper.readValidMediaUrl(appContext)
        if (detected != null) {
            _homeState.update {
                it.copy(
                    clipboardSuggestionUrl = detected.normalizedUrl,
                    clipboardSuggestionPlatform = detected.platform.displayName,
                    notice = null
                )
            }
            if (showFeedbackIfEmpty) {
                _analysisState.update {
                    it.copy(
                        urlInput = detected.normalizedUrl,
                        detectedPlatformName = detected.platform.displayName,
                        error = null
                    )
                }
            }
        } else if (showFeedbackIfEmpty) {
            _homeState.update { it.copy(notice = "No valid media link found in clipboard.") }
        }
    }

    fun dismissClipboardSuggestion() {
        _homeState.update { it.copy(clipboardSuggestionUrl = null, clipboardSuggestionPlatform = null) }
    }

    fun acceptClipboardSuggestion() {
        val url = _homeState.value.clipboardSuggestionUrl ?: return
        dismissClipboardSuggestion()
        onUrlInputChanged(url)
        analyzeUrl(url)
    }

    fun onSharedTextReceived(sharedText: String) {
        val url = PlatformDetector.extractFirstHttpUrl(sharedText) ?: sharedText.trim()
        _homeState.update { it.copy(showSplash = false) }
        onUrlInputChanged(url)
        analyzeUrl(url)
    }

    fun analyzeUrl(rawInput: String = _analysisState.value.urlInput) {
        val extracted = PlatformDetector.extractFirstHttpUrl(rawInput) ?: rawInput.trim()
        val validation = PlatformDetector.validateAndNormalizeUrl(extracted)
        if (validation is UrlValidationResult.Invalid) {
            _analysisState.update {
                it.copy(
                    isAnalyzing = false,
                    error = AppError(
                        category = com.example.core.error.ErrorCategory.VALIDATION,
                        technicalCode = "INVALID_URL",
                        title = "Invalid Link",
                        message = validation.reason,
                        possibleCause = "The entered or shared text does not contain a valid HTTP/HTTPS link.",
                        suggestedSolution = "Paste a complete https:// video or audio URL and tap Analyze.",
                        canRetry = false
                    )
                )
            }
            return
        }

        val normalizedUrl = (validation as UrlValidationResult.Valid).normalizedUrl
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _homeState.update { it.copy(isActivating = true, notice = null) }
            _analysisState.update {
                it.copy(
                    urlInput = normalizedUrl,
                    isAnalyzing = true,
                    detectedPlatformName = validation.platform.displayName,
                    statusText = "Inspecting ${validation.platform.displayName}…",
                    result = null,
                    selectedStreamId = null,
                    error = null
                )
            }

            val result = extractionEngine.analyze(normalizedUrl)
            _homeState.update { it.copy(isActivating = false) }

            result.onSuccess { analysis ->
                val autoPicked = extractionEngine.selectAutoStream(analysis.streams, videoQuality.value.resolutionNum)
                _analysisState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusText = "",
                        result = analysis,
                        selectedStreamId = autoPicked?.id ?: analysis.streams.firstOrNull()?.id,
                        error = null
                    )
                }
                if (keepExtractionHistory.value) {
                    db.extractionHistoryDao().insert(
                        ExtractionHistoryEntity(
                            url = analysis.sourceUrl,
                            platformId = analysis.platformId,
                            platformName = analysis.platformName,
                            title = analysis.title,
                            thumbnailUrl = analysis.thumbnailUrl,
                            streamCount = analysis.streams.size,
                            compatibility = analysis.compatibility.label
                        )
                    )
                }
            }.onFailure { err ->
                val appError = extractionEngine.mapError(err)
                _analysisState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusText = "",
                        error = appError
                    )
                }
            }
        }
    }

    fun cancelAnalysis() {
        extractionEngine.cancelActive()
        analysisJob?.cancel()
        analysisJob = null
        _homeState.update { it.copy(isActivating = false) }
        _analysisState.update { it.copy(isAnalyzing = false, statusText = "") }
    }

    fun clearAnalysisResult() {
        _analysisState.update { AnalysisUiState() }
    }

    fun selectStream(streamId: String) {
        _analysisState.update { it.copy(selectedStreamId = streamId, autoQuality = false) }
    }

    fun setAutoQuality(auto: Boolean) {
        val streams = _analysisState.value.result?.streams.orEmpty()
        val picked = if (auto) extractionEngine.selectAutoStream(streams, videoQuality.value.resolutionNum)?.id
        else _analysisState.value.selectedStreamId
        _analysisState.update { it.copy(autoQuality = auto, selectedStreamId = picked) }
    }

    fun startSelectedDownload(forceConfirmed: Boolean = false) {
        val analysis = _analysisState.value.result ?: return
        val stream = analysis.streams.firstOrNull { it.id == _analysisState.value.selectedStreamId }
            ?: extractionEngine.selectAutoStream(analysis.streams, videoQuality.value.resolutionNum)
            ?: return

        val netPrefs = networkPreferences.value
        val net = networkMonitor.refresh()
        if (!forceConfirmed) {
            val largeLimitBytes = netPrefs.largeFileWarningMb * 1024L * 1024L
            val isMobileWarn = netPrefs.warnOnMobileData && net.type == ConnectionType.CELLULAR && !netPrefs.wifiOnlyMode
            val isLargeWarn = (stream.fileSizeBytes ?: 0L) >= largeLimitBytes
            if (isMobileWarn || isLargeWarn) {
                val reason = buildString {
                    if (isMobileWarn) append("You are on mobile data. ")
                    if (isLargeWarn) append("This file is ${formatMb(stream.fileSizeBytes ?: 0L)} (above your ${netPrefs.largeFileWarningMb} MB warning threshold). ")
                    append("Continue downloading?")
                }
                _homeState.update {
                    it.copy(
                        pendingMobileWarningStream = PendingDownloadPrompt(
                            sourceUrl = analysis.sourceUrl,
                            platformId = analysis.platformId,
                            platformName = analysis.platformName,
                            title = analysis.title,
                            stream = stream,
                            reason = reason
                        )
                    )
                }
                return
            }
        }

        _homeState.update { it.copy(pendingMobileWarningStream = null) }
        viewModelScope.launch {
            downloadEngine.enqueueDownload(
                sourceUrl = analysis.sourceUrl,
                platformId = analysis.platformId,
                platformName = analysis.platformName,
                title = analysis.title,
                stream = stream
            ).onSuccess {
                _uiEvents.emit(UiEvent.ShowSnackbar("Download started: ${analysis.title}"))
                _uiEvents.emit(UiEvent.Navigate("downloads"))
            }.onFailure { err ->
                _uiEvents.emit(UiEvent.ShowSnackbar(err.message ?: "Unable to start download."))
            }
        }
    }

    fun dismissDownloadWarning() {
        _homeState.update { it.copy(pendingMobileWarningStream = null) }
    }

    fun clearHomeNotice() {
        _homeState.update { it.copy(notice = null) }
    }

    // Library operations
    fun refreshLibrary() {
        viewModelScope.launch {
            libraryRepository.refreshLibrary()
            loadStorageInfo()
        }
    }

    suspend fun loadThumbnail(uri: Uri): Bitmap? = libraryRepository.loadThumbnail(uri)

    fun loadStorageInfo() {
        viewModelScope.launch {
            _storageInfo.value = mediaStorageManager.getStorageInfo()
        }
    }

    fun openInBuiltInPlayer(uri: Uri, title: String) {
        _activeMediaUri.value = uri
        _activeMediaTitle.value = title
        viewModelScope.launch {
            _uiEvents.emit(UiEvent.Navigate("tool_player"))
        }
    }

    fun inspectMediaMetadata(uri: Uri) {
        viewModelScope.launch {
            MediaMetadataExtractor.inspect(appContext, uri)
                .onSuccess { _inspectedMetadata.value = it }
                .onFailure { _uiEvents.emit(UiEvent.ShowSnackbar("Could not read metadata: ${it.message}")) }
        }
    }

    fun shareMedia(uri: Uri, mimeType: String) {
        viewModelScope.launch {
            _uiEvents.emit(UiEvent.ShareMedia(uri, mimeType))
        }
    }

    fun deleteVideo(item: LocalVideoItem) {
        viewModelScope.launch {
            when (val outcome = libraryRepository.deleteVideo(item)) {
                is DeleteVideoOutcome.Deleted -> {
                    db.mediaRecordDao().deleteByUri(item.contentUri.toString())
                    _uiEvents.emit(UiEvent.ShowSnackbar("Deleted ${item.displayName}"))
                }
                is DeleteVideoOutcome.RequiresUserConsent -> {
                    pendingDeleteItem = item
                    _uiEvents.emit(UiEvent.RequestDeleteConsent(outcome.intentSender))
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
        if (granted && item != null) deleteVideo(item)
    }

    fun renameMediaRecord(record: MediaRecordEntity, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            db.mediaRecordDao().rename(record.id, cleaned)
            _uiEvents.emit(UiEvent.ShowSnackbar("Renamed to \"$cleaned\""))
        }
    }

    fun createFolder(name: String, treeUriString: String? = null, isSaf: Boolean = false) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            db.folderDao().insert(FolderRecordEntity(name = trimmed, treeUriString = treeUriString, isSafFolder = isSaf))
            _uiEvents.emit(UiEvent.ShowSnackbar("Added folder \"$trimmed\""))
        }
    }

    fun saveCustomSafFolder(uri: Uri, label: String) {
        viewModelScope.launch {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            preferencesRepository.setCustomFolder(uri.toString(), label)
            db.folderDao().insert(FolderRecordEntity(name = label, treeUriString = uri.toString(), isSafFolder = true))
            _uiEvents.emit(UiEvent.ShowSnackbar("Custom folder set: $label"))
        }
    }

    // Tools
    fun startMediaProcessing(spec: MediaEditSpec) = mediaProcessingEngine.startProcessing(spec)
    fun cancelMediaProcessing() = mediaProcessingEngine.cancel()
    fun resetMediaProcessing() = mediaProcessingEngine.resetProgress()

    fun saveSubtitleRecord(title: String, format: String, cueCount: Int, uri: Uri) {
        viewModelScope.launch {
            db.subtitleDao().insert(
                SubtitleRecordEntity(title = title, format = format, cueCount = cueCount, fileUri = uri.toString())
            )
            _uiEvents.emit(UiEvent.ShowSnackbar("Imported subtitle: $title"))
        }
    }

    fun deleteSubtitleRecord(id: Long) {
        viewModelScope.launch { db.subtitleDao().deleteById(id) }
    }

    // Vault & Security
    fun configurePin(pin: String): Boolean {
        if (!PinSecurityHelper.isValidPinFormat(pin)) return false
        val hashed = PinSecurityHelper.hashPin(pin)
        viewModelScope.launch {
            preferencesRepository.savePin(hashed.hashBase64, hashed.saltBase64)
            _uiEvents.emit(UiEvent.ShowSnackbar("PIN configured securely."))
        }
        return true
    }

    fun verifyPin(pin: String): Boolean {
        val sec = securityPreferences.value
        return PinSecurityHelper.verifyPin(pin, sec.pinHash, sec.pinSalt)
    }

    fun unlockAppWithPin(pin: String): Boolean {
        val ok = verifyPin(pin)
        if (ok) _isAppLocked.value = false
        return ok
    }

    fun unlockAppWithBiometric() {
        _isAppLocked.value = false
    }

    fun unlockVaultWithPin(pin: String): Boolean {
        val ok = verifyPin(pin)
        if (ok) _isVaultUnlocked.value = true
        return ok
    }

    fun unlockVaultWithBiometric() {
        _isVaultUnlocked.value = true
    }

    fun lockVault() {
        _isVaultUnlocked.value = false
        vaultManager.wipeTempPreviews()
    }

    fun importToVault(uri: Uri) {
        viewModelScope.launch {
            vaultManager.importAndEncrypt(uri)
                .onSuccess { _uiEvents.emit(UiEvent.ShowSnackbar("Encrypted in Private Vault: ${it.originalDisplayName}")) }
                .onFailure { _uiEvents.emit(UiEvent.ShowSnackbar("Vault import failed: ${it.message}")) }
        }
    }

    fun exportFromVault(item: VaultItemEntity) {
        viewModelScope.launch {
            vaultManager.exportToDevice(item)
                .onSuccess {
                    refreshLibrary()
                    _uiEvents.emit(UiEvent.ShowSnackbar("Decrypted & exported: ${item.originalDisplayName}"))
                }
                .onFailure { _uiEvents.emit(UiEvent.ShowSnackbar("Export failed: ${it.message}")) }
        }
    }

    fun previewVaultItem(item: VaultItemEntity) {
        viewModelScope.launch {
            vaultManager.decryptToTempFile(item)
                .onSuccess { file ->
                    openInBuiltInPlayer(Uri.fromFile(file), "${item.originalDisplayName} (Vault)")
                }
                .onFailure { _uiEvents.emit(UiEvent.ShowSnackbar("Unable to decrypt preview: ${it.message}")) }
        }
    }

    fun deleteVaultItem(item: VaultItemEntity) {
        viewModelScope.launch {
            vaultManager.deleteItem(item)
            _uiEvents.emit(UiEvent.ShowSnackbar("Removed from vault."))
        }
    }

    fun isBiometricAvailable(): Boolean {
        val mgr = BiometricManager.from(appContext)
        return mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    // Settings mutations
    fun setAnimationQualityMode(mode: AnimationQualityMode) {
        viewModelScope.launch { preferencesRepository.setAnimationQualityMode(mode) }
    }

    fun setThemeAccent(accent: AppThemeAccent) {
        viewModelScope.launch { preferencesRepository.setThemeAccent(accent) }
    }

    fun setVideoQuality(quality: VideoQualityOption) {
        viewModelScope.launch { preferencesRepository.setVideoQuality(quality) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setWifiOnlyMode(enabled) }
    }

    fun setWarnMobileData(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setWarnOnMobileData(enabled) }
    }

    fun setSpeedLimit(limit: SpeedLimitOption) {
        viewModelScope.launch { preferencesRepository.setSpeedLimit(limit) }
    }

    fun setBatteryAware(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBatteryAwareMode(enabled) }
    }

    fun setKeepHistory(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setKeepExtractionHistory(enabled) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            db.extractionHistoryDao().clearAll()
            _uiEvents.emit(UiEvent.ShowSnackbar("Extraction history cleared."))
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            runCatching { File(appContext.cacheDir, "processing").deleteRecursively() }
            runCatching { File(appContext.cacheDir, "vault_preview").deleteRecursively() }
            _uiEvents.emit(UiEvent.ShowSnackbar("Temporary cache cleared."))
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAppLockEnabled(enabled) }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBiometricEnabled(enabled) }
    }

    fun setAutoLockSeconds(seconds: Int) {
        viewModelScope.launch { preferencesRepository.setAutoLockSeconds(seconds) }
    }

    fun setLibraryGridView(isGrid: Boolean) {
        viewModelScope.launch { preferencesRepository.setLibraryGridView(isGrid) }
    }

    fun clearDiagnostics() {
        LocalDiagnostics.clear()
        viewModelScope.launch { _uiEvents.emit(UiEvent.ShowSnackbar("Diagnostics cleared.")) }
    }

    fun checkLocalUpdate() {
        _updateInfo.value = UpdateManager.checkLocalStatus()
        viewModelScope.launch {
            preferencesRepository.markUpdateCheckedNow()
            _uiEvents.emit(UiEvent.ShowSnackbar("You are running the latest local build (v${_updateInfo.value.currentVersionName})."))
        }
    }

    fun inspectDeviceCapabilities(): DeviceCapabilitiesReport {
        val stat = runCatching { StatFs(Environment.getExternalStorageDirectory().absolutePath) }.getOrNull()
        val avail = stat?.let { it.availableBlocksLong * it.blockSizeLong } ?: 0L
        val total = stat?.let { it.blockCountLong * it.blockSizeLong } ?: 0L
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } else true
        val caps = graphicsCapabilities.value
        return DeviceCapabilitiesReport(
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            glEsVersion = caps.glEsVersionString,
            hasHardwareGl3 = caps.isGlEs3Supported,
            availableStorageBytes = avail,
            totalStorageBytes = total,
            hasBiometricHardware = isBiometricAvailable(),
            notificationsGranted = notifGranted,
            supportsScopedStorage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        )
    }

    override fun onCleared() {
        super.onCleared()
        vaultManager.wipeTempPreviews()
        performanceManager.stopMonitoring()
    }

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.US, "%.1f MB", bytes / (1024f * 1024f))
}
