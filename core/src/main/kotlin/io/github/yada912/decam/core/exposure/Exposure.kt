package io.github.yada912.decam.core.exposure

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val NANOS_PER_SECOND = 1_000_000_000L

data class LongBounds(val min: Long, val max: Long) {
    init {
        require(min <= max) { "min $min > max $max" }
    }

    fun clamp(value: Long): Long = value.coerceIn(min, max)
}

data class IntBounds(val min: Int, val max: Int) {
    init {
        require(min <= max) { "min $min > max $max" }
    }

    fun clamp(value: Int): Int = value.coerceIn(min, max)
}

/** How the operator expressed the shutter. An angle follows the frame rate; a speed does not. */
sealed interface Shutter {
    data class Angle(val degrees: Double) : Shutter {
        init {
            require(degrees > 0.0 && degrees <= 360.0) { "Shutter angle must be in (0, 360], got $degrees" }
        }
    }

    data class Speed(val exposureNs: Long) : Shutter {
        init {
            require(exposureNs > 0) { "Exposure must be positive" }
        }
    }
}

enum class ExposureLimit { SENSOR_MIN_EXPOSURE, SENSOR_MAX_EXPOSURE, FRAME_DURATION, SENSOR_MIN_ISO, SENSOR_MAX_ISO }

data class SensorExposure(
    val exposureNs: Long,
    val iso: Int,
    val frameDurationNs: Long,
    /** Every limit that changed what was asked for, so the HUD can say why a value did not stick. */
    val limits: Set<ExposureLimit> = emptySet(),
) {
    val fps: Double get() = NANOS_PER_SECOND.toDouble() / frameDurationNs
    val shutterAngle: Double get() = 360.0 * exposureNs / frameDurationNs
}

object ExposureMath {
    fun frameDurationNs(fps: Double): Long {
        require(fps > 0) { "fps must be positive" }
        return (NANOS_PER_SECOND / fps).roundToLong()
    }

    fun angleToExposureNs(degrees: Double, fps: Double): Long =
        (NANOS_PER_SECOND * (degrees / 360.0) / fps).roundToLong()

    fun exposureToAngle(exposureNs: Long, fps: Double): Double = exposureNs * fps * 360.0 / NANOS_PER_SECOND

    /**
     * Turns an operator request into values the sensor accepts.
     *
     * The frame rate wins over the shutter: an exposure longer than one frame would make the HAL
     * silently lengthen the frame and drop the recording below its nominal rate.
     */
    fun resolve(
        shutter: Shutter,
        iso: Int,
        fps: Double,
        exposureBounds: LongBounds,
        isoBounds: IntBounds,
    ): SensorExposure {
        val limits = mutableSetOf<ExposureLimit>()
        val frameNs = frameDurationNs(fps)
        var exposure = when (shutter) {
            is Shutter.Angle -> angleToExposureNs(shutter.degrees, fps)
            is Shutter.Speed -> shutter.exposureNs
        }
        if (exposure > frameNs) {
            exposure = frameNs
            limits += ExposureLimit.FRAME_DURATION
        }
        if (exposure < exposureBounds.min) limits += ExposureLimit.SENSOR_MIN_EXPOSURE
        if (exposure > exposureBounds.max) limits += ExposureLimit.SENSOR_MAX_EXPOSURE
        if (iso < isoBounds.min) limits += ExposureLimit.SENSOR_MIN_ISO
        if (iso > isoBounds.max) limits += ExposureLimit.SENSOR_MAX_ISO
        return SensorExposure(exposureBounds.clamp(exposure), isoBounds.clamp(iso), frameNs, limits)
    }

    /** A photo has no frame rate to keep, so only the sensor limits it. [fps] still gives an angle its meaning. */
    fun resolveStill(shutter: Shutter, iso: Int, fps: Double, exposureBounds: LongBounds, isoBounds: IntBounds): SensorExposure {
        val wanted = when (shutter) {
            is Shutter.Angle -> angleToExposureNs(shutter.degrees, fps)
            is Shutter.Speed -> shutter.exposureNs
        }
        val slowest = maxOf(wanted, frameDurationNs(fps))
        return resolve(Shutter.Speed(wanted), iso, NANOS_PER_SECOND.toDouble() / slowest, exposureBounds, isoBounds)
    }

    /** Full-stop shutter speeds between the sensor's limits, always including the longest. */
    fun speedStops(bounds: LongBounds): List<Long> =
        (generateSequence(NANOS_PER_SECOND / 8000.0) { it * 2 }.takeWhile { it <= NANOS_PER_SECOND / 15.0 }.map { it.roundToLong() }.toList() +
            listOf(8, 4, 2).map { NANOS_PER_SECOND / it } + listOf(1L, 2, 4, 8, 15, 30, 60).map { it * NANOS_PER_SECOND } + bounds.max)
            .filter { it in bounds.min..bounds.max }.distinct().sorted()

    /**
     * Keeps brightness constant when the shutter changes, by moving ISO the other way.
     * Used on the first switch from auto to manual, so the image does not jump.
     */
    fun compensateIso(current: SensorExposure, newExposureNs: Long, isoBounds: IntBounds): Int {
        val ideal = current.iso.toDouble() * current.exposureNs / newExposureNs
        return isoBounds.clamp(ideal.roundToInt())
    }

    /** Stops of light between two settings on the same lens. Positive means [b] is brighter. */
    fun stopsBetween(a: SensorExposure, b: SensorExposure): Double =
        log2((b.exposureNs.toDouble() * b.iso) / (a.exposureNs.toDouble() * a.iso))

    /**
     * Shutter angles that do not flicker under mains lighting, whose brightness pulses at twice
     * the mains frequency. An exposure is safe when it spans a whole number of pulses.
     */
    fun flickerFreeAngles(fps: Double, mainsHz: Int): List<Double> {
        require(mainsHz == 50 || mainsHz == 60) { "Mains frequency must be 50 or 60 Hz" }
        val pulseNs = NANOS_PER_SECOND.toDouble() / (2 * mainsHz)
        val frameNs = NANOS_PER_SECOND / fps
        return generateSequence(1) { it + 1 }
            .map { it * pulseNs }
            .takeWhile { it <= frameNs * (1 + 1e-9) }
            .map { (it / frameNs * 360.0).coerceAtMost(360.0) }
            .toList()
    }

    fun isFlickerFree(exposureNs: Long, mainsHz: Int, tolerance: Double = 0.02): Boolean {
        val pulses = exposureNs * 2.0 * mainsHz / NANOS_PER_SECOND
        val whole = pulses.roundToLong()
        return whole >= 1 && abs(pulses - whole) <= tolerance
    }

    /** "1/48" style label. Exposures of a third of a second and longer read in seconds. */
    fun speedLabel(exposureNs: Long): String {
        val seconds = exposureNs.toDouble() / NANOS_PER_SECOND
        if (seconds >= 0.3) {
            val tenths = (seconds * 10).roundToLong()
            return "${tenths / 10}.${tenths % 10}s"
        }
        return "1/${(1.0 / seconds).roundToLong()}"
    }

    /** Third-stop ISO detents between the sensor limits, always including both ends. */
    fun isoStops(bounds: IntBounds): List<Int> {
        val stops = sortedSetOf(bounds.min, bounds.max)
        var n = 0
        while (true) {
            val exact = 50.0 * 2.0.pow(n / 3.0)
            if (exact > bounds.max) break
            val step = if (exact < 200) 5 else if (exact < 800) 10 else 50
            val rounded = (exact / step).roundToInt() * step
            if (rounded in bounds.min..bounds.max) stops += rounded
            n++
        }
        return stops.toList()
    }
}
