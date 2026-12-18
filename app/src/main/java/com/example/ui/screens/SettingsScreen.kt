package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.preferences.AppThemeAccent
import com.example.data.preferences.NetworkPreferences
import com.example.data.preferences.SecurityPreferences
import com.example.data.preferences.VideoQualityOption
import com.example.data.storage.MediaStorageManager
import com.example.data.update.UpdateInfo
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.PerformanceSnapshot
import com.example.domain.model.SpeedLimitOption
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.OrangeTintSurface
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SecondaryText
import java.util.Locale

@Composable
fun SettingsScreen(
    performanceSnapshot: PerformanceSnapshot,
    themeAccent: AppThemeAccent,
    videoQuality: VideoQualityOption,
    networkPrefs: NetworkPreferences,
    securityPrefs: SecurityPreferences,
    keepHistory: Boolean,
    storageInfo: MediaStorageManager.StorageInfo?,
    updateInfo: UpdateInfo,
    paddingValues: PaddingValues,
    onSelectQualityMode: (AnimationQualityMode) -> Unit,
    onSelectThemeAccent: (AppThemeAccent) -> Unit,
    onSelectVideoQuality: (VideoQualityOption) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleWarnMobile: (Boolean) -> Unit,
    onToggleBatteryAware: (Boolean) -> Unit,
    onSelectSpeedLimit: (SpeedLimitOption) -> Unit,
    onToggleKeepHistory: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onClearCache: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenAdapters: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onReplayIntro: () -> Unit,
    onCheckUpdates: () -> Unit,
    onLoadStorage: () -> Unit
) {
    LaunchedEffect(Unit) { onLoadStorage() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall.copy(color = PrimaryText, fontWeight = FontWeight.Bold))

        // 1. Security & Private Vault
        SettingsSectionHeader(Icons.Outlined.Security, "Privacy, Lock & Vault")
        SettingsCard {
            SettingsActionRow(
                icon = Icons.Outlined.Lock,
                title = "Private Vault & App Lock",
                subtitle = if (securityPrefs.hasPinConfigured) "AES-256-GCM Vault · PIN configured" else "Configure PIN, biometrics & encrypted media",
                onClick = onOpenVault
            )
            HorizontalDivider(color = DividerColor)
            SettingsSwitchRow(
                title = "Save Extraction History",
                subtitle = "Keep analyzed links locally on this device only",
                checked = keepHistory,
                onCheckedChange = onToggleKeepHistory
            )
            HorizontalDivider(color = DividerColor)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(onClick = onClearHistory, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = ErrorColor, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear History", color = ErrorColor)
                }
                TextButton(onClick = onClearCache, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = LightOrange, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear Cache", color = LightOrange)
                }
            }
        }

        // 2. Network Controls
        SettingsSectionHeader(Icons.Outlined.NetworkCheck, "Network Controls")
        SettingsCard {
            SettingsSwitchRow(
                title = "Wi-Fi Only Downloads",
                subtitle = "Block downloads on cellular mobile data",
                checked = networkPrefs.wifiOnlyMode,
                onCheckedChange = onToggleWifiOnly
            )
            HorizontalDivider(color = DividerColor)
            SettingsSwitchRow(
                title = "Mobile Data Warning",
                subtitle = "Prompt before downloading on metered networks",
                checked = networkPrefs.warnOnMobileData,
                onCheckedChange = onToggleWarnMobile
            )
            HorizontalDivider(color = DividerColor)
            SettingsSwitchRow(
                title = "Battery-Aware Downloading",
                subtitle = "Adapt graphics and alert under power saver mode",
                checked = networkPrefs.batteryAwareMode,
                onCheckedChange = onToggleBatteryAware
            )
            HorizontalDivider(color = DividerColor)
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text("Download Speed Limit", style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                Spacer(modifier = Modifier.height(6.dp))
                SpeedLimitOption.entries.forEach { limit ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectSpeedLimit(limit) }
                    ) {
                        RadioButton(
                            selected = networkPrefs.speedLimit == limit,
                            onClick = { onSelectSpeedLimit(limit) },
                            colors = RadioButtonDefaults.colors(selectedColor = PrimaryOrange, unselectedColor = SecondaryText)
                        )
                        Text(limit.label, color = PrimaryText, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // 3. On-Device Extraction & Quality
        SettingsSectionHeader(Icons.Outlined.HighQuality, "Extraction & Quality")
        SettingsCard {
            SettingsActionRow(
                icon = Icons.Outlined.Public,
                title = "Platform Compatibility (12 Adapters)",
                subtitle = "Inspect honest on-device extraction support status",
                onClick = onOpenAdapters
            )
            HorizontalDivider(color = DividerColor)
            VideoQualityOption.entries.forEachIndexed { idx, q ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onSelectVideoQuality(q) }
                        .padding(horizontal = 14.dp)
                ) {
                    RadioButton(
                        selected = videoQuality == q,
                        onClick = { onSelectVideoQuality(q) },
                        colors = RadioButtonDefaults.colors(selectedColor = PrimaryOrange, unselectedColor = SecondaryText)
                    )
                    Text(
                        "${q.label}${if (q == VideoQualityOption.P1080) " (Default)" else ""}",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = if (videoQuality == q) PrimaryOrange else PrimaryText
                        )
                    )
                }
                if (idx < VideoQualityOption.entries.lastIndex) HorizontalDivider(color = DividerColor, modifier = Modifier.padding(horizontal = 14.dp))
            }
        }

        // 4. Graphics & Performance
        SettingsSectionHeader(Icons.Outlined.AutoAwesome, "Graphics & Performance")
        SettingsCard {
            Surface(
                color = OrangeTintSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                Text(
                    text = String.format(
                        Locale.US,
                        "Active: %s · %.0f / %d FPS · %s",
                        performanceSnapshot.effectiveTier.label,
                        performanceSnapshot.actualFps,
                        performanceSnapshot.effectiveTier.targetFps,
                        performanceSnapshot.thermalStatusLabel
                    ),
                    style = MaterialTheme.typography.labelMedium.copy(color = LightOrange),
                    modifier = Modifier.padding(10.dp)
                )
            }
            AnimationQualityMode.entries.forEach { mode ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { onSelectQualityMode(mode) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    RadioButton(
                        selected = performanceSnapshot.configuredMode == mode,
                        onClick = { onSelectQualityMode(mode) },
                        colors = RadioButtonDefaults.colors(selectedColor = PrimaryOrange, unselectedColor = SecondaryText)
                    )
                    Column {
                        Text(mode.label, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                        Text(mode.description, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                    }
                }
            }
        }

        // 5. Theme
        SettingsSectionHeader(Icons.Outlined.Palette, "Theme Accent")
        SettingsCard {
            AppThemeAccent.entries.forEach { accent ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onSelectThemeAccent(accent) }
                        .padding(horizontal = 14.dp)
                ) {
                    RadioButton(
                        selected = themeAccent == accent,
                        onClick = { onSelectThemeAccent(accent) },
                        colors = RadioButtonDefaults.colors(selectedColor = PrimaryOrange, unselectedColor = SecondaryText)
                    )
                    Text("${accent.label} Accent", color = PrimaryText)
                }
            }
        }

        // 6. Storage Info
        SettingsSectionHeader(Icons.Outlined.Storage, "Storage Usage")
        SettingsCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val info = storageInfo
                Text("Saved Media Files: ${info?.fileCount ?: 0}", color = PrimaryText, style = MaterialTheme.typography.titleSmall)
                Text("Used by Pyra Hole: ${formatSettingsBytes(info?.usedBytes ?: 0L)}", color = LightOrange, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Free on Device: ${formatSettingsBytes(info?.availableBytes ?: 0L)} / ${formatSettingsBytes(info?.totalBytes ?: 0L)}",
                    color = SecondaryText,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // 7. Diagnostics, Intro & Updates
        SettingsSectionHeader(Icons.Outlined.Info, "About, Diagnostics & Updates")
        SettingsCard {
            SettingsActionRow(
                icon = Icons.Outlined.BugReport,
                title = "Local Diagnostics",
                subtitle = "On-device event logs (never uploaded)",
                onClick = onOpenDiagnostics
            )
            HorizontalDivider(color = DividerColor)
            SettingsActionRow(
                icon = Icons.Outlined.Replay,
                title = "Replay Cinematic Intro",
                subtitle = "Watch the black-hole launch animation again",
                onClick = onReplayIntro
            )
            HorizontalDivider(color = DividerColor)
            SettingsActionRow(
                icon = Icons.Outlined.SystemUpdate,
                title = "Version ${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})",
                subtitle = updateInfo.statusMessage,
                onClick = onCheckUpdates
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SettingsSectionHeader(icon: ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = PrimaryOrange, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium.copy(color = PrimaryText))
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, DividerColor),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column { content() }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
            Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = PureBlack, checkedTrackColor = PrimaryOrange)
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = PrimaryOrange, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
            Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = SecondaryText)
    }
}

private fun formatSettingsBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", bytes / (1024f * 1024f * 1024f))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
