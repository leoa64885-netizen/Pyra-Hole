package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.data.database.FolderRecordEntity
import com.example.data.media.MediaMetadataExtractor
import com.example.domain.model.LocalVideoItem
import com.example.domain.model.MediaMetadataInfo
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataViewerScreen(
    initialMetadata: MediaMetadataInfo?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var metadata by remember(initialMetadata) { mutableStateOf(initialMetadata) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            isLoading = true
            errorMsg = null
            scope.launch {
                MediaMetadataExtractor.inspect(context, uri)
                    .onSuccess { metadata = it }
                    .onFailure { errorMsg = it.message ?: "Unable to read file metadata." }
                isLoading = false
            }
        }
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("metadata_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Metadata Viewer") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedButton(
                onClick = { picker.launch(arrayOf("video/*", "audio/*", "image/*")) },
                border = BorderStroke(1.dp, PrimaryOrange),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("metadata_pick_button")
            ) {
                Icon(Icons.Outlined.ManageSearch, contentDescription = null, tint = PrimaryOrange)
                Spacer(Modifier.width(8.dp))
                Text(if (metadata == null) "Inspect Media File" else "Inspect Another File", color = PrimaryOrange)
            }

            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = PrimaryOrange)
            }
            errorMsg?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium.copy(color = ErrorColor))
            }

            metadata?.let { info ->
                MetadataSectionCard(
                    title = "General",
                    rows = listOf(
                        "File Name" to info.displayName,
                        "Container" to info.containerFormat,
                        "MIME Type" to info.mimeType,
                        "File Size" to formatBytesShort(info.sizeBytes),
                        "Duration" to formatDurationMs(info.durationMs),
                        "Source" to info.locationLabel,
                        "Created" to (info.creationDate ?: "Not specified"),
                        "Embedded Artwork" to if (info.hasEmbeddedArtwork) "Yes" else "No"
                    )
                )
                MetadataSectionCard(
                    title = "Video Stream",
                    rows = listOf(
                        "Codec" to (info.videoCodec ?: "None / N/A"),
                        "Resolution" to if (info.width > 0 && info.height > 0) "${info.width} × ${info.height}" else "N/A",
                        "Frame Rate" to if (info.fps > 0f) String.format(Locale.US, "%.2f fps", info.fps) else "N/A",
                        "Rotation" to "${info.rotationDegrees}°",
                        "Bitrate" to if (info.bitrateBps > 0L) String.format(Locale.US, "%.2f Mbps", info.bitrateBps / 1_000_000.0) else "N/A"
                    )
                )
                MetadataSectionCard(
                    title = "Audio Stream",
                    rows = listOf(
                        "Codec" to (info.audioCodec ?: "None / N/A"),
                        "Channels" to if (info.audioChannels > 0) "${info.audioChannels}" else "N/A",
                        "Sample Rate" to if (info.sampleRateHz > 0) "${info.sampleRateHz} Hz" else "N/A"
                    )
                )
            }
        }
    }
}

@Composable
private fun MetadataSectionCard(title: String, rows: List<Pair<String, String>>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, DividerColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryOrange, fontWeight = FontWeight.Bold))
            HorizontalDivider(color = DividerColor)
            rows.forEach { (k, v) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(k, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText), modifier = Modifier.weight(0.42f))
                    Text(v, style = MaterialTheme.typography.bodySmall.copy(color = PrimaryText, fontWeight = FontWeight.Medium), modifier = Modifier.weight(0.58f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private data class BrowsedFileItem(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaBrowserScreen(
    appVideos: List<LocalVideoItem>,
    savedFolders: List<FolderRecordEntity>,
    onAddSafFolder: (Uri, String) -> Unit,
    onPlayMedia: (Uri, String) -> Unit,
    onInspectMedia: (Uri) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var activeFolderUri by remember { mutableStateOf<Uri?>(null) }
    var activeFolderName by remember { mutableStateOf("App Media (Movies/Pyra Hole)") }
    var safFiles by remember { mutableStateOf<List<BrowsedFileItem>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val doc = DocumentFile.fromTreeUri(context, uri)
            val label = doc?.name ?: "Custom Folder"
            onAddSafFolder(uri, label)
            activeFolderUri = uri
            activeFolderName = label
        }
    }

    LaunchedEffect(activeFolderUri) {
        val tree = activeFolderUri ?: run {
            safFiles = emptyList()
            return@LaunchedEffect
        }
        isScanning = true
        safFiles = withContext(Dispatchers.IO) {
            val doc = DocumentFile.fromTreeUri(context, tree) ?: return@withContext emptyList()
            doc.listFiles()
                .filter { it.isFile }
                .map {
                    BrowsedFileItem(
                        uri = it.uri,
                        name = it.name ?: "Unnamed",
                        sizeBytes = it.length(),
                        mimeType = it.type ?: "application/octet-stream"
                    )
                }
                .sortedBy { it.name.lowercase(Locale.US) }
        }
        isScanning = false
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("browser_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Media Browser") },
                actions = {
                    IconButton(
                        onClick = { treePicker.launch(null) },
                        modifier = Modifier.size(48.dp).testTag("browser_add_folder")
                    ) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = "Open folder", tint = PrimaryOrange)
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Sources", style = MaterialTheme.typography.labelLarge.copy(color = SecondaryText))
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = activeFolderUri == null,
                        onClick = {
                            activeFolderUri = null
                            activeFolderName = "App Media (Movies/Pyra Hole)"
                        },
                        label = { Text("Pyra Hole") },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    OutlinedButton(
                        onClick = { treePicker.launch(null) },
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Folder", color = PrimaryText)
                    }
                }
            }

            if (savedFolders.any { it.isSafFolder && !it.treeUriString.isNullOrBlank() }) {
                items(savedFolders.filter { it.isSafFolder && !it.treeUriString.isNullOrBlank() }, key = { "folder_${it.id}" }) { folder ->
                    val uri = Uri.parse(folder.treeUriString)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (activeFolderUri == uri) OrangeTintSurface else CardBackground),
                        border = BorderStroke(1.dp, if (activeFolderUri == uri) PrimaryOrange else DividerColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            activeFolderUri = uri
                            activeFolderName = folder.name
                        }
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = PrimaryOrange)
                            Text(folder.name, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(6.dp))
                Text(activeFolderName, style = MaterialTheme.typography.titleMedium.copy(color = PrimaryOrange, fontWeight = FontWeight.SemiBold))
                if (isScanning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = PrimaryOrange)
            }

            if (activeFolderUri == null) {
                if (appVideos.isEmpty()) {
                    item {
                        Text("No videos found in Movies/Pyra Hole yet.", style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText))
                    }
                } else {
                    items(appVideos, key = { "app_${it.id}" }) { item ->
                        BrowserFileRow(
                            name = item.displayName,
                            meta = "${formatBytesShort(item.sizeBytes)} · ${formatDurationMs(item.durationMs)}",
                            onPlay = { onPlayMedia(item.contentUri, item.title) },
                            onInspect = { onInspectMedia(item.contentUri) }
                        )
                    }
                }
            } else {
                if (!isScanning && safFiles.isEmpty()) {
                    item {
                        Text("No files found in this folder.", style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText))
                    }
                } else {
                    items(safFiles, key = { it.uri.toString() }) { f ->
                        BrowserFileRow(
                            name = f.name,
                            meta = "${formatBytesShort(f.sizeBytes)} · ${f.mimeType}",
                            onPlay = { onPlayMedia(f.uri, f.name) },
                            onInspect = { onInspectMedia(f.uri) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserFileRow(
    name: String,
    meta: String,
    onPlay: () -> Unit,
    onInspect: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, DividerColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onPlay)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, tint = PrimaryOrange)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onInspect, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Info, contentDescription = "Inspect metadata", tint = SecondaryText)
            }
        }
    }
}
