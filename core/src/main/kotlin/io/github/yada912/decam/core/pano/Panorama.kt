package io.github.yada912.decam.core.pano

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
enum class PanoramaKind { SWEEP, SPHERE }

/** Unit quaternion. The camera's axes are the phone's: x right, y up, and it looks along -z. The world's z is up. */
data class Quat(val w: Double, val x: Double, val y: Double, val z: Double) {
    operator fun times(o: Quat) = Quat(
        w * o.w - x * o.x - y * o.y - z * o.z, w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x, w * o.z + x * o.y - y * o.x + z * o.w,
    )

    val inverse get() = Quat(w, -x, -y, -z)

    fun rotate(vx: Double, vy: Double, vz: Double): DoubleArray {
        val r = this * Quat(0.0, vx, vy, vz) * inverse
        return doubleArrayOf(r.x, r.y, r.z)
    }

    /** Degrees between two orientations. */
    fun angleTo(o: Quat): Double = Math.toDegrees(2 * acos(abs(w * o.w + x * o.x + y * o.y + z * o.z).coerceAtMost(1.0)))

    /** Row-major phone-to-world matrix. */
    fun toMatrix(): FloatArray {
        val (a, b, c) = Triple(rotate(1.0, 0.0, 0.0), rotate(0.0, 1.0, 0.0), rotate(0.0, 0.0, 1.0))
        return FloatArray(9) { i -> arrayOf(a, b, c)[i % 3][i / 3].toFloat() }
    }

    companion object {
        fun axis(degrees: Double, x: Double, y: Double, z: Double): Quat {
            val h = Math.toRadians(degrees) / 2
            return Quat(cos(h), x * sin(h), y * sin(h), z * sin(h))
        }

        /** Fine for the few milliseconds between two gyroscope samples. */
        fun blend(a: Quat, b: Quat, t: Double): Quat {
            val s = if (a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z < 0) -1 else 1
            val q = Quat(a.w + (s * b.w - a.w) * t, a.x + (s * b.x - a.x) * t, a.y + (s * b.y - a.y) * t, a.z + (s * b.z - a.z) * t)
            val n = sqrt(q.w * q.w + q.x * q.x + q.y * q.y + q.z * q.z)
            return Quat(q.w / n, q.x / n, q.y / n, q.z / n)
        }
    }
}

/** Where the camera looks, in degrees. [yaw] grows to the right, [pitch] upwards, [roll] clockwise. */
data class View(val yaw: Double, val pitch: Double, val roll: Double)

data class Lens(val focalPx: Double, val width: Int, val height: Int) {
    val horizontalFov get() = Math.toDegrees(2 * atan(width / 2.0 / focalPx))
    val verticalFov get() = Math.toDegrees(2 * atan(height / 2.0 / focalPx))
}

/** The part of the full sphere that a picture covers, in pixels, as Photo Sphere metadata wants it. */
data class SphereCrop(val fullWidth: Int, val left: Int, val top: Int, val width: Int, val height: Int) {
    val fullHeight get() = fullWidth / 2
}

object Orientation {
    fun view(q: Quat): View {
        val f = q.rotate(0.0, 0.0, -1.0)
        val up = q.rotate(0.0, 1.0, 0.0)
        val right = q.rotate(1.0, 0.0, 0.0)
        return View(
            Math.toDegrees(atan2(f[0], f[1])), Math.toDegrees(asin(f[2].coerceIn(-1.0, 1.0))), Math.toDegrees(atan2(-right[2], up[2])),
        )
    }

    fun direction(yaw: Double, pitch: Double): DoubleArray {
        val y = Math.toRadians(yaw)
        val p = Math.toRadians(pitch)
        return doubleArrayOf(sin(y) * cos(p), cos(y) * cos(p), sin(p))
    }

    /** Screen position 0..1 from the top left, or null when the direction is behind the camera. */
    fun project(q: Quat, lens: Lens, yaw: Double, pitch: Double): Pair<Float, Float>? {
        val d = direction(yaw, pitch)
        val c = q.inverse.rotate(d[0], d[1], d[2])
        if (c[2] > -0.2) return null
        return (0.5 + lens.focalPx * c[0] / -c[2] / lens.width).toFloat() to (0.5 - lens.focalPx * c[1] / -c[2] / lens.height).toFloat()
    }

    fun wrap(degrees: Double): Double = ((degrees + 180) % 360 + 360) % 360 - 180
}

/** Many directions on one screen. Working the matrix out once makes hundreds of dots cheap. */
class Projection(q: Quat, private val lens: Lens) {
    private val m = q.toMatrix()

    private fun right(d: FloatArray, i: Int) = m[0] * d[i] + m[3] * d[i + 1] + m[6] * d[i + 2]
    private fun up(d: FloatArray, i: Int) = m[1] * d[i] + m[4] * d[i + 1] + m[7] * d[i + 2]
    private fun ahead(d: FloatArray, i: Int) = -(m[2] * d[i] + m[5] * d[i + 1] + m[8] * d[i + 2])

    /** Calls [use] with the screen position, 0..1 from the top left, when the direction at [i] is on the screen or up to [margin] outside. */
    fun screen(d: FloatArray, i: Int, margin: Float = 0f, use: (x: Float, y: Float) -> Unit) {
        val z = ahead(d, i)
        if (z < 0.1f) return
        val x = (0.5 + lens.focalPx * right(d, i) / z / lens.width).toFloat()
        val y = (0.5 - lens.focalPx * up(d, i) / z / lens.height).toFloat()
        if (x >= -margin && y >= -margin && x <= 1 + margin && y <= 1 + margin) use(x, y)
    }

    /** Which way to turn: degrees to go, then right and up on the screen as a unit vector. Works behind the camera too. */
    fun way(d: FloatArray, i: Int = 0): Triple<Float, Float, Float> {
        val r = right(d, i)
        val u = up(d, i)
        val n = sqrt(r * r + u * u)
        val degrees = Math.toDegrees(atan2(n.toDouble(), ahead(d, i).toDouble())).toFloat()
        return if (n < 1e-5f) Triple(degrees, 1f, 0f) else Triple(degrees, r / n, u / n)
    }
}

enum class PanoramaHint { READY, TURN, SLOWER, HOLD_LEVEL, DONE }

/** Degrees. [yaw] is relative to the first frame. */
data class Target(val yaw: Double, val pitch: Double)

/** [quality] is 1 for a sharp frame and less for one that motion smears. */
data class GuideStep(val capture: Boolean, val hint: PanoramaHint, val progress: Float, val quality: Float = 1f)

/**
 * Decides which frames go into a panorama, so the person only has to turn. Frames are taken all the time:
 * the slower the turn, the closer together. All yaws are relative to the first frame, which sits in the
 * middle of the picture.
 */
class PanoramaGuide(private val kind: PanoramaKind, private val lens: Lens, private val sweepLimit: Double = 360.0) {
    private class Shot(val x: Float, val y: Float, val z: Float, var quality: Float)

    private var last: Quat? = null
    private var lastNs = 0L
    private var turned = 0.0
    private var previousYaw = 0.0
    private var reach = 0.0
    private var startPitch = 0.0
    private var shot = false
    private val shots = mutableListOf<Shot>()

    /** The way the person turns, 1 for right. */
    private var turning = 0
    private var travel = 0.0

    private val cells = if (kind == PanoramaKind.SPHERE) cells() else emptyList()
    private val rings = rings(lens)
    private val ringOf = IntArray(cells.size) { i -> rings.indices.minBy { abs(rings[it] - cells[i].pitch) } }
    private val missing = BooleanArray(cells.size) { true }
    private var directions = FloatArray(0)
    private var ring = rings.indexOf(0.0)
    private var chosen = -1

    /** World directions, three numbers each, that no frame has shown yet. A new array after every change. */
    var open = FloatArray(0)
        private set

    /** Where to point next, or null while the person may choose the side. */
    var next: Target? = null
        private set

    /** Yaw of the first frame in the world, which the canvas is turned by. */
    var heading: Double? = null
        private set

    /** [exposureNs] says how much a turn smears the picture. */
    fun step(q: Quat, ns: Long, exposureNs: Long = 0): GuideStep {
        val speed = last?.let { if (ns > lastNs) q.angleTo(it) / ((ns - lastNs) / 1e9) else 0.0 } ?: 0.0
        last = q
        lastNs = ns
        val view = Orientation.view(q)
        val start = heading ?: view.yaw.also {
            heading = it
            startPitch = view.pitch
            directions = FloatArray(cells.size * 3).also { d ->
                cells.forEachIndexed { i, c -> Orientation.direction(c.yaw + it, c.pitch).forEachIndexed { k, v -> d[i * 3 + k] = v.toFloat() } }
            }
            open = directions
        }
        val yaw = Orientation.wrap(view.yaw - start)
        val moved = Orientation.wrap(yaw - previousYaw)
        previousYaw = yaw
        // Near straight up a small tilt spins the yaw, which says nothing about where the person turns.
        if (abs(view.pitch) < 70) {
            travel = (travel * 0.9 + moved).coerceIn(-20.0, 20.0)
            if (abs(travel) > 2) turning = if (travel > 0) 1 else -1
        }
        val limit = speedLimit(exposureNs)
        val smear = speed * (if (exposureNs > 0) exposureNs / 1e9 else UNKNOWN_EXPOSURE)
        val quality = (1 / (1 + smear / SMEAR_DEGREES)).toFloat().coerceIn(0.35f, 1f)
        val spacing = lens.horizontalFov * (0.07 + 0.07 * (speed / limit).coerceAtMost(1.0))
        val usable = speed < limit * 1.5
        return if (kind == PanoramaKind.SWEEP) sweep(view, moved, speed > limit, usable, spacing, quality) else sphere(q, view, yaw, speed > limit, usable, spacing, quality)
    }

    private fun sweep(view: View, moved: Double, fast: Boolean, usable: Boolean, spacing: Double, quality: Float): GuideStep {
        turned += moved
        val capture = usable && (!shot || abs(turned - reach) >= spacing)
        if (capture) {
            reach = turned
            shot = true
        }
        next = if (abs(turned) < 3) null else Target(Orientation.wrap(turned + (if (turned > 0) 1 else -1) * lens.horizontalFov * 0.4), startPitch)
        val hint = when {
            abs(turned) >= sweepLimit -> PanoramaHint.DONE
            fast -> PanoramaHint.SLOWER
            abs(view.pitch - startPitch) > lens.verticalFov * 0.1 -> PanoramaHint.HOLD_LEVEL
            else -> PanoramaHint.TURN
        }
        return GuideStep(capture, hint, (abs(turned) / sweepLimit).toFloat().coerceAtMost(1f), quality)
    }

    private fun sphere(q: Quat, view: View, yaw: Double, fast: Boolean, usable: Boolean, spacing: Double, quality: Float): GuideStep {
        val f = q.rotate(0.0, 0.0, -1.0)
        val near = shots.maxByOrNull { it.x * f[0] + it.y * f[1] + it.z * f[2] }
        val away = near?.let { Math.toDegrees(acos((it.x * f[0] + it.y * f[1] + it.z * f[2]).coerceIn(-1.0, 1.0))) } ?: 360.0
        val aimed = next?.let { away > 1 && angle(view, yaw, it) < 3 } == true
        // A second look at a place that was smeared the first time is worth taking.
        val sharper = near != null && away < spacing / 2 && quality > near.quality + 0.25f
        val capture = usable && (away >= spacing || aimed || sharper)
        if (capture) {
            if (sharper) near!!.quality = quality else shots += Shot(f[0].toFloat(), f[1].toFloat(), f[2].toFloat(), quality)
            cover(q)
        }
        choose(view, yaw)
        val hint = if (next == null) PanoramaHint.DONE else if (fast) PanoramaHint.SLOWER else PanoramaHint.TURN
        return GuideStep(capture, hint, 1 - open.size / 3f / cells.size, quality)
    }

    private fun cover(q: Quat) {
        val p = Projection(q, lens)
        var left = 0
        for (i in cells.indices) {
            // Its edges are kept out of it, because joining moves a frame a little.
            if (missing[i]) p.screen(directions, i * 3) { x, y -> if (x in EDGE..1 - EDGE && y in EDGE..1 - EDGE) missing[i] = false }
            if (missing[i]) left++
        }
        if (left * 3 == open.size) return
        val o = FloatArray(left * 3)
        var n = 0
        for (i in cells.indices) if (missing[i]) {
            directions.copyInto(o, n, i * 3, i * 3 + 3)
            n += 3
        }
        open = o
    }

    /** Goes once round at one height before the next, and keeps to the side the person already turns to. */
    private fun choose(view: View, yaw: Double) {
        if (missing.indices.none { missing[it] && ringOf[it] == ring }) {
            ring = rings.indices.filter { r -> missing.indices.any { missing[it] && ringOf[it] == r } }
                .minByOrNull { abs(rings[it] - view.pitch) - (if (rings[it] > 0) 1 else 0) } ?: run {
                next = null
                return
            }
            chosen = -1
        }
        val side = if (turning == 0) 1 else turning
        fun cost(i: Int): Double {
            val d = Orientation.wrap(cells[i].yaw - yaw) * side
            val forward = if (d > -10) maxOf(d, 0.0) else d + 360
            return minOf(forward, abs(d) + 40)
        }
        var best = -1
        var least = Double.MAX_VALUE
        for (i in cells.indices) if (missing[i] && ringOf[i] == ring) {
            val c = cost(i) + abs(cells[i].pitch - rings[ring]) * 0.05
            if (c < least) {
                least = c
                best = i
            }
        }
        // Two places that are equally near must not make the arrow jump.
        if (chosen < 0 || !missing[chosen] || cost(chosen) > least + 12) chosen = best
        val cell = cells[chosen]
        val aim = Target(if (abs(rings[ring]) > 80) 0.0 else cell.yaw, rings[ring])
        // Seen from the ring it is still missing, so the phone was held askew. Then look straight at it.
        val d = Orientation.direction(aim.yaw + heading!!, aim.pitch)
        next = if (shots.any { it.x * d[0] + it.y * d[1] + it.z * d[2] > COS_NEAR }) cell else aim
    }

    private fun angle(view: View, yaw: Double, t: Target): Double {
        val a = Orientation.direction(yaw, view.pitch)
        val b = Orientation.direction(t.yaw, t.pitch)
        return Math.toDegrees(acos((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)))
    }

    companion object {
        /** Slower than this a frame counts as taken at rest. */
        const val STILL_SPEED = 6.0

        /** Faster than this picture and gyroscope no longer agree on the moment well enough to measure a lens. */
        const val MAX_MEASURE_SPEED = 45.0
        private const val SMEAR_DEGREES = 0.35
        private const val UNKNOWN_EXPOSURE = 1 / 60.0
        private const val EDGE = 0.08f
        private const val COS_NEAR = 0.9976f // 4 degrees

        /** Degrees a second that still give a sharp frame. */
        fun speedLimit(exposureNs: Long): Double = (SMEAR_DEGREES / (if (exposureNs > 0) exposureNs / 1e9 else UNKNOWN_EXPOSURE)).coerceIn(15.0, 60.0)

        /** Heights to go round at, so that the frames of one overlap those of the next by a third. Straight up and down are the last. */
        fun rings(lens: Lens): List<Double> {
            val step = lens.verticalFov * 0.66
            val up = generateSequence(step) { it + step }.takeWhile { it < 90 - step * 0.35 }.toList()
            return listOf(-90.0) + up.reversed().map { -it } + 0.0 + up + 90.0
        }

        /** Points about six degrees apart, all over the sphere. */
        fun cells(): List<Target> = (-90..90 step 6).flatMap { pitch ->
            val count = (60 * cos(Math.toRadians(pitch.toDouble()))).roundToInt().coerceAtLeast(1)
            List(count) { Target(Orientation.wrap(it * 360.0 / count), pitch.toDouble()) }
        }
    }
}

object PanoramaCanvas {
    /** One picture pixel per camera pixel in the middle of the view, unless memory says less. */
    fun plan(kind: PanoramaKind, lens: Lens, maxPixels: Long, pitch: Double = 0.0): SphereCrop {
        val natural = 2 * PI * lens.focalPx
        // A sweep only needs a band as tall as one frame, with room for an unsteady hand.
        val band = if (kind == PanoramaKind.SPHERE) 180.0 else (lens.verticalFov * 1.25).coerceAtMost(180.0)
        val limit = sqrt(maxPixels * 360.0 / band)
        val width = (minOf(natural, limit, 12_000.0) / 16).toInt() * 16
        val middle = ((90 - pitch) / 180 * (width / 2)).roundToInt()
        val height = ((band / 360 * width).roundToInt() and 1.inv()).coerceAtMost(width / 2)
        return SphereCrop(width, 0, (middle - height / 2).coerceIn(0, width / 2 - height), width, height)
    }
}
