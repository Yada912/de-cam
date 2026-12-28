package io.github.yada912.decam.engine.edit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ColorSpace
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.provider.MediaStore
import io.github.yada912.decam.core.edit.Develop
import io.github.yada912.decam.core.edit.PixelRect
import io.github.yada912.decam.core.edit.RawPicture
import io.github.yada912.decam.core.edit.Shot
import io.github.yada912.decam.core.edit.Upright
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Pixels in memory, on their way to the GPU: either a bitmap in sRGB, or linear light as floats. */
internal class Pixels(val rect: PixelRect, val width: Int, val height: Int, val bitmap: Bitmap? = null, val linear: FloatArray? = null) {
    /** Display brightness of each pixel, shrunk to at most [size] on the long side. */
    fun luma(size: Int, gain: Float): Triple<FloatArray, Int, Int> {
        val step = ((maxOf(width, height) + size - 1) / size).coerceAtLeast(1)
        val w = (width / step).coerceAtLeast(1)
        val h = (height / step).coerceAtLeast(1)
        val out = FloatArray(w * h)
        val row = IntArray(if (bitmap != null) width else 0)
        for (y in 0 until h) for (sy in y * step until (y + 1) * step) {
            bitmap?.getPixels(row, 0, width, 0, sy, width, 1)
            for (x in 0 until w * step) {
                out[y * w + x / step] += if (linear == null) {
                    val p = row[x]
                    0.2126f * (p shr 16 and 255) / 255f + 0.7152f * (p shr 8 and 255) / 255f + 0.0722f * (p and 255) / 255f
                } else {
                    val i = (sy * width + x) * 4
                    Develop.toDisplay(((0.2126f * linear[i] + 0.7152f * linear[i + 1] + 0.0722f * linear[i + 2]) * gain).coerceAtMost(1f))
                }
            }
        }
        for (i in out.indices) out[i] = out[i] / (step * step)
        return Triple(out, w, h)
    }

    /** Average linear light in a circle. [x], [y] and [r] are pixels here. */
    fun average(x: Float, y: Float, r: Float): FloatArray {
        val sum = FloatArray(4)
        for (py in (y - r).toInt().coerceAtLeast(0)..(y + r).toInt().coerceAtMost(height - 1)) {
            for (px in (x - r).toInt().coerceAtLeast(0)..(x + r).toInt().coerceAtMost(width - 1)) {
                val d = kotlin.math.hypot(px + 0.5f - x, py + 0.5f - y)
                if (d > r || d < r * 0.6f) continue
                if (linear != null) for (c in 0..2) sum[c] += linear[(py * width + px) * 4 + c]
                else bitmap!!.getPixel(px, py).let { p -> for (c in 0..2) sum[c] += Develop.toLinear((p shr (16 - 8 * c) and 255) / 255f) }
                sum[3]++
            }
        }
        return FloatArray(3) { if (sum[3] == 0f) 0f else sum[it] / sum[3] }
    }
}

/** A picture on disk that can be read in parts, so a 50 megapixel photo never has to fit in memory twice. */
internal interface PhotoSource : Closeable {
    /** Size as stored, before it is turned upright. */
    val width: Int
    val height: Int
    val upright: Upright

    /** [step] is 1 or an even number. The JPEG side only knows powers of two and rounds down. */
    fun load(rect: PixelRect, step: Int): Pixels
}

internal class JpegSource(context: Context, uri: Uri) : PhotoSource {
    // The file stays open as long as the decoder does.
    private val file = context.contentResolver.openFileDescriptor(uri, "r") ?: throw java.io.IOException("The photo could not be opened")
    private val decoder: BitmapRegionDecoder
    override val upright: Upright
    val shot: Shot

    init {
        try {
            @Suppress("DEPRECATION") // The replacement needs Android 12.
            decoder = BitmapRegionDecoder.newInstance(file.fileDescriptor, false) ?: throw java.io.IOException("The photo could not be read")
            val exif = context.contentResolver.openInputStream(uri).use { it?.let(::ExifInterface) }
            upright = Upright(exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)?.takeIf { it in 1..8 } ?: 1)
            shot = Shot(
                iso = exif?.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0)?.takeIf { it > 0 },
                exposureSeconds = exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)?.takeIf { it > 0 },
                aperture = exif?.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)?.takeIf { it > 0 },
            )
        } catch (e: Throwable) {
            file.close()
            throw e
        }
    }

    override val width = decoder.width
    override val height = decoder.height

    @Synchronized
    override fun load(rect: PixelRect, step: Int): Pixels {
        val options = BitmapFactory.Options().apply {
            inSampleSize = Integer.highestOneBit(step.coerceAtLeast(1))
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val bitmap = decoder.decodeRegion(Rect(rect.left, rect.top, rect.right, rect.bottom), options) ?: throw java.io.IOException("Part of the photo could not be read")
        return Pixels(rect, bitmap.width, bitmap.height, bitmap = bitmap)
    }

    @Synchronized
    override fun close() {
        decoder.recycle()
        file.close()
    }
}

internal class DngSource(context: Context, uri: Uri) : PhotoSource {
    private val file = context.contentResolver.openFileDescriptor(uri, "r") ?: throw java.io.IOException("The raw file could not be opened")
    private val workers = Executors.newFixedThreadPool(WORKERS)
    val picture: RawPicture = try {
        // Mapped and not read, so only the parts that are looked at take up memory.
        FileInputStream(file.fileDescriptor).channel.let { RawPicture.open(it.map(FileChannel.MapMode.READ_ONLY, 0, it.size())) }
    } catch (e: Throwable) {
        workers.shutdown()
        file.close()
        throw e
    }

    override val width = picture.width
    override val height = picture.height
    override val upright = Upright(picture.orientation)

    override fun load(rect: PixelRect, step: Int): Pixels {
        val s = if (step <= 1) 1 else step / 2 * 2
        val w = RawPicture.size(rect.width, s)
        val h = RawPicture.size(rect.height, s)
        val out = FloatArray(w * h * 4)
        workers.invokeAll((0 until WORKERS).map { i -> Callable { picture.read(rect, s, out, h * i / WORKERS until h * (i + 1) / WORKERS) } }).forEach { it.get() }
        return Pixels(rect, w, h, linear = out)
    }

    override fun close() {
        workers.shutdown()
        file.close()
    }

    companion object {
        private const val WORKERS = 4

        /** The raw file that was saved with [photo], or null. Only files of this app are looked at. */
        fun besides(context: Context, photo: Uri): Uri? {
            if (photo.scheme == "file") {
                val f = File(photo.path!!)
                return File(f.parentFile, f.nameWithoutExtension + ".dng").takeIf { it.isFile }?.let(Uri::fromFile)
            }
            val name = nameOf(context, photo)?.substringBeforeLast('.') ?: return null
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            return context.contentResolver.query(
                collection, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf("$name.dng"), null,
            )?.use { if (it.moveToFirst()) android.content.ContentUris.withAppendedId(collection, it.getLong(0)) else null }
        }

        fun nameOf(context: Context, uri: Uri): String? = if (uri.scheme == "file") uri.lastPathSegment else {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }
    }
}
