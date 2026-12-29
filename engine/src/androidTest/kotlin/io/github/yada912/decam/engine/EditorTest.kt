package io.github.yada912.decam.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.media.ImageReader
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yada912.decam.core.edit.Band
import io.github.yada912.decam.core.edit.Channel
import io.github.yada912.decam.core.edit.Crop
import io.github.yada912.decam.core.edit.Develop
import io.github.yada912.decam.core.edit.Dial
import io.github.yada912.decam.core.edit.Dials
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.core.edit.Mask
import io.github.yada912.decam.core.edit.MaskKind
import io.github.yada912.decam.core.edit.Point
import io.github.yada912.decam.core.edit.Recipe
import io.github.yada912.decam.core.edit.Spot
import io.github.yada912.decam.core.edit.VideoEdit
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.pano.SphereCrop
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.core.style.PhotoStyle
import io.github.yada912.decam.engine.edit.PhotoEditor
import io.github.yada912.decam.engine.edit.VideoEditor
import io.github.yada912.decam.engine.edit.VideoExport
import io.github.yada912.decam.engine.record.VideoRecorder
import io.github.yada912.decam.engine.record.VideoSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class EditorTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "editor").apply { mkdirs() }

    /** The names repeat from run to run, and the app remembers edits by name. */
    @org.junit.Before
    fun forget() {
        File(context.filesDir, "edits").listFiles()?.forEach { it.delete() }
    }

    private fun picture(w: Int, h: Int, draw: (Canvas) -> Unit) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun save(name: String, bitmap: Bitmap, exif: Int = 1): Uri {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
        return File(dir, "$name.jpg").let {
            it.writeBytes(JpegTags.insert(out.toByteArray(), JpegTags.orientation(exif)))
            Uri.fromFile(it)
        }
    }

    /** Four coloured corners on grey, with soft shapes and fine lines. */
    private fun scene(w: Int, h: Int) = picture(w, h) { c ->
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(40, 40, 40), Color.rgb(200, 200, 200), Shader.TileMode.CLAMP) })
        val s = minOf(w, h) / 5f
        val p = Paint()
        fun box(x: Float, y: Float, color: Int) = c.drawRect(x, y, x + s, y + s, p.apply { this.color = color })
        box(0f, 0f, Color.rgb(200, 50, 50))
        box(w - s, 0f, Color.rgb(50, 180, 50))
        box(0f, h - s, Color.rgb(50, 50, 200))
        box(w - s, h - s, Color.rgb(210, 200, 60))
        for (i in 0 until 40) c.drawLine(w / 2f - 80 + i * 4, h * 0.4f, w / 2f - 80 + i * 4, h * 0.6f, p.apply { color = if (i % 2 == 0) Color.rgb(90, 90, 90) else Color.rgb(150, 150, 150) })
    }

    private fun Bitmap.rgb(x: Float, y: Float) = getPixel((x * (width - 1)).toInt(), (y * (height - 1)).toInt()).let { intArrayOf(Color.red(it), Color.green(it), Color.blue(it)) }

    private fun near(what: String, expected: IntArray, actual: IntArray, by: Int) =
        assertTrue("$what: expected ${expected.toList()}, was ${actual.toList()}", (0..2).all { abs(expected[it] - actual[it]) <= by })

    private fun <T> edit(uri: Uri, block: suspend (PhotoEditor) -> T): T = runBlocking {
        val editor = PhotoEditor(context)
        try {
            editor.open(uri)
            block(editor)
        } finally {
            editor.close()
        }
    }

    private fun worst(a: Bitmap, b: Bitmap): Int {
        assertEquals(a.width to a.height, b.width to b.height)
        val x = IntArray(a.width)
        val y = IntArray(a.width)
        var worst = 0
        for (row in 0 until a.height) {
            a.getPixels(x, 0, a.width, 0, row, a.width, 1)
            b.getPixels(y, 0, a.width, 0, row, a.width, 1)
            for (i in x.indices) for (s in 0..16 step 8) worst = maxOf(worst, abs((x[i] shr s and 255) - (y[i] shr s and 255)))
        }
        return worst
    }

    @Test
    fun anUntouchedPhotoComesOutTheSame() {
        val uri = save("neutral", scene(2300, 1500))
        val before = BitmapFactory.decodeFile(uri.path)
        val after = edit(uri) { it.render(Recipe()) }
        val worst = worst(before, after)
        android.util.Log.i("DECAM_TEST", "neutral edit differs by $worst")
        assertTrue("differs by $worst", worst <= 1)
    }

    /** Every dial at both ends must draw without a fault, and must do something. */
    @Test
    fun everyDialDoesSomething() {
        val noisy = scene(480, 360).also { b ->
            val random = java.util.Random(1)
            for (y in 0 until b.height) for (x in 0 until b.width) b.getPixel(x, y).let { p ->
                fun n(v: Int) = (v + random.nextGaussian() * 6).toInt().coerceIn(0, 255)
                b.setPixel(x, y, Color.rgb(n(Color.red(p)), n(Color.green(p)), n(Color.blue(p))))
            }
            // Something of every hue, for the mixer.
            for (i in 0 until 360) for (y in 130..150) Color.HSVToColor(floatArrayOf(i.toFloat(), 0.6f, 0.7f)).let { c -> b.setPixel(60 + i, y, c) }
        }
        val uri = save("dials", noisy)
        edit(uri) { editor ->
            // Some dials only shape another one.
            fun start(d: Dial): Recipe = when (d) {
                Dials.SHARPEN_RADIUS, Dials.SHARPEN_MASK -> Recipe().with(Dials.SHARPEN, 80f)
                Dials.VIGNETTE_SIZE, Dials.VIGNETTE_FEATHER -> Recipe().with(Dials.VIGNETTE, -80f)
                Dials.GRAIN_SIZE -> Recipe().with(Dials.GRAIN, 80f)
                Dials.GRADE_BALANCE, Dials.GRADE_BLEND -> Recipe().with(Dials["grade.SHADOWS.saturation"]!!, 90f)
                else -> if (d.key.startsWith("grade.") && d.key.endsWith(".hue")) Recipe().with(Dials[d.key.replace("hue", "saturation")]!!, 90f) else Recipe()
            }
            val dead = ArrayList<String>()
            // Grain is sized for photos of many megapixels. On this small one its size cannot show.
            for (d in Dials.ALL - Dials.GRAIN_SIZE) {
                val base = editor.render(start(d))
                for (v in listOf(d.min, if (d.max == 360f) 180f else d.max).filter { it != d.default }) {
                    val out = editor.render(start(d).with(d, v))
                    worst(base, out).let { if (it < 4) dead += "$d at $v by $it" }
                    out.recycle()
                }
                base.recycle()
            }
            assertTrue("these do nothing: $dead", dead.isEmpty())
        }
    }

    @Test
    fun colourMatchesTheMathsInCore() {
        val uri = save("colour", scene(800, 600))
        val before = BitmapFactory.decodeFile(uri.path)
        val r = Recipe(style = PhotoStyle.PRESETS.first { it.name == "Vivid" }, curves = mapOf(Channel.ALL to listOf(Point(0f, 0.05f), Point(0.5f, 0.6f), Point(1f, 1f))))
            .with(Dials.EXPOSURE, -0.5f).with(Dials.WARMTH, 30f).with(Dials.mixHue(Band.RED), 40f)
        val after = edit(uri) { it.render(r) }
        val gains = Develop.gains(r)
        val curve = Develop.curves(r)!!
        val table = Develop.table(r)!!
        for ((x, y) in listOf(0.05f to 0.05f, 0.95f to 0.05f, 0.05f to 0.95f, 0.95f to 0.95f, 0.3f to 0.5f)) {
            val c = before.rgb(x, y).mapIndexed { i, v -> curve[(Develop.toDisplay(Develop.toLinear(v / 255f) * gains[i]).coerceIn(0f, 1f) * 1023 + 0.5f).toInt() * 3 + i] }
            val expected = table.sample(c[0], c[1], c[2]).map { (it * 255 + 0.5f).toInt() }.toIntArray()
            near("at $x $y", expected, after.rgb(x, y), 3)
        }
    }

    /** The photo is drawn in tiles of 1024. No tool may show where they meet. */
    @Test
    fun tilesLeaveNoSeam() {
        val smooth = picture(2500, 1300) { c ->
            c.drawRect(0f, 0f, 2500f, 1300f, Paint().apply { shader = LinearGradient(0f, 0f, 2500f, 1300f, Color.rgb(30, 60, 90), Color.rgb(230, 190, 150), Shader.TileMode.CLAMP) })
        }
        val all = Recipe(masks = listOf(Mask(MaskKind.RADIAL, Point(0.41f, 0.5f), Point(0.9f, 0.9f)).with(Dials.EXPOSURE, 1f)))
            .with(Dials.CLARITY, 60f).with(Dials.TEXTURE, 60f).with(Dials.SHARPEN, 60f).with(Dials.NOISE, 50f).with(Dials.NOISE_COLOR, 50f)
            .with(Dials.VIGNETTE, -50f).with(Dials.HIGHLIGHTS, -50f).with(Dials.SHADOWS, 50f).with(Dials.DISTORTION, 40f).with(Dials.DEHAZE, 30f)
        val out = edit(save("seams", smooth)) { it.render(all) }
        for (y in 100 until out.height - 100 step 50) for (seam in listOf(1024, 2048)) {
            for (c in 0..2) {
                fun v(x: Int) = out.getPixel(x, y) shr (16 - 8 * c) and 255
                val step = abs(v(seam) - v(seam - 1))
                assertTrue("a step of $step at $seam, $y", step <= 3)
            }
        }
        for (x in 100 until out.width - 100 step 50) assertTrue((0..2).all { abs((out.getPixel(x, 1024) shr 8 * it and 255) - (out.getPixel(x, 1023) shr 8 * it and 255)) <= 3 })
    }

    @Test
    fun croppingAndTurningKeepThePictureUpright() {
        // Stored lying down, as phones do. EXIF 6 means that the stored bottom left is the upright top left.
        val uri = save("turned", scene(1200, 800), exif = 6)
        val blue = intArrayOf(50, 50, 200)
        val red = intArrayOf(200, 50, 50)
        edit(uri) { e ->
            assertEquals(800 to 1200, e.info.value!!.let { it.width to it.height })
            val plain = e.render(Recipe())
            near("top left", blue, plain.rgb(0.03f, 0.03f), 4)
            near("top right", red, plain.rgb(0.97f, 0.03f), 4)
            val quarter = e.render(EditGeometry.turned(Recipe()))
            assertEquals(1200 to 800, quarter.width to quarter.height)
            near("the top left moves to the top right", blue, quarter.rgb(0.97f, 0.03f), 4)
            val mirrored = e.render(Recipe(crop = Crop(flip = true)))
            near("mirrored", red, mirrored.rgb(0.03f, 0.03f), 4)
            val part = e.render(Recipe(crop = Crop(0f, 0f, 0.1f, 0.1f)))
            assertEquals(80 to 120, part.width to part.height)
            near("only the corner is left", blue, part.rgb(0.9f, 0.9f), 4)
        }
    }

    @Test
    fun aMaskAndASpotChangeOnlyTheirPlace() {
        val uri = save("local", picture(1000, 1000) { c ->
            c.drawColor(Color.rgb(100, 100, 100))
            c.drawCircle(300f, 300f, 10f, Paint().apply { color = Color.BLACK })
        })
        val mask = Mask(MaskKind.RADIAL, Point(0.7f, 0.7f), Point(0.85f, 0.85f)).with(Dials.EXPOSURE, 1f)
        val out = edit(uri) { it.render(Recipe(masks = listOf(mask), spots = listOf(Spot(Point(0.3f, 0.3f), Point(0.4f, 0.3f), 0.03f)))) }
        near("the spot is gone", intArrayOf(100, 100, 100), out.rgb(0.3f, 0.3f), 3)
        near("untouched", intArrayOf(100, 100, 100), out.rgb(0.1f, 0.9f), 1)
        assertTrue("brighter inside: ${out.rgb(0.7f, 0.7f).toList()}", out.rgb(0.7f, 0.7f)[0] in 134..142)
        near("not outside", intArrayOf(100, 100, 100), out.rgb(0.9f, 0.7f), 1)
    }

    @Test
    fun detailToolsDoWhatTheySay() {
        val random = java.util.Random(3)
        val b = picture(600, 400) { it.drawColor(Color.rgb(110, 110, 110)) }
        for (y in 0 until 400) for (x in 0 until 600) {
            val base = if (x < 300) 80 else 170
            fun n() = (base + random.nextGaussian() * 8).toInt().coerceIn(0, 255)
            b.setPixel(x, y, Color.rgb(n(), n(), n()))
        }
        fun noise(v: Bitmap): Double {
            var sum = 0.0
            var square = 0.0
            for (y in 100 until 300) for (x in 50 until 250) (v.getPixel(x, y) shr 8 and 255).let { sum += it; square += it * it }
            return Math.sqrt(square / 40_000 - (sum / 40_000) * (sum / 40_000))
        }
        fun step(v: Bitmap) = (100 until 300).sumOf { y -> (v.getPixel(303, y) shr 8 and 255) - (v.getPixel(296, y) shr 8 and 255) } / 200
        edit(save("noise", b)) { e ->
            val before = e.render(Recipe())
            val clean = e.render(Recipe().with(Dials.NOISE, 80f).with(Dials.NOISE_COLOR, 80f))
            val sharp = e.render(Recipe().with(Dials.SHARPEN, 80f))
            android.util.Log.i("DECAM_TEST", "noise ${noise(before)} to ${noise(clean)}, sharpened ${noise(sharp)}; edge ${step(before)} to ${step(clean)}")
            assertTrue("noise falls", noise(clean) < noise(before) * 0.5)
            assertTrue("the edge stays", step(clean) > step(before) * 0.9)
            assertTrue("sharpening adds contrast", noise(sharp) > noise(before) * 1.2)
        }
    }

    /** The smallest DNG that says what the sensor saw: [scene] in camera colours, 1 is the brightest it can store. */
    private fun dng(file: File, w: Int, h: Int, scene: (Int, Int, Int) -> Float) {
        val b = ByteBuffer.allocate(512 + w * h * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("II".toByteArray()).putShort(42).putInt(8).putShort(11)
        fun tag(id: Int, type: Int, count: Int, value: Int) = b.putShort(id.toShort()).putShort(type.toShort()).putInt(count).putInt(value)
        tag(256, 4, 1, w); tag(257, 4, 1, h); tag(258, 3, 1, 16); tag(259, 3, 1, 1); tag(262, 3, 1, 32803)
        tag(273, 4, 1, 512); tag(278, 4, 1, h); tag(33422, 1, 4, 0x02010100); tag(50714, 4, 1, 64); tag(50717, 4, 1, 4095); tag(50728, 5, 3, 300)
        b.putInt(0)
        b.position(300)
        listOf(500, 1000, 700).forEach { b.putInt(it).putInt(1000) }
        b.position(512)
        for (y in 0 until h) for (x in 0 until w) b.putShort((64 + (scene(x, y, if (y % 2 == 0) x % 2 else 1 + x % 2) * 4031).coerceIn(0f, 4031f)).toInt().toShort())
        file.writeBytes(b.array())
    }

    @Test
    fun rawBringsBackWhatTheJpegLost() {
        // The right half is twice as bright as the JPEG can show, with a pattern in it.
        val w = 1200
        val h = 800
        fun light(x: Int, y: Int) = if (x < w / 2) 0.2f else if ((x / 40 + y / 40) % 2 == 0) 1.4f else 1.9f
        val jpeg = picture(w, h) { it.drawColor(Color.WHITE) }
        for (y in 0 until h) for (x in 0 until w / 2) jpeg.setPixel(x, y, (Develop.toDisplay(0.2f) * 255 + 0.5f).toInt().let { Color.rgb(it, it, it) })
        val uri = save("raw", jpeg)
        val neutral = floatArrayOf(0.5f, 1f, 0.7f)
        dng(File(dir, "raw.dng"), w, h) { x, y, c -> light(x, y) * neutral[c] / 2 }
        edit(uri) { e ->
            assertTrue(e.info.value!!.hasRaw)
            val down = Recipe().with(Dials.EXPOSURE, -1.5f)
            val flat = e.render(down)
            val full = e.render(down.copy(raw = true))
            assertEquals("the JPEG has nothing there", flat.rgb(0.76f, 0.51f)[1].toDouble(), flat.getPixel(900 + 40, 400 + 10).let(Color::green).toDouble(), 1.0)
            val a = full.getPixel(900, 420)
            val b = full.getPixel(940, 420)
            android.util.Log.i("DECAM_TEST", "raw shows ${Color.green(a)} and ${Color.green(b)} where the JPEG has ${flat.rgb(0.76f, 0.51f).toList()}")
            assertTrue("the pattern is back: ${Color.green(a)} ${Color.green(b)}", abs(Color.green(a) - Color.green(b)) > 12)
            assertTrue("and stays grey", abs(Color.red(a) - Color.blue(a)) < 6)
            val same = e.render(Recipe(raw = true)).rgb(0.2f, 0.5f)
            near("raw starts as bright as the JPEG", flatten(0.2f), same, 8)
        }
    }

    private fun flatten(v: Float) = IntArray(3) { (Develop.toDisplay(v) * 255 + 0.5f).toInt() }

    @Test
    fun aBrokenRawFileIsReportedAndTheJpegStays() {
        val uri = save("broken", scene(400, 300))
        File(dir, "broken.dng").writeBytes(ByteArray(300) { it.toByte() })
        edit(uri) { e ->
            assertFalse(e.useRaw())
            assertNotNull(e.error.value)
            assertNotNull(e.render(Recipe()))
        }
    }

    @Test
    fun savingKeepsTheOriginalAndTheEditCanGoOn() = runBlocking {
        val uri = save("kept", scene(1500, 1000), exif = 6)
        val bytes = File(uri.path!!).readBytes()
        val recipe = Recipe().with(Dials.EXPOSURE, 1f)
        val first = PhotoEditor(context)
        assertTrue(first.open(uri).isNeutral)
        val saved = first.save(recipe)
        first.close()
        try {
            assertTrue("the original is untouched", bytes.contentEquals(File(uri.path!!).readBytes()))
            val stored = context.contentResolver.openInputStream(saved)!!.use { it.readBytes() }
            val picture = BitmapFactory.decodeByteArray(stored, 0, stored.size)
            assertEquals("pixels are upright", 1000 to 1500, picture.width to picture.height)
            assertTrue("and are not turned twice", JpegTags.exif(stored)!!.contentEquals(JpegTags.orientation(1)))
            val again = PhotoEditor(context)
            assertEquals("the copy opens with its edit", recipe, again.open(saved))
            near("on top of the original", BitmapFactory.decodeByteArray(bytes, 0, bytes.size).rgb(0.03f, 0.97f), again.render(Recipe()).rgb(0.03f, 0.03f), 3)
            again.close()
        } finally {
            context.contentResolver.delete(saved, null, null)
        }
        Unit
    }

    /** Without its tags a photo sphere opens as a flat, bent picture. */
    @Test
    fun anEditedSphereIsStillASphereUntilItIsCropped() = runBlocking {
        val tags = JpegTags.sphere(SphereCrop(800, 0, 0, 800, 400))
        val file = File(context.cacheDir, "sphere.jpg")
        val out = ByteArrayOutputStream()
        scene(800, 400).compress(Bitmap.CompressFormat.JPEG, 95, out)
        file.writeBytes(JpegTags.insert(out.toByteArray(), tags))
        val saved = ArrayList<Uri>()
        val editor = PhotoEditor(context)
        try {
            editor.open(Uri.fromFile(file))
            fun saveWith(r: Recipe) = runBlocking { editor.save(r) }.also { saved += it }.let { u -> context.contentResolver.openInputStream(u)!!.use { it.readBytes() } }
            assertTrue("brighter, and still a sphere", JpegTags.xmp(saveWith(Recipe().with(Dials.EXPOSURE, 0.5f)))!!.contentEquals(tags))
            assertEquals("a straightened one no longer fits the tags", null, JpegTags.xmp(saveWith(Recipe().with(Dials.ANGLE, 5f))))
        } finally {
            editor.close()
            saved.forEach { context.contentResolver.delete(it, null, null) }
        }
    }

    @Test
    fun theScreenShowsWhatIsSavedAlsoWhenZoomedIn() = runBlocking {
        val frames = java.util.concurrent.LinkedBlockingDeque<Bitmap>()
        val thread = android.os.HandlerThread("screen").apply { start() }
        val screen = ImageReader.newInstance(600, 400, PixelFormat.RGBA_8888, 3)
        screen.setOnImageAvailableListener({ r ->
            r.acquireNextImage()?.use { i ->
                val wide = Bitmap.createBitmap(i.planes[0].rowStride / 4, i.height, Bitmap.Config.ARGB_8888)
                wide.copyPixelsFromBuffer(i.planes[0].buffer)
                frames.add(Bitmap.createBitmap(wide, 0, 0, i.width, i.height))
            }
        }, android.os.Handler(thread.looper))
        val editor = PhotoEditor(context)
        try {
            editor.open(save("screen", scene(6000, 4000)))
            editor.setScreen(screen.surface, 600, 400)
            val r = Recipe().with(Dials.CONTRAST, 40f).with(Dials.WARMTH, 40f)
            val saved = editor.render(r)
            editor.show(r)
            delay(1_500)
            val whole = frames.last
            for ((x, y) in listOf(0.05f to 0.05f, 0.95f to 0.05f, 0.05f to 0.95f, 0.3f to 0.8f)) near("whole at $x $y", saved.rgb(x, y), whole.rgb(x, y), 3)
            // Ten times in, one screen pixel is one photo pixel, and only a full-size part can show the fine lines.
            editor.show(r, zoom = 10f, x = 0.5f, y = 0.5f)
            withTimeout(10_000) {
                while (true) {
                    val close = frames.last
                    val lines = (0 until 100).map { close.getPixel(250 + it, 200) shr 8 and 255 }
                    val truth = (0 until 100).map { saved.getPixel(2700 + 250 + it, 1800 + 200) shr 8 and 255 }
                    if (lines.zip(truth).all { (a, b) -> abs(a - b) <= 6 }) break
                    delay(200)
                }
            }
            val h = checkNotNull(editor.histogram.value)
            assertEquals(h.pixels, h.counts.take(256).sum())
        } finally {
            editor.close()
            Thread.sleep(300)
            screen.close()
            thread.quitSafely()
        }
        Unit
    }

    /** Four seconds that go from dark to light, with a tone, recorded the way the app does it. */
    private fun film(name: String): File {
        val file = File(dir, name)
        val bench = Bench(640, 480)
        val recorder = VideoRecorder(VideoSpec(640, 480, 30, VideoCodec.H264, 4_000_000, orientation = 90), FileOutputStream(file))
        recorder.start()
        bench.render.setEncoder(recorder.inputSurface, 0, recorder::videoTimeNs)
        val pcm = ShortArray(1920)
        var phase = 0
        val start = System.nanoTime()
        var sound = start
        while (System.nanoTime() < start + 4_000_000_000) {
            val v = 40 + ((System.nanoTime() - start) / 4_000_000_000.0 * 160).toInt()
            bench.draw { c ->
                c.drawColor(Color.rgb(v, v, v))
                c.drawRect(0f, 0f, 160f, 120f, Paint().apply { color = Color.rgb(200, 50, 50) })
            }
            while (sound < System.nanoTime() - 20_000_000) {
                for (n in 0 until 960) (8000 * sin(2 * PI * 440 * phase++ / 48_000)).toInt().toShort().let { pcm[n * 2] = it; pcm[n * 2 + 1] = it }
                recorder.audioSamples(pcm, pcm.size, sound)
                sound += 20_000_000
            }
            Thread.sleep(15)
        }
        bench.render.setEncoder(null)
        assertTrue(recorder.stop())
        bench.close()
        return file
    }

    /** The time and the brightness in the middle of every picture, straight from the decoder. */
    private fun pictures(file: File): List<Pair<Long, Int>> {
        val e = MediaExtractor().apply { setDataSource(file.path) }
        val track = (0 until e.trackCount).first { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        e.selectTrack(track)
        val codec = android.media.MediaCodec.createByCodecName("c2.android.avc.decoder")
        codec.configure(e.getTrackFormat(track), null, null, 0)
        codec.start()
        val out = mutableListOf<Pair<Long, Int>>()
        val info = android.media.MediaCodec.BufferInfo()
        var fed = false
        while (true) {
            if (!fed) codec.dequeueInputBuffer(1000).takeIf { it >= 0 }?.let { i ->
                val n = e.readSampleData(codec.getInputBuffer(i)!!, 0)
                fed = n < 0
                codec.queueInputBuffer(i, 0, maxOf(n, 0), maxOf(e.sampleTime, 0), if (fed) android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                e.advance()
            }
            val o = codec.dequeueOutputBuffer(info, 1000)
            if (o < 0) continue
            if (info.size > 0) codec.getOutputImage(o)!!.use { p ->
                val y = p.planes[0]
                out += info.presentationTimeUs to (y.buffer.get(p.height / 2 * y.rowStride + p.width / 2).toInt() and 255)
            }
            codec.releaseOutputBuffer(o, false)
            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        codec.release()
        e.release()
        return out
    }

    private fun lastTimes(file: File): Map<String, Pair<Long, Int>> {
        val e = MediaExtractor().apply { setDataSource(file.path) }
        return (0 until e.trackCount).associate { i ->
            e.selectTrack(i)
            var last = -1L
            var n = 0
            while (e.sampleTime >= 0) {
                assertTrue("time goes forward in track $i", e.sampleTime > last)
                last = e.sampleTime
                n++
                e.advance()
            }
            e.unselectTrack(i)
            e.getTrackFormat(i).getString(MediaFormat.KEY_MIME)!!.substringBefore('/') to (last to n)
        }.also { e.release() }
    }

    @Test
    fun aVideoIsCutAndStyledBySection() = runBlocking {
        val source = film("film.mp4")
        val length = MediaMetadataRetriever().run { setDataSource(source.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() * 1000 }
        // Keep 0 to 1 s as it is, drop 1 to 2 s, and take the colour and light out of the rest.
        val dark = Recipe(style = PhotoStyle(color = -1f)).with(Dials.EXPOSURE, -1f)
        val edit = VideoEdit.of(length).split(1_000_000).split(2_000_000).toggle(1).style(2, dark)
        val result = File(dir, "cut.mp4")
        val began = System.nanoTime()
        VideoExport(context, Uri.fromFile(source), edit) { null }.run(FileOutputStream(result)) {}
        val tracks = lastTimes(result)
        val from = lastTimes(source)
        android.util.Log.i("DECAM_TEST", "wrote ${edit.outputDuration} us in ${(System.nanoTime() - began) / 1_000_000} ms: $tracks from $from")
        // One second was cut out, and the last frame and sound of the original are still the last ones.
        for ((kind, t) in tracks) assertTrue("$kind ends at ${t.first}, and before at ${from[kind]}", abs(t.first - (from.getValue(kind).first - 1_000_000)) < 50_000)
        assertEquals(setOf("video", "audio"), tracks.keys)
        // Every kept picture is there, at its own time, with its own brightness.
        val was = pictures(source).filter { (t, _) -> t < 1_000_000 || t >= 2_000_000 }
        val now = pictures(result)
        android.util.Log.i("DECAM_TEST", "pictures $was became $now")
        assertEquals(was.map { (t, _) -> if (t < 1_000_000) t else t - 1_000_000 }, now.map { it.first })
        // The emulator's GPU takes 16 to 235 for 0 to 255 when it reads the software decoder, though the file says
        // otherwise. That moves every value in a known way, so the look can still be checked. Phones must not do it.
        val emulator = android.os.Build.HARDWARE == "ranchu"
        val wrong = emulator && abs(now[0].second - (16 + was[0].second / 255f * 219)) < 3
        was.zip(now).forEach { (a, b) ->
            val seen = if (wrong) a.second / 255f else (a.second - 16) / 219f
            val light = Develop.toLinear(seen) / (if (a.first < 1_000_000) 1 else 2)
            assertEquals("light at ${a.first}", 16 + Develop.toDisplay(light) * 219, b.second.toFloat(), 5f)
        }
        val after = MediaMetadataRetriever().apply { setDataSource(result.path) }
        assertEquals("90", after.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION))
        fun corner(us: Long) = after.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!.also { assertEquals(480 to 640, it.width to it.height) }.rgb(0.9f, 0.1f)
        near("the first part is the right way up and has its colour", intArrayOf(200, 50, 50), corner(0), if (wrong) 30 else 14)
        corner(2_500_000).let { assertTrue("the last part has no colour: ${it.toList()}", it.max() - it.min() < 12) }
        after.release()
        Unit
    }

    @Test
    fun aVideoPlaysWithItsLookOnScreen() = runBlocking {
        val source = film("play.mp4")
        val frames = java.util.concurrent.LinkedBlockingDeque<Bitmap>()
        val thread = android.os.HandlerThread("screen").apply { start() }
        val screen = ImageReader.newInstance(480, 640, PixelFormat.RGBA_8888, 3)
        screen.setOnImageAvailableListener({ r ->
            r.acquireNextImage()?.use { i ->
                val wide = Bitmap.createBitmap(i.planes[0].rowStride / 4, i.height, Bitmap.Config.ARGB_8888)
                wide.copyPixelsFromBuffer(i.planes[0].buffer)
                frames.add(Bitmap.createBitmap(wide, 0, 0, i.width, i.height))
            }
        }, android.os.Handler(thread.looper))
        val editor = VideoEditor(context)
        try {
            val edit = editor.open(Uri.fromFile(source))
            assertEquals(480 to 640, editor.info.value!!.let { it.width to it.height })
            editor.setScreen(screen.surface, 480, 640)
            editor.seek(edit.duration / 2)
            // A busy emulator can take seconds for this.
            for (i in 1..100) if (frames.isEmpty() && editor.error.value == null) delay(100)
            delay(1_500)
            assertEquals(null, editor.error.value)
            val plain = frames.last
            val truth = MediaMetadataRetriever().run { setDataSource(source.path); getFrameAtTime(edit.duration / 2, MediaMetadataRetriever.OPTION_CLOSEST)!! }
            near("upright, as galleries show it", truth.rgb(0.9f, 0.1f), plain.rgb(0.9f, 0.1f), 14)
            near("the same light", truth.rgb(0.5f, 0.5f), plain.rgb(0.5f, 0.5f), 10)
            editor.show(Recipe(style = PhotoStyle(color = -1f)))
            delay(1_500)
            assertEquals(null, editor.error.value)
            frames.last.rgb(0.9f, 0.1f).let { assertTrue("the look shows while paused: ${it.toList()}", it.max() - it.min() < 12) }
            val seen = frames.size
            editor.play()
            delay(1_000)
            editor.pause()
            assertTrue("it plays: ${frames.size - seen} frames", frames.size - seen > 1)
            assertTrue(editor.positionUs > edit.duration / 2 + 300_000)
        } finally {
            editor.close()
            Thread.sleep(300)
            screen.close()
            thread.quitSafely()
        }
        Unit
    }
}
