package com.example.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.core.error.LocalDiagnostics
import com.example.core.security.PathSecurityUtil
import com.example.data.database.PyraDatabase
import com.example.domain.model.DownloadStatus
import java.io.File

/**
 * Recovers interrupted download records after app termination or device restart
 * and cleans up stale temporary files without deleting completed user media.
 */
class DownloadRecoveryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = PyraDatabase.getInstance(applicationContext)
        val dao = db.downloadDao()
        val incomplete = dao.getIncompleteDownloads()
        var recovered = 0

        for (item in incomplete) {
            if (item.status == DownloadStatus.DOWNLOADING.name || item.status == DownloadStatus.QUEUED.name) {
                val targetStatus = if (item.supportsResume && item.tempFilePath != null && File(item.tempFilePath).exists()) {
                    DownloadStatus.PAUSED
                } else {
                    DownloadStatus.FAILED
                }
                dao.update(
                    item.copy(
                        status = targetStatus.name,
                        speedBytesPerSec = 0L,
                        errorMessage = if (targetStatus == DownloadStatus.PAUSED) {
                            "Interrupted by app restart — tap Resume to continue."
                        } else {
                            "Interrupted before completion — tap Retry to restart."
                        },
                        canRetry = true,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                recovered++
            }
        }

        val cleaned = PathSecurityUtil.cleanupStaleTempFiles(File(applicationContext.cacheDir, "downloads_tmp")) +
            PathSecurityUtil.cleanupStaleTempFiles(File(applicationContext.cacheDir, "processing"))
        LocalDiagnostics.info("Recovery", "Recovered $recovered download(s), cleaned $cleaned stale temp file(s)")
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "pyra_hole_download_recovery"

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<DownloadRecoveryWorker>().build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
