package io.github.yada912.decam.engine.vision

import java.nio.ByteBuffer

/** All buffers must be direct. Every call checks its sizes and reports failure instead of crashing. */
internal object NativeFrameStats {
    init {
        System.loadLibrary("decam_native")
    }

    /** Edge energy of the centre of a luma image, or -1 when the arguments do not fit the buffer. */
    external fun sharpness(luma: ByteBuffer, width: Int, height: Int, stride: Int): Double

    external fun compact(src: ByteBuffer, srcStride: Int, dst: ByteBuffer, rowBytes: Int, rows: Int): Boolean

    external fun yuvToNv21(
        y: ByteBuffer, yStride: Int, u: ByteBuffer, v: ByteBuffer, uvStride: Int, uvPixelStride: Int,
        width: Int, height: Int, out: ByteArray,
    ): Boolean
}
