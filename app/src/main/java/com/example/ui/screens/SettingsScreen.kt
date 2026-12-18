package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.preferences.AppThemeAccent
import com.example.data.preferences.VideoQualityOption
import com.example.data.storage.MediaStorageManager
import com.example.domain.model.AnimationQualityMode
import com.example.domain.model.PerformanceSnapshot
import com.example.performance.GraphicsCapabilities
import com.example.performance.GraphicsQualityProfile
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.OrangeTintSurface
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SuccessColor
import com.example.ui.viewmodel.BackendConnectionState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    performanceSnapshot: PerformanceSnapshot,
    graphicsProfile: GraphicsQualityProfile,
    graphicsCapabilities: GraphicsCapabilities,
    themeAccent: AppThemeAccent,
    videoQuality: VideoQualityOption,
    backendUrl: String,
    backendConnectionState: BackendConnectionState,
    storageInfo: MediaStorageManager.StorageInfo?,
    onSelectQualityMode: (AnimationQualityMode) -> Unit,
    onSelectThemeAccent: (AppThemeAccent) -> Unit,
    onSelectVideoQuality: (VideoQualityOption) -> Unit,
    onSaveAndTestBackend: (String) -> Unit,
    onCheckBackendHealth: () -> Unit,
    onLoadStorage: () -> Unit,
    onBack: () -> Unit
) {
    var serverInput by remember(backendUrl) { mutableStateOf(backendUrl) }

    LaunchedEffect(Unit) {
        onLoadStorage()
        onCheckBackendHealth()
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DeepBlack,
                    titleContentColor = PrimaryText,
                    navigationIconContentColor = PrimaryText
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Backend Server Configuration (Windows Laptop / Cloud)
            SectionHeader(
                icon = Icons.Outlined.CloudQueue,
                title = "Backend Server"
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Enter your Windows laptop's Wi-Fi IP or server URL (default port 8765).",
                        style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                    )

                    OutlinedTextField(
                        value = serverInput,
                        onValueChange = { serverInput = it },
                        singleLine = true,
                        label = { Text("Laptop IP or Backend URL") },
                        placeholder = { Text("192.168.1.42:8765") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { onSaveAndTestBackend(serverInput) }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = PrimaryOrange,
                            unfocusedBorderColor = DividerColor,
                            focusedLabelColor = PrimaryOrange,
                            unfocusedLabelColor = SecondaryText,
                            focusedTextColor = PrimaryText,
                            unfocusedTextColor = PrimaryText,
                            cursorColor = PrimaryOrange
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backend_url_input")
                    )

                    Button(
                        onClick = { onSaveAndTestBackend(serverInput) },
                        enabled = backendConnectionState !is BackendConnectionState.Checking,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PrimaryOrange,
                            contentColor = PureBlack
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("test_backend_connection_button")
                    ) {
                        if (backendConnectionState is BackendConnectionState.Checking) {
                            CircularProgressIndicator(
                                color = PureBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Testing Connection...", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Text("Save & Test Connection", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    BackendHealthBanner(
                        backendUrl = backendUrl,
                        state = backendConnectionState
                    )
                }
            }

            // 2. Video Quality Selector
            SectionHeader(
                icon = Icons.Outlined.HighQuality,
                title = "Video Quality Selector"
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    VideoQualityOption.entries.forEachIndexed { index, quality ->
                        val selected = videoQuality == quality
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable { onSelectVideoQuality(quality) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("quality_option_${quality.name.lowercase()}")
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectVideoQuality(quality) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = PrimaryOrange,
                                    unselectedColor = SecondaryText
                                )
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = quality.label,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            color = if (selected) PrimaryOrange else PrimaryText
                                        )
                                    )
                                    if (quality == VideoQualityOption.P1080) {
                                        Surface(
                                            color = OrangeTintSurface,
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "Default",
                                                style = MaterialTheme.typography.labelSmall.copy(color = LightOrange),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = if (quality.isUltra) {
                                        "Selected automatically when natively available on the source video (never upscaled)."
                                    } else {
                                        "Preferred native extraction quality when available on source."
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                                )
                            }
                        }
                        if (index < VideoQualityOption.entries.lastIndex) {
                            HorizontalDivider(
                                color = DividerColor,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                }
            }

            // 3. Theme Customization
            SectionHeader(
                icon = Icons.Outlined.Palette,
                title = "Theme Customization"
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    AppThemeAccent.entries.forEachIndexed { index, accent ->
                        val selected = themeAccent == accent
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable { onSelectThemeAccent(accent) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("theme_option_${accent.name.lowercase()}")
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectThemeAccent(accent) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = PrimaryOrange,
                                    unselectedColor = SecondaryText
                                )
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "${accent.label} Accent",
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = if (selected) PrimaryOrange else PrimaryText
                                )
                            )
                        }
                        if (index < AppThemeAccent.entries.lastIndex) {
                            HorizontalDivider(
                                color = DividerColor,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                }
            }

            // 4. Storage Information
            SectionHeader(
                icon = Icons.Outlined.Storage,
                title = "Storage Information"
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val info = storageInfo
                    Text(
                        text = "Saved Media Files: ${info?.fileCount ?: 0}",
                        style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText)
                    )
                    Text(
                        text = "Storage Used by Pyra Hole: ${formatBytes(info?.usedBytes ?: 0L)}",
                        style = MaterialTheme.typography.bodyMedium.copy(color = LightOrange)
                    )
                    Text(
                        text = "Available Device Storage: ${formatBytes(info?.availableBytes ?: 0L)} (Total: ${formatBytes(info?.totalBytes ?: 0L)})",
                        style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                    )
                    Text(
                        text = "Destination: Movies/Pyra Hole",
                        style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                    )
                }
            }

            // 5. Animation Quality & Performance
            SectionHeader(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.animation_quality_title)
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Surface(
                        color = OrangeTintSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Active: %s · %.0f / %d FPS",
                                    performanceSnapshot.effectiveTier.label,
                                    performanceSnapshot.actualFps,
                                    performanceSnapshot.effectiveTier.targetFps
                                ),
                                style = MaterialTheme.typography.labelMedium.copy(color = LightOrange)
                            )
                        }
                    }

                    AnimationQualityMode.entries.forEachIndexed { index, mode ->
                        val selected = performanceSnapshot.configuredMode == mode
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable { onSelectQualityMode(mode) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectQualityMode(mode) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = PrimaryOrange,
                                    unselectedColor = SecondaryText
                                )
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        color = if (selected) PrimaryOrange else PrimaryText
                                    )
                                )
                                Text(
                                    text = mode.description,
                                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                                )
                            }
                        }
                        if (index < AnimationQualityMode.entries.lastIndex) {
                            HorizontalDivider(
                                color = DividerColor,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                        }
                    }
                }
            }

            // 6. About Application
            SectionHeader(
                icon = Icons.Outlined.Info,
                title = stringResource(R.string.about_title)
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium.copy(color = PrimaryText)
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium.copy(color = LightOrange)
                    )
                    Text(
                        text = if (backendUrl.isNotBlank()) {
                            "Extraction Backend: $backendUrl"
                        } else {
                            "Extraction Backend: Not configured (Enter laptop IP above)"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun BackendHealthBanner(
    backendUrl: String,
    state: BackendConnectionState
) {
    when (state) {
        is BackendConnectionState.Idle -> {
            val text = if (backendUrl.isBlank()) {
                "Not configured. Run start-server.bat on your Windows laptop and enter its LAN IP."
            } else {
                "Saved server: $backendUrl"
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
            )
        }
        is BackendConnectionState.Checking -> Unit
        is BackendConnectionState.Connected -> {
            Surface(
                color = SuccessColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, SuccessColor.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = SuccessColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = state.status.message,
                        style = MaterialTheme.typography.bodySmall.copy(color = SuccessColor)
                    )
                }
            }
        }
        is BackendConnectionState.Failed -> {
            Surface(
                color = ErrorColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = ErrorColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall.copy(color = ErrorColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PrimaryOrange,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(color = PrimaryText)
        )
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", bytes / (1024f * 1024f * 1024f))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
        else -> "$bytes B"
    }
}
