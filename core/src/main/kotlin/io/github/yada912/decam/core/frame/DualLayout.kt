package io.github.yada912.decam.core.frame

import kotlinx.serialization.Serializable

/** How two cameras share one picture. */
@Serializable
data class DualConfig(
    /** corner puts the second camera in a small window, split gives each one half. */
    val layout: String = "corner",
    val corner: String = "top-right",
    /** Width of the small window as a share of the picture. */
    val size: Float = 0.32f,
)

/** Places in the upright picture, 0..1 from the top left. */
data class DualLayout(val main: FrameRect, val second: FrameRect, val framed: Boolean) {
    companion object {
        private const val MARGIN = 0.035f
        private val FULL = FrameRect(0f, 0f, 1f, 1f)

        /** [aspect] is width over height of the whole picture. */
        fun of(c: DualConfig, aspect: Float): DualLayout {
            if (c.layout == "split") return DualLayout(FrameRect(0f, 0f, 1f, 0.5f), FrameRect(0f, 0.5f, 1f, 0.5f), false)
            val gap = MARGIN * aspect // The same distance from both edges.
            val left = if ("left" in c.corner) MARGIN else 1 - MARGIN - c.size
            val top = if ("top" in c.corner) gap else 1 - gap - c.size
            return DualLayout(FULL, FrameRect(left, top, c.size, c.size), true)
        }

        /**
         * The same place in a target whose content is turned by [rotation], as from the bottom left, which is
         * how the GPU counts. An encoder gets its picture lying down.
         */
        fun turned(r: FrameRect, rotation: Int): FrameRect {
            val bottom = 1 - r.top - r.height
            return when (Math.floorMod(rotation, 360)) {
                90 -> FrameRect(bottom, 1 - r.left - r.width, r.height, r.width)
                180 -> FrameRect(1 - r.left - r.width, 1 - bottom - r.height, r.width, r.height)
                270 -> FrameRect(1 - bottom - r.height, r.left, r.height, r.width)
                else -> FrameRect(r.left, bottom, r.width, r.height)
            }
        }
    }
}
