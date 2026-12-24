package io.github.yada912.decam.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.ImageReader
import android.view.Surface
import io.github.yada912.decam.engine.gl.RenderEngine
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A RenderEngine fed by drawn pictures instead of a camera, with its viewfinder read back. */
internal class Bench(val width: Int = 256, val height: Int = 256, outWidth: Int = width, outHeight: Int = height, rotation: Int = 0) {
    val errors = LinkedBlockingQueue<Throwable>()
    val render = RenderEngine().also { it.onError = errors::add }
    val input: Surface = render.prepareInput(width, height, 0)
    private val frames = LinkedBlockingQueue<Bitmap>()
    private val thread = android.os.HandlerThread("bench").apply { start() }
    private val output = ImageReader.newInstance(outWidth, outHeight, PixelFormat.RGBA_8888, 3).apply {
        setOnImageAvailableListener({ r ->
            r.acquireNextImage()?.use { image ->
                val plane = image.planes[0]
                val wide = Bitmap.createBitmap(plane.rowStride / 4, image.height, Bitmap.Config.ARGB_8888)
                wide.copyPixelsFromBuffer(plane.buffer)
                frames.add(Bitmap.createBitmap(wide, 0, 0, image.width, image.height))
            }
        }, android.os.Handler(thread.looper))
    }

    init {
        render.setPreview(output.surface, rotation)
    }

    fun draw(block: (Canvas) -> Unit): Bitmap {
        frames.clear()
        val canvas = input.lockCanvas(null)
        canvas.drawColor(Color.BLACK)
        block(canvas)
        input.unlockCanvasAndPost(canvas)
        val result = frames.poll(5, TimeUnit.SECONDS)
        errors.poll()?.let { throw AssertionError("GL error", it) }
        return checkNotNull(result) { "No frame came out" }
    }

    fun close() {
        render.release()
        output.close()
        thread.quitSafely()
    }
}

internal object Ean13 {
    private val L = listOf("0001101", "0011001", "0010011", "0111101", "0100011", "0110001", "0101111", "0111011", "0110111", "0001011")
    private val PARITY = listOf("LLLLLL", "LLGLGG", "LLGGLG", "LLGGGL", "LGLLGG", "LGGLLG", "LGGGLL", "LGLGLG", "LGLGGL", "LGGLGL")

    /** Bars as a string of 95 ones and zeros. */
    fun modules(code: String): String = buildString {
        append("101")
        PARITY[code[0] - '0'].forEachIndexed { i, p ->
            val l = L[code[i + 1] - '0']
            append(if (p == 'L') l else l.map { if (it == '0') '1' else '0' }.joinToString("").reversed())
        }
        append("01010")
        for (i in 7..12) append(L[code[i] - '0'].map { if (it == '0') '1' else '0' }.joinToString(""))
        append("101")
    }
}
