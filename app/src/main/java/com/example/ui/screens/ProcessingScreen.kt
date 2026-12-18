package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ExtractionProgress
import com.example.ui.animation.BlackHoleSlotBounds
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DividerColor
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.SecondarySurface

@Composable
fun ProcessingScreen(
    progress: ExtractionProgress,
    onSlotPositioned: (BlackHoleSlotBounds) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler { onCancel() }

    val percent = (progress.progressFraction * 100f).toInt().coerceIn(0, 100)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            val sphereSize = if (maxHeight < 640.dp) 224.dp else 284.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Spacer(modifier = Modifier.height(16.dp))

                // Center Black Hole Processing Engine Anchor + Progress Bar with right-side numbers aligned at sphere bottom
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(sphereSize)
                            .semantics {
                                contentDescription = "Processing media extraction $percent percent"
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
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .widthIn(max = sphereSize)
                            .fillMaxWidth()
                            .testTag("processing_progress_row")
                    ) {
                        if (progress.isIndeterminate) {
                            LinearProgressIndicator(
                                color = PrimaryOrange,
                                trackColor = SecondarySurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .testTag("processing_progress_bar")
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { progress.progressFraction.coerceIn(0f, 1f) },
                                color = PrimaryOrange,
                                trackColor = SecondarySurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .testTag("processing_progress_bar")
                            )
                        }

                        Text(
                            text = if (progress.isIndeterminate) "--" else "$percent%",
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = PrimaryOrange,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .testTag("processing_progress_percent")
                        )
                    }
                }

                // Bottom Cancel Button
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = CardBackground.copy(alpha = 0.94f),
                        contentColor = PrimaryText
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("cancel_processing_button")
                ) {
                    Text(
                        text = stringResource(R.string.cancel_extraction),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
