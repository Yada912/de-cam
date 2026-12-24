package io.github.yada912.decam.core.color

import kotlin.math.max
import kotlin.math.pow

data class RgbGains(val red: Double, val green: Double, val blue: Double) {
    /** Camera2 gains must be >= 1 on every channel, otherwise highlights clip to a tint. */
    fun normalized(): RgbGains {
        val floor = minOf(red, green, blue)
        return RgbGains(red / floor, green / floor, blue / floor)
    }
}

class Matrix3(val m: DoubleArray) {
    init {
        require(m.size == 9)
    }

    fun times(x: Double, y: Double, z: Double) = doubleArrayOf(
        m[0] * x + m[1] * y + m[2] * z,
        m[3] * x + m[4] * y + m[5] * z,
        m[6] * x + m[7] * y + m[8] * z,
    )

    fun lerp(other: Matrix3, t: Double) = Matrix3(DoubleArray(9) { m[it] + (other.m[it] - m[it]) * t })

    companion object {
        /** XYZ (D65) to linear sRGB. Stands in for a sensor matrix on phones that publish none. */
        val XYZ_TO_SRGB = Matrix3(
            doubleArrayOf(
                3.2404542, -1.5371385, -0.4985314,
                -0.9692660, 1.8760108, 0.0415560,
                0.0556434, -0.2040259, 1.0572252,
            ),
        )
    }
}

/** The two factory calibrations a RAW-capable phone publishes (XYZ to sensor RGB). */
data class SensorColorCalibration(
    val kelvin1: Double,
    val xyzToSensor1: Matrix3,
    val kelvin2: Double,
    val xyzToSensor2: Matrix3,
) {
    /** DNG-style interpolation, linear in reciprocal temperature. */
    fun at(kelvin: Double): Matrix3 {
        if (kelvin1 == kelvin2) return xyzToSensor1
        val t = (1 / kelvin - 1 / kelvin1) / (1 / kelvin2 - 1 / kelvin1)
        return xyzToSensor1.lerp(xyzToSensor2, t.coerceIn(0.0, 1.0))
    }
}

/** What auto white balance settled on, used to pull an uncalibrated phone onto the right scale. */
data class WhiteBalanceAnchor(val kelvin: Double, val gains: RgbGains)

object WhiteBalance {
    const val MIN_KELVIN = 2500
    const val MAX_KELVIN = 10_000
    const val MAX_TINT = 50

    /** One tint unit in CIE 1960 v. At 50 units this is Duv 0.02, about a full green or magenta gel. */
    private const val DUV_PER_TINT = 0.0004

    /**
     * CIE xy of a light source. Planckian below 4000 K and CIE daylight above 5000 K, blended
     * between, so a slider crossing that range has no visible step.
     */
    fun chromaticity(kelvin: Double, tint: Double = 0.0): Pair<Double, Double> {
        val k = kelvin.coerceIn(1667.0, 25_000.0)
        val base = when {
            k <= 4000 -> planckian(k)
            k >= 5000 -> daylight(k)
            else -> {
                val t = (k - 4000) / 1000
                val p = planckian(k)
                val d = daylight(k)
                (p.first + (d.first - p.first) * t) to (p.second + (d.second - p.second) * t)
            }
        }
        if (tint == 0.0) return base
        return offsetFromLocus(base, k, tint * DUV_PER_TINT)
    }

    private fun planckian(k: Double): Pair<Double, Double> {
        val x = if (k <= 4000) {
            -0.2661239e9 / k.pow(3) - 0.2343589e6 / k.pow(2) + 0.8776956e3 / k + 0.179910
        } else {
            -3.0258469e9 / k.pow(3) + 2.1070379e6 / k.pow(2) + 0.2226347e3 / k + 0.240390
        }
        val y = when {
            k <= 2222 -> -1.1063814 * x.pow(3) - 1.34811020 * x.pow(2) + 2.18555832 * x - 0.20219683
            k <= 4000 -> -0.9549476 * x.pow(3) - 1.37418593 * x.pow(2) + 2.09137015 * x - 0.16748867
            else -> 3.0817580 * x.pow(3) - 5.87338670 * x.pow(2) + 3.75112997 * x - 0.37001483
        }
        return x to y
    }

    private fun daylight(k: Double): Pair<Double, Double> {
        val x = if (k <= 7000) {
            -4.6070e9 / k.pow(3) + 2.9678e6 / k.pow(2) + 0.09911e3 / k + 0.244063
        } else {
            -2.0064e9 / k.pow(3) + 1.9018e6 / k.pow(2) + 0.24748e3 / k + 0.237040
        }
        return x to (-3.0 * x * x + 2.870 * x - 0.275)
    }

    /** Moves perpendicular to the locus in CIE 1960 uv, which is what "tint" means optically. */
    private fun offsetFromLocus(xy: Pair<Double, Double>, k: Double, duv: Double): Pair<Double, Double> {
        val (u, v) = toUv(xy)
        val (u2, v2) = toUv(chromaticity(k * 1.01))
        val du = u2 - u
        val dv = v2 - v
        val length = max(1e-12, kotlin.math.hypot(du, dv))
        // The locus runs toward lower u as K rises, so this normal points to higher v (green light).
        val nu = dv / length
        val nv = -du / length
        return fromUv((u + nu * duv) to (v + nv * duv))
    }

    private fun toUv(xy: Pair<Double, Double>): Pair<Double, Double> {
        val d = -2 * xy.first + 12 * xy.second + 3
        return (4 * xy.first / d) to (6 * xy.second / d)
    }

    private fun fromUv(uv: Pair<Double, Double>): Pair<Double, Double> {
        val d = 2 * uv.first - 8 * uv.second + 4
        return (3 * uv.first / d) to (2 * uv.second / d)
    }

    /**
     * White balance gains for a light source of [kelvin] and [tint].
     *
     * With a [calibration] the result is physically grounded. Without one, sRGB primaries stand in
     * for the sensor, and [anchor] (auto white balance's own answer) removes most of the error
     * because only the ratio between two temperatures is then taken from the stand-in.
     */
    fun gains(
        kelvin: Double,
        tint: Double,
        calibration: SensorColorCalibration? = null,
        anchor: WhiteBalanceAnchor? = null,
    ): RgbGains {
        if (calibration != null) return rawGains(kelvin, tint, calibration.at(kelvin)).normalized()
        val target = rawGains(kelvin, tint, Matrix3.XYZ_TO_SRGB)
        if (anchor == null) return target.normalized()
        val reference = rawGains(anchor.kelvin, 0.0, Matrix3.XYZ_TO_SRGB)
        return RgbGains(
            anchor.gains.red * target.red / reference.red,
            anchor.gains.green * target.green / reference.green,
            anchor.gains.blue * target.blue / reference.blue,
        ).normalized()
    }

    /** The temperature whose stand-in gains have the same red to blue ratio. Rough, but only used as an anchor. */
    fun estimateKelvin(gains: RgbGains): Double {
        val target = gains.red / gains.blue
        var low = MIN_KELVIN.toDouble()
        var high = MAX_KELVIN.toDouble()
        repeat(24) {
            val mid = (low + high) / 2
            val g = rawGains(mid, 0.0, Matrix3.XYZ_TO_SRGB)
            if (g.red / g.blue < target) low = mid else high = mid
        }
        return (low + high) / 2
    }

    private fun rawGains(kelvin: Double, tint: Double, matrix: Matrix3): RgbGains {
        val (x, y) = chromaticity(kelvin, tint)
        val neutral = matrix.times(x / y, 1.0, (1 - x - y) / y)
        // Very warm light falls outside sRGB, which would give a negative or infinite blue gain.
        fun gain(v: Double) = 1.0 / v.coerceAtLeast(0.05)
        return RgbGains(gain(neutral[0]), gain(neutral[1]), gain(neutral[2]))
    }
}
