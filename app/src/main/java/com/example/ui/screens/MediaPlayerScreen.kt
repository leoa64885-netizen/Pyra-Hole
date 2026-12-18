package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.ui.theme.*

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerScreen(
    initialUri: Uri?,
    initialTitle: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var currentUri by remember(initialUri) { mutableStateOf(initialUri) }
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var subtitleUri by remember { mutableStateOf<Uri?>(null) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            currentUri = uri
            title = uri.lastPathSegment?.substringAfterLast('/') ?: "Local Media"
            subtitleUri = null
            errorMessage = null
        }
    }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) subtitleUri = uri
    }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    errorMessage = error.localizedMessage ?: "Unable to play this media file."
                }
            })
        }
    }

    LaunchedEffect(currentUri, subtitleUri) {
        val uri = currentUri ?: return@LaunchedEffect
        errorMessage = null
        val builder = MediaItem.Builder().setUri(uri)
        subtitleUri?.let { sub ->
            val mime = if (sub.toString().lowercase().endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
            val subConfig = MediaItem.SubtitleConfiguration.Builder(sub)
                .setMimeType(mime)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }
        exoPlayer.setMediaItem(builder.build())
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.setPlaybackSpeed(playbackSpeed)
    }

    DisposableEffect(Unit) {
        onDispose {
            exoPlayer.release()
        }
    }

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = PrimaryText, navigationIconContentColor = PrimaryText),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("player_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(
                        onClick = { mediaPicker.launch(arrayOf("video/*", "audio/*")) },
                        modifier = Modifier.size(48.dp).testTag("player_open_file")
                    ) {
                        Icon(Icons.Outlined.FileOpen, contentDescription = "Open media file", tint = PrimaryOrange)
                    }
                    IconButton(
                        onClick = { subtitlePicker.launch(arrayOf("text/*", "application/x-subrip", "*/*")) },
                        modifier = Modifier.size(48.dp).testTag("player_add_subtitle")
                    ) {
                        Icon(Icons.Outlined.Subtitles, contentDescription = "Attach subtitle", tint = SecondaryText)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(PureBlack),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (currentUri == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(Icons.Outlined.PlayCircle, contentDescription = null, tint = PrimaryOrange, modifier = Modifier.size(64.dp))
                        Text("Open a video or audio file to play with Media3 ExoPlayer.", style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText))
                        Button(
                            onClick = { mediaPicker.launch(arrayOf("video/*", "audio/*")) },
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryOrange),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("player_empty_open")
                        ) {
                            Text("Choose Media File")
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(PureBlack),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                                setShowSubtitleButton(true)
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        update = { view ->
                            if (view.player !== exoPlayer) view.player = exoPlayer
                        },
                        modifier = Modifier.fillMaxSize().testTag("player_surface")
                    )
                }

                errorMessage?.let { err ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBackground),
                        border = BorderStroke(1.dp, ErrorColor),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    ) {
                        Text(err, color = ErrorColor, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speed:", style = MaterialTheme.typography.labelLarge.copy(color = SecondaryText))
                    listOf(0.5f, 1f, 1.25f, 1.5f, 2f).forEach { spd ->
                        FilterChip(
                            selected = playbackSpeed == spd,
                            onClick = { playbackSpeed = spd },
                            label = { Text("${spd}x") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }
        }
    }
}
