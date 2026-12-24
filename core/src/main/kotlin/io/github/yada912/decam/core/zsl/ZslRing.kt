package io.github.yada912.decam.core.zsl

import kotlin.math.max

/** What is known about a buffered frame. Null means the phone did not report it. */
data class FrameQuality(
    val timestampNs: Long,
    val exposureNs: Long,
    val focused: Boolean?,
    val lensMoving: Boolean?,
    val exposureSettled: Boolean?,
    /** Relative edge energy from the analysis frame nearest in time. Only comparable within a burst. */
    val sharpness: Double? = null,
)

/**
 * Holds the newest frames so the shutter can reach back in time.
 *
 * Image buffers come from a fixed pool. If one is never closed the camera stalls, and if one is
 * closed twice the app crashes, so the ring owns every frame and [take] hands ownership over
 * exactly once. A frame is selectable only after both halves arrive: the pixels and the metadata
 * come through different callbacks, in either order.
 */
class ZslRing<T : Any>(
    val capacity: Int,
    private val release: (T) -> Unit,
) {
    init {
        require(capacity in 1..MAX_CAPACITY) { "Capacity must be 1..$MAX_CAPACITY" }
    }

    private class Slot<T>(val timestampNs: Long, var frame: T?, var quality: FrameQuality?)

    private val slots = ArrayDeque<Slot<T>>()
    private val pendingSharpness = ArrayDeque<Pair<Long, Double>>()
    private var closed = false

    @Synchronized
    fun offerFrame(timestampNs: Long, frame: T) {
        if (closed) {
            release(frame)
            return
        }
        val slot = slots.firstOrNull { it.timestampNs == timestampNs }
        if (slot != null) {
            slot.frame?.let(release)
            slot.frame = frame
        } else {
            slots.addLast(Slot(timestampNs, frame, null))
        }
        // Count only slots that hold a buffer. Metadata alone costs nothing.
        while (slots.count { it.frame != null } > capacity) {
            val oldest = slots.filter { it.frame != null }.minBy { it.timestampNs }
            slots.remove(oldest)
            oldest.frame?.let(release)
        }
    }

    @Synchronized
    fun offerQuality(quality: FrameQuality) {
        if (closed) return
        val slot = slots.firstOrNull { it.timestampNs == quality.timestampNs }
        if (slot != null) slot.quality = quality else slots.addLast(Slot(quality.timestampNs, null, quality))
        while (slots.count { it.frame == null } > MAX_ORPHANS) {
            slots.remove(slots.first { it.frame == null })
        }
    }

    /** Sharpness is measured on a throttled side stream, so it lands late and only for some frames. */
    @Synchronized
    fun offerSharpness(timestampNs: Long, value: Double) {
        pendingSharpness.addLast(timestampNs to value)
        while (pendingSharpness.size > MAX_ORPHANS) pendingSharpness.removeFirst()
    }

    /**
     * Removes the best frame at or before [shutterNs] and gives it to the caller, who must release
     * it. Returns null when nothing is good enough, and the caller should take a normal photo.
     */
    @Synchronized
    fun take(shutterNs: Long, maxAgeNs: Long = DEFAULT_MAX_AGE_NS): Pair<T, FrameQuality>? {
        if (closed) return null
        val candidates = slots.mapNotNull { slot ->
            val quality = slot.quality ?: return@mapNotNull null
            if (slot.frame == null) return@mapNotNull null
            // A press lands mid-frame, so one frame "after" the press is still what the user saw.
            if (slot.timestampNs > shutterNs + FUTURE_SLACK_NS || shutterNs - slot.timestampNs > maxAgeNs) return@mapNotNull null
            slot to quality.copy(sharpness = quality.sharpness ?: sharpnessNear(slot.timestampNs))
        }
        val best = FrameSelector.pick(candidates.map { it.second }, shutterNs, maxAgeNs) ?: return null
        val (slot, quality) = candidates.first { it.second === best }
        slots.remove(slot)
        val frame = slot.frame!!
        slot.frame = null
        return frame to quality
    }

    private fun sharpnessNear(timestampNs: Long): Double? =
        pendingSharpness.minByOrNull { kotlin.math.abs(it.first - timestampNs) }
            ?.takeIf { kotlin.math.abs(it.first - timestampNs) <= SHARPNESS_MATCH_NS }
            ?.second

    @Synchronized
    fun clear() {
        slots.forEach { slot -> slot.frame?.let(release) }
        slots.clear()
        pendingSharpness.clear()
    }

    @Synchronized
    fun close() {
        closed = true
        clear()
    }

    @Synchronized
    fun bufferedFrames(): Int = slots.count { it.frame != null }

    companion object {
        const val MAX_CAPACITY = 8
        const val DEFAULT_MAX_AGE_NS = 250_000_000L
        private const val MAX_ORPHANS = 16
        private const val FUTURE_SLACK_NS = 17_000_000L
        private const val SHARPNESS_MATCH_NS = 20_000_000L
    }
}

object FrameSelector {
    /**
     * Highest score wins. Focus and exposure are close to pass/fail, sharpness separates the frames
     * that pass, and age breaks ties, because the moment the user pressed matters more than a
     * marginal gain in detail.
     */
    fun pick(frames: List<FrameQuality>, shutterNs: Long, maxAgeNs: Long): FrameQuality? {
        val usable = frames.filter { it.exposureSettled != false }
        if (usable.isEmpty()) return null
        val peak = usable.mapNotNull { it.sharpness }.maxOrNull()?.takeIf { it > 0 }
        return usable.maxBy { score(it, shutterNs, maxAgeNs, peak) }
            .takeIf { it.focused != false || it.lensMoving != true }
    }

    fun score(frame: FrameQuality, shutterNs: Long, maxAgeNs: Long, peakSharpness: Double?): Double {
        var score = 0.0
        score += when (frame.focused) {
            true -> 2.0
            null -> 1.0
            false -> 0.0
        }
        if (frame.lensMoving == true) score -= 1.0
        val relative = if (peakSharpness != null && frame.sharpness != null) frame.sharpness / peakSharpness else NEUTRAL_SHARPNESS
        score += 1.5 * relative
        val age = max(0L, shutterNs - frame.timestampNs).toDouble() / maxAgeNs
        score -= 0.5 * age
        return score
    }

    private const val NEUTRAL_SHARPNESS = 0.85
}
