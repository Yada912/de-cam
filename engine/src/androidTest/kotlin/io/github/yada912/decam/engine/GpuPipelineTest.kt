package io.github.yada912.decam.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.scan.Detection
import io.github.yada912.decam.core.scan.DetectionKind
import io.github.yada912.decam.engine.gl.PictureView
import io.github.yada912.decam.engine.gl.RenderSettings
import io.github.yada912.decam.core.frame.FrameRect
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorScreen
import io.github.yada912.decam.engine.gl.Shaders
import io.github.yada912.decam.core.style.PhotoStyle
import io.github.yada912.decam.engine.vision.NativeFrameStats
import io.github.yada912.decam.engine.vision.VisionPipeline
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import kotlin.math.abs

/** Runs the real shaders on the device GPU and checks the pixels against known answers. */
@RunWith(AndroidJUnit4::class)
class GpuPipelineTest {
    private var bench: Bench? = null
    private fun bench(w: Int = 256, h: Int = 256, ow: Int = w, oh: Int = h, rotation: Int = 0) =
        Bench(w, h, ow, oh, rotation).also { bench = it }

    @After
    fun close() {
        bench?.close()
    }

    private fun near(expected: Int, actual: Int, tolerance: Int, message: String = "") {
        val worst = maxOf(
            abs(Color.red(expected) - Color.red(actual)), abs(Color.green(expected) - Color.green(actual)),
            abs(Color.blue(expected) - Color.blue(actual)),
        )
        assertTrue("$message expected ${Integer.toHexString(expected)} got ${Integer.toHexString(actual)}", worst <= tolerance)
    }

    /** Red, green, blue and yellow quarters, so any flip or turn shows. */
    private fun quarters(c: android.graphics.Canvas, w: Int, h: Int) {
        val p = Paint()
        for ((i, color) in listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).withIndex()) {
            p.color = color
            val x = (i % 2) * w / 2f
            val y = (i / 2) * h / 2f
            c.drawRect(x, y, x + w / 2f, y + h / 2f, p)
        }
    }

    private fun corners(b: Bitmap) = listOf(
        b.getPixel(b.width / 4, b.height / 4), b.getPixel(b.width * 3 / 4, b.height / 4),
        b.getPixel(b.width / 4, b.height * 3 / 4), b.getPixel(b.width * 3 / 4, b.height * 3 / 4),
    )

    @Test
    fun pictureComesOutUprightAndUnchanged() {
        val out = bench().draw { quarters(it, 256, 256) }
        listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).zip(corners(out)).forEach { (e, a) -> near(e, a, 2) }
    }

    @Test
    fun rotationTurnsThePictureAndCropFillsTheTarget() {
        val out = bench(rotation = 90).draw { quarters(it, 256, 256) }
        val seen = corners(out)
        // Which way it turns is part of the contract the recorder's orientation tag relies on.
        val clockwise = listOf(Color.BLUE, Color.RED, Color.YELLOW, Color.GREEN)
        clockwise.zip(seen).forEach { (e, a) -> near(e, a, 2, "turned") }
        close()
        // A wide picture in a tall target loses its sides, not its shape.
        val tall = bench(512, 256, 128, 256).draw { c ->
            c.drawRect(192f, 0f, 320f, 256f, Paint().apply { color = Color.WHITE })
        }
        near(Color.WHITE, tall.getPixel(3, 128), 2)
        near(Color.WHITE, tall.getPixel(124, 128), 2)
    }

    @Test
    fun lutMatchesTheCpuReference() {
        val b = bench()
        val lut = CubeLut.generate(17, "twist") { r, g, bl -> Triple(r * r, (g + bl) / 2, 1 - bl * r) }
        b.render.setLut(lut)
        b.render.settings = RenderSettings(lutEnabled = true)
        val samples = List(64) { i -> Color.rgb((i * 37) % 256, (i * 91 + 13) % 256, (i * 151 + 77) % 256) }
        val out = b.draw { c ->
            samples.forEachIndexed { i, color ->
                val x = (i % 8) * 32f
                val y = (i / 8) * 32f
                c.drawRect(x, y, x + 32, y + 32, Paint().apply { this.color = color })
            }
        }
        samples.forEachIndexed { i, s ->
            val e = lut.sample(Color.red(s) / 255f, Color.green(s) / 255f, Color.blue(s) / 255f)
            val expected = Color.rgb(Math.round(e[0] * 255), Math.round(e[1] * 255), Math.round(e[2] * 255))
            near(expected, out.getPixel(i % 8 * 32 + 16, i / 8 * 32 + 16), 2, "sample $i")
        }
    }

    @Test
    fun falseColourZebraAndPeakingMarkTheRightPixels() {
        val b = bench()
        fun grey(ire: Float) = Math.round(ire * 2.55f).let { Color.rgb(it, it, it) }
        fun flat(ire: Float) = b.draw { it.drawColor(grey(ire)) }.getPixel(100, 100)
        b.render.settings = RenderSettings(view = PictureView.FALSE_COLOR)
        near(Color.rgb(26, 179, 51), flat(42f), 3, "middle grey is green")
        near(Color.rgb(242, 0, 0), flat(100f), 3, "clipping is red")
        near(Color.rgb(89, 0, 140), flat(0f), 3, "black is purple")
        near(grey(75f), flat(75f), 3, "other levels stay grey")

        b.render.settings = RenderSettings(zebraHighIre = 95f)
        val hot = b.draw { it.drawColor(grey(98f)) }
        val dark = (0 until 160).count { Color.red(hot.getPixel(it, 100)) < 20 }
        assertEquals("half the pixels are striped", 80, dark)
        val normal = b.draw { it.drawColor(grey(90f)) }
        assertTrue((0 until 160).none { Color.red(normal.getPixel(it, 100)) < 20 })

        b.render.settings = RenderSettings(peakingThreshold = 0.2f, peakingColor = floatArrayOf(1f, 0f, 0f))
        val edge = b.draw { it.drawRect(128f, 0f, 256f, 256f, Paint().apply { color = Color.WHITE }) }
        near(Color.RED, edge.getPixel(128, 100), 3, "edge")
        near(Color.WHITE, edge.getPixel(200, 100), 3, "flat area")
    }

    @Test
    fun neutralStyleIsUntouchedAndSkinIsProtected() {
        val b = bench()
        val skin = Color.rgb(200, 150, 125)
        val leaf = Color.rgb(90, 150, 60)
        fun shift(color: Int): Int {
            val out = b.draw { it.drawColor(color) }.getPixel(10, 10)
            return abs(Color.red(out) - Color.red(color)) + abs(Color.green(out) - Color.green(color)) + abs(Color.blue(out) - Color.blue(color))
        }
        assertTrue(shift(skin) <= 3)
        b.render.settings = RenderSettings(style = PhotoStyle(color = 1f))
        val skinShift = shift(skin)
        val leafShift = shift(leaf)
        assertTrue("leaf $leafShift must move more than skin $skinShift", leafShift > skinShift * 1.4)
    }

    @Test
    fun histogramCountsEveryPixelInTheRightBin() {
        val b = bench()
        assumeTrue("No compute shaders on this GPU", b.render.gpu.atLeast(3, 1))
        b.render.settings = RenderSettings(screens = listOf(MonitorScreen(MonitorKind.HISTOGRAM, FrameRect(0f, 0f, 0.5f, 0.2f))))
        b.draw { c ->
            c.drawColor(Color.rgb(64, 64, 64))
            c.drawRect(0f, 0f, 128f, 256f, Paint().apply { color = Color.rgb(200, 200, 200) })
        }
        val bins = assertNotNull(b.render.readScopeBins()).let { b.render.readScopeBins()!! }
        for (channel in 0..3) {
            val h = bins.copyOfRange(channel * Shaders.BINS, (channel + 1) * Shaders.BINS)
            assertEquals("every pixel counted once", 65_536, h.sum())
            assertEquals(32_768.0, (62..66).sumOf { h[it] }.toDouble(), 700.0)
            assertEquals(32_768.0, (198..202).sumOf { h[it] }.toDouble(), 700.0)
        }
        b.render.settings = RenderSettings(screens = listOf(MonitorScreen(MonitorKind.PARADE, FrameRect(0f, 0f, 0.5f, 0.2f))))
        b.draw { it.drawColor(Color.rgb(255, 0, 0)) }
        val parade = b.render.readScopeBins()!!.slice(Shaders.BINS * 4 until Shaders.WAVEFORM_AT)
        assertEquals(65_536 * 3, parade.sum())
        assertEquals("red column 0 sits at the top", 512, parade[Shaders.PARADE_LEVELS - 1])
        assertEquals("green column 0 sits at the bottom", 512, parade[Shaders.PARADE_COLUMNS * Shaders.PARADE_LEVELS])
    }

    @Test
    fun barcodeIsReadThroughTheWholeGpuPath() {
        val b = bench(768, 1024, 192, 256)
        var sharp = -1.0
        val vision = VisionPipeline { _, value -> sharp = value }
        b.render.setAnalysis(vision.surface, VisionPipeline.WIDTH, VisionPipeline.HEIGHT, vision::wants)
        val black = Paint().apply { color = Color.BLACK }
        val words = Paint().apply { color = Color.BLACK; textSize = 64f; isAntiAlias = true }
        val modules = Ean13.modules("8886008101053")
        var found: List<Detection> = emptyList()
        val until = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < until && found.map { it.kind }.toSet().size < 2) {
            b.draw { c ->
                c.drawColor(Color.WHITE)
                modules.forEachIndexed { i, m -> if (m == '1') c.drawRect(146f + i * 5, 500f, 151f + i * 5, 700f, black) }
                c.drawText("AIR MINERAL", 150f, 300f, words)
            }
            Thread.sleep(50)
            found = vision.detections.value
        }
        val code = found.firstOrNull { it.kind == DetectionKind.PRODUCT_BARCODE }
        assertEquals("8886008101053", code?.value)
        val box = code!!.box!!
        assertTrue("box $box is upright and in place", box.top in 0.40f..0.55f && box.left in 0.12f..0.25f)
        assertTrue("$found ${vision.stats}", found.any { it.kind == DetectionKind.TEXT && it.value.contains("MINERAL") })
        assertTrue(sharp > 0)
        android.util.Log.i("DECAM_TEST", "vision ${vision.stats}")
        vision.release()
    }

    @Test
    fun nativeCodeRanksBlurAndRejectsBadSizes() {
        val w = 256
        val sharp = ByteBuffer.allocateDirect(w * w)
        val soft = ByteBuffer.allocateDirect(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            sharp.put(y * w + x, if ((x / 8 + y / 8) % 2 == 0) 40 else (200).toByte())
            soft.put(y * w + x, (120 + 80 * kotlin.math.sin(x * Math.PI / 8) * kotlin.math.sin(y * Math.PI / 8)).toInt().toByte())
        }
        assertTrue(NativeFrameStats.sharpness(sharp, w, w, w) > 3 * NativeFrameStats.sharpness(soft, w, w, w))
        assertEquals(-1.0, NativeFrameStats.sharpness(sharp, w, w + 1, w), 0.0)
        assertEquals(-1.0, NativeFrameStats.sharpness(ByteBuffer.allocate(w * w), w, w, w), 0.0)
        assertFalse(NativeFrameStats.compact(sharp, w, ByteBuffer.allocateDirect(10), 200, w))
        val out = ByteBuffer.allocateDirect(200 * w)
        assertTrue(NativeFrameStats.compact(sharp, w, out, 200, w))
        assertEquals(sharp.get(3 * w + 7), out.get(3 * 200 + 7))
    }
}
