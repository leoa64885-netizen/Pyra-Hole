package com.example.graphics

import com.example.ui.animation.BlackHoleAnimationController
import com.example.ui.animation.BlackHoleVisualState

/**
 * Drives the central Schwarzschild event-horizon silhouette, photon-sphere ring intensity,
 * and dynamic crescent rim highlight parameters for the GPU shader pipeline.
 */
class EventHorizonRenderer {

    var horizonRadiusScale: Float = 1f
        private set
    var photonRingIntensity: Float = 1f
        private set
    var rimLightAngleRad: Float = 0.65f
        private set
    var horizonAlpha: Float = 1f
        private set

    fun updateFromController(controller: BlackHoleAnimationController) {
        horizonRadiusScale = controller.sphereScale
        rimLightAngleRad = controller.hotspotAngleRad

        photonRingIntensity = when (controller.visualState) {
            BlackHoleVisualState.SPLASH -> 0.95f * controller.energyIntensity
            BlackHoleVisualState.IDLE -> 1.05f * controller.ringPulseFactor * controller.energyIntensity
            BlackHoleVisualState.ACTIVATION -> 1.38f * controller.ringPulseFactor * controller.energyIntensity
            BlackHoleVisualState.PROCESSING -> {
                val speedFactor = 1.12f + 0.42f * controller.smoothedExtractionSpeed + 0.20f * controller.processingProgress
                speedFactor * controller.ringPulseFactor * controller.energyIntensity
            }
            BlackHoleVisualState.COMPLETION -> 1.12f * controller.ringPulseFactor * controller.energyIntensity
            BlackHoleVisualState.ERROR -> 0.42f
        }

        horizonAlpha = if (controller.visualState == BlackHoleVisualState.SPLASH) {
            ((controller.splashProgress - 0.20f) / 0.25f).coerceIn(0f, 1f)
        } else {
            1f
        }
    }

    fun bindUniforms(program: BlackHoleShaderProgram) {
        program.setFloat("uHorizonRadius", horizonRadiusScale)
        program.setFloat("uPhotonRingIntensity", photonRingIntensity)
        program.setFloat("uRimLightAngle", rimLightAngleRad)
        program.setFloat("uHorizonAlpha", horizonAlpha)
    }
}
