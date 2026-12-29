package io.github.yada912.decam.engine

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.yada912.decam.core.auto.AutoLook
import io.github.yada912.decam.core.auto.SceneMeter
import io.github.yada912.decam.engine.camera.CameraState
import io.github.yada912.decam.engine.camera.ControlApplier
import io.github.yada912.decam.engine.camera.ExposureControl
import io.github.yada912.decam.engine.camera.FlashControl
import io.github.yada912.decam.engine.camera.WhiteBalanceControl
import io.github.yada912.decam.engine.capture.PhotoProcessor
import io.github.yada912.decam.engine.vision.VisionPipeline
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class AutoModeTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theViewfinderCorrectsAsTheSavedPhotoDoes() {
        val bench = Bench()
        val look = AutoLook(1.1f, 0.9f, 0.5f)
        val colours = listOf(Color.rgb(20, 24, 30), Color.rgb(60, 60, 60), Color.rgb(120, 90, 60), Color.rgb(200, 190, 180), Color.rgb(255, 255, 255))
        fun strips(c: Canvas) = colours.forEachIndexed { i, colour -> c.drawRect(i * 50f, 0f, i * 50f + 50, 256f, Paint().apply { color = colour }) }
        try {
            val plain = bench.draw(::strips)
            bench.render.look = look
            val seen = bench.draw(::strips)
            val saved = plain.copy(Bitmap.Config.ARGB_8888, true)

            PhotoProcessor.style(saved, io.github.yada912.decam.core.style.PhotoStyle(), look)
            colours.indices.forEach { i ->
                val a = seen.getPixel(i * 50 + 25, 128)
                val b = saved.getPixel(i * 50 + 25, 128)
                Log.i("DECAM_TEST", "look ${Integer.toHexString(colours[i])}: seen ${Integer.toHexString(a)} saved ${Integer.toHexString(b)}")
                for (shift in listOf(0, 8, 16)) assertTrue("$i", abs((a shr shift and 255) - (b shr shift and 255)) <= 5)
            }
            assertTrue("shadows open", Color.green(seen.getPixel(75, 128)) > 70)
            assertTrue("white stays white", Color.blue(seen.getPixel(225, 128)) >= 252)
        } finally {
            bench.close()
        }
    }

    @Test
    fun theMeterSeesTheUntouchedPicture() {
        val bench = Bench()
        val pictures = LinkedBlockingQueue<ByteArray>()
        try {
            bench.render.setMeter(1, pictures::add)
            bench.render.look = AutoLook(1.1f, 0.9f, 0.5f)
            repeat(12) { bench.draw { c -> c.drawColor(Color.rgb(200, 100, 50)) } }
            val p = checkNotNull(pictures.poll(2, TimeUnit.SECONDS))
            assertEquals(SceneMeter.WIDTH * SceneMeter.HEIGHT * 4, p.size)
            listOf(200, 100, 50).forEachIndexed { i, v -> assertEquals(v.toFloat(), (p[5000 * 4 + i].toInt() and 255).toFloat(), 3f) }
            bench.render.setMeter(1, null)
            pictures.clear()
            repeat(6) { bench.draw { c -> c.drawColor(Color.GRAY) } }
            assertNull(pictures.poll())
        } finally {
            bench.close()
        }
    }

    private val lines = listOf("Invoice 20817 for Harbour Street", "Deliver before 9 October to gate 4", "Total 1,286.50 paid in full", "Keep this slip for your records")

    /** A page that is dim, soft, noisy and lit from one side, as in a hurried photo. */
    private fun page(size: Float, contrast: Float, soft: Int, turned: Boolean = false): Bitmap {
        val w = 1200
        val h = 1600
        val sharp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(sharp)
        c.drawColor(Color.rgb(150, 146, 138))
        val ink = (142 - 142 * contrast).toInt()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = Color.rgb(ink, ink, ink); typeface = Typeface.SANS_SERIF }
        lines.forEachIndexed { i, t -> c.drawText(t, 120f, 420f + i * size * 1.6f, paint) }
        var b = sharp
        if (soft > 1) b = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(sharp, w / soft, h / soft, true), w, h, true)
        val pixels = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
        val random = Random(3)
        for (i in pixels.indices) {
            val shade = 0.75f + 0.25f * (i % w) / w
            val n = random.nextInt(-4, 5)
            fun f(v: Int) = (v * shade + n).toInt().coerceIn(0, 255)
            pixels[i] = Color.rgb(f(Color.red(pixels[i])), f(Color.green(pixels[i])), f(Color.blue(pixels[i])))
        }
        val out = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        // As a sensor on its side delivers it: turned back by a quarter, to be shown turned forward.
        return (if (turned) Bitmap.createBitmap(out, 0, 0, w, h, Matrix().apply { postRotate(-90f) }, true) else out).copy(Bitmap.Config.ARGB_8888, true)
    }

    private fun read(b: Bitmap): Double {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val got = Tasks.await(client.process(InputImage.fromBitmap(b, 0))).textBlocks.flatMap { it.lines }.map { it.text }
        client.close()
        return lines.map { want -> got.minOfOrNull { distance(it, want).toDouble() / want.length }?.coerceAtMost(1.0) ?: 1.0 }.average()
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        a.forEachIndexed { i, ca ->
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            b.forEachIndexed { j, cb -> next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (ca == cb) 0 else 1) }
            row = next
        }
        return row[b.length]
    }

    private fun spread(b: Bitmap, left: Int, top: Int, w: Int, h: Int): Double {
        val v = IntArray(w * h).also { b.getPixels(it, 0, w, left, top, w, h) }.map { Color.green(it).toDouble() }.sorted()
        return v[(v.size * 0.95).toInt()] - v[(v.size * 0.03).toInt()]
    }

    @Test
    fun writingGetsClearerAndTheRestStays() {
        val vision = VisionPipeline { _, _ -> }
        try {
            for ((size, contrast, soft) in listOf(Triple(48f, 0.5f, 3), Triple(40f, 0.25f, 3), Triple(30f, 0.35f, 2))) {
                val before = page(size, contrast, soft)
                val after = before.copy(Bitmap.Config.ARGB_8888, true)
                val blocks = vision.findText(after, 0)
                assertTrue("found nothing", blocks.isNotEmpty())
                val t = SystemClock.elapsedRealtime()
                PhotoProcessor.clearText(after, blocks)
                val ms = SystemClock.elapsedRealtime() - t
                val b = blocks.maxBy { (it.right - it.left) * (it.bottom - it.top) }
                val was = spread(before, b.left, b.top, b.right - b.left, b.bottom - b.top)
                val now = spread(after, b.left, b.top, b.right - b.left, b.bottom - b.top)
                val wrongWas = read(before)
                val wrongNow = read(after)
                Log.i("DECAM_TEST", "text $size $contrast $soft: contrast $was to $now, wrong letters $wrongWas to $wrongNow, $ms ms, $blocks")
                assertTrue("$was to $now", now > was * 1.3)
                assertTrue("$wrongWas to $wrongNow", wrongNow <= wrongWas + 0.02)
                // Far from the writing nothing may change, and empty paper must not turn grainy.
                for (y in listOf(20, 1500)) for (x in 0 until 1200 step 7) assertEquals(before.getPixel(x, y), after.getPixel(x, y))
                shot("text_${size.toInt()}", before, after)
            }
        } finally {
            vision.release()
        }
    }

    @Test
    fun writingIsFoundInASidewaysPicture() {
        val vision = VisionPipeline { _, _ -> }
        try {
            val b = page(48f, 0.6f, 1, turned = true)
            val blocks = vision.findText(b, 90)
            Log.i("DECAM_TEST", "sideways ${b.width}x${b.height} $blocks")
            // Lines started at 120 from the left and 380 from the top. Turned back, that is x = 380 and up from the lower edge.
            assertEquals(380.0, blocks.minOf { it.left }.toDouble(), 40.0)
            assertEquals(1200 - 120.0, blocks.maxOf { it.bottom }.toDouble(), 40.0)
            assertTrue(blocks.all { it.lineHeight in 35..80 })
        } finally {
            vision.release()
        }
    }

    private fun shot(name: String, a: Bitmap, b: Bitmap) {
        val both = Bitmap.createBitmap(a.width, 700, Bitmap.Config.ARGB_8888)
        Canvas(both).apply {
            drawBitmap(a, 0f, -340f, null)
            clipRect(0, 350, a.width, 700)
            drawBitmap(b, 0f, 10f, null)
        }
        java.io.File(context.externalCacheDir, "$name.png").outputStream().use { both.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun photosMayTakeLongerInTheDarkAndVideoStaysSteady() {
        val system = DeCamSystem(context)
        try {
            val caps = system.report.cameras.first().copy(aeFpsRanges = listOf(listOf(15, 15), listOf(7, 30), listOf(10, 30), listOf(30, 30)))
            val a = ControlApplier(context.getSystemService(android.hardware.camera2.CameraManager::class.java).getCameraCharacteristics(caps.id), caps)
            assertEquals(android.util.Range(10, 30), a.fpsRange(30, steady = false))
            assertEquals(android.util.Range(30, 30), a.fpsRange(30, steady = true))
        } finally {
            runBlocking { system.release() }
        }
    }

    @Test
    fun theCameraIsSetUpAndLetGo() = runBlocking {
        val s = DeCamSystem(context).also { it.productLookup = false }
        try {
            s.autoMode = true
            s.start()
            withTimeout(15_000) { s.cameraState.first { it is CameraState.Running && it.openToFirstFrameMs != null } }
            withTimeout(8_000) { s.auto.first { it != null } }
            repeat(4) {
                delay(1_500)
                val t = s.camera.telemetry.value
                Log.i("DECAM_TEST", "auto ${s.auto.value}, steps ${s.camera.controls.value.autoEvSteps}, settled ${t?.settled} iso ${t?.iso} ns ${t?.exposureNs}")
            }
            assertNotNull(s.takePhoto(0).uri)
            s.camera.setControls { it.copy(flash = FlashControl.ON) }
            val t = SystemClock.elapsedRealtime()
            assertNotNull(s.takePhoto(0).uri)
            Log.i("DECAM_TEST", "with flash ${SystemClock.elapsedRealtime() - t} ms")
            s.camera.setControls { it.copy(flash = FlashControl.OFF, exposure = ExposureControl.Auto(locked = false), whiteBalance = WhiteBalanceControl.Auto) }
            s.autoMode = false
            withTimeout(3_000) { s.auto.first { it == null } }
            // The camera thread takes the change over a moment later.
            withTimeout(3_000) { s.camera.controls.first { it.autoEvSteps == 0 } }
            assertTrue(s.render.look.changesNothing)
        } finally {
            s.release()
        }
    }
}
