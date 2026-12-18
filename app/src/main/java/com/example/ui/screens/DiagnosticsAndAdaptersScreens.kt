package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.error.DiagnosticEntry
import com.example.domain.model.AdapterStatus
import com.example.domain.model.CompatibilityLevel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    entries: List<DiagnosticEntry>,
    onClear: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("diagnostics_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Local Diagnostics") },
                actions = {
                    IconButton(
                        onClick = {
                            val text = entries.joinToString("\n") {
                                "${dateFormat.format(Date(it.timestampMs))} [${it.level}/${it.tag}] ${it.message}"
                            }
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("Pyra Hole Diagnostics", text))
                        },
                        modifier = Modifier.size(48.dp).testTag("diagnostics_copy")
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy diagnostics", tint = PrimaryOrange)
                    }
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.size(48.dp).testTag("diagnostics_clear")
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear diagnostics", tint = SecondaryText)
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBackground),
                    border = BorderStroke(1.dp, DividerColor),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Zero telemetry. Logs stay strictly in memory on this device and URL query tokens are redacted.",
                        style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText),
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
            if (entries.isEmpty()) {
                item {
                    Text("No diagnostic events recorded in this session.", style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText))
                }
            } else {
                items(entries.reversed()) { entry ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBackground),
                        border = BorderStroke(1.dp, DividerColor),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val color = when (entry.level) {
                                "E", "ERROR" -> ErrorColor
                                "W", "WARN" -> LightOrange
                                else -> SuccessColor
                            }
                            Text(
                                text = "${dateFormat.format(Date(entry.timestampMs))} · ${entry.level} · ${entry.tag}",
                                style = MaterialTheme.typography.labelSmall.copy(color = color, fontWeight = FontWeight.SemiBold)
                            )
                            Text(entry.message, style = MaterialTheme.typography.bodySmall.copy(color = PrimaryText))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdapterStatusScreen(
    statuses: List<AdapterStatus>,
    onBack: () -> Unit
) {
    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("adapters_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Platform Compatibility") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = "Pyra Hole runs an independent on-device engine without an external server. It never bypasses DRM, paywalls, or login restrictions.",
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                )
            }
            items(statuses, key = { it.platformId }) { status ->
                val badgeColor = when (status.level) {
                    CompatibilityLevel.FULL -> SuccessColor
                    CompatibilityLevel.PARTIAL -> LightOrange
                    CompatibilityLevel.METADATA_ONLY -> PrimaryOrange
                    CompatibilityLevel.UNSUPPORTED -> ErrorColor
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBackground),
                    border = BorderStroke(1.dp, DividerColor),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(status.displayName, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText, fontWeight = FontWeight.Bold))
                            Surface(
                                color = badgeColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = status.level.label,
                                    style = MaterialTheme.typography.labelSmall.copy(color = badgeColor, fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (status.domains.isNotEmpty()) {
                            Text(status.domains.joinToString(", "), style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText))
                        }
                        Text(status.note, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                    }
                }
            }
        }
    }
}
