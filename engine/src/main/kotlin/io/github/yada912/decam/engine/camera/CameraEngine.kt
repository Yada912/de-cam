package io.github.yada912.decam.engine.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.InputConfiguration
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.media.ImageWriter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import io.github.yada912.decam.core.capability.CameraCaps
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.Facing
import io.github.yada912.decam.core.capability.FeatureResolver
import io.github.yada912.decam.core.capability.LensOption
import io.github.yada912.decam.core.capability.SessionPlan
import io.github.yada912.decam.core.capability.SessionRequest
import io.github.yada912.decam.core.capability.StreamPlanner
import io.github.yada912.decam.core.capability.StreamRole
import io.github.yada912.decam.core.capability.ZslMode
import io.github.yada912.decam.core.color.RgbGains
import io.github.yada912.decam.core.color.WhiteBalanceAnchor
import io.github.yada912.decam.core.exposure.SensorExposure
import io.github.yada912.decam.core.frame.FrameRect
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.focus.FaceFollower
import io.github.yada912.decam.core.zsl.FrameQuality
import io.github.yada912.decam.core.zsl.ZslRing
import io.github.yada912.decam.engine.gl.RenderEngine
import io.github.yada912.decam.engine.vision.NativeFrameStats
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

sealed interface CameraState {
    data object Closed : CameraState
    data object Opening : CameraState
    data class Running(val lens: LensOption, val plan: SessionPlan, val openToFirstFrameMs: Long?) : CameraState

    /** [recoverable] errors, such as another app taking the camera, clear by opening again. */
    data class Failed(val message: String, val recoverable: Boolean) : CameraState
}

data class Telemetry(
    val iso: Int?,
    val exposureNs: Long?,
    val frameDurationNs: Long?,
    val focusDiopters: Float?,
    val focused: Boolean?,
    /** A locked point has settled, so focus and brightness stay. */
    val exposureHeld: Boolean,
    val aperture: Float?,
    /** Set in manual mode, with the limits that changed what was asked for. */
    val manual: SensorExposure?,
    /** Automatic exposure and white balance have found their values. */
    val settled: Boolean = true,
)

/** The faces in the picture, 0..1 from the top left of the upright view. */
data class Faces(val boxes: List<FrameRect> = emptyList(), val followed: FrameRect? = null)

class Photo(
    val jpeg: ByteArray?,
    val dng: ByteArray?,
    /** Time between the shutter press and the frame that was used. Negative means before the press. */
    val lagMs: Double?,
    val source: ZslMode,
    /** Degrees clockwise the pixels must turn to stand upright, already written into the EXIF. */
    val rotation: Int,
) {
    /** Why a requested DNG is missing. */
    var dngError: String? = null
        internal set
}

class CaptureException(message: String) : Exception(message)

/**
 * Owns the camera. All camera work happens on one thread, so the callbacks cannot race each other.
 *
 * Every open gets a new generation number, and callbacks from an older one are ignored. Without
 * that, quickly switching lenses lets a late callback tear down the new session.
 */
class CameraEngine(private val context: Context, private val render: RenderEngine) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val thread = HandlerThread("decam-camera", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }

    private var generation = 0
    private var device: CameraDevice? = null
    private var partner: PartnerCamera? = null
    private var session: CameraCaptureSession? = null
    private var applier: ControlApplier? = null
    private var characteristics: CameraCharacteristics? = null
    private var caps: CameraCaps? = null
    private var plan: SessionPlan? = null
    private var lens: LensOption? = null
    private var video = false
    private var viewfinder: Surface? = null
    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var ringReader: ImageReader? = null
    private var reprocessWriter: ImageWriter? = null
    private var ring: ZslRing<Image>? = null
    private val results = object : LinkedHashMap<Long, TotalCaptureResult>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TotalCaptureResult>) = size > 24
    }
    private var openedAtMs = 0L
    private var lastTelemetryMs = 0L
    private var manualExposure: SensorExposure? = null
    private val captureLock = Mutex()

    @Volatile
    private var settled = false

    /** Set while the phone measures a flash, with the time it was asked and whether it has begun. */
    private var measuring: Measuring? = null

    private class Measuring(val done: CompletableDeferred<Unit>, val askedMs: Long, var begun: Boolean = false)

    @Volatile
    var jpegQuality = 95

    private val _state = MutableStateFlow<CameraState>(CameraState.Closed)
    val state: StateFlow<CameraState> = _state.asStateFlow()
    private val _telemetry = MutableStateFlow<Telemetry?>(null)
    val telemetry: StateFlow<Telemetry?> = _telemetry.asStateFlow()
    private val _controls = MutableStateFlow(CameraControls())
    val controls: StateFlow<CameraControls> = _controls.asStateFlow()

    private val _faces = MutableStateFlow(Faces())
    val faces: StateFlow<Faces> = _faces.asStateFlow()
    private val follower = FaceFollower()
    private var facesAtMs = 0L

    /** Lets a test play the phone's face detector. Boxes in the upright view. */
    internal var faceSource: ((CaptureResult) -> List<FrameRect>)? = null

    /** [partner] is a second camera to run along. Both are opened before either is set up, as Android requires. */
    internal fun open(lens: LensOption, caps: CameraCaps, request: SessionRequest, totalRamMb: Long, partner: PartnerCamera? = null) {
        handler.post {
            closeNow()
            this.partner = partner
            val current = ++generation
            openedAtMs = SystemClock.elapsedRealtime()
            this.lens = lens
            this.caps = caps
            video = request.video
            val focus = _controls.value.focus.let { if (it is FocusControl.Point) FocusControl.Continuous else it } // The place means nothing to another lens.
            _controls.value = _controls.value.copy(focus = focus, zoomRatio = if (lens.cameraId == caps.id) lens.zoomRatio else 1f, fps = request.fps.toInt())
            _state.value = CameraState.Opening
            if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                _state.value = CameraState.Failed("Camera permission is missing", recoverable = true)
                return@post
            }
            val plans = StreamPlanner.plans(caps, request, totalRamMb)
            if (plans.isEmpty()) {
                _state.value = CameraState.Failed("This lens has no usable output", recoverable = false)
                return@post
            }
            openDevice(caps, plans, current)
        }
    }

    @SuppressLint("MissingPermission") // Checked in open().
    private fun openDevice(caps: CameraCaps, plans: List<SessionPlan>, current: Int) {
        try {
            val c = manager.getCameraCharacteristics(caps.id)
            characteristics = c
            applier = ControlApplier(c, caps, video)
            manager.openCamera(caps.id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (current != generation) return camera.close()
                    device = camera
                    val second = partner ?: return configure(plans, 0, current)
                    second.open(handler) {
                        if (current == generation) configure(plans, 0, current)
                        if (current == generation) second.start()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (current == generation) fail("Another app took the camera", true)
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (current == generation) fail(errorText(error), error != ERROR_CAMERA_DISABLED)
                }
            }, handler)
        } catch (e: CameraAccessException) {
            fail("Camera did not open: ${e.message}", true)
        } catch (e: IllegalArgumentException) {
            fail("Camera ${caps.id} is gone: ${e.message}", false)
        }
    }

    /** Tries each stream plan until the phone accepts one. */
    private fun configure(plans: List<SessionPlan>, index: Int, current: Int) {
        val camera = device ?: return
        val lensCaps = caps ?: return
        val candidate = plans.getOrNull(index) ?: return fail("The phone refused every stream combination", false)
        releaseStreams()
        val view = candidate.size(StreamRole.VIEWFINDER)!!
        val viewSurface = render.prepareInput(view.width, view.height, lensCaps.sensorOrientation)
        viewfinder = viewSurface
        val outputs = mutableListOf(viewSurface)
        candidate.size(StreamRole.STILL_JPEG)?.let {
            jpegReader = ImageReader.newInstance(it.width, it.height, ImageFormat.JPEG, 2).also { r -> outputs += r.surface }
        }
        candidate.size(StreamRole.RAW)?.let {
            rawReader = ImageReader.newInstance(it.width, it.height, ImageFormat.RAW_SENSOR, 2).also { r -> outputs += r.surface }
        }
        candidate.size(StreamRole.ZSL_RING)?.let { size -> outputs += createRing(size, candidate.zsl).surface }
        val input = if (candidate.zsl == ZslMode.PRIVATE_REPROCESS) {
            candidate.size(StreamRole.ZSL_RING)?.let { InputConfiguration(it.width, it.height, ImageFormat.PRIVATE) }
        } else {
            null
        }

        fun next() = configure(plans, index + 1, current)
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(configured: CameraCaptureSession) {
                if (current != generation) return configured.close()
                session = configured
                plan = candidate
                applier?.stream = view
                runCatching {
                    if (input != null) reprocessWriter = ImageWriter.newInstance(configured.inputSurface!!, 2)
                    startRepeating()
                }.onSuccess {
                    _state.value = CameraState.Running(lens!!, candidate, null)
                }.onFailure {
                    if (current == generation) next()
                }
            }

            override fun onConfigureFailed(configured: CameraCaptureSession) {
                if (current == generation) next()
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                val configs = outputs.map { surface ->
                    OutputConfiguration(surface).apply {
                        // Otherwise Android 13+ may shift viewfinder times away from the sensor's clock.
                        if (Build.VERSION.SDK_INT >= 33) timestampBase = OutputConfiguration.TIMESTAMP_BASE_SENSOR
                    }
                }
                val config = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, configs, executor, callback)
                input?.let { config.inputConfiguration = it }
                if (Build.VERSION.SDK_INT >= 29) {
                    // Not every phone implements this question, and "I don't know" is not "no".
                    val supported = runCatching { camera.isSessionConfigurationSupported(config) }.getOrDefault(true)
                    if (!supported) return next()
                }
                camera.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                if (input != null) camera.createReprocessableCaptureSession(input, outputs, callback, handler)
                else camera.createCaptureSession(outputs, callback, handler)
            }
        } catch (e: CameraAccessException) {
            fail("Camera session failed: ${e.message}", true)
        } catch (_: IllegalArgumentException) {
            next()
        } catch (_: IllegalStateException) {
            if (current == generation) fail("Camera closed while starting", true)
        }
    }

    private fun createRing(size: Dim, mode: ZslMode): ImageReader {
        val format = if (mode == ZslMode.PRIVATE_REPROCESS) ImageFormat.PRIVATE else ImageFormat.YUV_420_888
        // Two spare: one being written by the camera and one being turned into a photo.
        val reader = ImageReader.newInstance(size.width, size.height, format, FeatureResolver.ZSL_FRAMES + 2)
        val buffer = ZslRing<Image>(FeatureResolver.ZSL_FRAMES) { it.close() }
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireNextImage() }.getOrNull()
            if (image != null) buffer.offerFrame(image.timestamp, image)
        }, handler)
        ringReader = reader
        ring = buffer
        return reader
    }

    fun setControls(transform: (CameraControls) -> CameraControls) {
        handler.post {
            val before = _controls.value
            val after = transform(before)
            _controls.value = after
            if (after.focus != before.focus || after.followFaces != before.followFaces) {
                applier?.pointSettled = false
                forgetFaces()
            }
            if (session == null) return@post
            tolerant {
                val point = after.focus as? FocusControl.Point
                // A lens held at a point does not let go by itself on every phone.
                if (point == null && before.focus is FocusControl.Point) releaseFocus()
                startRepeating()
                if (point != null && point != before.focus) triggerFocus()
            }
        }
    }

    private fun repeatingBuilder(): CaptureRequest.Builder {
        val camera = device ?: throw IllegalStateException("Closed")
        val template = when {
            plan?.zsl == ZslMode.PRIVATE_REPROCESS -> CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG
            video -> CameraDevice.TEMPLATE_RECORD
            else -> CameraDevice.TEMPLATE_PREVIEW
        }
        val builder = camera.createCaptureRequest(template)
        builder.addTarget(viewfinder!!)
        ringReader?.let { builder.addTarget(it.surface) }
        manualExposure = applier!!.apply(builder, _controls.value)
        return builder
    }

    private fun startRepeating() {
        session?.setRepeatingRequest(repeatingBuilder().build(), repeatingCallback, handler)
    }

    /** Stays with the face at this place in the upright view. False when there is none. */
    fun follow(x: Float, y: Float): Boolean {
        val shown = _faces.value
        val face = shown.boxes.firstOrNull { x in it.left..it.left + it.width && y in it.top..it.top + it.height } ?: return false
        _faces.value = shown.copy(followed = face)
        handler.post { follower.choose(face, SystemClock.elapsedRealtime()) }
        return true
    }

    private fun forgetFaces() {
        follower.reset()
        applier?.face = null
        _faces.value = Faces()
    }

    private fun watchFaces(result: CaptureResult, nowMs: Long) {
        val a = applier ?: return
        if (!a.follows(_controls.value)) return
        // Focus does not gain from more than 15 looks a second, whatever the frame rate.
        if (nowMs - facesAtMs < 60) return
        facesAtMs = nowMs
        val c = caps ?: return
        val front = c.facing == Facing.FRONT
        val boxes = faceSource?.invoke(result)
            ?: a.faces(result, _controls.value.zoomRatio).map { FrameGeometry.sensorToView(it, c.sensorOrientation, front) }
        val steer = follower.update(boxes, nowMs)
        val shown = Faces(boxes, follower.target)
        if (shown != _faces.value) _faces.value = shown
        if (!steer) return
        applier?.face = follower.region?.let { r ->
            val (x, y) = FrameGeometry.viewToSensor(r.left + r.width / 2, r.top + r.height / 2, c.sensorOrientation, front)
            val turned = c.sensorOrientation % 180 != 0
            val w = if (turned) r.height else r.width
            val h = if (turned) r.width else r.height
            FrameRect(x - w / 2, y - h / 2, w, h)
        }
        tolerant { startRepeating() }
    }

    /** Holds the brightness of a locked point, but only once focus and exposure are done with it. */
    private fun settlePoint(result: CaptureResult) {
        val a = applier ?: return
        if (a.pointSettled || (_controls.value.focus as? FocusControl.Point)?.locked != true) return
        val af = result.get(CaptureResult.CONTROL_AF_STATE)
        val ae = result.get(CaptureResult.CONTROL_AE_STATE)
        val focused = af == null || af == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED || af == CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED ||
            caps?.minFocusDiopters == 0f
        val lit = ae == null || ae == CameraMetadata.CONTROL_AE_STATE_CONVERGED || ae == CameraMetadata.CONTROL_AE_STATE_FLASH_REQUIRED
        if (!focused || !lit) return
        a.pointSettled = true
        tolerant { startRepeating() }
    }

    private fun releaseFocus() {
        val builder = repeatingBuilder()
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
        session?.capture(builder.build(), null, handler)
    }

    private fun triggerFocus() {
        val builder = repeatingBuilder()
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
        session?.capture(builder.build(), null, handler)
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
        session?.capture(builder.build(), repeatingCallback, handler)
    }

    private val repeatingCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (s !== session) return
            val timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
            val focused = focusState(result)
            ring?.let {
                results[timestamp] = result
                it.offerQuality(
                    FrameQuality(
                        timestampNs = timestamp,
                        exposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0,
                        focused = focused,
                        lensMoving = result.get(CaptureResult.LENS_STATE)?.let { l -> l == CameraMetadata.LENS_STATE_MOVING },
                        exposureSettled = isSettled(result),
                    ),
                )
            }
            val now = SystemClock.elapsedRealtime()
            val running = _state.value
            if (running is CameraState.Running && running.openToFirstFrameMs == null) {
                _state.value = running.copy(openToFirstFrameMs = now - openedAtMs)
            }
            settled = isSettled(result)
            watchFlash(result, now)
            learnWhiteBalance(result)
            watchFaces(result, now)
            settlePoint(result)
            if (now - lastTelemetryMs >= 100) {
                lastTelemetryMs = now
                _telemetry.value = Telemetry(
                    // Some phones brighten the picture once more after the sensor. Leaving that out made brackets too dark.
                    iso = result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { it * (result.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST) ?: 100) / 100 },
                    exposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                    frameDurationNs = result.get(CaptureResult.SENSOR_FRAME_DURATION),
                    focusDiopters = result.get(CaptureResult.LENS_FOCUS_DISTANCE),
                    focused = focused,
                    exposureHeld = applier?.pointSettled == true,
                    aperture = result.get(CaptureResult.LENS_APERTURE),
                    manual = manualExposure,
                    settled = settled,
                )
            }
        }
    }

    /** A phone that reports nothing cannot be waited for. */
    private fun isSettled(result: CaptureResult): Boolean {
        val ae = result.get(CaptureResult.CONTROL_AE_STATE)
        return ae != CameraMetadata.CONTROL_AE_STATE_SEARCHING && ae != CameraMetadata.CONTROL_AE_STATE_PRECAPTURE &&
            result.get(CaptureResult.CONTROL_AWB_STATE) != CameraMetadata.CONTROL_AWB_STATE_SEARCHING
    }

    /**
     * Lets the phone fire its measuring flash and work out how strong the real one must be. Without this the
     * photo has the brightness of the room before the flash, so it comes out far too bright or too dark.
     */
    private suspend fun measureFlash() {
        val done = CompletableDeferred<Unit>()
        handler.post {
            tolerant {
                measuring = Measuring(done, SystemClock.elapsedRealtime())
                val builder = repeatingBuilder()
                builder.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START)
                session?.capture(builder.build(), repeatingCallback, handler)
            }
        }
        withTimeoutOrNull(FLASH_MEASURE_MS) { done.await() }
        handler.post { measuring = null }
    }

    private fun watchFlash(result: CaptureResult, nowMs: Long) {
        val m = measuring ?: return
        val ae = result.get(CaptureResult.CONTROL_AE_STATE)
        if (ae == CameraMetadata.CONTROL_AE_STATE_PRECAPTURE) m.begun = true
        // Fast phones can be done before any frame says that they began.
        else if ((m.begun || nowMs - m.askedMs > 700) && ae != CameraMetadata.CONTROL_AE_STATE_SEARCHING) m.done.complete(Unit)
    }

    private fun focusState(result: CaptureResult): Boolean? = when (result.get(CaptureResult.CONTROL_AF_STATE)) {
        CameraMetadata.CONTROL_AF_STATE_PASSIVE_FOCUSED, CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED -> true
        CameraMetadata.CONTROL_AF_STATE_PASSIVE_SCAN, CameraMetadata.CONTROL_AF_STATE_ACTIVE_SCAN,
        CameraMetadata.CONTROL_AF_STATE_PASSIVE_UNFOCUSED, CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
        -> false
        else -> null // Fixed focus or manual focus: there is nothing to report.
    }

    /** Remembers what auto white balance chose, so switching to Kelvin starts from a known point. */
    private fun learnWhiteBalance(result: CaptureResult) {
        if (_controls.value.whiteBalance != WhiteBalanceControl.Auto) return
        if (result.get(CaptureResult.CONTROL_AWB_STATE) != CameraMetadata.CONTROL_AWB_STATE_CONVERGED) return
        val gains = result.get(CaptureResult.COLOR_CORRECTION_GAINS) ?: return
        applier?.lastTransform = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM) ?: return
        val rgb = RgbGains(gains.red.toDouble(), (gains.greenEven + gains.greenOdd) / 2.0, gains.blue.toDouble())
        val kelvin = io.github.yada912.decam.core.color.WhiteBalance.estimateKelvin(rgb)
        applier?.anchor = WhiteBalanceAnchor(kelvin, rgb)
    }

    /** Sharpness measured on the scanner's image, matched to buffered frames by time. */
    fun reportSharpness(timestampNs: Long, value: Double) {
        ring?.offerSharpness(timestampNs, value)
    }

    /**
     * Takes a photo. Uses a frame from before the press when one is good enough, otherwise captures
     * a new one. [deviceRotation] is 0, 90, 180 or 270, clockwise from the phone's natural position.
     * [exposure] replaces the current exposure for this photo only.
     */
    suspend fun takePhoto(deviceRotation: Int, wantDng: Boolean = false, exposure: ExposureControl? = null): Photo {
        // SENSOR_TIMESTAMP uses one of two clocks. Both are read now, before any waiting.
        val pressedBoot = SystemClock.elapsedRealtimeNanos()
        val pressedMono = System.nanoTime()
        return captureLock.withLock {
            val now = _controls.value
            val auto = exposure == null && now.exposure is ExposureControl.Auto
            // Straight after opening or a quick turn, the phone still looks for brightness and colour.
            if (auto) withTimeoutOrNull(SETTLE_MS) { while (!settled) delay(20) }
            if (auto && caps?.hasFlash == true && (now.flash == FlashControl.ON || now.flash == FlashControl.AUTO)) measureFlash()
            val done = CompletableDeferred<Photo>()
            val wanted = _controls.value.let { if (exposure == null) it else it.copy(exposure = exposure) }
            val sensor = applier?.manual(wanted, still = true)
            // The viewfinder cannot hold an exposure longer than a frame, so no buffered frame has it.
            val longer = sensor != null && sensor.exposureNs > (applier?.manual(wanted, still = false)?.takeIf { wanted.exposure is ExposureControl.Manual }?.exposureNs ?: 0)
            handler.post {
                val pressed = if (sensorUsesBootClock()) pressedBoot else pressedMono
                try {
                    val flashNeeded = _controls.value.flash == FlashControl.ON || _controls.value.flash == FlashControl.AUTO
                    // A buffered frame never saw the flash, and RAW is not buffered.
                    val buffered = if (flashNeeded || wantDng || exposure != null || longer) null else ring?.take(pressed)
                    if (buffered != null) fromRing(buffered.first, buffered.second, pressed, deviceRotation, done)
                    else captureNew(pressed, deviceRotation, wantDng, done, wanted)
                } catch (e: Exception) {
                    done.completeExceptionally(CaptureException("Capture failed: ${e.message}"))
                }
            }
            try {
                withTimeout(CAPTURE_TIMEOUT_MS + (sensor?.exposureNs ?: 0) / 1_000_000 * 3) { done.await() }
            } catch (_: TimeoutCancellationException) {
                throw CaptureException("The camera did not deliver the photo in time")
            }
        }
    }

    private fun sensorUsesBootClock() = characteristics?.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
        CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME

    private fun fromRing(image: Image, quality: FrameQuality, pressed: Long, deviceRotation: Int, done: CompletableDeferred<Photo>) {
        val lag = (quality.timestampNs - pressed) / 1e6
        val rotation = jpegRotation(deviceRotation)
        if (plan?.zsl == ZslMode.YUV_RING) {
            encodeExecutor.execute {
                val jpeg = image.use { runCatching { compress(it) } }
                jpeg.fold(
                    { done.complete(Photo(ExifRotation.apply(it, rotation), null, lag, ZslMode.YUV_RING, rotation)) },
                    { done.completeExceptionally(CaptureException("JPEG failed: ${it.message}")) },
                )
            }
            return
        }
        val writer = reprocessWriter
        val result = results[image.timestamp]
        val target = jpegReader
        if (writer == null || result == null || target == null) {
            image.close()
            captureNew(pressed, deviceRotation, false, done, _controls.value)
            return
        }
        expectJpeg(target, null, done) { bytes, _ -> Photo(bytes, null, lag, ZslMode.PRIVATE_REPROCESS, rotation) }
        // Queueing hands the buffer to the camera. The image must not be closed after this.
        writer.queueInputImage(image)
        val builder = device!!.createReprocessCaptureRequest(result)
        builder.addTarget(target.surface)
        builder.set(CaptureRequest.JPEG_ORIENTATION, rotation)
        builder.set(CaptureRequest.JPEG_QUALITY, jpegQuality.toByte())
        session!!.capture(builder.build(), failureCallback(done), handler)
    }

    private fun captureNew(pressed: Long, deviceRotation: Int, wantDng: Boolean, done: CompletableDeferred<Photo>, controls: CameraControls) {
        val target = jpegReader ?: throw CaptureException("Photos are not available in this mode")
        val raw = rawReader.takeIf { wantDng }
        val rotation = jpegRotation(deviceRotation)
        val mode = if (plan?.zsl == ZslMode.HAL_MANAGED) ZslMode.HAL_MANAGED else ZslMode.FAST_CAPTURE
        expectJpeg(target, raw, done) { bytes, result ->
            val time = result?.first?.get(CaptureResult.SENSOR_TIMESTAMP)
            Photo(bytes, result?.second, time?.let { (it - pressed) / 1e6 }, mode, rotation)
        }
        val builder = device!!.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
        builder.addTarget(target.surface)
        raw?.let { builder.addTarget(it.surface) }
        val manual = applier!!.apply(builder, controls, still = true)
        if (mode == ZslMode.HAL_MANAGED && manual == null) builder.set(CaptureRequest.CONTROL_ENABLE_ZSL, true)
        builder.set(CaptureRequest.JPEG_ORIENTATION, rotation)
        builder.set(CaptureRequest.JPEG_QUALITY, jpegQuality.toByte())
        session!!.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                pendingResult?.invoke(result)
            }

            override fun onCaptureFailed(s: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                done.completeExceptionally(CaptureException("The camera dropped the photo"))
            }
        }, handler)
    }

    private var pendingResult: ((TotalCaptureResult) -> Unit)? = null

    /** Waits for every part of one photo. JPEG, RAW and metadata arrive in no fixed order. */
    private fun expectJpeg(
        jpeg: ImageReader,
        raw: ImageReader?,
        done: CompletableDeferred<Photo>,
        build: (ByteArray, Pair<TotalCaptureResult, ByteArray?>?) -> Photo,
    ) {
        var bytes: ByteArray? = null
        var rawImage: Image? = null
        var meta: TotalCaptureResult? = null
        val needsMeta = raw != null
        val c = characteristics!!
        fun finish() {
            val j = bytes ?: return
            if (needsMeta && (meta == null || rawImage == null)) return
            pendingResult = null
            val m = meta
            val r = rawImage
            if (r == null || m == null) {
                done.complete(build(j, m?.let { it to null }))
                return
            }
            encodeExecutor.execute {
                val dng = r.use { image ->
                    runCatching {
                        DngCreator(c, m).use { creator ->
                            creator.setOrientation(ExifRotation.tag(m.get(CaptureResult.JPEG_ORIENTATION) ?: 0))
                            ByteArrayOutputStream(image.width * image.height * 2 + 65_536).also { creator.writeImage(it, image) }.toByteArray()
                        }
                    }
                }
                // The JPEG is good, so a failed DNG must not lose the photo, and must not be silent either.
                val photo = build(j, m to dng.getOrNull())
                photo.dngError = dng.exceptionOrNull()?.toString()
                done.complete(photo)
            }
        }
        // A photo that timed out may have left an image behind. It must not become this one.
        while (true) runCatching { jpeg.acquireNextImage() }.getOrNull()?.close() ?: break
        jpeg.setOnImageAvailableListener({ reader ->
            reader.acquireNextImage()?.use { image ->
                val buffer = image.planes[0].buffer
                bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
            }
            finish()
        }, handler)
        raw?.setOnImageAvailableListener({ reader ->
            rawImage?.close()
            rawImage = reader.acquireNextImage()
            finish()
        }, handler)
        pendingResult = {
            meta = it
            finish()
        }
    }

    private fun failureCallback(done: CompletableDeferred<Photo>) = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureFailed(s: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
            done.completeExceptionally(CaptureException("The camera could not finish the buffered frame"))
        }
    }

    private fun compress(image: Image): ByteArray {
        val (y, u, v) = image.planes
        val nv21 = ByteArray(image.width * image.height * 3 / 2)
        check(
            NativeFrameStats.yuvToNv21(y.buffer, y.rowStride, u.buffer, v.buffer, u.rowStride, u.pixelStride, image.width, image.height, nv21),
        ) { "Unexpected YUV layout" }
        val out = ByteArrayOutputStream(image.width * image.height / 3)
        YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            .compressToJpeg(Rect(0, 0, image.width, image.height), jpegQuality, out)
        return out.toByteArray()
    }

    private fun jpegRotation(deviceRotation: Int): Int {
        val lensCaps = caps ?: return 0
        val front = lensCaps.facing == Facing.FRONT
        return if (front) (lensCaps.sensorOrientation - deviceRotation + 360) % 360 else (lensCaps.sensorOrientation + deviceRotation) % 360
    }

    fun close() {
        handler.post {
            generation++
            closeNow()
            _state.value = CameraState.Closed
        }
    }

    fun release() {
        close()
        handler.post { encodeExecutor.shutdown() }
        thread.quitSafely()
        thread.join(3_000)
    }

    private fun closeNow() {
        partner?.close()
        partner = null
        runCatching { session?.close() }
        session = null
        // Closing the device waits for its last buffers, so the readers must outlive it.
        runCatching { device?.close() }
        device = null
        releaseStreams()
        plan = null
        _telemetry.value = null
        settled = false
        measuring = null
        forgetFaces()
    }

    private fun releaseStreams() {
        ring?.close()
        ring = null
        results.clear()
        pendingResult = null
        runCatching { reprocessWriter?.close() }
        reprocessWriter = null
        listOf(jpegReader, rawReader, ringReader).forEach { it?.close() }
        jpegReader = null
        rawReader = null
        ringReader = null
    }

    private fun fail(message: String, recoverable: Boolean) {
        generation++
        closeNow()
        _state.value = CameraState.Failed(message, recoverable)
    }

    /** The session can die between any two calls. That arrives as a callback too, so it is safe to ignore here. */
    private inline fun tolerant(block: () -> Unit) {
        try {
            block()
        } catch (_: CameraAccessException) {
        } catch (_: IllegalStateException) {
        }
    }

    private fun errorText(code: Int) = when (code) {
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE -> "Another app is using the camera"
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> "Too many cameras are open"
        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "The camera is blocked by a device policy"
        CameraDevice.StateCallback.ERROR_CAMERA_DEVICE -> "The camera hit a fault"
        else -> "The camera service stopped"
    }

    private val encodeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "decam-encode") }

    private companion object {
        const val CAPTURE_TIMEOUT_MS = 6_000L
        const val SETTLE_MS = 500L
        const val FLASH_MEASURE_MS = 2_500L
    }
}
