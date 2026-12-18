package com.example.graphics

import android.content.Context
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * GPU-buffered Keplerian particle system rendered via a single static VBO and cached
 * uniform locations with zero per-frame CPU memory allocations or string lookups.
 * Supports smooth speed-driven spawn rate and gradual slot activation without buffer uploads.
 */
class EnergyParticleSystem {

    companion object {
        const val MAX_PARTICLES = 24
        private const val FLOATS_PER_VERTEX = 7
        private const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }

    private var program: BlackHoleShaderProgram? = null
    private var vboId: Int = 0
    private var vaoId: Int = 0

    // Cached uniform locations (resolved once at init)
    private var uResolutionLoc = -1
    private var uHoleCenterPxLoc = -1
    private var uHoleScaleLoc = -1
    private var uParticleTimeLoc = -1
    private var uSpawnClockLoc = -1
    private var uActiveRankLimitLoc = -1
    private var uDiskTiltRadLoc = -1
    private var uDiskRollRadLoc = -1
    private var uHorizonRadiusLoc = -1
    private var uParticleRevealLoc = -1
    private var uEnergyIntensityLoc = -1
    private var uSizeScaleLoc = -1
    private var uDetailLevelLoc = -1

    fun initialize(context: Context, lightingController: LightingController) {
        release()
        val prog = BlackHoleShaderProgram.fromAssets(
            context = context,
            vertexAssetPath = "shaders/particles.vert",
            fragmentAssetPath = "shaders/particles.frag",
            debugName = "EnergyParticles"
        )
        program = prog

        uResolutionLoc = prog.resolveUniform("uResolution")
        uHoleCenterPxLoc = prog.resolveUniform("uHoleCenterPx")
        uHoleScaleLoc = prog.resolveUniform("uHoleScale")
        uParticleTimeLoc = prog.resolveUniform("uParticleTime")
        uSpawnClockLoc = prog.resolveUniform("uSpawnClock")
        uActiveRankLimitLoc = prog.resolveUniform("uActiveRankLimit")
        uDiskTiltRadLoc = prog.resolveUniform("uDiskTiltRad")
        uDiskRollRadLoc = prog.resolveUniform("uDiskRollRad")
        uHorizonRadiusLoc = prog.resolveUniform("uHorizonRadius")
        uParticleRevealLoc = prog.resolveUniform("uParticleReveal")
        uEnergyIntensityLoc = prog.resolveUniform("uEnergyIntensity")
        uSizeScaleLoc = prog.resolveUniform("uSizeScale")
        uDetailLevelLoc = prog.resolveUniform("uDetailLevel")

        // Static palette uniforms uploaded once
        prog.use()
        lightingController.bindStaticParticlePalette(prog)

        createStaticParticleBuffer()
    }

    private fun createStaticParticleBuffer() {
        val data = FloatArray(MAX_PARTICLES * FLOATS_PER_VERTEX)
        for (i in 0 until MAX_PARTICLES) {
            val idx = i * FLOATS_PER_VERTEX
            val t = i.toFloat() / MAX_PARTICLES.toFloat()

            // Golden-angle spiral seed for uniform, non-repeating orbital coverage
            val initialAngle = (i * 2.3999632f) % (2f * Math.PI.toFloat())
            val rNorm = ((i * 73) % 1000) / 1000f
            val orbitRadius = 0.56f + (rNorm * rNorm) * 2.25f

            val planeMix = if (i % 7 == 0) 1f else 0f
            val dirSign = if (planeMix > 0.5f) -1f else 1f
            val keplerSpeed = dirSign * (0.85f / orbitRadius.coerceAtLeast(0.45f).pow(1.28f)) *
                (0.84f + ((i * 31) % 100) / 100f * 0.36f)

            val seed = t * 0.6180339f + ((i * 19) % 100) / 100f
            val verticalOffset = ((((i * 41) % 200) / 100f) - 1f) * (0.045f + 0.04f * rNorm)
            val normalizedRank = (i + 0.5f) / MAX_PARTICLES.toFloat()

            data[idx + 0] = orbitRadius
            data[idx + 1] = initialAngle
            data[idx + 2] = keplerSpeed
            data[idx + 3] = planeMix
            data[idx + 4] = seed
            data[idx + 5] = verticalOffset
            data[idx + 6] = normalizedRank
        }

        val floatBuffer = ByteBuffer
            .allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        floatBuffer.put(data).position(0)

        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        vaoId = vaoArr[0]
        vboId = vboArr[0]

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            data.size * 4,
            floatBuffer,
            GLES30.GL_STATIC_DRAW
        )

        // Explicit locations 0..6 match layout(location = ...) in particles.vert
        for (loc in 0 until FLOATS_PER_VERTEX) {
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(
                loc,
                1,
                GLES30.GL_FLOAT,
                false,
                STRIDE_BYTES,
                loc * 4
            )
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    fun draw(
        maxTierCount: Int,
        spawnDensity: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        holeCenterX: Float,
        holeCenterY: Float,
        holeScale: Float,
        particleTime: Float,
        spawnClock: Float,
        diskTiltRad: Float,
        diskRollRad: Float,
        horizonRadiusScale: Float,
        particleReveal: Float,
        energyIntensity: Float,
        densityPixelScale: Float,
        detailLevel: Float
    ) {
        val tierLimit = maxTierCount.coerceIn(0, MAX_PARTICLES)
        val activeRankLimit = ((tierLimit * spawnDensity.coerceIn(0f, 1f)) / MAX_PARTICLES.toFloat())
            .coerceIn(0f, 1f)
        if (tierLimit == 0 || activeRankLimit <= 0.01f || particleReveal <= 0.01f) return
        val prog = program ?: return
        if (vaoId == 0) return

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        prog.use()
        prog.setVec2Loc(uResolutionLoc, viewportWidth, viewportHeight)
        prog.setVec2Loc(uHoleCenterPxLoc, holeCenterX, holeCenterY)
        prog.setFloatLoc(uHoleScaleLoc, holeScale)
        prog.setFloatLoc(uParticleTimeLoc, particleTime)
        prog.setFloatLoc(uSpawnClockLoc, spawnClock)
        prog.setFloatLoc(uActiveRankLimitLoc, activeRankLimit)
        prog.setFloatLoc(uDiskTiltRadLoc, diskTiltRad)
        prog.setFloatLoc(uDiskRollRadLoc, diskRollRad)
        prog.setFloatLoc(uHorizonRadiusLoc, horizonRadiusScale)
        prog.setFloatLoc(uParticleRevealLoc, particleReveal)
        prog.setFloatLoc(uEnergyIntensityLoc, energyIntensity)
        prog.setFloatLoc(uSizeScaleLoc, densityPixelScale)
        prog.setFloatLoc(uDetailLevelLoc, detailLevel)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, tierLimit)
        GLES30.glBindVertexArray(0)

        GLES30.glDisable(GLES30.GL_BLEND)
    }

    fun release() {
        program?.release()
        program = null
        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
    }
}
