package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.*

data class TutorialStep(
    val stepNumber: String,
    val title: String,
    val description: String,
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HowToUseScreen(
    onBack: () -> Unit
) {
    val steps = listOf(
        TutorialStep(
            stepNumber = "01",
            title = "Copy a Video Link",
            description = "Browse any supported video or social media platform (YouTube, TikTok, Instagram, etc.) and copy the share link to your device clipboard.",
            icon = Icons.Outlined.ContentCopy
        ),
        TutorialStep(
            stepNumber = "02",
            title = "Open Pyra Hole",
            description = "Launch the application to experience the real-time OpenGL ES 3.0 gravitational core and ambient energy accretion rings.",
            icon = Icons.Outlined.AutoAwesome
        ),
        TutorialStep(
            stepNumber = "03",
            title = "Tap Pyra Hole",
            description = "A single tap on the stationary central sphere automatically checks your clipboard and initiates the high-speed extraction pipeline.",
            icon = Icons.Outlined.TouchApp
        ),
        TutorialStep(
            stepNumber = "04",
            title = "Watch Processing",
            description = "Monitor live gravitational extraction progress, stage identifiers, and event horizon energy pulses in real time.",
            icon = Icons.Outlined.DonutLarge
        ),
        TutorialStep(
            stepNumber = "05",
            title = "Access Downloaded Files",
            description = "Find your successfully saved or simulated media instantly in the compact 'Downloaded' library and play them anytime.",
            icon = Icons.Outlined.FolderSpecial
        )
    )

    Scaffold(
        containerColor = DeepBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DeepBlack,
                    titleContentColor = PrimaryText,
                    navigationIconContentColor = PrimaryText
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("how_to_use_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = "How to Use",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header Intro Card
            Card(
                colors = CardDefaults.cardColors(containerColor = CardBackground),
                border = BorderStroke(1.dp, DividerColor),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Visual Onboarding Guide",
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = PrimaryOrange,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = "Follow these simple steps to extract and manage media effortlessly with cinematic gravitational precision.",
                        style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Tutorial Steps
            steps.forEach { step ->
                TutorialStepCard(step = step)
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun TutorialStepCard(step: TutorialStep) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, DividerColor),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(PrimaryOrange.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = step.icon,
                    contentDescription = null,
                    tint = PrimaryOrange,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = PrimaryText,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = "Step ${step.stepNumber}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PrimaryOrange,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
                Text(
                    text = step.description,
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                )
            }
        }
    }
}
