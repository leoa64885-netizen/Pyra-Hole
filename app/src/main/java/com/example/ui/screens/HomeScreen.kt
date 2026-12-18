package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import com.example.R
import com.example.data.clipboard.ClipboardUrlDetection
import com.example.ui.animation.BlackHoleSlotBounds
import com.example.ui.theme.CardBackground
import com.example.ui.theme.DividerColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.OrangeTintSurface
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SecondaryOrange
import com.example.ui.theme.SecondaryText
import com.example.ui.viewmodel.HomeUiState
import kotlin.math.roundToInt

private val CardEntranceEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun HomeScreen(
    homeState: HomeUiState,
    onSlotPositioned: (BlackHoleSlotBounds) -> Unit,
    onBlackHoleTap: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSupport: () -> Unit,
    onDismissPermissionRationale: (Boolean) -> Unit
) {
    val sphereCd = stringResource(R.string.cd_black_hole_button)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            val isCompactHeight = maxHeight < 640.dp
            val sphereSize = when {
                isCompactHeight -> 216.dp
                maxWidth > 600.dp -> 340.dp
                else -> 296.dp
            }
            val sphereBias = if (isCompactHeight) -0.28f else -0.18f

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Bar: Info (top-left), Brand Identity (center), Settings (top-right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        color = CardBackground.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, DividerColor.copy(alpha = 0.72f)),
                        shape = CircleShape
                    ) {
                        IconButton(
                            onClick = onOpenSupport,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("support_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = stringResource(R.string.cd_support),
                                tint = SecondaryText
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.brand_line_one),
                            style = MaterialTheme.typography.titleLarge.copy(
                                letterSpacing = 3.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = PrimaryText
                            )
                        )
                    }

                    Surface(
                        color = CardBackground.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, DividerColor.copy(alpha = 0.72f)),
                        shape = CircleShape
                    ) {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.cd_settings),
                                tint = SecondaryText
                            )
                        }
                    }
                }

                // Fixed middle stage: central sphere and bottom notification card live in independent layers
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    // Layer 1: Stationary Central Black Hole Sphere + Static Prompt (never shifts or scales)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(BiasAlignment(0f, sphereBias))
                    ) {
                        Box(
                            modifier = Modifier
                                .size(sphereSize)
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
                                .semantics {
                                    role = Role.Button
                                    contentDescription = sphereCd
                                }
                                .pointerInput(onBlackHoleTap) {
                                    detectTapGestures(onTap = { onBlackHoleTap() })
                                }
                                .testTag("black_hole_button")
                        )

                        Spacer(modifier = Modifier.height(if (isCompactHeight) 8.dp else 14.dp))

                        Text(
                            text = stringResource(R.string.home_instruction),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = SecondaryText,
                                letterSpacing = 0.2.sp
                            ),
                            textAlign = TextAlign.Center
                        )
                    }

                    // Layer 2: Independent Notice anchored near bottom
                    Box(
                        contentAlignment = Alignment.BottomCenter,
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = homeState.homeNotice != null,
                            enter = fadeIn(
                                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                            ) + slideInVertically(
                                animationSpec = tween(durationMillis = 260, easing = CardEntranceEasing),
                                initialOffsetY = { fullHeight -> (fullHeight * 0.25f).roundToInt() }
                            ),
                            exit = fadeOut(
                                animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)
                            )
                        ) {
                            Text(
                                text = homeState.homeNotice.orEmpty(),
                                style = MaterialTheme.typography.bodySmall.copy(color = LightOrange),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Bottom Navigation Item: Compact "Downloaded" Video Library Tab
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 6.dp)
                ) {
                    Surface(
                        color = Color.Transparent,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = stringResource(R.string.home_library_button),
                                onClick = onOpenLibrary
                            )
                            .testTag("library_button")
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VideoLibrary,
                                contentDescription = null,
                                tint = PrimaryOrange,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "Downloaded",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PrimaryText,
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = 0.2.sp
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    if (homeState.showPermissionRationale) {
        PermissionRationaleDialog(
            onContinue = { onDismissPermissionRationale(true) },
            onDismiss = { onDismissPermissionRationale(false) }
        )
    }
}



@Composable
private fun PermissionRationaleDialog(
    onContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBackground,
        titleContentColor = PrimaryText,
        textContentColor = SecondaryText,
        title = {
            Text(
                text = stringResource(R.string.permission_rationale_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = stringResource(R.string.permission_rationale_body),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onContinue,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryOrange,
                    contentColor = PureBlack
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.permission_continue))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.permission_not_now), color = SecondaryText)
            }
        }
    )
}
