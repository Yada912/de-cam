@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.yada912.decam.engine.record

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.C
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import io.github.yada912.decam.core.audio.Pcm
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Something being recorded. The guard and the stop button treat video and sound alike. */
interface Take {
    val progress: RecordingProgress
    val failure: Throwable?

    /** Finishes the file. Returns true when it is complete. */
    fun stop(): Boolean
}

/** Sound on its own: WAV with 16 or 24 bits, or AAC in an M4A file. */
class SoundRecorder(private val format: String, private val channels: Int, private val output: FileOutputStream) : Take {
    private val thread = HandlerThread("decam-sound").apply { start() }
    private val handler = Handler(thread.looper)
    private val writer: Writer = if (format == "m4a") Aac() else Wav(if (format == "wav16") 16 else 24)
    private var frames = 0L

    @Volatile
    private var stopping = false

    @Volatile
    override var failure: Throwable? = null
        private set

    @Volatile
    override var progress = RecordingProgress(0, 0, 0)
        private set

    private interface Writer {
        /** Returns the size of the file so far. */
        fun write(x: FloatArray): Long
        fun close()
    }

    /** Called on the audio thread. A slow memory card makes the queue longer, not the sound shorter. */
    fun sound(x: FloatArray, count: Int) {
        if (stopping || failure != null) return
        val copy = x.copyOf(count)
        handler.post {
            guarded {
                val bytes = writer.write(copy)
                frames += count / channels
                progress = RecordingProgress(frames * 1_000_000 / AudioCapture.SAMPLE_RATE, bytes, frames)
            }
        }
    }

    override fun stop(): Boolean {
        stopping = true
        val done = CountDownLatch(1)
        handler.post {
            guarded { writer.close() }
            done.countDown()
        }
        val clean = done.await(10, TimeUnit.SECONDS)
        thread.quitSafely()
        return clean && failure == null
    }

    /** The header is brought up to date every second, so a killed app loses a second and not the take. */
    private inner class Wav(private val bits: Int) : Writer {
        private var data = 0L
        private var headerAt = 0L

        init {
            output.write(Pcm.wavHeader(AudioCapture.SAMPLE_RATE, channels, bits, 0))
        }

        override fun write(x: FloatArray): Long {
            val bytes = Pcm.pack(x, x.size, bits)
            check(data + bytes.size <= Pcm.WAV_MAX_DATA) { "A WAV file cannot be larger than 4 GB" }
            output.write(bytes)
            data += bytes.size
            if (data - headerAt >= AudioCapture.SAMPLE_RATE * channels * bits / 8) header()
            return data + Pcm.WAV_HEADER
        }

        private fun header() {
            headerAt = data
            val file = output.channel
            file.write(ByteBuffer.wrap(Pcm.wavHeader(AudioCapture.SAMPLE_RATE, channels, bits, data)), 0)
        }

        override fun close() = header()
    }

    private inner class Aac : Writer {
        private val muxer = Mp4Muxer.Builder(output).setSampleBatchingEnabled(false).build()
        private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(
                MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AudioCapture.SAMPLE_RATE, channels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
            )
            start()
        }
        private val info = MediaCodec.BufferInfo()
        private val pcm = ShortArray(16_384)
        private var track = -1
        private var fed = 0L
        private var bytes = 0L

        override fun write(x: FloatArray): Long {
            Pcm.to16(x, x.size, pcm)
            feed(x.size, 0)
            drain(0)
            return bytes
        }

        private fun feed(count: Int, flags: Int) {
            var index = codec.dequeueInputBuffer(0)
            while (index < 0) {
                drain(10_000)
                index = codec.dequeueInputBuffer(10_000)
            }
            codec.getInputBuffer(index)!!.order(ByteOrder.nativeOrder()).apply { clear() }.asShortBuffer().put(pcm, 0, count)
            codec.queueInputBuffer(index, 0, count * 2, fed * 1_000_000 / AudioCapture.SAMPLE_RATE, flags)
            fed += count / channels
        }

        /** Returns true once the encoder has given everything. */
        private fun drain(waitUs: Long): Boolean {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, waitUs)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(MediaFormatUtil.createFormatFromMediaFormat(codec.outputFormat))
                    continue
                }
                if (index < 0) return false
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && track >= 0) {
                    val buffer = codec.getOutputBuffer(index)!!
                    buffer.position(info.offset).limit(info.offset + info.size)
                    muxer.writeSampleData(track, buffer, BufferInfo(info.presentationTimeUs, info.size, C.BUFFER_FLAG_KEY_FRAME))
                    bytes += info.size
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
            }
        }

        override fun close() {
            try {
                feed(0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                repeat(100) { if (drain(20_000)) return }
            } finally {
                runCatching { codec.stop() }
                codec.release()
                muxer.close()
            }
        }
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            failure = failure ?: e
        }
    }

    companion object {
        const val AAC_BITRATE = 256_000

        fun bitrate(format: String, channels: Int) = when (format) {
            "m4a" -> AAC_BITRATE
            else -> AudioCapture.SAMPLE_RATE * channels * if (format == "wav16") 16 else 24
        }
    }
}
