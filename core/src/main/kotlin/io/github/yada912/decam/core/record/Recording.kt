package io.github.yada912.decam.core.record

import kotlin.math.roundToLong

enum class VideoCodec(val mime: String) { H264("video/avc"), HEVC("video/hevc") }

object Bitrates {
    /**
     * Bits per pixel per frame. These sit above the usual phone defaults, because footage that will
     * be graded falls apart at sharing bitrates.
     */
    fun recommended(width: Int, height: Int, fps: Double, codec: VideoCodec, tenBit: Boolean = false): Int {
        var bpp = if (codec == VideoCodec.HEVC) 0.12 else 0.18
        if (tenBit) bpp *= 1.2
        // Consecutive frames resemble each other more at high rates.
        val effectiveFps = if (fps <= 30) fps else 30 + (fps - 30) * 0.6
        return (width.toDouble() * height * effectiveFps * bpp).toInt().coerceAtLeast(2_000_000)
    }
}

/**
 * Remaining recording time.
 *
 * Starts from the nominal bitrate and moves to the measured one, because encoders are free to miss
 * their target. Some space is always kept back so the file index can still be written.
 */
class StorageEstimator(
    private val nominalBitsPerSecond: Long,
    private val reserveBytes: Long = DEFAULT_RESERVE_BYTES,
) {
    private var bytesWritten = 0L
    private var durationUs = 0L

    fun onProgress(totalBytes: Long, totalDurationUs: Long) {
        bytesWritten = totalBytes
        durationUs = totalDurationUs
    }

    val bitsPerSecond: Double
        get() {
            if (durationUs < 1_000_000) return nominalBitsPerSecond.toDouble()
            // A calm scene needs few bytes, but the next one may not be calm, so do not promise hours after a quiet start.
            val measured = (bytesWritten * 8.0 / (durationUs / 1e6)).coerceAtLeast(nominalBitsPerSecond / 3.0)
            val trust = (durationUs / 60e6).coerceAtMost(1.0)
            return nominalBitsPerSecond * (1 - trust) + measured * trust
        }

    fun remainingSeconds(freeBytes: Long): Long =
        ((freeBytes - reserveBytes).coerceAtLeast(0) * 8.0 / bitsPerSecond).roundToLong()

    fun mustStop(freeBytes: Long): Boolean = freeBytes <= reserveBytes

    companion object {
        const val DEFAULT_RESERVE_BYTES = 150L * 1024 * 1024
        fun label(seconds: Long): String {
            val h = seconds / 3600
            val m = seconds % 3600 / 60
            val s = seconds % 60
            fun two(v: Long) = v.toString().padStart(2, '0')
            return if (h > 0) "$h:${two(m)}:${two(s)}" else "${two(m)}:${two(s)}"
        }
    }
}

enum class ThermalLevel { NONE, LIGHT, MODERATE, SEVERE, CRITICAL, EMERGENCY, SHUTDOWN }

enum class StopReason { LOW_STORAGE, LOW_BATTERY, OVERHEATING, BACKGROUNDED }

/** What to switch off as the phone heats up. The recording itself is the last thing to go. */
data class LoadPolicy(val visionFactor: Double, val scopeEveryNthFrame: Int, val previewFps: Int)

object RecordingGuard {
    fun stopReason(
        freeBytes: Long,
        reserveBytes: Long,
        batteryPercent: Int,
        charging: Boolean,
        thermal: ThermalLevel,
        inForeground: Boolean,
    ): StopReason? = when {
        freeBytes <= reserveBytes -> StopReason.LOW_STORAGE
        thermal >= ThermalLevel.CRITICAL -> StopReason.OVERHEATING
        batteryPercent <= 2 && !charging -> StopReason.LOW_BATTERY
        !inForeground -> StopReason.BACKGROUNDED
        else -> null
    }

    fun loadPolicy(thermal: ThermalLevel, recording: Boolean): LoadPolicy = when {
        thermal >= ThermalLevel.SEVERE -> LoadPolicy(visionFactor = 0.0, scopeEveryNthFrame = 6, previewFps = 24)
        thermal == ThermalLevel.MODERATE -> LoadPolicy(if (recording) 0.0 else 0.4, 3, 30)
        thermal == ThermalLevel.LIGHT -> LoadPolicy(if (recording) 0.4 else 0.7, 2, 60)
        else -> LoadPolicy(1.0, 1, 60)
    }
}

/**
 * Makes encoder timestamps strictly increasing and rebases them to zero.
 * Video and audio share one origin, so they stay in sync. Pauses are cut out of both.
 */
class RecordingClock {
    private var originNs = Long.MIN_VALUE
    private var pausedNs = 0L
    private var pauseStartNs = Long.MIN_VALUE
    private val last = HashMap<String, Long>()

    @Synchronized
    fun start(ns: Long) {
        if (originNs == Long.MIN_VALUE) originNs = ns
    }

    @Synchronized
    fun pause(ns: Long) {
        if (pauseStartNs == Long.MIN_VALUE) pauseStartNs = ns
    }

    @Synchronized
    fun resume(ns: Long) {
        if (pauseStartNs != Long.MIN_VALUE) {
            pausedNs += ns - pauseStartNs
            pauseStartNs = Long.MIN_VALUE
        }
    }

    /** Null means drop the sample: it is from before the start, or from inside a pause. */
    @Synchronized
    fun toMediaTimeUs(track: String, sensorNs: Long): Long? {
        if (originNs == Long.MIN_VALUE || sensorNs < originNs) return null
        if (pauseStartNs != Long.MIN_VALUE && sensorNs >= pauseStartNs) return null
        val us = (sensorNs - originNs - pausedNs) / 1000
        val previous = last[track]
        if (us < 0 || (previous != null && us <= previous)) return null
        last[track] = us
        return us
    }
}
