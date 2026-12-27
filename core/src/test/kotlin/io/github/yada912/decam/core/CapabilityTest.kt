package io.github.yada912.decam.core

import io.github.yada912.decam.core.capability.Availability
import io.github.yada912.decam.core.capability.CameraCaps
import io.github.yada912.decam.core.capability.DeviceReport
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.EncoderCaps
import io.github.yada912.decam.core.capability.Facing
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.capability.FeatureResolver
import io.github.yada912.decam.core.capability.GpuCaps
import io.github.yada912.decam.core.capability.HardwareLevel
import io.github.yada912.decam.core.capability.LensPlanner
import io.github.yada912.decam.core.capability.SessionRequest
import io.github.yada912.decam.core.capability.StreamPlanner
import io.github.yada912.decam.core.capability.StreamRole
import io.github.yada912.decam.core.capability.StreamSize
import io.github.yada912.decam.core.capability.ZslMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityTest {
    private val ms33 = 33_333_333L
    private fun s(w: Int, h: Int, ns: Long = ms33) = StreamSize(Dim(w, h), ns)

    /** An invented budget phone: one useful lens, LIMITED, no manual control. */
    private val budget = CameraCaps(
        id = "0", facing = Facing.BACK, hardwareLevel = HardwareLevel.LIMITED,
        capabilities = setOf("BACKWARD_COMPATIBLE"), focalLengthMm = 4.7f, sensorWidthMm = 8f, sensorHeightMm = 6f,
        privateSizes = listOf(s(4080, 3060), s(1920, 1080), s(1440, 1080), s(1280, 720)),
        yuvSizes = listOf(s(4080, 3060)), jpegSizes = listOf(s(4080, 3060), s(1920, 1080)),
        zoomMax = 8f, halZsl = true, aeFpsRanges = listOf(listOf(15, 30)),
    )
    private val flagship = budget.copy(
        hardwareLevel = HardwareLevel.LEVEL_3,
        capabilities = setOf(
            "BACKWARD_COMPATIBLE", "MANUAL_SENSOR", "MANUAL_POST_PROCESSING", "RAW", "PRIVATE_REPROCESSING", "DYNAMIC_RANGE_TEN_BIT",
        ),
        exposureNsMin = 1000, exposureNsMax = 1_000_000_000, isoMin = 50, isoMax = 6400, minFocusDiopters = 10f,
        findsFaces = true, focusRegions = 1, exposureRegions = 1,
        focusCalibrated = true, tonemapPoints = 64, rawSizes = listOf(s(4080, 3072)), dynamicRangeProfiles = setOf("STANDARD", "HLG10"),
        hasColorCalibration = true, zoomMin = 0.5f,
        privateSizes = budget.privateSizes + s(3840, 2160, 16_666_666), hasFlash = true, extensions = setOf("NIGHT"),
    )

    private fun report(camera: CameraCaps, gpu: GpuCaps, concurrent: List<List<String>> = emptyList()) = DeviceReport(
        "x", "y", "z", 30, 4096, listOf(camera, budget.copy(id = "1", facing = Facing.FRONT)),
        listOf(EncoderCaps("hw", "video/hevc", true, 4096, 2176, 100_000_000, true, mapOf("3840x2160" to 60.0, "1920x1080" to 120.0))), gpu, gyroscope = true,
        concurrentCameras = concurrent,
    )

    @Test
    fun `budget phone loses features with a reason for each`() {
        val f = FeatureResolver.resolve(budget, report(budget, GpuCaps("Mali", 3, 2, 8, false, false)))
        assertEquals(Feature.entries.toSet(), f.keys)
        for (x in listOf(Feature.MANUAL_EXPOSURE, Feature.RAW_DNG, Feature.HEVC_10BIT, Feature.VIDEO_4K, Feature.FLAT_PROFILE)) {
            assertEquals(x.name, Availability.UNAVAILABLE, f.getValue(x).availability)
            assertNotNull(f.getValue(x).reason)
        }
        assertEquals(Availability.DEGRADED, f.getValue(Feature.ZERO_SHUTTER_LAG).availability)
        assertTrue(f.getValue(Feature.LIVE_SCOPES).usable)
        assertEquals("not promised, still worth a try", Availability.DEGRADED, f.getValue(Feature.DUAL_CAMERA).availability)
    }

    @Test
    fun `both cameras are promised only as a listed pair`() {
        val gpu = GpuCaps("Mali", 3, 2, 8, false, false)
        fun state(pairs: List<List<String>>) = FeatureResolver.resolve(budget, report(budget, gpu, pairs)).getValue(Feature.DUAL_CAMERA).availability
        assertEquals(Availability.AVAILABLE, state(listOf(listOf("0", "2"), listOf("1", "0"))))
        assertEquals(Availability.DEGRADED, state(listOf(listOf("0", "2"))))
        assertEquals(Availability.UNAVAILABLE, FeatureResolver.resolve(budget, report(budget, gpu).copy(cameras = listOf(budget))).getValue(Feature.DUAL_CAMERA).availability)
    }

    @Test
    fun `flagship gets everything except high speed`() {
        val f = FeatureResolver.resolve(flagship, report(flagship, GpuCaps("Adreno", 3, 2, 8, true, true)))
        assertEquals(setOf(Feature.VIDEO_120FPS, Feature.VIDEO_60FPS, Feature.SLOW_MOTION), f.filterValues { !it.usable }.keys)
    }

    @Test
    fun `yuv ring is refused when it would eat the memory`() {
        val full = budget.copy(hardwareLevel = HardwareLevel.FULL)
        assertEquals(ZslMode.YUV_RING, FeatureResolver.zslMode(full, 8192))
        assertEquals(ZslMode.HAL_MANAGED, FeatureResolver.zslMode(full, 2048))
        val huge = full.copy(yuvSizes = listOf(s(8160, 6120)))
        assertEquals(ZslMode.HAL_MANAGED, FeatureResolver.zslMode(huge, 8192))
    }

    @Test
    fun `plans always end in a guaranteed combination`() {
        val plans = StreamPlanner.plans(flagship, SessionRequest(Dim(3840, 2160), video = true), 8192)
        assertEquals(Dim(3840, 2160), plans.first().size(StreamRole.VIEWFINDER))
        assertEquals(Dim(1920, 1080), plans.last().size(StreamRole.VIEWFINDER))
        assertEquals(1, plans.last().streams.size)
        assertTrue("no ring while recording", plans.none { it.size(StreamRole.ZSL_RING) != null })

        val photo = StreamPlanner.plans(flagship, SessionRequest(Dim(1440, 1080), raw = true), 8192)
        assertEquals(4, photo.first().streams.size)
        assertEquals(ZslMode.PRIVATE_REPROCESS, photo.first().zsl)

        val small = StreamPlanner.plans(budget, SessionRequest(Dim(3840, 2160), video = true), 4096)
        assertEquals("falls back to the same shape", Dim(1920, 1080), small.first().size(StreamRole.VIEWFINDER))
    }

    @Test
    fun `only real lenses count as optical`() {
        assertEquals(listOf("1x", "2x", "5x"), LensPlanner.lenses(listOf(budget), Facing.BACK).map { it.label })
        assertFalse(LensPlanner.lenses(listOf(budget), Facing.BACK).last().optical)

        val depth = budget.copy(id = "2", focalLengthMm = 1.5f, sensorWidthMm = 2.8f, sensorHeightMm = 2.1f, jpegSizes = listOf(s(1600, 1200)))
        assertEquals(3, LensPlanner.lenses(listOf(budget, depth), Facing.BACK).size)

        val tele = budget.copy(id = "3", focalLengthMm = 9.4f)
        val two = LensPlanner.lenses(listOf(budget, tele), Facing.BACK).single { it.label == "2x" }
        assertTrue(two.optical)
        assertEquals("3", two.cameraId)

        val wide = budget.copy(id = "4", logicalParentId = "0", focalLengthMm = 2.4f)
        val half = LensPlanner.lenses(listOf(flagship, wide), Facing.BACK).first()
        assertEquals("0.5x", half.label)
        assertTrue(half.optical)
    }
}
