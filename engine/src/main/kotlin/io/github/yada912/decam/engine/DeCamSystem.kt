package io.github.yada912.decam.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.view.Surface
import io.github.yada912.decam.core.audio.ChannelLevel
import io.github.yada912.decam.core.capability.CameraCaps
import io.github.yada912.decam.core.capability.DeviceReport
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.Facing
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.capability.FeatureResolver
import io.github.yada912.decam.core.capability.FeatureState
import io.github.yada912.decam.core.capability.LensOption
import io.github.yada912.decam.core.capability.LensPlanner
import io.github.yada912.decam.core.capability.SessionRequest
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.product.LookupResult
import io.github.yada912.decam.core.product.ProductRepository
import io.github.yada912.decam.core.product.RateLimiter
import io.github.yada912.decam.core.record.RecordingGuard
import io.github.yada912.decam.core.record.StopReason
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.core.record.ThermalLevel
import io.github.yada912.decam.core.scan.Detection
import io.github.yada912.decam.core.scan.DetectionKind
import io.github.yada912.decam.core.scan.Gtin
import io.github.yada912.decam.core.scan.GtinResult
import io.github.yada912.decam.engine.camera.CameraEngine
import io.github.yada912.decam.engine.camera.CameraState
import io.github.yada912.decam.engine.camera.FocusControl
import io.github.yada912.decam.engine.diag.CapabilityScanner
import io.github.yada912.decam.engine.gl.RenderEngine
import io.github.yada912.decam.engine.product.OpenFactsSource
import io.github.yada912.decam.engine.product.SqliteProductCache
import io.github.yada912.decam.engine.record.AudioCapture
import io.github.yada912.decam.engine.record.AudioMode
import io.github.yada912.decam.engine.record.MediaStoreOutput
import io.github.yada912.decam.engine.record.PendingMedia
import io.github.yada912.decam.engine.record.VideoRecorder
import io.github.yada912.decam.engine.record.VideoSpec
import io.github.yada912.decam.engine.vision.VisionPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class CaptureMode { PHOTO, VIDEO }

data class RecordingState(
    val active: Boolean = false,
    /** The take is over and the encoder is still writing its last frames. */
    val saving: Boolean = false,
    val seconds: Long = 0,
    val remainingSeconds: Long? = null,
    val lastSaved: Uri? = null,
    /** Why the last take ended, when the app ended it and not the user. */
    val stoppedBy: StopReason? = null,
    val error: String? = null,
)

/** [warning] is set when the photo was kept but something that was asked for is missing, such as the DNG. */
data class SavedPhoto(val uri: Uri?, val warning: String? = null)

data class ProductCard(val code: String, val result: LookupResult?)

/**
 * The one entry point a UI needs, in the same spirit as card-scanner's CardScannerSystem.
 * Everything is a StateFlow or a suspend function, and nothing here depends on a UI toolkit.
 */
class DeCamSystem(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val render = RenderEngine()
    val camera = CameraEngine(app, render)
    val vision = VisionPipeline(camera::reportSharpness)
    val audio = AudioCapture(app)
    private val media = MediaStoreOutput(app)
    private val products = ProductRepository(
        cache = SqliteProductCache(app),
        sources = listOf(OpenFactsSource()),
        scope = scope,
        limiter = RateLimiter(12, 60_000) { System.nanoTime() / 1_000_000 }, // The service allows 15.
        now = System::currentTimeMillis,
    )

    val report: DeviceReport = CapabilityScanner(app).scan(render.gpu)

    private val _lens = MutableStateFlow<LensOption?>(null)
    val lens: StateFlow<LensOption?> = _lens.asStateFlow()
    private val _features = MutableStateFlow<Map<Feature, FeatureState>>(emptyMap())
    val features: StateFlow<Map<Feature, FeatureState>> = _features.asStateFlow()
    private val _recording = MutableStateFlow(RecordingState())
    val recording: StateFlow<RecordingState> = _recording.asStateFlow()
    private val _product = MutableStateFlow<ProductCard?>(null)
    val product: StateFlow<ProductCard?> = _product.asStateFlow()
    val detections: StateFlow<List<Detection>> = vision.detections
    val audioLevels: StateFlow<List<ChannelLevel>> = audio.levels
    val cameraState: StateFlow<CameraState> = camera.state

    /** Off means that no barcode ever leaves the phone. */
    @Volatile
    var productLookup = true

    var scanning: Boolean
        get() = vision.throttle.enabled
        set(value) {
            vision.throttle.enabled = value
            vision.textThrottle.enabled = value
        }

    /** What the lens in use can do. */
    val caps: CameraCaps? get() = _lens.value?.let(::capsOf)

    private var mode = CaptureMode.PHOTO
    private var videoSize = Dim(1920, 1080)
    private var fps = 30
    private var recorder: VideoRecorder? = null
    private var pending: PendingMedia? = null
    private var guardJob: Job? = null
    private val recordLock = Mutex()

    @Volatile
    private var foreground = false

    @Volatile
    private var thermal = ThermalLevel.NONE

    init {
        render.setAnalysis(vision.surface, VisionPipeline.WIDTH, VisionPipeline.HEIGHT, vision::wants)
        scope.launch(Dispatchers.IO) { runCatching { media.recoverInterrupted() } }
        if (Build.VERSION.SDK_INT >= 29) {
            app.getSystemService(PowerManager::class.java).addThermalStatusListener(app.mainExecutor) {
                thermal = ThermalLevel.entries[it.coerceIn(0, ThermalLevel.entries.lastIndex)]
                applyLoadPolicy()
            }
        }
        scope.launch { watchProducts() }
    }

    fun lenses(facing: Facing = Facing.BACK): List<LensOption> = LensPlanner.lenses(report.cameras, facing)

    /** Safe to call at any time. Without a camera permission the state becomes Failed. */
    fun start(lens: LensOption? = null, mode: CaptureMode = this.mode, size: Dim = videoSize, fps: Int = this.fps) {
        val chosen = lens ?: _lens.value ?: lenses().firstOrNull { it.zoomRatio == 1f } ?: lenses(Facing.FRONT).firstOrNull() ?: return
        val caps = capsOf(chosen) ?: return
        foreground = true
        this.mode = mode
        videoSize = size
        this.fps = fps
        val sameSession = _lens.value?.cameraId == chosen.cameraId && camera.state.value is CameraState.Running && lens != null
        _lens.value = chosen
        _features.value = FeatureResolver.resolve(caps, report)
        if (sameSession) {
            // The same camera at another zoom. Reopening would black out the viewfinder for nothing.
            camera.setControls { it.copy(zoomRatio = chosen.zoomRatio) }
            return
        }
        val viewfinder = if (mode == CaptureMode.VIDEO) size else Dim(1440, 1080)
        camera.open(chosen, caps, SessionRequest(viewfinder, mode == CaptureMode.VIDEO, raw = caps.has("RAW"), fps.toDouble()), report.totalRamMb)
    }

    suspend fun stop() {
        foreground = false
        if (_recording.value.active) stopRecording(StopReason.BACKGROUNDED)
        audio.stop()
        camera.close()
    }

    fun setPreview(surface: Surface?, displayRotation: Int = 0) = render.setPreview(surface, displayRotation)

    fun setLut(lut: CubeLut?) = render.setLut(lut)

    suspend fun takePhoto(deviceRotation: Int, dng: Boolean = false): SavedPhoto {
        val photo = camera.takePhoto(deviceRotation, dng)
        return withContext(Dispatchers.IO) {
            val name = "DECAM_${stamp()}"
            photo.dng?.let { media.save("$name.dng", "image/x-adobe-dng", it) }
            val uri = photo.jpeg?.let { media.save("$name.jpg", "image/jpeg", it) }
            SavedPhoto(uri, photo.dngError?.let { "This camera could not make a DNG: $it" })
        }
    }

    /** Focus and meter where the user tapped, 0..1 from the top left of the upright picture. */
    fun focusAt(x: Float, y: Float) {
        val c = caps ?: return
        val (sx, sy) = FrameGeometry.viewToSensor(x, y, c.sensorOrientation, c.facing == Facing.FRONT)
        camera.setControls { it.copy(focus = FocusControl.Point(sx, sy)) }
    }

    /** [deviceRotation] is how the phone is held, as in [takePhoto]. It sets which way up the video plays. */
    suspend fun startRecording(spec: VideoSpec, deviceRotation: Int = 0) = recordLock.withLock {
        if (_recording.value.active) return@withLock
        withContext(Dispatchers.IO) {
            var file: PendingMedia? = null
            try {
                val sound = spec.audio != AudioMode.NONE && audio.start()
                val sensor = caps?.sensorOrientation ?: 90
                // Android mirrors the front camera on its way to the GPU, so both cameras turn the same way here.
                val turn = sensor + deviceRotation
                val upright = spec.copy(orientation = turn % 360)
                val actual = if (sound) upright.copy(audioChannels = audio.channels) else upright.copy(audio = AudioMode.NONE)
                file = media.create("DECAM_${stamp()}.mp4", "video/mp4")
                val r = VideoRecorder(actual, file.stream)
                r.start()
                // The picture arrives upright. The encoder wants it lying down, as the sensor sees it.
                render.setEncoder(r.inputSurface, (360 - sensor) % 360, r::videoTimeNs)
                if (sound) audio.sink = r::audioSamples
                pending = file
                recorder = r
                _recording.value = RecordingState(active = true)
                applyLoadPolicy()
                guardJob = scope.launch { guard(r, spec) }
            } catch (e: Exception) {
                render.setEncoder(null)
                audio.sink = null
                file?.discard()
                _recording.value = RecordingState(error = "Recording did not start: ${e.message}")
            }
        }
    }

    suspend fun stopRecording(reason: StopReason? = null) = recordLock.withLock {
        val r = recorder ?: return@withLock
        val file = pending
        recorder = null
        pending = null
        withContext(Dispatchers.IO) {
            // Order matters: no more frames, then finish the file, then show it.
            _recording.value = _recording.value.copy(saving = true)
            render.setEncoder(null)
            audio.sink = null
            val clean = r.stop()
            val kept = r.progress.videoFrames > 0
            val uri = if (kept) file?.publish() else null.also { file?.discard() }
            _recording.value = RecordingState(
                seconds = r.progress.durationUs / 1_000_000,
                lastSaved = uri,
                stoppedBy = reason,
                error = r.failure?.let { "Recording was cut short: ${it.message}" } 
                    ?: if (!kept) "Nothing was recorded" else if (!clean) "The end of this recording may be missing" else null,
            )
            applyLoadPolicy()
        }
        guardJob?.cancel()
        guardJob = null
    }

    /** Twice a second: updates the clock and remaining time, and ends the take before the phone does. */
    private suspend fun guard(r: VideoRecorder, spec: VideoSpec) {
        val estimator = StorageEstimator(spec.bitrate.toLong() + spec.audioBitrate)
        while (scope.isActive) {
            delay(500)
            val free = freeBytes()
            val p = r.progress
            estimator.onProgress(p.bytes, p.durationUs)
            val (battery, charging) = battery()
            val reason = RecordingGuard.stopReason(free, StorageEstimator.DEFAULT_RESERVE_BYTES, battery, charging, thermal, foreground)
            if (reason != null || r.failure != null) {
                scope.launch { stopRecording(reason) } // Not from here: stopping cancels this job.
                return
            }
            if (_recording.value.saving) return
            _recording.value = _recording.value.copy(seconds = p.durationUs / 1_000_000, remainingSeconds = estimator.remainingSeconds(free))
        }
    }

    fun remainingSeconds(bitrate: Int): Long = StorageEstimator(bitrate.toLong()).remainingSeconds(freeBytes())

    private fun applyLoadPolicy() {
        val policy = RecordingGuard.loadPolicy(thermal, _recording.value.active)
        vision.throttle.thermalFactor = policy.visionFactor
        vision.textThrottle.thermalFactor = policy.visionFactor
        render.settings = render.settings.copy(scopeEveryNthFrame = policy.scopeEveryNthFrame)
    }

    private suspend fun watchProducts() {
        detections.map { list -> list.firstOrNull { it.kind == DetectionKind.PRODUCT_BARCODE } }
            .distinctUntilChanged { a, b -> a?.value == b?.value }
            .collect { d ->
                // Codes no database can know are never sent, and scanning goes on during a lookup.
                val code = (d?.let { Gtin.classify(it.value, it.upcE) } as? GtinResult.Product)?.code ?: return@collect
                if (!productLookup) return@collect
                _product.value = ProductCard(code, null)
                scope.launch {
                    val result = products.lookup(code)
                    if (_product.value?.code == code) _product.value = ProductCard(code, result)
                }
            }
    }

    fun dismissProduct() {
        _product.value = null
    }

    fun diagnosticsJson(): String = CapabilityScanner.toJson(report)

    private fun capsOf(lens: LensOption): CameraCaps? = report.cameras.firstOrNull { it.id == lens.cameraId }

    private fun freeBytes(): Long = StatFs(Environment.getExternalStorageDirectory().path).availableBytes

    private fun battery(): Pair<Int, Boolean> {
        val i = app.registerReceiver(null as BroadcastReceiver?, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 100 to true
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return level to (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    suspend fun release() {
        stop()
        camera.release()
        render.release()
        vision.release()
        scope.cancel()
    }
}
