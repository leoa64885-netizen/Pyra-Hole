package com.example.di

import android.content.Context
import com.example.core.network.NetworkMonitor
import com.example.data.database.PyraDatabase
import com.example.data.download.DownloadEngine
import com.example.data.extraction.OnDeviceExtractionEngine
import com.example.data.media.MediaProcessingEngine
import com.example.data.preferences.PreferencesRepository
import com.example.data.storage.MediaStorageManager
import com.example.data.storage.VideoLibraryRepository
import com.example.data.vault.PrivateVaultManager
import com.example.performance.AdaptiveGraphicsManager
import com.example.performance.AdaptivePerformanceManager

/**
 * Lightweight constructor-injected dependency container for PYRA HOLE.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database = PyraDatabase.getInstance(appContext)
    val preferencesRepository = PreferencesRepository(appContext)
    val networkMonitor = NetworkMonitor(appContext)
    val mediaStorageManager = MediaStorageManager(appContext)
    val libraryRepository = VideoLibraryRepository(mediaStorageManager)
    val extractionEngine = OnDeviceExtractionEngine()
    val downloadEngine = DownloadEngine(
        context = appContext,
        downloadDao = database.downloadDao(),
        mediaRecordDao = database.mediaRecordDao(),
        mediaStorageManager = mediaStorageManager,
        preferencesRepository = preferencesRepository,
        networkMonitor = networkMonitor
    )
    val mediaProcessingEngine = MediaProcessingEngine(
        context = appContext,
        mediaStorageManager = mediaStorageManager,
        mediaRecordDao = database.mediaRecordDao(),
        processingJobDao = database.processingJobDao()
    )
    val vaultManager = PrivateVaultManager(
        context = appContext,
        vaultDao = database.vaultDao(),
        mediaStorageManager = mediaStorageManager
    )
    val performanceManager = AdaptivePerformanceManager(appContext)
    val adaptiveGraphicsManager = AdaptiveGraphicsManager(appContext, performanceManager)
}
