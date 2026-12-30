package io.github.yada912.decam.engine.library

import android.Manifest
import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.webkit.MimeTypeMap
import io.github.yada912.decam.core.library.Library
import io.github.yada912.decam.core.library.LibraryItem
import io.github.yada912.decam.core.library.Mark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** How much of the phone's photos the app may see. Its own are always there. */
enum class Access { OWN, CHOSEN, ALL }

/** What happened to files that should go. [ask] is Android's own question, to be started by the screen. */
class Removal(val removed: Int, val ask: PendingIntent? = null)

/** Reads the photos and videos on the phone, with what the user wrote about them. */
class MediaLibrary(context: Context) {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver
    private val store get() = LibraryStore.get(context)

    val access: Access
        get() = when {
            Build.VERSION.SDK_INT < 29 -> Access.OWN
            Build.VERSION.SDK_INT < 33 -> if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) Access.ALL else Access.OWN
            granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO) -> Access.ALL
            Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.CHOSEN
            else -> Access.OWN
        }

    /** What to ask for to see every photo. Empty before Android 10, where the app only shows its own. */
    val permissions: Array<String>
        get() = when {
            Build.VERSION.SDK_INT < 29 -> emptyArray()
            Build.VERSION.SDK_INT < 33 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            Build.VERSION.SDK_INT < 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            else -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        }

    private fun granted(name: String) = context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    suspend fun items(): List<LibraryItem> = withContext(Dispatchers.IO) { Library.arrange(if (Build.VERSION.SDK_INT >= 29) shared() else files()) }

    suspend fun marks(): Map<String, Mark> = withContext(Dispatchers.IO) { store.marks() }
    suspend fun mark(marks: Map<String, Mark>) = withContext(Dispatchers.IO) { store.write(marks) }

    /** Calls [changed] on the main thread when a photo appears or goes, until the result is called. */
    fun watch(changed: () -> Unit): () -> Unit {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = changed()
        }
        resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        return { resolver.unregisterContentObserver(observer) }
    }

    @androidx.annotation.RequiresApi(29)
    private fun shared(): List<LibraryItem> {
        val columns = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.VOLUME_NAME, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.ORIENTATION, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        )
        val image = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
        val video = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
        val out = ArrayList<LibraryItem>()
        resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, "${columns[2]} IN ($image, $video)", null, null)?.use { r ->
            while (r.moveToNext()) {
                // The same address that saving gave, because edits and marks are kept under it.
                val volume = r.getString(1) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
                val isVideo = r.getInt(2) == video
                val table = if (isVideo) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)
                val turned = r.getInt(9) % 180 != 0
                val w = r.getInt(7)
                val h = r.getInt(8)
                out += LibraryItem(
                    ContentUris.withAppendedId(table, r.getLong(0)).toString(), r.getString(3).orEmpty(), r.getString(4) ?: if (isVideo) "video/*" else "image/*",
                    r.getLong(5).takeIf { it > 0 } ?: (r.getLong(6) * 1000), if (turned) h else w, if (turned) w else h, r.getLong(10), r.getLong(11),
                    r.getString(12).orEmpty(), r.getString(13) == context.packageName,
                )
            }
        }
        return out
    }

    /** Before Android 10 photos are plain files in the app's own folder. */
    private fun files(): List<LibraryItem> = listOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES)
        .flatMap { context.getExternalFilesDir(it)?.listFiles()?.toList().orEmpty() }.filter { it.isFile }.mapNotNull { f ->
            val mime = if (f.extension.equals("dng", true)) "image/x-adobe-dng" else MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: return@mapNotNull null
            val size = if (mime.startsWith("image/")) BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(f.path, it) } else null
            LibraryItem(Uri.fromFile(f).toString(), f.name, mime, f.lastModified(), size?.outWidth?.coerceAtLeast(0) ?: 0, size?.outHeight?.coerceAtLeast(0) ?: 0, f.length(), folder = "de-cam")
        }

    /** A small square-ish picture for the grid, or null when the file cannot be shown. */
    suspend fun thumbnail(item: LibraryItem, side: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(item.uri)
            when {
                Build.VERSION.SDK_INT >= 29 -> resolver.loadThumbnail(uri, Size(side, side), null)
                item.isVideo -> @Suppress("DEPRECATION") ThumbnailUtils.createVideoThumbnail(uri.path!!, MediaStore.Images.Thumbnails.MINI_KIND)
                else -> PictureLoader.load(context, uri, side)
            }
        }.getOrNull()
    }

    /** The picture, upright, with at most [side] pixels on its long edge. For a video it is the first frame. */
    suspend fun picture(item: LibraryItem, side: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (!item.isVideo) PictureLoader.load(context, Uri.parse(item.uri), side)
            else MediaMetadataRetriever().let { m ->
                try {
                    m.setDataSource(context, Uri.parse(item.uri))
                    if (Build.VERSION.SDK_INT >= 27) m.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side) else m.getFrameAtTime(0)
                } finally {
                    m.release()
                }
            }
        }.getOrNull()
    }

    /** What the camera wrote into the file, in words. */
    suspend fun details(item: LibraryItem): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        if (item.isVideo) return@withContext emptyList()
        runCatching {
            val e = resolver.openInputStream(Uri.parse(item.uri))!!.use(::ExifInterface)
            buildList {
                listOfNotNull(e.getAttribute(ExifInterface.TAG_MAKE), e.getAttribute(ExifInterface.TAG_MODEL)).joinToString(" ").trim().ifEmpty { null }?.let { add("Camera" to it) }
                e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0).takeIf { it > 0 }?.let { add("Shutter" to if (it < 0.4) "1/${(1 / it).roundToInt()} s" else "${(it * 10).roundToInt() / 10.0} s") }
                e.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0).takeIf { it > 0 }?.let { add("ISO" to "$it") }
                e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { add("Aperture" to "f/${(it * 10).roundToInt() / 10.0}") }
                e.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }?.let { add("Focal length" to "${(it * 10).roundToInt() / 10.0} mm") }
            }
        }.getOrDefault(emptyList())
    }

    /** Where copies of [item] have arrived. */
    suspend fun copies(item: LibraryItem): List<String> = withContext(Dispatchers.IO) { store.places(item.uri).mapNotNull(Copies::label) }

    /**
     * Moves files to Android's trash, where they can be brought back for 30 days. Android asks the user first.
     * Before Android 11 there is no trash, and the files are deleted, so the screen has to ask.
     */
    suspend fun remove(items: List<LibraryItem>): Removal = withContext(Dispatchers.IO) {
        val uris = items.flatMap { listOfNotNull(it.uri, it.raw) }.map(Uri::parse)
        if (Build.VERSION.SDK_INT >= 30) return@withContext Removal(0, MediaStore.createTrashRequest(resolver, uris.take(MOST_AT_ONCE), true))
        var removed = 0
        for (uri in uris) try {
            if (uri.scheme == "file") { if (File(uri.path!!).delete()) removed++ } else removed += resolver.delete(uri, null, null)
        } catch (e: SecurityException) {
            // Android 10 asks about each file that another app made.
            if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) return@withContext Removal(removed, e.userAction.actionIntent)
            throw e
        }
        Removal(removed)
    }

    companion object {
        /** Android refuses longer lists. */
        const val MOST_AT_ONCE = 2000
        val hasTrash get() = Build.VERSION.SDK_INT >= 30
    }
}

/** Decodes any picture that Android can read, upright and in sRGB, without loading more than is needed. */
internal object PictureLoader {
    fun load(context: Context, uri: Uri, side: Int): Bitmap = load(context, uri) { w, h ->
        val long = maxOf(w, h)
        if (long <= side) w to h else (w.toLong() * side / long).toInt().coerceAtLeast(1) to (h.toLong() * side / long).toInt().coerceAtLeast(1)
    }

    /** [size] gets the upright size of the file and answers with the size wanted, which must not be larger. */
    fun load(context: Context, uri: Uri, size: (Int, Int) -> Pair<Int, Int>): Bitmap =
        if (Build.VERSION.SDK_INT >= 28) decode(context, uri, size) else older(context, uri, size)

    @androidx.annotation.RequiresApi(28)
    private fun decode(context: Context, uri: Uri, size: (Int, Int) -> Pair<Int, Int>): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val (w, h) = size(info.size.width, info.size.height)
            decoder.setTargetSize(w, h)
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            // In ordinary memory, so that it can be compressed again and drawn at any time.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private fun older(context: Context, uri: Uri, size: (Int, Int) -> Pair<Int, Int>): Bitmap {
        fun open() = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("The photo could not be opened")
        val turn = runCatching { open().use(::ExifInterface).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val sideways = turn in 5..8
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) throw java.io.IOException("The photo could not be read")
        val (w, h) = if (sideways) size(bounds.outHeight, bounds.outWidth) else size(bounds.outWidth, bounds.outHeight)
        var step = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (step * 2) >= maxOf(w, h)) step *= 2
        val read = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = step }) } ?: throw java.io.IOException("The photo could not be read")
        val m = Matrix().apply {
            when (turn) {
                2, 7 -> setScale(-1f, 1f)
                4, 5 -> setScale(1f, -1f)
            }
            postRotate(when (turn) { 3 -> 180f; 5, 6, 7 -> 90f; 8 -> 270f; else -> 0f })
            postScale(w.toFloat() / if (sideways) read.height else read.width, h.toFloat() / if (sideways) read.width else read.height)
        }
        if (m.isIdentity) return read
        return Bitmap.createBitmap(read, 0, 0, read.width, read.height, m, true).also { if (it !== read) read.recycle() }
    }
}
