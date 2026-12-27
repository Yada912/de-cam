package io.github.yada912.decam.core.focus

import io.github.yada912.decam.core.frame.FrameRect
import kotlin.math.abs

/**
 * Decides which face the lens stays on, and how often the camera has to hear about it.
 *
 * The phone's image processor finds the faces. This only picks one, so it costs a few comparisons
 * a frame. All boxes are in the same 0..1 coordinates.
 */
class FaceFollower {
    /** Where the followed face is now. */
    var target: FrameRect? = null
        private set

    /** What the camera was last told. It changes less often than [target], as every change makes the lens think again. */
    var region: FrameRect? = null
        private set

    private var chosen = false
    private var seenMs = 0L
    private var steeredMs = 0L

    /** Call with every new set of faces, also an empty one. True when [region] changed. */
    fun update(faces: List<FrameRect>, nowMs: Long): Boolean {
        val same = target?.let { t -> faces.filter { near(t, it) }.minByOrNull { distance(t, it) } }
        val largest = faces.maxByOrNull { it.area }
        val next = when {
            same != null && (chosen || largest!!.area < same.area * TAKEOVER) -> same
            // A face the user chose may turn away for a moment without losing its place.
            chosen && nowMs - seenMs < LOST_MS -> null
            else -> largest.also { chosen = false }
        }
        if (next != null) {
            target = next
            seenMs = nowMs
        } else if (target != null && nowMs - seenMs >= LOST_MS) {
            target = null
            chosen = false
        }
        val wanted = target
        val now = region
        val steer = when {
            wanted == null || now == null -> wanted != now
            nowMs - steeredMs < STEER_MS -> false
            else -> distance(now, wanted) > 0.15f || wanted.area > now.area * 1.5f || wanted.area < now.area / 1.5f
        }
        if (steer) {
            region = wanted
            steeredMs = nowMs
        }
        return steer
    }

    /** Stays with [face], whatever its size, until it is gone. */
    fun choose(face: FrameRect, nowMs: Long) {
        target = face
        chosen = true
        seenMs = nowMs
        steeredMs = 0
    }

    fun reset() {
        target = null
        region = null
        chosen = false
    }

    private fun near(a: FrameRect, b: FrameRect) = distance(a, b) < 1.2f && b.area < a.area * 3 && a.area < b.area * 3

    /** In face widths and heights, so that a far face and a close one are judged alike. */
    private fun distance(a: FrameRect, b: FrameRect) = maxOf(
        abs(a.left + a.width / 2 - b.left - b.width / 2) / maxOf(a.width, b.width),
        abs(a.top + a.height / 2 - b.top - b.height / 2) / maxOf(a.height, b.height),
    )

    private val FrameRect.area get() = width * height

    private companion object {
        /** How much larger another face must be to take the focus away. */
        const val TAKEOVER = 2f
        const val LOST_MS = 1_000L
        const val STEER_MS = 200L
    }
}
