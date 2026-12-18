package com.example.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.PyraHoleApplication
import com.example.data.database.DownloadRecordEntity
import java.util.Locale

class DownloadForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "pyra_fg_downloads"
        const val NOTIFICATION_ID = 3001
        const val ACTION_START = "com.example.action.DOWNLOAD_START"
        const val ACTION_PAUSE = "com.example.action.DOWNLOAD_PAUSE"
        const val ACTION_CANCEL = "com.example.action.DOWNLOAD_CANCEL"
        const val ACTION_STOP = "com.example.action.DOWNLOAD_STOP"
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"

        fun start(context: Context, downloadId: Long) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_DOWNLOAD_ID, downloadId)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun updateNotification(context: Context, record: DownloadRecordEntity, isPaused: Boolean) {
            createChannel(context)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            manager.notify(NOTIFICATION_ID, buildNotification(context, record.id, record.title, record.bytesDownloaded, record.totalBytes, isPaused, record.supportsResume))
        }

        private fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Active Downloads",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Ongoing media download progress and controls"
                }
                manager.createNotificationChannel(channel)
            }
        }

        private fun buildNotification(
            context: Context,
            downloadId: Long,
            title: String,
            bytes: Long,
            total: Long,
            isPaused: Boolean,
            supportsResume: Boolean
        ): Notification {
            val openIntent = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val cancelIntent = PendingIntent.getService(
                context, 1,
                Intent(context, DownloadForegroundService::class.java).apply {
                    action = ACTION_CANCEL
                    putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val pauseIntent = PendingIntent.getService(
                context, 2,
                Intent(context, DownloadForegroundService::class.java).apply {
                    action = ACTION_PAUSE
                    putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val percent = if (total > 0L) ((bytes * 100L) / total).toInt().coerceIn(0, 100) else 0
            val statusText = when {
                isPaused -> "Paused · ${formatMb(bytes)}"
                total > 0L -> "${formatMb(bytes)} / ${formatMb(total)} ($percent%)"
                else -> "Downloading · ${formatMb(bytes)}"
            }

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title.ifBlank { "PYRA HOLE Download" })
                .setContentText(statusText)
                .setProgress(100, percent, total <= 0L && !isPaused)
                .setOngoing(!isPaused)
                .setOnlyAlertOnce(true)
                .setContentIntent(openIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)

            if (supportsResume && !isPaused) {
                builder.addAction(android.R.drawable.ic_media_pause, "Pause", pauseIntent)
            }
            return builder.build()
        }

        private fun formatMb(bytes: Long): String =
            if (bytes >= 1024L * 1024L) String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
            else String.format(Locale.US, "%d KB", bytes / 1024L)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel(this)
        val app = application as? PyraHoleApplication
        val downloadId = intent?.getLongExtra(EXTRA_DOWNLOAD_ID, -1L) ?: -1L

        when (intent?.action) {
            ACTION_START -> {
                val notification = buildNotification(this, downloadId, "Preparing download...", 0L, -1L, false, false)
                val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    0
                }
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
            }
            ACTION_PAUSE -> {
                app?.container?.downloadEngine?.pauseActive()
            }
            ACTION_CANCEL -> {
                if (downloadId > 0L) {
                    app?.container?.downloadEngine?.cancelDownload(downloadId)
                }
                stopForegroundCompat()
                stopSelf()
            }
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }
}
