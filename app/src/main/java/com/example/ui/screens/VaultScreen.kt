package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.database.VaultItemEntity
import com.example.data.preferences.SecurityPreferences
import com.example.ui.theme.*

@Composable
fun AppLockOverlay(
    biometricAvailable: Boolean,
    biometricEnabled: Boolean,
    onVerifyPin: (String) -> Boolean,
    onRequestBiometric: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = "App locked", tint = PrimaryOrange, modifier = Modifier.size(48.dp))
                Text("Pyra Hole Locked", style = MaterialTheme.typography.headlineSmall.copy(color = PrimaryText, fontWeight = FontWeight.Bold))
                Text("Enter your PIN to continue.", style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText))

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pinInput = it; errorMsg = null },
                    label = { Text("PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().testTag("app_lock_pin_input")
                )

                errorMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(color = ErrorColor)) }

                Button(
                    onClick = {
                        if (!onVerifyPin(pinInput)) {
                            errorMsg = "Incorrect PIN. Try again."
                            pinInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_unlock_button")
                ) {
                    Text("Unlock")
                }

                if (biometricAvailable && biometricEnabled) {
                    OutlinedButton(
                        onClick = onRequestBiometric,
                        border = BorderStroke(1.dp, PrimaryOrange),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("app_lock_biometric_button")
                    ) {
                        Icon(Icons.Outlined.Fingerprint, contentDescription = null, tint = PrimaryOrange)
                        Spacer(Modifier.width(8.dp))
                        Text("Use Biometrics", color = PrimaryOrange)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    securityPrefs: SecurityPreferences,
    isVaultUnlocked: Boolean,
    biometricAvailable: Boolean,
    vaultItems: List<VaultItemEntity>,
    onConfigurePin: (String) -> Boolean,
    onUnlockWithPin: (String) -> Boolean,
    onRequestBiometric: () -> Unit,
    onLockVault: () -> Unit,
    onSetAppLockEnabled: (Boolean) -> Unit,
    onSetBiometricEnabled: (Boolean) -> Unit,
    onSetAutoLockSeconds: (Int) -> Unit,
    onImportUri: (Uri) -> Unit,
    onPreviewItem: (VaultItemEntity) -> Unit,
    onExportItem: (VaultItemEntity) -> Unit,
    onDeleteItem: (VaultItemEntity) -> Unit,
    onBack: () -> Unit
) {
    var pinEntry by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportUri(uri)
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("vault_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Private Vault") },
                actions = {
                    if (isVaultUnlocked && securityPrefs.hasPinConfigured) {
                        IconButton(onClick = onLockVault, modifier = Modifier.size(48.dp).testTag("vault_lock_button")) {
                            Icon(Icons.Outlined.Lock, contentDescription = "Lock vault", tint = PrimaryOrange)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (!securityPrefs.hasPinConfigured) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBackground),
                    border = BorderStroke(1.dp, DividerColor),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.EnhancedEncryption, contentDescription = null, tint = PrimaryOrange, modifier = Modifier.size(36.dp))
                        Text("Set Up Private Vault PIN", style = MaterialTheme.typography.titleLarge.copy(color = PrimaryText, fontWeight = FontWeight.Bold))
                        Text(
                            "Files stored in Private Vault are encrypted with Android Keystore AES-256-GCM inside backup-excluded private storage. Uninstalling the app or clearing app data permanently deletes vault files.",
                            style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                        )
                        OutlinedTextField(
                            value = pinEntry,
                            onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pinEntry = it; pinError = null },
                            label = { Text("New PIN (4–8 digits)") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("vault_setup_pin")
                        )
                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) confirmPin = it; pinError = null },
                            label = { Text("Confirm PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("vault_setup_pin_confirm")
                        )
                        pinError?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(color = ErrorColor)) }
                        Button(
                            onClick = {
                                when {
                                    pinEntry.length < 4 -> pinError = "Enter at least 4 digits."
                                    pinEntry != confirmPin -> pinError = "PINs do not match."
                                    !onConfigurePin(pinEntry) -> pinError = "Invalid PIN format."
                                    else -> {
                                        onUnlockWithPin(pinEntry)
                                        pinEntry = ""
                                        confirmPin = ""
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_setup_save")
                        ) {
                            Text("Create PIN & Open Vault")
                        }
                    }
                }
            }
        } else if (!isVaultUnlocked) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(24.dp))
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = PrimaryOrange, modifier = Modifier.size(52.dp))
                Text("Vault Locked", style = MaterialTheme.typography.headlineSmall.copy(color = PrimaryText, fontWeight = FontWeight.Bold))
                OutlinedTextField(
                    value = pinEntry,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pinEntry = it; pinError = null },
                    label = { Text("Enter Vault PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("vault_unlock_pin")
                )
                pinError?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(color = ErrorColor)) }
                Button(
                    onClick = {
                        if (!onUnlockWithPin(pinEntry)) {
                            pinError = "Incorrect PIN."
                            pinEntry = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_unlock_button")
                ) {
                    Text("Unlock Vault")
                }
                if (biometricAvailable && securityPrefs.biometricEnabled) {
                    OutlinedButton(
                        onClick = onRequestBiometric,
                        border = BorderStroke(1.dp, PrimaryOrange),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_biometric_button")
                    ) {
                        Icon(Icons.Outlined.Fingerprint, contentDescription = null, tint = PrimaryOrange)
                        Spacer(Modifier.width(8.dp))
                        Text("Unlock with Biometrics", color = PrimaryOrange)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBackground),
                        border = BorderStroke(1.dp, DividerColor),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Warning: Local Encryption Only", style = MaterialTheme.typography.titleSmall.copy(color = LightOrange, fontWeight = FontWeight.Bold))
                            Text(
                                "Vault files are never backed up to the cloud and are permanently deleted if the app is uninstalled or reset.",
                                style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                            )
                            Button(
                                onClick = { importPicker.launch(arrayOf("video/*", "audio/*", "image/*")) },
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_import_button")
                            ) {
                                Icon(Icons.Outlined.AddModerator, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Encrypt & Import Media")
                            }
                        }
                    }
                }

                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBackground),
                        border = BorderStroke(1.dp, DividerColor),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Security Controls", style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText, fontWeight = FontWeight.SemiBold))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Lock entire app with PIN", style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText))
                                Switch(checked = securityPrefs.appLockEnabled, onCheckedChange = onSetAppLockEnabled)
                            }
                            if (biometricAvailable) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Allow biometric unlock", style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText))
                                    Switch(checked = securityPrefs.biometricEnabled, onCheckedChange = onSetBiometricEnabled)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to "Immediate", 30 to "30s", 120 to "2m", 300 to "5m").forEach { (sec, label) ->
                                    FilterChip(
                                        selected = securityPrefs.autoLockSeconds == sec,
                                        onClick = { onSetAutoLockSeconds(sec) },
                                        label = { Text(label) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                }
                            }
                            TextButton(onClick = { showChangePinDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Change PIN", color = PrimaryOrange)
                            }
                        }
                    }
                }

                item {
                    Text("Encrypted Items (${vaultItems.size})", style = MaterialTheme.typography.titleSmall.copy(color = SecondaryText))
                }

                if (vaultItems.isEmpty()) {
                    item {
                        Text("No encrypted files in your vault yet.", style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText))
                    }
                } else {
                    items(vaultItems, key = { it.id }) { item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardBackground),
                            border = BorderStroke(1.dp, DividerColor),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, tint = PrimaryOrange)
                                Column(Modifier.weight(1f)) {
                                    Text(item.originalDisplayName, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(formatBytesShort(item.originalSizeBytes), style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                                }
                                IconButton(onClick = { onPreviewItem(item) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Preview encrypted item", tint = PrimaryOrange)
                                }
                                IconButton(onClick = { onExportItem(item) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.LockOpen, contentDescription = "Decrypt and export", tint = PrimaryText)
                                }
                                IconButton(onClick = { onDeleteItem(item) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete permanently", tint = ErrorColor)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showChangePinDialog) {
        var newPin by remember { mutableStateOf("") }
        var newPinError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            containerColor = CardBackground,
            title = { Text("Change Vault PIN", color = PrimaryText) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) newPin = it; newPinError = null },
                        label = { Text("New PIN (4–8 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    newPinError?.let { Text(it, color = ErrorColor, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (onConfigurePin(newPin)) showChangePinDialog = false
                        else newPinError = "Enter 4–8 digits."
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Save", color = PrimaryOrange) }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel", color = SecondaryText)
                }
            }
        )
    }
}
