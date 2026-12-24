package io.github.yada912.decam.core.color

import java.io.BufferedReader
import java.io.Reader
import kotlin.math.floor
import kotlin.math.roundToInt

class CubeParseException(val line: Int, message: String) : Exception("Line $line: $message")

/**
 * A 3D LUT. [data] holds RGB triples with red changing fastest, which is both the .cube order and
 * the order glTexImage3D expects, so it uploads without being rearranged.
 */
class CubeLut(
    val title: String?,
    val size: Int,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
    val data: FloatArray,
) {
    init {
        require(data.size == size * size * size * 3) { "LUT data does not match size $size" }
    }

    private fun at(r: Int, g: Int, b: Int, c: Int): Float = data[((b * size + g) * size + r) * 3 + c]

    /**
     * Tetrahedral lookup. The shader does the same maths. Trilinear sampling would put a colour
     * cast on greys, because it mixes in corners that lie off the neutral axis.
     */
    fun sample(red: Float, green: Float, blue: Float, out: FloatArray = FloatArray(3)): FloatArray {
        val n = size - 1
        fun coordinate(v: Float, axis: Int) =
            ((v - domainMin[axis]) / (domainMax[axis] - domainMin[axis])).coerceIn(0f, 1f) * n
        val r = coordinate(red, 0)
        val g = coordinate(green, 1)
        val b = coordinate(blue, 2)
        val r0 = floor(r).toInt().coerceAtMost(n - 1)
        val g0 = floor(g).toInt().coerceAtMost(n - 1)
        val b0 = floor(b).toInt().coerceAtMost(n - 1)
        val fr = r - r0
        val fg = g - g0
        val fb = b - b0
        for (c in 0..2) {
            val c000 = at(r0, g0, b0, c)
            val c111 = at(r0 + 1, g0 + 1, b0 + 1, c)
            out[c] = if (fr > fg) {
                if (fg > fb) {
                    (1 - fr) * c000 + (fr - fg) * at(r0 + 1, g0, b0, c) + (fg - fb) * at(r0 + 1, g0 + 1, b0, c) + fb * c111
                } else if (fr > fb) {
                    (1 - fr) * c000 + (fr - fb) * at(r0 + 1, g0, b0, c) + (fb - fg) * at(r0 + 1, g0, b0 + 1, c) + fg * c111
                } else {
                    (1 - fb) * c000 + (fb - fr) * at(r0, g0, b0 + 1, c) + (fr - fg) * at(r0 + 1, g0, b0 + 1, c) + fg * c111
                }
            } else {
                if (fb > fg) {
                    (1 - fb) * c000 + (fb - fg) * at(r0, g0, b0 + 1, c) + (fg - fr) * at(r0, g0 + 1, b0 + 1, c) + fr * c111
                } else if (fb > fr) {
                    (1 - fg) * c000 + (fg - fb) * at(r0, g0 + 1, b0, c) + (fb - fr) * at(r0, g0 + 1, b0 + 1, c) + fr * c111
                } else {
                    (1 - fg) * c000 + (fg - fr) * at(r0, g0 + 1, b0, c) + (fr - fb) * at(r0 + 1, g0 + 1, b0, c) + fb * c111
                }
            }
        }
        return out
    }

    /** Shrinks a large LUT for a modest GPU. 65 points use 8 times the texture cache of 33. */
    fun resampled(newSize: Int): CubeLut {
        require(newSize in 2..MAX_SIZE)
        if (newSize == size) return this
        val result = FloatArray(newSize * newSize * newSize * 3)
        val scratch = FloatArray(3)
        var i = 0
        fun value(index: Int, axis: Int) =
            domainMin[axis] + (domainMax[axis] - domainMin[axis]) * index / (newSize - 1)
        for (b in 0 until newSize) for (g in 0 until newSize) for (r in 0 until newSize) {
            sample(value(r, 0), value(g, 1), value(b, 2), scratch)
            scratch.copyInto(result, i)
            i += 3
        }
        return CubeLut(title, newSize, domainMin, domainMax, result)
    }

    fun toCubeText(): String = buildString {
        title?.let { append("TITLE \"").append(it).append("\"\n") }
        append("LUT_3D_SIZE ").append(size).append('\n')
        append("DOMAIN_MIN ").append(domainMin.joinToString(" ")).append('\n')
        append("DOMAIN_MAX ").append(domainMax.joinToString(" ")).append('\n')
        for (i in data.indices step 3) {
            append(data[i]).append(' ').append(data[i + 1]).append(' ').append(data[i + 2]).append('\n')
        }
    }

    companion object {
        /** 65 is the largest size in common use. The cap stops a hostile file exhausting memory. */
        const val MAX_SIZE = 65

        fun identity(size: Int): CubeLut = generate(size, "Identity") { r, g, b -> Triple(r, g, b) }

        fun generate(size: Int, title: String, f: (Float, Float, Float) -> Triple<Float, Float, Float>): CubeLut {
            val data = FloatArray(size * size * size * 3)
            var i = 0
            val n = (size - 1).toFloat()
            for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
                val (x, y, z) = f(r / n, g / n, b / n)
                data[i++] = x
                data[i++] = y
                data[i++] = z
            }
            return CubeLut(title, size, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), data)
        }

        fun parse(reader: Reader): CubeLut {
            val input = if (reader is BufferedReader) reader else BufferedReader(reader)
            var title: String? = null
            var size = 0
            var min = floatArrayOf(0f, 0f, 0f)
            var max = floatArrayOf(1f, 1f, 1f)
            var data = FloatArray(0)
            var count = 0
            var lineNo = 0
            while (true) {
                val raw = input.readLine() ?: break
                lineNo++
                val line = raw.trim().trimStart('\uFEFF')
                if (line.isEmpty() || line.startsWith("#")) continue
                val parts = line.split(WHITESPACE)
                when (parts[0].uppercase()) {
                    "TITLE" -> title = line.substring(5).trim().trim('"')
                    "LUT_1D_SIZE" -> throw CubeParseException(lineNo, "This is a 1D LUT. Only 3D .cube files are supported")
                    "LUT_3D_SIZE" -> {
                        if (size != 0) throw CubeParseException(lineNo, "LUT_3D_SIZE appears twice")
                        size = parts.getOrNull(1)?.toIntOrNull() ?: throw CubeParseException(lineNo, "Bad LUT_3D_SIZE")
                        if (size !in 2..MAX_SIZE) {
                            throw CubeParseException(lineNo, "LUT size $size is outside 2..$MAX_SIZE")
                        }
                        data = FloatArray(size * size * size * 3)
                    }
                    "DOMAIN_MIN" -> min = triple(parts, 1, lineNo)
                    "DOMAIN_MAX" -> max = triple(parts, 1, lineNo)
                    // Resolve writes the domain this way.
                    "LUT_3D_INPUT_RANGE" -> {
                        val lo = number(parts, 1, lineNo)
                        val hi = number(parts, 2, lineNo)
                        min = floatArrayOf(lo, lo, lo)
                        max = floatArrayOf(hi, hi, hi)
                    }
                    else -> {
                        if (parts[0].first().isLetter()) continue // Unknown keyword: the spec says ignore it.
                        if (size == 0) throw CubeParseException(lineNo, "Colour data before LUT_3D_SIZE")
                        if (count + 3 > data.size) throw CubeParseException(lineNo, "More rows than size $size allows")
                        val rgb = triple(parts, 0, lineNo)
                        rgb.copyInto(data, count)
                        count += 3
                    }
                }
            }
            if (size == 0) throw CubeParseException(lineNo, "No LUT_3D_SIZE found")
            if (count != data.size) {
                throw CubeParseException(lineNo, "Expected ${data.size / 3} rows, found ${count / 3}")
            }
            for (axis in 0..2) {
                if (max[axis] <= min[axis]) throw CubeParseException(lineNo, "DOMAIN_MAX must be above DOMAIN_MIN")
            }
            return CubeLut(title, size, min, max, data)
        }

        private val WHITESPACE = Regex("\\s+")

        private fun number(parts: List<String>, index: Int, line: Int): Float =
            parts.getOrNull(index)?.toFloatOrNull()?.takeIf { it.isFinite() }
                ?: throw CubeParseException(line, "Expected a number")

        private fun triple(parts: List<String>, from: Int, line: Int): FloatArray {
            if (parts.size < from + 3) throw CubeParseException(line, "Expected three numbers")
            return FloatArray(3) { number(parts, from + it, line) }
        }
    }
}

/**
 * The app's own flat recording curve.
 *
 * Applying a "log" look in a shader after the camera has finished gains nothing, because the
 * highlights are already clipped into 8 bits. This curve is handed to the camera itself
 * (TONEMAP_CURVE), which applies it to linear sensor data before that quantisation.
 */
object FlatCurve {
    private const val A = 200.0
    private val DENOMINATOR = kotlin.math.ln(1 + A)
    private const val BLACK = 0.06

    fun encode(linear: Double): Double = BLACK + (1 - BLACK) * kotlin.math.ln(1 + A * linear.coerceIn(0.0, 1.0)) / DENOMINATOR

    fun decode(encoded: Double): Double =
        (kotlin.math.exp(((encoded - BLACK) / (1 - BLACK)).coerceIn(0.0, 1.0) * DENOMINATOR) - 1) / A

    /** Interleaved in/out pairs for TonemapCurve. Points crowd the shadows, where the curve bends. */
    fun tonemapPoints(maxPoints: Int): FloatArray {
        require(maxPoints >= 2)
        val n = maxPoints.coerceAtMost(128)
        return FloatArray(n * 2) { i ->
            val t = (i / 2).toDouble() / (n - 1)
            val x = t * t * t
            (if (i % 2 == 0) x else encode(x)).toFloat()
        }
    }

    fun srgbEncode(linear: Double): Double =
        if (linear <= 0.0031308) 12.92 * linear else 1.055 * linear.pow(1 / 2.4) - 0.055

    private fun Double.pow(p: Double) = Math.pow(this, p)

    /** The matching LUT: turns flat footage back into a normal picture, for preview or for an editor. */
    fun toRec709Lut(size: Int = 33): CubeLut {
        fun f(v: Float) = srgbEncode(decode(v.toDouble())).toFloat()
        return CubeLut.generate(size, "de-cam Flat to Rec709") { r, g, b -> Triple(f(r), f(g), f(b)) }
    }

    fun quantisationLevels(fromLinear: Double, toLinear: Double, bits: Int): Int {
        val max = (1 shl bits) - 1
        return (encode(toLinear) * max).roundToInt() - (encode(fromLinear) * max).roundToInt()
    }
}
