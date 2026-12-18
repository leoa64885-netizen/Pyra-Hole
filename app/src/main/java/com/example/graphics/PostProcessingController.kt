package com.example.graphics

import android.content.Context
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Ultra-lightweight presentation controller:
 * - At native resolution (`renderScale >= 0.99f`), renders directly into the default
 *   screen framebuffer (`FBO 0`) with zero offscreen FBO overhead or texture copies.
 * - At reduced `renderScale < 0.99f` (LITE or AUTO scale-down), renders into a single
 *   scaled `sceneFbo` and performs one hardware-bilinear `blit.frag` pass to `FBO 0`
 *   followed by TBDR tile invalidation.
 */
class PostProcessingController {

    private var blitProgram: BlackHoleShaderProgram? = null
    private var quadVao: Int = 0
    private var quadVbo: Int = 0

    private var sceneFbo: Int = 0
    private var sceneTex: Int = 0

    var sceneWidth: Int = 1
        private set
    var sceneHeight: Int = 1
        private set
    var isScaledFboActive: Boolean = false
        private set

    // Pre-allocated array for TBDR glInvalidateFramebuffer calls (zero per-frame GC)
    private val colorAttachment0Array = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0)

    fun initialize(context: Context, lightingController: LightingController) {
        releaseShadersAndQuad()

        val prog = BlackHoleShaderProgram.fromAssets(
            context,
            "shaders/fullscreen_quad.vert",
            "shaders/blit.frag",
            "BilinearBlit"
        ).also { blitProgram = it }
        prog.use()
        prog.setInt("uSceneTexture", 0)
        lightingController.bindStaticBlitPalette(prog)

        createFullscreenQuad()
    }

    fun ensureRenderTarget(
        surfaceWidth: Int,
        surfaceHeight: Int,
        renderScale: Float
    ) {
        if (renderScale >= 0.99f) {
            if (sceneFbo != 0) {
                releaseSceneFramebuffer()
            }
            sceneWidth = surfaceWidth.coerceAtLeast(1)
            sceneHeight = surfaceHeight.coerceAtLeast(1)
            isScaledFboActive = false
            return
        }

        val targetSceneW = (surfaceWidth * renderScale).toInt().coerceAtLeast(64)
        val targetSceneH = (surfaceHeight * renderScale).toInt().coerceAtLeast(64)

        val diffSmall = sceneFbo != 0 &&
            abs(targetSceneW - sceneWidth) <= 3 &&
            abs(targetSceneH - sceneHeight) <= 3
        if (diffSmall) {
            isScaledFboActive = true
            return
        }

        releaseSceneFramebuffer()
        sceneWidth = targetSceneW
        sceneHeight = targetSceneH
        val (fbo, tex) = createColorFbo(sceneWidth, sceneHeight)
        sceneFbo = fbo
        sceneTex = tex
        isScaledFboActive = true
    }

    fun beginScenePass() {
        val targetFbo = if (isScaledFboActive && sceneFbo != 0) sceneFbo else 0
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, sceneWidth, sceneHeight)
        // Skip glClear(): fullscreen black_hole_scene.frag writes opaque RGBA=1.0 to 100% of pixels
    }

    fun drawFullscreenQuadFast() {
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    fun presentToScreen(surfaceWidth: Int, surfaceHeight: Int) {
        if (!isScaledFboActive || sceneFbo == 0 || sceneTex == 0) {
            return
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        val prog = blitProgram ?: return
        prog.use()

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTex)
        drawFullscreenQuadFast()

        // Hint TBDR mobile GPUs (Adreno/Mali) to discard transient scene FBO tile memory
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachment0Array, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun createFullscreenQuad() {
        val vertices = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f
        )
        val buffer = ByteBuffer
            .allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buffer.put(vertices).position(0)

        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        quadVao = vaoArr[0]
        quadVbo = vboArr[0]

        GLES30.glBindVertexArray(quadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, buffer, GLES30.GL_STATIC_DRAW)
        // Explicit location = 0 matches fullscreen_quad.vert; configured once in VAO
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun createColorFbo(width: Int, height: Int): Pair<Int, Int> {
        val texArr = IntArray(1)
        val fboArr = IntArray(1)
        GLES30.glGenTextures(1, texArr, 0)
        GLES30.glGenFramebuffers(1, fboArr, 0)

        val tex = texArr[0]
        val fbo = fboArr[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            width,
            height,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D,
            tex,
            0
        )

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return fbo to tex
    }

    private fun releaseSceneFramebuffer() {
        if (sceneFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
            sceneFbo = 0
        }
        if (sceneTex != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(sceneTex), 0)
            sceneTex = 0
        }
        isScaledFboActive = false
    }

    private fun releaseShadersAndQuad() {
        blitProgram?.release()
        blitProgram = null

        if (quadVbo != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0)
            quadVbo = 0
        }
        if (quadVao != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(quadVao), 0)
            quadVao = 0
        }
    }

    fun release() {
        releaseSceneFramebuffer()
        releaseShadersAndQuad()
        sceneWidth = 1
        sceneHeight = 1
    }
}
