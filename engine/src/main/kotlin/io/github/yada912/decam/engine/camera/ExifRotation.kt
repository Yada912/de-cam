package io.github.yada912.decam.engine.camera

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
        if (orientation == 1) return jpeg
        require(jpeg.size > 2 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "Not a JPEG" }
        val exif = byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(), 0, 34, // APP1, 34 bytes including the length itself
            'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0,
            'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, // TIFF header, first directory at 8
            0, 1, // one entry
            0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, // Orientation, SHORT, count 1
            0, 0, 0, 0, // no next directory
        )
        return jpeg.copyOfRange(0, 2) + exif + jpeg.copyOfRange(2, jpeg.size)
    }
}
