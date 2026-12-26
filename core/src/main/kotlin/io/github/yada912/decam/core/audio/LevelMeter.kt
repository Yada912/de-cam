package io.github.yada912.decam.core.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

data class ChannelLevel(val rmsDb: Float, val peakDb: Float, val heldPeakDb: Float, val clipped: Boolean)

/**
 * Turns samples of -1..1 into meter readings from -60 to 0 dBFS.
 * Peaks rise at once and fall at 20 dB per second, so a short transient can still be seen.
 */
class LevelMeter(private val sampleRate: Int, private val channels: Int) {
    private val falling = DoubleArray(channels) { FLOOR_DB }
    private val held = DoubleArray(channels) { FLOOR_DB }
    private val heldForSec = DoubleArray(channels)
    private val clipForSec = DoubleArray(channels)

    /** [input] is the same sound before any processing, because a limiter hides that the microphone was overdriven. */
    fun process(pcm: FloatArray, count: Int = pcm.size, input: FloatArray = pcm): List<ChannelLevel> {
        val frames = count / channels
        if (frames == 0) return List(channels) { ChannelLevel(MIN_DB, MIN_DB, MIN_DB, false) }
        val seconds = frames.toDouble() / sampleRate
        return List(channels) { c ->
            var peak = 0f
            var sum = 0.0
            var fullScaleRun = 0
            var clipped = false
            var i = c
            repeat(frames) {
                val v = pcm[i]
                peak = max(peak, abs(v))
                sum += v.toDouble() * v
                // One full-scale sample can be legitimate. Three in a row is a flattened wave.
                if (abs(input[i]) >= FULL_SCALE) {
                    if (++fullScaleRun >= 3) clipped = true
                } else {
                    fullScaleRun = 0
                }
                i += channels
            }
            val peakDb = toDb(peak.toDouble())
            falling[c] = max(peakDb, falling[c] - FALL_DB_PER_SEC * seconds)
            if (peakDb >= held[c]) {
                held[c] = peakDb
                heldForSec[c] = 0.0
            } else {
                heldForSec[c] += seconds
                if (heldForSec[c] > HOLD_SEC) held[c] = max(peakDb, held[c] - FALL_DB_PER_SEC * seconds)
            }
            clipForSec[c] = if (clipped) CLIP_LATCH_SEC else max(0.0, clipForSec[c] - seconds)
            ChannelLevel(
                rmsDb = toDb(sqrt(sum / frames)).toFloat(),
                peakDb = falling[c].toFloat(),
                heldPeakDb = held[c].toFloat(),
                clipped = clipForSec[c] > 0,
            )
        }
    }

    companion object {
        const val MIN_DB = -60f
        private const val FULL_SCALE = 32766 / 32768f
        private const val FLOOR_DB = -60.0
        private const val FALL_DB_PER_SEC = 20.0
        private const val HOLD_SEC = 1.5
        private const val CLIP_LATCH_SEC = 2.0

        fun toDb(amplitude: Double): Double = if (amplitude <= 0) FLOOR_DB else (20 * log10(amplitude)).coerceAtLeast(FLOOR_DB)
    }
}
