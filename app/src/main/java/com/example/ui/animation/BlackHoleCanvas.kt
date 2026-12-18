package com.example.ui.animation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.theme.DimmedOrange
import com.example.ui.theme.ErrorColor
import com.example.ui.theme.LightOrange
import com.example.ui.theme.PrimaryOrange
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SecondaryOrange
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class OrbitGeometry(
    val radiusX: Float,
    val radiusY: Float,
    val rollDeg: Float
)

/**
 * Minimalist Compose Canvas fallback renderer matching the primary OpenGL ES 3.0 scene:
 * pure black central sphere with subtle 3D rim shading, soft diffuse animated orange halo,
 * clean tilted 3D accretion disk, and minimal orbital embers (0-22).
 */
@Composable
fun BlackHoleSphereCanvas(
    controller: BlackHoleAnimationController,
    modifier: Modifier = Modifier,
    interactive: Boolean = false,
    contentDescriptionText: String = "",
    onClick: (() -> Unit)? = null
) {
    var isPressed by remember { mutableStateOf(false) }

    val interactionModifier = if (interactive && onClick != null) {
        Modifier
            .semantics {
                role = Role.Button
                contentDescription = contentDescriptionText
            }
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        tryAwaitRelease()
                        isPressed = false
                    },
                    onTap = { onClick() }
                )
            }
    } else if (contentDescriptionText.isNotBlank()) {
        Modifier.semantics {
            contentDescription = contentDescriptionText
        }
    } else {
        Modifier
    }

    Box(modifier = modifier.then(interactionModifier)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawBlackHoleScene(
                controller = controller,
                isPressed = isPressed
            )
        }
    }
}

private fun DrawScope.drawBlackHoleScene(
    controller: BlackHoleAnimationController,
    isPressed: Boolean
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = controller.canvasFrameTick

    val center = Offset(size.width / 2f, size.height / 2f)
    val minDim = size.minDimension
    if (minDim <= 2f) return

    if (controller.visualState == BlackHoleVisualState.SPLASH) {
        drawSplashSequence(
            center = center,
            minDim = minDim,
            controller = controller
        )
        return
    }

    val tier = controller.qualityTier
    val state = controller.visualState
    val intensity = controller.energyIntensity.coerceIn(0.25f, 1.35f)
    val ringPulse = controller.ringPulseFactor.coerceIn(0.82f, 1.45f)
    val haloPulse = controller.haloPulseFactor.coerceIn(0.82f, 1.45f)
    val speedNorm = controller.smoothedExtractionSpeed.coerceIn(0f, 1f)
    val pressFactor = if (isPressed) 0.94f else 1f
    val sphereRadius = minDim * 0.235f * controller.sphereScale * pressFactor

    val precessionTilt = (0.020f + 0.012f * speedNorm) * sin(controller.precessionPhase)
    val mainOrbit = OrbitGeometry(
        radiusX = sphereRadius * (1.62f + 0.045f * (ringPulse - 1f)),
        radiusY = sphereRadius * (0.40f + precessionTilt),
        rollDeg = -13.5f + 1.6f * cos(controller.precessionPhase * 0.7f)
    )

    val primaryColor = if (state == BlackHoleVisualState.ERROR) DimmedOrange else PrimaryOrange
    val secondaryColor = if (state == BlackHoleVisualState.ERROR) ErrorColor.copy(alpha = 0.52f) else SecondaryOrange
    val highlightColor = if (state == BlackHoleVisualState.ERROR) DimmedOrange else LightOrange

    val particleCount = if (state == BlackHoleVisualState.SPLASH || tier.maxParticles <= 0) {
        0
    } else {
        (tier.maxParticles * controller.particleSpawnDensity.coerceIn(0f, 1f)).toInt()
            .coerceIn(0, tier.maxParticles)
    }

    // Soft Animated Orange Halo (diffuse atmospheric glow behind sphere pulsing with speed)
    val haloBreath = haloPulse * (1f + 0.20f * speedNorm)
    val haloRadius = sphereRadius * (2.18f + 0.20f * (haloPulse - 1f))
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.38f to Color.Transparent,
                0.50f to primaryColor.copy(alpha = (0.24f * intensity * haloBreath).coerceIn(0f, 0.44f)),
                0.70f to secondaryColor.copy(alpha = (0.09f * intensity * haloBreath).coerceIn(0f, 0.22f)),
                1.00f to Color.Transparent
            ),
            center = center,
            radius = haloRadius
        ),
        radius = haloRadius,
        center = center
    )

    // Subtle upper lensing arc wrapping gently above the black sphere
    if (tier.enableGravitationalLens && state != BlackHoleVisualState.ERROR) {
        val lensRadius = sphereRadius * (1.13f + 0.036f * (haloPulse - 1f))
        val lensAlphaScale = intensity * haloPulse * (1f + 0.22f * speedNorm)
        rotate(degrees = -12f + sin(controller.haloAngleDeg * PI.toFloat() / 180f) * 2.5f, pivot = center) {
            drawArc(
                brush = Brush.sweepGradient(
                    0.00f to Color.Transparent,
                    0.56f to Color.Transparent,
                    0.74f to primaryColor.copy(alpha = (0.28f * lensAlphaScale).coerceIn(0f, 0.48f)),
                    0.82f to highlightColor.copy(alpha = (0.22f * lensAlphaScale).coerceIn(0f, 0.42f)),
                    0.94f to Color.Transparent,
                    1.00f to Color.Transparent,
                    center = center
                ),
                startAngle = 195f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(center.x - lensRadius, center.y - lensRadius),
                size = Size(lensRadius * 2f, lensRadius * 2f),
                style = Stroke(width = (4.5f + 1.1f * speedNorm).dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }

    // Activation/completion or speed-driven processing gravitational wave ripple
    if ((state == BlackHoleVisualState.ACTIVATION || state == BlackHoleVisualState.COMPLETION) &&
        controller.waveProgress in 0.01f..0.99f
    ) {
        val p = controller.waveProgress
        val easedWave = 1f - (1f - p) * (1f - p)
        val waveSin = sin(p * PI.toFloat())
        val waveRadius = sphereRadius * (1.10f + easedWave * 0.90f)
        val waveAlpha = (waveSin * waveSin) * 0.35f
        drawCircle(
            color = primaryColor.copy(alpha = waveAlpha),
            radius = waveRadius,
            center = center,
            style = Stroke(width = 2.dp.toPx())
        )
    } else if (state == BlackHoleVisualState.PROCESSING) {
        val phase = controller.ambientWavePhase.coerceIn(0f, 1f)
        val easedWave = 1f - (1f - phase) * (1f - phase)
        val waveSin = sin(phase * PI.toFloat())
        val waveRadius = sphereRadius * (1.03f + easedWave * 1.25f)
        val waveAlpha = ((waveSin * waveSin) * (0.14f + 0.30f * speedNorm)).coerceIn(0f, 0.44f)
        if (waveAlpha > 0.01f) {
            drawCircle(
                color = secondaryColor.copy(alpha = waveAlpha),
                radius = waveRadius,
                center = center,
                style = Stroke(width = (1.6f + 1.0f * speedNorm).dp.toPx())
            )
        }
    }

    val diskGain = intensity * ringPulse * (1f + 0.24f * speedNorm)
    val bandWidthBoost = 1f + 0.16f * (ringPulse - 1f) + 0.14f * speedNorm

    // Back half of the tilted accretion disk (occluded behind sphere)
    drawTiltedAccretionHalf(
        center = center,
        orbit = mainOrbit,
        phaseDeg = controller.mainRingAngleDeg,
        isFrontHalf = false,
        bandWidthPx = (10f * bandWidthBoost).dp.toPx(),
        coreWidthPx = (3f * bandWidthBoost).dp.toPx(),
        primaryColor = primaryColor.copy(alpha = (0.58f * diskGain).coerceIn(0.16f, 0.84f)),
        secondaryColor = secondaryColor.copy(alpha = (0.48f * diskGain).coerceIn(0.14f, 0.74f)),
        segments = if (tier.ringCount >= 2) 24 else 16
    )

    if (particleCount > 0) {
        drawMinimalParticles(
            center = center,
            sphereRadius = sphereRadius,
            mainOrbit = mainOrbit,
            controller = controller,
            particleCount = particleCount,
            drawFrontSide = false,
            intensity = intensity,
            primaryColor = primaryColor,
            highlightColor = highlightColor
        )
    }

    // Pure #000000 Central Black Sphere + subtle 3D dimensional rim
    drawEventHorizonSphere(
        center = center,
        radius = sphereRadius,
        hotspotAngleRad = controller.hotspotAngleRad,
        rimColor = if (state == BlackHoleVisualState.ERROR) {
            ErrorColor.copy(alpha = 0.30f)
        } else {
            primaryColor.copy(alpha = (0.42f * intensity * ringPulse).coerceIn(0.14f, 0.62f))
        },
        highlightColor = highlightColor.copy(alpha = (0.28f * intensity * ringPulse).coerceIn(0.08f, 0.48f)),
        enableLighting = tier.enableLighting
    )

    // Front half of the tilted accretion disk (sweeps smoothly across front of sphere)
    drawTiltedAccretionHalf(
        center = center,
        orbit = mainOrbit,
        phaseDeg = controller.mainRingAngleDeg,
        isFrontHalf = true,
        bandWidthPx = (11f * bandWidthBoost).dp.toPx(),
        coreWidthPx = (3.2f * bandWidthBoost).dp.toPx(),
        primaryColor = primaryColor.copy(alpha = (0.78f * diskGain).coerceIn(0.22f, 0.92f)),
        secondaryColor = secondaryColor.copy(alpha = (0.68f * diskGain).coerceIn(0.18f, 0.86f)),
        segments = if (tier.ringCount >= 2) 26 else 18
    )

    if (particleCount > 0) {
        drawMinimalParticles(
            center = center,
            sphereRadius = sphereRadius,
            mainOrbit = mainOrbit,
            controller = controller,
            particleCount = particleCount,
            drawFrontSide = true,
            intensity = intensity,
            primaryColor = primaryColor,
            highlightColor = highlightColor
        )
    }
}

private fun DrawScope.drawEventHorizonSphere(
    center: Offset,
    radius: Float,
    hotspotAngleRad: Float,
    rimColor: Color,
    highlightColor: Color,
    enableLighting: Boolean
) {
    if (radius <= 0.5f) return

    val lightOffset = if (enableLighting) {
        Offset(
            x = center.x + cos(hotspotAngleRad) * radius * 0.22f,
            y = center.y + sin(hotspotAngleRad) * radius * 0.22f
        )
    } else {
        center
    }

    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.00f to PureBlack,
                0.80f to PureBlack,
                0.93f to Color(0xFF0A0604),
                1.00f to Color(0xFF1A0E07)
            ),
            center = lightOffset,
            radius = radius * 1.02f
        ),
        radius = radius,
        center = center
    )

    if (enableLighting) {
        val rimStart = Offset(
            x = center.x + cos(hotspotAngleRad) * radius,
            y = center.y + sin(hotspotAngleRad) * radius
        )
        val rimEnd = Offset(
            x = center.x - cos(hotspotAngleRad) * radius,
            y = center.y - sin(hotspotAngleRad) * radius
        )
        drawCircle(
            brush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to highlightColor.copy(alpha = 0.34f),
                    0.35f to rimColor.copy(alpha = 0.16f),
                    0.70f to Color.Transparent,
                    1.00f to rimColor.copy(alpha = 0.10f)
                ),
                start = rimStart,
                end = rimEnd
            ),
            radius = radius,
            center = center,
            style = Stroke(width = 1.4.dp.toPx())
        )
    }
}

private fun DrawScope.drawTiltedAccretionHalf(
    center: Offset,
    orbit: OrbitGeometry,
    phaseDeg: Float,
    isFrontHalf: Boolean,
    bandWidthPx: Float,
    coreWidthPx: Float,
    primaryColor: Color,
    secondaryColor: Color,
    segments: Int
) {
    val startTheta = if (isFrontHalf) 0f else PI.toFloat()
    val endTheta = if (isFrontHalf) PI.toFloat() else (2.0 * PI).toFloat()
    val phaseRad = phaseDeg * PI.toFloat() / 180f

    rotate(degrees = orbit.rollDeg, pivot = center) {
        val step = (endTheta - startTheta) / segments
        for (i in 0 until segments) {
            val t0 = startTheta + i * step
            val t1 = t0 + step * 1.08f
            val tMid = (t0 + t1) * 0.5f

            val p0 = Offset(center.x + cos(t0) * orbit.radiusX, center.y + sin(t0) * orbit.radiusY)
            val p1 = Offset(center.x + cos(t1) * orbit.radiusX, center.y + sin(t1) * orbit.radiusY)

            val plasmaWave = 0.60f + 0.40f * sin(tMid * 2f - phaseRad)
            val doppler = 0.74f + 0.26f * (-cos(tMid))
            val energy = (plasmaWave * doppler).coerceIn(0.18f, 1f)

            drawLine(
                color = primaryColor.copy(alpha = primaryColor.alpha * 0.22f * energy),
                start = p0,
                end = p1,
                strokeWidth = bandWidthPx,
                cap = StrokeCap.Round
            )

            val streamCol = if (energy > 0.70f) secondaryColor else primaryColor
            drawLine(
                color = streamCol.copy(alpha = streamCol.alpha * (0.34f + 0.54f * energy)),
                start = p0,
                end = p1,
                strokeWidth = coreWidthPx,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawMinimalParticles(
    center: Offset,
    sphereRadius: Float,
    mainOrbit: OrbitGeometry,
    controller: BlackHoleAnimationController,
    particleCount: Int,
    drawFrontSide: Boolean,
    intensity: Float,
    primaryColor: Color,
    highlightColor: Color
) {
    val count = particleCount.coerceAtMost(controller.particles.size)
    val tRad = controller.particleTimeRad
    val spawnClock = controller.particleSpawnClock
    val rollRad = mainOrbit.rollDeg * PI.toFloat() / 180f
    val cosRoll = cos(rollRad)
    val sinRoll = sin(rollRad)

    for (i in 0 until count) {
        val p = controller.particles[i]
        val seed = (i * 0.6180339f) % 1f
        val cycle = ((seed + spawnClock * (0.48f + 0.28f * ((seed * 3.7f) % 1f))) % 1f)
        val spawnFade = when {
            cycle < 0.22f -> cycle / 0.22f
            cycle > 0.74f -> (1f - cycle) / 0.26f
            else -> 1f
        }.coerceIn(0f, 1f)
        val radiusScale = (p.radiusFactor / 1.48f) * (1.10f - 0.24f * cycle)
        val rx = mainOrbit.radiusX * radiusScale
        val ry = mainOrbit.radiusY * radiusScale

        val angle = p.initialAngleRad + tRad * p.speedFactor
        val isFront = sin(angle) >= 0f
        if (isFront != drawFrontSide) continue

        val lx = cos(angle) * rx
        val ly = sin(angle) * ry + p.verticalJitter * sphereRadius
        val offset = Offset(
            x = center.x + lx * cosRoll - ly * sinRoll,
            y = center.y + lx * sinRoll + ly * cosRoll
        )

        val col = if (i % 3 == 0) highlightColor else primaryColor
        val alpha = (p.alpha * intensity * spawnFade * 0.65f).coerceIn(0.05f, 0.72f)
        val radiusPx = (p.sizeDp * 0.85f).dp.toPx() * (if (drawFrontSide) 1.0f else 0.75f)

        drawCircle(
            color = col.copy(alpha = alpha),
            radius = radiusPx,
            center = offset
        )
    }
}

private fun DrawScope.drawSplashSequence(
    center: Offset,
    minDim: Float,
    controller: BlackHoleAnimationController
) {
    val p = controller.splashProgress.coerceIn(0f, 1f)
    val targetSphereRadius = minDim * 0.235f

    if (p < 0.06f) return

    if (p < 0.24f) {
        val appearT = ((p - 0.06f) / 0.18f).coerceIn(0f, 1f)
        val eased = appearT * appearT * (3f - 2f * appearT)
        val dotRadius = 2.dp.toPx() + eased * 7.dp.toPx()
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to LightOrange.copy(alpha = 0.88f * eased),
                    0.48f to PrimaryOrange.copy(alpha = 0.62f * eased),
                    1.0f to Color.Transparent
                ),
                center = center,
                radius = dotRadius * 2.4f
            ),
            radius = dotRadius * 2.4f,
            center = center
        )
        return
    }

    val horizonT = ((p - 0.22f) / 0.30f).coerceIn(0f, 1f)
    val easedHorizon = 1f - (1f - horizonT) * (1f - horizonT) * (1f - horizonT)
    val sphereRadius = targetSphereRadius * easedHorizon
    val haloT = ((p - 0.34f) / 0.34f).coerceIn(0f, 1f)
    val diskT = ((p - 0.44f) / 0.34f).coerceIn(0f, 1f)

    val mainOrbit = OrbitGeometry(
        radiusX = sphereRadius * (1.30f + 0.32f * diskT),
        radiusY = sphereRadius * 0.40f,
        rollDeg = -13.5f
    )

    if (haloT > 0.02f) {
        val haloRadius = sphereRadius * 2.15f
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.38f to Color.Transparent,
                    0.50f to PrimaryOrange.copy(alpha = 0.22f * haloT),
                    0.72f to SecondaryOrange.copy(alpha = 0.08f * haloT),
                    1.00f to Color.Transparent
                ),
                center = center,
                radius = haloRadius
            ),
            radius = haloRadius,
            center = center
        )
    }

    if (diskT > 0.02f) {
        drawTiltedAccretionHalf(
            center = center,
            orbit = mainOrbit,
            phaseDeg = controller.mainRingAngleDeg,
            isFrontHalf = false,
            bandWidthPx = 9.5.dp.toPx(),
            coreWidthPx = 2.8.dp.toPx(),
            primaryColor = PrimaryOrange.copy(alpha = 0.56f * diskT),
            secondaryColor = SecondaryOrange.copy(alpha = 0.46f * diskT),
            segments = 20
        )
    }

    drawEventHorizonSphere(
        center = center,
        radius = sphereRadius,
        hotspotAngleRad = controller.hotspotAngleRad,
        rimColor = PrimaryOrange.copy(alpha = 0.25f + 0.20f * haloT),
        highlightColor = LightOrange.copy(alpha = 0.18f + 0.14f * haloT),
        enableLighting = controller.qualityTier.enableLighting
    )

    if (diskT > 0.02f) {
        drawTiltedAccretionHalf(
            center = center,
            orbit = mainOrbit,
            phaseDeg = controller.mainRingAngleDeg,
            isFrontHalf = true,
            bandWidthPx = 10.5.dp.toPx(),
            coreWidthPx = 3.0.dp.toPx(),
            primaryColor = PrimaryOrange.copy(alpha = 0.76f * diskT),
            secondaryColor = SecondaryOrange.copy(alpha = 0.66f * diskT),
            segments = 20
        )
    }
}
