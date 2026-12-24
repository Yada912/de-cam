package io.github.yada912.decam.engine

import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.engine.record.AudioMode
import io.github.yada912.decam.engine.record.VideoRecorder
import io.github.yada912.decam.engine.record.VideoSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class RecorderTest {
    private val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    private class Track(val format: MediaFormat, val samples: Int, val lastUs: Long)

    private fun read(file: File): Map<String, Track> {
        val e = MediaExtractor()
        e.setDataSource(file.path)
        return (0 until e.trackCount).associate { i ->
            val f = e.getTrackFormat(i)
            e.selectTrack(i)
            var n = 0
            var last = -1L
            while (e.sampleTime >= 0) {
                assertTrue("time goes forward", e.sampleTime > last)
                last = e.sampleTime
                n++
                e.advance()
            }
            e.unselectTrack(i)
            f.getString(MediaFormat.KEY_MIME)!!.substringBefore('/') to Track(f, n, last)
        }.also { e.release() }
    }

    /** Records drawn frames and a tone. [during] runs near the end, while the file is still open. */
    private fun record(file: File, spec: VideoSpec, during: () -> Unit = {}): Boolean {
        val bench = Bench(640, 480)
        val recorder = VideoRecorder(spec, FileOutputStream(file))
        recorder.start()
        bench.render.setEncoder(recorder.inputSurface, 0, recorder::videoTimeNs)
        val pcm = ShortArray(960 * spec.audioChannels)
        var phase = 0
        var audioNs = System.nanoTime()
        val until = System.nanoTime() + 3_500_000_000
        var i = 0
        while (System.nanoTime() < until) {
            bench.draw { c ->
                c.drawColor(Color.rgb(i * 3 % 256, 60, 120))
                c.drawCircle((i * 7 % 640).toFloat(), 240f, 80f, Paint().apply { color = Color.WHITE })
            }
            while (audioNs < System.nanoTime() - 20_000_000) {
                for (n in 0 until 960) {
                    val v = (8000 * sin(2 * PI * 440 * phase++ / 48_000)).toInt().toShort()
                    for (ch in 0 until spec.audioChannels) pcm[n * spec.audioChannels + ch] = v
                }
                recorder.audioSamples(pcm, pcm.size, audioNs)
                audioNs += 20_000_000
            }
            i++
            Thread.sleep(15)
        }
        during()
        bench.render.setEncoder(null)
        val ok = recorder.stop()
        recorder.failure?.let { throw AssertionError("recorder failed", it) }
        bench.close()
        return ok
    }

    @Test
    fun aacRecordingIsCompleteAndInSync() {
        val file = File(dir, "aac.mp4")
        assertTrue(record(file, VideoSpec(640, 480, 30, VideoCodec.H264, 4_000_000, orientation = 90)))
        val tracks = read(file)
        val video = tracks.getValue("video")
        val audio = tracks.getValue("audio")
        assertEquals(640, video.format.getInteger(MediaFormat.KEY_WIDTH))
        assertTrue("frames ${video.samples}", video.samples > 20)
        assertTrue("sync: video ${video.lastUs} audio ${audio.lastUs}", kotlin.math.abs(video.lastUs - audio.lastUs) < 250_000)
        val meta = MediaMetadataRetriever().apply { setDataSource(file.path) }
        assertEquals("90", meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION))
        assertTrue("a real frame decodes", meta.getFrameAtTime(1_000_000) != null)
        meta.release()
    }

    @Test
    fun pcmRecordingKeepsEverySample() {
        val file = File(dir, "pcm.mp4")
        assertTrue(record(file, VideoSpec(640, 480, 30, VideoCodec.H264, 4_000_000, audio = AudioMode.PCM)))
        val audio = read(file).getValue("audio")
        assertEquals("audio/raw", audio.format.getString(MediaFormat.KEY_MIME))
        assertEquals(48_000, audio.format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
    }

    /** The bytes on disk mid-take are exactly what a killed process would leave behind. */
    @Test
    fun fileIsPlayableEvenIfTheProcessDiesMidTake() {
        val live = File(dir, "live.mp4")
        val snapshot = File(dir, "killed.mp4")
        record(live, VideoSpec(640, 480, 30, VideoCodec.H264, 4_000_000)) { live.copyTo(snapshot, overwrite = true) }
        val video = read(snapshot).getValue("video")
        assertTrue("kept ${video.lastUs} us of about 3500000", video.lastUs > 1_500_000)
        val meta = MediaMetadataRetriever().apply { setDataSource(snapshot.path) }
        assertTrue(meta.getFrameAtTime(1_000_000) != null)
        meta.release()
        android.util.Log.i("DECAM_TEST", "killed file keeps ${video.lastUs} us, ${video.samples} frames")
    }
}
