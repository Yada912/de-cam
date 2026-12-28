package io.github.yada912.decam.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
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
import io.github.yada912.decam.core.auto.AutoLook
import io.github.yada912.decam.core.auto.AutoPilot
import io.github.yada912.decam.core.auto.AutoState
import io.github.yada912.decam.core.auto.SceneMeter
import io.github.yada912.decam.core.auto.SceneReading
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
import io.github.yada912.decam.core.capability.StreamRole
import io.github.yada912.decam.core.capture.CaptureBudget
import io.github.yada912.decam.core.capture.LongExposureLook
import io.github.yada912.decam.core.capture.LongExposures
import io.github.yada912.decam.core.capture.SpeedRamp
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.LongBounds
import io.github.yada912.decam.core.exposure.NANOS_PER_SECOND
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.pano.Lens
import io.github.yada912.decam.core.pano.PanoramaKind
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
import io.github.yada912.decam.engine.camera.CameraControls
import io.github.yada912.decam.engine.camera.CameraEngine
import io.github.yada912.decam.engine.camera.CameraState
import io.github.yada912.decam.engine.camera.ExifRotation
import io.github.yada912.decam.engine.camera.ExposureControl
import io.github.yada912.decam.engine.camera.Faces
import io.github.yada912.decam.engine.camera.FlashControl
import io.github.yada912.decam.engine.camera.FocusControl
import io.github.yada912.decam.engine.camera.PartnerCamera
import io.github.yada912.decam.engine.camera.WhiteBalanceControl
import io.github.yada912.decam.engine.capture.LongExposure
import io.github.yada912.decam.engine.capture.LongExposureState
import io.github.yada912.decam.engine.capture.MotionTracker
import io.github.yada912.decam.engine.capture.PanoramaCapture
import io.github.yada912.decam.engine.capture.PanoramaState
import io.github.yada912.decam.engine.capture.PhotoEdit
import io.github.yada912.decam.engine.capture.PhotoProcessor
import io.github.yada912.decam.engine.diag.CapabilityScanner
import io.github.yada912.decam.engine.gl.RenderEngine
import io.github.yada912.decam.engine.product.OpenFactsSource
import io.github.yada912.decam.engine.product.SqliteProductCache
import io.github.yada912.decam.engine.record.AudioCapture
import io.github.yada912.decam.engine.record.AudioMode
import io.github.yada912.decam.engine.record.MediaStoreOutput
import io.github.yada912.decam.engine.record.PendingMedia
import io.github.yada912.decam.engine.record.SoundRecorder
import io.github.yada912.decam.engine.record.Take
import io.github.yada912.decam.engine.record.VideoRecorder
import io.github.yada912.decam.engine.record.VideoSpec
import io.github.yada912.decam.engine.vision.VisionPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
import kotlin.math.pow
import kotlin.math.roundToInt

/** LONG gives the GPU the largest picture it can handle, because long exposures are made from that. */
enum class CaptureMode { PHOTO, VIDEO, LONG, DUAL }

data class RecordingState(
    val active: Boolean = false,
    /** The take is over and the encoder is still writing its last frames. */
    val saving: Boolean = false,
    val seconds: Long = 0,
    val remainingSeconds: Long? = null,
    /** Real time since the start. It differs from [seconds] in a time-lapse and in slow motion. */
    val elapsedSeconds: Long = 0,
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
    val motion = MotionTracker(app)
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
    val faces: StateFlow<Faces> = camera.faces

    private val _panorama = MutableStateFlow<PanoramaState?>(null)
    val panorama: StateFlow<PanoramaState?> = _panorama.asStateFlow()
    private val _longExposure = MutableStateFlow<LongExposureState?>(null)
    val longExposure: StateFlow<LongExposureState?> = _longExposure.asStateFlow()
    private val _saved = MutableSharedFlow<SavedPhoto>(extraBufferCapacity = 8)

    /** Pictures that finish on their own time: panoramas and long exposures. */
    val saved: SharedFlow<SavedPhoto> = _saved.asSharedFlow()

    /** True while a second camera is asked for and has not refused. */
    private val _dual = MutableStateFlow(false)
    val dual: StateFlow<Boolean> = _dual.asStateFlow()

    /**
     * The automatic mode: reads the scene and sets the camera up for it. It only touches what is set to
     * automatic, so a value the user sets always stays.
     */
    @Volatile
    var autoMode = false
        set(value) {
            if (field == value) return
            field = value
            render.setMeter(AUTO_EVERY_MS, if (value) ::onMeter else null)
            if (!value) scope.launch(autoThread) { relax() }
        }

    /** Mains frequency, 50 or 60 Hz. Lamps pulse with it. */
    @Volatile
    var mainsHz = 50
    private val _auto = MutableStateFlow<AutoState?>(null)

    /** What the automatic mode sees and does. Null while it is off or has nothing to decide. */
    val auto: StateFlow<AutoState?> = _auto.asStateFlow()
    private val autoThread = Dispatchers.Default.limitedParallelism(1)
    private val pilot = AutoPilot()
    private val sceneMeter = SceneMeter(SceneMeter.WIDTH, SceneMeter.HEIGHT)

    private fun onMeter(picture: ByteArray) {
        scope.launch(autoThread) { steer(picture) }
    }

    private fun steer(picture: ByteArray) {
        val controls = camera.controls.value
        val t = camera.telemetry.value
        if (!autoMode || t == null) return relax()
        if (session != null) return // Frames that are being joined must stay alike.
        val byHand = controls.exposure !is ExposureControl.Auto
        val ownColour = controls.whiteBalance != WhiteBalanceControl.Auto
        if (byHand && ownColour) return relax()
        val reading = SceneReading(
            sceneMeter.measure(picture), t.settled, t.iso, t.exposureNs, t.aperture, t.focusDiopters, camera.faces.value.followed != null,
            detections.value.filter { it.kind == DetectionKind.TEXT }.sumOf { d -> d.box?.let { ((it.right - it.left) * (it.bottom - it.top)).toDouble() } ?: 0.0 }.toFloat(),
        )
        val pace = if (_recording.value.active) 1_200L else 500L
        val s = pilot.update(reading, SystemClock.elapsedRealtime(), pace)
        // A tapped point is the user saying what the brightness is for.
        val stand = byHand || controls.focus is FocusControl.Point
        val state = if (stand) s.copy(ev = 0f, look = s.look.copy(lift = 0f), moving = false) else s
        val look = if (ownColour) state.look.copy(red = 1f, blue = 1f) else state.look
        render.look = look
        _auto.value = state.copy(look = look)
        steer((state.ev / (caps?.evStepSize?.takeIf { it > 0 } ?: 1.0)).roundToInt(), state.moving)
    }

    private fun steer(steps: Int, steady: Boolean) {
        val rate = steady || _recording.value.active
        val now = camera.controls.value
        if (now.autoEvSteps != steps || now.steadyRate != rate) camera.setControls { it.copy(autoEvSteps = steps, steadyRate = rate) }
    }

    private fun relax() {
        if (_auto.value == null) return
        pilot.reset()
        sceneMeter.reset()
        render.look = AutoLook()
        _auto.value = null
        steer(0, false)
    }

    /** What the picture needs at this moment, so that it is saved as it was seen. */
    private fun PhotoEdit.now() = copy(look = if (camera.controls.value.flash == FlashControl.ON) AutoLook() else render.look)

    /** Space that is never written to. Takes effect at once, also during a recording. */
    @Volatile
    var reserveBytes = StorageEstimator.DEFAULT_RESERVE_BYTES
    private val budget = CaptureBudget()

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
    private var recorder: Take? = null
    private var pending: PendingMedia? = null
    private var guardJob: Job? = null
    private val recordLock = Mutex()

    /** A panorama or long exposure in progress. It finishes itself, and [finish] ends it early. */
    private class Session(val previous: CameraControls, val finish: suspend () -> SavedPhoto?, var guard: Job? = null)

    private var session: Session? = null
    private val sessionLock = Mutex()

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
    fun start(lens: LensOption? = null, mode: CaptureMode = this.mode, size: Dim = videoSize, fps: Int = this.fps, alone: Boolean = false) {
        val chosen = lens ?: _lens.value ?: LensPlanner.main(report.cameras, Facing.BACK) ?: LensPlanner.main(report.cameras, Facing.FRONT) ?: return
        val caps = capsOf(chosen) ?: return
        foreground = true
        this.mode = mode
        videoSize = size
        this.fps = fps
        val sameSession = _lens.value?.cameraId == chosen.cameraId && camera.state.value is CameraState.Running && lens != null
        // Another camera sees the scene in its own way.
        if (!sameSession) scope.launch(autoThread) { relax() }
        _lens.value = chosen
        _features.value = FeatureResolver.resolve(caps, report)
        if (sameSession) {
            // The same camera at another zoom. Reopening would black out the viewfinder for nothing.
            camera.setControls { it.copy(zoomRatio = chosen.zoomRatio) }
            return
        }
        val request = when (mode) {
            CaptureMode.VIDEO -> SessionRequest(size, video = true, raw = caps.has("RAW"), fps = fps.toDouble())
            CaptureMode.PHOTO -> SessionRequest(Dim(1440, 1080), raw = caps.has("RAW"), fps = fps.toDouble())
            CaptureMode.LONG -> SessionRequest(longSize(), fps = 15.0, still = false)
            CaptureMode.DUAL -> SessionRequest(Dim(1920, 1080), video = true, fps = 30.0, still = false)
        }
        render.removeSecondInput()
        val partner = if (mode == CaptureMode.DUAL && !alone) partner(caps) else null
        _dual.value = partner != null
        camera.open(chosen, caps, request, report.totalRamMb, partner)
    }

    private fun partner(first: CameraCaps): PartnerCamera? {
        val other = LensPlanner.main(report.cameras, if (first.facing == Facing.FRONT) Facing.BACK else Facing.FRONT)?.let(::capsOf) ?: return null
        return PartnerCamera(app, other, { render.prepareSecondInput(it.width, it.height, other.sensorOrientation) }) { reason ->
            Log.w(TAG, "second camera: $reason")
            scope.launch {
                _dual.value = false
                _saved.emit(SavedPhoto(null, "$reason. Only one camera is recording."))
                render.removeSecondInput()
                // Asking for two can cost the first one as well.
                delay(500)
                if (camera.state.value is CameraState.Failed && foreground && mode == CaptureMode.DUAL) start(alone = true)
            }
        }
    }

    /** Sound needs no camera, so it is switched off to save the battery. False means there is no microphone. */
    suspend fun startSoundOnly(): Boolean {
        foreground = true
        _dual.value = false
        camera.close()
        return withContext(Dispatchers.IO) { audio.start() }
    }

    suspend fun stop() {
        foreground = false
        if (_recording.value.active) stopRecording(StopReason.BACKGROUNDED)
        finishCapture()
        motion.stop()
        audio.stop()
        camera.close()
    }

    fun setPreview(surface: Surface?, displayRotation: Int = 0) = render.setPreview(surface, displayRotation)

    fun setLut(lut: CubeLut?) = render.setLut(lut)

    /** [keepOriginal] also saves the picture as the camera made it, when [edit] changes anything. */
    suspend fun takePhoto(
        deviceRotation: Int, dng: Boolean = false, edit: PhotoEdit = PhotoEdit(), keepOriginal: Boolean = false, exposure: ExposureControl? = null,
    ): SavedPhoto {
        if (freeBytes() <= reserveBytes) return SavedPhoto(null, "The storage is full up to the space you keep free")
        camera.jpegQuality = edit.quality
        @Suppress("NAME_SHADOWING")
        val edit = edit.now()
        val photo = camera.takePhoto(deviceRotation, dng, exposure ?: freeze())
        return withContext(Dispatchers.IO) {
            val name = "DECAM_${stamp()}"
            photo.dng?.let { media.save("$name.dng", "image/x-adobe-dng", it) }
            val original = photo.jpeg ?: return@withContext SavedPhoto(null, "The camera returned no picture")
            var warning = photo.dngError?.let { "This camera could not make a DNG: $it" }
            // A photo that cannot be styled is still a photo. Running out of memory is an Error, not an Exception.
            val edited = if (edit.changesNothing) null else runCatching {
                PhotoProcessor.edit(original, edit) { picture ->
                    vision.findText(picture, ExifRotation.read(original)).also { if (it.isEmpty()) warning = "Saved. No writing was found to make clearer." }
                }
            }
                .onFailure { warning = "Saved without its style or shape: ${it.message}" }.getOrNull()
            if (edited != null && keepOriginal) media.save("${name}_original.jpg", "image/jpeg", original)
            val file = edited ?: original
            stillPixels()?.let { budget.onPhoto(file.size.toLong() + if (edited != null && keepOriginal) original.size else 0, it) }
            SavedPhoto(media.save("$name.jpg", "image/jpeg", file), warning)
        }
    }

    /** A shorter exposure for something that moves, when the phone lets the app choose one. */
    private fun freeze(): ExposureControl? {
        val now = camera.controls.value
        return if (_auto.value?.moving != true || now.exposure !is ExposureControl.Auto || now.flash != FlashControl.OFF) null else shorter()
    }

    private fun shorter(): ExposureControl? {
        val c = caps ?: return null
        if (_features.value[Feature.MANUAL_EXPOSURE]?.usable != true) return null
        val t = camera.telemetry.value ?: return null
        val (time, iso) = AutoPilot.freeze(
            t.iso ?: return null, t.exposureNs ?: return null,
            IntBounds(c.isoMin ?: return null, c.isoMax ?: return null), LongBounds(c.exposureNsMin ?: return null, c.exposureNsMax ?: return null), mainsHz,
        ) ?: return null
        return ExposureControl.Exact(time, iso)
    }

    /**
     * The same picture at several brightnesses, darkest first. [stops] is the distance between them.
     * With manual exposure each photo gets its own shutter time. Without it the phone is asked for a
     * brightness and needs a moment to follow.
     */
    suspend fun takeBracket(deviceRotation: Int, frames: Int, stops: Float, dng: Boolean = false, edit: PhotoEdit = PhotoEdit()): List<SavedPhoto> {
        val offsets = (0 until frames).map { (it - frames / 2) * stops }
        val now = camera.telemetry.value
        val ns = now?.exposureNs
        val iso = now?.iso
        if (_features.value[Feature.MANUAL_EXPOSURE]?.usable == true && ns != null && iso != null) {
            val longest = caps?.exposureNsMax ?: ns
            return offsets.map { ev ->
                val wanted = ns * 2.0.pow(ev.toDouble())
                val time = wanted.coerceAtMost(longest.toDouble())
                takePhoto(deviceRotation, dng, edit, exposure = ExposureControl.Exact(time.toLong(), (iso * wanted / time).toInt()))
            }
        }
        val step = caps?.evStepSize?.takeIf { it > 0 && (caps?.evSteps ?: 0) > 0 } ?: return listOf(takePhoto(deviceRotation, dng, edit))
        val before = camera.controls.value
        try {
            return offsets.map { ev ->
                camera.setControls { it.copy(exposure = ExposureControl.Auto((ev / step).roundToInt())) }
                delay(EV_SETTLE_MS)
                takePhoto(deviceRotation, dng, edit)
            }
        } finally {
            camera.setControls { it.copy(exposure = before.exposure) }
        }
    }

    /** Sweeps stop by themselves after [sweepDegrees], spheres once every direction is in the picture. */
    suspend fun startPanorama(kind: PanoramaKind, sweepDegrees: Int = 360, size: String = "auto", edit: PhotoEdit = PhotoEdit()): String? = sessionLock.withLock {
        val problem = _features.value[Feature.PANORAMA]?.takeIf { !it.usable }?.reason
        val lens = panoramaLens()
        if (session != null || problem != null || lens == null) return@withLock problem ?: if (session == null) "The camera is not ready yet" else null
        motion.start()
        @Suppress("NAME_SHADOWING")
        val edit = edit.now()
        val before = camera.controls.value
        // Frames that will be joined must agree on brightness, colour and focus. A short exposure keeps them sharp while turning.
        val exposure = (if (before.exposure is ExposureControl.Auto) shorter() else null) ?: hold(before.exposure)
        camera.setControls { it.copy(exposure = exposure, focus = held(it.focus), whiteBalanceLocked = true) }
        delay(LOCK_SETTLE_MS)
        val capture = try {
            PanoramaCapture(
                render, kind, lens, panoramaPixels(size), java.io.File(app.cacheDir, "panorama"), sweepDegrees.toDouble(),
                orientationAt = { ns -> motion.at(ns + (camera.telemetry.value?.exposureNs ?: 0) / 2) },
                exposureNs = { camera.telemetry.value?.exposureNs ?: 0 },
                onProgress = { _panorama.value = it },
                onMeasured = { scale ->
                    Log.i(TAG, "the lens is ${"%.2f".format(java.util.Locale.US, scale)} times as long as the phone says, ${"%.3f".format(java.util.Locale.US, lens.focalPx * scale / lens.width)} of the width")
                    caps?.let { lensScale[it.id] = (lensScale[it.id] ?: 1.0) * scale }
                },
                onDue = { scope.launch { finishCapture() } },
            )
        } catch (e: Exception) {
            restore(before)
            return@withLock "The panorama did not start: ${e.message}"
        }
        _panorama.value = PanoramaState(kind, lens = lens)
        begin(before) {
            val done = capture.finish()
            Log.i(TAG, "panorama corrections ${capture.corrections}")
            _panorama.value = null
            if (done == null) SavedPhoto(null, "Nothing was captured. Turn slowly and keep the phone level.")
            else savePicture(done.bitmap, edit, if (kind == PanoramaKind.SPHERE) "SPHERE" else "PANO", JpegTags.sphere(done.crop))
        }
        null
    }

    /**
     * Gathers light for [seconds], from a tenth of a second up to 12 hours. Returns a reason when it
     * cannot start. The picture arrives through [saved], also when it is ended early.
     */
    suspend fun startLongExposure(seconds: Double, look: LongExposureLook, ev: Float, deviceRotation: Int, edit: PhotoEdit = PhotoEdit()): String? = sessionLock.withLock {
        if (session != null) return@withLock null
        val running = camera.state.value as? CameraState.Running ?: return@withLock "The camera is not ready yet"
        @Suppress("NAME_SHADOWING")
        val edit = edit.now()
        val size = running.plan.size(StreamRole.VIEWFINDER)!!
        val c = caps ?: return@withLock null
        val now = camera.telemetry.value
        val before = camera.controls.value
        val manual = _features.value[Feature.MANUAL_EXPOSURE]?.usable == true
        val plan = LongExposures.plan(
            (seconds * NANOS_PER_SECOND).toLong(), now?.exposureNs?.takeIf { manual }, now?.iso, c.exposureNsMax,
            if (manual) IntBounds(c.isoMin!!, c.isoMax!!) else null,
        )
        camera.setControls {
            val exposure = if (plan.frameExposureNs != null) ExposureControl.Exact(plan.frameExposureNs!!, plan.iso!!) else hold(it.exposure)
            it.copy(exposure = exposure, focus = held(it.focus), whiteBalanceLocked = true)
        }
        // Frames already on their way still have the old exposure.
        delay(LOCK_SETTLE_MS + (plan.frameExposureNs ?: 0) / 1_000_000 * 2)
        val turned = c.sensorOrientation % 180 != 0
        val exposure = try {
            LongExposure(
                render, if (turned) size.height else size.width, if (turned) size.width else size.height, look, plan,
                exposureNs = { camera.telemetry.value?.exposureNs ?: plan.frameExposureNs ?: 0 },
                onProgress = { _longExposure.value = it },
                onDue = { scope.launch { finishCapture() } },
            )
        } catch (e: Exception) {
            restore(before)
            return@withLock "The exposure did not start: ${e.message}"
        }
        _longExposure.value = LongExposureState(0.0, seconds, 0, 0.0)
        begin(before) {
            val picture = exposure.finish(ev)
            _longExposure.value = null
            if (picture == null) SavedPhoto(null, "No light was gathered")
            // The picture stands upright for a phone held upright. A turned phone is noted in the tag.
            else savePicture(picture, edit, "LONG", JpegTags.orientation(ExifRotation.tag(deviceRotation)))
        }
        null
    }

    /** Ends a panorama or long exposure and keeps what there is. Does nothing when none is running. */
    suspend fun finishCapture() = sessionLock.withLock {
        val s = session ?: return@withLock
        session = null
        withContext(NonCancellable + Dispatchers.Default) {
            val result = runCatching { s.finish() }.getOrElse { SavedPhoto(null, "The picture could not be saved: ${it.message}") }
            restore(s.previous)
            applyLoadPolicy()
            if (result != null) _saved.emit(result)
        }
        s.guard?.cancel()
    }

    private fun begin(before: CameraControls, finish: suspend () -> SavedPhoto?) {
        val s = Session(before, finish)
        session = s
        applyLoadPolicy()
        s.guard = scope.launch {
            while (isActive) {
                delay(2_000)
                val (battery, charging) = battery()
                val reason = RecordingGuard.stopReason(freeBytes(), reserveBytes, battery, charging, thermal, foreground) ?: continue
                Log.i(TAG, "capture ended by $reason")
                scope.launch { finishCapture() } // Not from here: finishing cancels this job.
                return@launch
            }
        }
    }

    private fun restore(before: CameraControls) =
        camera.setControls { it.copy(exposure = before.exposure, focus = before.focus, whiteBalanceLocked = before.whiteBalanceLocked) }

    private fun hold(e: ExposureControl) = if (e is ExposureControl.Auto) e.copy(locked = true) else e

    private fun held(f: FocusControl) = if (f is FocusControl.Manual) f else FocusControl.Held

    private fun savePicture(bitmap: Bitmap, edit: PhotoEdit, kind: String, vararg tags: ByteArray): SavedPhoto = try {
        PhotoProcessor.style(bitmap, edit.style, edit.look)
        SavedPhoto(media.save("DECAM_${kind}_${stamp()}.jpg", "image/jpeg", PhotoProcessor.encode(bitmap, edit.quality, *tags)))
    } finally {
        bitmap.recycle()
    }

    /** What earlier panoramas found out about lenses that are not what the phone says, by camera. */
    private val lensScale = java.util.concurrent.ConcurrentHashMap<String, Double>()

    /** How the frames of the open camera see the world, or null when the phone does not say. */
    internal fun panoramaLens(): Lens? {
        val size = (camera.state.value as? CameraState.Running)?.plan?.size(StreamRole.VIEWFINDER) ?: return null
        val c = caps ?: return null
        val focal = (c.focalLengthMm ?: return null) / (c.sensorWidthMm ?: return null) * size.width * camera.controls.value.zoomRatio * (lensScale[c.id] ?: 1.0)
        // The stitcher gains nothing from more than this, and a sweep has to keep up with the hand.
        val scale = minOf(1.0, 1440.0 / size.width)
        val long = (size.width * scale).toInt()
        val short = (size.height * scale).toInt()
        return if (c.sensorOrientation % 180 != 0) Lens(focal * scale, short, long) else Lens(focal * scale, long, short)
    }

    private fun panoramaPixels(size: String): Long {
        val auto = if (report.totalRamMb < 3_500) 8_400_000L else if (report.totalRamMb < 7_000) 18_900_000L else 33_600_000L
        return when (size) {
            "small" -> 8_400_000L
            "large" -> auto * 2
            else -> auto
        }
    }

    private fun longSize() = if (report.totalRamMb < 3_500) Dim(2048, 1536) else if (report.totalRamMb < 7_000) Dim(2592, 1944) else Dim(3264, 2448)

    private fun stillPixels(): Long? = if (mode == CaptureMode.LONG) longSize().pixels else (camera.state.value as? CameraState.Running)?.plan?.size(StreamRole.STILL_JPEG)?.pixels

    /** About how many more photos fit, or null while the camera is closed. */
    fun photosLeft(quality: Int, dng: Boolean, copies: Int = 1): Long? {
        val pixels = stillPixels() ?: return null
        val raw = if (dng) (camera.state.value as? CameraState.Running)?.plan?.size(StreamRole.RAW) else null
        return budget.photosLeft(freeBytes(), reserveBytes, budget.photoBytes(pixels, quality, raw, copies))
    }

    /** Call when the quality, shape or style changes, because the sizes learned so far no longer apply. */
    fun forgetPhotoSizes() = budget.reset()

    /** Focus and meter where the user tapped, 0..1 from the top left of the upright picture. */
    fun focusAt(x: Float, y: Float, lock: Boolean = false) {
        val c = caps ?: return
        if (session != null) return // Frames that are being joined must keep their focus.
        focusTimer?.cancel()
        if (!lock && camera.follow(x, y)) return
        val (sx, sy) = FrameGeometry.viewToSensor(x, y, c.sensorOrientation, c.facing == Facing.FRONT)
        val point = FocusControl.Point(sx, sy, lock)
        camera.setControls { it.copy(focus = point) }
        val seconds = tapFocusSeconds
        if (!lock && seconds > 0) focusTimer = scope.launch {
            delay(seconds * 1_000L)
            camera.setControls { if (it.focus == point && session == null) it.copy(focus = FocusControl.Continuous) else it }
        }
    }

    /** Automatic focus over the whole picture, or on faces when those are followed. */
    fun focusAuto() {
        focusTimer?.cancel()
        camera.setControls { it.copy(focus = FocusControl.Continuous) }
    }

    /** How long a tapped point holds. 0 keeps it. */
    @Volatile
    var tapFocusSeconds = 5
    private var focusTimer: Job? = null

    /**
     * [deviceRotation] is how the phone is held, as in [takePhoto]. It sets which way up the video plays.
     * A [speed] above 1 makes a time-lapse and below 1 slow motion. Both are silent.
     */
    suspend fun startRecording(spec: VideoSpec, deviceRotation: Int = 0, speed: Double = 1.0) = recordLock.withLock {
        if (_recording.value.active || session != null) return@withLock
        if (freeBytes() <= reserveBytes) {
            _recording.value = RecordingState(error = "The storage is full up to the space you keep free")
            return@withLock
        }
        withContext(Dispatchers.IO) {
            var file: PendingMedia? = null
            try {
                val sound = spec.audio != AudioMode.NONE && speed == 1.0 && audio.start()
                val sensor = caps?.sensorOrientation ?: 90
                // Android mirrors the front camera on its way to the GPU, so both cameras turn the same way here.
                val turn = sensor + deviceRotation
                val upright = spec.copy(orientation = turn % 360)
                val actual = if (sound) upright.copy(audioChannels = audio.channels) else upright.copy(audio = AudioMode.NONE)
                file = media.create("DECAM_${stamp()}.mp4", "video/mp4")
                val r = VideoRecorder(actual, file.stream)
                r.start()
                // The picture arrives upright. The encoder wants it lying down, as the sensor sees it.
                val ramp = if (speed == 1.0) null else SpeedRamp(speed)
                render.setEncoder(r.inputSurface, (360 - sensor) % 360) { ns ->
                    if (ramp == null) r.videoTimeNs(ns) else ramp.map(ns)?.let(r::videoTimeNs)
                }
                if (sound) audio.sink = r::audioSamples
                pending = file
                recorder = r
                _recording.value = RecordingState(active = true)
                // Photo mode lets the frame rate drop in dim light, which would stutter in a recording.
                camera.setControls { it.copy(steadyRate = true) }
                applyLoadPolicy()
                val audioRate = if (actual.audio == AudioMode.NONE) 0 else actual.audioBitrate
                guardJob = scope.launch { guard(r, actual.bitrate.toLong() + audioRate) }
            } catch (e: Exception) {
                render.setEncoder(null)
                audio.sink = null
                file?.discard()
                _recording.value = RecordingState(error = "Recording did not start: ${e.message}")
            }
        }
    }

    /** Records the microphone alone, in the format from the sound settings. */
    suspend fun startSoundRecording() = recordLock.withLock {
        if (_recording.value.active || session != null) return@withLock
        if (freeBytes() <= reserveBytes) {
            _recording.value = RecordingState(error = "The storage is full up to the space you keep free")
            return@withLock
        }
        withContext(Dispatchers.IO) {
            var file: PendingMedia? = null
            try {
                check(audio.start()) { "no microphone, or no permission to use it" }
                val format = audio.config.format
                file = if (format == "m4a") media.create("DECAM_${stamp()}.m4a", "audio/mp4") else media.create("DECAM_${stamp()}.wav", "audio/x-wav")
                val r = SoundRecorder(format, audio.channels, file.stream)
                audio.soundSink = r::sound
                pending = file
                recorder = r
                _recording.value = RecordingState(active = true)
                applyLoadPolicy()
                guardJob = scope.launch { guard(r, SoundRecorder.bitrate(format, audio.channels).toLong()) }
            } catch (e: Exception) {
                audio.soundSink = null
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
            audio.soundSink = null
            val clean = r.stop()
            val kept = r.progress.frames > 0
            val uri = if (kept) file?.publish() else null.also { file?.discard() }
            _recording.value = RecordingState(
                seconds = r.progress.durationUs / 1_000_000,
                lastSaved = uri,
                stoppedBy = reason,
                error = r.failure?.let { "Recording was cut short: ${it.message}" }
                    ?: if (!kept) "Nothing was recorded" else if (!clean) "The end of this recording may be missing" else null,
            )
            camera.setControls { it.copy(steadyRate = _auto.value?.moving == true) }
            applyLoadPolicy()
        }
        guardJob?.cancel()
        guardJob = null
    }

    /** Twice a second: updates the clock and remaining time, and ends the take before the phone does. */
    private suspend fun guard(r: Take, bitrate: Long) {
        val estimator = StorageEstimator(bitrate, reserveBytes)
        val started = SystemClock.elapsedRealtime()
        while (scope.isActive) {
            delay(500)
            val free = freeBytes()
            val p = r.progress
            estimator.onProgress(p.bytes, p.durationUs)
            val (battery, charging) = battery()
            val reason = RecordingGuard.stopReason(free, reserveBytes, battery, charging, thermal, foreground)
            if (reason != null || r.failure != null) {
                scope.launch { stopRecording(reason) } // Not from here: stopping cancels this job.
                return
            }
            if (_recording.value.saving) return
            _recording.value = _recording.value.copy(seconds = p.durationUs / 1_000_000, remainingSeconds = estimator.remainingSeconds(free),
                elapsedSeconds = (SystemClock.elapsedRealtime() - started) / 1000,
            )
        }
    }

    fun remainingSeconds(bitrate: Int): Long = StorageEstimator(bitrate.toLong(), reserveBytes).remainingSeconds(freeBytes())

    private fun applyLoadPolicy() {
        val policy = RecordingGuard.loadPolicy(thermal, _recording.value.active || session != null)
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

    private companion object {
        const val TAG = "DECAM"

        /** Long enough for a phone to show a new exposure compensation in its frames. */
        const val EV_SETTLE_MS = 700L
        const val LOCK_SETTLE_MS = 250L

        /** Four looks a second are enough for light and cost next to nothing. */
        const val AUTO_EVERY_MS = 250L
    }

    suspend fun release() {
        stop()
        audio.release()
        camera.release()
        render.release()
        vision.release()
        scope.cancel()
    }
}
