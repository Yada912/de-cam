package io.github.yada912.decam.core

import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capture.CaptureBudget
import io.github.yada912.decam.core.capture.LongExposures
import io.github.yada912.decam.core.capture.SpeedRamp
import io.github.yada912.decam.core.config.CaptureConfig
import io.github.yada912.decam.core.config.HudConfig
import io.github.yada912.decam.core.config.HudConfigCodec
import io.github.yada912.decam.core.config.LayoutConfig
import io.github.yada912.decam.core.config.StorageConfig
import io.github.yada912.decam.core.config.StyleConfig
import io.github.yada912.decam.core.exposure.ExposureMath
import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.LongBounds
import io.github.yada912.decam.core.exposure.Shutter
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorLayout
import io.github.yada912.decam.core.pano.Lens
import io.github.yada912.decam.core.pano.Orientation
import io.github.yada912.decam.core.pano.PanoramaCanvas
import io.github.yada912.decam.core.pano.PanoramaGuide
import io.github.yada912.decam.core.pano.PanoramaHint
import io.github.yada912.decam.core.pano.PanoramaKind
import io.github.yada912.decam.core.pano.Projection
import io.github.yada912.decam.core.pano.Quat
import io.github.yada912.decam.core.pano.SphereCrop
import io.github.yada912.decam.core.style.PhotoStyle
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.abs

class CaptureTest {
    private val s = 1_000_000_000L

    @Test
    fun `durations are read the way people write them`() {
        val expected = mapOf(
            "1/4" to 0.25, "2.5" to 2.5, "2,5" to 2.5, "90s" to 90.0, "2:30" to 150.0, "1:00:00" to 3600.0, "1h 30m" to 5400.0, "45 m" to 2700.0,
        )
        expected.forEach { (text, seconds) -> assertEquals(text, seconds, LongExposures.parse(text)!!, 1e-9) }
        listOf("", "abc", "1/0", "-5", "0", "13h", "5x", "1:2:3:4").forEach { assertNull(it, LongExposures.parse(it)) }
        assertEquals(listOf("1/4", "2.5s", "1m 30s", "2h"), listOf(0.25, 2.5, 90.0, 7200.0).map(LongExposures::label))
    }

    @Test
    fun `long exposure keeps the brightness and takes the longest frames it can`() {
        val p = LongExposures.plan(600 * s, s / 100, 800, s / 2, IntBounds(100, 3200))
        assertEquals(s * 8 / 100, p.frameExposureNs)
        assertEquals(100, p.iso)
        // Dark enough that the sensor's own limit is reached, so ISO has to make up the rest.
        val dark = LongExposures.plan(600 * s, s / 10, 1600, s / 2, IntBounds(100, 3200))
        assertEquals(s / 2, dark.frameExposureNs)
        assertEquals(320, dark.iso)
        assertNull(LongExposures.plan(5 * s, s / 30, 100, null, null).frameExposureNs)
        assertTrue(8 * 3600 * s / LongExposures.plan(8 * 3600 * s, null, null, null, null).minIntervalNs <= 60_001)
    }

    @Test
    fun `photo count learns the real file size and respects the reserve`() {
        val b = CaptureBudget()
        val mp = 12_000_000L
        val guess = b.photoBytes(mp, 95, null)
        assertTrue("$guess", guess in 3_000_000..6_000_000)
        repeat(20) { b.onPhoto(2_400_000, mp) }
        assertEquals(2_400_000.0, b.photoBytes(mp, 95, null).toDouble(), 10.0)
        assertEquals(100, b.photosLeft(340_000_000, 100_000_000, 2_400_000))
        assertEquals(0, b.photosLeft(50, 100, 10))
        assertEquals(26_400_000.0, b.photoBytes(mp, 95, Dim(4000, 3000)).toDouble(), 10.0)
    }

    @Test
    fun `time-lapse keeps an even rate and slow motion keeps every frame`() {
        val fast = SpeedRamp(10.0)
        val kept = (0 until 600L).mapNotNull { fast.map(5 * s + it * s / 30) }
        assertEquals(60, kept.size)
        assertTrue(kept.zipWithNext { a, b -> b - a }.all { abs(it - s / 30) < 1000 })
        val slow = SpeedRamp(0.5)
        val all = (0 until 60L).mapNotNull { slow.map(it * s / 60) }
        assertEquals(60, all.size)
        assertEquals(s / 30.0, (all[1] - all[0]).toDouble(), 10.0)
    }

    @Test
    fun `styles leave neutral alone, protect skin and make mono grey`() {
        assertTrue(PhotoStyle().isNeutral)
        assertNull(PhotoStyle().toLut())
        val (r, g, b) = PhotoStyle(color = -1f).apply(0.8f, 0.55f, 0.45f)
        assertTrue("$r $g $b", abs(r - g) < 0.01 && abs(g - b) < 0.01)
        PhotoStyle.PRESETS.forEach { p ->
            var last = -1f
            for (i in 0..50) p.apply(i / 50f, i / 50f, i / 50f).let { (_, y, _) ->
                assertTrue("${p.name} never reverses light and dark", y >= last - 1e-4)
                last = y
            }
        }
    }

    private fun looking(yaw: Double, pitch: Double, roll: Double = 0.0) =
        Quat.axis(-yaw, 0.0, 0.0, 1.0) * Quat.axis(90 + pitch, 1.0, 0.0, 0.0) * Quat.axis(-roll, 0.0, 0.0, 1.0)

    @Test
    fun `phone orientation becomes yaw, pitch, roll and screen position`() {
        val v = Orientation.view(looking(30.0, 10.0, 5.0))
        assertEquals(30.0, v.yaw, 1e-6)
        assertEquals(10.0, v.pitch, 1e-6)
        assertEquals(5.0, v.roll, 1.0)
        val lens = Lens(1000.0, 1080, 1440)
        val centre = Orientation.project(looking(30.0, 10.0), lens, 30.0, 10.0)!!
        assertEquals(0.5f, centre.first, 1e-4f)
        assertEquals(0.5f, centre.second, 1e-4f)
        assertTrue("right is right", Orientation.project(looking(0.0, 0.0), lens, 10.0, 0.0)!!.first > 0.6)
        assertTrue("up is up", Orientation.project(looking(0.0, 0.0), lens, 0.0, 10.0)!!.second < 0.45)
        assertNull(Orientation.project(looking(0.0, 0.0), lens, 180.0, 0.0))
    }

    @Test
    fun `a sweep takes more frames the slower it is, and a fast turn is held back`() {
        val lens = Lens(1000.0, 1080, 1440)
        fun shots(speed: Double): Int {
            val guide = PanoramaGuide(PanoramaKind.SWEEP, lens, 180.0)
            var shots = 0
            var i = 0
            // Across the 180 degree seam.
            while (true) {
                val step = guide.step(looking(170 + i * speed / 30, 0.0), i * s / 30, 5_000_000)
                if (step.capture) shots++
                if (step.hint == PanoramaHint.DONE) return shots
                assertTrue(i++ < 3_000)
            }
        }
        val slow = shots(8.0)
        val quick = shots(40.0)
        assertTrue("$slow slow, $quick quick", slow in 35..60 && quick in 20..30)
        val guide = PanoramaGuide(PanoramaKind.SWEEP, lens)
        guide.step(looking(0.0, 0.0), 0)
        assertNull("either side is fine", guide.next)
        assertEquals(PanoramaHint.SLOWER, guide.step(looking(10.0, 0.0), s / 30).hint)
        assertTrue("arrow goes on to the right", guide.next!!.yaw > 20)
        assertTrue("a long exposure asks for a slower turn", PanoramaGuide.speedLimit(33_000_000) < PanoramaGuide.speedLimit(5_000_000) / 2)
    }

    /** Somebody who knows nothing and turns to wherever the arrow points, with an unsteady hand. */
    private fun follow(lens: Lens, speed: Double, seed: Int): Triple<Int, Double, List<Quat>> {
        val random = kotlin.random.Random(seed)
        val guide = PanoramaGuide(PanoramaKind.SPHERE, lens)
        var yaw = 77.0
        var pitch = 4.0
        val shots = mutableListOf<Quat>()
        var i = 0
        while (true) {
            val q = looking(yaw, pitch, 4 * kotlin.math.sin(i / 40.0))
            val step = guide.step(q, i * s / 30, 10_000_000)
            if (step.capture) shots += q
            if (step.hint == PanoramaHint.DONE) return Triple(shots.size, i / 30.0, shots)
            assertTrue("never ends, ${guide.open.size / 3} missing, next ${guide.next}", i++ < 30 * 600)
            val (degrees, right, up) = Projection(looking(yaw, pitch), lens).way(
                Orientation.direction(guide.next!!.yaw + guide.heading!!, guide.next!!.pitch).map { it.toFloat() }.toFloatArray(),
            )
            val go = minOf(degrees.toDouble(), speed / 30)
            pitch = (pitch + up * go + random.nextDouble(-0.1, 0.1)).coerceIn(-89.9, 89.9)
            yaw += right * go / cos(Math.toRadians(pitch)).coerceAtLeast(0.1) + random.nextDouble(-0.1, 0.1)
        }
    }

    @Test
    fun `following the arrow covers the whole sphere with many photos`() {
        for (lens in listOf(Lens(1000.0, 1080, 1440), Lens(1450.0, 1080, 1440), Lens(700.0, 1080, 1440))) for (speed in listOf(12.0, 30.0)) {
            val (count, seconds, shots) = follow(lens, speed, 5)
            println("sphere, ${lens.horizontalFov.roundToInt()} degree lens at $speed a second: $count photos in $seconds s")
            // Round at each height plus the way between, with some slack for the hand.
            val least = PanoramaGuide.rings(lens).sumOf { 360 * cos(Math.toRadians(it)) } / speed
            assertTrue("$seconds s, at best $least", seconds < least * 1.5 + 20)
            assertTrue("$count photos", count > 50)
            for (yaw in -180..175 step 5) for (pitch in -90..90 step 5) {
                assertTrue("hole at $yaw, $pitch", shots.any { q -> Orientation.project(q, lens, yaw.toDouble(), pitch.toDouble())?.let { (x, y) -> x in 0.02f..0.98f && y in 0.02f..0.98f } == true })
            }
        }
    }

    @Test
    fun `the arrow points the right way even behind the camera`() {
        val lens = Lens(1000.0, 1080, 1440)
        val p = Projection(looking(20.0, 0.0), lens)
        fun way(yaw: Double, pitch: Double) = p.way(Orientation.direction(yaw, pitch).map { it.toFloat() }.toFloatArray())
        way(60.0, 0.0).let { (d, r, _) -> assertEquals(40f, d, 0.1f); assertTrue(r > 0.99) }
        way(-130.0, 0.0).let { (d, r, _) -> assertEquals(150f, d, 0.1f); assertTrue(r < -0.99) }
        way(20.0, 30.0).let { (d, _, u) -> assertEquals(30f, d, 0.1f); assertTrue(u > 0.99) }
    }

    @Test
    fun `panorama canvas fits its memory limit`() {
        val lens = Lens(1000.0, 1080, 1440)
        val sweep = PanoramaCanvas.plan(PanoramaKind.SWEEP, lens, 16_000_000)
        assertTrue("$sweep", sweep.width.toLong() * sweep.height <= 16_000_000 && sweep.fullWidth > 5000)
        val sphere = PanoramaCanvas.plan(PanoramaKind.SPHERE, lens, 8_400_000)
        assertEquals(sphere.fullHeight, sphere.height)
        assertTrue(sphere.width.toLong() * sphere.height <= 8_400_000)
    }

    @Test
    fun `jpeg metadata survives an edit and carries the sphere tags`() {
        val picture = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDA.toByte(), 0, 2, 1, 2, 3)
        val turned = JpegTags.insert(picture, JpegTags.orientation(6))
        val exif = JpegTags.exif(turned)!!
        assertArrayEquals(JpegTags.orientation(6), exif)
        val withLink = exif.copyOf().also { it[it.size - 1] = 40 }
        assertArrayEquals(exif, JpegTags.withoutThumbnail(withLink))
        assertNull(JpegTags.exif(picture))
        assertNull(JpegTags.xmp(turned))
        val ball = JpegTags.sphere(SphereCrop(4096, 0, 0, 4096, 2048))
        assertArrayEquals(ball, JpegTags.xmp(JpegTags.insert(picture, exif, ball)))
        val sphere = JpegTags.insert(picture, JpegTags.sphere(SphereCrop(4096, 0, 0, 4096, 2048)))
        val text = String(sphere, Charsets.ISO_8859_1)
        assertTrue("GPano:FullPanoWidthPixels=\"4096\"" in text && "equirectangular" in text)
        assertEquals("length covers the block exactly", 0xDA, sphere[2 + 2 + ((sphere[4].toInt() and 0xFF) shl 8) + (sphere[5].toInt() and 0xFF) + 1].toInt() and 0xFF)
        assertFalse(sphere.size == picture.size)
    }

    @Test
    fun `small screens stay inside the viewfinder and keep the picture's shape`() {
        val kinds = MonitorKind.entries
        val aspect = 3f / 4
        for (top in listOf(true, false)) for (size in MonitorLayout.SIZES.values) {
            val placed = MonitorLayout.place(kinds, null, size, top, aspect, 0.1f, 0.1f)
            assertTrue(placed.size >= 2)
            placed.forEach { assertTrue("$it", it.rect.left >= 0 && it.rect.left + it.rect.width <= 1 && it.rect.top >= 0.1f && it.rect.top + it.rect.height <= 1f) }
            for (a in placed) for (b in placed) if (a != b) {
                assertFalse("$a over $b", a.rect.left < b.rect.left + b.rect.width && b.rect.left < a.rect.left + a.rect.width &&
                    a.rect.top < b.rect.top + b.rect.height && b.rect.top < a.rect.top + a.rect.height)
            }
        }
        val four = MonitorLayout.place(kinds.take(4), null, 0.22f, false, aspect, 0.1f, 0.1f)
        assertEquals(1, four.map { it.rect.top }.distinct().size)
        val scope = MonitorLayout.place(listOf(MonitorKind.VECTORSCOPE), null, 0.3f, true, aspect, 0f, 0f).single().rect
        assertEquals("square in pixels", scope.width * aspect, scope.height, 1e-4f)
    }

    @Test
    fun `a still may be longer than a frame and a video may not`() {
        val bounds = LongBounds(s / 8000, 10 * s)
        val iso = IntBounds(100, 3200)
        assertEquals(4 * s, ExposureMath.resolveStill(Shutter.Speed(4 * s), 100, 30.0, bounds, iso).exposureNs)
        assertEquals(s / 30, ExposureMath.resolve(Shutter.Speed(4 * s), 100, 30.0, bounds, iso).exposureNs)
        assertEquals(s / 60.0, ExposureMath.resolveStill(Shutter.Angle(180.0), 100, 30.0, bounds, iso).exposureNs.toDouble(), 2.0)
        assertEquals(10 * s, ExposureMath.speedStops(bounds).last())
    }

    @Test
    fun `new settings survive a round trip and bad ones are named`() {
        val style = PhotoStyle("Mine", tone = 0.3f, color = -0.2f, grain = 0.1f)
        val config = HudConfig(style = StyleConfig(current = style, saved = listOf(style)), capture = CaptureConfig(longSeconds = 5400.0, aspect = "1:1"))
        assertEquals(config, HudConfigCodec.decode(HudConfigCodec.encode(config)).config)
        val bad = HudConfigCodec.validate(config.copy(capture = CaptureConfig(aspect = "5:4", longSeconds = Double.NaN), storage = StorageConfig(1), layout = LayoutConfig(modes = emptyList())))
        assertEquals("${bad.errors}", 4, bad.errors.size)
        assertEquals("an old file with a removed key still loads", listOf("histogram"), HudConfigCodec.decode("""{"monitoring":{"scope":"parade","screens":["histogram","x"]}}""").config!!.monitoring.screens)
    }
}
