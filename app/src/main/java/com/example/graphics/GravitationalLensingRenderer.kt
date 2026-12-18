package com.example.graphics

import com.example.ui.animation.BlackHoleAnimationController
import com.example.ui.animation.BlackHoleVisualState
import kotlin.math.sin

/**
 * Controls geodesic gravitational light bending strength, outer gravitational halo intensity,
 * and expanding gravitational wave ripples during activation, processing, and completion.
 */
class GravitationalLensingRenderer {

    var lensingStrength: Float = 1.05f
        private set
    var haloIntensity: Float = 1.0f
        private set
    var wavePhase: Float = 0f
        private set
    var waveStrength: Float = 0f
        private set

    fun updateFromController(
        controller: BlackHoleAnimationController,
        enableGravitationalLens: Boolean
    ) {
        lensingStrength = if (enableGravitationalLens) {
            when (controller.visualState) {
                BlackHoleVisualState.ACTIVATION -> 1.18f * controller.haloPulseFactor
                BlackHoleVisualState.PROCESSING -> {
                    1.06f + 0.14f * controller.smoothedExtractionSpeed + (controller.ringPulseFactor - 1.0f) * 0.65f
                }
                BlackHoleVisualState.ERROR -> 0.92f
                else -> 1.05f
            }
        } else {
            0.88f
        }

        haloIntensity = when (controller.visualState) {
            BlackHoleVisualState.ERROR -> 0.26f
            BlackHoleVisualState.ACTIVATION -> 1.35f * controller.haloPulseFactor * controller.energyIntensity
            BlackHoleVisualState.PROCESSING -> {
                (1.06f + 0.34f * controller.smoothedExtractionSpeed) * controller.haloPulseFactor * controller.energyIntensity
            }
            else -> 0.92f * controller.haloPulseFactor * controller.energyIntensity
        }

        when (controller.visualState) {
            BlackHoleVisualState.ACTIVATION -> {
                wavePhase = controller.waveProgress
                waveStrength = if (controller.waveProgress in 0.01f..0.99f) 0.42f else 0f
            }
            BlackHoleVisualState.COMPLETION -> {
                wavePhase = controller.waveProgress
                waveStrength = if (controller.waveProgress in 0.01f..0.99f) 0.36f else 0f
            }
            BlackHoleVisualState.PROCESSING -> {
                wavePhase = controller.ambientWavePhase
                waveStrength = (0.14f + 0.34f * controller.smoothedExtractionSpeed) * controller.energyIntensity
            }
            BlackHoleVisualState.IDLE -> {
                wavePhase = controller.ambientWavePhase
                waveStrength = 0.05f
            }
            else -> {
                wavePhase = 0f
                waveStrength = 0f
            }
        }
    }

    fun bindUniforms(program: BlackHoleShaderProgram) {
        program.setFloat("uLensingStrength", lensingStrength)
        program.setFloat("uHaloIntensity", haloIntensity)
        program.setFloat("uWavePhase", wavePhase)
        program.setFloat("uWaveStrength", waveStrength)
    }
}
