package io.github.yada912.decam.core.edit

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** A block of pixels in the stored picture. */
data class PixelRect(val left: Int, val top: Int, val width: Int, val height: Int) {
    val right get() = left + width
    val bottom get() = top + height
}

/** Which way up the stored pixels are, as the EXIF number 1 to 8. */
class Upright(val exif: Int) {
    val sideways get() = exif in 5..8

    /** From a place in the upright picture to the place in the stored one. Both 0..1. Row by row. */
    val toStored: FloatArray = when (exif) {
        2 -> floatArrayOf(-1f, 0f, 1f, 0f, 1f, 0f, 0f, 0f, 1f)
        3 -> floatArrayOf(-1f, 0f, 1f, 0f, -1f, 1f, 0f, 0f, 1f)
        4 -> floatArrayOf(1f, 0f, 0f, 0f, -1f, 1f, 0f, 0f, 1f)
        5 -> floatArrayOf(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        6 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, 1f, 0f, 0f, 1f)
        7 -> floatArrayOf(0f, -1f, 1f, -1f, 0f, 1f, 0f, 0f, 1f)
        8 -> floatArrayOf(0f, -1f, 1f, 1f, 0f, 0f, 0f, 0f, 1f)
        else -> floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    }

    companion object {
        fun ofDegrees(degrees: Int) = Upright(when ((degrees % 360 + 360) % 360) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 })
    }
}

/**
 * Where each pixel of the result comes from. [width] and [height] are the size of the upright picture.
 * The way back from result to picture is one 3x3 matrix, followed by the bend of the lens.
 */
class EditGeometry(val width: Int, val height: Int, recipe: Recipe) {
    private val crop = recipe.crop
    private val turns = (crop.turns % 4 + 4) % 4
    private val turnedWidth = if (turns % 2 == 0) width else height
    private val turnedHeight = if (turns % 2 == 0) height else width
    private val bend = recipe[Dials.DISTORTION] / 100 * 0.25f

    val outWidth = (crop.width * turnedWidth).roundToInt().coerceAtLeast(16)
    val outHeight = (crop.height * turnedHeight).roundToInt().coerceAtLeast(16)

    /** From the result, 0..1 from the top left, to the upright picture before the lens bend. Row by row. */
    val matrix: FloatArray

    init {
        val w = turnedWidth.toDouble()
        val h = turnedHeight.toDouble()
        val a = Math.toRadians(-recipe[Dials.ANGLE].toDouble())
        // To pixels around the middle of the picture, turned, then to -1..1 of the whole picture.
        val place = doubleArrayOf(crop.width * w, 0.0, (crop.left - 0.5) * w, 0.0, crop.height * h, (crop.top - 0.5) * h, 0.0, 0.0, 1.0)
        val turn = doubleArrayOf(cos(a), -sin(a), 0.0, sin(a), cos(a), 0.0, 0.0, 0.0, 1.0)
        val centred = doubleArrayOf(2 / w, 0.0, 0.0, 0.0, 2 / h, 0.0, 0.0, 0.0, 1.0)
        val v = recipe[Dials.VERTICAL] / 100 * 0.35
        val u = recipe[Dials.HORIZONTAL] / 100 * 0.35
        val lean = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, u, v, 1.0)
        val flip = if (crop.flip) -0.5 else 0.5
        val unit = doubleArrayOf(flip, 0.0, 0.5, 0.0, 0.5, 0.5, 0.0, 0.0, 1.0)
        val back = when (turns) {
            1 -> doubleArrayOf(0.0, 1.0, 0.0, -1.0, 0.0, 1.0, 0.0, 0.0, 1.0)
            2 -> doubleArrayOf(-1.0, 0.0, 1.0, 0.0, -1.0, 1.0, 0.0, 0.0, 1.0)
            3 -> doubleArrayOf(0.0, -1.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
            else -> doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        }
        matrix = listOf(back, unit, lean, centred, turn, place).reduce(::times).let { m -> FloatArray(9) { m[it].toFloat() } }
    }

    /** x and y of a unit circle through the corners, and the strength of the bend. For the shader. */
    val lens: FloatArray = run {
        val diagonal = kotlin.math.hypot(width.toFloat(), height.toFloat())
        floatArrayOf(2 * width / diagonal, 2 * height / diagonal, bend)
    }

    fun toPicture(x: Float, y: Float): Point {
        val m = matrix
        val z = m[6] * x + m[7] * y + m[8]
        val dx = (m[0] * x + m[1] * y + m[2]) / z - 0.5f
        val dy = (m[3] * x + m[4] * y + m[5]) / z - 0.5f
        val k = bendAt(dx, dy)
        return Point(0.5f + dx * k, 0.5f + dy * k)
    }

    /** 1 at the corners when the bend is outward, so the picture always fills the frame. */
    private fun bendAt(dx: Float, dy: Float): Float {
        if (bend == 0f) return 1f
        val x = dx * lens[0]
        val y = dy * lens[1]
        return (1 + bend * (x * x + y * y)) / (1 + maxOf(bend, 0f))
    }

    /** The place in the result that shows [p], or null when it was cut off. */
    fun fromPicture(p: Point): Point {
        var x = p.x
        var y = p.y
        // The bend is gentle, so walking back a few times finds the place before it.
        repeat(8) {
            val k = bendAt(x - 0.5f, y - 0.5f)
            x = 0.5f + (p.x - 0.5f) / k
            y = 0.5f + (p.y - 0.5f) / k
        }
        val m = inverse(DoubleArray(9) { matrix[it].toDouble() })
        val z = m[6] * x + m[7] * y + m[8]
        return Point(((m[0] * x + m[1] * y + m[2]) / z).toFloat(), ((m[3] * x + m[4] * y + m[5]) / z).toFloat())
    }

    /**
     * The stored pixels needed to draw a part of the result, with [margin] more on each side.
     * [left] to [bottom] are 0..1 of the result. [also] are further places that the part needs, such as the source of a spot.
     */
    fun source(left: Float, top: Float, right: Float, bottom: Float, upright: Upright, margin: Int, also: List<Pair<Point, Float>> = emptyList()): PixelRect {
        val places = ArrayList<Point>()
        for (i in 0..8) for (j in 0..8) places += toPicture(left + (right - left) * i / 8, top + (bottom - top) * j / 8)
        val long = maxOf(width, height).toFloat()
        for ((p, r) in also) {
            places += Point(p.x - r * long / width, p.y - r * long / height)
            places += Point(p.x + r * long / width, p.y + r * long / height)
        }
        val m = upright.toStored
        val w = if (upright.sideways) height else width
        val h = if (upright.sideways) width else height
        val xs = places.map { (m[0] * it.x + m[1] * it.y + m[2]) * w }
        val ys = places.map { (m[3] * it.x + m[4] * it.y + m[5]) * h }
        val l = (floor(xs.min()).toInt() - margin).coerceIn(0, w - 1)
        val t = (floor(ys.min()).toInt() - margin).coerceIn(0, h - 1)
        val r = (ceil(xs.max()).toInt() + margin).coerceIn(l + 1, w)
        val b = (ceil(ys.max()).toInt() + margin).coerceIn(t + 1, h)
        return PixelRect(l, t, r - l, b - t)
    }

    /** Whether every part of the result has a picture behind it. */
    fun covers(): Boolean = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).all { (x, y) ->
        val p = toPicture(x, y)
        p.x in -EDGE..1 + EDGE && p.y in -EDGE..1 + EDGE
    }

    companion object {
        private const val EDGE = 1e-4f
        private const val SMALLEST = 0.05f

        /** Shrinks the crop around its middle until no empty corner shows. A middle that is itself empty moves inward. */
        fun fit(width: Int, height: Int, recipe: Recipe): Recipe {
            fun covered(r: Recipe) = EditGeometry(width, height, r).covers()
            if (covered(recipe)) return recipe
            val c = recipe.crop
            for (step in 0..10) {
                val cx = c.left + c.width / 2 + (0.5f - c.left - c.width / 2) * step / 10
                val cy = c.top + c.height / 2 + (0.5f - c.top - c.height / 2) * step / 10
                fun scaled(k: Float) = recipe.copy(crop = c.copy(left = cx - c.width * k / 2, top = cy - c.height * k / 2, width = c.width * k, height = c.height * k))
                var low = 0.25f
                var high = 1f
                if (!covered(scaled(low))) continue
                repeat(18) {
                    val mid = (low + high) / 2
                    if (covered(scaled(mid))) low = mid else high = mid
                }
                return scaled(low)
            }
            return recipe.copy(crop = c.copy(left = 0.45f, top = 0.45f, width = 0.1f, height = 0.1f))
        }

        /** Goes from the crop of [from] towards [crop] as far as the picture reaches. */
        fun drag(width: Int, height: Int, from: Recipe, crop: Crop): Recipe {
            fun at(t: Float) = from.copy(crop = crop.copy(
                left = from.crop.left + (crop.left - from.crop.left) * t, top = from.crop.top + (crop.top - from.crop.top) * t,
                width = from.crop.width + (crop.width - from.crop.width) * t, height = from.crop.height + (crop.height - from.crop.height) * t,
            ))
            fun good(r: Recipe) = r.crop.width >= SMALLEST && r.crop.height >= SMALLEST && EditGeometry(width, height, r).covers()
            if (good(at(1f))) return at(1f)
            var low = 0f
            var high = 1f
            repeat(12) {
                val mid = (low + high) / 2
                if (good(at(mid))) low = mid else high = mid
            }
            return at(low)
        }

        /** The largest crop with the shape [aspect], width over height, in the middle of the present one. Null frees it. */
        fun shaped(width: Int, height: Int, recipe: Recipe, aspect: Float?): Recipe {
            if (aspect == null) return recipe
            val c = recipe.crop
            val turned = if (c.turns % 2 == 0) width.toFloat() / height else height.toFloat() / width
            val share = aspect / turned // Width over height in units of the picture.
            val w = minOf(1f, share)
            val h = w / share
            val left = (c.left + c.width / 2 - w / 2).coerceIn(0f, 1 - w)
            val top = (c.top + c.height / 2 - h / 2).coerceIn(0f, 1 - h)
            return fit(width, height, recipe.copy(crop = c.copy(left = left, top = top, width = w, height = h)))
        }

        /** Turns the picture a quarter clockwise and takes the crop with it. */
        fun turned(recipe: Recipe): Recipe {
            val c = recipe.crop
            return recipe.copy(crop = c.copy(left = 1 - c.top - c.height, top = c.left, width = c.height, height = c.width, turns = (c.turns + 1) % 4))
        }

        internal fun times(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i ->
            (0..2).sumOf { a[i / 3 * 3 + it] * b[it * 3 + i % 3] }
        }

        internal fun inverse(m: DoubleArray): DoubleArray {
            val c = doubleArrayOf(
                m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4],
                m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5],
                m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3],
            )
            val det = m[0] * c[0] + m[1] * c[3] + m[2] * c[6]
            require(abs(det) > 1e-12) { "The matrix cannot be turned around" }
            return DoubleArray(9) { c[it] / det }
        }
    }
}
