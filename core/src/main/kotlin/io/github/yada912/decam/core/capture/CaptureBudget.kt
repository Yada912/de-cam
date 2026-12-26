package io.github.yada912.decam.core.capture

import io.github.yada912.decam.core.capability.Dim

/** How many photos still fit. Starts from the picture size and settles on what this phone really writes. */
class CaptureBudget {
    private var measuredBytesPerPixel = 0.0
    private var samples = 0

    /** [bytes] is the finished file, so styles, crops and quality are all counted. */
    fun onPhoto(bytes: Long, pixels: Long) {
        if (bytes <= 0 || pixels <= 0) return
        val rate = bytes.toDouble() / pixels
        samples++
        // The first few photos count fully. After that recent ones weigh more, so a new scene shows.
        measuredBytesPerPixel += (rate - measuredBytesPerPixel) / minOf(samples, 8)
    }

    /** A change of quality makes earlier sizes meaningless. */
    fun reset() {
        samples = 0
        measuredBytesPerPixel = 0.0
    }

    fun photoBytes(pixels: Long, quality: Int, raw: Dim?, copies: Int = 1): Long {
        val rate = if (samples > 0) measuredBytesPerPixel else typicalBytesPerPixel(quality)
        return ((pixels * rate).toLong() * copies + (raw?.let { it.pixels * 2 } ?: 0)).coerceAtLeast(1)
    }

    fun photosLeft(freeBytes: Long, reserveBytes: Long, bytesEach: Long): Long = (freeBytes - reserveBytes).coerceAtLeast(0) / bytesEach

    private fun typicalBytesPerPixel(quality: Int) = when {
        quality >= 98 -> 0.65
        quality >= 93 -> 0.38
        quality >= 88 -> 0.26
        else -> 0.18
    }
}

/** Slows down or speeds up a recording by moving frame times. A [speed] of 30 turns a minute into two seconds. */
class SpeedRamp(private val speed: Double, private val outputFps: Int = 30) {
    init {
        require(speed > 0)
    }

    private var firstNs = Long.MIN_VALUE
    private var lastNs = Long.MIN_VALUE

    /** The frame's new time on the same clock, or null when this frame is not needed. */
    fun map(ns: Long): Long? {
        if (firstNs == Long.MIN_VALUE) firstNs = ns
        val t = firstNs + ((ns - firstNs) / speed).toLong()
        // Camera frames jitter by a little, so a frame that is almost due is taken.
        if (lastNs != Long.MIN_VALUE && t - lastNs < 1e9 / outputFps * (if (speed > 1) 0.98 else 0.0)) return null
        lastNs = t
        return t
    }
}
