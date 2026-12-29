package io.github.yada912.decam.core.edit

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** A stretch of a video with its own look. Times are microseconds in the original. [end] is not part of it. */
@Serializable
data class Section(val start: Long, val end: Long, val recipe: Recipe = Recipe(), val removed: Boolean = false) {
    val length get() = end - start
}

/**
 * Cuts and looks of one video. Sections always cover the whole original in order, and a cut only marks one as
 * removed, so everything can come back. Nothing can be added or moved.
 */
@Serializable
data class VideoEdit(val sections: List<Section>) {
    val duration: Long get() = sections.last().end
    val kept: List<Section> get() = sections.filter { !it.removed }
    val outputDuration: Long get() = kept.sumOf { it.length }
    val changesNothing: Boolean get() = sections.all { !it.removed && it.recipe.isNeutral }

    fun indexAt(time: Long): Int = sections.indexOfFirst { time < it.end }.let { if (it < 0) sections.lastIndex else it }

    /** Cuts the section at [time] in two with the same look. Too close to an edge nothing happens. */
    fun split(time: Long): VideoEdit {
        val i = indexAt(time)
        val s = sections[i]
        if (time - s.start < SHORTEST || s.end - time < SHORTEST) return this
        return copy(sections = sections.take(i) + s.copy(end = time) + s.copy(start = time) + sections.drop(i + 1))
    }

    /** Removes a section or brings it back. The last one that is left stays. */
    fun toggle(index: Int): VideoEdit {
        val s = sections[index]
        if (!s.removed && kept.size == 1) return this
        return change(index, s.copy(removed = !s.removed))
    }

    fun style(index: Int, recipe: Recipe) = change(index, sections[index].copy(recipe = recipe))
    fun styleAll(recipe: Recipe) = copy(sections = sections.map { it.copy(recipe = recipe) })

    /** Moves the cut between [index] and the section after it. */
    fun moveCut(index: Int, time: Long): VideoEdit {
        if (index !in 0 until sections.lastIndex) return this
        val a = sections[index]
        val b = sections[index + 1]
        if (b.end - a.start < 2 * SHORTEST) return this
        val t = time.coerceIn(a.start + SHORTEST, b.end - SHORTEST)
        return copy(sections = sections.toMutableList().also {
            it[index] = a.copy(end = t)
            it[index + 1] = b.copy(start = t)
        })
    }

    /** Takes the cut after [index] away. The first section's look stays. */
    fun join(index: Int): VideoEdit {
        if (index !in 0 until sections.lastIndex) return this
        return copy(sections = sections.take(index) + sections[index].copy(end = sections[index + 1].end) + sections.drop(index + 2))
    }

    /** When a moment of the original plays in the result, or null when it was cut out. */
    fun outputTime(time: Long): Long? {
        var before = 0L
        for (s in sections) {
            if (time in s.start until s.end) return if (s.removed) null else before + time - s.start
            if (!s.removed) before += s.length
        }
        return null
    }

    /** The first moment at or after [time] that is kept, or null when none is left. */
    fun nextKept(time: Long): Long? = kept.firstOrNull { time < it.end }?.let { maxOf(it.start, time) }

    fun toJson(): String = Recipe.JSON.encodeToString(this)

    private fun change(index: Int, section: Section) = copy(sections = sections.toMutableList().also { it[index] = section })

    companion object {
        /** Shorter pieces cannot be grabbed with a finger. */
        const val SHORTEST = 200_000L

        fun of(duration: Long) = VideoEdit(listOf(Section(0, duration)))

        /** Null when the text is broken or belongs to a video of another length. */
        fun fromJson(text: String, duration: Long): VideoEdit? = runCatching { Recipe.JSON.decodeFromString<VideoEdit>(text) }.getOrNull()?.takeIf { e ->
            e.sections.isNotEmpty() && e.sections.first().start == 0L && e.duration == duration && e.kept.isNotEmpty() &&
                e.sections.all { it.length > 0 } && e.sections.zipWithNext().all { (a, b) -> a.end == b.start }
        }
    }
}
