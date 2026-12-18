package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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
import com.example.ui.screens.CompletionScreen
import com.example.ui.screens.ErrorScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ProcessingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.SupportScreen
import com.example.ui.screens.HowToUseScreen
import com.example.ui.screens.AutoDetectDetailScreen
import com.example.ui.screens.ExtractionDetailScreen
import com.example.ui.screens.GraphicsDetailScreen
import com.example.ui.screens.StorageDetailScreen
import com.example.ui.screens.VideoLibraryScreen
import com.example.domain.model.BackendFormatOption
import com.example.ui.theme.BlackHoleTheme
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.DividerColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.SecondaryText
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.PipelineDestination
import java.util.Locale

class MainActivity : ComponentActivity() {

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
                BlackHoleRootApp(viewModel = viewModel)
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
}

@Composable
private fun BlackHoleRootApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val pipelineState by viewModel.pipelineState.collectAsStateWithLifecycle()
    val progressState by viewModel.progressState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val perfSnapshot by viewModel.performanceSnapshot.collectAsStateWithLifecycle()
    val graphicsProfile by viewModel.graphicsProfile.collectAsStateWithLifecycle()
    val graphicsCapabilities by viewModel.graphicsCapabilities.collectAsStateWithLifecycle()
    val themeAccent by viewModel.themeAccent.collectAsStateWithLifecycle()
    val videoQuality by viewModel.videoQuality.collectAsStateWithLifecycle()
    val backendUrl by viewModel.backendUrl.collectAsStateWithLifecycle()
    val backendConnectionState by viewModel.backendConnectionState.collectAsStateWithLifecycle()
    val storageInfo by viewModel.storageInfo.collectAsStateWithLifecycle()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppRoutes.HOME

    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var slotBounds by remember { mutableStateOf(BlackHoleSlotBounds()) }

    val isBlackHoleScreenActive = homeState.showSplash || currentRoute in setOf(
        AppRoutes.HOME,
        AppRoutes.PROCESSING,
        AppRoutes.COMPLETION,
        AppRoutes.ERROR
    )

    val activeVisualState = when {
        homeState.showSplash -> BlackHoleVisualState.SPLASH
        currentRoute == AppRoutes.PROCESSING -> BlackHoleVisualState.PROCESSING
        currentRoute == AppRoutes.COMPLETION -> BlackHoleVisualState.COMPLETION
        currentRoute == AppRoutes.ERROR -> BlackHoleVisualState.ERROR
        homeState.isActivating -> BlackHoleVisualState.ACTIVATION
        else -> BlackHoleVisualState.IDLE
    }

    // OpenGL ES 3.0 render thread steps the controller when active; Compose steps it only in fallback mode
    val blackHoleController = rememberBlackHoleAnimationController(
        visualState = activeVisualState,
        qualityTier = perfSnapshot.effectiveTier,
        processingProgress = progressState.progressFraction,
        processingStage = if (currentRoute == AppRoutes.PROCESSING) progressState.stage else null,
        transferSpeedBytesPerSec = if (currentRoute == AppRoutes.PROCESSING) progressState.transferSpeedBytesPerSec else 0L,
        runComposeLoop = graphicsCapabilities.forceFallbackCanvas
    )

    val context = androidx.compose.ui.platform.LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        viewModel.dismissPermissionRationale(allGranted)
    }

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
                is MainViewModel.UiEvent.LaunchVideoIntent -> {
                    runCatching {
                        context.startActivity(event.intent)
                    }.onFailure {
                        snackbarHostState.showSnackbar("No compatible video player found on this device.")
                    }
                }
                is MainViewModel.UiEvent.RequestDeleteConsent -> {
                    deleteConsentLauncher.launch(
                        IntentSenderRequest.Builder(event.intentSender).build()
                    )
                }
            }
        }
    }

    // Drive extraction pipeline screen transitions cleanly
    LaunchedEffect(pipelineState) {
        when (pipelineState) {
            is PipelineDestination.Idle -> {
                val current = navController.currentDestination?.route
                if (current == AppRoutes.PROCESSING ||
                    current == AppRoutes.COMPLETION ||
                    current == AppRoutes.ERROR
                ) {
                    navController.popBackStack(AppRoutes.HOME, inclusive = false)
                }
            }
            is PipelineDestination.Processing,
            is PipelineDestination.SelectQuality -> {
                if (navController.currentDestination?.route != AppRoutes.PROCESSING) {
                    navController.navigate(AppRoutes.PROCESSING) {
                        launchSingleTop = true
                    }
                }
            }
            is PipelineDestination.CompletedReal -> {
                navController.navigate(AppRoutes.COMPLETION) {
                    popUpTo(AppRoutes.HOME) { inclusive = false }
                    launchSingleTop = true
                }
            }
            is PipelineDestination.Error -> {
                navController.navigate(AppRoutes.ERROR) {
                    popUpTo(AppRoutes.HOME) { inclusive = false }
                    launchSingleTop = true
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
        // Persistent Real-Time OpenGL ES 3.0 Black Hole GPU Engine (with automatic Canvas fallback)
        BlackHoleViewport(
            controller = blackHoleController,
            adaptiveGraphicsManager = viewModel.adaptiveGraphicsManager,
            graphicsProfile = graphicsProfile,
            useCanvasFallback = graphicsCapabilities.forceFallbackCanvas,
            isActiveOnScreen = isBlackHoleScreenActive,
            rootSize = rootSize,
            slotBounds = slotBounds,
            isPressed = false,
            onFallbackRequired = { reason ->
                viewModel.adaptiveGraphicsManager.onGlFallbackRequired(reason)
            }
        )

        if (homeState.showSplash) {
            SplashScreen(
                onSplashProgressChanged = { blackHoleController.splashProgress = it },
                onSlotPositioned = { slotBounds = it },
                onSplashComplete = { viewModel.onSplashFinished() }
            )
        } else {
            NavHost(
                navController = navController,
                startDestination = AppRoutes.HOME,
                enterTransition = { fadeIn(animationSpec = tween(260)) },
                exitTransition = { fadeOut(animationSpec = tween(260)) },
                popEnterTransition = { fadeIn(animationSpec = tween(260)) },
                popExitTransition = { fadeOut(animationSpec = tween(260)) }
            ) {
                composable(AppRoutes.HOME) {
                    HomeScreen(
                        homeState = homeState,
                        onSlotPositioned = { slotBounds = it },
                        onBlackHoleTap = { viewModel.onBlackHoleTapped() },
                        onOpenLibrary = {
                            navController.navigate(AppRoutes.LIBRARY) { launchSingleTop = true }
                        },
                        onOpenSettings = {
                            navController.navigate(AppRoutes.SETTINGS) { launchSingleTop = true }
                        },
                        onOpenSupport = {
                            navController.navigate(AppRoutes.SUPPORT) { launchSingleTop = true }
                        },
                        onDismissPermissionRationale = { accepted ->
                            if (accepted) {
                                val required = buildList {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        add(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                                        add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                    }
                                }.toTypedArray()

                                if (required.isNotEmpty()) {
                                    permissionLauncher.launch(required)
                                } else {
                                    viewModel.dismissPermissionRationale(true)
                                }
                            } else {
                                viewModel.dismissPermissionRationale(false)
                            }
                        }
                    )
                }

                composable(AppRoutes.PROCESSING) {
                    ProcessingScreen(
                        progress = progressState,
                        onSlotPositioned = { slotBounds = it },
                        onCancel = { viewModel.cancelProcessing() }
                    )
                    val selectQuality = pipelineState as? PipelineDestination.SelectQuality
                    if (selectQuality != null) {
                        GenuineFormatSelectionDialog(
                            state = selectQuality,
                            onSelectFormat = { fmt -> viewModel.confirmQualitySelection(fmt) },
                            onCancel = { viewModel.cancelProcessing() }
                        )
                    }
                }

                composable(AppRoutes.COMPLETION) {
                    val real = (pipelineState as? PipelineDestination.CompletedReal)?.result
                    CompletionScreen(
                        realDownload = real,
                        onSlotPositioned = { slotBounds = it },
                        onOpenVideo = { success ->
                            viewModel.openUriDirectly(success.contentUri, success.mimeType)
                        },
                        onOpenLibrary = {
                            viewModel.resetPipelineToHome()
                            navController.navigate(AppRoutes.LIBRARY) {
                                popUpTo(AppRoutes.HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        onReturnHome = { viewModel.resetPipelineToHome() }
                    )
                }

                composable(AppRoutes.ERROR) {
                    val err = (pipelineState as? PipelineDestination.Error)?.error
                    if (err != null) {
                        ErrorScreen(
                            error = err,
                            onSlotPositioned = { slotBounds = it },
                            onRetry = { viewModel.retryLastRequest() },
                            onReturnHome = { viewModel.resetPipelineToHome() }
                        )
                    }
                }

                composable(AppRoutes.LIBRARY) {
                    VideoLibraryScreen(
                        libraryState = libraryState,
                        loadThumbnail = { uri -> viewModel.loadThumbnail(uri) },
                        onRefresh = { viewModel.refreshLibrary() },
                        onOpenVideo = { item -> viewModel.openVideo(item) },
                        onCopyTitle = { item -> viewModel.copyVideoTitle(item) },
                        onConfirmDelete = { item -> viewModel.deleteVideo(item) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppRoutes.SETTINGS) {
                    SettingsScreen(
                        performanceSnapshot = perfSnapshot,
                        graphicsProfile = graphicsProfile,
                        graphicsCapabilities = graphicsCapabilities,
                        themeAccent = themeAccent,
                        videoQuality = videoQuality,
                        backendUrl = backendUrl,
                        backendConnectionState = backendConnectionState,
                        storageInfo = storageInfo,
                        onSelectQualityMode = { mode -> viewModel.setAnimationQualityMode(mode) },
                        onSelectThemeAccent = { accent -> viewModel.setThemeAccent(accent) },
                        onSelectVideoQuality = { quality -> viewModel.setVideoQuality(quality) },
                        onSaveAndTestBackend = { raw -> viewModel.saveAndTestBackendUrl(raw) },
                        onCheckBackendHealth = { viewModel.checkSavedBackendHealth() },
                        onLoadStorage = { viewModel.loadStorageInfo() },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppRoutes.SUPPORT) {
                    SupportScreen(
                        onBack = { navController.popBackStack() },
                        onNavigateToRoute = { route ->
                            navController.navigate(route) { launchSingleTop = true }
                        }
                    )
                }

                composable(AppRoutes.HOW_TO_USE) {
                    HowToUseScreen(
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppRoutes.INFO_AUTO_DETECT) {
                    AutoDetectDetailScreen(
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppRoutes.INFO_EXTRACTION) {
                    ExtractionDetailScreen(
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppRoutes.INFO_GRAPHICS) {
                    GraphicsDetailScreen(
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(AppRoutes.INFO_STORAGE) {
                    StorageDetailScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        )
    }
}

@Composable
private fun GenuineFormatSelectionDialog(
    state: PipelineDestination.SelectQuality,
    onSelectFormat: (BackendFormatOption) -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = CardBackground,
        titleContentColor = PrimaryText,
        textContentColor = SecondaryText,
        title = {
            Text(
                text = "${state.requestedQualityLabel} Unavailable",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "\"${state.title}\" does not natively provide ${state.requestedQualityLabel}. Select a genuine format returned by the backend:",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                state.availableFormats.forEach { format ->
                    val sizeText = format.fileSizeBytes?.let { bytes ->
                        String.format(Locale.US, " · %.1f MB", bytes / (1024f * 1024f))
                    }.orEmpty()
                    Surface(
                        color = DeepBlack,
                        border = BorderStroke(1.dp, DividerColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectFormat(format) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = format.label.ifBlank { format.quality },
                                style = MaterialTheme.typography.titleSmall.copy(color = PrimaryOrange)
                            )
                            if (sizeText.isNotEmpty()) {
                                Text(
                                    text = sizeText.removePrefix(" · "),
                                    style = MaterialTheme.typography.labelMedium.copy(color = LightOrange)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = SecondaryText)
            }
        }
    )
}
