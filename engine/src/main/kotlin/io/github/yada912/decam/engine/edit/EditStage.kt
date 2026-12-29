package io.github.yada912.decam.engine.edit

import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.engine.gl.EglCore
import kotlinx.coroutines.android.asCoroutineDispatcher
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** How many pixels have each brightness: 256 counts each for red, green, blue and luma. */
class Histogram(val counts: IntArray, val pixels: Int) {
    /** Share of the picture that is pure black or pure white in at least one colour. */
    val lost: Pair<Float, Float> get() = (0..2).maxOf { counts[it * 256] }.toFloat() / pixels to (0..2).maxOf { counts[it * 256 + 255] }.toFloat() / pixels
}

/** Which part of a result fills a screen of [width] by [height] when it is enlarged [zoom] times around a point of it. */
fun viewOf(geometry: EditGeometry, width: Int, height: Int, zoom: Float = 1f, x: Float = 0.5f, y: Float = 0.5f): View {
    val fit = minOf(width.toFloat() / geometry.outWidth, height.toFloat() / geometry.outHeight) * zoom
    val w = width / fit / geometry.outWidth
    val h = height / fit / geometry.outHeight
    fun place(size: Float, at: Float) = if (size >= 1) (1 - size) / 2 else (at - size / 2).coerceIn(0f, 1 - size)
    return View(place(w, x), place(h, y), w, h)
}

/** The GPU thread of an open editor, with the screen it draws on. Nothing of it exists while no editor is open. */
internal class EditStage(name: String) {
    private val thread = HandlerThread(name, android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    val handler = Handler(thread.looper)
    val dispatcher = handler.asCoroutineDispatcher()
    lateinit var egl: EglCore
        private set
    lateinit var developer: Developer
        private set
    private var window: EGLSurface? = null
    private var small: Developer.Canvas? = null
    private var waiting = false

    var screenWidth = 0
        private set
    var screenHeight = 0
        private set

    init {
        try {
            blocking {
                egl = EglCore()
                developer = Developer()
            }
        } catch (e: Throwable) {
            thread.quitSafely()
            throw e
        }
    }

    /** Returns only once the old surface is no longer in use. */
    fun setScreen(surface: Surface?, width: Int, height: Int) = blocking {
        window?.let(egl::destroy)
        window = null
        if (surface != null) {
            window = egl.createWindow(surface)
            screenWidth = width
            screenHeight = height
        }
    }

    fun onScreen(draw: () -> Unit): Boolean {
        val w = window ?: return false
        if (!egl.makeCurrent(w)) return false
        GLES30.glViewport(0, 0, screenWidth, screenHeight)
        draw()
        egl.swap(w)
        egl.makeIdleCurrent()
        return true
    }

    /** Runs [draw] once soon, however often this is called before that. A fast finger then never builds a queue. */
    fun request(draw: () -> Unit) {
        synchronized(this) {
            if (waiting) return
            waiting = true
        }
        handler.post {
            synchronized(this) { waiting = false }
            draw()
        }
    }

    fun histogram(draw: () -> Unit): Histogram {
        val canvas = small ?: Developer.Canvas(SMALL, SMALL).also { small = it }
        val data = canvas.read(draw)
        val counts = IntArray(1024)
        val rgba = ByteArray(SMALL * SMALL * 4)
        data.get(rgba)
        for (i in rgba.indices step 4) {
            val r = rgba[i].toInt() and 255
            val g = rgba[i + 1].toInt() and 255
            val b = rgba[i + 2].toInt() and 255
            counts[r]++
            counts[256 + g]++
            counts[512 + b]++
            counts[768 + (2126 * r + 7152 * g + 722 * b + 5000) / 10000]++
        }
        return Histogram(counts, SMALL * SMALL)
    }

    fun blocking(block: () -> Unit) {
        if (Thread.currentThread() === thread) return block()
        val done = CountDownLatch(1)
        var error: Throwable? = null
        val posted = handler.post {
            try {
                block()
            } catch (e: Throwable) {
                error = e
            } finally {
                done.countDown()
            }
        }
        if (!posted) return
        check(done.await(20, TimeUnit.SECONDS)) { "The editor's GPU thread does not answer" }
        error?.let { throw it }
    }

    fun release(block: () -> Unit) {
        handler.post {
            runCatching(block)
            runCatching {
                window?.let(egl::destroy)
                small?.release()
                developer.release()
                egl.release()
            }
        }
        thread.quitSafely()
    }

    private companion object {
        const val SMALL = 192
    }
}
