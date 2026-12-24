package io.github.yada912.decam.core

import io.github.yada912.decam.core.exposure.ExposureLimit
import io.github.yada912.decam.core.exposure.ExposureMath
import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.LongBounds
import io.github.yada912.decam.core.exposure.Shutter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExposureTest {
    private val exposure = LongBounds(100_000, 200_000_000)
    private val iso = IntBounds(100, 3200)

    @Test
    fun `180 degrees follows the frame rate`() {
        assertEquals("1/48", ExposureMath.speedLabel(ExposureMath.angleToExposureNs(180.0, 24.0)))
        assertEquals("1/120", ExposureMath.speedLabel(ExposureMath.angleToExposureNs(180.0, 60.0)))
        assertEquals(172.8, ExposureMath.exposureToAngle(20_000_000, 24.0), 1e-9)
    }

    @Test
    fun `an exposure longer than the frame is cut so the frame rate holds`() {
        val r = ExposureMath.resolve(Shutter.Speed(100_000_000), 400, 30.0, exposure, iso)
        assertEquals(33_333_333, r.exposureNs)
        assertEquals(setOf(ExposureLimit.FRAME_DURATION), r.limits)
        assertEquals(360.0, r.shutterAngle, 1e-6)
    }

    @Test
    fun `sensor limits are applied and reported`() {
        val r = ExposureMath.resolve(Shutter.Speed(10), 12_800, 30.0, exposure, iso)
        assertEquals(100_000, r.exposureNs)
        assertEquals(3200, r.iso)
        assertEquals(setOf(ExposureLimit.SENSOR_MIN_EXPOSURE, ExposureLimit.SENSOR_MAX_ISO), r.limits)
    }

    @Test
    fun `iso compensation keeps brightness`() {
        val a = ExposureMath.resolve(Shutter.Speed(10_000_000), 200, 24.0, exposure, iso)
        val newIso = ExposureMath.compensateIso(a, 20_000_000, iso)
        assertEquals(100, newIso)
        assertEquals(0.0, ExposureMath.stopsBetween(a, a.copy(exposureNs = 20_000_000, iso = newIso)), 1e-9)
    }

    @Test
    fun `flicker free angles match the known cinema values`() {
        assertEquals(172.8, ExposureMath.flickerFreeAngles(24.0, 50).last { it < 200 }, 1e-6)
        assertEquals(144.0, ExposureMath.flickerFreeAngles(24.0, 60).last { it < 150 }, 1e-6)
        assertEquals(listOf(180.0, 360.0), ExposureMath.flickerFreeAngles(50.0, 50).map { Math.round(it).toDouble() })
        assertTrue(ExposureMath.isFlickerFree(20_000_000, 50))
        assertFalse(ExposureMath.isFlickerFree(20_833_333, 50)) // 180 degrees at 24 fps flickers in Indonesia.
    }

    @Test
    fun `iso stops stay in range and include the ends`() {
        val stops = ExposureMath.isoStops(IntBounds(97, 1600))
        assertEquals(97, stops.first())
        assertEquals(1600, stops.last())
        assertTrue(stops.containsAll(listOf(100, 200, 400, 800)))
    }
}
