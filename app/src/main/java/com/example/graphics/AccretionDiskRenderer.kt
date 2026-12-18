package com.example.graphics

import com.example.ui.animation.BlackHoleAnimationController
import com.example.ui.animation.BlackHoleVisualState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Drives the 3D equatorial accretion disk differential shear, procedural turbulence phase,
 * relativistic Doppler beaming, camera inclination/precession, and secondary orbital layer.
 */
class AccretionDiskRenderer {

    var mainDiskPhaseRad: Float = 0f
        private set
    var secondaryOrbitPhaseRad: Float = 0f
        private set
    var turbulencePhase: Float = 0f
        private set
    var diskTiltRad: Float = 0.235f
        private set
    var diskRollRad: Float = -0.255f
        private set
    var dopplerStrength: Float = 0.34f
        private set
    var diskIntensity: Float = 1.0f
        private set

    fun updateFromController(controller: BlackHoleAnimationController) {
        mainDiskPhaseRad = controller.mainRingAngleDeg * PI.toFloat() / 180f
        secondaryOrbitPhaseRad = controller.secondaryRingAngleDeg * PI.toFloat() / 180f
        turbulencePhase = controller.turbulencePhase

        // Subtle orbital precession & atmospheric camera drift boosted smoothly during fast extraction
        val tiltAmp = 0.022f + 0.012f * controller.smoothedExtractionSpeed
        diskTiltRad = 0.232f + tiltAmp * sin(controller.precessionPhase)
        diskRollRad = -0.258f + 0.024f * cos(controller.precessionPhase * 0.7f)

        dopplerStrength = when (controller.visualState) {
            BlackHoleVisualState.ERROR -> 0.16f
            BlackHoleVisualState.PROCESSING -> 0.32f + 0.22f * controller.smoothedExtractionSpeed + 0.06f * controller.processingProgress
            else -> 0.34f
        }

        diskIntensity = when (controller.visualState) {
            BlackHoleVisualState.SPLASH -> 1.08f * controller.energyIntensity
            BlackHoleVisualState.IDLE -> 1.02f * controller.ringPulseFactor * controller.energyIntensity
            BlackHoleVisualState.ACTIVATION -> 1.32f * controller.ringPulseFactor * controller.energyIntensity
            BlackHoleVisualState.PROCESSING -> {
                val speedBoost = 1.06f + 0.36f * controller.smoothedExtractionSpeed + 0.14f * controller.processingProgress
                speedBoost * controller.ringPulseFactor * controller.energyIntensity
            }
            BlackHoleVisualState.COMPLETION -> 1.06f * controller.ringPulseFactor * controller.energyIntensity
            BlackHoleVisualState.ERROR -> 0.36f
        }
    }

    fun bindUniforms(program: BlackHoleShaderProgram) {
        program.setFloat("uMainDiskPhase", mainDiskPhaseRad)
        program.setFloat("uSecondaryOrbitPhase", secondaryOrbitPhaseRad)
        program.setFloat("uTurbulencePhase", turbulencePhase)
        program.setFloat("uDiskTiltRad", diskTiltRad)
        program.setFloat("uDiskRollRad", diskRollRad)
        program.setFloat("uDopplerStrength", dopplerStrength)
        program.setFloat("uDiskIntensity", diskIntensity)
    }
}
