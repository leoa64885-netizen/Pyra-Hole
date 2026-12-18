package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.database.ExtractionHistoryEntity
import com.example.domain.model.AnalysisUiState
import com.example.domain.model.CompatibilityLevel
import com.example.domain.model.MediaAnalysisResult
import com.example.domain.model.MediaToolType
import com.example.ui.animation.BlackHoleSlotBounds
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.OrangeTintSurface
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SecondarySurface
import com.example.ui.theme.SecondaryText
import com.example.ui.theme.SuccessColor
import com.example.ui.viewmodel.HomeUiState
import java.util.Locale

@Composable
fun HomeScreen(
    homeState: HomeUiState,
    analysisState: AnalysisUiState,
    recentHistory: List<ExtractionHistoryEntity>,
    paddingValues: PaddingValues,
    onSlotPositioned: (BlackHoleSlotBounds) -> Unit,
    onUrlChanged: (String) -> Unit,
    onPasteClick: () -> Unit,
    onAnalyzeClick: () -> Unit,
    onCancelAnalysis: () -> Unit,
    onSelectStream: (String) -> Unit,
    onToggleAutoQuality: (Boolean) -> Unit,
    onStartDownload: () -> Unit,
    onConfirmWarningDownload: () -> Unit,
    onDismissWarningDownload: () -> Unit,
    onAcceptClipboardSuggestion: () -> Unit,
    onDismissClipboardSuggestion: () -> Unit,
    onClearResult: () -> Unit,
    onOpenTool: (String) -> Unit,
    onOpenToolsHub: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenAdapters: () -> Unit,
    onReplayHistoryUrl: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        // Top header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onOpenSupport,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("home_info_button")
            ) {
                Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.cd_support), tint = SecondaryText)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "PYRA HOLE",
                    style = MaterialTheme.typography.titleLarge.copy(
                        letterSpacing = 3.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = PrimaryText
                    )
                )
                Text(
                    text = "ON-DEVICE ENGINE",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.5.sp,
                        color = LightOrange
                    )
                )
            }

            IconButton(
                onClick = onOpenVault,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("home_vault_button")
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = "Open Private Vault", tint = PrimaryOrange)
            }
        }

        // Cinematic Black Hole stage
        Box(
            modifier = Modifier
                .size(188.dp)
                .clickable {
                    if (analysisState.urlInput.isBlank()) onPasteClick() else onAnalyzeClick()
                }
                .onGloballyPositioned { coords ->
                    val pos = coords.positionInRoot()
                    val sz = coords.size
                    onSlotPositioned(
                        BlackHoleSlotBounds(
                            centerX = pos.x + sz.width / 2f,
                            centerY = pos.y + sz.height / 2f,
                            diameterPx = minOf(sz.width, sz.height).toFloat()
                        )
                    )
                }
                .testTag("black_hole_button"),
            contentAlignment = Alignment.Center
        ) {
            // OpenGL ES 3.0 viewport renders behind this slot transparently
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Clipboard Suggestion Chip (only appears after user-driven check)
        AnimatedVisibility(visible = homeState.clipboardSuggestionUrl != null) {
            Surface(
                color = OrangeTintSurface,
                border = BorderStroke(1.dp, PrimaryOrange.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Outlined.ContentPaste, null, tint = PrimaryOrange, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Detected ${homeState.clipboardSuggestionPlatform ?: "Media"} Link",
                            style = MaterialTheme.typography.labelMedium.copy(color = LightOrange)
                        )
                        Text(
                            text = homeState.clipboardSuggestionUrl.orEmpty(),
                            style = MaterialTheme.typography.bodySmall.copy(color = PrimaryText),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = onAcceptClipboardSuggestion, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Import", color = PrimaryOrange)
                    }
                    IconButton(onClick = onDismissClipboardSuggestion, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "Dismiss suggestion", tint = SecondaryText, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Primary URL Input Card
        Card(
            colors = CardDefaults.cardColors(containerColor = CardBackground.copy(alpha = 0.94f)),
            border = BorderStroke(1.dp, DividerColor),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = analysisState.urlInput,
                    onValueChange = onUrlChanged,
                    singleLine = true,
                    placeholder = { Text("Paste video, audio, or direct media URL…", color = SecondaryText) },
                    label = {
                        Text(
                            if (analysisState.detectedPlatformName.isNotBlank()) {
                                "Source · ${analysisState.detectedPlatformName}"
                            } else {
                                "Media URL"
                            }
                        )
                    },
                    trailingIcon = {
                        if (analysisState.urlInput.isNotBlank()) {
                            IconButton(
                                onClick = { onUrlChanged("") },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Outlined.Close, "Clear URL", tint = SecondaryText)
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(onSearch = { onAnalyzeClick() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PrimaryOrange,
                        unfocusedBorderColor = DividerColor,
                        focusedLabelColor = PrimaryOrange,
                        unfocusedLabelColor = SecondaryText,
                        focusedTextColor = PrimaryText,
                        unfocusedTextColor = PrimaryText,
                        cursorColor = PrimaryOrange
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_url_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onPasteClick,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("home_paste_button")
                    ) {
                        Icon(Icons.Outlined.ContentPaste, null, tint = LightOrange, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Paste", color = PrimaryText)
                    }

                    if (analysisState.isAnalyzing) {
                        Button(
                            onClick = onCancelAnalysis,
                            colors = ButtonDefaults.buttonColors(containerColor = ErrorColor, contentColor = PureBlack),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("home_cancel_analyze_button")
                        ) {
                            CircularProgressIndicator(
                                color = PureBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cancel")
                        }
                    } else {
                        Button(
                            onClick = onAnalyzeClick,
                            enabled = analysisState.urlInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PrimaryOrange,
                                contentColor = PureBlack
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("home_analyze_button")
                        ) {
                            Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Analyze")
                        }
                    }
                }

                homeState.notice?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall.copy(color = LightOrange)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Loading status
        if (analysisState.isAnalyzing) {
            Surface(
                color = OrangeTintSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(14.dp)
                ) {
                    CircularProgressIndicator(color = PrimaryOrange, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = analysisState.statusText.ifBlank { "Analyzing source…" },
                        style = MaterialTheme.typography.bodyMedium.copy(color = LightOrange)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        // Error card
        analysisState.error?.let { err ->
            Card(
                colors = CardDefaults.cardColors(containerColor = ErrorColor.copy(alpha = 0.12f)),
                border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ErrorOutline, null, tint = ErrorColor, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(err.title, style = MaterialTheme.typography.titleSmall.copy(color = ErrorColor))
                    }
                    Text(err.message, style = MaterialTheme.typography.bodySmall.copy(color = PrimaryText))
                    Text(err.suggestedSolution, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText))
                    if (err.canRetry) {
                        TextButton(onClick = onAnalyzeClick, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Retry Analysis", color = PrimaryOrange)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        // Genuine Media Analysis Result & Format Selector
        analysisState.result?.let { result ->
            AnalysisResultCard(
                result = result,
                selectedStreamId = analysisState.selectedStreamId,
                autoQuality = analysisState.autoQuality,
                onSelectStream = onSelectStream,
                onToggleAutoQuality = onToggleAutoQuality,
                onDownload = onStartDownload,
                onDismiss = onClearResult,
                onViewAdapters = onOpenAdapters
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Quick Tools Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Media Tools",
                style = MaterialTheme.typography.titleMedium.copy(color = PrimaryText)
            )
            TextButton(onClick = onOpenToolsHub, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("View All 8", color = PrimaryOrange)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MediaToolType.entries.forEach { tool ->
                Surface(
                    color = CardBackground,
                    border = BorderStroke(1.dp, DividerColor),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenTool(tool.route) }
                        .testTag("quick_tool_${tool.name.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier
                            .width(118.dp)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = PrimaryOrange,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(tool.label, style = MaterialTheme.typography.labelLarge.copy(color = PrimaryText), maxLines = 1)
                        Text(
                            tool.subtitle,
                            style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Platform Status shortcut & Recent Activity
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Recent Activity", style = MaterialTheme.typography.titleMedium.copy(color = PrimaryText))
            TextButton(onClick = onOpenAdapters, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("12 Platforms", color = LightOrange)
            }
        }

        if (recentHistory.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground.copy(alpha = 0.7f)),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Analyzed links will appear here (controlled in Settings → Privacy). Tap Paste or share any link from another app to start.",
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText),
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            recentHistory.take(5).forEach { entry ->
                Surface(
                    color = CardBackground,
                    border = BorderStroke(1.dp, DividerColor),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clickable { onReplayHistoryUrl(entry.url) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(OrangeTintSurface, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.PlayCircle, null, tint = PrimaryOrange, modifier = Modifier.size(20.dp))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.title, style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${entry.platformName} · ${entry.compatibility} · ${entry.streamCount} stream(s)",
                                style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
    }

    // Mobile data / large file warning confirmation dialog
    homeState.pendingMobileWarningStream?.let { warn ->
        AlertDialog(
            onDismissRequest = onDismissWarningDownload,
            containerColor = CardBackground,
            titleContentColor = PrimaryText,
            textContentColor = SecondaryText,
            title = { Text("Download Confirmation") },
            text = { Text(warn.reason) },
            confirmButton = {
                Button(
                    onClick = onConfirmWarningDownload,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange, contentColor = PureBlack),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Download Now")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissWarningDownload, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel", color = SecondaryText)
                }
            }
        )
    }
}

@Composable
private fun AnalysisResultCard(
    result: MediaAnalysisResult,
    selectedStreamId: String?,
    autoQuality: Boolean,
    onSelectStream: (String) -> Unit,
    onToggleAutoQuality: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
    onViewAdapters: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, PrimaryOrange.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("analysis_result_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if (!result.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = result.thumbnailUrl,
                        contentDescription = result.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(width = 96.dp, height = 64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SecondarySurface)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = result.title,
                        style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText, fontWeight = FontWeight.Bold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildList {
                        add(result.platformName)
                        result.creator?.takeIf { it.isNotBlank() }?.let(::add)
                        result.durationSeconds?.takeIf { it > 0L }?.let { add(formatDurationSec(it)) }
                    }.joinToString(" · ")
                    Text(meta, style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(4.dp))
                    val badgeColor = when (result.compatibility) {
                        CompatibilityLevel.FULL -> SuccessColor
                        CompatibilityLevel.PARTIAL -> LightOrange
                        CompatibilityLevel.METADATA_ONLY -> PrimaryOrange
                        CompatibilityLevel.UNSUPPORTED -> ErrorColor
                    }
                    Surface(color = badgeColor.copy(alpha = 0.14f), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = result.compatibility.label,
                            style = MaterialTheme.typography.labelSmall.copy(color = badgeColor),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "Close analysis", tint = SecondaryText)
                }
            }

            result.limitationNotice?.let { notice ->
                Surface(
                    color = OrangeTintSurface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(notice, style = MaterialTheme.typography.bodySmall.copy(color = LightOrange))
                        TextButton(onClick = onViewAdapters, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("View Platform Compatibility", color = PrimaryOrange)
                        }
                    }
                }
            }

            if (result.hasDownloadableStreams) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Automatic Quality", style = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText))
                    Switch(
                        checked = autoQuality,
                        onCheckedChange = onToggleAutoQuality,
                        colors = SwitchDefaults.colors(checkedThumbColor = PureBlack, checkedTrackColor = PrimaryOrange)
                    )
                }

                Text("Genuine Available Formats", style = MaterialTheme.typography.labelMedium.copy(color = SecondaryText))

                result.streams.forEach { stream ->
                    val isSelected = stream.id == selectedStreamId
                    val details = buildList {
                        stream.fileSizeBytes?.let { add(formatMbShort(it)) }
                        stream.fps?.let { add("${it}fps") }
                        if (stream.supportsByteRanges) add("Resumable")
                        if (stream.isAudioOnly) add("Audio only")
                    }.joinToString(" · ")

                    Surface(
                        color = if (isSelected) OrangeTintSurface else DeepBlack,
                        border = BorderStroke(1.dp, if (isSelected) PrimaryOrange else DividerColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectStream(stream.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stream.label,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        color = if (isSelected) PrimaryOrange else PrimaryText
                                    )
                                )
                                if (details.isNotBlank()) {
                                    Text(details, style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText))
                                }
                            }
                            if (isSelected) {
                                Icon(Icons.Rounded.Bolt, null, tint = PrimaryOrange, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Button(
                    onClick = onDownload,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange, contentColor = PureBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("start_download_button")
                ) {
                    Icon(Icons.Outlined.Download, null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Download Selected Format", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun formatDurationSec(seconds: Long): String {
    val m = seconds / 60L
    val s = seconds % 60L
    return String.format(Locale.US, "%d:%02d", m, s)
}

private fun formatMbShort(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
