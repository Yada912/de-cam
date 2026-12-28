package io.github.yada912.decam.core.auto

import kotlin.math.abs

/** What a tiny copy of the picture says about the scene. Brightness runs from 0 to 1, as it is shown. */
data class SceneStats(
    val median: Float,
    /** Only one pixel in a hundred is brighter. */
    val peak: Float,
    /** Shares of the picture that are lost to white and to black. */
    val clipped: Float,
    val crushed: Float,
    /** What red and blue must be multiplied by to make the greys grey. */
    val red: Float = 1f,
    val blue: Float = 1f,
    /** How much grey there was to judge by, 0 to 1. */
    val neutral: Float = 0f,
    /** From a view filled by one plain surface, 0, to one with darks, lights or other colours, 1. */
    val variety: Float = 1f,
    /** Change since the last look, whatever the brightness did. Null on the first one. */
    val motion: Float? = null,
)

/** Reads a small RGBA picture a few times a second. It allocates almost nothing, so it can run on any phone. */
class SceneMeter(private val width: Int, private val height: Int) {
    private val histogram = IntArray(256)
    private val tileNeutral = FloatArray(TILES * TILES)
    private var cells = FloatArray(CELLS_X * CELLS_Y)
    private var before = FloatArray(CELLS_X * CELLS_Y)
    private var seen = false

    /** Share of the picture with a clear colour of its own. */
    private var coloured = 0f

    fun reset() {
        seen = false
    }

    fun measure(rgba: ByteArray): SceneStats {
        require(rgba.size >= width * height * 4) { "The picture is too small" }
        val n = width * height
        histogram.fill(0)
        cells.fill(0f)
        var clipped = 0
        for (i in 0 until n) {
            val r = rgba[i * 4].toInt() and 255
            val g = rgba[i * 4 + 1].toInt() and 255
            val b = rgba[i * 4 + 2].toInt() and 255
            val y = (r * 54 + g * 183 + b * 19) shr 8
            histogram[y]++
            // Two channels, because a single one is often just a strong colour.
            if ((r >= 252 && g >= 252) || (g >= 252 && b >= 252)) clipped++
            cells[(i / width) * CELLS_Y / height * CELLS_X + (i % width) * CELLS_X / width] += y.toFloat()
        }
        val (red, blue, neutral) = cast(rgba)
        // Greys only prove a cast when dark and bright things share it, or when other colours stand beside them.
        val range = level(n - n / 10) - level(n / 10)
        val variety = maxOf(ramp(range, 0.12f, 0.35f), ramp(coloured, 0.05f, 0.25f))
        return SceneStats(
            median = level(n / 2), peak = level(n - n / 100), clipped = clipped.toFloat() / n,
            crushed = histogram.take(5).sum().toFloat() / n, red = red, blue = blue, neutral = neutral, variety = variety, motion = motion(),
        )
    }

    private fun level(rank: Int): Float {
        var sum = 0
        for (v in 0..255) {
            sum += histogram[v]
            if (sum > rank) return v / 255f
        }
        return 1f
    }

    /** Dividing by the average keeps a change of exposure from looking like movement. */
    private fun motion(): Float? {
        val mean = cells.average().toFloat().coerceAtLeast(1f)
        for (i in cells.indices) cells[i] /= mean
        var change = 0f
        for (i in cells.indices) change += abs(cells[i] - before[i])
        val result = if (seen) change / cells.size else null
        val old = before
        before = cells
        cells = old
        seen = true
        return result
    }

    /**
     * Finds what should be grey and how far off it is. Strong colours are left out, because a wooden room
     * is meant to be brown. The guess is refined twice from its own result, so a tinted grey is still found.
     */
    private fun cast(rgba: ByteArray): Triple<Float, Float, Float> {
        var red = 1f
        var blue = 1f
        var share = 0f
        var tiles = 0
        repeat(3) { round ->
            var colours = 0
            var sumR = 0f
            var sumG = 0f
            var sumB = 0f
            var weight = 0f
            tileNeutral.fill(0f)
            for (i in 0 until width * height) {
                val r = (rgba[i * 4].toInt() and 255) / 255f
                val g = (rgba[i * 4 + 1].toInt() and 255) / 255f
                val b = (rgba[i * 4 + 2].toInt() and 255) / 255f
                if (g < 0.12f || maxOf(r, g, b) > 0.94f) continue
                val off = (abs(r * red - g) + abs(b * blue - g)) / g
                val w = 1 - off / (if (round == 0) 0.32f else 0.2f)
                if (w <= 0) {
                    colours++
                    continue
                }
                sumR += r * w
                sumG += g * w
                sumB += b * w
                weight += w
                tileNeutral[(i / width) * TILES / height * TILES + (i % width) * TILES / width] += w
            }
            coloured = colours.toFloat() / (width * height)
            if (weight < 1) return Triple(1f, 1f, 0f)
            red = sumG / sumR
            blue = sumG / sumB
            share = weight / (width * height)
            val enough = width * height / (TILES * TILES) * 0.08f
            tiles = tileNeutral.count { it > enough }
        }
        // One grey thing may simply not be grey. Greys all over the picture agree for a reason.
        return Triple(red, blue, ramp(share, 0.04f, 0.2f) * ramp(tiles.toFloat(), 2f, 7f))
    }

    companion object {
        const val WIDTH = 96
        const val HEIGHT = 128
        private const val TILES = 4
        private const val CELLS_X = 24
        private const val CELLS_Y = 32
    }
}

internal fun ramp(v: Float, from: Float, to: Float) = ((v - from) / (to - from)).coerceIn(0f, 1f)
