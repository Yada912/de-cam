package io.github.yada912.decam.core

import io.github.yada912.decam.core.audio.LevelMeter
import io.github.yada912.decam.core.audio.Limiter
import io.github.yada912.decam.core.audio.Pcm
import io.github.yada912.decam.core.audio.SoundChain
import io.github.yada912.decam.core.audio.SoundConfig
import io.github.yada912.decam.core.audio.Spectrum
import io.github.yada912.decam.core.frame.DualConfig
import io.github.yada912.decam.core.frame.DualLayout
import io.github.yada912.decam.core.frame.FrameRect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class SoundTest {
    private fun sine(hz: Double, seconds: Double = 1.0, height: Double = 0.1) =
        FloatArray((48000 * seconds).toInt()) { (height * sin(2 * PI * hz * it / 48000)).toFloat() }

    /** How many dB the chain changes a steady tone by, fed in the 20 ms pieces the microphone delivers. */
    private fun response(config: SoundConfig, hz: Double): Double {
        val x = sine(hz)
        val before = sqrt(x.drop(24000).sumOf { it.toDouble() * it })
        val chain = SoundChain(48000, 1)
        val out = x.toList().chunked(960).flatMap { it.toFloatArray().also { p -> chain.process(p, p.size, config, 50) }.toList() }
        return 20 * log10(sqrt(out.drop(24000).sumOf { it.toDouble() * it }) / before)
    }

    @Test
    fun `cuts, bands and hum filter do what they say`() {
        assertEquals(0.0, response(SoundConfig(), 1000.0), 0.01)
        assertEquals(6.0, response(SoundConfig(gainDb = 6f), 1000.0), 0.05)
        val cut = SoundConfig(lowCutHz = 100)
        assertEquals("3 dB down at its own frequency", -3.0, response(cut, 100.0), 0.1)
        assertEquals("24 dB per octave", -24.0, response(cut, 50.0), 0.6)
        assertEquals(0.0, response(cut, 1000.0), 0.05)
        assertEquals(-3.0, response(SoundConfig(highCutHz = 8000), 8000.0), 0.1)
        SoundChain.BANDS.forEachIndexed { i, hz ->
            assertEquals("$hz Hz", 9.0, response(SoundConfig(bands = List(7) { if (it == i) 9f else 0f }), hz.toDouble()), 0.1)
        }
        val hum = SoundConfig(removeHum = true)
        assertTrue(response(hum, 50.0) < -25 && response(hum, 150.0) < -25)
        assertEquals("voices stay", 0.0, response(hum, 300.0), 0.4)
    }

    @Test
    fun `limiter never lets a peak through and leaves quiet sound alone`() {
        val random = java.util.Random(4)
        val loud = FloatArray(96000) { (random.nextGaussian() * if (it / 4800 % 2 == 0) 0.05 else 1.5).toFloat() }
        val quiet = sine(440.0)
        val copy = quiet.copyOf()
        Limiter(48000, 2, 0.89).process(loud, loud.size, true)
        assertTrue("peak ${loud.maxOf { abs(it) }}", loud.all { abs(it) <= 0.8901 })
        Limiter(48000, 1, 0.89).process(quiet, quiet.size, true)
        val delay = Limiter.LOOKAHEAD - 1
        for (i in delay until quiet.size) assertEquals(copy[i - delay], quiet[i], 1e-6f)
    }

    @Test
    fun `an overdriven microphone shows even behind the limiter`() {
        val level = LevelMeter(48000, 1).process(FloatArray(480) { 0.5f }, 480, input = FloatArray(480) { 1f }).single()
        assertTrue(level.clipped)
        assertEquals(-6f, level.peakDb, 0.1f)
    }

    @Test
    fun `spectrum finds a tone and its level`() {
        val spectrum = Spectrum(48000)
        val x = sine(1234.0, height = 0.5)
        var last = spectrum.add(FloatArray(2), 2, 1)
        assertNull(last)
        x.toList().chunked(960).forEach { p -> spectrum.add(p.toFloatArray(), p.size, 1)?.let { last = it } }
        assertEquals(1234f, last!!.peakHz!!, 1.5f)
        val best = last!!.bands.indices.maxBy { last!!.bands[it] }
        assertTrue(1234.0 in Spectrum.frequency(best - 0.5)..Spectrum.frequency(best + 1.5))
        assertEquals(-6f, last!!.bands[best], 1.5f)
        assertEquals(1f / 3, Spectrum.position(200.0), 0.001f)
        assertNull(Spectrum(48000).add(FloatArray(4096), 4096, 1)!!.peakHz)
    }

    @Test
    fun `wav bytes are exact`() {
        assertArrayEquals(byteArrayOf(0, 0, 64, -1, -1, 127, 0, 0, -128), Pcm.pack(floatArrayOf(0.5f, 1.5f, -1f), 3, 24))
        assertArrayEquals(byteArrayOf(0, 64), Pcm.pack(floatArrayOf(0.5f), 1, 16))
        val h = java.nio.ByteBuffer.wrap(Pcm.wavHeader(48000, 2, 24, 3_000_000_000)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(288000, h.getInt(28))
        assertEquals(6, h.getShort(32).toInt())
        assertEquals(3_000_000_000, h.getInt(40).toLong() and 0xFFFFFFFFL)
    }

    @Test
    fun `second camera sits in its corner however the encoder lies`() {
        val l = DualLayout.of(DualConfig(size = 0.3f), 9f / 16)
        assertEquals(1f, l.second.left + l.second.width + 0.035f, 1e-5f)
        assertEquals(0.035f * 9 / 16, l.second.top, 1e-5f)
        val box = FrameRect(0.6f, 0.1f, 0.3f, 0.2f)
        fun same(a: FrameRect, b: FrameRect) = listOf(a.left - b.left, a.top - b.top, a.width - b.width, a.height - b.height).forEach { assertEquals(0f, it, 1e-5f) }
        same(FrameRect(0.6f, 0.7f, 0.3f, 0.2f), DualLayout.turned(box, 0))
        same(FrameRect(0.7f, 0.1f, 0.2f, 0.3f), DualLayout.turned(box, 90))
        same(FrameRect(0.1f, 0.1f, 0.3f, 0.2f), DualLayout.turned(box, 180))
        same(FrameRect(0.1f, 0.6f, 0.2f, 0.3f), DualLayout.turned(box, 270))
    }
}
