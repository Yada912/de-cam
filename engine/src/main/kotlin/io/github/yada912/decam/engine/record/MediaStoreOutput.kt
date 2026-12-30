package io.github.yada912.decam.engine.record

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import io.github.yada912.decam.core.library.Album
import io.github.yada912.decam.engine.library.Copies
import java.io.File
import java.io.FileOutputStream

/** A file being written. The gallery does not see it until [publish]. */
class PendingMedia internal constructor(
    val stream: FileOutputStream,
    private val descriptor: ParcelFileDescriptor?,
    private val onPublish: () -> Uri?,
    private val onDiscard: () -> Unit,
) {
    fun publish(): Uri? {
        close()
        return onPublish()
    }

    fun discard() {
        close()
        onDiscard()
    }

    private fun close() {
        runCatching { stream.close() }
        runCatching { descriptor?.close() }
    }
}

/** Saves straight into the shared gallery, so a long take never needs its size twice on disk. */
class MediaStoreOutput(private val context: Context) {
    fun create(name: String, mime: String): PendingMedia =
        if (Build.VERSION.SDK_INT >= 29) scoped(name, mime) else legacy(name, mime)

    fun save(name: String, mime: String, bytes: ByteArray): Uri? {
        val pending = create(name, mime)
        return try {
            pending.stream.write(bytes)
            pending.publish()
        } catch (e: java.io.IOException) {
            pending.discard()
            throw e
        }
    }

    private fun scoped(name: String, mime: String): PendingMedia {
        val collection = collection(mime)
        val folder = when {
            mime.startsWith("video/") -> Environment.DIRECTORY_MOVIES
            !mime.startsWith("audio/") -> Environment.DIRECTORY_DCIM
            Build.VERSION.SDK_INT >= 31 -> Environment.DIRECTORY_RECORDINGS
            else -> Environment.DIRECTORY_MUSIC
        }
        val uri = context.contentResolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/$album")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: throw java.io.IOException("The gallery refused a new file")
        // The muxer seeks and truncates, so the file must be opened for reading as well.
        val descriptor = context.contentResolver.openFileDescriptor(uri, "rw") ?: throw java.io.IOException("Could not open $uri")
        return PendingMedia(
            FileOutputStream(descriptor.fileDescriptor), descriptor,
            onPublish = {
                markDone(uri)
                Copies.get(context).saved(uri, name, mime)
                uri
            },
            onDiscard = { context.contentResolver.delete(uri, null, null) },
        )
    }

    private fun legacy(name: String, mime: String): PendingMedia {
        // Before Android 10 the shared gallery needs a storage permission. The app's own folder does not.
        val type = when {
            mime.startsWith("video/") -> Environment.DIRECTORY_MOVIES
            mime.startsWith("audio/") -> Environment.DIRECTORY_MUSIC
            else -> Environment.DIRECTORY_PICTURES
        }
        val file = File(context.getExternalFilesDir(type) ?: context.filesDir, name)
        return PendingMedia(
            FileOutputStream(file), null,
            onPublish = {
                MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(mime), null)
                Uri.fromFile(file).also { Copies.get(context).saved(it, name, mime) }
            },
            onDiscard = { file.delete() },
        )
    }

    /**
     * Rescues takes that were cut off by a crash or a dead battery. They sit in the gallery marked
     * unfinished, and Android deletes them after about a week. Returns how many were recovered.
     */
    fun recoverInterrupted(): Int {
        if (Build.VERSION.SDK_INT < 29) return 0
        return recoverIn(collection("video/mp4")) + recoverIn(collection("audio/wav"))
    }

    private fun recoverIn(collection: Uri): Int {
        var recovered = 0
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE)
        val where = "${MediaStore.MediaColumns.IS_PENDING} = 1 AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?"
        @Suppress("DEPRECATION")
        val query = if (Build.VERSION.SDK_INT >= 30) collection else MediaStore.setIncludePending(collection)
        val cursor = if (Build.VERSION.SDK_INT >= 30) {
            val args = android.os.Bundle().apply {
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, where)
                putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(context.packageName))
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
            context.contentResolver.query(query, columns, args, null)
        } else {
            context.contentResolver.query(query, columns, where, arrayOf(context.packageName), null)
        }
        cursor?.use { row ->
            while (row.moveToNext()) {
                val uri = ContentUris.withAppendedId(collection, row.getLong(0))
                if (isPlayable(uri)) {
                    markDone(uri)
                    recovered++
                } else {
                    context.contentResolver.delete(uri, null, null)
                }
            }
        }
        return recovered
    }

    private fun isPlayable(uri: Uri): Boolean = runCatching {
        val extractor = android.media.MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount).any { i ->
                extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME).orEmpty().let { it.startsWith("video/") || it.startsWith("audio/") }
            }
        } finally {
            extractor.release()
        }
    }.getOrDefault(false)

    private fun markDone(uri: Uri) {
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    private fun collection(mime: String): Uri = when {
        mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }

    companion object {
        /** The folder that new files go to, for the camera, the editor and exports alike. */
        @Volatile
        var album: String = Album.DEFAULT
    }
}
