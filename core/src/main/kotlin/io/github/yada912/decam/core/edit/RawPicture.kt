package io.github.yada912.decam.core.edit

import io.github.yada912.decam.core.color.RgbGains
import io.github.yada912.decam.core.color.WhiteBalance
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

class RawException(message: String) : Exception(message)

/** How much each part of the lens darkens the picture, as the phone measured it. Applies to every [colPitch]th column from [left]. */
class ShadingMap(
    val top: Int, val left: Int, val bottom: Int, val right: Int, val rowPitch: Int, val colPitch: Int,
    private val rows: Int, private val cols: Int,
    private val spacingV: Double, private val spacingH: Double, private val originV: Double, private val originH: Double,
    private val gains: FloatArray,
) {
    fun at(x: Int, y: Int, width: Int, height: Int): Float {
        val v = (((y + 0.5) / height - originV) / spacingV).coerceIn(0.0, rows - 1.0)
        val h = (((x + 0.5) / width - originH) / spacingH).coerceIn(0.0, cols - 1.0)
        val r = v.toInt().coerceAtMost(max(0, rows - 2))
        val c = h.toInt().coerceAtMost(max(0, cols - 2))
        val fr = (v - r).toFloat()
        val fc = (h - c).toFloat()
        fun g(i: Int, j: Int) = gains[min(i, rows - 1) * cols + min(j, cols - 1)]
        return (g(r, c) * (1 - fc) + g(r, c + 1) * fc) * (1 - fr) + (g(r + 1, c) * (1 - fc) + g(r + 1, c + 1) * fc) * fr
    }
}

/**
 * The sensor's own numbers from a DNG as Android's DngCreator writes it: one uncompressed 16-bit value per pixel.
 * Other DNGs are often compressed. They are refused with a reason.
 */
class RawPicture private constructor(
    private val data: ByteBuffer,
    private val offsets: LongArray,
    private val rowsPerStrip: Int,
    private val fullWidth: Int,
    private val active: PixelRect,
    private val area: PixelRect,
    private val pattern: IntArray,
    private val black: FloatArray,
    private val white: Float,
    private val shading: List<ShadingMap>,
    private val gains: FloatArray,
    private val toSrgb: FloatArray,
    val orientation: Int,
    /** The colour of the light that the camera assumed. */
    val kelvin: Double,
    val baseline: Float,
) {
    val width get() = area.width
    val height get() = area.height

    /** 0 red, 1 green, 2 blue. */
    private fun colour(x: Int, y: Int) = pattern[(y and 1) * 2 + (x and 1)]

    private fun value(x: Int, y: Int): Float {
        val offset = offsets[y / rowsPerStrip] + ((y % rowsPerStrip).toLong() * fullWidth + x) * 2
        val v = data.getShort(offset.toInt()).toInt() and 0xFFFF
        val b = black[(y and 1) * 2 + (x and 1)]
        return (v - b) / (white - b)
    }

    private fun shade(x: Int, y: Int): Float {
        var g = 1f
        for (s in shading) {
            if (y >= s.top && y < s.bottom && x >= s.left && x < s.right && (y - s.top) % s.rowPitch == 0 && (x - s.left) % s.colPitch == 0) g *= s.at(x - active.left, y - active.top, active.width, active.height)
        }
        return g
    }

    /**
     * Linear sRGB with alpha 1 for [rect], which is measured inside the picture. Values over 1 are light that a
     * JPEG would have cut off. [step] is 1 for every pixel, or an even number to shrink by that much.
     * The result is ceil(size / step) on each side, row by row.
     */
    fun read(rect: PixelRect, step: Int, out: FloatArray = FloatArray(size(rect.width, step) * size(rect.height, step) * 4), rows: IntRange = 0 until size(rect.height, step)): FloatArray {
        require(step == 1 || step % 2 == 0) { "Shrink by an even number" }
        val w = size(rect.width, step)
        val c = FloatArray(3)
        for (row in rows) {
            for (col in 0 until w) {
                val x = area.left + rect.left + col * step
                val y = area.top + rect.top + row * step
                if (step == 1) interpolate(x, y, c) else average(x, y, step, c)
                finish(c, out, (row * w + col) * 4)
            }
        }
        return out
    }

    private fun average(x0: Int, y0: Int, step: Int, c: FloatArray) {
        c.fill(0f)
        val n = IntArray(3)
        for (y in y0 until min(y0 + step, area.bottom)) for (x in x0 until min(x0 + step, area.right)) {
            val k = colour(x, y)
            c[k] += value(x, y) * shade(x, y)
            n[k]++
        }
        // A cut-off cell at the edge may lack a colour. The full method can still fill it.
        if (n.any { it == 0 }) return interpolate(min(x0, area.right - 1), min(y0, area.bottom - 1), c)
        for (k in 0..2) c[k] /= n[k]
    }

    /** Malvar, He and Cutler's 5x5 filters: the missing colours, corrected by how the known one bends. */
    private fun interpolate(x: Int, y: Int, c: FloatArray) {
        fun v(dx: Int, dy: Int) = value(mirror(x + dx, area.left, area.right), mirror(y + dy, area.top, area.bottom))
        val here = colour(x, y)
        val centre = v(0, 0)
        val cross = v(-1, 0) + v(1, 0) + v(0, -1) + v(0, 1)
        val farH = v(-2, 0) + v(2, 0)
        val farV = v(0, -2) + v(0, 2)
        val diagonal = v(-1, -1) + v(1, -1) + v(-1, 1) + v(1, 1)
        if (here == 1) {
            val h = (5 * centre + 4 * (v(-1, 0) + v(1, 0)) - diagonal - farH + 0.5f * farV) / 8
            val w = (5 * centre + 4 * (v(0, -1) + v(0, 1)) - diagonal - farV + 0.5f * farH) / 8
            c[1] = centre
            val beside = colour(x + 1, y)
            c[beside] = h
            c[2 - beside] = w
        } else {
            c[here] = centre
            c[1] = (4 * centre + 2 * cross - farH - farV) / 8
            c[2 - here] = (6 * centre + 2 * diagonal - 1.5f * (farH + farV)) / 8
        }
        if (shading.isNotEmpty()) {
            // Each colour has its own map, so each is read at the nearest pixel of that colour.
            val ex = x and 1.inv()
            val ey = y and 1.inv()
            for (k in 0..2) {
                val i = pattern.indexOf(k)
                c[k] *= shade(ex + i % 2, ey + i / 2)
            }
        }
    }

    private fun mirror(v: Int, from: Int, to: Int) = when {
        v < from -> 2 * from - v
        v >= to -> 2 * (to - 1) - v
        else -> v
    }

    private fun finish(c: FloatArray, out: FloatArray, at: Int) {
        val full = max(c[0], max(c[1], c[2]))
        for (k in 0..2) c[k] = max(c[k], 0f) * gains[k]
        // Where a colour ran full its true value is unknown, and the rest would turn the light pink.
        // Fading to the brightest channel keeps the light and gives up only the colour.
        val lost = ((full - 0.92f) / 0.08f).coerceIn(0f, 1f)
        if (lost > 0) {
            val top = max(c[0], max(c[1], c[2]))
            for (k in 0..2) c[k] += (top - c[k]) * lost
        }
        for (k in 0..2) out[at + k] = max(0f, toSrgb[k * 3] * c[0] + toSrgb[k * 3 + 1] * c[1] + toSrgb[k * 3 + 2] * c[2])
        out[at + 3] = 1f
    }

    companion object {
        fun size(pixels: Int, step: Int) = (pixels + step - 1) / step

        private val SRGB_TO_XYZ = doubleArrayOf(0.4124564, 0.3575761, 0.1804375, 0.2126729, 0.7151522, 0.0721750, 0.0193339, 0.1191920, 0.9503041)

        /** Reads the tags and leaves the pixels where they are. [source] may be a mapped file. */
        fun open(source: ByteBuffer): RawPicture {
            val data = source.duplicate()
            if (data.limit() < 8) throw RawException("The file is too short")
            data.order(when (data.get(0).toInt().toChar()) { 'I' -> ByteOrder.LITTLE_ENDIAN; 'M' -> ByteOrder.BIG_ENDIAN; else -> throw RawException("Not a DNG") })
            if (data.getShort(2).toInt() != 42) throw RawException("Not a DNG")
            try {
                val first = Directory(data, data.getInt(4))
                val subs = first.numbers(330)?.map { Directory(data, it.toInt()) }.orEmpty()
                val raw = (listOf(first) + subs).firstOrNull { it.number(262) == 32803.0 } ?: throw RawException("There is no sensor data in this file")
                return build(data, first, raw)
            } catch (e: IndexOutOfBoundsException) {
                throw RawException("The file is damaged")
            }
        }

        private fun build(data: ByteBuffer, first: Directory, raw: Directory): RawPicture {
            fun need(tag: Int) = raw.numbers(tag) ?: first.numbers(tag) ?: throw RawException("The DNG lacks tag $tag")
            fun maybe(tag: Int) = raw.numbers(tag) ?: first.numbers(tag)
            if ((raw.number(259) ?: 1.0) != 1.0) throw RawException("This DNG is compressed, which de-cam cannot read")
            if (need(258)[0] != 16.0) throw RawException("Only 16-bit DNGs can be read")
            val width = need(256)[0].toInt()
            val height = need(257)[0].toInt()
            val offsets = need(273).map { it.toLong() }.toLongArray()
            val rows = (maybe(278)?.get(0) ?: height.toDouble()).toLong().coerceIn(1, height.toLong()).toInt()
            if (width < 16 || height < 16 || offsets.size < (height + rows - 1) / rows) throw RawException("The file is damaged")
            val lastRows = height - rows * (offsets.size - 1)
            if (offsets.indices.any { offsets[it] < 0 || offsets[it] + (if (it == offsets.lastIndex) max(lastRows, 0) else rows).toLong() * width * 2 > data.limit() }) throw RawException("The file ends too early")
            val pattern = need(33422).map { it.toInt() }.toIntArray()
            if (pattern.size != 4 || pattern.sorted() != listOf(0, 1, 1, 2) || pattern[0] == 1 && pattern[3] != 1 || pattern[0] != 1 && pattern[1] != 1) throw RawException("Unknown colour filter")
            val black = (maybe(50714) ?: listOf(0.0)).let { b -> FloatArray(4) { b[if (b.size >= 4) it else 0].toFloat() } }
            val white = (maybe(50717)?.get(0) ?: 65535.0).toFloat()
            if (black.any { it >= white }) throw RawException("The black level is above the white level")
            val active = maybe(50829)?.map { it.toInt() } ?: listOf(0, 0, height, width)
            val origin = maybe(50719) ?: listOf(0.0, 0.0)
            val size = maybe(50720) ?: listOf(active[3] - active[1] - origin[0], active[2] - active[0] - origin[1])
            val area = PixelRect(active[1] + origin[0].toInt(), active[0] + origin[1].toInt(), size[0].toInt(), size[1].toInt())
            if (area.left < 0 || area.top < 0 || area.right > width || area.bottom > height || area.width < 16 || area.height < 16) throw RawException("The file is damaged")
            // The pattern is given for the active area, and pixels are counted from the corner of the sensor.
            val shifted = IntArray(4) { pattern[((it / 2 + active[0]) and 1) * 2 + ((it % 2 + active[1]) and 1)] }
            val shiftedBlack = FloatArray(4) { black[((it / 2 + active[0]) and 1) * 2 + ((it % 2 + active[1]) and 1)] }

            val neutral = (maybe(50728) ?: listOf(1.0, 1.0, 1.0)).map { it.coerceAtLeast(1e-3) }
            val gains = RgbGains(1 / neutral[0], 1 / neutral[1], 1 / neutral[2]).normalized()
            // Of the two calibrations the second is nearly always daylight.
            val matrix = maybe(50722) ?: maybe(50721)
            val kelvin = WhiteBalance.estimateKelvin(gains)
            return RawPicture(
                data, offsets, rows, width, PixelRect(active[1], active[0], active[3] - active[1], active[2] - active[0]), area, shifted, shiftedBlack, white, shading(maybe(51009, raw, first), active),
                floatArrayOf(gains.red.toFloat(), gains.green.toFloat(), gains.blue.toFloat()), srgbFrom(matrix),
                (first.number(274) ?: 1.0).toInt().takeIf { it in 1..8 } ?: 1, kelvin, (maybe(50730)?.get(0) ?: 0.0).toFloat(),
            )
        }

        private fun maybe(tag: Int, vararg from: Directory) = from.firstNotNullOfOrNull { it.bytes(tag) }

        /** Camera colours after white balance to linear sRGB, scaled so that white stays white. */
        private fun srgbFrom(xyzToCamera: List<Double>?): FloatArray {
            if (xyzToCamera == null || xyzToCamera.size != 9) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
            val m = EditGeometry.times(xyzToCamera.toDoubleArray(), SRGB_TO_XYZ)
            for (r in 0..2) {
                val sum = m[r * 3] + m[r * 3 + 1] + m[r * 3 + 2]
                if (kotlin.math.abs(sum) < 1e-6) return srgbFrom(null)
                for (c in 0..2) m[r * 3 + c] /= sum
            }
            return runCatching { EditGeometry.inverse(m) }.getOrNull()?.let { i -> FloatArray(9) { i[it].toFloat() } } ?: srgbFrom(null)
        }

        /** The GainMap entries (number 9) of an opcode list, which is always big-endian. */
        private fun shading(list: ByteBuffer?, active: List<Int>): List<ShadingMap> {
            val b = list?.order(ByteOrder.BIG_ENDIAN) ?: return emptyList()
            val maps = ArrayList<ShadingMap>()
            if (b.remaining() < 4) return maps
            repeat(b.getInt().coerceIn(0, 64)) {
                if (b.remaining() < 16) return maps
                val id = b.getInt()
                b.getInt()
                b.getInt()
                val size = b.getInt()
                if (size < 0 || size > b.remaining()) return maps
                val end = b.position() + size
                if (id == 9 && size >= 76) {
                    val head = IntArray(8) { b.getInt() } // top, left, bottom, right, plane, planes, row pitch, column pitch
                    val rows = b.getInt()
                    val cols = b.getInt()
                    val place = DoubleArray(4) { b.getDouble() }
                    val planes = b.getInt()
                    if (rows in 1..1024 && cols in 1..1024 && planes == 1 && b.remaining() >= rows * cols * 4 && head[6] > 0 && head[7] > 0) {
                        maps += ShadingMap(
                            head[0] + active[0], head[1] + active[1], head[2] + active[0], head[3] + active[1], head[6], head[7], rows, cols,
                            place[0].coerceAtLeast(1e-9), place[1].coerceAtLeast(1e-9), place[2], place[3], FloatArray(rows * cols) { b.getFloat() },
                        )
                    }
                }
                b.position(end)
            }
            return maps
        }
    }

    /** One table of tags in a TIFF file. */
    private class Directory(private val data: ByteBuffer, at: Int) {
        private class Entry(val type: Int, val count: Int, val offset: Int)

        private val entries = HashMap<Int, Entry>()

        init {
            repeat(data.getShort(at).toInt() and 0xFFFF) { i ->
                val e = at + 2 + i * 12
                val type = data.getShort(e + 2).toInt() and 0xFFFF
                val count = data.getInt(e + 4)
                val bytes = count.toLong() * (SIZES.getOrNull(type) ?: 0)
                if (count < 0 || bytes > data.limit()) throw RawException("The file is damaged")
                entries[data.getShort(e).toInt() and 0xFFFF] = Entry(type, count, if (bytes <= 4) e + 8 else data.getInt(e + 8))
            }
        }

        fun number(tag: Int): Double? = numbers(tag)?.firstOrNull()

        fun numbers(tag: Int): List<Double>? {
            val e = entries[tag] ?: return null
            if (e.count == 0) return null
            fun u32(at: Int) = (data.getInt(at).toLong() and 0xFFFFFFFFL).toDouble()
            return List(e.count) {
                val at = e.offset + it * (SIZES.getOrNull(e.type) ?: throw RawException("The file is damaged"))
                when (e.type) {
                    1, 7 -> (data.get(at).toInt() and 0xFF).toDouble()
                    3 -> (data.getShort(at).toInt() and 0xFFFF).toDouble()
                    4, 13 -> u32(at)
                    5 -> u32(at) / u32(at + 4).coerceAtLeast(1.0)
                    8 -> data.getShort(at).toDouble()
                    9 -> data.getInt(at).toDouble()
                    10 -> data.getInt(at).toDouble() / data.getInt(at + 4).let { d -> if (d == 0) 1 else d }
                    11 -> data.getFloat(at).toDouble()
                    12 -> data.getDouble(at)
                    else -> throw RawException("The file is damaged")
                }
            }
        }

        fun bytes(tag: Int): ByteBuffer? = entries[tag]?.let {
            val copy = ByteArray(it.count)
            for (i in copy.indices) copy[i] = data.get(it.offset + i)
            ByteBuffer.wrap(copy)
        }

        private companion object {
            val SIZES = intArrayOf(0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4)
        }
    }
}
