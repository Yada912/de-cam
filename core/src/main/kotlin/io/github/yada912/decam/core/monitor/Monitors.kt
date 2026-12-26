package io.github.yada912.decam.core.monitor

import io.github.yada912.decam.core.frame.FrameRect

/** A small extra screen over the viewfinder that shows the picture, or its light and colour, in another way. */
enum class MonitorKind(val label: String, val picture: Boolean) {
    PEAKING("Peaking", true),
    CLIPPING("Clipping", true),
    FOCUS_MAP("In focus", true),
    FALSE_COLOR("False colour", true),
    ZOOM("Zoom", true),
    HISTOGRAM("Histogram", false),
    WAVEFORM("Waveform", false),
    PARADE("RGB parade", false),
    VECTORSCOPE("Vectorscope", false),
    ;

    val id: String get() = name.lowercase()

    companion object {
        fun of(id: String): MonitorKind? = entries.firstOrNull { it.id == id }
    }
}

data class MonitorScreen(val kind: MonitorKind, val rect: FrameRect)

/** The GPU draws the screens and the UI takes taps on them, so both ask here where they are. */
object MonitorLayout {
    val SIZES = mapOf("small" to 0.22f, "medium" to 0.30f, "large" to 0.45f)
    private const val GAP = 0.015f

    /**
     * Fills rows from the left. Positions are 0..1 from the top left of a viewfinder of shape
     * [aspect], which is width over height. [top] and [bottom] keep the bars clear.
     */
    fun place(kinds: List<MonitorKind>, expanded: MonitorKind?, size: Float, atTop: Boolean, aspect: Float, top: Float, bottom: Float): List<MonitorScreen> {
        val rows = mutableListOf<MutableList<Pair<MonitorKind, FrameRect>>>()
        var x = Float.MAX_VALUE
        for (kind in kinds) {
            val big = kind == expanded
            val width = if (big) (if (kind.picture || kind == MonitorKind.VECTORSCOPE) 0.66f else 1 - 2 * GAP) else size
            val height = when {
                kind.picture -> width // The same shape as the viewfinder, so nothing is cropped away.
                kind == MonitorKind.VECTORSCOPE -> width * aspect // Square on the screen.
                else -> width * aspect * 0.6f
            }
            if (x + width + GAP > 1f) {
                rows += mutableListOf<Pair<MonitorKind, FrameRect>>()
                x = GAP
            }
            rows.last() += kind to FrameRect(x, 0f, width, height)
            x += width + GAP
        }
        var y = top + GAP
        val placed = rows.flatMap { row ->
            val at = y
            y += row.maxOf { it.second.height } + GAP
            row.map { (kind, r) -> MonitorScreen(kind, r.copy(top = at)) }
        }
        val shift = if (atTop) 0f else 1 - bottom - y
        // More screens than fit are left out, not squeezed.
        return placed.map { it.copy(rect = it.rect.copy(top = it.rect.top + maxOf(shift, 0f))) }
            .filter { it.rect.top + it.rect.height <= 1f }
    }
}
