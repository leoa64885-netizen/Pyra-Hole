package com.example.graphics

import android.content.Context
import android.opengl.GLES30
import android.util.Log

/**
 * Compiles, links, caches uniform/attribute locations, and provides zero-allocation
 * direct location uniform setters for OpenGL ES 3.0 GLSL shader programs.
 */
class BlackHoleShaderProgram private constructor(
    val programId: Int,
    private val name: String
) {
    private val uniformCache = HashMap<String, Int>(32)
    private val attribCache = HashMap<String, Int>(8)

    fun use() {
        if (programId != 0) {
            GLES30.glUseProgram(programId)
        }
    }

    fun getUniformLocation(uniformName: String): Int {
        return uniformCache.getOrPut(uniformName) {
            GLES30.glGetUniformLocation(programId, uniformName)
        }
    }

    fun resolveUniform(uniformName: String): Int = getUniformLocation(uniformName)

    fun getAttribLocation(attribName: String): Int {
        return attribCache.getOrPut(attribName) {
            GLES30.glGetAttribLocation(programId, attribName)
        }
    }

    fun setFloat(uniformName: String, value: Float) {
        setFloatLoc(getUniformLocation(uniformName), value)
    }

    fun setInt(uniformName: String, value: Int) {
        setIntLoc(getUniformLocation(uniformName), value)
    }

    fun setVec2(uniformName: String, x: Float, y: Float) {
        setVec2Loc(getUniformLocation(uniformName), x, y)
    }

    fun setVec3(uniformName: String, x: Float, y: Float, z: Float) {
        setVec3Loc(getUniformLocation(uniformName), x, y, z)
    }

    fun setFloatLoc(loc: Int, value: Float) {
        if (loc >= 0) GLES30.glUniform1f(loc, value)
    }

    fun setIntLoc(loc: Int, value: Int) {
        if (loc >= 0) GLES30.glUniform1i(loc, value)
    }

    fun setVec2Loc(loc: Int, x: Float, y: Float) {
        if (loc >= 0) GLES30.glUniform2f(loc, x, y)
    }

    fun setVec3Loc(loc: Int, x: Float, y: Float, z: Float) {
        if (loc >= 0) GLES30.glUniform3f(loc, x, y, z)
    }

    fun release() {
        if (programId != 0) {
            GLES30.glDeleteProgram(programId)
        }
        uniformCache.clear()
        attribCache.clear()
    }

    companion object {
        private const val TAG = "BlackHoleShaderProgram"

        fun fromAssets(
            context: Context,
            vertexAssetPath: String,
            fragmentAssetPath: String,
            debugName: String
        ): BlackHoleShaderProgram {
            val vertSrc = context.assets.open(vertexAssetPath).bufferedReader().use { it.readText() }
            val fragSrc = context.assets.open(fragmentAssetPath).bufferedReader().use { it.readText() }
            return fromSource(vertSrc, fragSrc, debugName)
        }

        fun fromSource(
            vertexSource: String,
            fragmentSource: String,
            debugName: String
        ): BlackHoleShaderProgram {
            val vertShader = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource, "$debugName.vert")
            val fragShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource, "$debugName.frag")

            val program = GLES30.glCreateProgram()
            if (program == 0) {
                GLES30.glDeleteShader(vertShader)
                GLES30.glDeleteShader(fragShader)
                throw IllegalStateException("glCreateProgram failed for $debugName")
            }

            GLES30.glAttachShader(program, vertShader)
            GLES30.glAttachShader(program, fragShader)
            GLES30.glLinkProgram(program)

            val linkStatus = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] == GLES30.GL_FALSE) {
                val infoLog = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                GLES30.glDeleteShader(vertShader)
                GLES30.glDeleteShader(fragShader)
                Log.e(TAG, "Program link failed ($debugName): $infoLog")
                throw IllegalStateException("Program link failed ($debugName): $infoLog")
            }

            GLES30.glDetachShader(program, vertShader)
            GLES30.glDetachShader(program, fragShader)
            GLES30.glDeleteShader(vertShader)
            GLES30.glDeleteShader(fragShader)

            return BlackHoleShaderProgram(program, debugName)
        }

        private fun compileShader(type: Int, source: String, label: String): Int {
            val shader = GLES30.glCreateShader(type)
            if (shader == 0) {
                throw IllegalStateException("glCreateShader failed for $label")
            }
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)

            val compiled = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == GLES30.GL_FALSE) {
                val infoLog = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                Log.e(TAG, "Shader compile failed ($label): $infoLog")
                throw IllegalStateException("Shader compile failed ($label): $infoLog")
            }
            return shader
        }
    }
}
