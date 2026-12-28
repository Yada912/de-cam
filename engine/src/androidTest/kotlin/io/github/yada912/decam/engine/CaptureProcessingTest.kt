package io.github.yada912.decam.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.yada912.decam.core.frame.FrameRect
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorScreen
import io.github.yada912.decam.core.pano.Lens
import io.github.yada912.decam.core.pano.Orientation
import io.github.yada912.decam.core.pano.PanoramaGuide
import io.github.yada912.decam.core.pano.PanoramaHint
import io.github.yada912.decam.core.pano.PanoramaKind
import io.github.yada912.decam.core.pano.Projection
import io.github.yada912.decam.core.pano.Quat
import io.github.yada912.decam.core.style.PhotoStyle
import io.github.yada912.decam.engine.capture.NativePano
import io.github.yada912.decam.engine.capture.NativeStack
import io.github.yada912.decam.engine.capture.PhotoEdit
import io.github.yada912.decam.engine.capture.PhotoProcessor
import io.github.yada912.decam.engine.gl.RenderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Stitching, stacking and styling against pictures whose right answer is known. */
@RunWith(AndroidJUnit4::class)
class CaptureProcessingTest {
    /** An invented world: soft noise at several sizes, wrapped round a sphere. Values are 0..255. */
    private fun world(d: DoubleArray): Double {
        fun lattice(x: Int, y: Int, z: Int): Double {
            var h = x * 374761393 + y * 668265263 + z * 1274126177
            h = (h xor (h ushr 13)) * 1103515245
            return ((h xor (h ushr 16)) and 0xFFFF) / 65535.0
        }
        fun noise(s: Double): Double {
            val x = d[0] * s + 50
            val y = d[1] * s + 50
            val z = d[2] * s + 50
            val ix = floor(x).toInt()
            val iy = floor(y).toInt()
            val iz = floor(z).toInt()
            fun f(t: Double) = t * t * (3 - 2 * t)
            val u = f(x - ix)
            val v = f(y - iy)
            val w = f(z - iz)
            var sum = 0.0
            for (i in 0..1) for (j in 0..1) for (k in 0..1) {
                sum += lattice(ix + i, iy + j, iz + k) * (if (i == 1) u else 1 - u) * (if (j == 1) v else 1 - v) * (if (k == 1) w else 1 - w)
            }
            return sum
        }
        return (noise(4.0) * 0.5 + noise(13.0) * 0.3 + noise(37.0) * 0.2) * 255
    }

    private fun looking(yaw: Double, pitch: Double, roll: Double) =
        Quat.axis(-yaw, 0.0, 0.0, 1.0) * Quat.axis(90 + pitch, 1.0, 0.0, 0.0) * Quat.axis(-roll, 0.0, 0.0, 1.0)

    private fun photograph(q: Quat, w: Int, h: Int, f: Double, light: Double): ByteBuffer {
        val out = ByteBuffer.allocateDirect(w * h * 4)
        val m = q.toMatrix()
        for (y in 0 until h) for (x in 0 until w) {
            val rx = (x + 0.5 - w / 2.0) / f
            val ry = -(y + 0.5 - h / 2.0) / f
            val n = 1 / sqrt(rx * rx + ry * ry + 1)
            val d = DoubleArray(3) { (m[it * 3] * rx + m[it * 3 + 1] * ry - m[it * 3 + 2]) * n }
            val v = (world(d) * light).toInt().coerceIn(0, 255).toByte()
            repeat(3) { out.put(v) }
            out.put(-1)
        }
        return out
    }

    /** Where frames are taken when somebody turns after the arrow at [speed] degrees a second. */
    private fun walk(lens: Lens, speed: Double): List<Pair<Double, Double>> {
        val guide = PanoramaGuide(PanoramaKind.SPHERE, lens)
        var yaw = 0.0
        var pitch = 0.0
        var i = 0L
        return buildList {
            while (true) {
                val step = guide.step(looking(yaw, pitch, 0.0), i++ * 33_333_333, 10_000_000)
                if (step.capture) add(yaw to pitch)
                if (step.hint == PanoramaHint.DONE) return@buildList
                val d = Orientation.direction(guide.next!!.yaw + guide.heading!!, guide.next!!.pitch)
                val (degrees, right, up) = Projection(looking(yaw, pitch, 0.0), lens).way(FloatArray(3) { d[it].toFloat() })
                val go = minOf(degrees.toDouble(), speed / 30)
                pitch = (pitch + up * go).coerceIn(-89.9, 89.9)
                yaw += right * go / kotlin.math.cos(Math.toRadians(pitch)).coerceAtLeast(0.1)
            }
        }
    }

    /** Average error of the stitched canvas against the world, and the share of the canvas that is covered. */
    private fun stitch(noise: Double, focalError: Double, sphere: Boolean, seed: Int = 7, settle: Boolean = true): Pair<Double, Int> {
        val w = 270
        val h = 360
        val f = 260.0
        val full = 1632
        val random = Random(seed)
        val pano = NativePano.create(Bitmap.createBitmap(full, full / 2, Bitmap.Config.ARGB_8888), 0)
        val report = FloatArray(5)
        val shots = if (sphere) walk(Lens(f, w, h), 25.0) else (0..20).map { it * 7.0 to sin(it * 0.7) * 1.5 }
        val wander = DoubleArray(3)
        val frames = mutableListOf<Bitmap>()
        shots.forEachIndexed { i, (yaw, pitch) ->
            val truth = looking(yaw, pitch, if (i == 0) 0.0 else random.nextDouble(-2.0, 2.0))
            // A gyroscope drifts, so each error builds on the last one.
            if (i > 0) for (a in 0..2) wander[a] = (wander[a] + (random.nextDouble() * 2 - 1) * noise).coerceIn(-1.5 * noise, 1.5 * noise)
            val sensed = Quat.axis(wander[0], 1.0, 0.0, 0.0) * Quat.axis(wander[1], 0.0, 1.0, 0.0) * Quat.axis(wander[2], 0.0, 0.0, 1.0) * truth
            val frame = photograph(truth, w, h, f, 1 + 0.06 * sin(i.toDouble()))
            assertTrue(NativePano.add(pano, frame, w, h, w * 4, (f * (1 + focalError)).toFloat(), sensed.toMatrix(), 1f, report))
            if (settle) frames += Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(frame.rewind()) }
        }
        if (settle) {
            val t = System.nanoTime()
            val scale = NativePano.settle(pano, Bitmap.createBitmap(full, full / 2, Bitmap.Config.ARGB_8888), 0)
            Log.i("DECAM_TEST", "settled ${shots.size} in ${(System.nanoTime() - t) / 1_000_000} ms, lens ${scale * (1 + focalError)}")
            frames.forEachIndexed { i, b -> assertTrue(NativePano.redraw(pano, i, b)) }
        }
        val picture = Bitmap.createBitmap(full, full / 2, Bitmap.Config.ARGB_8888)
        assertTrue(NativePano.read(pano, picture, 0, 0, full, full / 2))
        val bounds = IntArray(5)
        assertTrue(NativePano.bounds(pano, bounds))
        NativePano.destroy(pano)
        val points = buildList {
            for (y in 0 until full / 2 step 5) for (x in 0 until full step 5) {
                val c = Color.green(picture.getPixel(x, y))
                if (c != 0) add(Orientation.direction(((x + 0.5) / full - 0.5) * 360, (0.5 - (y + 0.5) / (full / 2)) * 180) to c)
            }
        }
        // A picture that is turned as a whole looks no worse, and nothing could tell. What counts is that its parts agree.
        fun off(turn: DoubleArray, step: Int): Double {
            val m = (Quat.axis(turn[0], 1.0, 0.0, 0.0) * Quat.axis(turn[1], 0.0, 1.0, 0.0) * Quat.axis(turn[2], 0.0, 0.0, 1.0)).toMatrix()
            return points.indices.step(step).map { i ->
                val (d, c) = points[i]
                abs(c - world(DoubleArray(3) { m[it * 3] * d[0] + m[it * 3 + 1] * d[1] + m[it * 3 + 2] * d[2] }))
            }.average()
        }
        val whole = DoubleArray(3)
        val sparse = maxOf(1, points.size / 2000)
        for (size in doubleArrayOf(0.4, 0.15, 0.05)) repeat(6) {
            for (axis in 0..2) for (way in listOf(-size, size)) {
                val tried = whole.copyOf().also { it[axis] += way }
                if (off(tried, sparse) < off(whole, sparse)) whole[axis] = tried[axis]
            }
        }
        val error = off(whole, 1)
        Log.i("DECAM_TEST", "stitch ${shots.size} photos, settled $settle noise $noise focal $focalError sphere $sphere: error $error, whole turned ${whole.toList()}, bounds ${bounds.toList()}, last ${report.toList()}")
        return error to bounds[4]
    }

    @Test
    fun stitcherCorrectsAnImperfectGyroscope() {
        val perfect = stitch(0.0, 0.0, sphere = false).first
        val rough = stitch(1.0, 0.0, sphere = false).first
        val wrongLens = stitch(0.7, 0.03, sphere = false).first
        // One degree of error is 4.5 pixels here. Uncorrected it gives an error of about 20.
        assertTrue("perfect $perfect", perfect < 2)
        assertTrue("rough $rough", rough < 2)
        assertTrue("wrong lens $wrongLens", wrongLens < 2)
    }

    /** Phones have been seen to be wrong by a factor of two. */
    @Test
    fun theLensIsMeasuredAndNotBelieved() {
        val first = looking(20.0, 0.0, 0.0)
        for ((yaw, pitch) in listOf(29.0 to 1.0, 12.0 to -2.0, 21.0 to 8.0)) {
            val second = looking(yaw, pitch, 1.0)
            val a = photograph(first, 270, 360, 260.0, 1.0)
            val b = photograph(second, 270, 360, 260.0, 1.05)
            val sensed = Quat.axis(0.3, 0.0, 0.0, 1.0) * second
            for (claimed in listOf(130f, 260f, 520f)) {
                val found = claimed * NativePano.measure(a, b, 270, 360, 1080, claimed, (first.inverse * sensed).toMatrix())
                Log.i("DECAM_TEST", "lens claimed $claimed turned to $yaw,$pitch: found $found")
                assertEquals("claimed $claimed at $yaw", 260f, found, 21f)
            }
        }
        val blank = ByteBuffer.allocateDirect(1080 * 360).apply { repeat(1080 * 360) { put(90) } }
        assertEquals("a blank wall changes nothing", 1f, NativePano.measure(blank, blank, 270, 360, 1080, 200f, looking(9.0, 0.0, 0.0).toMatrix()), 0f)
    }

    @Test
    fun sphereIsCoveredAndCloses() {
        val (error, covered) = stitch(0.7, 0.01, sphere = true)
        val oneByOne = stitch(0.7, 0.01, sphere = true, settle = false).first
        assertTrue("covered $covered", covered >= 985)
        assertTrue("$oneByOne one by one, $error together", error < oneByOne / 3 && error < 2)
    }

    /** At the size a phone uses. An emulator's time says little about a phone, but much about a change. */
    @Test
    fun stitchingAtFullSizeKeepsUp() {
        val f = 1000.0
        val canvas = Bitmap.createBitmap(6272, 3136, Bitmap.Config.ARGB_8888)
        val pano = NativePano.create(canvas, 0)
        val report = FloatArray(5)
        val times = (0..6).map { i ->
            val q = looking(i * 6.0, 0.0, 0.0)
            val frame = photograph(q, 1080, 1440, f, 1.0)
            val t = System.nanoTime()
            assertTrue(NativePano.add(pano, frame, 1080, 1440, 4320, f.toFloat(), (Quat.axis(0.2 * i, 0.0, 0.0, 1.0) * q).toMatrix(), 1f, report))
            (System.nanoTime() - t) / 1_000_000
        }
        NativePano.destroy(pano)
        canvas.recycle()
        Log.i("DECAM_TEST", "stitching at full size $times ms")
        assertTrue("$times", times.drop(1).average() < 400)
    }

    @Test
    fun sweepLosesItsRaggedEdgesAndMayCrossTheSeam() {
        val pano = NativePano.create(Bitmap.createBitmap(1632, 400, Bitmap.Config.ARGB_8888), 200)
        for (yaw in listOf(150.0, 165.0, 180.0, 195.0)) {
            NativePano.add(pano, photograph(looking(yaw, 0.0, 0.0), 270, 360, 260.0, 1.0), 270, 360, 1080, 260f, looking(yaw, 0.0, 0.0).toMatrix(), 1f, FloatArray(5))
        }
        val b = IntArray(5)
        assertTrue(NativePano.bounds(pano, b))
        val picture = Bitmap.createBitmap(b[1], b[3], Bitmap.Config.ARGB_8888)
        assertTrue(NativePano.read(pano, picture, b[0], b[2], b[1], b[3]))
        NativePano.destroy(pano)
        assertTrue("${b.toList()}", b[0] + b[1] > 1632 && b[1] in 380..520 && b[3] in 200..380)
        for (x in 0 until b[1] step 7) for (y in 0 until b[3] step 7) assertTrue("hole at $x,$y", Color.green(picture.getPixel(x, y)) > 0)
    }

    private fun flat(value: Int, w: Int = 8, h: Int = 8) = ByteBuffer.allocateDirect(w * h * 4).apply { repeat(w * h * 4) { put(value.toByte()) } }

    @Test
    fun stackAveragesLightAndKeepsTheBrightest() {
        val out = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val average = NativeStack.create(8, 8, false)
        listOf(200, 100, 100, 100).forEach { assertTrue(NativeStack.add(average, flat(it), 32)) }
        assertTrue(NativeStack.resolve(average, out, 1f))
        assertEquals("light is averaged, not pixel values", sqrt((200.0 * 200 + 3 * 100 * 100) / 4), Color.red(out.getPixel(3, 3)).toDouble(), 1.0)
        assertTrue(NativeStack.resolve(average, out, 4f))
        assertEquals("two stops more", 255, Color.red(out.getPixel(3, 3)))
        NativeStack.destroy(average)
        val trails = NativeStack.create(8, 8, true)
        listOf(20, 250, 20).forEach { NativeStack.add(trails, flat(it), 32) }
        NativeStack.resolve(trails, out, 1f)
        assertEquals(250, Color.red(out.getPixel(0, 7)))
        NativeStack.destroy(trails)
        val night = NativeStack.create(8, 8, false)
        repeat(300) { NativeStack.add(night, flat(30), 32) }
        NativeStack.resolve(night, out, 0f)
        assertTrue("dark scenes are lifted, by four stops at most", Color.red(out.getPixel(4, 4)) in 110..122)
        NativeStack.destroy(night)
    }

    /** One look, three programs: Kotlin's formula, the GPU's and the C++ table used on saved photos. */
    @Test
    fun savedStyleMatchesTheViewfinder() {
        val b = Bench()
        try {
            val colors = listOf(Color.rgb(200, 150, 125), Color.rgb(90, 150, 60), Color.rgb(30, 40, 90), Color.GRAY, Color.rgb(250, 240, 40), Color.rgb(12, 10, 8))
            var worst = 0
            for (style in PhotoStyle.PRESETS.map { it.copy(grain = 0f) } + PhotoStyle("x", 0.7f, 0.8f, -0.6f, 0.5f)) {
                b.render.settings = RenderSettings(style = style)
                for (color in colors) {
                    val shown = b.draw { it.drawColor(color) }.getPixel(9, 9)
                    val saved = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
                    PhotoProcessor.style(saved, style)
                    val p = saved.getPixel(1, 1)
                    val gap = maxOf(abs(Color.red(p) - Color.red(shown)), abs(Color.green(p) - Color.green(shown)), abs(Color.blue(p) - Color.blue(shown)))
                    worst = maxOf(worst, gap)
                    assertTrue("${style.name} on ${Integer.toHexString(color)}: saved ${Integer.toHexString(p)} shown ${Integer.toHexString(shown)}", gap <= 6)
                }
            }
            Log.i("DECAM_TEST", "worst gap between saved and shown style $worst of 255")
        } finally {
            b.close()
        }
    }

    @Test
    fun editedPhotoKeepsItsDirectionAndLosesOnlyTheCrop() {
        val source = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(90, 150, 60)) }
        val raw = ByteArrayOutputStream().also { source.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        val tagged = JpegTags.insert(raw, JpegTags.orientation(6))
        val out = PhotoProcessor.edit(tagged, PhotoEdit(PhotoStyle(color = -1f), 16f / 9))
        assertEquals(6, ExifInterface(out.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        val picture = BitmapFactory.decodeByteArray(out, 0, out.size)
        assertEquals("400x224", "${picture.width}x${picture.height}")
        val p = picture.getPixel(200, 100)
        assertTrue("grey", abs(Color.red(p) - Color.green(p)) < 4)
    }

    @Test
    fun smallScreensShowClippingFocusAndZoomInPlace() {
        val b = Bench(512, 512)
        try {
            val rects = listOf(MonitorKind.CLIPPING, MonitorKind.FOCUS_MAP, MonitorKind.ZOOM, MonitorKind.PEAKING).mapIndexed { i, k ->
                MonitorScreen(k, FrameRect(0.25f * i, 0f, 0.25f, 0.25f))
            }
            b.render.settings = RenderSettings(screens = rects, zoom = 4f, zoomX = 0.9f, zoomY = 0.9f)
            val out = b.draw { c ->
                c.drawColor(Color.rgb(90, 90, 90))
                c.drawRect(0f, 0f, 128f, 512f, Paint().apply { color = Color.WHITE })
                c.drawRect(128f, 0f, 256f, 512f, Paint().apply { color = Color.BLACK })
                for (x in 256 until 384 step 4) c.drawRect(x.toFloat(), 0f, x + 2f, 512f, Paint().apply { color = Color.WHITE })
                c.drawRect(448f, 448f, 512f, 512f, Paint().apply { color = Color.GREEN })
            }
            val white = out.getPixel(8, 64)
            assertTrue("lost highlights are red", Color.red(white) > 240 && Color.green(white) < 20)
            val black = out.getPixel(48, 64)
            assertTrue("lost shadows are blue", Color.blue(black) > 240 && Color.red(black) < 60)
            val sharp = out.getPixel(128 + 80, 64)
            val soft = out.getPixel(128 + 112, 64)
            assertTrue("sharp ${Integer.toHexString(sharp)} soft ${Integer.toHexString(soft)}", Color.red(sharp) > Color.red(soft) + 60)
            val zoomed = out.getPixel(256 + 110, 110)
            assertTrue("the zoom shows the chosen corner", Color.green(zoomed) > 240 && Color.red(zoomed) < 20)
            val below = out.getPixel(480, 480)
            assertTrue("the viewfinder itself stays clean", Color.green(below) > 240 && Color.red(below) < 20)
        } finally {
            b.close()
        }
    }

    @Test
    fun everyScopeDrawsSomething() {
        val b = Bench(256, 256)
        try {
            val kinds = MonitorKind.entries.filter { !it.picture }
            b.render.settings = RenderSettings(screens = kinds.mapIndexed { i, k -> MonitorScreen(k, FrameRect(0.25f * i, 0f, 0.25f, 0.5f)) })
            val out = b.draw { c -> for (x in 0 until 256) c.drawRect(x.toFloat(), 0f, x + 1f, 256f, Paint().apply { color = Color.rgb(x, 60, 255 - x) }) }
            kinds.forEachIndexed { i, kind ->
                val lit = (0 until 64).sumOf { x -> (0 until 128).count { y -> out.getPixel(64 * i + x, y).let { p -> Color.red(p) + Color.green(p) + Color.blue(p) > 380 } } }
                assertTrue("$kind lit $lit", lit in 20..6000)
            }
        } finally {
            b.close()
        }
    }

    /** Keeps the formula in the test honest: the canvas and the world must agree on where north is. */
    @Test
    fun directionsAgree() {
        val d = Orientation.direction(30.0, 20.0)
        assertEquals(30.0, atan2(d[0], d[1]) * 180 / PI, 1e-9)
        assertEquals(20.0, asin(d[2]) * 180 / PI, 1e-9)
    }
}
