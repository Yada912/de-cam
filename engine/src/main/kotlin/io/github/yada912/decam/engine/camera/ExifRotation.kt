package io.github.yada912.decam.engine.camera

import android.media.ExifInterface
import io.github.yada912.decam.core.image.JpegTags

/** Adds a minimal EXIF block holding only the orientation, for JPEGs the app compresses itself. */
internal object ExifRotation {
    fun tag(rotation: Int): Int = when (rotation) {
        90 -> 6
        180 -> 3
        270 -> 8
        else -> 1
    }

    /** Degrees clockwise to upright, by the tag in the file. Some phones turn the picture instead of noting it. */
    fun read(jpeg: ByteArray): Int = when (ExifInterface(jpeg.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
        6 -> 90
        3 -> 180
        8 -> 270
        else -> 0
    }

    fun apply(jpeg: ByteArray, rotation: Int): ByteArray {
        val orientation = tag(rotation)
        return if (orientation == 1) jpeg else JpegTags.insert(jpeg, JpegTags.orientation(orientation))
    }
}
