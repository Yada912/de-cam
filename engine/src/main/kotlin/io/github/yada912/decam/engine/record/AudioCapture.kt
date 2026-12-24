package io.github.yada912.decam.engine.record

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Process
import io.github.yada912.decam.core.audio.ChannelLevel
import io.github.yada912.decam.core.audio.LevelMeter
import io.github.yada912.decam.core.audio.MicGain
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioInput(val id: Int, val name: String, val kind: String)

/**
 * Reads the microphone on its own thread, applies gain, meters it, and passes it to [sink] with
 * capture times on the monotonic clock. The meters also run before recording starts.
 */
class AudioCapture(private val context: Context) {
    private val _levels = MutableStateFlow<List<ChannelLevel>>(emptyList())
    val levels: StateFlow<List<ChannelLevel>> = _levels.asStateFlow()

    @Volatile
    var gainDb = 0f

    @Volatile
    var sink: ((pcm: ShortArray, count: Int, monotonicNs: Long) -> Unit)? = null

    @Volatile
    private var running = false
    private var thread: Thread? = null
    var channels = 0
        private set

    fun inputs(): List<AudioInput> = context.getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { d ->
            val kind = when (d.type) {
                AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Internal"
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB"
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO, TYPE_BLE_HEADSET -> "Bluetooth"
                AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired"
                else -> return@mapNotNull null
            }
            AudioInput(d.id, d.productName?.toString().orEmpty(), kind)
        }

    /** Returns false when there is no permission or no usable microphone. Video still records. */
    @SuppressLint("MissingPermission")
    fun start(deviceId: Int? = null): Boolean {
        if (running) return true
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        val record = open(AudioFormat.CHANNEL_IN_STEREO) ?: open(AudioFormat.CHANNEL_IN_MONO) ?: return false
        if (deviceId != null) {
            context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
                .firstOrNull { it.id == deviceId }?.let { record.preferredDevice = it }
        }
        channels = record.channelCount
        runCatching { record.startRecording() }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            record.release()
            return false
        }
        running = true
        thread = Thread({ loop(record) }, "decam-audio").apply { start() }
        return true
    }

    @SuppressLint("MissingPermission")
    private fun open(mask: Int): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, mask, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        // Half a second of slack: a busy phone may delay this thread, and lost audio cannot be redone.
        val bytes = maxOf(min * 2, SAMPLE_RATE * 2)
        return runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(bytes)
                .build().takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
    }

    private fun loop(record: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val pcm = ShortArray(SAMPLE_RATE / 50 * channels) // 20 ms
        val meter = LevelMeter(SAMPLE_RATE, channels)
        val stamp = AudioTimestamp()
        var framesRead = 0L
        try {
            while (running) {
                val count = record.read(pcm, 0, pcm.size)
                if (count <= 0) break // The device went away, for example an unplugged USB mic.
                val firstFrame = framesRead
                framesRead += count / channels
                val time = if (record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                    stamp.nanoTime + (firstFrame - stamp.framePosition) * NS / SAMPLE_RATE
                } else {
                    System.nanoTime() - (count / channels) * NS / SAMPLE_RATE
                }
                MicGain.apply(pcm, count, gainDb)
                _levels.value = meter.process(pcm, count)
                sink?.invoke(pcm, count, time)
            }
        } finally {
            running = false
            runCatching { record.stop() }
            record.release()
            _levels.value = emptyList()
        }
    }

    fun stop() {
        running = false
        thread?.join(1_000)
        thread = null
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val NS = 1_000_000_000L
        private const val TYPE_BLE_HEADSET = 26 // Named constant needs API 31.
    }
}
