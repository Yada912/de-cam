package io.github.yada912.decam.engine.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.library.ExportFormat
import io.github.yada912.decam.core.library.ExportSpec
import io.github.yada912.decam.core.library.LibraryItem
import io.github.yada912.decam.engine.record.MediaStoreOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Writes smaller copies and other formats. The photo itself is only read. */
class Exporter(context: Context) {
    private val context = context.applicationContext

    class Result(val uri: Uri, val bytes: Long)

    /** Into the gallery, beside the photo. */
    suspend fun save(item: LibraryItem, spec: ExportSpec): Result = withContext(Dispatchers.IO) {
        val data = encode(item, spec)
        val uri = MediaStoreOutput(context).save(spec.name(item.name), spec.format.mime!!, data) ?: throw IOException("The gallery did not take the photo")
        Result(uri, data.size.toLong())
    }

    /** Into a place that the user chose in Android's own dialog, which also lists Google Drive and memory cards. */
    suspend fun write(item: LibraryItem, spec: ExportSpec, target: Uri): Long = withContext(Dispatchers.IO) {
        try {
            (context.contentResolver.openOutputStream(target, "w") ?: throw IOException("This place does not take files")).use { write(item, spec, it) }
        } catch (e: Exception) {
            // An empty file with the photo's name would look like a copy.
            runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, target) }
            throw e
        }
    }

    /** Into a private folder, to hand to another app. Older ones are cleared first. */
    suspend fun toShare(items: List<LibraryItem>, spec: ExportSpec, progress: (Int) -> Unit = {}): List<File> = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        items.mapIndexed { i, item ->
            // Two photos from different folders can have the same name.
            File(File(folder, "$i").apply { mkdirs() }, spec.name(item.name).replace('/', '_')).also { f ->
                f.outputStream().use { write(item, spec, it) }
                progress(i + 1)
            }
        }
    }

    private fun write(item: LibraryItem, spec: ExportSpec, out: OutputStream): Long {
        if (!spec.copiesFile) return encode(item, spec).also(out::write).size.toLong()
        return (context.contentResolver.openInputStream(Uri.parse(item.uri)) ?: throw IOException("The file could not be opened")).use { it.copyTo(out, 256 * 1024) }
    }

    internal fun encode(item: LibraryItem, spec: ExportSpec): ByteArray {
        require(!item.isVideo) { "Only photos can be made smaller" }
        val uri = Uri.parse(item.uri)
        try {
            var whole = true
            var picture = PictureLoader.load(context, uri) { w, h -> spec.size(w, h).also { whole = it == w to h } }
            try {
                if (spec.format == ExportFormat.JPEG && picture.hasAlpha()) {
                    // JPEG has no see-through parts, and they would turn black.
                    val paper = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
                    Canvas(paper).apply { drawColor(Color.WHITE); drawBitmap(picture, 0f, 0f, null) }
                    picture.recycle()
                    picture = paper
                }
                val out = ByteArrayOutputStream(picture.width * picture.height / 4)
                if (!picture.compress(compression(spec.format), spec.quality, out)) throw IOException("The photo could not be compressed")
                val file = out.toByteArray()
                if (spec.format != ExportFormat.JPEG || item.mime != "image/jpeg") return file
                val before = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return file
                val exif = if (spec.keepDetails) JpegTags.exif(before)?.let(JpegTags::withoutThumbnail)?.let(JpegTags::upright)?.let { JpegTags.zoned(it) } else null
                // The tags of a photo sphere give its size in pixels, so they are only true for all of them.
                val sphere = if (whole) JpegTags.xmp(before)?.takeIf { String(it).contains("GPano:") } else null
                return JpegTags.insert(file, exif, sphere)
            } finally {
                picture.recycle()
            }
        } catch (e: OutOfMemoryError) {
            throw IOException("This photo is too large for the free memory. Choose a smaller size")
        }
    }

    private fun compression(format: ExportFormat) = when (format) {
        ExportFormat.PNG -> Bitmap.CompressFormat.PNG
        ExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        else -> Bitmap.CompressFormat.JPEG
    }
}
