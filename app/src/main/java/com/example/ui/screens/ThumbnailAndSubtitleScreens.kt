package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.database.SubtitleRecordEntity
import com.example.data.media.SubtitleFormat
import com.example.data.media.SubtitleManager
import com.example.data.media.ThumbnailExtractor
import com.example.domain.model.SubtitleCue
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThumbnailExtractorScreen(
    initialUri: Uri?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mediaUri by remember(initialUri) { mutableStateOf(initialUri) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var positionFraction by remember { mutableFloatStateOf(0.1f) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            mediaUri = uri
            previewBitmap = null
            statusMsg = null
        }
    }

    LaunchedEffect(mediaUri) {
        val uri = mediaUri ?: return@LaunchedEffect
        durationMs = ThumbnailExtractor.getDurationMs(context, uri)
        previewBitmap = ThumbnailExtractor.extractEmbeddedArtwork(context, uri)
            ?: ThumbnailExtractor.extractFrame(context, uri, (durationMs * 0.1f).toLong())
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("thumbnail_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Thumbnail Extractor") }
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
                onClick = { picker.launch(arrayOf("video/*", "audio/*")) },
                border = BorderStroke(1.dp, PrimaryOrange),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("thumbnail_pick_button")
            ) {
                Icon(Icons.Outlined.Image, contentDescription = null, tint = PrimaryOrange)
                Spacer(Modifier.width(8.dp))
                Text(if (mediaUri == null) "Select Video or Audio" else "Change Source", color = PrimaryOrange)
            }

            if (mediaUri != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CardBackground),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Extracted frame preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text("No preview extracted yet", color = SecondaryText)
                    }
                }

                if (durationMs > 0L) {
                    val targetMs = (positionFraction * durationMs).toLong()
                    Text("Timestamp: ${formatDurationMs(targetMs)} / ${formatDurationMs(durationMs)}", color = PrimaryText, style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = positionFraction,
                        onValueChange = { positionFraction = it },
                        colors = SliderDefaults.colors(thumbColor = PrimaryOrange, activeTrackColor = PrimaryOrange)
                    )
                    Button(
                        onClick = {
                            val uri = mediaUri ?: return@Button
                            isWorking = true
                            scope.launch {
                                val frame = ThumbnailExtractor.extractFrame(context, uri, targetMs)
                                previewBitmap = frame
                                statusMsg = if (frame != null) "Captured frame at ${formatDurationMs(targetMs)}." else "Could not decode frame at this timestamp."
                                isWorking = false
                            }
                        },
                        enabled = !isWorking,
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("thumbnail_capture_button")
                    ) {
                        Text("Extract Frame at Timestamp")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val bmp = previewBitmap ?: return@OutlinedButton
                            isWorking = true
                            scope.launch {
                                ThumbnailExtractor.exportBitmap(context, bmp, "PyraHole_Cover_${System.currentTimeMillis()}", asPng = false)
                                    .onSuccess { statusMsg = "Saved JPEG to Pictures/Pyra Hole." }
                                    .onFailure { statusMsg = "Save failed: ${it.message}" }
                                isWorking = false
                            }
                        },
                        enabled = previewBitmap != null && !isWorking,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("thumbnail_save_jpg")
                    ) {
                        Text("Save JPEG", color = PrimaryText)
                    }
                    OutlinedButton(
                        onClick = {
                            val bmp = previewBitmap ?: return@OutlinedButton
                            isWorking = true
                            scope.launch {
                                ThumbnailExtractor.exportBitmap(context, bmp, "PyraHole_Cover_${System.currentTimeMillis()}", asPng = true)
                                    .onSuccess { statusMsg = "Saved PNG to Pictures/Pyra Hole." }
                                    .onFailure { statusMsg = "Save failed: ${it.message}" }
                                isWorking = false
                            }
                        },
                        enabled = previewBitmap != null && !isWorking,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("thumbnail_save_png")
                    ) {
                        Text("Save PNG", color = PrimaryText)
                    }
                }

                statusMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall.copy(color = LightOrange))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubtitleManagerScreen(
    records: List<SubtitleRecordEntity>,
    onSaveRecord: (String, String, Int, Uri) -> Unit,
    onDeleteRecord: (Long) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loadedTitle by remember { mutableStateOf("") }
    var loadedFormat by remember { mutableStateOf<SubtitleFormat?>(null) }
    var cues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var pendingExportContent by remember { mutableStateOf<String?>(null) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "subtitles.srt"
                        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                        val fmt = SubtitleManager.detectFormat(name, text)
                        val parsed = SubtitleManager.parse(text, fmt)
                        Triple(name, fmt, parsed)
                    }
                }
                result.onSuccess { (name, fmt, parsed) ->
                    loadedTitle = name
                    loadedFormat = fmt
                    cues = parsed
                    statusMsg = "Parsed ${parsed.size} cues (${fmt.label})."
                    onSaveRecord(name, fmt.ext.uppercase(), parsed.size, uri)
                }.onFailure {
                    statusMsg = "Failed to parse subtitle file: ${it.message}"
                }
            }
        }
    }

    val exportDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { destUri ->
        val content = pendingExportContent
        pendingExportContent = null
        if (destUri != null && content != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destUri)?.use { out ->
                            out.write(content.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }
                }.onSuccess {
                    statusMsg = "Subtitle exported successfully."
                }.onFailure {
                    statusMsg = "Export failed: ${it.message}"
                }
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
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("subtitle_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Subtitle Manager") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedButton(
                    onClick = { importPicker.launch(arrayOf("*/*")) },
                    border = BorderStroke(1.dp, PrimaryOrange),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("subtitle_import_button")
                ) {
                    Icon(Icons.Outlined.Subtitles, contentDescription = null, tint = PrimaryOrange)
                    Spacer(Modifier.width(8.dp))
                    Text("Import SRT, VTT, or ASS File", color = PrimaryOrange)
                }
                statusMsg?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall.copy(color = LightOrange))
                }
            }

            if (cues.isNotEmpty()) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                pendingExportContent = SubtitleManager.exportToSrt(cues)
                                exportDocLauncher.launch("${loadedTitle.substringBeforeLast('.')}.srt")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("subtitle_export_srt")
                        ) { Text("Export SRT") }
                        OutlinedButton(
                            onClick = {
                                pendingExportContent = SubtitleManager.exportToVtt(cues)
                                exportDocLauncher.launch("${loadedTitle.substringBeforeLast('.')}.vtt")
                            },
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("subtitle_export_vtt")
                        ) { Text("Export VTT", color = PrimaryText) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Preview (${cues.size} cues, showing first 40)", style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                }

                items(cues.take(40), key = { it.index }) { cue ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBackground),
                        border = BorderStroke(1.dp, DividerColor),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "#${cue.index}  ${SubtitleManager.formatSrtTime(cue.startMs)} -> ${SubtitleManager.formatSrtTime(cue.endMs)}",
                                style = MaterialTheme.typography.labelSmall.copy(color = PrimaryOrange)
                            )
                            Text(cue.text, style = MaterialTheme.typography.bodySmall.copy(color = PrimaryText))
                        }
                    }
                }
            }

            if (records.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("Saved Subtitle References", style = MaterialTheme.typography.titleSmall.copy(color = SecondaryText, fontWeight = FontWeight.SemiBold))
                }
                items(records, key = { "sub_${it.id}" }) { rec ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBackground),
                        border = BorderStroke(1.dp, DividerColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(rec.title, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                                Text("${rec.format} · ${rec.cueCount} cues", style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                            }
                            IconButton(onClick = { onDeleteRecord(rec.id) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove subtitle record", tint = ErrorColor)
                            }
                        }
                    }
                }
            }
        }
    }
}
