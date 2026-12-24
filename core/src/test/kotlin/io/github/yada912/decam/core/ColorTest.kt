package io.github.yada912.decam.core

import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.color.CubeParseException
import io.github.yada912.decam.core.color.FlatCurve
import io.github.yada912.decam.core.color.Matrix3
import io.github.yada912.decam.core.color.RgbGains
import io.github.yada912.decam.core.color.SensorColorCalibration
import io.github.yada912.decam.core.color.WhiteBalance
import io.github.yada912.decam.core.color.WhiteBalanceAnchor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ColorTest {
    @Test
    fun `chromaticity matches published illuminants`() {
        val d65 = WhiteBalance.chromaticity(6504.0)
        assertEquals(0.3127, d65.first, 0.0005)
        assertEquals(0.3290, d65.second, 0.0010)
        val tungsten = WhiteBalance.chromaticity(2856.0)
        assertEquals(0.4476, tungsten.first, 0.0010)
        assertEquals(0.4074, tungsten.second, 0.0010)
    }

    @Test
    fun `gains move the right way and never dip below one`() {
        var last: RgbGains? = null
        for (k in 2500..10_000 step 50) {
            val g = WhiteBalance.gains(k.toDouble(), 0.0)
            assertTrue(minOf(g.red, g.green, g.blue) >= 1.0 - 1e-9)
            last?.let {
                assertTrue("red/blue must rise with kelvin at $k", g.red / g.blue > it.red / it.blue)
                assertTrue("jump at $k", (g.red / g.blue) / (it.red / it.blue) < 1.12)
            }
            last = g
        }
    }

    @Test
    fun `positive tint corrects green light by cutting green`() {
        val base = WhiteBalance.gains(5600.0, 0.0)
        val tinted = WhiteBalance.gains(5600.0, 50.0)
        fun greenShare(g: RgbGains) = g.green / ((g.red + g.blue) / 2)
        assertTrue(greenShare(tinted) < greenShare(base) * 0.97)
    }

    @Test
    fun `anchor is reproduced exactly at its own temperature`() {
        val anchor = WhiteBalanceAnchor(5000.0, RgbGains(1.9, 1.0, 1.7))
        val g = WhiteBalance.gains(5000.0, 0.0, anchor = anchor)
        assertEquals(1.9, g.red, 1e-9)
        assertEquals(1.7, g.blue, 1e-9)
    }

    @Test
    fun `calibration is interpolated in reciprocal kelvin`() {
        val a = Matrix3(DoubleArray(9) { 1.0 })
        val b = Matrix3(DoubleArray(9) { 3.0 })
        val c = SensorColorCalibration(2856.0, a, 6504.0, b)
        val middle = 2 / (1 / 2856.0 + 1 / 6504.0)
        assertEquals(2.0, c.at(middle).m[0], 1e-9)
        assertEquals(1.0, c.at(2000.0).m[0], 1e-9)
    }

    @Test
    fun `cube parser reads what real exporters write`() {
        val text = "\uFEFF# comment\r\nTITLE \"My Look\"\r\nLUT_3D_SIZE 2\r\nLUT_3D_INPUT_RANGE 0.0 1.0\r\nSOME_VENDOR_KEY 3\r\n\r\n" +
            "0 0 0\r\n1 0 0\r\n0 1 0\r\n1 1 0\r\n0 0 1\r\n1 0 1\r\n0 1 1\r\n1.0e0\t1 1\r\n"
        val lut = CubeLut.parse(text.reader())
        assertEquals("My Look", lut.title)
        assertArrayEquals(floatArrayOf(0.2f, 0.7f, 0.4f), lut.sample(0.2f, 0.7f, 0.4f), 1e-6f)
    }

    @Test
    fun `cube parser explains bad files`() {
        fun fails(text: String, expect: String) {
            val e = assertThrows(CubeParseException::class.java) { CubeLut.parse(text.reader()) }
            assertTrue("${e.message}", e.message!!.contains(expect))
        }
        fails("LUT_1D_SIZE 4\n", "1D")
        fails("LUT_3D_SIZE 2\n0 0 0\n", "found 1")
        fails("LUT_3D_SIZE 200\n", "outside")
        fails("0 0 0\n", "before LUT_3D_SIZE")
        fails("LUT_3D_SIZE 2\n0 zero 0\n", "Line 2")
        fails("LUT_3D_SIZE 2\n" + "0 0 0\n".repeat(9), "More rows")
        fails("LUT_3D_SIZE 2\n0 NaN 0\n", "number")
        fails("", "No LUT_3D_SIZE")
    }

    @Test
    fun `greys stay neutral through a strong LUT`() {
        // Each output channel is a function of its own input only, so the diagonal is neutral at the nodes.
        val lut = CubeLut.generate(9, "curve") { r, g, b -> Triple(r * r * (1 - 0.3f * abs(g - b)), g * g, b * b) }
        for (i in 0..100) {
            val v = i / 100f
            val out = lut.sample(v, v, v)
            assertEquals(out[1], out[0], 1e-6f)
            assertEquals(out[1], out[2], 1e-6f)
        }
    }

    @Test
    fun `text round trip and resample preserve a smooth LUT`() {
        val lut = FlatCurve.toRec709Lut(17)
        assertArrayEquals(lut.data, CubeLut.parse(lut.toCubeText().reader()).data, 1e-6f)
        val small = CubeLut.identity(65).resampled(33)
        assertArrayEquals(CubeLut.identity(33).data, small.data, 1e-5f)
    }

    @Test
    fun `flat curve is monotonic, reversible and favours shadows`() {
        val points = FlatCurve.tonemapPoints(64)
        assertEquals(0f, points[0], 0f)
        assertEquals(1f, points[126], 1e-6f)
        for (i in 2 until points.size step 2) {
            assertTrue(points[i] > points[i - 2])
            assertTrue(points[i + 1] > points[i - 1])
        }
        for (i in 0..50) assertEquals(i / 50.0, FlatCurve.decode(FlatCurve.encode(i / 50.0)), 1e-9)
    }
}
