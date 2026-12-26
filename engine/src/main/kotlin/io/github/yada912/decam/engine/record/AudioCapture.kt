package io.github.yada912.decam.engine.record

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRouting
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import io.github.yada912.decam.core.audio.ChannelLevel
import io.github.yada912.decam.core.audio.LevelMeter
import io.github.yada912.decam.core.audio.Pcm
import io.github.yada912.decam.core.audio.SoundChain
import io.github.yada912.decam.core.audio.SoundConfig
import io.github.yada912.decam.core.audio.Spectrum
import io.github.yada912.decam.core.audio.SpectrumFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [key] survives unplugging and restarts. Android's own numbers do not. */
data class AudioInput(val key: String, val name: String, val kind: String, val id: Int)

/**
 * Reads the microphone on its own thread, shapes the sound, meters it, and passes it on with capture
 * times on the monotonic clock. The meters also run before recording starts.
 */
class AudioCapture(private val context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    private val _levels = MutableStateFlow<List<ChannelLevel>>(emptyList())
    val levels: StateFlow<List<ChannelLevel>> = _levels.asStateFlow()
    private val _spectrum = MutableStateFlow<SpectrumFrame?>(null)
    val spectrum: StateFlow<SpectrumFrame?> = _spectrum.asStateFlow()
    private val _inputs = MutableStateFlow<List<AudioInput>>(emptyList())

    /** Every microphone the phone has right now, updated as things are plugged in and out. */
    val inputs: StateFlow<List<AudioInput>> = _inputs.asStateFlow()
    private val _active = MutableStateFlow<AudioInput?>(null)

    /** The microphone that is really in use. Android may pick another than the one asked for. */
    val active: StateFlow<AudioInput?> = _active.asStateFlow()

    @Volatile
    var config = SoundConfig()
        private set

    @Volatile
    var mainsHz = 50

    /** 16-bit sound for a video. */
    @Volatile
    var sink: ((pcm: ShortArray, count: Int, monotonicNs: Long) -> Unit)? = null

    /** Full-precision sound for a recording of its own. */
    @Volatile
    var soundSink: ((sound: FloatArray, count: Int) -> Unit)? = null

    /** False means that the raw source still goes through whatever the phone does to its microphone. */
    val rawSupported = manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

    @Volatile
    private var running = false
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private var calling = false
    var channels = 0
        private set

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
    }

    init {
        manager.registerAudioDeviceCallback(devices, main)
        _inputs.value = list().map { it.first }
    }

    private fun refresh() {
        val before = _inputs.value
        _inputs.value = list().map { it.first }
        // The chosen microphone may just have come back, or gone.
        if (_inputs.value != before) route()
    }

    private fun list(): List<Pair<AudioInput, AudioDeviceInfo>> = manager.getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { d ->
        val kind = when (d.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Phone"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, TYPE_BLE_HEADSET -> "Bluetooth"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired"
            AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_DOCK -> "Line in"
            else -> return@mapNotNull null
        }
        // A phone names all its own microphones after itself. Only the place tells them apart.
        val place = if (kind == "Phone" && Build.VERSION.SDK_INT >= 28) d.address.orEmpty() else ""
        val name = if (kind == "Phone") place.ifEmpty { "microphone" } else d.productName?.toString().orEmpty()
        AudioInput("$kind:$name", name, kind, d.id) to d
    }.distinctBy { it.first.key }

    /**
     * Everything takes effect at once, also during a recording, except [SoundConfig.source]. That one
     * needs the microphone to open again, so it waits for the next start when [recording].
     */
    fun configure(next: SoundConfig, recording: Boolean) {
        val before = config
        config = next
        if (running && next.source != before.source && !recording) {
            stop()
            start()
        } else if (next.input != before.input) {
            route()
        }
    }

    private fun route() {
        val open = record ?: return
        val device = list().firstOrNull { it.first.key == config.input }?.second
        bluetooth(device)
        runCatching { open.preferredDevice = device }
    }

    /** A Bluetooth microphone only works over the headset's call connection, which has to be switched on. */
    private fun bluetooth(device: AudioDeviceInfo?) {
        val wanted = device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || device?.type == TYPE_BLE_HEADSET
        if (!wanted && !calling) return
        calling = wanted
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val headset = if (wanted) manager.availableCommunicationDevices.firstOrNull { it.type == device!!.type } else null
                if (headset != null) manager.setCommunicationDevice(headset) else manager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                if (wanted) manager.startBluetoothSco() else manager.stopBluetoothSco()
            }
        }.onFailure { Log.w("DECAM", "bluetooth microphone: ${it.message}") }
    }

    /** Returns false when there is no permission or no usable microphone. Video still records. */
    @Synchronized
    fun start(): Boolean {
        if (running) return true
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        val open = OPTIONS.firstNotNullOfOrNull { (mask, encoding) -> open(mask, encoding) } ?: return false
        channels = open.channelCount
        record = open
        open.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { showRoute(it.routedDevice) }, main)
        route()
        runCatching { open.startRecording() }
        if (open.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            record = null
            open.release()
            return false
        }
        showRoute(open.routedDevice)
        running = true
        thread = Thread({ loop(open) }, "decam-audio").apply { start() }
        return true
    }

    private fun showRoute(device: AudioDeviceInfo?) {
        if (device != null) _active.value = list().firstOrNull { it.second.id == device.id }?.first
    }

    @SuppressLint("MissingPermission")
    private fun open(mask: Int, encoding: Int): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, mask, encoding)
        if (min <= 0) return null
        // Half a second of slack: a busy phone may delay this thread, and lost audio cannot be redone.
        val frame = Integer.bitCount(mask) * if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val source = when (config.source) {
            "raw" -> if (rawSupported) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
            "voice" -> MediaRecorder.AudioSource.MIC
            else -> MediaRecorder.AudioSource.CAMCORDER
        }
        return runCatching {
            AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setChannelMask(mask).setEncoding(encoding).build())
                .setBufferSizeInBytes(maxOf(min * 2, SAMPLE_RATE / 2 * frame))
                .build().takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
    }

    private fun loop(record: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val channels = record.channelCount
        val size = SAMPLE_RATE / 50 * channels // 20 ms
        val float = record.audioFormat == AudioFormat.ENCODING_PCM_FLOAT
        val sound = FloatArray(size)
        val untouched = FloatArray(size)
        val pcm = ShortArray(size)
        val chain = SoundChain(SAMPLE_RATE, channels)
        val meter = LevelMeter(SAMPLE_RATE, channels)
        val analyser = Spectrum(SAMPLE_RATE)
        val stamp = AudioTimestamp()
        var framesRead = 0L
        try {
            while (running) {
                val count = if (float) record.read(sound, 0, size, AudioRecord.READ_BLOCKING) else {
                    record.read(pcm, 0, size).also { for (i in 0 until it) sound[i] = pcm[i] / 32768f }
                }
                if (count <= 0) break // The device went away, for example an unplugged USB mic.
                // The chain hands the sound on a little late, so it belongs to a slightly earlier moment.
                val firstFrame = framesRead - chain.delayFrames
                framesRead += count / channels
                val time = if (record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                    stamp.nanoTime + (firstFrame - stamp.framePosition) * NS / SAMPLE_RATE
                } else {
                    System.nanoTime() - (count / channels + chain.delayFrames) * NS / SAMPLE_RATE
                }
                sound.copyInto(untouched, 0, 0, count)
                chain.process(sound, count, config, mainsHz)
                _levels.value = meter.process(sound, count, untouched)
                analyser.add(sound, count, channels)?.let { _spectrum.value = it }
                sink?.let {
                    Pcm.to16(sound, count, pcm)
                    it(pcm, count, time)
                }
                soundSink?.invoke(sound, count)
            }
        } finally {
            running = false
            runCatching { record.stop() }
            record.release()
            _levels.value = emptyList()
            _spectrum.value = null
            _active.value = null
        }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.join(1_000)
        thread = null
        record = null
        bluetooth(null)
    }

    fun release() {
        stop()
        manager.unregisterAudioDeviceCallback(devices)
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val NS = 1_000_000_000L
        private const val TYPE_BLE_HEADSET = 26 // Named constant needs API 31.

        /** Best first. A cheap phone may offer only the last one. */
        private val OPTIONS = listOf(
            AudioFormat.CHANNEL_IN_STEREO to AudioFormat.ENCODING_PCM_FLOAT,
            AudioFormat.CHANNEL_IN_STEREO to AudioFormat.ENCODING_PCM_16BIT,
            AudioFormat.CHANNEL_IN_MONO to AudioFormat.ENCODING_PCM_FLOAT,
            AudioFormat.CHANNEL_IN_MONO to AudioFormat.ENCODING_PCM_16BIT,
        )
    }
}
