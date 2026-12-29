package io.github.yada912.decam.engine.capture

import android.graphics.Bitmap
import java.nio.ByteBuffer

/*
 * Doors to the C++ side. Buffers must be direct and bitmaps RGBA_8888. Every call checks its sizes
 * and returns false instead of crashing. A handle of 0 means that there was not enough memory.
 */

internal object NativePhoto {
    init {
        System.loadLibrary("decam_native")
    }

    /** Changes [bitmap] in place. [lut] may be null when only grain is wanted. */
    external fun style(bitmap: Bitmap, lut: FloatArray?, size: Int, grain: Float): Boolean

    /** [blocks] holds left, top, right, bottom and line height for each block of writing. */
    external fun clearText(bitmap: Bitmap, blocks: IntArray): Boolean
}

internal object NativeStack {
    init {
        System.loadLibrary("decam_native")
    }

    external fun create(width: Int, height: Int, brightest: Boolean): Long
    external fun add(handle: Long, rgba: ByteBuffer, stride: Int): Boolean
    external fun resolve(handle: Long, bitmap: Bitmap, gain: Float): Boolean
    external fun destroy(handle: Long)
}

internal object NativePano {
    init {
        System.loadLibrary("decam_native")
    }

    /** Draws straight into [canvas], which is as wide as the full circle and must not be used until [destroy]. */
    external fun create(canvas: Bitmap, top: Int): Long
    external fun add(handle: Long, rgba: ByteBuffer, width: Int, height: Int, stride: Int, focal: Float, matrix: FloatArray, quality: Float, report: FloatArray): Boolean
    external fun measure(first: ByteBuffer, second: ByteBuffer, width: Int, height: Int, stride: Int, focal: Float, turn: FloatArray): Float
    external fun compare(first: ByteBuffer, second: ByteBuffer, width: Int, height: Int, stride: Int, focal: Float, turns: FloatArray, scores: FloatArray): Boolean
    /** Works out all directions, the lens and the brightness together, and moves on to an empty [canvas]. Returns 0 when that fails. */
    external fun settle(handle: Long, canvas: Bitmap, top: Int): Float

    /** Draws a frame, counted in the order of [add], where [settle] put it. */
    external fun redraw(handle: Long, index: Int, frame: Bitmap): Boolean
    external fun bounds(handle: Long, out: IntArray): Boolean
    external fun read(handle: Long, bitmap: Bitmap, left: Int, top: Int, spanX: Int, spanY: Int): Boolean
    external fun destroy(handle: Long)
}
