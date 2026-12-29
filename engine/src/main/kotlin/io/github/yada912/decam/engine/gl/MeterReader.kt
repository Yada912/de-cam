package io.github.yada912.decam.engine.gl

import android.opengl.GLES30
import java.nio.ByteBuffer

/**
 * Draws a tiny picture and reads it back a few frames later. Reading at once would make the GPU and the
 * whole viewfinder wait. All calls belong to the GL thread.
 */
internal class MeterReader(private val width: Int, private val height: Int, everyMs: Long, private val onPicture: (ByteArray) -> Unit) {
    private val everyNs = everyMs * 1_000_000
    private val texture = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }
    private val frame = IntArray(1).also { GLES30.glGenFramebuffers(1, it, 0) }
    private val buffer = IntArray(1).also { GLES30.glGenBuffers(1, it, 0) }
    private var drawnNs = 0L
    private var waited = -1

    init {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture[0])
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, width, height)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture[0], 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer[0])
        GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, width * height * 4, null, GLES30.GL_STREAM_READ)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
    }

    /** Call once for every camera frame. [draw] fills the current target. */
    fun run(timestampNs: Long, draw: () -> Unit) {
        if (waited >= 0 && ++waited >= 3) deliver()
        // Another camera may count from another moment.
        if (waited >= 0 || timestampNs - drawnNs in 0 until everyNs) return
        drawnNs = timestampNs
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0])
        GLES30.glViewport(0, 0, width, height)
        draw()
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer[0])
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        waited = 0
    }

    private fun deliver() {
        waited = -1
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, buffer[0])
        val mapped = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, width * height * 4, GLES30.GL_MAP_READ_BIT) as? ByteBuffer
        val out = mapped?.let { ByteArray(width * height * 4).also(it::get) }
        if (mapped != null) GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        out?.let(onPicture)
    }

    fun release() {
        GLES30.glDeleteFramebuffers(1, frame, 0)
        GLES30.glDeleteTextures(1, texture, 0)
        GLES30.glDeleteBuffers(1, buffer, 0)
    }
}
