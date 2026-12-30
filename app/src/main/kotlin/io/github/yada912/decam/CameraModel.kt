package io.github.yada912.decam

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.yada912.decam.config.HudConfigRepository
import io.github.yada912.decam.core.audio.SoundConfig
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.Facing
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.capability.FeatureState
import io.github.yada912.decam.core.capability.LensOption
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.color.FlatCurve
import io.github.yada912.decam.core.config.CaptureConfig
import io.github.yada912.decam.core.config.HudConfigCodec
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorLayout
import io.github.yada912.decam.core.monitor.MonitorScreen
import io.github.yada912.decam.core.pano.PanoramaKind
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.core.style.PhotoStyle
import io.github.yada912.decam.engine.CaptureMode
import io.github.yada912.decam.engine.DeCamSystem
import io.github.yada912.decam.engine.camera.CameraControls
import io.github.yada912.decam.engine.camera.ExposureControl
import io.github.yada912.decam.engine.camera.FocusControl
import io.github.yada912.decam.engine.camera.WhiteBalanceControl
import io.github.yada912.decam.engine.capture.PhotoEdit
import io.github.yada912.decam.engine.gl.PictureView
import io.github.yada912.decam.engine.gl.RenderSettings
import io.github.yada912.decam.engine.record.AudioMode
import io.github.yada912.decam.engine.record.SoundRecorder
import io.github.yada912.decam.engine.record.VideoSpec
import io.github.yada912.decam.ui.Hud
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import io.github.yada912.decam.engine.library.Copies
import io.github.yada912.decam.engine.library.CopySettings
import io.github.yada912.decam.engine.record.MediaStoreOutput
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [needs] is checked before switching, so a mode the phone cannot do says why instead of failing. */
enum class Tab(val id: String, val label: String, val mode: CaptureMode, val needs: Feature? = null) {
    PHOTO("photo", "PHOTO", CaptureMode.PHOTO),
    VIDEO("video", "VIDEO", CaptureMode.VIDEO),
    SCAN("scan", "SCAN", CaptureMode.PHOTO),
    AUDIO("audio", "AUDIO", CaptureMode.VIDEO),
    DUAL("dual", "DUAL", CaptureMode.DUAL, Feature.DUAL_CAMERA),
    PANO("pano", "PANO", CaptureMode.PHOTO, Feature.PANORAMA),
    SPHERE("sphere", "360", CaptureMode.PHOTO, Feature.PANORAMA),
    LONG("long", "LONG", CaptureMode.LONG, Feature.LONG_EXPOSURE),
    LAPSE("lapse", "LAPSE", CaptureMode.VIDEO),
    SLOMO("slomo", "SLO-MO", CaptureMode.VIDEO, Feature.SLOW_MOTION),
    ;

    /** Video fills a 9:16 screen. Photos are 3:4. */
    val tall get() = mode == CaptureMode.VIDEO || mode == CaptureMode.DUAL
    val aspect get() = if (tall) 9f / 16 else 3f / 4
}

/** Part of the viewfinder that bars cover, as a share of its height. Small screens keep out of it. */
data class Covered(val top: Float = 0f, val bottom: Float = 0f)

/** UI state and the few rules that join screens to the engine. All camera work lives in [DeCamSystem]. */
class CameraModel(app: Application) : AndroidViewModel(app) {
    val system = DeCamSystem(app)
    val config = HudConfigRepository(app)

    var pro by mutableStateOf(config.config.value.behavior.startupMode == "pro")
        private set
    var tab by mutableStateOf(Tab.PHOTO)
        private set
    var chrome by mutableStateOf(true)
    var message by mutableStateOf<String?>(null)
    var lastSaved by mutableStateOf<Uri?>(null)
        private set

    /** A photo that was just taken and should open in the editor. */
    var fresh by mutableStateOf<Uri?>(null)

    /** The open ruler or panel, by control name. */
    var panel by mutableStateOf<String?>(null)
        private set

    var peaking by mutableStateOf(false)
        private set
    var zebra by mutableStateOf(false)
        private set
    /** False colour, clipping and the focus map each replace the picture, so only one can be on. */
    var view by mutableStateOf(PictureView.NORMAL)
        private set
    var screensOn by mutableStateOf(true)
        private set
    var expanded by mutableStateOf<MonitorKind?>(null)
        private set
    var levelOn by mutableStateOf(false)
        private set
    var bracketOn by mutableStateOf(false)
        private set
    var style by mutableStateOf(config.config.value.style.current)
        private set
    var countdown by mutableStateOf<Int?>(null)
        private set
    var covered by mutableStateOf(Covered())
        private set
    private var aim = 0.5f to 0.5f
    var guidesOn by mutableStateOf(false)
        private set
    var gridOn by mutableStateOf(false)
        private set
    var lutName by mutableStateOf<String?>(null)
        private set
    var bakeLut by mutableStateOf(false)
        private set
    var size by mutableStateOf(Dim(1920, 1080))
        private set
    var codec by mutableStateOf(if (hasEncoder(VideoCodec.HEVC)) VideoCodec.HEVC else VideoCodec.H264)
        private set
    var fps by mutableStateOf(30)
        private set
    /** How the sound of a video is stored. */
    var videoSound by mutableStateOf(AudioMode.AAC)
    var sound by mutableStateOf(config.config.value.audio)
        private set

    /** The second camera has the large place. */
    var swapped by mutableStateOf(false)
        private set

    var deviceRotation = 0
    private var visible = false
    private var stopping: Job? = null

    init {
        viewModelScope.launch {
            var before = config.config.value
            config.config.collect {
                system.productLookup = it.behavior.productLookup
                MediaStoreOutput.album = it.storage.album
                Copies.get(getApplication()).configure(it.storage.run { CopySettings(copyFolder, drive, driveWifiOnly, copyVideos) })
                system.reserveBytes = it.storage.reserveMb * 1024L * 1024
                system.tapFocusSeconds = it.focus.tapSeconds
                if (system.camera.controls.value.followFaces != it.focus.faces) system.camera.setControls { c -> c.copy(followFaces = it.focus.faces) }
                if (before.capture.jpegQuality != it.capture.jpegQuality || before.capture.aspect != it.capture.aspect || before.style != it.style) system.forgetPhotoSizes()
                before = it
                system.mainsHz = it.behavior.mainsHz
                applyAuto()
                style = it.style.current
                sound = it.audio
                system.audio.mainsHz = it.behavior.mainsHz
                system.audio.configure(it.audio, system.recording.value.active)
                applyScanning()
                render()
            }
        }
        viewModelScope.launch {
            system.saved.collect {
                it.uri?.let { uri -> lastSaved = uri }
                message = it.warning ?: "Saved"
            }
        }
        viewModelScope.launch {
            system.recording.collect { r ->
                r.lastSaved?.let { lastSaved = it }
                r.error?.let { message = it }
                r.stoppedBy?.let { message = "Recording ended and was saved: ${it.name.lowercase().replace('_', ' ')}" }
            }
        }
    }

    fun edited(uri: Uri) {
        lastSaved = uri
    }

    /** A photo from an earlier day, for the button beside the shutter. */
    fun found(uri: Uri) {
        if (lastSaved == null) lastSaved = uri
    }

    fun start() {
        visible = true
        viewModelScope.launch {
            // Stopping finishes a video file first. Starting before that would be undone by it.
            stopping?.join()
            if (visible) openCamera()
        }
    }

    fun stop() {
        visible = false
        timer?.cancel()
        stopping = viewModelScope.launch { system.stop() }
    }

    private fun openCamera(lens: LensOption? = null) {
        applyMotion()
        if (tab == Tab.AUDIO) {
            viewModelScope.launch { if (!system.startSoundOnly()) message = "There is no microphone, or de-cam may not use it" }
            return
        }
        val (mode, size, fps) = session(tab)
        system.start(lens, mode, size, fps)
        applySound()
    }

    /** The microphone is only open while something shows or records it. */
    private fun applySound() {
        if (pro || tab == Tab.AUDIO || panel == "audio") viewModelScope.launch(Dispatchers.IO) { system.audio.start() }
        else if (!busy) viewModelScope.launch(Dispatchers.IO) { system.audio.stop() }
    }

    private fun session(tab: Tab) = Triple(
        tab.mode, if (tab == Tab.SLOMO) Dim(1920, 1080) else size,
        when (tab) {
            Tab.VIDEO -> fps
            Tab.SLOMO -> 60
            else -> 30
        },
    )

    val busy get() = system.recording.value.active || system.panorama.value != null || system.longExposure.value != null || countdown != null

    fun select(tab: Tab) {
        if (busy || tab == this.tab) return
        val state = tab.needs?.let(::state)
        if (state?.usable == false) {
            message = state.reason
            return
        }
        state?.reason?.let { message = it }
        val reopen = session(tab) != session(this.tab) || tab == Tab.AUDIO || this.tab == Tab.AUDIO
        this.tab = tab
        panel = null
        applyScanning()
        applyAuto()
        applyMotion()
        render()
        if (reopen) openCamera()
    }

    /** What the other of Snap and Pro was set to. */
    private var parked = CameraControls()

    /**
     * Only settings change, so the picture never blinks. Exposure, colour and focus set by hand in Pro stay
     * in Pro. Snap has no buttons to undo them, so there they would look like a bad automatic mode.
     */
    fun togglePro() {
        pro = !pro
        panel = null
        val now = system.camera.controls.value
        val next = parked
        parked = now
        system.camera.setControls { it.copy(exposure = next.exposure, whiteBalance = next.whiteBalance, focus = next.focus, flatProfile = next.flatProfile) }
        applyAuto()
        applySound()
        render()
    }

    fun select(lens: LensOption) {
        if (busy && lens.cameraId != system.lens.value?.cameraId) message = "This lens is a separate camera. Stop recording to change to it."
        else if (!busy || system.recording.value.active) openCamera(lens)
    }

    fun flip() {
        if (tab == Tab.DUAL) {
            // Both cameras are running already, so this also works during a recording.
            swapped = !swapped
            render()
            return
        }
        if (busy || tab == Tab.AUDIO) return
        val other = if (system.caps?.facing == Facing.FRONT) Facing.BACK else Facing.FRONT
        val lens = system.lenses(other).let { all -> all.firstOrNull { it.zoomRatio == 1f } ?: all.firstOrNull() }
        if (lens == null) message = "This phone has no other camera" else openCamera(lens)
    }

    fun format(size: Dim, codec: VideoCodec) {
        if (busy) return
        val reopen = size != this.size && tab.mode == CaptureMode.VIDEO && tab != Tab.AUDIO
        this.size = size
        this.codec = codec
        if (reopen) openCamera()
    }

    fun frameRate(value: Int) {
        if (busy || value == fps) return
        // Up to 30 is a request setting. Above it the camera may need another stream size.
        val reopen = tab == Tab.VIDEO && maxOf(value, fps) > 30
        fps = value
        if (reopen) openCamera() else system.camera.setControls { it.copy(fps = value) }
    }

    fun state(feature: Feature): FeatureState = system.features.value[feature] ?: FeatureState.unavailable("The camera is not open yet")

    fun openPanel(name: String, feature: Feature? = null) {
        val state = feature?.let(::state)
        if (state?.usable == false) {
            message = state.reason
            return
        }
        state?.reason?.let { message = it }
        panel = if (panel == name) null else name
    }

    fun toggle(name: String) {
        when (name) {
            "peaking" -> peaking = !peaking
            "zebra" -> zebra = !zebra
            "false_color" -> view = if (view == PictureView.FALSE_COLOR) PictureView.NORMAL else PictureView.FALSE_COLOR
            "clipping" -> view = if (view == PictureView.CLIPPING) PictureView.NORMAL else PictureView.CLIPPING
            "focus_map" -> view = if (view == PictureView.FOCUS_MAP) PictureView.NORMAL else PictureView.FOCUS_MAP
            "bracket" -> bracketOn = !bracketOn
            "level" -> state(Feature.LEVEL).let { if (it.usable) levelOn = !levelOn else message = it.reason }
            "auto" -> toggleAuto()
            "clear_text" -> capture { it.copy(clearText = !it.clearText) }
            "crosshair" -> config.update { it.copy(monitoring = it.monitoring.copy(crosshair = !it.monitoring.crosshair)) }
            "timer" -> capture { it.copy(timerSeconds = TIMERS[(TIMERS.indexOf(it.timerSeconds) + 1) % TIMERS.size]) }
            "aspect" -> capture { it.copy(aspect = ASPECTS[(ASPECTS.indexOf(it.aspect) + 1) % ASPECTS.size]) }
            "guides" -> guidesOn = !guidesOn
            "grid" -> gridOn = !gridOn
        }
        applyMotion()
        render()
    }

    val autoOn get() = config.config.value.auto.let { if (pro) it.inPro else it.enabled }

    private fun applyAuto() {
        system.autoMode = autoOn && tab != Tab.AUDIO
    }

    /** Switching it on in Pro also takes back what was set by hand, or there would be nothing left to do. */
    private fun toggleAuto() {
        val on = !autoOn
        if (on && pro) system.camera.setControls { it.copy(exposure = ExposureControl.Auto(), whiteBalance = WhiteBalanceControl.Auto, focus = FocusControl.Continuous) }
        config.update { it.copy(auto = if (pro) it.auto.copy(inPro = on) else it.auto.copy(enabled = on)) }
    }

    fun capture(change: (CaptureConfig) -> CaptureConfig) = config.update { it.copy(capture = change(it.capture)) }

    /** Shows a look at once. Saved to the settings when the finger lifts, so a drag is one file write. */
    fun style(value: PhotoStyle, keep: Boolean) {
        style = value
        if (keep) config.update { it.copy(style = it.style.copy(current = value)) } else render()
    }

    fun saveStyle() {
        val saved = config.config.value.style.saved
        val name = "Mine ${(1..saved.size + 1).first { n -> saved.none { it.name == "Mine $n" } }}"
        config.update { it.copy(style = it.style.copy(current = style.copy(name = name), saved = saved + style.copy(name = name))) }
    }

    fun removeStyle(name: String) = config.update { c -> c.copy(style = c.style.copy(saved = c.style.saved.filter { it.name != name })) }

    val styleActive get() = !pro || config.config.value.style.inPro

    fun showScreens(on: Boolean) {
        screensOn = on
        render()
    }

    fun toggleScreen(kind: MonitorKind) {
        val state = state(Feature.LIVE_SCOPES)
        if (!kind.picture && !state.usable) message = state.reason
        else {
            screensOn = true
            config.update {
                val now = it.monitoring.screens
                it.copy(monitoring = it.monitoring.copy(screens = if (kind.id in now) now - kind.id else now + kind.id))
            }
        }
    }

    fun expand(kind: MonitorKind) {
        expanded = if (expanded == kind) null else kind
        render()
    }

    fun cover(value: Covered) {
        if (value == covered) return
        covered = value
        render()
    }

    fun aimAt(x: Float, y: Float) {
        aim = x to y
        system.focusAt(x, y)
        render()
    }

    /** Focus and brightness stay at this point until the user lets go. */
    fun lockAt(x: Float, y: Float) {
        aim = x to y
        system.focusAt(x, y, lock = true)
        render()
    }

    /** Where the small screens are. The GPU draws them there and the UI takes taps there. */
    fun screens(): List<MonitorScreen> {
        val m = config.config.value.monitoring
        if (!pro || !screensOn) return emptyList()
        val kinds = m.screens.mapNotNull(MonitorKind::of).filter { it.picture || system.features.value[Feature.LIVE_SCOPES]?.usable != false }
        return MonitorLayout.place(kinds, expanded, MonitorLayout.SIZES.getValue(m.screenSize), m.screenPosition == "top", tab.aspect, covered.top, covered.bottom)
    }

    /** Null switches the LUT off. The flat profile goes on with its own LUT, because alone it looks broken. */
    fun lut(name: String?, lut: CubeLut?, flat: Boolean = false) {
        lutName = name
        system.setLut(lut)
        system.camera.setControls { it.copy(flatProfile = flat) }
        render()
    }

    fun flatProfile() {
        val state = state(Feature.FLAT_PROFILE)
        if (state.usable) lut("Flat to Rec.709", FlatCurve.toRec709Lut(), flat = true) else message = state.reason
    }

    fun importLut(uri: Uri) = viewModelScope.launch {
        runCatching {
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)!!.bufferedReader().use(CubeLut::parse)
            }
        }.fold({ lut(it.title ?: "Imported LUT", it) }, { message = "This LUT could not be read. ${it.message}" })
    }

    fun toggleBake() {
        bakeLut = !bakeLut
        render()
    }

    /** Heard at once. Saved to the settings when [keep], so a drag is one file write. */
    fun sound(keep: Boolean = true, change: (SoundConfig) -> SoundConfig) {
        sound = change(sound)
        if (keep) config.update { it.copy(audio = sound) } else system.audio.configure(sound, system.recording.value.active)
    }

    fun source(id: String) {
        if (id == "raw" && !system.audio.rawSupported) message = "This phone promises no raw microphone. de-cam uses the least processed one it has."
        else if (system.recording.value.active) message = "This takes effect after the recording"
        sound { it.copy(source = id) }
    }

    private fun applyScanning() {
        system.scanning = tab == Tab.SCAN || config.config.value.behavior.backgroundScanning
    }

    private fun applyMotion() {
        if (visible && (tab == Tab.PANO || tab == Tab.SPHERE || pro && levelOn)) system.motion.start() else if (!busy) system.motion.stop()
    }

    /** Monitoring belongs to Pro. Snap shows the plain picture, whatever was left on. */
    private fun render() {
        val m = config.config.value.monitoring
        val peak = Hud.color(m.peakingColor)
        system.render.settings = RenderSettings(
            style = if (styleActive) style else PhotoStyle(),
            lutEnabled = pro && lutName != null,
            bakeLut = bakeLut,
            peakingColor = floatArrayOf(peak.red, peak.green, peak.blue),
            peakingThreshold = if (pro && peaking) m.peakingThreshold else 0f,
            zebraLowIre = if (pro && zebra) m.zebraLowIre else -1f,
            zebraHighIre = if (pro && zebra) m.zebraHighIre else -1f,
            view = if (pro) view else PictureView.NORMAL,
            clipLowIre = m.clipLowIre,
            clipHighIre = m.clipHighIre,
            screens = screens(),
            screenThreshold = m.peakingThreshold,
            zoom = m.zoom,
            zoomX = aim.first,
            zoomY = aim.second,
            scopeEveryNthFrame = system.render.settings.scopeEveryNthFrame,
            desqueeze = if (pro) m.desqueeze else 1f,
            dual = config.config.value.dual,
            dualSwapped = swapped,
        )
    }

    private var timer: Job? = null

    /** Starts whatever the mode does, or ends it early and keeps the result. */
    fun shutter() {
        if (timer?.isActive == true && countdown != null) {
            timer?.cancel()
            return
        }
        viewModelScope.launch {
            when {
                system.recording.value.saving -> Unit
                system.recording.value.active -> system.stopRecording()
                system.panorama.value != null || system.longExposure.value != null -> system.finishCapture()
                else -> begin()
            }
        }
    }

    private fun begin() {
        if (timer?.isActive == true) return
        timer = viewModelScope.launch {
            val wait = config.config.value.capture.timerSeconds
            try {
                for (left in wait downTo 1) {
                    countdown = left
                    delay(1_000)
                }
            } finally {
                countdown = null
            }
            capture()
        }
    }

    private suspend fun capture() {
        val c = config.config.value.capture
        message = null
        when (tab) {
            Tab.VIDEO -> record(size)
            Tab.AUDIO -> system.startSoundRecording()
            Tab.DUAL -> record(Dim(1920, 1080))
            Tab.LAPSE -> record(size, c.lapseSpeed.toDouble())
            Tab.SLOMO -> record(Dim(1920, 1080), c.slowSpeed.toDouble())
            Tab.PANO -> message = system.startPanorama(PanoramaKind.SWEEP, c.sweepDegrees, c.panoramaSize, edit(crop = false))
            Tab.SPHERE -> message = system.startPanorama(PanoramaKind.SPHERE, 360, c.panoramaSize, edit(crop = false))
            Tab.LONG -> message = system.startLongExposure(c.longSeconds, c.longLook, c.longEv, deviceRotation, edit())
            Tab.PHOTO, Tab.SCAN -> runCatching {
                if (pro && bracketOn) system.takeBracket(deviceRotation, c.bracketFrames, c.bracketStops, dng, edit())
                else listOf(system.takePhoto(deviceRotation, dng, edit(), config.config.value.style.keepOriginal))
            }.onSuccess { photos ->
                photos.lastOrNull { it.uri != null }?.let { lastSaved = it.uri }
                message = photos.firstNotNullOfOrNull { it.warning }
                if (tab == Tab.PHOTO && photos.size == 1 && config.config.value.behavior.editAfterPhoto) fresh = photos[0].uri
            }.onFailure { message = it.message }
        }
    }

    private val dng get() = pro && state(Feature.RAW_DNG).usable

    private fun edit(crop: Boolean = true) = config.config.value.capture.let {
        PhotoEdit(if (styleActive) style else PhotoStyle(), if (crop) HudConfigCodec.ASPECTS[it.aspect] else null, it.jpegQuality, it.clearText && (tab == Tab.PHOTO || tab == Tab.SCAN))
    }

    /** Holding the shutter in photo mode. The picture already goes through the GPU, so nothing has to restart. */
    fun quickTake(on: Boolean) {
        viewModelScope.launch { if (on && !busy) record(Dim(1440, 1080)) else system.stopRecording() }
    }

    private suspend fun record(size: Dim, speed: Double = 1.0) {
        message = null
        system.startRecording(videoSpec(size), deviceRotation, speed)
    }

    private fun videoSpec(size: Dim) =
        VideoSpec(size.width, size.height, if (tab == Tab.VIDEO) fps else 30, codec, audio = videoSound)

    /** HEVC in software cannot keep up with a camera. H.264 is the fallback every phone has. */
    fun hasEncoder(codec: VideoCodec) =
        codec == VideoCodec.H264 || system.report.encoders.any { it.hardware && it.mime.equals(codec.mime, ignoreCase = true) }

    /** What still fits with the current settings, as a caption and a value. Null while the camera is closed. */
    fun roomLeft(): Pair<String, String>? {
        val c = config.config.value
        val recording = system.recording.value
        return when (tab) {
            Tab.AUDIO -> {
                val rate = SoundRecorder.bitrate(sound.format, system.audio.channels.coerceAtLeast(1))
                "TIME LEFT" to StorageEstimator.label(recording.remainingSeconds ?: system.remainingSeconds(rate))
            }
            Tab.VIDEO, Tab.DUAL, Tab.LAPSE, Tab.SLOMO -> {
                val video = recording.remainingSeconds ?: system.remainingSeconds(videoSpec(if (tab == Tab.DUAL) Dim(1920, 1080) else session(tab).second).let { it.bitrate + if (it.audio == AudioMode.NONE) 0 else it.audioBitrate })
                val speed = if (tab == Tab.LAPSE) c.capture.lapseSpeed.toDouble() else if (tab == Tab.SLOMO) c.capture.slowSpeed.toDouble() else 1.0
                "TIME LEFT" to StorageEstimator.label((video * speed).toLong())
            }
            else -> {
                val copies = if (c.style.keepOriginal && !edit().changesNothing) 2 else 1
                system.photosLeft(c.capture.jpegQuality, dng, copies)?.let { "PHOTOS" to if (it >= 10_000) "${it / 1000}k" else "$it" }
            }
        }
    }

    private companion object {
        val TIMERS = listOf(0, 3, 5, 10)
        val ASPECTS = HudConfigCodec.ASPECTS.keys.toList()
    }

    override fun onCleared() {
        // viewModelScope is already gone here, and an open recording still has to be finished.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { withContext(NonCancellable) { system.release() } }
    }
}
