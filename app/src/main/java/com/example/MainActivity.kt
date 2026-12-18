package com.example

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.animation.BlackHoleSlotBounds
import com.example.ui.animation.BlackHoleViewport
import com.example.ui.animation.BlackHoleVisualState
import com.example.ui.animation.rememberBlackHoleAnimationController
import com.example.ui.navigation.AppRoutes
import com.example.ui.screens.AdapterStatusScreen
import com.example.ui.screens.AppLockOverlay
import com.example.ui.screens.AutoDetectDetailScreen
import com.example.ui.screens.CompressorScreen
import com.example.ui.screens.ConverterScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.ExtractionDetailScreen
import com.example.ui.screens.GraphicsDetailScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.HowToUseScreen
import com.example.ui.screens.MediaBrowserScreen
import com.example.ui.screens.MediaEditorScreen
import com.example.ui.screens.MediaPlayerScreen
import com.example.ui.screens.MetadataViewerScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.StorageDetailScreen
import com.example.ui.screens.SubtitleManagerScreen
import com.example.ui.screens.SupportScreen
import com.example.ui.screens.ThumbnailExtractorScreen
import com.example.ui.screens.ToolsScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.screens.VideoLibraryScreen
import com.example.ui.theme.BlackHoleTheme
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.SecondaryText
import com.example.ui.viewmodel.MainViewModel

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb())
        )

        handleIncomingShareIntent(intent)

        setContent {
            val themeAccent by viewModel.themeAccent.collectAsStateWithLifecycle()
            BlackHoleTheme(accent = themeAccent) {
                PyraHoleRootApp(
                    viewModel = viewModel,
                    onRequestBiometric = { title, subtitle, onSuccess ->
                        showBiometricPrompt(title, subtitle, onSuccess)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppForegrounded(window)
    }

    override fun onPause() {
        super.onPause()
        viewModel.onAppBackgrounded()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            viewModel.onAppForegrounded(window)
        }
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.onSharedTextReceived(sharedText)
                intent.removeExtra(Intent.EXTRA_TEXT)
            }
        }
    }

    private fun showBiometricPrompt(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }
}

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelTabs = listOf(
    BottomNavTab(AppRoutes.HOME, "Home", Icons.Outlined.Home, Icons.Rounded.Home, "nav_home"),
    BottomNavTab(AppRoutes.DOWNLOADS, "Downloads", Icons.Outlined.Download, Icons.Rounded.Download, "nav_downloads"),
    BottomNavTab(AppRoutes.LIBRARY, "Library", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary, "nav_library"),
    BottomNavTab(AppRoutes.SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings, "nav_settings")
)

@Composable
private fun PyraHoleRootApp(
    viewModel: MainViewModel,
    onRequestBiometric: (String, String, () -> Unit) -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val analysisState by viewModel.analysisState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val activeDownload by viewModel.activeDownload.collectAsStateWithLifecycle()
    val extractionHistory by viewModel.extractionHistory.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val subtitleRecords by viewModel.subtitleRecords.collectAsStateWithLifecycle()
    val vaultItems by viewModel.vaultItems.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val networkStatus by viewModel.networkStatus.collectAsStateWithLifecycle()
    val processingProgress by viewModel.processingProgress.collectAsStateWithLifecycle()
    val perfSnapshot by viewModel.performanceSnapshot.collectAsStateWithLifecycle()
    val graphicsProfile by viewModel.graphicsProfile.collectAsStateWithLifecycle()
    val graphicsCapabilities by viewModel.graphicsCapabilities.collectAsStateWithLifecycle()
    val themeAccent by viewModel.themeAccent.collectAsStateWithLifecycle()
    val videoQuality by viewModel.videoQuality.collectAsStateWithLifecycle()
    val networkPrefs by viewModel.networkPreferences.collectAsStateWithLifecycle()
    val securityPrefs by viewModel.securityPreferences.collectAsStateWithLifecycle()
    val keepHistory by viewModel.keepExtractionHistory.collectAsStateWithLifecycle()
    val onboardingCompleted by viewModel.onboardingCompleted.collectAsStateWithLifecycle()
    val customFolderLabel by viewModel.customFolderLabel.collectAsStateWithLifecycle()
    val libraryGridView by viewModel.libraryGridView.collectAsStateWithLifecycle()
    val storageInfo by viewModel.storageInfo.collectAsStateWithLifecycle()
    val updateInfo by viewModel.updateInfo.collectAsStateWithLifecycle()
    val isAppLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
    val isVaultUnlocked by viewModel.isVaultUnlocked.collectAsStateWithLifecycle()
    val activeMediaUri by viewModel.activeMediaUri.collectAsStateWithLifecycle()
    val activeMediaTitle by viewModel.activeMediaTitle.collectAsStateWithLifecycle()
    val inspectedMetadata by viewModel.inspectedMetadata.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppRoutes.HOME
    val showBottomBar = !homeState.showSplash && onboardingCompleted && currentRoute in TopLevelTabs.map { it.route }

    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var slotBounds by remember { mutableStateOf(BlackHoleSlotBounds()) }

    val isBlackHoleActive = homeState.showSplash || (onboardingCompleted && currentRoute == AppRoutes.HOME)
    val visualState = when {
        homeState.showSplash -> BlackHoleVisualState.SPLASH
        analysisState.isAnalyzing -> BlackHoleVisualState.PROCESSING
        analysisState.error != null -> BlackHoleVisualState.ERROR
        analysisState.result != null -> BlackHoleVisualState.COMPLETION
        homeState.isActivating -> BlackHoleVisualState.ACTIVATION
        else -> BlackHoleVisualState.IDLE
    }

    val blackHoleController = rememberBlackHoleAnimationController(
        visualState = visualState,
        qualityTier = perfSnapshot.effectiveTier,
        processingProgress = activeDownload.progressFraction,
        processingStage = null,
        transferSpeedBytesPerSec = activeDownload.speedBytesPerSec,
        runComposeLoop = graphicsCapabilities.forceFallbackCanvas
    )

    val deleteConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onDeleteConsentResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(Unit) {
        viewModel.uiEvents.collect { event ->
            when (event) {
                is MainViewModel.UiEvent.ShowSnackbar -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is MainViewModel.UiEvent.ShareMedia -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = event.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Share media"))
                    }.onFailure {
                        snackbarHostState.showSnackbar("No app available to share this file.")
                    }
                }
                is MainViewModel.UiEvent.RequestDeleteConsent -> {
                    deleteConsentLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
                }
                is MainViewModel.UiEvent.Navigate -> {
                    navController.navigate(event.route) { launchSingleTop = true }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
            .onSizeChanged { rootSize = it }
    ) {
        // Persistent Real-Time OpenGL ES 3.0 Black Hole GPU Engine (with Canvas fallback)
        BlackHoleViewport(
            controller = blackHoleController,
            adaptiveGraphicsManager = viewModel.adaptiveGraphicsManager,
            graphicsProfile = graphicsProfile,
            useCanvasFallback = graphicsCapabilities.forceFallbackCanvas,
            isActiveOnScreen = isBlackHoleActive,
            rootSize = rootSize,
            slotBounds = slotBounds,
            isPressed = false,
            onFallbackRequired = { reason -> viewModel.adaptiveGraphicsManager.onGlFallbackRequired(reason) }
        )

        when {
            homeState.showSplash -> {
                SplashScreen(
                    onSplashProgressChanged = { blackHoleController.splashProgress = it },
                    onSlotPositioned = { slotBounds = it },
                    onSplashComplete = { viewModel.onSplashFinished() }
                )
            }
            !onboardingCompleted -> {
                OnboardingScreen(
                    capabilities = viewModel.inspectDeviceCapabilities(),
                    onFinish = { viewModel.completeOnboarding() }
                )
            }
            else -> {
                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (showBottomBar) {
                            NavigationBar(containerColor = CardBackground) {
                                TopLevelTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            if (!selected) {
                                                navController.navigate(tab.route) {
                                                    popUpTo(AppRoutes.HOME) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            }
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.icon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = PrimaryOrange,
                                            selectedTextColor = PrimaryOrange,
                                            unselectedIconColor = SecondaryText,
                                            unselectedTextColor = SecondaryText,
                                            indicatorColor = PrimaryOrange.copy(alpha = 0.14f)
                                        ),
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = AppRoutes.HOME,
                        enterTransition = { fadeIn(tween(220)) },
                        exitTransition = { fadeOut(tween(220)) },
                        popEnterTransition = { fadeIn(tween(220)) },
                        popExitTransition = { fadeOut(tween(220)) }
                    ) {
                        composable(AppRoutes.HOME) {
                            HomeScreen(
                                homeState = homeState,
                                analysisState = analysisState,
                                recentHistory = extractionHistory,
                                paddingValues = innerPadding,
                                onSlotPositioned = { slotBounds = it },
                                onUrlChanged = viewModel::onUrlInputChanged,
                                onPasteClick = { viewModel.checkClipboardSuggestion(showFeedbackIfEmpty = true) },
                                onAnalyzeClick = { viewModel.analyzeUrl() },
                                onCancelAnalysis = viewModel::cancelAnalysis,
                                onSelectStream = viewModel::selectStream,
                                onToggleAutoQuality = viewModel::setAutoQuality,
                                onStartDownload = { viewModel.startSelectedDownload(forceConfirmed = false) },
                                onConfirmWarningDownload = { viewModel.startSelectedDownload(forceConfirmed = true) },
                                onDismissWarningDownload = viewModel::dismissDownloadWarning,
                                onAcceptClipboardSuggestion = viewModel::acceptClipboardSuggestion,
                                onDismissClipboardSuggestion = viewModel::dismissClipboardSuggestion,
                                onClearResult = viewModel::clearAnalysisResult,
                                onOpenTool = { route -> navController.navigate(route) { launchSingleTop = true } },
                                onOpenToolsHub = { navController.navigate(AppRoutes.TOOLS) { launchSingleTop = true } },
                                onOpenVault = { navController.navigate(AppRoutes.VAULT) { launchSingleTop = true } },
                                onOpenSupport = { navController.navigate(AppRoutes.SUPPORT) { launchSingleTop = true } },
                                onOpenAdapters = { navController.navigate(AppRoutes.ADAPTER_STATUS) { launchSingleTop = true } },
                                onReplayHistoryUrl = { url ->
                                    viewModel.onUrlInputChanged(url)
                                    viewModel.analyzeUrl(url)
                                }
                            )
                        }

                        composable(AppRoutes.DOWNLOADS) {
                            DownloadsScreen(
                                downloads = downloads,
                                activeDownload = activeDownload,
                                networkStatus = networkStatus,
                                wifiOnly = networkPrefs.wifiOnlyMode,
                                paddingValues = innerPadding,
                                onPauseActive = { viewModel.downloadEngine.pauseActive() },
                                onResumeOrRetry = { id -> viewModel.downloadEngine.resumeOrRetry(id) },
                                onCancel = { id -> viewModel.downloadEngine.cancelDownload(id) },
                                onDeleteRecord = { id -> viewModel.downloadEngine.deleteRecord(id) },
                                onOpenCompleted = { uri, title -> viewModel.openInBuiltInPlayer(uri, title) },
                                onClearFinished = { viewModel.downloadEngine.clearFinished() }
                            )
                        }

                        composable(AppRoutes.LIBRARY) {
                            VideoLibraryScreen(
                                libraryState = libraryState,
                                storageInfo = storageInfo,
                                isGridView = libraryGridView,
                                customFolderLabel = customFolderLabel,
                                paddingValues = innerPadding,
                                loadThumbnail = { uri -> viewModel.loadThumbnail(uri) },
                                onToggleGridView = viewModel::setLibraryGridView,
                                onRefresh = viewModel::refreshLibrary,
                                onOpenInPlayer = { uri, title -> viewModel.openInBuiltInPlayer(uri, title) },
                                onInspectMetadata = { uri ->
                                    viewModel.inspectMediaMetadata(uri)
                                    navController.navigate(AppRoutes.TOOL_METADATA) { launchSingleTop = true }
                                },
                                onShare = { uri, mime -> viewModel.shareMedia(uri, mime) },
                                onConfirmDelete = viewModel::deleteVideo,
                                onSaveSafFolder = viewModel::saveCustomSafFolder,
                                onOpenToolsHub = { navController.navigate(AppRoutes.TOOLS) { launchSingleTop = true } }
                            )
                        }

                        composable(AppRoutes.SETTINGS) {
                            SettingsScreen(
                                performanceSnapshot = perfSnapshot,
                                themeAccent = themeAccent,
                                videoQuality = videoQuality,
                                networkPrefs = networkPrefs,
                                securityPrefs = securityPrefs,
                                keepHistory = keepHistory,
                                storageInfo = storageInfo,
                                updateInfo = updateInfo,
                                paddingValues = innerPadding,
                                onSelectQualityMode = viewModel::setAnimationQualityMode,
                                onSelectThemeAccent = viewModel::setThemeAccent,
                                onSelectVideoQuality = viewModel::setVideoQuality,
                                onToggleWifiOnly = viewModel::setWifiOnly,
                                onToggleWarnMobile = viewModel::setWarnMobileData,
                                onToggleBatteryAware = viewModel::setBatteryAware,
                                onSelectSpeedLimit = viewModel::setSpeedLimit,
                                onToggleKeepHistory = viewModel::setKeepHistory,
                                onClearHistory = viewModel::clearHistory,
                                onClearCache = viewModel::clearCache,
                                onOpenVault = { navController.navigate(AppRoutes.VAULT) { launchSingleTop = true } },
                                onOpenAdapters = { navController.navigate(AppRoutes.ADAPTER_STATUS) { launchSingleTop = true } },
                                onOpenDiagnostics = { navController.navigate(AppRoutes.DIAGNOSTICS) { launchSingleTop = true } },
                                onReplayIntro = viewModel::replayIntro,
                                onCheckUpdates = viewModel::checkLocalUpdate,
                                onLoadStorage = viewModel::loadStorageInfo
                            )
                        }

                        composable(AppRoutes.TOOLS) {
                            ToolsScreen(
                                onBack = { navController.popBackStack() },
                                onOpenTool = { route -> navController.navigate(route) { launchSingleTop = true } }
                            )
                        }

                        composable(AppRoutes.TOOL_CONVERTER) {
                            ConverterScreen(
                                initialUri = activeMediaUri,
                                progress = processingProgress,
                                onStartProcessing = viewModel::startMediaProcessing,
                                onCancel = viewModel::cancelMediaProcessing,
                                onReset = viewModel::resetMediaProcessing,
                                onPlayOutput = { uri, title -> viewModel.openInBuiltInPlayer(uri, title) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.TOOL_COMPRESSOR) {
                            CompressorScreen(
                                initialUri = activeMediaUri,
                                progress = processingProgress,
                                onStartProcessing = viewModel::startMediaProcessing,
                                onCancel = viewModel::cancelMediaProcessing,
                                onReset = viewModel::resetMediaProcessing,
                                onPlayOutput = { uri, title -> viewModel.openInBuiltInPlayer(uri, title) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.TOOL_METADATA) {
                            MetadataViewerScreen(
                                initialMetadata = inspectedMetadata,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.TOOL_PLAYER) {
                            MediaPlayerScreen(
                                initialUri = activeMediaUri,
                                initialTitle = activeMediaTitle,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.TOOL_BROWSER) {
                            MediaBrowserScreen(
                                appVideos = libraryState.videos,
                                savedFolders = folders,
                                onAddSafFolder = viewModel::saveCustomSafFolder,
                                onPlayMedia = { uri, title -> viewModel.openInBuiltInPlayer(uri, title) },
                                onInspectMedia = { uri ->
                                    viewModel.inspectMediaMetadata(uri)
                                    navController.navigate(AppRoutes.TOOL_METADATA) { launchSingleTop = true }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.TOOL_THUMBNAILS) {
                            ThumbnailExtractorScreen(
                                initialUri = activeMediaUri,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.TOOL_SUBTITLES) {
                            SubtitleManagerScreen(
                                records = subtitleRecords,
                                onSaveRecord = viewModel::saveSubtitleRecord,
                                onDeleteRecord = viewModel::deleteSubtitleRecord,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.TOOL_EDITOR) {
                            MediaEditorScreen(
                                initialUri = activeMediaUri,
                                progress = processingProgress,
                                onStartProcessing = viewModel::startMediaProcessing,
                                onCancel = viewModel::cancelMediaProcessing,
                                onReset = viewModel::resetMediaProcessing,
                                onPlayOutput = { uri, title -> viewModel.openInBuiltInPlayer(uri, title) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.VAULT) {
                            VaultScreen(
                                securityPrefs = securityPrefs,
                                isVaultUnlocked = isVaultUnlocked,
                                biometricAvailable = viewModel.isBiometricAvailable(),
                                vaultItems = vaultItems,
                                onConfigurePin = viewModel::configurePin,
                                onUnlockWithPin = viewModel::unlockVaultWithPin,
                                onRequestBiometric = {
                                    onRequestBiometric("Unlock Private Vault", "Verify identity to view encrypted files") {
                                        viewModel.unlockVaultWithBiometric()
                                    }
                                },
                                onLockVault = viewModel::lockVault,
                                onSetAppLockEnabled = viewModel::setAppLockEnabled,
                                onSetBiometricEnabled = viewModel::setBiometricEnabled,
                                onSetAutoLockSeconds = viewModel::setAutoLockSeconds,
                                onImportUri = viewModel::importToVault,
                                onPreviewItem = viewModel::previewVaultItem,
                                onExportItem = viewModel::exportFromVault,
                                onDeleteItem = viewModel::deleteVaultItem,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.DIAGNOSTICS) {
                            DiagnosticsScreen(
                                entries = diagnosticLogs,
                                onClear = viewModel::clearDiagnostics,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.ADAPTER_STATUS) {
                            AdapterStatusScreen(
                                statuses = viewModel.adapterStatuses,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.SUPPORT) {
                            SupportScreen(
                                onBack = { navController.popBackStack() },
                                onNavigateToRoute = { route -> navController.navigate(route) { launchSingleTop = true } }
                            )
                        }

                        composable(AppRoutes.HOW_TO_USE) {
                            HowToUseScreen(onBack = { navController.popBackStack() })
                        }

                        composable(AppRoutes.INFO_AUTO_DETECT) {
                            AutoDetectDetailScreen(onBack = { navController.popBackStack() })
                        }

                        composable(AppRoutes.INFO_EXTRACTION) {
                            ExtractionDetailScreen(onBack = { navController.popBackStack() })
                        }

                        composable(AppRoutes.INFO_GRAPHICS) {
                            GraphicsDetailScreen(onBack = { navController.popBackStack() })
                        }

                        composable(AppRoutes.INFO_STORAGE) {
                            StorageDetailScreen(onBack = { navController.popBackStack() })
                        }
                    }
                }
            }
        }

        if (isAppLocked) {
            AppLockOverlay(
                biometricAvailable = viewModel.isBiometricAvailable(),
                biometricEnabled = securityPrefs.biometricEnabled,
                onVerifyPin = viewModel::unlockAppWithPin,
                onRequestBiometric = {
                    onRequestBiometric("Unlock Pyra Hole", "Verify identity to open the app") {
                        viewModel.unlockAppWithBiometric()
                    }
                }
            )
        }
    }
}
