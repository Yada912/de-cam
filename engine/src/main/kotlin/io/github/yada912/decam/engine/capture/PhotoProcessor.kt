package io.github.yada912.decam.engine.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.yada912.decam.core.auto.AutoLook
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.style.PhotoStyle
import java.io.ByteArrayOutputStream

/** What to do to a photo after the camera is finished with it. [aspect] is long side over short side, or null for the full sensor. */
data class PhotoEdit(
    val style: PhotoStyle = PhotoStyle(),
    val aspect: Float? = null,
    val quality: Int = 95,
    /** Makes writing in the picture easier to read. */
    val clearText: Boolean = false,
    /** What the automatic mode corrects. The engine fills this in at the moment of the photo. */
    val look: AutoLook = AutoLook(),
) {
    val changesNothing: Boolean get() = style.isNeutral && aspect == null && !clearText && look.changesNothing
}

/** A block of writing in a picture, in its pixels, with the height of one of its lines. */
data class TextBlock(val left: Int, val top: Int, val right: Int, val bottom: Int, val lineHeight: Int)

internal object PhotoProcessor {
    /** Throws when the picture cannot be edited, so that the caller can keep the untouched one. */
    fun edit(jpeg: ByteArray, edit: PhotoEdit, findText: (Bitmap) -> List<TextBlock> = { emptyList() }): ByteArray {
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
            if (edit.clearText) clearText(picture, findText(picture))
            style(picture, edit.style, edit.look)
            encode(picture, edit.quality, exif)
        } finally {
            picture.recycle()
        }
    }

    /** Only touches the blocks and fades out around them. */
    fun clearText(bitmap: Bitmap, blocks: List<TextBlock>) {
        if (blocks.isEmpty()) return
        val flat = blocks.flatMap { listOf(it.left, it.top, it.right, it.bottom, it.lineHeight) }.toIntArray()
        check(NativePhoto.clearText(bitmap, flat)) { "The writing could not be made clearer" }
    }

    fun style(bitmap: Bitmap, style: PhotoStyle, look: AutoLook = AutoLook()) {
        if (style.isNeutral && look.changesNothing) return
        val lut = if (look.changesNothing) style.toLut() else CubeLut.generate(33, "auto") { r, g, b ->
            val (r2, g2, b2) = look.apply(r, g, b)
            if (style.changesColor) style.apply(r2, g2, b2) else Triple(r2, g2, b2)
        }
        check(NativePhoto.style(bitmap, lut?.data, lut?.size ?: 0, style.grain * style.intensity)) { "The style could not be applied" }
    }

    fun encode(bitmap: Bitmap, quality: Int, vararg tags: ByteArray?): ByteArray {
        val out = ByteArrayOutputStream(bitmap.width * bitmap.height / 3)
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) { "The picture could not be compressed" }
        return JpegTags.insert(out.toByteArray(), *tags)
    }
}
