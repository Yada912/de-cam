package io.github.yada912.decam.core.library

import java.util.Locale

/** One photo or video in the gallery. [uri] is its name everywhere: for marks, copies and edits. */
data class LibraryItem(
    val uri: String,
    val name: String,
    val mime: String,
    /** When it was taken, or saved when that is unknown. Milliseconds since 1970. */
    val time: Long,
    val width: Int = 0,
    val height: Int = 0,
    val bytes: Long = 0,
    val durationMs: Long = 0,
    val folder: String = "",
    /** Made by this app, so it may be changed without asking the user again. */
    val own: Boolean = true,
    /** The sensor data that was saved with this photo. It is shown and removed together with it. */
    val raw: String? = null,
) {
    val isVideo get() = mime.startsWith("video/")
    val isRaw get() = mime in RAW_TYPES

    companion object {
        val RAW_TYPES = setOf("image/x-adobe-dng", "image/dng")
    }
}

enum class MarkColor(val id: String, val label: String) {
    RED("red", "Red"), ORANGE("orange", "Orange"), YELLOW("yellow", "Yellow"),
    GREEN("green", "Green"), BLUE("blue", "Blue"), PURPLE("purple", "Purple"),
    ;

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** What the user wrote about a photo. It is kept beside the file and never changes it. */
data class Mark(val color: MarkColor? = null, val labels: List<String> = emptyList(), val note: String = "") {
    val isEmpty get() = color == null && labels.isEmpty() && note.isBlank()

    fun toggle(label: String): Mark = if (has(label)) without(label) else with(label)

    fun with(label: String): Mark {
        val clean = cleanLabel(label) ?: return this
        return if (has(clean) || labels.size >= MAX_LABELS) this else copy(labels = labels + clean)
    }

    fun without(label: String) = copy(labels = labels.filterNot { it.equals(label, ignoreCase = true) })
    fun has(label: String) = labels.any { it.equals(label, ignoreCase = true) }

    companion object {
        const val MAX_LABELS = 20
        const val MAX_NOTE = 4000

        /** One line without spaces at the ends, or null when nothing is left. */
        fun cleanLabel(raw: String): String? = raw.replace(Regex("\\s+"), " ").trim().take(30).trim().ifEmpty { null }
    }
}

enum class Kind { ALL, PHOTOS, VIDEOS }

data class LibraryFilter(
    val kind: Kind = Kind.ALL,
    val color: MarkColor? = null,
    val label: String? = null,
    val folder: String? = null,
    val query: String = "",
) {
    val isEmpty get() = this == LibraryFilter()

    fun accepts(item: LibraryItem, mark: Mark?): Boolean {
        if (kind == Kind.PHOTOS && item.isVideo || kind == Kind.VIDEOS && !item.isVideo) return false
        if (color != null && mark?.color != color) return false
        if (label != null && mark?.has(label) != true) return false
        if (folder != null && item.folder != folder) return false
        // Every word has to be found somewhere, in any order.
        return query.trim().split(' ').filter { it.isNotEmpty() }.all { word ->
            item.name.contains(word, true) || mark != null && (mark.note.contains(word, true) || mark.labels.any { it.contains(word, true) })
        }
    }
}

object Library {
    /** Newest first. A raw file goes behind the photo it was saved with, and stands alone when that is gone. */
    fun arrange(items: List<LibraryItem>): List<LibraryItem> {
        val photos = items.filter { !it.isRaw && !it.isVideo }.associateBy { it.folder to it.name.substringBeforeLast('.') }
        val raws = items.filter { it.isRaw }.mapNotNull { r -> photos[r.folder to r.name.substringBeforeLast('.')]?.let { it.uri to r.uri } }.toMap()
        val hidden = raws.values.toSet()
        return items.filter { it.uri !in hidden }.map { i -> raws[i.uri]?.let { i.copy(raw = it) } ?: i }
            .sortedWith(compareByDescending<LibraryItem> { it.time }.thenByDescending { it.name })
    }

    /** Labels in use, the most used first. */
    fun labels(marks: Collection<Mark>): List<String> = marks.flatMap { it.labels }.groupBy { it.lowercase() }.values
        .sortedWith(compareByDescending<List<String>> { it.size }.thenBy { it[0].lowercase() }).map { it[0] }

    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        else -> "${(bytes + 1023) / 1024} KB"
    }
}
