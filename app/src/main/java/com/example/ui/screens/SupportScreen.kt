package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.*

data class InfoCategory(
    val title: String,
    val description: String,
    val icon: ImageVector,
    val route: String,
    val testTag: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportScreen(
    onBack: () -> Unit,
    onNavigateToRoute: (String) -> Unit
) {
    val categories = listOf(
        InfoCategory(
            title = "How to Use",
            description = "Visual step-by-step tutorial explaining link copying, tapping the sphere, and accessing downloads.",
            icon = Icons.Outlined.HelpOutline,
            route = com.example.ui.navigation.AppRoutes.HOW_TO_USE,
            testTag = "category_how_to_use"
        ),
        InfoCategory(
            title = "Auto Link Detection",
            description = "Learn how clipboard sniffing works and review the comprehensive list of supported platforms.",
            icon = Icons.Outlined.AutoAwesome,
            route = com.example.ui.navigation.AppRoutes.INFO_AUTO_DETECT,
            testTag = "category_auto_detect"
        ),
        InfoCategory(
            title = "Extraction & Processing",
            description = "Understand the independent on-device extraction adapters, genuine quality detection, and local Media3 processing.",
            icon = Icons.Outlined.DonutLarge,
            route = com.example.ui.navigation.AppRoutes.INFO_EXTRACTION,
            testTag = "category_extraction"
        ),
        InfoCategory(
            title = "Graphics & Performance",
            description = "Explore the OpenGL ES 3.0 cinematic rendering engine, particle accretion, and quality tiers.",
            icon = Icons.Outlined.Memory,
            route = com.example.ui.navigation.AppRoutes.INFO_GRAPHICS,
            testTag = "category_graphics"
        ),
        InfoCategory(
            title = "Storage & Privacy",
            description = "Learn about device MediaStore storage, file destinations, and complete user privacy.",
            icon = Icons.Outlined.Security,
            route = com.example.ui.navigation.AppRoutes.INFO_STORAGE,
            testTag = "category_storage"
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
                            .testTag("support_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = "Knowledge Center",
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
            // Intro Card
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
                        text = "Pyra Hole Hub",
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = PrimaryOrange,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = "Explore comprehensive guides, architectural details, and step-by-step tutorials designed to help you master the gravitational extraction engine.",
                        style = MaterialTheme.typography.bodyMedium.copy(color = SecondaryText)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Category Cards
            categories.forEach { category ->
                InfoCategoryCard(
                    category = category,
                    onClick = { onNavigateToRoute(category.route) }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun InfoCategoryCard(
    category: InfoCategory,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBackground),
        border = BorderStroke(1.dp, DividerColor),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(category.testTag)
            .clickable(onClick = onClick)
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
                    .size(48.dp)
                    .background(PrimaryOrange.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    tint = PrimaryOrange,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = PrimaryText,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = category.description,
                    style = MaterialTheme.typography.bodySmall.copy(color = SecondaryText)
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = SecondaryText,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
