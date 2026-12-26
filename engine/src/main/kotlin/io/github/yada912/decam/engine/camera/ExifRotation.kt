package io.github.yada912.decam.engine.camera

import io.github.yada912.decam.core.image.JpegTags

/** Adds a minimal EXIF block holding only the orientation, for JPEGs the app compresses itself. */
internal object ExifRotation {
    fun tag(rotation: Int): Int = when (rotation) {
        90 -> 6
        180 -> 3
        270 -> 8
        else -> 1
    }

    fun apply(jpeg: ByteArray, rotation: Int): ByteArray {
        val orientation = tag(rotation)
        return if (orientation == 1) jpeg else JpegTags.insert(jpeg, JpegTags.orientation(orientation))
    }
}
