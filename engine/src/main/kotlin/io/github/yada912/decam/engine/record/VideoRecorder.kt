@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.yada912.decam.engine.record

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.container.Mp4OrientationData
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import io.github.yada912.decam.core.record.Bitrates
import io.github.yada912.decam.core.record.RecordingClock
import io.github.yada912.decam.core.record.VideoCodec
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class AudioMode { NONE, AAC, PCM }

data class VideoSpec(
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: VideoCodec = VideoCodec.HEVC,
    val bitrate: Int = Bitrates.recommended(width, height, fps.toDouble(), codec),
    /** Degrees the player must turn the picture. The encoder always gets a landscape frame. */
    val orientation: Int = 0,
    val audio: AudioMode = AudioMode.AAC,
    val audioChannels: Int = 2,
    val audioBitrate: Int = 256_000,
)

/** [frames] are pictures in a video, and samples in a recording of sound alone. */
data class RecordingProgress(val durationUs: Long, val bytes: Long, val frames: Long)

/**
 * GPU surface to encoder to MP4.
 *
 * The muxer rewrites the file's index about once a second, so a killed process loses the last
 * second and not the whole take. Android's own MediaMuxer writes the index only at the end.
 */
class VideoRecorder(private val spec: VideoSpec, output: FileOutputStream) : Take {
    private val thread = HandlerThread("decam-mux").apply { start() }
    private val handler = Handler(thread.looper)
    private val clock = RecordingClock()
    private val muxer = Mp4Muxer.Builder(output).setSampleBatchingEnabled(false).build()
    private val video: MediaCodec
    private val audio: MediaCodec?
    private val finished = CountDownLatch(1)

    val inputSurface: Surface

    private var videoTrack = -1
    private var audioTrack = -1
    private var videoDone = false
    private var audioDone: Boolean
    @Volatile
    private var bytes = 0L
    private var lastUs = 0L
    private var frames = 0L
    private val waiting = ArrayDeque<Sample>()
    private val freeAudioInputs = ArrayDeque<Int>()
    private val pendingPcm = ArrayDeque<Pair<ByteBuffer, Long>>()
    private var audioEnding = false
    private var clockOffsetNs = Long.MIN_VALUE

    @Volatile
    private var stopping = false

    @Volatile
    override var failure: Throwable? = null
        private set

    @Volatile
    override var progress = RecordingProgress(0, 0, 0)
        private set

    private class Sample(val video: Boolean, val data: ByteBuffer, val timeUs: Long, val flags: Int)

    init {
        muxer.addMetadataEntry(Mp4OrientationData(spec.orientation))
        val format = MediaFormat.createVideoFormat(spec.codec.mime, spec.width, spec.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, spec.bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, spec.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        video = MediaCodec.createEncoderByType(spec.codec.mime)
        video.setCallback(callback(isVideo = true), handler)
        video.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = video.createInputSurface()
        audio = if (spec.audio == AudioMode.AAC) createAac() else null
        audioDone = spec.audio == AudioMode.NONE
        if (spec.audio == AudioMode.PCM) {
            audioTrack = muxer.addTrack(
                Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setChannelCount(spec.audioChannels)
                    .setSampleRate(AudioCapture.SAMPLE_RATE).setPcmEncoding(C.ENCODING_PCM_16BIT).build(),
            )
        }
    }

    private fun createAac(): MediaCodec {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AudioCapture.SAMPLE_RATE, spec.audioChannels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, spec.audioBitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            setCallback(callback(isVideo = false), handler)
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
    }

    fun start() {
        video.start()
        audio?.start()
    }

    /**
     * Video time for one sensor frame, or null to skip it. Called on the GPU thread.
     * Camera timestamps use one of two system clocks and audio uses the monotonic one, so the
     * difference is measured once, on the first frame.
     */
    fun videoTimeNs(sensorNs: Long): Long? {
        if (stopping || failure != null) return null
        if (clockOffsetNs == Long.MIN_VALUE) {
            val mono = System.nanoTime()
            val boot = SystemClock.elapsedRealtimeNanos()
            clockOffsetNs = if (abs(sensorNs - boot) < abs(sensorNs - mono)) mono - boot else 0
            clock.start(sensorNs + clockOffsetNs)
        }
        return clock.toMediaTimeUs("video", sensorNs + clockOffsetNs)?.times(1000)
    }

    /** Called on the audio thread. The samples are copied, so the caller may reuse its array. */
    fun audioSamples(pcm: ShortArray, count: Int, monotonicNs: Long) {
        if (stopping || spec.audio == AudioMode.NONE) return
        val timeUs = clock.toMediaTimeUs("audio", monotonicNs) ?: return
        val data = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
        data.asShortBuffer().put(pcm, 0, count)
        handler.post {
            guarded {
                if (spec.audio == AudioMode.PCM) {
                    write(Sample(false, data, timeUs, C.BUFFER_FLAG_KEY_FRAME))
                } else {
                    pendingPcm.addLast(data to timeUs)
                    feedAudio()
                }
            }
        }
    }

    fun pause() = clock.pause(System.nanoTime())

    fun resume() = clock.resume(System.nanoTime())

    /**
     * Finishes the file. Call after the GPU has stopped drawing to [inputSurface].
     * Returns true when the file is complete. Even on false it normally plays up to the last second.
     */
    override fun stop(): Boolean {
        stopping = true
        handler.post {
            guarded { video.signalEndOfInputStream() }
            audioEnding = true
            if (spec.audio == AudioMode.PCM) audioDone = true
            guarded { feedAudio() }
            finishIfDone()
        }
        val clean = awaitEnd()
        val closed = CountDownLatch(1)
        handler.post {
            runCatching { muxer.close() }.onFailure { failure = failure ?: it }
            runCatching { video.stop() }
            video.release()
            audio?.let { a ->
                runCatching { a.stop() }
                a.release()
            }
            inputSurface.release()
            closed.countDown()
        }
        closed.await(4, TimeUnit.SECONDS)
        thread.quitSafely()
        return clean && failure == null && frames > 0
    }

    /** A slow encoder still holds seconds of video here, so what counts is progress and not total time. */
    private fun awaitEnd(): Boolean {
        val giveUp = System.nanoTime() + MAX_FINISH_NS
        var written = -1L
        while (written != bytes && System.nanoTime() < giveUp) {
            written = bytes
            if (finished.await(STALL_SECONDS, TimeUnit.SECONDS)) return true
        }
        return false
    }

    private fun callback(isVideo: Boolean) = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
            if (!isVideo) {
                freeAudioInputs.addLast(index)
                guarded { feedAudio() }
            }
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = guarded {
            val track = muxer.addTrack(MediaFormatUtil.createFormatFromMediaFormat(format))
            if (isVideo) videoTrack = track else audioTrack = track
            flushWaiting()
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            guarded {
                val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (info.size > 0 && !config) {
                    val buffer = codec.getOutputBuffer(index)!!
                    buffer.position(info.offset).limit(info.offset + info.size)
                    val key = if (!isVideo || info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) C.BUFFER_FLAG_KEY_FRAME else 0
                    write(Sample(isVideo, buffer, info.presentationTimeUs, key), borrowed = true)
                }
            }
            runCatching { codec.releaseOutputBuffer(index, false) }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                if (isVideo) videoDone = true else audioDone = true
                finishIfDone()
            }
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            failure = failure ?: e
            finished.countDown()
        }
    }

    private fun feedAudio() {
        val codec = audio ?: return
        while (freeAudioInputs.isNotEmpty() && pendingPcm.isNotEmpty()) {
            val index = freeAudioInputs.removeFirst()
            val (data, timeUs) = pendingPcm.removeFirst()
            val input = codec.getInputBuffer(index)!!
            input.clear()
            input.put(data)
            codec.queueInputBuffer(index, 0, input.position(), timeUs, 0)
        }
        if (audioEnding && pendingPcm.isEmpty() && freeAudioInputs.isNotEmpty()) {
            audioEnding = false
            codec.queueInputBuffer(freeAudioInputs.removeFirst(), 0, 0, lastUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
    }

    private fun ready() = videoTrack >= 0 && (audioTrack >= 0 || spec.audio == AudioMode.NONE)

    /** Nothing is written until both tracks are known. A silent mic must not hold video back for long. */
    private fun write(sample: Sample, borrowed: Boolean = false) {
        if (ready() || (videoTrack >= 0 && waiting.size > MAX_WAITING)) {
            flushWaiting(force = true)
            writeNow(sample)
        } else {
            val kept = if (!borrowed) sample else {
                val copy = ByteBuffer.allocateDirect(sample.data.remaining())
                copy.put(sample.data).flip()
                Sample(sample.video, copy, sample.timeUs, sample.flags)
            }
            waiting.addLast(kept)
        }
    }

    private fun flushWaiting(force: Boolean = false) {
        if (!force && !ready()) return
        while (waiting.isNotEmpty()) writeNow(waiting.removeFirst())
    }

    private fun writeNow(sample: Sample) {
        val track = if (sample.video) videoTrack else audioTrack
        if (track < 0) return
        val size = sample.data.remaining()
        muxer.writeSampleData(track, sample.data, BufferInfo(sample.timeUs, size, sample.flags))
        bytes += size
        lastUs = maxOf(lastUs, sample.timeUs)
        if (sample.video) frames++
        progress = RecordingProgress(lastUs, bytes, frames)
    }

    private fun finishIfDone() {
        if (videoDone && audioDone) finished.countDown()
    }

    /** The first error stops new frames. What is already on disk stays playable. */
    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            failure = failure ?: e
            finished.countDown()
        }
    }

    private companion object {
        const val STALL_SECONDS = 3L
        const val MAX_FINISH_NS = 60_000_000_000L
        const val MAX_WAITING = 90
    }
}
