package io.github.yada912.decam.engine.capture

import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import io.github.yada912.decam.engine.gl.RenderEngine
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hands upright RGBA frames to the CPU, one at a time. A new frame is drawn only after the last one
 * was dealt with, so a slow phone gets fewer frames and never a queue.
 */
internal class FrameTap(
    private val render: RenderEngine,
    width: Int,
    height: Int,
    private val wants: (timestampNs: Long) -> Boolean,
    private val onFrame: (Image) -> Unit,
) {
    private val thread = HandlerThread("decam-tap").apply { start() }
    private val handler = Handler(thread.looper)
    private val busy = AtomicBoolean(false)
    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)

    init {
        reader.setOnImageAvailableListener({ r ->
            try {
                r.acquireNextImage()?.use(onFrame)
            } finally {
                busy.set(false)
            }
        }, handler)
        render.setTap(reader.surface, width, height) { ns -> !busy.get() && wants(ns) && busy.compareAndSet(false, true) }
    }

    /** Runs [last] after the final frame and returns when it is done. No frame is handled afterwards. */
    fun close(last: () -> Unit) {
        render.setTap(null)
        val done = java.util.concurrent.CountDownLatch(1)
        handler.post {
            try {
                last()
            } finally {
                reader.close()
                done.countDown()
            }
        }
        done.await()
        thread.quitSafely()
    }
}
