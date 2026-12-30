package io.github.yada912.decam.core.library

enum class ExportFormat(val id: String, val label: String, val mime: String?, val extension: String?) {
    /** The file as it is, byte for byte. The only one for videos. */
    ORIGINAL("original", "Original", null, null),
    JPEG("jpeg", "JPEG", "image/jpeg", "jpg"),
    WEBP("webp", "WebP", "image/webp", "webp"),
    PNG("png", "PNG", "image/png", "png"),
    ;

    /** PNG loses nothing, so it has no quality to choose. */
    val hasQuality get() = this == JPEG || this == WEBP
}

/** How to write a copy. [longSide] is the most pixels on the longer edge, or null for all of them. */
data class ExportSpec(
    val format: ExportFormat = ExportFormat.JPEG,
    val longSide: Int? = 2048,
    val quality: Int = 85,
    /** Camera, lens and time. Only a JPEG can carry them. */
    val keepDetails: Boolean = true,
) {
    val copiesFile get() = format == ExportFormat.ORIGINAL

    /** Never larger than the photo, and never less than one pixel. */
    fun size(width: Int, height: Int): Pair<Int, Int> {
        val long = maxOf(width, height)
        val most = longSide ?: long
        if (long <= most || copiesFile) return width to height
        fun shrink(v: Int) = ((v.toLong() * most + long / 2) / long).toInt().coerceAtLeast(1)
        return shrink(width) to shrink(height)
    }

    fun name(original: String): String {
        if (copiesFile) return original
        return original.substringBeforeLast('.') + (longSide?.let { "_$it" } ?: "_full") + "." + format.extension
    }

    companion object {
        val SIZES = listOf(null, 4096, 2048, 1280, 640)
    }
}

/** The folder name under DCIM and Movies. */
object Album {
    const val DEFAULT = "de-cam"

    /** What is wrong with [name], or null. Android refuses the characters, and hides a folder that starts with a dot. */
    fun problem(name: String): String? = when {
        name.isBlank() || name != name.trim() -> "must not be empty or have spaces at the ends"
        name.length > 40 -> "must be at most 40 characters"
        name.startsWith(".") || name.endsWith(".") -> "must not start or end with a dot"
        name.any { it in "/\\:*?\"<>|" || it.isISOControl() } -> "must not contain / \\ : * ? \" < > |"
        else -> null
    }
}
