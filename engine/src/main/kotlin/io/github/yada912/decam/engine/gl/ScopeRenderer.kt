package io.github.yada912.decam.engine.gl

import android.opengl.GLES30
import android.opengl.GLES31

/** Histogram and RGB parade, computed and drawn without the pixels ever leaving the GPU. */
internal class ScopeRenderer {
    private val clear = GlProgram.compute(Shaders.SCOPE_CLEAR)
    private val count = GlProgram.compute(Shaders.SCOPE_COUNT)
    private val resolve = GlProgram.compute(Shaders.SCOPE_RESOLVE)
    private val draw = GlProgram.render(Shaders.VERTEX, Shaders.SCOPE_DRAW)
    private val sceneTexture = texture(SCENE_WIDTH, SCENE_HEIGHT)
    private val scopeTexture = texture(Shaders.SCOPE_WIDTH, Shaders.SCOPE_HEIGHT)
    private val framebuffer = IntArray(1).also { GLES30.glGenFramebuffers(1, it, 0) }[0]
    private val bins = IntArray(1).also { GLES30.glGenBuffers(1, it, 0) }[0]

    init {
        GLES30.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, bins)
        GLES30.glBufferData(GLES31.GL_SHADER_STORAGE_BUFFER, Shaders.BIN_COUNT * 4, null, GLES30.GL_DYNAMIC_COPY)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneTexture, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /** [drawScene] draws the recorded picture into the small target this binds first. */
    fun update(parade: Boolean, drawScene: () -> Unit) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, SCENE_WIDTH, SCENE_HEIGHT)
        drawScene()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        val mode = if (parade) 1 else 0
        GLES30.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, bins)
        clear.use()
        GLES31.glDispatchCompute((Shaders.BIN_COUNT + 63) / 64, 1, 1)
        GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)
        count.use()
        GLES30.glUniform1i(count.uniform("uParade"), mode)
        GLES30.glUniform1i(count.uniform("uScene"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTexture)
        GLES31.glDispatchCompute((SCENE_WIDTH + 7) / 8, (SCENE_HEIGHT + 7) / 8, 1)
        GLES31.glMemoryBarrier(GLES31.GL_SHADER_STORAGE_BARRIER_BIT)
        resolve.use()
        GLES30.glUniform1i(resolve.uniform("uParade"), mode)
        GLES30.glUniform1f(resolve.uniform("uPixels"), (SCENE_WIDTH * SCENE_HEIGHT).toFloat())
        GLES31.glBindImageTexture(0, scopeTexture, 0, false, 0, GLES31.GL_WRITE_ONLY, GLES30.GL_RGBA8)
        GLES31.glDispatchCompute((Shaders.SCOPE_WIDTH + 7) / 8, (Shaders.SCOPE_HEIGHT + 7) / 8, 1)
        GLES31.glMemoryBarrier(GLES31.GL_TEXTURE_FETCH_BARRIER_BIT)
    }

    /** Draws the latest scope into the current viewport. */
    fun drawInto(x: Int, y: Int, width: Int, height: Int) {
        GLES30.glViewport(x, y, width, height)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        draw.use()
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, scopeTexture)
        GLES30.glUniform1i(draw.uniform("uScope"), 0)
        GLES30.glUniformMatrix4fv(draw.uniform("uUvMatrix"), 1, false, IDENTITY, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /** For tests only. Stalls the GPU. */
    fun readBins(): IntArray {
        val out = IntArray(Shaders.BIN_COUNT)
        GLES31.glMemoryBarrier(GLES31.GL_BUFFER_UPDATE_BARRIER_BIT)
        GLES30.glBindBuffer(GLES31.GL_SHADER_STORAGE_BUFFER, bins)
        val mapped = GLES30.glMapBufferRange(GLES31.GL_SHADER_STORAGE_BUFFER, 0, out.size * 4, GLES30.GL_MAP_READ_BIT) as java.nio.ByteBuffer
        mapped.order(java.nio.ByteOrder.nativeOrder()).asIntBuffer().get(out)
        GLES30.glUnmapBuffer(GLES31.GL_SHADER_STORAGE_BUFFER)
        return out
    }

    fun release() {
        listOf(clear, count, resolve, draw).forEach { it.release() }
        GLES30.glDeleteTextures(2, intArrayOf(sceneTexture, scopeTexture), 0)
        GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(bins), 0)
    }

    private fun texture(width: Int, height: Int): Int {
        val id = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, width, height)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return id
    }

    companion object {
        const val SCENE_WIDTH = 256
        const val SCENE_HEIGHT = 256
        private val IDENTITY = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }
    }
}
