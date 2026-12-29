package io.github.yada912.decam.core.edit

import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.color.FlatCurve
import io.github.yada912.decam.core.color.WhiteBalance
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** What the camera noted when it took the picture. Null means that the file does not say. */
data class Shot(val iso: Int? = null, val exposureSeconds: Double? = null, val kelvin: Double? = null, val aperture: Double? = null)

/**
 * The colour side of a [Recipe], worked out once per change and then used by the GPU for every pixel:
 * a gain for each channel in linear light, one curve per channel, and a table for everything that mixes channels.
 */
object Develop {
    const val CURVE_POINTS = 1024
    const val LUT_POINTS = 33
    private const val DEFAULT_KELVIN = 5500.0

    /** ISO, shutter and exposure all do one thing to a finished picture: they multiply its light. */
    fun stops(r: Recipe): Float = r[Dials.ISO] + r[Dials.SHUTTER] + r[Dials.EXPOSURE]

    fun gains(r: Recipe, shot: Shot = Shot()): FloatArray {
        val light = 2f.pow(stops(r))
        val wb = whiteBalance(r[Dials.WARMTH], r[Dials.TINT], shot)
        return FloatArray(3) { wb[it] * light }
    }

    fun kelvin(warmth: Float, shot: Shot): Double {
        val base = shot.kelvin ?: DEFAULT_KELVIN
        return (1e6 / (1e6 / base - warmth).coerceAtLeast(1e6 / WhiteBalance.MAX_KELVIN)).coerceIn(WhiteBalance.MIN_KELVIN.toDouble(), WhiteBalance.MAX_KELVIN.toDouble())
    }

    fun warmth(kelvin: Double, shot: Shot): Float = (1e6 / (shot.kelvin ?: DEFAULT_KELVIN) - 1e6 / kelvin).toFloat()

    /** Gains that move the light's colour and leave the brightness of grey alone. */
    fun whiteBalance(warmth: Float, tint: Float, shot: Shot): FloatArray {
        if (warmth == 0f && tint == 0f) return floatArrayOf(1f, 1f, 1f)
        val before = WhiteBalance.gains(kelvin(0f, shot), 0.0)
        val after = WhiteBalance.gains(kelvin(warmth, shot), tint.toDouble())
        val g = doubleArrayOf(after.red / before.red, after.green / before.green, after.blue / before.blue)
        val y = 0.2126 * g[0] + 0.7152 * g[1] + 0.0722 * g[2]
        return FloatArray(3) { (g[it] / y).toFloat() }
    }

    /** Red, green and blue in turn for each of [CURVE_POINTS] places, or null when the curve is a straight line. */
    fun curves(r: Recipe): FloatArray? {
        val contrast = r[Dials.CONTRAST] / 100
        val whites = r[Dials.WHITES] / 100
        val blacks = r[Dials.BLACKS] / 100
        val drawn = r.curves.filterValues { it.size >= 2 && it != STRAIGHT }
        if (contrast == 0f && whites == 0f && blacks == 0f && drawn.isEmpty()) return null
        val all = drawn[Channel.ALL]?.let(::SmoothCurve)
        val each = listOf(Channel.RED, Channel.GREEN, Channel.BLUE).map { c -> drawn[c]?.let(::SmoothCurve) }
        val out = FloatArray(CURVE_POINTS * 3)
        for (i in 0 until CURVE_POINTS) {
            var v = i / (CURVE_POINTS - 1f)
            v = contrast(v, contrast)
            v += whites * 0.2f * v * v * v + blacks * 0.15f * (1 - v) * (1 - v) * (1 - v)
            v = v.coerceIn(0f, 1f)
            all?.let { v = it.at(v) }
            for (c in 0..2) out[i * 3 + c] = each[c]?.at(v) ?: v
        }
        return out
    }

    fun contrast(v: Float, amount: Float): Float =
        if (amount >= 0) v + (v * v * (3 - 2 * v) - v) * amount else v + (0.5f + (v - 0.5f) * 0.4f - v) * -amount

    /** The table for style, saturation, mixer, grading and [lut], or null when none of them does anything. */
    fun table(r: Recipe, lut: CubeLut? = null): CubeLut? {
        val style = r.style.takeIf { it.changesColor }
        val vibrance = r[Dials.VIBRANCE] / 100
        val saturation = r[Dials.SATURATION] / 100
        val mixer = Mixer(r).takeIf { it.active }
        val grading = Grading(r).takeIf { it.active }
        val look = lut?.takeIf { r.lutStrength > 0 }
        if (style == null && vibrance == 0f && saturation == 0f && mixer == null && grading == null && look == null) return null
        val c = FloatArray(3)
        val scratch = FloatArray(3)
        return CubeLut.generate(LUT_POINTS, "Edit") { red, green, blue ->
            c[0] = red
            c[1] = green
            c[2] = blue
            style?.apply(c[0], c[1], c[2])?.let { (x, y, z) ->
                c[0] = x
                c[1] = y
                c[2] = z
            }
            if (vibrance != 0f || saturation != 0f) saturate(c, vibrance, saturation)
            mixer?.apply(c)
            grading?.apply(c)
            look?.let {
                it.sample(c[0], c[1], c[2], scratch)
                for (i in 0..2) c[i] += (scratch[i] - c[i]) * r.lutStrength
            }
            Triple(c[0].coerceIn(0f, 1f), c[1].coerceIn(0f, 1f), c[2].coerceIn(0f, 1f))
        }
    }

    /** Vibrance leaves strong colours and skin mostly alone. Saturation treats all alike. */
    private fun saturate(c: FloatArray, vibrance: Float, saturation: Float) {
        val y = luma(c)
        val chroma = maxOf(c[0], c[1], c[2]) - minOf(c[0], c[1], c[2])
        val skin = if (c[0] > c[1] && c[1] > c[2]) 0.5f else 1f
        val k = (1 + saturation) * (1 + vibrance * (1 - chroma) * (if (vibrance > 0) skin else 1f))
        for (i in 0..2) c[i] = y + (c[i] - y) * k
    }

    private class Mixer(r: Recipe) {
        val hue = FloatArray(8) { r[Dials.mixHue(Band.entries[it])] / 100 * 30 }
        val saturation = FloatArray(8) { r[Dials.mixSaturation(Band.entries[it])] / 100 }
        val light = FloatArray(8) { r[Dials.mixLight(Band.entries[it])] / 100 }
        val active = (hue + saturation + light).any { it != 0f }

        fun apply(c: FloatArray) {
            val max = maxOf(c[0], c[1], c[2])
            val chroma = max - minOf(c[0], c[1], c[2])
            if (chroma < 1e-4f) return
            val h = hueOf(c)
            // Two neighbouring bands share every hue, so there is no edge between them.
            val next = Band.entries.indexOfFirst { it.hue > h }.let { if (it < 0) 0 else it }
            val here = (next + 7) % 8
            val a = Band.entries[here].hue
            val b = Band.entries[next].hue.let { if (it <= a) it + 360 else it }
            val t = ((h - a) / (b - a)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
            fun mix(v: FloatArray) = v[here] + (v[next] - v[here]) * t
            val y = luma(c)
            val shift = mix(hue)
            if (shift != 0f) {
                val pure = pureHue(h + shift)
                for (i in 0..2) c[i] = max - chroma + pure[i] * chroma
                val moved = luma(c)
                for (i in 0..2) c[i] += y - moved
            }
            val k = 1 + mix(saturation)
            // Greys have no hue to speak of, so brightness fades in with the colour.
            val lift = 1 + 0.6f * mix(light) * (chroma * 3).coerceAtMost(1f)
            for (i in 0..2) c[i] = (y + (c[i] - y) * k) * lift
        }
    }

    private class Grading(r: Recipe) {
        private val tint = Zone.entries.map { z ->
            val pure = pureHue(r[Dials.gradeHue(z)])
            val y = luma(pure)
            val s = r[Dials.gradeSaturation(z)] / 100 * 0.3f
            FloatArray(3) { (pure[it] - y) * s }
        }
        private val light = Zone.entries.map { r[Dials.gradeLight(it)] / 100 * 0.35f }
        private val middle = 0.5f - r[Dials.GRADE_BALANCE] / 100 * 0.25f
        private val overlap = 0.15f + r[Dials.GRADE_BLEND] / 100 * 0.35f
        val active = tint.any { t -> t.any { it != 0f } } || light.any { it != 0f }

        fun apply(c: FloatArray) {
            val y = luma(c)
            val low = 1 - smoothstep(middle - overlap, middle + overlap * 0.4f, y)
            val high = smoothstep(middle - overlap * 0.4f, middle + overlap, y)
            val weights = floatArrayOf(low, (1 - low - high).coerceAtLeast(0f), high, 1f)
            // Pure black and pure white stay clean.
            val room = (4 * y * (1 - y)).coerceIn(0f, 1f).pow(0.5f)
            for (z in weights.indices) {
                val w = weights[z]
                for (i in 0..2) c[i] += tint[z][i] * w * room + c[i] * light[z] * w
            }
        }
    }

    internal val STRAIGHT = listOf(Point(0f, 0f), Point(1f, 1f))

    internal fun luma(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]

    internal fun hueOf(c: FloatArray): Float {
        val max = maxOf(c[0], c[1], c[2])
        val d = max - minOf(c[0], c[1], c[2])
        if (d == 0f) return 0f
        val h = when (max) {
            c[0] -> (c[1] - c[2]) / d
            c[1] -> 2 + (c[2] - c[0]) / d
            else -> 4 + (c[0] - c[1]) / d
        } * 60
        return if (h < 0) h + 360 else h
    }

    /** The full-strength colour of a hue in degrees. */
    fun pureHue(degrees: Float): FloatArray {
        val h = (degrees % 360 + 360) % 360 / 60
        fun channel(offset: Float): Float = (abs((h + offset) % 6 - 3) - 1).coerceIn(0f, 1f)
        return floatArrayOf(channel(0f), channel(4f), channel(2f))
    }

    internal fun smoothstep(a: Float, b: Float, v: Float): Float {
        val t = ((v - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** What a dial reads in words a photographer uses. */
    fun describe(dial: Dial, value: Float, shot: Shot = Shot()): String = when {
        dial == Dials.ISO && shot.iso != null -> "${niceIso(shot.iso * 2.0.pow(value.toDouble()))}"
        dial == Dials.SHUTTER && shot.exposureSeconds != null -> shutterText(shot.exposureSeconds * 2.0.pow(value.toDouble()))
        dial == Dials.WARMTH && shot.kelvin != null -> "${(kelvin(value, shot) / 10).roundToInt() * 10} K"
        dial.unit == DialUnit.STOPS -> signed(value, 2)
        dial.unit == DialUnit.DEGREES -> if (dial.max > 90) "${value.roundToInt()}°" else signed(value, 1) + "°"
        dial.unit == DialUnit.PIXELS -> decimals(value, 1)
        dial.min < 0 -> signed(value, 0)
        else -> "${value.roundToInt()}"
    }

    /** The dial value for a typed number, in the same words as [describe]. Null when it makes no sense. */
    fun read(dial: Dial, text: String, shot: Shot = Shot()): Float? {
        val t = text.trim().removeSuffix("%").removeSuffix("°").removeSuffix("K").removeSuffix("s").trim().replace(',', '.')
        val parts = t.split('/')
        val number = (if (parts.size == 2) (parts[0].toDoubleOrNull() ?: return null) / (parts[1].toDoubleOrNull() ?: return null) else t.toDoubleOrNull())
            ?.takeIf { it.isFinite() } ?: return null
        val value = when {
            dial == Dials.ISO && shot.iso != null -> if (number > 0) ln(number / shot.iso) / ln(2.0) else return null
            dial == Dials.SHUTTER && shot.exposureSeconds != null -> if (number > 0) ln(number / shot.exposureSeconds) / ln(2.0) else return null
            dial == Dials.WARMTH && shot.kelvin != null -> if (number >= 1000) warmth(number, shot).toDouble() else return null
            else -> number
        }
        return value.toFloat().coerceIn(dial.min, dial.max)
    }

    private fun niceIso(iso: Double): Int = if (iso < 1000) iso.roundToInt() else (iso / 10).roundToInt() * 10

    private fun shutterText(seconds: Double) = if (seconds < 0.3) "1/${(1 / seconds).roundToInt()}" else "${decimals(seconds.toFloat(), 1)}s"

    private fun signed(v: Float, digits: Int) = (if (v > 0) "+" else "") + decimals(v, digits)

    private fun decimals(v: Float, digits: Int): String {
        val text = java.lang.String.format(java.util.Locale.ROOT, "%.${digits}f", v)
        return if (text.trimStart('-').all { it == '0' || it == '.' }) text.trimStart('-') else text
    }

    fun toLinear(v: Float): Float = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    fun toDisplay(v: Float): Float = FlatCurve.srgbEncode(v.toDouble()).toFloat()
}

/** A curve through its points that never overshoots them (monotone cubic, Fritsch and Carlson). */
class SmoothCurve(points: List<Point>) {
    private val p = points.sortedBy { it.x }.distinctBy { it.x }
    private val slope: FloatArray

    init {
        require(p.isNotEmpty())
        val n = p.size
        slope = FloatArray(n)
        if (n > 1) {
            val d = FloatArray(n - 1) { (p[it + 1].y - p[it].y) / (p[it + 1].x - p[it].x) }
            slope[0] = d[0]
            slope[n - 1] = d[n - 2]
            for (i in 1 until n - 1) slope[i] = if (d[i - 1] * d[i] <= 0) 0f else (d[i - 1] + d[i]) / 2
            for (i in 0 until n - 1) {
                if (d[i] == 0f) {
                    slope[i] = 0f
                    slope[i + 1] = 0f
                } else {
                    val a = slope[i] / d[i]
                    val b = slope[i + 1] / d[i]
                    val s = a * a + b * b
                    if (s > 9) {
                        val t = 3 / kotlin.math.sqrt(s)
                        slope[i] = t * a * d[i]
                        slope[i + 1] = t * b * d[i]
                    }
                }
            }
        }
    }

    fun at(x: Float): Float {
        if (x <= p.first().x) return p.first().y.coerceIn(0f, 1f)
        if (x >= p.last().x) return p.last().y.coerceIn(0f, 1f)
        val i = p.indexOfLast { it.x <= x }
        val h = p[i + 1].x - p[i].x
        val t = (x - p[i].x) / h
        val t2 = t * t
        val t3 = t2 * t
        val y = (2 * t3 - 3 * t2 + 1) * p[i].y + (t3 - 2 * t2 + t) * h * slope[i] + (-2 * t3 + 3 * t2) * p[i + 1].y + (t3 - t2) * h * slope[i + 1]
        return y.coerceIn(0f, 1f)
    }
}

/**
 * The large shapes of light in a picture, with its edges kept (a guided filter by He, Sun and Tang).
 * Highlights, shadows, clarity and dehaze follow these shapes, so they do not flatten fine detail or draw halos.
 * The shape at a pixel is a * brightness + b, with a and b read smoothly from this small map.
 */
class LightMap(val width: Int, val height: Int, val ab: FloatArray) {
    companion object {
        const val SIZE = 256

        /** [luma] is display brightness 0..1, row by row. */
        fun of(luma: FloatArray, width: Int, height: Int, radius: Int = maxOf(width, height) / 24, epsilon: Float = 0.006f): LightMap {
            require(luma.size == width * height)
            val r = radius.coerceAtLeast(1)
            val mean = blur(luma, width, height, r)
            val square = blur(FloatArray(luma.size) { luma[it] * luma[it] }, width, height, r)
            val a = FloatArray(luma.size) {
                val variance = (square[it] - mean[it] * mean[it]).coerceAtLeast(0f)
                variance / (variance + epsilon)
            }
            val b = FloatArray(luma.size) { mean[it] * (1 - a[it]) }
            val sa = blur(a, width, height, r)
            val sb = blur(b, width, height, r)
            return LightMap(width, height, FloatArray(luma.size * 2) { if (it % 2 == 0) sa[it / 2] else sb[it / 2] })
        }

        private fun blur(v: FloatArray, w: Int, h: Int, r: Int): FloatArray {
            val across = FloatArray(v.size)
            for (y in 0 until h) line(v, across, y * w, 1, w, r)
            val out = FloatArray(v.size)
            for (x in 0 until w) line(across, out, x, w, h, r)
            return out
        }

        private fun line(from: FloatArray, to: FloatArray, start: Int, step: Int, n: Int, r: Int) {
            var sum = 0.0
            var count = 0
            for (i in 0..minOf(r, n - 1)) {
                sum += from[start + i * step]
                count++
            }
            for (i in 0 until n) {
                to[start + i * step] = (sum / count).toFloat()
                if (i + r + 1 < n) {
                    sum += from[start + (i + r + 1) * step]
                    count++
                }
                if (i - r >= 0) {
                    sum -= from[start + (i - r) * step]
                    count--
                }
            }
        }
    }
}

/** Draws up to four masks into the four channels of one small picture. */
object MaskPainter {
    fun paint(masks: List<Mask>, width: Int, height: Int): ByteArray {
        val out = ByteArray(width * height * 4)
        masks.take(Recipe.MAX_MASKS).forEachIndexed { channel, mask ->
            val area = area(mask, width, height)
            for (i in area.indices) {
                val v = if (mask.invert) 1 - area[i] else area[i]
                out[i * 4 + channel] = (v.coerceIn(0f, 1f) * 255 + 0.5f).toInt().toByte()
            }
        }
        return out
    }

    private fun area(m: Mask, w: Int, h: Int): FloatArray = when (m.kind) {
        MaskKind.LINEAR -> {
            // Measured in pixels, so the edge stands at a right angle to the line on a picture of any shape.
            val dx = (m.to.x - m.from.x) * w
            val dy = (m.to.y - m.from.y) * h
            val length = (dx * dx + dy * dy).coerceAtLeast(1e-3f)
            fill(w, h) { x, y -> 1 - Develop.smoothstep(0f, 1f, ((x - m.from.x * w) * dx + (y - m.from.y * h) * dy) / length) }
        }
        MaskKind.RADIAL -> {
            val rx = (abs(m.to.x - m.from.x) * w).coerceAtLeast(1f)
            val ry = (abs(m.to.y - m.from.y) * h).coerceAtLeast(1f)
            val inner = (1 - m.feather).coerceIn(0f, 0.99f)
            fill(w, h) { x, y ->
                val a = (x - m.from.x * w) / rx
                val b = (y - m.from.y * h) / ry
                1 - Develop.smoothstep(inner, 1f, kotlin.math.sqrt(a * a + b * b))
            }
        }
        MaskKind.BRUSH -> FloatArray(w * h).also { area -> m.strokes.forEach { stroke(area, w, h, it, m.feather) } }
    }

    private inline fun fill(w: Int, h: Int, value: (Float, Float) -> Float) = FloatArray(w * h).also {
        for (y in 0 until h) for (x in 0 until w) it[y * w + x] = value(x + 0.5f, y + 0.5f)
    }

    private fun stroke(area: FloatArray, w: Int, h: Int, s: Stroke, feather: Float) {
        val r = (s.radius * maxOf(w, h)).coerceAtLeast(0.75f)
        val inner = r * (1 - feather).coerceIn(0f, 0.95f)
        val points = if (s.points.size == 1) s.points + s.points else s.points
        // One stroke is painted as a whole first. Its pieces overlap, and must not add up or show joints.
        val piece = HashMap<Int, Float>()
        for ((p, q) in points.zipWithNext()) {
            val ax = p.x * w
            val ay = p.y * h
            val bx = q.x * w
            val by = q.y * h
            val length = (bx - ax) * (bx - ax) + (by - ay) * (by - ay)
            for (y in floor(minOf(ay, by) - r).toInt().coerceAtLeast(0)..ceil(maxOf(ay, by) + r).toInt().coerceAtMost(h - 1)) {
                for (x in floor(minOf(ax, bx) - r).toInt().coerceAtLeast(0)..ceil(maxOf(ax, bx) + r).toInt().coerceAtMost(w - 1)) {
                    val px = x + 0.5f - ax
                    val py = y + 0.5f - ay
                    val t = if (length == 0f) 0f else ((px * (bx - ax) + py * (by - ay)) / length).coerceIn(0f, 1f)
                    val d = kotlin.math.hypot(px - t * (bx - ax), py - t * (by - ay))
                    if (d >= r) continue
                    val v = 1 - Develop.smoothstep(inner, r, d)
                    piece.merge(y * w + x, v, ::maxOf)
                }
            }
        }
        for ((i, v) in piece) area[i] = if (s.erase) area[i] * (1 - v) else maxOf(area[i], v)
    }
}
