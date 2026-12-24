package io.github.yada912.decam.core.scan

import kotlin.math.abs

/** Normalised box in the viewfinder, 0..1 from the top left. */
data class NormRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

enum class DetectionKind { QR, PRODUCT_BARCODE, OTHER_CODE, TEXT }

data class Detection(val kind: DetectionKind, val value: String, val box: NormRect? = null, val upcE: Boolean = false)

/**
 * Decides when the corner pill appears and disappears.
 *
 * Raw detections flicker, because a code decodes on one frame and not the next. A value has to be
 * seen [confirmHits] times to show, and stays for a while after it was last seen. Text stays longer,
 * because reading it is slow and a budget phone may manage only one pass every few seconds.
 */
class ScanStabilizer(
    private val confirmHits: Int = 2,
    private val holdMs: Long = 1_200,
    private val textHoldMs: Long = 7_000,
) {
    private class Track(var detection: Detection, var hits: Int, var lastSeenMs: Long)

    private val tracks = LinkedHashMap<String, Track>()

    fun update(detections: List<Detection>, nowMs: Long): List<Detection> {
        for (d in detections) {
            if (d.value.isBlank()) continue
            val key = key(d)
            val track = tracks[key]
            if (track == null) {
                tracks[key] = Track(d, 1, nowMs)
            } else {
                track.hits++
                track.lastSeenMs = nowMs
                track.detection = d.copy(box = smooth(track.detection.box, d.box))
            }
        }
        tracks.values.removeAll { nowMs - it.lastSeenMs > if (it.detection.kind == DetectionKind.TEXT) textHoldMs else holdMs }
        return tracks.values.filter { it.hits >= confirmHits }
            .sortedBy { it.detection.kind.ordinal }
            .map { it.detection }
    }

    fun reset() = tracks.clear()

    /** Text shimmers between frames in case and punctuation, so it is matched loosely. */
    private fun key(d: Detection) = d.kind.name + ":" +
        if (d.kind == DetectionKind.TEXT) d.value.lowercase().filter { it.isLetterOrDigit() }.take(24) else d.value

    private fun smooth(old: NormRect?, new: NormRect?): NormRect? {
        if (old == null || new == null) return new
        // A big jump means the camera moved. Following slowly would look like lag.
        if (abs(old.left - new.left) + abs(old.top - new.top) > 0.15f) return new
        fun mix(a: Float, b: Float) = a + (b - a) * 0.5f
        return NormRect(mix(old.left, new.left), mix(old.top, new.top), mix(old.right, new.right), mix(old.bottom, new.bottom))
    }
}

/**
 * Chooses how often a frame goes to the scanner.
 *
 * It aims for [maxFps], but never lets scanning use more than [maxDutyCycle] of a core, so a slow
 * phone scans less often instead of heating up. Heat lowers the rate again. [maxIntervalNs] limits
 * the back-off: the first run loads a model and can take seconds, which says nothing about the next.
 */
class VisionThrottle(
    private val maxFps: Double = 12.0,
    private val maxDutyCycle: Double = 0.5,
    private val maxIntervalNs: Long = 1_000_000_000,
) {
    private var lastStartNs = Long.MIN_VALUE
    private var averageCostNs = 0.0
    private var busy = false

    @Volatile
    var thermalFactor: Double = 1.0
        set(value) {
            field = value.coerceIn(0.0, 1.0)
        }

    @Volatile
    var enabled = true

    val intervalNs: Long
        @Synchronized get() {
            if (thermalFactor <= 0) return Long.MAX_VALUE
            val byCost = (averageCostNs / maxDutyCycle).coerceAtMost(maxIntervalNs.toDouble())
            return (maxOf(1e9 / maxFps, byCost) / thermalFactor).toLong()
        }

    /** True when the frame at [nowNs] should be scanned. The caller must then call [finish]. */
    @Synchronized
    fun tryStart(nowNs: Long): Boolean {
        if (!enabled || busy || thermalFactor <= 0) return false
        // Half a frame early is fine. Without slack, 30 fps input beats against 12 fps and lands at 10.
        if (lastStartNs != Long.MIN_VALUE && nowNs - lastStartNs < intervalNs - SLACK_NS) return false
        busy = true
        lastStartNs = nowNs
        return true
    }

    @Synchronized
    fun finish(costNs: Long) {
        busy = false
        averageCostNs = if (averageCostNs == 0.0) costNs.toDouble() else averageCostNs * 0.8 + costNs * 0.2
    }

    private companion object {
        const val SLACK_NS = 8_000_000L
    }
}
