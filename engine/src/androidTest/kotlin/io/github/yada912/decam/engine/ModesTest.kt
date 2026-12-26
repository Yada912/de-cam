package io.github.yada912.decam.engine

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.yada912.decam.core.audio.SoundConfig
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.capture.LongExposureLook
import io.github.yada912.decam.core.frame.DualConfig
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.engine.camera.CameraState
import io.github.yada912.decam.engine.capture.PhotoEdit
import io.github.yada912.decam.engine.gl.RenderSettings
import io.github.yada912.decam.engine.record.AudioMode
import io.github.yada912.decam.engine.record.SoundRecorder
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
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin

/** The capture modes from start to saved file. */
@RunWith(AndroidJUnit4::class)
class ModesTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var made: DeCamSystem? = null
    private fun system() = DeCamSystem(context).also { made = it }

    @After
    fun close() = runBlocking { made?.release() ?: Unit }

    private suspend fun DeCamSystem.running() = withTimeout(15_000) {
        val s = cameraState.first { (it is CameraState.Running && it.openToFirstFrameMs != null) || it is CameraState.Failed }
        check(s is CameraState.Running) { "$s" }
    }

    /** Leaves pictures where a person can look at them. */
    private fun keep(bitmap: Bitmap, name: String) =
        FileOutputStream(File(context.getExternalFilesDir(null), "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }

    @Test
    fun twoCamerasShareThePictureUprightAndLyingDown() {
        for (rotation in listOf(0, 270)) {
            val b = Bench(256, 256, if (rotation == 0) 180 else 320, if (rotation == 0) 320 else 180, rotation)
            try {
                val second = b.render.prepareSecondInput(64, 64, 0)
                b.render.settings = RenderSettings(dual = DualConfig(size = 0.4f))
                assertEquals("alone until the second camera has a picture", Color.RED, b.draw { it.drawColor(Color.RED) }.getPixel(90, 90))
                second.lockCanvas(null).also { it.drawColor(Color.GREEN) }.let(second::unlockCanvasAndPost)
                Thread.sleep(200)
                // Upright places, 0..1 from the top left, and where they land in a picture turned by the encoder.
                fun Bitmap.at(x: Float, y: Float) = if (rotation == 0) getPixel((x * width).toInt(), (y * height).toInt()) else getPixel((y * width).toInt(), ((1 - x) * height).toInt())
                val corner = b.draw { it.drawColor(Color.RED) }
                assertEquals("$rotation window", Color.GREEN, corner.at(0.8f, 0.2f))
                assertEquals("$rotation rest", Color.RED, corner.at(0.2f, 0.2f))
                assertEquals("$rotation rest", Color.RED, corner.at(0.8f, 0.8f))
                b.render.settings = RenderSettings(dual = DualConfig(layout = "split"), dualSwapped = true)
                val split = b.draw { it.drawColor(Color.RED) }
                assertEquals("$rotation top", Color.GREEN, split.at(0.5f, 0.2f))
                assertEquals("$rotation bottom", Color.RED, split.at(0.5f, 0.8f))
                b.render.removeSecondInput()
                assertEquals(Color.RED, b.draw { it.drawColor(Color.RED) }.at(0.5f, 0.2f))
            } finally {
                b.close()
            }
        }
    }

    @Test
    fun bothCamerasRecordIntoOneVideo() = runBlocking {
        val s = system()
        s.render.settings = RenderSettings(dual = DualConfig(size = 0.4f))
        s.start(mode = CaptureMode.DUAL)
        s.running()
        Log.i("DECAM_TEST", "concurrent ${s.report.concurrentCameras} ${s.features.value[Feature.DUAL_CAMERA]}")
        delay(2_500)
        assertTrue("the second camera stayed", s.dual.value)
        s.startRecording(VideoSpec(1920, 1080, 30, VideoCodec.H264, audio = AudioMode.NONE))
        delay(3_000)
        s.stopRecording()
        assertNull(s.recording.value.error)
        val frame = MediaMetadataRetriever().use {
            it.setDataSource(context, s.recording.value.lastSaved)
            it.getFrameAtTime(1_000_000)!!
        }
        keep(frame, "dual")
        assertTrue(frame.height > frame.width)
        s.start(mode = CaptureMode.VIDEO, size = Dim(1280, 720))
        s.running()
        assertTrue("one camera again", !s.dual.value)
    }

    private fun track(set: MediaExtractor.() -> Unit): Pair<MediaFormat, Long> {
        val e = MediaExtractor()
        try {
            e.set()
            assertEquals(1, e.trackCount)
            e.selectTrack(0)
            var last = 0L
            while (e.sampleTime >= 0) {
                last = e.sampleTime
                e.advance()
            }
            return e.getTrackFormat(0) to last
        } finally {
            e.release()
        }
    }

    @Test
    fun soundFilesHoldWhatWasPutIn() {
        for (format in listOf("wav24", "wav16", "m4a")) {
            val file = File(context.cacheDir, "sound.$format")
            val r = SoundRecorder(format, 2, FileOutputStream(file))
            var n = 0
            repeat(150) {
                val x = FloatArray(1920) { i -> (0.5 * sin(2 * PI * 440 * (n + i / 2) / 48000)).toFloat() }
                n += 960
                r.sound(x, x.size)
            }
            assertTrue("$format ${r.failure}", r.stop())
            assertEquals(3_000_000, r.progress.durationUs)
            val (f, last) = track { setDataSource(file.path) }
            assertEquals(2, f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            assertEquals(48_000, f.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            assertTrue("$format ends at $last", last in 2_800_000..3_050_000)
            if (format != "m4a") {
                val bytes = file.readBytes()
                val size = if (format == "wav24") 3 else 2
                assertEquals(44 + 144_000L * 2 * size, bytes.size.toLong())
                // The highest byte of each sample says how loud it is.
                val peak = (0 until 4800).maxOf { bytes[44 + it * size + size - 1].toInt() }
                assertTrue("$format peak $peak", peak in 62..64)
            }
        }
    }

    @Test
    fun soundAloneNeedsNoCamera() = runBlocking {
        val s = system()
        s.audio.configure(SoundConfig(lowCutHz = 80, format = "wav24"), recording = false)
        assertTrue(s.startSoundOnly())
        val inputs = s.audio.inputs.value
        Log.i("DECAM_TEST", "inputs $inputs, in use ${s.audio.active.value}, raw ${s.audio.rawSupported}")
        assertTrue(inputs.isNotEmpty())
        withTimeout(5_000) { s.audio.spectrum.first { it != null } }
        s.startSoundRecording()
        // Changing the microphone and the sound must not interrupt the take.
        delay(1_000)
        s.audio.configure(SoundConfig(input = inputs.last().key, gainDb = 6f, removeHum = true, format = "wav24"), recording = true)
        delay(2_000)
        assertTrue(s.recording.value.active)
        s.stopRecording()
        val r = s.recording.value
        assertNull(r.error)
        assertEquals(CameraState.Closed, s.cameraState.value)
        val (f, last) = track { setDataSource(context, r.lastSaved!!, null) }
        Log.i("DECAM_TEST", "sound $f $last")
        assertTrue("$last", last in 2_500_000..3_600_000)
    }

    private fun picture(uri: Uri): Bitmap = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }

    @Test
    fun longExposureEndsByItselfAndComesOutUpright() = runBlocking {
        val s = system()
        s.start(mode = CaptureMode.LONG)
        s.running()
        delay(1_000)
        assertNull(s.startLongExposure(3.0, LongExposureLook.SMOOTH, 0f, 0, PhotoEdit()))
        val saved = withTimeout(15_000) { s.saved.first() }
        assertNull(saved.warning)
        val p = picture(saved.uri!!)
        keep(p, "long")
        Log.i("DECAM_TEST", "long exposure ${p.width}x${p.height}")
        assertTrue(p.height > p.width)
        assertNull(s.longExposure.value)
        assertTrue("controls are given back", !s.camera.controls.value.whiteBalanceLocked)
    }

    @Test
    fun timeLapseAndSlowMotionStretchTime() = runBlocking {
        val s = system()
        s.start(mode = CaptureMode.VIDEO, size = Dim(1280, 720))
        s.running()
        for ((speed, expected) in listOf(5.0 to 1.0, 0.5 to 10.0)) {
            s.startRecording(VideoSpec(1280, 720, 30, VideoCodec.H264, 6_000_000), speed = speed)
            assertNull(s.recording.value.error)
            delay(5_000)
            s.stopRecording()
            assertNull(s.recording.value.error)
            val ms = MediaMetadataRetriever().use {
                it.setDataSource(context, s.recording.value.lastSaved)
                it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            }
            Log.i("DECAM_TEST", "speed $speed: $ms ms")
            assertEquals(expected * 1000, ms.toDouble(), expected * 250)
        }
    }

    @Test
    fun bracketGivesOnePhotoForEachStep() = runBlocking {
        val s = system()
        s.start(mode = CaptureMode.PHOTO)
        s.running()
        delay(1_000)
        val photos = s.takeBracket(0, 3, 1f)
        val light = photos.map { p -> Bitmap.createScaledBitmap(picture(p.uri!!), 8, 8, true).let { b -> (0 until 64).map { Color.green(b.getPixel(it % 8, it / 8)) }.average() } }
        Log.i("DECAM_TEST", "bracket $light, left ${s.photosLeft(95, false)}")
        assertEquals(3, photos.size)
        assertNotNull(s.photosLeft(95, false))
    }
}
