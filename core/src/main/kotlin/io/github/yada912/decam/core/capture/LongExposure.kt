package io.github.yada912.decam.core.capture

import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.NANOS_PER_SECOND
import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

@Serializable
enum class LongExposureLook {
    /** Averages everything, so water turns to silk and passers-by fade away. */
    SMOOTH,

    /** Keeps the brightest value each pixel ever had: stars, cars, fireworks, light painting. */
    TRAILS,

    /** An average that is then brightened, which gains light without gaining noise. */
    NIGHT,
}

/**
 * An exposure of any length. No sensor can hold its shutter open for ten minutes, so the light is
 * gathered in many frames and added up. Each frame is made as long as the sensor and the light allow.
 */
data class LongExposurePlan(
    val totalNs: Long,
    /** Null when the phone keeps control of the shutter. */
    val frameExposureNs: Long?,
    val iso: Int?,
    /** Frames closer together than this are skipped, so that a night-long exposure cannot overflow its sums. */
    val minIntervalNs: Long,
)

object LongExposures {
    const val MAX_SECONDS = 12 * 3600L
    private const val MAX_FRAMES = 60_000L

    /** Longer frames would leave the live picture looking stuck and make stopping slow. */
    private const val LONGEST_FRAME_NS = NANOS_PER_SECOND

    fun plan(totalNs: Long, autoExposureNs: Long?, autoIso: Int?, sensorMaxNs: Long?, isoBounds: IntBounds?): LongExposurePlan {
        val total = totalNs.coerceIn(NANOS_PER_SECOND / 10, MAX_SECONDS * NANOS_PER_SECOND)
        val interval = total / MAX_FRAMES
        if (autoExposureNs == null || autoIso == null || sensorMaxNs == null || isoBounds == null) return LongExposurePlan(total, null, null, interval)
        // The same brightness at the lowest ISO: more light per frame, less noise, and smaller gaps between frames.
        val longest = minOf(sensorMaxNs, LONGEST_FRAME_NS, total)
        val light = autoExposureNs.toDouble() * autoIso
        val exposure = (light / isoBounds.min).roundToLong().coerceIn(minOf(autoExposureNs, longest), longest)
        return LongExposurePlan(total, exposure, isoBounds.clamp((light / exposure).toInt()), interval)
    }

    val PRESET_SECONDS = listOf(1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 1800.0, 3600.0, 7200.0, 14400.0, 28800.0)

    /** Reads "1/4", "2.5", "90s", "2:30", "1:00:00" and "1h 30m". Returns seconds, or null when it makes no sense. */
    fun parse(text: String): Double? {
        val t = text.trim().lowercase().replace(',', '.')
        val seconds = when {
            t.isEmpty() -> null
            '/' in t -> t.split('/').takeIf { it.size == 2 }?.map { it.trim().toDoubleOrNull() }
                ?.let { (a, b) -> if (a == null || b == null || b == 0.0) null else a / b }
            ':' in t -> t.split(':').takeIf { it.size in 2..3 }?.map { it.toDoubleOrNull() ?: return null }?.fold(0.0) { sum, v -> sum * 60 + v }
            else -> {
                val parts = Regex("(\\d+(?:\\.\\d+)?)\\s*(h|m|s|)").findAll(t).toList()
                if (parts.joinToString("") { it.value.replace(" ", "") } != t.replace(" ", "")) null
                else parts.sumOf { it.groupValues[1].toDouble() * when (it.groupValues[2]) { "h" -> 3600.0; "m" -> 60.0; else -> 1.0 } }
            }
        }
        return seconds?.takeIf { it > 0 && it <= MAX_SECONDS }
    }

    fun label(seconds: Double): String {
        if (seconds < 0.3) return "1/${(1 / seconds).roundToLong()}"
        if (seconds < 60) return if (seconds % 1 < 0.05) "${seconds.toLong()}s" else "${(seconds * 10).roundToLong() / 10.0}s"
        val s = seconds.roundToLong()
        return listOf(s / 3600 to "h", s % 3600 / 60 to "m", s % 60 to "s").filter { it.first > 0 }.joinToString(" ") { "${it.first}${it.second}" }
    }
}
