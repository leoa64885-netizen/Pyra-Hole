package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.storage.LibraryUiState
import com.example.data.storage.MediaStorageManager
import com.example.domain.model.LibraryCategory
import com.example.domain.model.LibrarySortOption
import com.example.domain.model.LocalVideoItem
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.OrangeTintSurface
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SecondarySurface
import com.example.ui.theme.SecondaryText
import java.util.Locale

@Composable
fun VideoLibraryScreen(
    libraryState: LibraryUiState,
    storageInfo: MediaStorageManager.StorageInfo?,
    isGridView: Boolean,
    customFolderLabel: String?,
    paddingValues: PaddingValues,
    loadThumbnail: suspend (Uri) -> Bitmap?,
    onToggleGridView: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onOpenInPlayer: (Uri, String) -> Unit,
    onInspectMetadata: (Uri) -> Unit,
    onShare: (Uri, String) -> Unit,
    onConfirmDelete: (LocalVideoItem) -> Unit,
    onSaveSafFolder: (Uri, String) -> Unit,
    onOpenToolsHub: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(LibraryCategory.ALL) }
    var sortOption by remember { mutableStateOf(LibrarySortOption.DATE_DESC) }
    var pendingDeleteItem by remember { mutableStateOf<LocalVideoItem?>(null) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val label = uri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Custom Folder" } ?: "Custom Folder"
            onSaveSafFolder(uri, label)
        }
    }

    LaunchedEffect(Unit) { onRefresh() }

    val filtered = remember(libraryState.videos, searchQuery, selectedCategory, sortOption) {
        libraryState.videos
            .filter { item ->
                val matchesQuery = searchQuery.isBlank() ||
                    item.title.contains(searchQuery, ignoreCase = true) ||
                    item.displayName.contains(searchQuery, ignoreCase = true)
                val matchesCat = when (selectedCategory) {
                    LibraryCategory.ALL -> true
                    LibraryCategory.VIDEO -> item.mimeType.startsWith("video/")
                    LibraryCategory.AUDIO -> item.mimeType.startsWith("audio/")
                    LibraryCategory.IMAGE -> item.mimeType.startsWith("image/")
                    else -> true
                }
                matchesQuery && matchesCat
            }
            .let { list ->
                when (sortOption) {
                    LibrarySortOption.DATE_DESC -> list.sortedByDescending { it.dateAddedSeconds }
                    LibrarySortOption.NAME_ASC -> list.sortedBy { it.title.lowercase(Locale.US) }
                    LibrarySortOption.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
                    LibrarySortOption.DURATION_DESC -> list.sortedByDescending { it.durationMs }
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Library", style = MaterialTheme.typography.headlineSmall.copy(color = PrimaryText, fontWeight = FontWeight.Bold))
                Text(
                    buildString {
                        append("${filtered.size} item(s)")
                        storageInfo?.let { append(" · ${formatSizeShort(it.usedBytes)} used") }
                        customFolderLabel?.let { append(" · $it") }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onOpenToolsHub, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Tune, "Open Media Tools", tint = PrimaryOrange)
            }
            IconButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.CreateNewFolder, "Select custom folder", tint = LightOrange)
            }
            IconButton(onClick = { onToggleGridView(!isGridView) }, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (isGridView) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                    "Toggle layout",
                    tint = SecondaryText
                )
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Refresh, "Refresh library", tint = SecondaryText)
            }
        }

        // Search input
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = SecondaryText) },
            placeholder = { Text("Search saved media…", color = SecondaryText) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = PrimaryOrange,
                unfocusedBorderColor = DividerColor,
                focusedTextColor = PrimaryText,
                unfocusedTextColor = PrimaryText,
                cursorColor = PrimaryOrange
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("library_search_input")
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Category chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(LibraryCategory.ALL, LibraryCategory.VIDEO, LibraryCategory.AUDIO, LibraryCategory.IMAGE).forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(cat.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = OrangeTintSurface,
                        selectedLabelColor = PrimaryOrange,
                        labelColor = SecondaryText
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        // Sort bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sort:", style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText))
            LibrarySortOption.entries.forEach { opt ->
                TextButton(
                    onClick = { sortOption = opt },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        opt.label,
                        color = if (sortOption == opt) PrimaryOrange else SecondaryText,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        when {
            libraryState.isLoading && filtered.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = PrimaryOrange)
                }
            }
            filtered.isEmpty() -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.Movie, null, tint = PrimaryOrange.copy(alpha = 0.7f), modifier = Modifier.size(52.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No Media Found", style = MaterialTheme.typography.titleMedium.copy(color = PrimaryText))
                        Text(
                            "Files saved to Movies/Pyra Hole or Music/Pyra Hole appear here.",
                            style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                        )
                    }
                }
            }
            isGridView -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        MediaGridTile(
                            item = item,
                            loadThumbnail = loadThumbnail,
                            onClick = { onOpenInPlayer(item.contentUri, item.title) }
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        MediaListCard(
                            item = item,
                            loadThumbnail = loadThumbnail,
                            onPlay = { onOpenInPlayer(item.contentUri, item.title) },
                            onInspect = { onInspectMetadata(item.contentUri) },
                            onShare = { onShare(item.contentUri, item.mimeType) },
                            onDelete = { pendingDeleteItem = item }
                        )
                    }
                }
            }
        }
    }

    pendingDeleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDeleteItem = null },
            containerColor = CardBackground,
            titleContentColor = PrimaryText,
            textContentColor = SecondaryText,
            title = { Text("Delete Media?") },
            text = { Text("Permanently remove \"${item.displayName}\" from your device?") },
            confirmButton = {
                Button(
                    onClick = { onConfirmDelete(item); pendingDeleteItem = null },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorColor, contentColor = PureBlack),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteItem = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Cancel", color = SecondaryText)
                }
            }
        )
    }
}

@Composable
private fun MediaGridTile(
    item: LocalVideoItem,
    loadThumbnail: suspend (Uri) -> Bitmap?,
    onClick: () -> Unit
) {
    var thumb by remember(item.contentUri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.contentUri) { thumb = loadThumbnail(item.contentUri) }
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, DividerColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .background(SecondarySurface),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(thumb!!.asImageBitmap(), item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(
                        if (item.mimeType.startsWith("audio/")) Icons.Outlined.AudioFile else Icons.Outlined.Movie,
                        null, tint = SecondaryText
                    )
                }
            }
            Column(modifier = Modifier.padding(10.dp)) {
                Text(item.title, style = MaterialTheme.typography.labelLarge.copy(color = PrimaryText), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatSizeShort(item.sizeBytes), style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText))
            }
        }
    }
}

@Composable
private fun MediaListCard(
    item: LocalVideoItem,
    loadThumbnail: suspend (Uri) -> Bitmap?,
    onPlay: () -> Unit,
    onInspect: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var thumb by remember(item.contentUri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.contentUri) { thumb = loadThumbnail(item.contentUri) }

    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, DividerColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 86.dp, height = 58.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SecondarySurface),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(thumb!!.asImageBitmap(), item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(
                        if (item.mimeType.startsWith("audio/")) Icons.Outlined.AudioFile else Icons.Outlined.Movie,
                        null, tint = SecondaryText
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall.copy(color = PrimaryText), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${formatSizeShort(item.sizeBytes)} · ${formatDurationMs(item.durationMs)}",
                    style = MaterialTheme.typography.labelSmall.copy(color = SecondaryText)
                )
            }
            IconButton(onClick = onInspect, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Info, "Inspect metadata", tint = SecondaryText, modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onShare, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Share, "Share", tint = SecondaryText, modifier = Modifier.size(19.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.DeleteOutline, "Delete", tint = ErrorColor, modifier = Modifier.size(19.dp))
            }
        }
    }
}

private fun formatSizeShort(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", bytes / (1024f * 1024f * 1024f))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
