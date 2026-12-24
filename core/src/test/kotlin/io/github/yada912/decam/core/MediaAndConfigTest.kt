package io.github.yada912.decam.core

import io.github.yada912.decam.core.audio.LevelMeter
import io.github.yada912.decam.core.audio.MicGain
import io.github.yada912.decam.core.config.HudConfig
import io.github.yada912.decam.core.config.HudConfigCodec
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.record.RecordingClock
import io.github.yada912.decam.core.record.RecordingGuard
import io.github.yada912.decam.core.record.StopReason
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.core.record.ThermalLevel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class MediaAndConfigTest {
    @Test
    fun `remaining time moves from nominal to measured bitrate`() {
        val e = StorageEstimator(80_000_000, reserveBytes = 0)
        assertEquals(100, e.remainingSeconds(1_000_000_000))
        e.onProgress(50_000_000, 10_000_000) // Really 40 Mbit/s.
        assertEquals(200, e.remainingSeconds(1_000_000_000))
        assertEquals("1:01:05", StorageEstimator.label(3665))
        assertEquals(0, StorageEstimator(1).remainingSeconds(10))
    }

    @Test
    fun `clock cuts pauses, keeps tracks aligned and never goes backwards`() {
        val c = RecordingClock()
        assertNull(c.toMediaTimeUs("v", 5))
        c.start(1_000_000)
        assertNull(c.toMediaTimeUs("a", 999_000))
        assertEquals(0L, c.toMediaTimeUs("v", 1_000_000))
        assertEquals(1000L, c.toMediaTimeUs("v", 2_000_000))
        assertNull(c.toMediaTimeUs("v", 2_000_000))
        c.pause(3_000_000)
        assertNull(c.toMediaTimeUs("v", 4_000_000))
        c.resume(13_000_000)
        assertEquals(2000L, c.toMediaTimeUs("v", 13_000_000))
        assertEquals(3000L, c.toMediaTimeUs("a", 14_000_000))
    }

    @Test
    fun `the guard stops for the most urgent reason`() {
        fun stop(free: Long = 100, battery: Int = 50, thermal: ThermalLevel = ThermalLevel.NONE, front: Boolean = true) =
            RecordingGuard.stopReason(free, 10, battery, false, thermal, front)
        assertNull(stop())
        assertNull(stop(thermal = ThermalLevel.SEVERE))
        assertEquals(StopReason.LOW_STORAGE, stop(free = 10, thermal = ThermalLevel.EMERGENCY))
        assertEquals(StopReason.OVERHEATING, stop(thermal = ThermalLevel.CRITICAL))
        assertEquals(StopReason.LOW_BATTERY, stop(battery = 2))
        assertEquals(StopReason.BACKGROUNDED, stop(front = false))
        assertEquals(0.0, RecordingGuard.loadPolicy(ThermalLevel.MODERATE, true).visionFactor, 0.0)
    }

    @Test
    fun `meter reads a sine correctly and separates channels`() {
        val pcm = ShortArray(9600)
        for (i in 0 until 4800) pcm[i * 2] = (16384 * sin(2 * PI * 1000 * i / 48000)).toInt().toShort()
        val (left, right) = LevelMeter(48000, 2).process(pcm)
        assertEquals(-6.02f, left.peakDb, 0.05f)
        assertEquals(-9.03f, left.rmsDb, 0.05f)
        assertEquals(-60f, right.peakDb, 0f)
        assertTrue(LevelMeter(48000, 1).process(ShortArray(480) { 32767 }).single().clipped)
    }

    @Test
    fun `peak falls at the documented rate`() {
        val meter = LevelMeter(48000, 1)
        meter.process(ShortArray(480) { 32767 })
        var level = meter.process(ShortArray(4800))
        repeat(4) { level = meter.process(ShortArray(4800)) }
        assertEquals(-10f, level.single().peakDb, 0.1f)
        assertEquals("held peak stays put", 0f, level.single().heldPeakDb, 0.1f)
    }

    @Test
    fun `gain is exact when quiet and never wraps when loud`() {
        val quiet = shortArrayOf(1000, -1000)
        MicGain.apply(quiet, 2, 6.0206f)
        assertArrayEquals(shortArrayOf(1999, -1999), quiet)
        val loud = shortArrayOf(30000, -30000)
        MicGain.apply(loud, 2, 24f)
        assertTrue(loud[0] in 30000..32767 && loud[1] in -32768..-30000)
    }

    @Test
    fun `taps land on the right sensor corner`() {
        assertEquals(0f to 1f, FrameGeometry.viewToSensor(0f, 0f, 90, false))
        assertEquals(1f to 1f, FrameGeometry.viewToSensor(0f, 1f, 90, false))
        assertEquals(1f to 0f, FrameGeometry.viewToSensor(0f, 0f, 270, false))
        assertEquals(0.5f to 0.5f, FrameGeometry.viewToSensor(0.5f, 0.5f, 90, true))
        assertArrayEquals(intArrayOf(0, 2700, 300, 3000), FrameGeometry.meteringBox(0f, 1f, 4000, 3000))
        val g = FrameGeometry.guide(1920f, 1080f, 2.39f)
        assertEquals(1920f, g.width, 0f)
        assertEquals(803.3f, g.height, 0.1f)
    }

    @Test
    fun `config round trips, accepts partial files and lists every mistake`() {
        val text = HudConfigCodec.encode(HudConfig())
        assertEquals(HudConfig(), HudConfigCodec.decode(text).config)
        val partial = HudConfigCodec.decode("""{"theme":{"accent":"#00E676"},"unknownBlock":{}}""")
        assertEquals("#00E676", partial.config!!.theme.accent)
        val bad = HudConfigCodec.decode("""{"theme":{"accent":"red"},"geometry":{"buttonScale":9},"behavior":{"mainsHz":55}}""")
        assertEquals(3, bad.errors.size)
        assertNull(bad.config)
        assertTrue(HudConfigCodec.decode("{oops").errors.single().startsWith("JSON error"))
        val odd = HudConfigCodec.decode("""{"layout":{"snapPills":["flash","nope","flash"]}}""")
        assertEquals(listOf("flash"), odd.config!!.layout.snapPills)
        assertEquals(1, odd.warnings.size)
    }
}
