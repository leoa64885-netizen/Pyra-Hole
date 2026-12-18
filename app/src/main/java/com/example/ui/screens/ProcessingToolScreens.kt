package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.example.R
import com.example.data.media.AspectRatioPreset
import com.example.data.media.CompressionPreset
import com.example.data.media.MediaEditSpec
import com.example.data.media.ThumbnailExtractor
import com.example.domain.model.ProcessingProgress
import com.example.ui.theme.*
import java.util.Locale

private fun resolveDisplayName(context: android.content.Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Selected Media"
    var size = 0L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nIdx >= 0 && !cursor.isNull(nIdx)) name = cursor.getString(nIdx)
                if (sIdx >= 0 && !cursor.isNull(sIdx)) size = cursor.getLong(sIdx)
            }
        }
    }
    return name to size
}

internal fun formatBytesShort(bytes: Long): String {
    if (bytes <= 0L) return "Unknown size"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}

internal fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

@Composable
internal fun ProcessingProgressCard(
    progress: ProcessingProgress,
    onCancel: () -> Unit,
    onPlayOutput: (Uri, String) -> Unit,
    onReset: () -> Unit
) {
    if (!progress.isRunning && progress.error == null && progress.outputUriString == null && progress.statusText.isBlank()) {
        return
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, if (progress.error != null) ErrorColor else DividerColor),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        progress.error != null -> progress.error.title
                        progress.outputUriString != null -> "Complete"
                        progress.isRunning -> progress.toolName
                        else -> progress.statusText
                    },
                    style = MaterialTheme.typography.titleSmall.copy(
                        color = when {
                            progress.error != null -> ErrorColor
                            progress.outputUriString != null -> SuccessColor
                            else -> PrimaryOrange
                        },
                        fontWeight = FontWeight.Bold
                    )
                )
                if (progress.isRunning) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("processing_cancel_button")
                    ) {
                        Text("Cancel", color = ErrorColor)
                    }
                } else {
                    TextButton(
                        onClick = onReset,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Dismiss", color = SecondaryText)
                    }
                }
            }

            if (progress.isRunning) {
                LinearProgressIndicator(
                    progress = { progress.progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = PrimaryOrange,
                    trackColor = DividerColor
                )
                Text(
                    text = progress.statusText.ifBlank { "Processing…" },
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                )
            }

            progress.error?.let { err ->
                Text(
                    text = err.message,
                    style = MaterialTheme.typography.bodySmall.copy(color = PrimaryText)
                )
                Text(
                    text = err.suggestedSolution,
                    style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText)
                )
            }

            progress.outputUriString?.let { uriStr ->
                val inSize = progress.inputSizeBytes ?: 0L
                val outSize = progress.outputSizeBytes ?: 0L
                Text(
                    text = progress.statusText,
                    style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText)
                )
                if (inSize > 0L && outSize > 0L) {
                    val deltaPct = ((outSize - inSize).toFloat() / inSize.toFloat() * 100f).toInt()
                    val deltaLabel = if (deltaPct <= 0) "${deltaPct}% smaller" else "+${deltaPct}%"
                    Text(
                        text = "${formatBytesShort(inSize)} -> ${formatBytesShort(outSize)} ($deltaLabel)",
                        style = MaterialTheme.typography.bodySmall.copy(color = SuccessColor)
                    )
                }
                Button(
                    onClick = { onPlayOutput(Uri.parse(uriStr), progress.statusText.removePrefix("Saved ")) },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("processing_play_output")
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Play Result")
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun ConverterScreen(
    initialUri: Uri?,
    progress: ProcessingProgress,
    onStartProcessing: (MediaEditSpec) -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit,
    onPlayOutput: (Uri, String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedUri by remember(initialUri) { mutableStateOf(initialUri) }
    var fileName by remember { mutableStateOf("") }
    var fileSize by remember { mutableLongStateOf(0L) }
    var outputMode by remember { mutableStateOf("MP4_H264") }
    var outputBaseName by remember { mutableStateOf("") }

    LaunchedEffect(selectedUri) {
        selectedUri?.let { uri ->
            val (name, size) = resolveDisplayName(context, uri)
            fileName = name
            fileSize = size
            outputBaseName = name.substringBeforeLast('.') + "_converted"
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) selectedUri = uri
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("converter_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Format Converter") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedButton(
                onClick = { picker.launch(arrayOf("video/*", "audio/*")) },
                border = BorderStroke(1.dp, PrimaryOrange),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("converter_pick_button")
            ) {
                Icon(Icons.Outlined.FileOpen, contentDescription = null, tint = PrimaryOrange)
                Spacer(Modifier.width(8.dp))
                Text(if (selectedUri == null) "Select Video or Audio" else "Change Source File", color = PrimaryOrange)
            }

            if (selectedUri != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBackground),
                    border = BorderStroke(1.dp, DividerColor),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(fileName, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(formatBytesShort(fileSize), style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                    }
                }

                OutlinedTextField(
                    value = outputBaseName,
                    onValueChange = { outputBaseName = it },
                    label = { Text("Output file name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("converter_name_input")
                )

                Text("Target Format", style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                val formats = listOf(
                    Triple("MP4_H264", "MP4 (H.264)", "Best universal video compatibility"),
                    Triple("MP4_HEVC", "MP4 (H.265/HEVC)", "Smaller modern video codec"),
                    Triple("M4A_AAC", "M4A Audio (AAC)", "Extract audio track cleanly")
                )
                formats.forEach { (id, title, desc) ->
                    val selected = outputMode == id
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (selected) OrangeTintSurface else CardBackground),
                        border = BorderStroke(1.dp, if (selected) PrimaryOrange else DividerColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { outputMode = id }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleSmall.copy(color = if (selected) PrimaryOrange else PrimaryText))
                                Text(desc, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                            }
                            RadioButton(selected = selected, onClick = { outputMode = id })
                        }
                    }
                }

                Button(
                    onClick = {
                        val uri = selectedUri ?: return@Button
                        val cleanName = outputBaseName.trim().ifBlank { "PyraHole_Converted" }
                        val spec = when (outputMode) {
                            "MP4_HEVC" -> MediaEditSpec(
                                inputUris = listOf(uri),
                                outputBaseName = cleanName,
                                outputExtension = "mp4",
                                videoMimeType = MimeTypes.VIDEO_H265,
                                toolName = "Converter"
                            )
                            "M4A_AAC" -> MediaEditSpec(
                                inputUris = listOf(uri),
                                outputBaseName = cleanName,
                                outputExtension = "m4a",
                                removeVideo = true,
                                audioMimeType = MimeTypes.AUDIO_AAC,
                                toolName = "Audio Extract"
                            )
                            else -> MediaEditSpec(
                                inputUris = listOf(uri),
                                outputBaseName = cleanName,
                                outputExtension = "mp4",
                                videoMimeType = MimeTypes.VIDEO_H264,
                                toolName = "Converter"
                            )
                        }
                        onStartProcessing(spec)
                    },
                    enabled = !progress.isRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("converter_start_button")
                ) {
                    Text(if (progress.isRunning) "Converting…" else "Start Conversion", fontWeight = FontWeight.SemiBold)
                }
            }

            ProcessingProgressCard(progress = progress, onCancel = onCancel, onPlayOutput = onPlayOutput, onReset = onReset)
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressorScreen(
    initialUri: Uri?,
    progress: ProcessingProgress,
    onStartProcessing: (MediaEditSpec) -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit,
    onPlayOutput: (Uri, String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedUri by remember(initialUri) { mutableStateOf(initialUri) }
    var fileName by remember { mutableStateOf("") }
    var fileSize by remember { mutableLongStateOf(0L) }
    var preset by remember { mutableStateOf(CompressionPreset.BALANCED) }

    LaunchedEffect(selectedUri) {
        selectedUri?.let {
            val (name, size) = resolveDisplayName(context, it)
            fileName = name
            fileSize = size
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) selectedUri = uri
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("compressor_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Video Compressor") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedButton(
                onClick = { picker.launch(arrayOf("video/*")) },
                border = BorderStroke(1.dp, PrimaryOrange),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("compressor_pick_button")
            ) {
                Icon(Icons.Outlined.VideoFile, contentDescription = null, tint = PrimaryOrange)
                Spacer(Modifier.width(8.dp))
                Text(if (selectedUri == null) "Select Video to Compress" else "Change Video", color = PrimaryOrange)
            }

            if (selectedUri != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBackground),
                    border = BorderStroke(1.dp, DividerColor),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(fileName, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("Original: ${formatBytesShort(fileSize)}", style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                        if (fileSize > 0L) {
                            val est = (fileSize * preset.estimatedRatio).toLong()
                            Text(
                                text = "Estimated output: ~${formatBytesShort(est)} (actual depends on source bitrate)",
                                style = MaterialTheme.typography.labelSmall.copy(color = LightOrange)
                            )
                        }
                    }
                }

                Text("Compression Preset", style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText))
                CompressionPreset.entries.forEach { p ->
                    val selected = p == preset
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (selected) OrangeTintSurface else CardBackground),
                        border = BorderStroke(1.dp, if (selected) PrimaryOrange else DividerColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { preset = p }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(p.label, style = MaterialTheme.typography.titleSmall.copy(color = if (selected) PrimaryOrange else PrimaryText))
                                Text("Scales video height to ${p.targetHeight}p", style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                            }
                            RadioButton(selected = selected, onClick = { preset = p })
                        }
                    }
                }

                Button(
                    onClick = {
                        val uri = selectedUri ?: return@Button
                        val cleanName = fileName.substringBeforeLast('.') + "_${preset.targetHeight}p"
                        onStartProcessing(
                            MediaEditSpec(
                                inputUris = listOf(uri),
                                outputBaseName = cleanName,
                                outputExtension = "mp4",
                                targetHeight = preset.targetHeight,
                                toolName = "Compressor"
                            )
                        )
                    },
                    enabled = !progress.isRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("compressor_start_button")
                ) {
                    Text(if (progress.isRunning) "Compressing…" else "Compress Video", fontWeight = FontWeight.SemiBold)
                }
            }

            ProcessingProgressCard(progress = progress, onCancel = onCancel, onPlayOutput = onPlayOutput, onReset = onReset)
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaEditorScreen(
    initialUri: Uri?,
    progress: ProcessingProgress,
    onStartProcessing: (MediaEditSpec) -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit,
    onPlayOutput: (Uri, String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedUris by remember(initialUri) { mutableStateOf(listOfNotNull(initialUri)) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var trimStartFraction by remember { mutableFloatStateOf(0f) }
    var trimEndFraction by remember { mutableFloatStateOf(1f) }
    var rotationDegrees by remember { mutableFloatStateOf(0f) }
    var aspectRatio by remember { mutableStateOf(AspectRatioPreset.ORIGINAL) }
    var speedFactor by remember { mutableFloatStateOf(1f) }
    var targetHeight by remember { mutableStateOf<Int?>(null) }
    var muteAudio by remember { mutableStateOf(false) }
    var extractAudioOnly by remember { mutableStateOf(false) }
    var textOverlay by remember { mutableStateOf("") }
    var outputName by remember { mutableStateOf("PyraHole_Edit") }

    LaunchedEffect(selectedUris.firstOrNull()) {
        val first = selectedUris.firstOrNull() ?: return@LaunchedEffect
        durationMs = ThumbnailExtractor.getDurationMs(context, first)
        val (name, _) = resolveDisplayName(context, first)
        outputName = name.substringBeforeLast('.') + "_edited"
    }

    val multiPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) selectedUris = uris
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("editor_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text("Media Editor") }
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
                onClick = { multiPicker.launch(arrayOf("video/*")) },
                border = BorderStroke(1.dp, PrimaryOrange),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("editor_pick_button")
            ) {
                Icon(Icons.Outlined.VideoLibrary, contentDescription = null, tint = PrimaryOrange)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (selectedUris.isEmpty()) "Select Video(s) to Edit or Merge"
                    else "${selectedUris.size} Clip(s) Selected — Change",
                    color = PrimaryOrange
                )
            }

            if (selectedUris.isNotEmpty()) {
                OutlinedTextField(
                    value = outputName,
                    onValueChange = { outputName = it },
                    label = { Text("Export file name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("editor_name_input")
                )

                if (durationMs > 0L) {
                    val startMs = (trimStartFraction * durationMs).toLong()
                    val endMs = (trimEndFraction * durationMs).toLong()
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBackground),
                        border = BorderStroke(1.dp, DividerColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Trim First Clip: ${formatDurationMs(startMs)} – ${formatDurationMs(endMs)}",
                                style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText)
                            )
                            RangeSlider(
                                value = trimStartFraction..trimEndFraction,
                                onValueChange = { range ->
                                    if (range.endInclusive - range.start >= 0.02f) {
                                        trimStartFraction = range.start
                                        trimEndFraction = range.endInclusive
                                    }
                                },
                                colors = SliderDefaults.colors(thumbColor = PrimaryOrange, activeTrackColor = PrimaryOrange)
                            )
                        }
                    }
                }

                Text("Rotation", style = MaterialTheme.typography.labelLarge.copy(color = PrimaryText))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0f, 90f, 180f, 270f).forEach { deg ->
                        FilterChip(
                            selected = rotationDegrees == deg,
                            onClick = { rotationDegrees = deg },
                            label = { Text("${deg.toInt()}°") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                Text("Aspect Ratio / Crop", style = MaterialTheme.typography.labelLarge.copy(color = PrimaryText))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AspectRatioPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = aspectRatio == preset,
                            onClick = { aspectRatio = preset },
                            label = { Text(preset.label) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                Text("Playback Speed", style = MaterialTheme.typography.labelLarge.copy(color = PrimaryText))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0.5f, 1f, 1.5f, 2f).forEach { spd ->
                        FilterChip(
                            selected = speedFactor == spd,
                            onClick = { speedFactor = spd },
                            label = { Text("${spd}x") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                Text("Resize Height", style = MaterialTheme.typography.labelLarge.copy(color = PrimaryText))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(null to "Original", 1080 to "1080p", 720 to "720p", 480 to "480p").forEach { (h, label) ->
                        FilterChip(
                            selected = targetHeight == h,
                            onClick = { targetHeight = h },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = textOverlay,
                    onValueChange = { textOverlay = it },
                    label = { Text("Optional text overlay / watermark") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("editor_overlay_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mute audio track", style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText))
                    Switch(checked = muteAudio, onCheckedChange = { muteAudio = it; if (it) extractAudioOnly = false })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Extract audio only (M4A)", style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText))
                    Switch(checked = extractAudioOnly, onCheckedChange = { extractAudioOnly = it; if (it) muteAudio = false })
                }

                Button(
                    onClick = {
                        val startMs = if (durationMs > 0L) (trimStartFraction * durationMs).toLong() else 0L
                        val endMs = if (durationMs > 0L && trimEndFraction < 0.999f) (trimEndFraction * durationMs).toLong() else 0L
                        onStartProcessing(
                            MediaEditSpec(
                                inputUris = selectedUris,
                                outputBaseName = outputName.trim().ifBlank { "PyraHole_Edit" },
                                outputExtension = if (extractAudioOnly) "m4a" else "mp4",
                                removeVideo = extractAudioOnly,
                                removeAudio = muteAudio,
                                trimStartMs = startMs,
                                trimEndMs = endMs,
                                targetHeight = targetHeight,
                                rotationDegrees = rotationDegrees,
                                aspectRatio = aspectRatio,
                                speedFactor = speedFactor,
                                textOverlay = textOverlay,
                                toolName = if (selectedUris.size > 1) "Merge & Edit" else "Editor"
                            )
                        )
                    },
                    enabled = !progress.isRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("editor_export_button")
                ) {
                    Text(if (progress.isRunning) "Rendering…" else "Export Edit", fontWeight = FontWeight.SemiBold)
                }
            }

            ProcessingProgressCard(progress = progress, onCancel = onCancel, onPlayOutput = onPlayOutput, onReset = onReset)
            Spacer(Modifier.height(16.dp))
        }
    }
}
