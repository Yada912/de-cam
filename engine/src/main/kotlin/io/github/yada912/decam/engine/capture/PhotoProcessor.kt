package io.github.yada912.decam.engine.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.style.PhotoStyle
import java.io.ByteArrayOutputStream

/** What to do to a photo after the camera is finished with it. [aspect] is long side over short side, or null for the full sensor. */
data class PhotoEdit(val style: PhotoStyle = PhotoStyle(), val aspect: Float? = null, val quality: Int = 95) {
    val changesNothing: Boolean get() = style.isNeutral && aspect == null
}

internal object PhotoProcessor {
    /** Throws when the picture cannot be edited, so that the caller can keep the untouched one. */
    fun edit(jpeg: ByteArray, edit: PhotoEdit): ByteArray {
        val full = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inMutable = true })
            ?: error("The photo could not be decoded")
        var picture = full
        edit.aspect?.let { wanted ->
            val portrait = full.height > full.width
            val r = FrameGeometry.guide(full.width.toFloat(), full.height.toFloat(), if (portrait) 1 / wanted else wanted)
            // JPEG stores colour in blocks of two pixels, so even edges keep it sharp.
            val left = r.left.toInt() and 1.inv()
            val top = r.top.toInt() and 1.inv()
            picture = Bitmap.createBitmap(full, left, top, (r.width.toInt() and 1.inv()).coerceAtMost(full.width - left), (r.height.toInt() and 1.inv()).coerceAtMost(full.height - top))
            if (picture !== full) full.recycle()
        }
        val exif = JpegTags.exif(jpeg)?.let(JpegTags::withoutThumbnail)
        return try {
            style(picture, edit.style)
            encode(picture, edit.quality, exif)
        } finally {
            picture.recycle()
        }
    }

    fun style(bitmap: Bitmap, style: PhotoStyle) {
        if (style.isNeutral) return
        val lut = style.toLut()
        check(NativePhoto.style(bitmap, lut?.data, lut?.size ?: 0, style.grain * style.intensity)) { "The style could not be applied" }
    }

    fun encode(bitmap: Bitmap, quality: Int, vararg tags: ByteArray?): ByteArray {
        val out = ByteArrayOutputStream(bitmap.width * bitmap.height / 3)
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "The picture could not be compressed" }
        return JpegTags.insert(out.toByteArray(), *tags)
    }
}
