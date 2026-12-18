package com.example.graphics

import com.example.ui.animation.BlackHoleAnimationController
import com.example.ui.animation.BlackHoleVisualState

/**
 * Manages the official Pyra Hole orange-amber illumination palette,
 * stage-responsive energy scaling, and tone-mapped exposure.
 * Static palette uniforms are bound once at shader initialization; dynamic uniforms use cached Int locations.
 */
class LightingController {

    private val primaryOrange = floatArrayOf(1.0f, 0.4157f, 0.0f)
    private val secondaryOrange = floatArrayOf(1.0f, 0.5490f, 0.1961f)
    private val highlightOrange = floatArrayOf(1.0f, 0.7020f, 0.4196f)
    private val backgroundDeepBlack = floatArrayOf(0.0353f, 0.0353f, 0.0353f)

    var energyIntensity: Float = 0.88f
        private set
    var bloomIntensity: Float = 0.42f
        private set
    var exposure: Float = 1.18f
        private set

    fun updateFromController(controller: BlackHoleAnimationController, profileBloomMultiplier: Float) {
        energyIntensity = controller.energyIntensity

        val stateBloom = when (controller.visualState) {
            BlackHoleVisualState.SPLASH -> 0.44f
            BlackHoleVisualState.IDLE -> 0.40f
            BlackHoleVisualState.ACTIVATION -> 0.54f
            BlackHoleVisualState.PROCESSING -> 0.46f + 0.10f * controller.processingProgress
            BlackHoleVisualState.COMPLETION -> 0.42f
            BlackHoleVisualState.ERROR -> 0.18f
        }
        bloomIntensity = (stateBloom * profileBloomMultiplier).coerceIn(0f, 0.65f)

        exposure = when (controller.visualState) {
            BlackHoleVisualState.ERROR -> 0.86f
            BlackHoleVisualState.ACTIVATION -> 1.28f
            BlackHoleVisualState.PROCESSING -> 1.22f
            else -> 1.18f
        }
    }

    fun bindStaticScenePalette(program: BlackHoleShaderProgram) {
        program.setVec3("uPrimaryOrange", primaryOrange[0], primaryOrange[1], primaryOrange[2])
        program.setVec3("uSecondaryOrange", secondaryOrange[0], secondaryOrange[1], secondaryOrange[2])
        program.setVec3("uHighlightOrange", highlightOrange[0], highlightOrange[1], highlightOrange[2])
        program.setVec3("uBackgroundColor", backgroundDeepBlack[0], backgroundDeepBlack[1], backgroundDeepBlack[2])
    }

    fun bindStaticParticlePalette(program: BlackHoleShaderProgram) {
        program.setVec3("uPrimaryOrange", primaryOrange[0], primaryOrange[1], primaryOrange[2])
        program.setVec3("uSecondaryOrange", secondaryOrange[0], secondaryOrange[1], secondaryOrange[2])
        program.setVec3("uHighlightOrange", highlightOrange[0], highlightOrange[1], highlightOrange[2])
    }

    fun bindStaticBlitPalette(program: BlackHoleShaderProgram) {
        program.setVec3("uBackgroundColor", backgroundDeepBlack[0], backgroundDeepBlack[1], backgroundDeepBlack[2])
    }

    fun bindSceneLighting(program: BlackHoleShaderProgram) {
        bindStaticScenePalette(program)
        program.setFloat("uEnergyIntensity", energyIntensity)
    }

    fun bindParticleLighting(program: BlackHoleShaderProgram) {
        bindStaticParticlePalette(program)
    }

    fun bindCompositeLighting(program: BlackHoleShaderProgram) {
        program.setFloat("uBloomIntensity", bloomIntensity)
        program.setFloat("uExposure", exposure)
        bindStaticBlitPalette(program)
    }
}
