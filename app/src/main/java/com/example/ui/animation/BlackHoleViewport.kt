package com.example.ui.animation

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.graphics.BlackHoleGLSurfaceView
import com.example.performance.AdaptiveGraphicsManager
import com.example.performance.GraphicsQualityProfile
import kotlin.math.roundToInt

data class BlackHoleSlotBounds(
    val centerX: Float = 0f,
    val centerY: Float = 0f,
    val diameterPx: Float = 0f
) {
    val isValid: Boolean get() = diameterPx > 4f
}

/**
 * Persistent full-bleed GPU viewport hosting [BlackHoleGLSurfaceView] (OpenGL ES 3.0 + GLSL)
 * with tracked pause/resume guards, Choreographer frame pacing, and seamless fallback to
 * [BlackHoleSphereCanvas] if OpenGL ES 3.0 is unavailable.
 */
@Composable
fun BlackHoleViewport(
    controller: BlackHoleAnimationController,
    adaptiveGraphicsManager: AdaptiveGraphicsManager,
    graphicsProfile: GraphicsQualityProfile,
    useCanvasFallback: Boolean,
    isActiveOnScreen: Boolean,
    rootSize: IntSize,
    slotBounds: BlackHoleSlotBounds,
    isPressed: Boolean,
    onFallbackRequired: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isInspection = LocalInspectionMode.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val rootW = rootSize.width.coerceAtLeast(1).toFloat()
    val rootH = rootSize.height.coerceAtLeast(1).toFloat()
    val minRoot = minOf(rootW, rootH).coerceAtLeast(1f)

    val centerXNorm = if (slotBounds.isValid) {
        (slotBounds.centerX / rootW).coerceIn(0.10f, 0.90f)
    } else {
        0.5f
    }
    val centerYNorm = if (slotBounds.isValid) {
        (slotBounds.centerY / rootH).coerceIn(0.10f, 0.90f)
    } else {
        0.44f
    }
    val holeScale = if (slotBounds.isValid) {
        ((slotBounds.diameterPx / minRoot) * 1.18f).coerceIn(0.46f, 1.25f)
    } else {
        0.88f
    }

    if (useCanvasFallback || isInspection) {
        if (isActiveOnScreen && slotBounds.isValid) {
            val density = LocalDensity.current
            val sizeDp = with(density) { slotBounds.diameterPx.toDp() }
            val topLeftX = (slotBounds.centerX - slotBounds.diameterPx / 2f).roundToInt()
            val topLeftY = (slotBounds.centerY - slotBounds.diameterPx / 2f).roundToInt()

            Box(modifier = modifier.fillMaxSize()) {
                BlackHoleSphereCanvas(
                    controller = controller,
                    modifier = Modifier
                        .offset { IntOffset(topLeftX, topLeftY) }
                        .size(sizeDp),
                    contentDescriptionText = ""
                )
            }
        }
        return
    }

    var glViewRef by remember { mutableStateOf<BlackHoleGLSurfaceView?>(null) }
    var isLifecycleResumed by remember { mutableStateOf(true) }
    var isGlViewPaused by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isLifecycleResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isLifecycleResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(glViewRef, graphicsProfile) {
        glViewRef?.updateGraphicsProfile(graphicsProfile)
    }

    LaunchedEffect(glViewRef, centerXNorm, centerYNorm, holeScale, isPressed) {
        glViewRef?.updateViewportTarget(
            centerXNorm = centerXNorm,
            centerYNorm = centerYNorm,
            scale = holeScale,
            isPressed = isPressed
        )
    }

    LaunchedEffect(glViewRef, isActiveOnScreen, isLifecycleResumed) {
        val view = glViewRef ?: return@LaunchedEffect
        val shouldRun = isActiveOnScreen && isLifecycleResumed
        if (shouldRun) {
            if (view.visibility != View.VISIBLE) {
                view.visibility = View.VISIBLE
            }
            view.setRenderingActive(true)
            if (isGlViewPaused) {
                view.onResume()
                isGlViewPaused = false
            }
        } else {
            view.setRenderingActive(false)
            if (!isGlViewPaused) {
                view.onPause()
                isGlViewPaused = true
            }
            if (!isActiveOnScreen && view.visibility != View.GONE) {
                view.visibility = View.GONE
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!isGlViewPaused) {
                glViewRef?.onPause()
                isGlViewPaused = true
            }
            glViewRef?.releaseResources()
            glViewRef = null
        }
    }

    AndroidView(
        factory = { ctx ->
            BlackHoleGLSurfaceView(
                context = ctx,
                controller = controller,
                adaptiveGraphicsManager = adaptiveGraphicsManager,
                onFallbackRequired = onFallbackRequired
            ).also { view ->
                glViewRef = view
                view.updateGraphicsProfile(graphicsProfile)
                view.updateViewportTarget(centerXNorm, centerYNorm, holeScale, isPressed)
                if (!isActiveOnScreen) {
                    view.visibility = View.GONE
                    view.onPause()
                    isGlViewPaused = true
                }
            }
        },
        update = { view ->
            view.updateViewportTarget(centerXNorm, centerYNorm, holeScale, isPressed)
        },
        modifier = modifier.fillMaxSize()
    )
}
