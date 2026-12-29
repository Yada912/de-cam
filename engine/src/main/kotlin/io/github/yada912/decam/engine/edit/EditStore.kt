package io.github.yada912.decam.engine.edit

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

/**
 * Remembers what was done to a picture or video, in the app's own folder. An edited copy also remembers the
 * untouched original, so opening the copy goes on from there and never from pixels that were edited before.
 */
internal class EditStore(context: Context) {
    private val folder = File(context.filesDir, "edits").apply { mkdirs() }

    class Entry(val origin: Uri, val edit: String)

    fun read(uri: Uri): Entry? = runCatching {
        val lines = file(uri).readText().split('\n', limit = 2)
        Entry(Uri.parse(lines[0]), lines[1])
    }.getOrNull()

    /** An edit that changes nothing is forgotten. */
    fun write(uri: Uri, origin: Uri, edit: String?) {
        if (edit == null) {
            file(uri).delete()
            return
        }
        val target = file(uri)
        val part = File(folder, target.name + ".part")
        part.writeText("$origin\n$edit")
        part.renameTo(target)
        folder.listFiles()?.takeIf { it.size > MOST }?.sortedBy { it.lastModified() }?.take(MOST / 10)?.forEach { it.delete() }
    }

    private fun file(uri: Uri) =
        File(folder, MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray()).take(12).joinToString("") { "%02x".format(it) })

    private companion object {
        const val MOST = 3000
    }
}
