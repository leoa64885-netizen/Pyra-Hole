package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.network.NetworkStatus
import com.example.data.database.DownloadRecordEntity
import com.example.data.download.ActiveDownloadState
import com.example.domain.model.DownloadStatus
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.OrangeTintSurface
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.SecondarySurface
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SuccessColor
import java.util.Locale

@Composable
fun DownloadsScreen(
    downloads: List<DownloadRecordEntity>,
    activeDownload: ActiveDownloadState,
    networkStatus: NetworkStatus,
    wifiOnly: Boolean,
    paddingValues: PaddingValues,
    onPauseActive: () -> Unit,
    onResumeOrRetry: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDeleteRecord: (Long) -> Unit,
    onOpenCompleted: (Uri, String) -> Unit,
    onClearFinished: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Downloads", style = MaterialTheme.typography.headlineSmall.copy(color = PrimaryText, fontWeight = FontWeight.Bold))
                Text(
                    "${downloads.size} record(s) · ${if (wifiOnly) "Wi-Fi Only" else "Wi-Fi & Mobile"}",
                    style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText)
                )
            }
            if (downloads.any { it.status in listOf("COMPLETED", "FAILED", "CANCELLED") }) {
                TextButton(onClick = onClearFinished, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.DeleteSweep, null, tint = LightOrange, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear", color = LightOrange)
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Live network status bar
        Surface(
            color = if (networkStatus.isConnected) CardBackground else ErrorColor.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, if (networkStatus.isConnected) DividerColor else ErrorColor.copy(alpha = 0.4f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    Icons.Outlined.Wifi,
                    null,
                    tint = if (networkStatus.isConnected) SuccessColor else ErrorColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = buildString {
                        append(networkStatus.type.label)
                        if (networkStatus.isMetered) append(" (Metered)")
                        if (networkStatus.downstreamKbps > 0) append(" · ~${networkStatus.downstreamKbps / 1000} Mbps est.")
                        if (networkStatus.isPowerSaveMode) append(" · Battery Saver")
                    },
                    style = MaterialTheme.typography.bodySmall.copy(color = PrimaryText)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (downloads.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Outlined.Download, null, tint = PrimaryOrange.copy(alpha = 0.7f), modifier = Modifier.size(56.dp))
                Spacer(modifier = Modifier.height(14.dp))
                Text("No Downloads Yet", style = MaterialTheme.typography.titleLarge.copy(color = PrimaryText))
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Analyze a supported link or direct media URL from Home to start a verified download.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(downloads, key = { it.id }) { item ->
                    val isActive = activeDownload.downloadId == item.id &&
                        item.status == DownloadStatus.DOWNLOADING.name
                    val bytes = if (isActive) activeDownload.bytesDownloaded else item.bytesDownloaded
                    val total = if (isActive && activeDownload.totalBytes > 0) activeDownload.totalBytes else item.totalBytes
                    val speed = if (isActive) activeDownload.speedBytesPerSec else item.speedBytesPerSec
                    val eta = if (isActive) activeDownload.etaSeconds else null

                    DownloadRowCard(
                        item = item,
                        bytes = bytes,
                        total = total,
                        speedBps = speed,
                        etaSeconds = eta,
                        onPause = onPauseActive,
                        onResumeOrRetry = { onResumeOrRetry(item.id) },
                        onCancel = { onCancel(item.id) },
                        onDelete = { onDeleteRecord(item.id) },
                        onOpen = {
                            item.outputUri?.let { uriStr ->
                                onOpenCompleted(Uri.parse(uriStr), item.title)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadRowCard(
    item: DownloadRecordEntity,
    bytes: Long,
    total: Long,
    speedBps: Long,
    etaSeconds: Long?,
    onPause: () -> Unit,
    onResumeOrRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit
) {
    val status = DownloadStatus.entries.firstOrNull { it.name == item.status } ?: DownloadStatus.QUEUED
    val progress = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, if (status == DownloadStatus.DOWNLOADING) PrimaryOrange.copy(alpha = 0.55f) else DividerColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_item_${item.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${item.platformName} · ${item.qualityLabel} · ${item.containerFormat.uppercase(Locale.US)}",
                        style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText)
                    )
                }
                val chipColor = when (status) {
                    DownloadStatus.COMPLETED -> SuccessColor
                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> ErrorColor
                    DownloadStatus.PAUSED -> LightOrange
                    else -> PrimaryOrange
                }
                Surface(color = chipColor.copy(alpha = 0.14f), shape = RoundedCornerShape(6.dp)) {
                    Text(
                        text = if (status == DownloadStatus.COMPLETED && item.verified) "Verified" else status.label,
                        style = MaterialTheme.typography.labelSmall.copy(color = chipColor),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (status == DownloadStatus.DOWNLOADING || status == DownloadStatus.VERIFYING || status == DownloadStatus.PAUSED) {
                if (total > 0L || status == DownloadStatus.PAUSED) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = if (status == DownloadStatus.PAUSED) LightOrange else PrimaryOrange,
                        trackColor = SecondarySurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = PrimaryOrange,
                        trackColor = SecondarySurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
                val stats = buildString {
                    append(formatDlBytes(bytes))
                    if (total > 0L) append(" / ${formatDlBytes(total)} (${(progress * 100).toInt()}%)")
                    if (speedBps > 0L) append(" · ${formatDlBytes(speedBps)}/s")
                    etaSeconds?.let { append(" · ETA ${it}s") }
                }
                Text(stats, style = MaterialTheme.typography.labelSmall.copy(color = LightOrange))
            }

            item.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ErrorOutline, null, tint = ErrorColor, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(err, style = MaterialTheme.typography.bodySmall.copy(color = ErrorColor), maxLines = 2)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (status) {
                    DownloadStatus.DOWNLOADING -> {
                        if (item.supportsResume) {
                            TextButton(onClick = onPause, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(Icons.Outlined.Pause, null, tint = LightOrange, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Pause", color = LightOrange)
                            }
                        }
                        TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.Close, null, tint = ErrorColor, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancel", color = ErrorColor)
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        TextButton(onClick = onResumeOrRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Outlined.PlayArrow, null, tint = PrimaryOrange, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Resume", color = PrimaryOrange)
                        }
                        TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Cancel", color = ErrorColor)
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        if (item.outputUri != null) {
                            TextButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(Icons.Outlined.CheckCircle, null, tint = SuccessColor, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Play", color = SuccessColor)
                            }
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Close, "Remove record", tint = SecondaryText)
                        }
                    }
                    DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                        if (item.canRetry || status == DownloadStatus.CANCELLED) {
                            TextButton(onClick = onResumeOrRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(Icons.Outlined.Refresh, null, tint = PrimaryOrange, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Retry", color = PrimaryOrange)
                            }
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Close, "Remove record", tint = SecondaryText)
                        }
                    }
                    else -> {
                        IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Close, "Cancel", tint = ErrorColor)
                        }
                    }
                }
            }
        }
    }
}

private fun formatDlBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
