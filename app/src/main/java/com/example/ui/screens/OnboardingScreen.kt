package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.DeviceCapabilitiesReport
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.DividerColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SuccessColor
import java.util.Locale

@Composable
fun OnboardingScreen(
    capabilities: DeviceCapabilitiesReport,
    onFinish: () -> Unit
) {
    var notifGranted by remember { mutableStateOf(capabilities.notificationsGranted) }
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
    }

    Surface(color = DeepBlack, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "PYRA HOLE",
                style = MaterialTheme.typography.headlineLarge.copy(
                    color = PrimaryOrange,
                    letterSpacing = 3.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = "Local-first media extraction, organized library, 8 built-in tools, and encrypted vault. Zero ads. Zero tracking. No external server required.",
                style = MaterialTheme.typography.bodyLarge.copy(color = SecondaryText)
            )

            // Real Device Capability Checks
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
                        text = "Device Readiness Check",
                        style = MaterialTheme.typography.titleMedium.copy(color = PrimaryText)
                    )
                    CapabilityRow(
                        icon = Icons.Outlined.Info,
                        title = "Android ${capabilities.androidVersion} (API ${capabilities.apiLevel})",
                        subtitle = if (capabilities.apiLevel >= 26) "Supported (minimum API 26)" else "Below minimum API 26",
                        ok = capabilities.apiLevel >= 26
                    )
                    CapabilityRow(
                        icon = Icons.Outlined.Memory,
                        title = "OpenGL ES ${capabilities.glEsVersion}",
                        subtitle = if (capabilities.hasHardwareGl3) "Hardware GPU black-hole shader ready" else "Canvas fallback active",
                        ok = true
                    )
                    CapabilityRow(
                        icon = Icons.Outlined.Storage,
                        title = String.format(Locale.US, "%.1f GB Available", capabilities.availableStorageBytes / (1024f * 1024f * 1024f)),
                        subtitle = if (capabilities.supportsScopedStorage) "Scoped MediaStore & SAF folders supported" else "Legacy folder storage active",
                        ok = capabilities.availableStorageBytes > 100L * 1024L * 1024L
                    )
                    CapabilityRow(
                        icon = Icons.Outlined.Security,
                        title = "Hardware Security",
                        subtitle = if (capabilities.hasBiometricHardware) "Biometric + Android Keystore Vault ready" else "PIN + Android Keystore Vault ready",
                        ok = true
                    )
                }
            }

            // Optional Notifications Permission Card
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifGranted) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBackground),
                    border = BorderStroke(1.dp, PrimaryOrange.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Notifications, null, tint = PrimaryOrange, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Download Notifications (Optional)", style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                        }
                        Text(
                            text = "Allow notifications to monitor background downloads with Pause and Cancel actions. You can skip this and still use every feature.",
                            style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                        )
                        OutlinedButton(
                            onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            border = BorderStroke(1.dp, PrimaryOrange),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Allow Notifications", color = LightOrange)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = onFinish,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryOrange,
                    contentColor = PureBlack
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("onboarding_continue_button")
            ) {
                Text("Enter Pyra Hole", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun CapabilityRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    ok: Boolean
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, null, tint = PrimaryOrange, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText, fontWeight = FontWeight.Medium))
            Text(subtitle, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
        }
        Icon(
            Icons.Outlined.CheckCircle,
            contentDescription = if (ok) "Ready" else "Warning",
            tint = if (ok) SuccessColor else LightOrange,
            modifier = Modifier.size(18.dp)
        )
    }
}
