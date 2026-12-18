package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoDetailScaffold(
    title: String,
    icon: ImageVector,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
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
                            .testTag("info_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = PrimaryOrange,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
    }
}

@Composable
fun AutoDetectDetailScreen(onBack: () -> Unit) {
    InfoDetailScaffold(
        title = "Auto Link Detection",
        icon = Icons.Outlined.AutoAwesome,
        onBack = onBack
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Seamless Clipboard Sniffing",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryOrange,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = stringResource(R.string.info_auto_detect_body),
                    style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText)
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Public,
                        contentDescription = null,
                        tint = PrimaryOrange,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Supported Platforms",
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = PrimaryText,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
                Text(
                    text = stringResource(R.string.supported_platforms_list),
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

@Composable
fun ExtractionDetailScreen(onBack: () -> Unit) {
    InfoDetailScaffold(
        title = "Extraction & Processing",
        icon = Icons.Outlined.DonutLarge,
        onBack = onBack
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "On-Device Extraction Engine",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryOrange,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "Pyra Hole analyzes links directly on your device with no external laptop or backend server required. Direct media URLs and supported public platforms expose genuine stream qualities; restricted or DRM-protected platforms display honest metadata-only notices without bypassing protections.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText)
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Genuine Resolution Selection",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryText,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "Pyra Hole never upscales lower-resolution sources or fakes 4K streams. It automatically selects your preferred resolution when natively available on the source video, or falls back to the highest genuine quality available.",
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                )
            }
        }
    }
}

@Composable
fun GraphicsDetailScreen(onBack: () -> Unit) {
    InfoDetailScaffold(
        title = "Graphics & Performance",
        icon = Icons.Outlined.Memory,
        onBack = onBack
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "OpenGL ES 3.0 Rendering Engine",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryOrange,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "Pyra Hole utilizes a custom high-performance OpenGL ES 3.0 rendering pipeline with GLSL shaders, dynamic particle accretion, gravitational lensing distortion, and tiered quality presets for maximum battery efficiency.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText)
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Adaptive Quality Tiers",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryText,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "The application automatically scales particle counts, shader passes, and frame pacing based on your device GPU capabilities or your manual preference in Settings.",
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                )
            }
        }
    }
}

@Composable
fun StorageDetailScreen(onBack: () -> Unit) {
    InfoDetailScaffold(
        title = "Storage & Privacy",
        icon = Icons.Outlined.Security,
        onBack = onBack
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Scoped MediaStore Storage",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryOrange,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "All extracted videos are saved securely into the device's standard Movies/Pyra Hole directory via Android Scoped Storage and MediaStore APIs, ensuring seamless accessibility across media players.",
                    style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText)
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Complete Data Privacy",
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryText,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "Your clipboard history, extracted links, and downloaded files remain strictly private on your device. No personal telemetry or link tracking is collected.",
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                )
            }
        }
    }
}
