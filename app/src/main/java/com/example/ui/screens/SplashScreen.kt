package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.animation.BlackHoleSlotBounds
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PrimaryText

@Composable
fun SplashScreen(
    onSplashProgressChanged: (Float) -> Unit,
    onSlotPositioned: (BlackHoleSlotBounds) -> Unit,
    onSplashComplete: () -> Unit
) {
    val splashProgress = remember { Animatable(0f) }
    val density = LocalDensity.current
    val slidePx8 = with(density) { 8.dp.toPx() }

    LaunchedEffect(Unit) {
        splashProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2200, easing = LinearEasing)
        )
        onSplashComplete()
    }

    LaunchedEffect(splashProgress) {
        snapshotFlow { splashProgress.value }.collect { value ->
            onSplashProgressChanged(value)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .graphicsLayer {
                val p = splashProgress.value
                alpha = if (p > 0.94f) (1f - ((p - 0.94f) / 0.06f)).coerceIn(0.85f, 1f) else 1f
            }
    ) {
        TextButton(
            onClick = onSplashComplete,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .heightIn(min = 48.dp)
                .testTag("skip_splash_button")
        ) {
            Text(
                text = "Skip",
                style = MaterialTheme.typography.labelLarge.copy(color = PrimaryOrange)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(280.dp)
                    .semantics { contentDescription = "Pyra Hole splash animation" }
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

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = "PYRA HOLE",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 5.sp,
                    color = PrimaryText
                ),
                modifier = Modifier.graphicsLayer {
                    val mainTitleAlpha = ((splashProgress.value - 0.55f) / 0.25f).coerceIn(0f, 1f)
                    alpha = mainTitleAlpha
                    translationY = (1f - mainTitleAlpha) * slidePx8
                }
            )
        }
    }
}
