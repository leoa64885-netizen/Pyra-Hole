package com.example

import android.app.Application
import com.example.data.download.DownloadRecoveryWorker
import com.example.di.AppContainer

class PyraHoleApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.networkMonitor.start()
        runCatching { DownloadRecoveryWorker.schedule(this) }
    }

    override fun onTerminate() {
        super.onTerminate()
        container.networkMonitor.stop()
        container.vaultManager.wipeTempPreviews()
    }
}
