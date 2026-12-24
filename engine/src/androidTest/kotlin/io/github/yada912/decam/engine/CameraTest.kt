package io.github.yada912.decam.engine

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.capability.StreamRole
import io.github.yada912.decam.core.exposure.Shutter
import io.github.yada912.decam.core.product.CachedProduct
import io.github.yada912.decam.core.product.Product
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.engine.camera.CameraState
import io.github.yada912.decam.engine.camera.ExposureControl
import io.github.yada912.decam.engine.product.SqliteProductCache
import io.github.yada912.decam.engine.record.AudioMode
import io.github.yada912.decam.engine.record.VideoSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs
import org.junit.runner.RunWith

/** Needs a camera. The emulator's counts, but only a phone says anything about quality or speed. */
@RunWith(AndroidJUnit4::class)
class CameraTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var system: DeCamSystem? = null
    private fun system() = DeCamSystem(context).also {
        it.productLookup = false
        system = it
    }

    @After
    fun close() = runBlocking { system?.release() ?: Unit }

    private suspend fun DeCamSystem.running(): CameraState.Running = withTimeout(15_000) {
        val s = cameraState.first { (it is CameraState.Running && it.openToFirstFrameMs != null) || it is CameraState.Failed }
        check(s is CameraState.Running) { "$s" }
        s
    }

    @Test
    fun auditDescribesThisDevice() {
        val s = system()
        s.diagnosticsJson().lineSequence().chunked(60).forEach { Log.i("DECAM_AUDIT", it.joinToString("\n")) }
        assertTrue("${s.report.warnings}", s.report.cameras.isNotEmpty())
    }

    @Test
    fun photoFromEachLens() = runBlocking {
        val s = system()
        val lenses = s.lenses()
        Log.i("DECAM_TEST", "lenses $lenses")
        s.start(lenses.first { it.zoomRatio == 1f })
        val state = s.running()
        Log.i("DECAM_TEST", "plan ${state.plan} first frame ${state.openToFirstFrameMs} ms")
        delay(1500)
        repeat(3) {
            val photo = s.camera.takePhoto(0)
            Log.i("DECAM_TEST", "photo ${photo.source} lag ${photo.lagMs} ms ${photo.jpeg?.size} bytes")
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(photo.jpeg, 0, photo.jpeg!!.size, size)
            val expected = state.plan.size(StreamRole.STILL_JPEG)!!
            assertEquals(expected.pixels, size.outWidth.toLong() * size.outHeight)
        }
        if (s.features.value.getValue(Feature.RAW_DNG).usable && state.plan.size(StreamRole.RAW) != null) {
            val raw = s.camera.takePhoto(0, wantDng = true)
            val dng = raw.dng
            if (dng == null) {
                // Some cameras, the emulator among them, claim RAW and then omit metadata a DNG must have.
                Log.w("DECAM_TEST", "NOT COVERED: no DNG, ${raw.dngError}")
                assertTrue(raw.dngError, raw.dngError!!.contains("Missing metadata"))
            } else {
                assertTrue("TIFF header", dng[0] == dng[1] && (dng[0] == 'I'.code.toByte() || dng[0] == 'M'.code.toByte()))
                Log.i("DECAM_TEST", "dng ${dng.size} bytes")
            }
        }
        assertNotNull(s.takePhoto(0).uri)
    }

    @Test
    fun manualExposureReachesTheSensor() = runBlocking {
        val s = system()
        s.start()
        s.running()
        if (!s.features.value.getValue(Feature.MANUAL_EXPOSURE).usable) return@runBlocking
        s.camera.setControls { it.copy(exposure = ExposureControl.Manual(Shutter.Angle(172.8), 400)) }
        val t = withTimeout(5_000) { s.camera.telemetry.first { it?.iso == 400 && it.manual != null } }!!
        Log.i("DECAM_TEST", "asked ${t.manual} got ${t.exposureNs}")
        assertEquals(t.manual!!.exposureNs.toDouble(), t.exposureNs!!.toDouble(), t.exposureNs!! * 0.05)
    }

    @Test
    fun recordsFromTheLiveCameraAndSurvivesFastLensSwitching() = runBlocking {
        val s = system()
        repeat(4) {
            s.start(mode = CaptureMode.VIDEO, size = Dim(1280, 720))
            delay(120L * it)
        }
        s.running()
        s.startRecording(VideoSpec(1280, 720, 30, VideoCodec.H264, 6_000_000))
        assertNull(s.recording.value.error)
        delay(4_000)
        s.stopRecording()
        val r = s.recording.value
        Log.i("DECAM_TEST", "recorded $r, render ${s.render.stats()}, vision ${s.vision.stats}")
        assertNull(r.error)
        assertNotNull(r.lastSaved)
        assertTrue("length ${r.seconds}", r.seconds in 2..5)
    }

    /** Compares pixels and not the rotation tag, because a wrong turn and a wrong tag can both look valid. */
    @Test
    fun videoPlaysTheSameWayUpAsThePhoto() = runBlocking {
        val s = system()
        s.start(mode = CaptureMode.VIDEO, size = Dim(1280, 720))
        s.running()
        delay(1_000)
        val photo = context.contentResolver.openInputStream(s.takePhoto(0).uri!!)!!.use { it.readBytes() }
        s.startRecording(VideoSpec(1280, 720, 30, VideoCodec.H264, audio = AudioMode.NONE))
        delay(2_000)
        s.stopRecording()
        val frame = MediaMetadataRetriever().use {
            it.setDataSource(context, s.recording.value.lastSaved)
            it.getFrameAtTime(500_000)!!
        }
        assertTrue("portrait ${frame.width}x${frame.height}", frame.height > frame.width)
        val turn = when (ExifInterface(photo.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90; 3 -> 180; 8 -> 270; else -> 0 }
        val still = BitmapFactory.decodeByteArray(photo, 0, photo.size)
        fun difference(extra: Int): Double {
            val m = Matrix().apply { postRotate((turn + extra).toFloat()) }
            val upright = Bitmap.createBitmap(still, 0, 0, still.width, still.height, m, true)
            // The middle square is in both pictures, whatever their shapes are.
            fun small(b: Bitmap): IntArray {
                val side = minOf(b.width, b.height) / 2
                val out = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side), 16, 16, true)
                return IntArray(256).also { out.getPixels(it, 0, 16, 0, 0, 16, 16) }
            }
            return small(upright).zip(small(frame)).map { (a, b) -> abs(Color.green(a) - Color.green(b)) }.average()
        }
        val byTurn = listOf(0, 90, 180, 270).associateWith(::difference)
        Log.i("DECAM_TEST", "difference by turn $byTurn")
        assertEquals("$byTurn", 0, byTurn.minBy { it.value }.key)
    }

    /** HEVC in software falls seconds behind at 1080p. Stopping has to wait for it and not cut the end off. */
    @Test
    fun slowEncoderKeepsTheWholeTake() = runBlocking {
        val s = system()
        s.start(mode = CaptureMode.VIDEO, size = Dim(1920, 1080))
        s.running()
        s.startRecording(VideoSpec(1920, 1080, 30, VideoCodec.HEVC, audio = AudioMode.NONE))
        delay(4_000)
        s.stopRecording()
        assertNull(s.recording.value.error)
        assertTrue("kept ${s.recording.value.seconds} s", s.recording.value.seconds >= 3)
    }

    @Test
    fun productCacheSurvivesReopening() = runBlocking {
        val name = "test-products.db"
        context.deleteDatabase(name)
        val tea = Product("8886008101053", "Aqua", "Danone", null, null, "Open Food Facts")
        SqliteProductCache(context, name).use {
            it.put(CachedProduct(tea.code, tea, 5))
            it.put(CachedProduct("1", null, 6))
        }
        SqliteProductCache(context, name).use {
            assertEquals(CachedProduct(tea.code, tea, 5), it.get(tea.code))
            assertEquals(CachedProduct("1", null, 6), it.get("1"))
            assertNull(it.get("2"))
        }
    }
}
