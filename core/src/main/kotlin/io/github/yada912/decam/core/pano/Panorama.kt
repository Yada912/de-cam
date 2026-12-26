package io.github.yada912.decam.core.pano

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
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

enum class PanoramaHint { READY, TURN, SLOWER, HOLD_LEVEL, HOLD_STILL, DONE }

data class Target(val yaw: Double, val pitch: Double, val done: Boolean = false)

data class GuideStep(val capture: Boolean, val hint: PanoramaHint, val progress: Float)

/**
 * Decides which frames go into a panorama, so the person only has to turn.
 * All yaws are relative to the first frame, which sits in the middle of the picture.
 */
class PanoramaGuide(private val kind: PanoramaKind, private val lens: Lens, private val sweepLimit: Double = 360.0) {
    private var last: Quat? = null
    private var lastNs = 0L
    private var lastShot: View? = null
    private var turned = 0.0
    private var previousYaw = 0.0
    private var reach = 0.0
    private var startPitch = 0.0

    var targets: List<Target> = if (kind == PanoramaKind.SPHERE) sphereTargets(lens) else emptyList()
        private set

    /** Yaw of the first frame in the world, which the canvas is turned by. */
    var heading: Double? = null
        private set

    fun step(q: Quat, ns: Long): GuideStep {
        val speed = last?.let { if (ns > lastNs) q.angleTo(it) / ((ns - lastNs) / 1e9) else 0.0 } ?: 0.0
        last = q
        lastNs = ns
        val view = Orientation.view(q)
        val start = heading ?: view.yaw.also {
            heading = it
            startPitch = view.pitch
        }
        val yaw = Orientation.wrap(view.yaw - start)
        return if (kind == PanoramaKind.SWEEP) sweep(view, yaw, speed) else sphere(q, start, speed)
    }

    private fun sweep(view: View, yaw: Double, speed: Double): GuideStep {
        turned += Orientation.wrap(yaw - previousYaw)
        previousYaw = yaw
        val shot = lastShot
        val spacing = lens.horizontalFov * 0.12
        val far = shot == null || abs(turned - reach) >= spacing
        val capture = far && speed < MAX_SWEEP_SPEED
        if (capture) {
            reach = turned
            lastShot = view
        }
        val hint = when {
            abs(turned) >= sweepLimit -> PanoramaHint.DONE
            speed > MAX_SWEEP_SPEED * 0.8 -> PanoramaHint.SLOWER
            abs(view.pitch - startPitch) > lens.verticalFov * 0.12 -> PanoramaHint.HOLD_LEVEL
            else -> PanoramaHint.TURN
        }
        return GuideStep(capture, hint, (abs(turned) / sweepLimit).toFloat().coerceAtMost(1f))
    }

    private fun sphere(q: Quat, start: Double, speed: Double): GuideStep {
        val f = q.rotate(0.0, 0.0, -1.0)
        val near = targets.withIndex().filter { !it.value.done }.minByOrNull { angle(f, it.value, start) }
            ?: return GuideStep(false, PanoramaHint.DONE, 1f)
        val close = angle(f, near.value, start) < AIM_DEGREES
        val capture = close && speed < STILL_SPEED
        if (capture) targets = targets.mapIndexed { i, t -> if (i == near.index) t.copy(done = true) else t }
        val done = targets.count { it.done }
        val hint = if (done == targets.size) PanoramaHint.DONE else if (close && !capture) PanoramaHint.HOLD_STILL else PanoramaHint.TURN
        return GuideStep(capture, hint, done.toFloat() / targets.size)
    }

    private fun angle(f: DoubleArray, t: Target, start: Double): Double {
        val d = Orientation.direction(t.yaw + start, t.pitch)
        return Math.toDegrees(acos((f[0] * d[0] + f[1] * d[1] + f[2] * d[2]).coerceIn(-1.0, 1.0)))
    }

    companion object {
        /** Faster than this a phone's rolling shutter bends upright lines. */
        const val MAX_SWEEP_SPEED = 45.0
        const val AIM_DEGREES = 2.5
        const val STILL_SPEED = 6.0

        /** Rings of dots whose pictures overlap by a third, closing with one straight up and one straight down. */
        fun sphereTargets(lens: Lens): List<Target> {
            val stepV = lens.verticalFov * 0.66
            val stepH = lens.horizontalFov * 0.66
            val rings = ceil((90 - lens.verticalFov * 0.4) / stepV).toInt().coerceAtLeast(1)
            return buildList {
                fun ring(pitch: Double) {
                    val count = ceil(360 * cos(Math.toRadians(pitch)) / stepH).toInt().coerceAtLeast(3)
                    repeat(count) { add(Target(Orientation.wrap(it * 360.0 / count), pitch)) }
                }
                ring(0.0)
                for (i in 1..rings) if (i * stepV < 90 - stepV * 0.35) {
                    ring(i * stepV)
                    ring(-i * stepV)
                }
                add(Target(0.0, 90.0))
                add(Target(0.0, -90.0))
            }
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
