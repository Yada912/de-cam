package io.github.yada912.decam

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.yada912.decam.config.HudConfigRepository
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.Facing
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.capability.FeatureState
import io.github.yada912.decam.core.capability.LensOption
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.color.FlatCurve
import io.github.yada912.decam.core.frame.FrameRect
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.engine.CaptureMode
import io.github.yada912.decam.engine.DeCamSystem
import io.github.yada912.decam.engine.gl.RenderSettings
import io.github.yada912.decam.engine.gl.ScopeMode
import io.github.yada912.decam.engine.record.AudioMode
import io.github.yada912.decam.engine.record.VideoSpec
import io.github.yada912.decam.ui.Hud
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab { PHOTO, VIDEO, SCAN }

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

    /** The open ruler or panel, by control name. */
    var panel by mutableStateOf<String?>(null)
        private set

    var peaking by mutableStateOf(false)
        private set
    var zebra by mutableStateOf(false)
        private set
    var falseColor by mutableStateOf(false)
        private set
    var scopeOn by mutableStateOf(false)
        private set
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
    var sound by mutableStateOf(AudioMode.AAC)
    var gainDb by mutableFloatStateOf(0f)
        private set

    var deviceRotation = 0
    private var visible = false
    private var stopping: Job? = null

    init {
        viewModelScope.launch {
            config.config.collect {
                system.productLookup = it.behavior.productLookup
                applyScanning()
                render()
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
        stopping = viewModelScope.launch { system.stop() }
    }

    private fun openCamera(lens: LensOption? = null) {
        system.start(lens, if (tab == Tab.VIDEO) CaptureMode.VIDEO else CaptureMode.PHOTO, size, if (tab == Tab.VIDEO) fps else 30)
        if (pro) system.audio.start()
    }

    private val busy get() = system.recording.value.active

    fun select(tab: Tab) {
        if (busy || tab == this.tab) return
        val reopen = (tab == Tab.VIDEO) != (this.tab == Tab.VIDEO)
        this.tab = tab
        panel = null
        applyScanning()
        if (reopen) openCamera()
    }

    /** Only the chrome changes, so the picture never blinks. */
    fun togglePro() {
        pro = !pro
        panel = null
        if (pro) system.audio.start() else if (!busy) viewModelScope.launch(Dispatchers.IO) { system.audio.stop() }
        render()
    }

    fun select(lens: LensOption) {
        if (busy && lens.cameraId != system.lens.value?.cameraId) message = "This lens is a separate camera. Stop recording to change to it."
        else openCamera(lens)
    }

    fun flip() {
        if (busy) return
        val other = if (system.caps?.facing == Facing.FRONT) Facing.BACK else Facing.FRONT
        val lens = system.lenses(other).let { all -> all.firstOrNull { it.zoomRatio == 1f } ?: all.firstOrNull() }
        if (lens == null) message = "This phone has no other camera" else openCamera(lens)
    }

    fun format(size: Dim, codec: VideoCodec) {
        if (busy) return
        val reopen = size != this.size && tab == Tab.VIDEO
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
            "false_color" -> falseColor = !falseColor
            "guides" -> guidesOn = !guidesOn
            "grid" -> gridOn = !gridOn
            "scope" -> state(Feature.LIVE_SCOPES).let { if (it.usable) scopeOn = !scopeOn else message = it.reason }
        }
        render()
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

    fun gain(db: Float) {
        gainDb = db
        system.audio.gainDb = db
    }

    private fun applyScanning() {
        system.scanning = tab == Tab.SCAN || config.config.value.behavior.backgroundScanning
    }

    /** Monitoring belongs to Pro. Snap shows the plain picture, whatever was left on. */
    private fun render() {
        val m = config.config.value.monitoring
        val peak = Hud.color(m.peakingColor)
        system.render.settings = RenderSettings(
            lutEnabled = lutName != null,
            bakeLut = bakeLut,
            peakingColor = floatArrayOf(peak.red, peak.green, peak.blue),
            peakingThreshold = if (pro && peaking) m.peakingThreshold else 0f,
            zebraLowIre = if (pro && zebra) m.zebraLowIre else -1f,
            zebraHighIre = if (pro && zebra) m.zebraHighIre else -1f,
            falseColor = pro && falseColor,
            scope = when {
                !pro || !scopeOn || m.scope == "off" -> ScopeMode.OFF
                m.scope == "parade" -> ScopeMode.PARADE
                else -> ScopeMode.HISTOGRAM
            },
            scopeEveryNthFrame = system.render.settings.scopeEveryNthFrame,
            scopeRect = FrameRect(0.03f, 0.62f, 0.34f, 0.10f), // Clear of the ruler above and the deck below.
            desqueeze = if (pro) m.desqueeze else 1f,
        )
    }

    fun shutter() {
        viewModelScope.launch {
            when {
                system.recording.value.saving -> Unit
                system.recording.value.active -> system.stopRecording()
                tab == Tab.VIDEO -> record(size)
                else -> runCatching { system.takePhoto(deviceRotation, dng = pro && state(Feature.RAW_DNG).usable) }
                    .onSuccess {
                        lastSaved = it.uri
                        message = it.warning
                    }
                    .onFailure { message = it.message }
            }
        }
    }

    /** Holding the shutter in photo mode. The picture already goes through the GPU, so nothing has to restart. */
    fun quickTake(on: Boolean) {
        viewModelScope.launch { if (on) record(Dim(1440, 1080)) else system.stopRecording() }
    }

    private suspend fun record(size: Dim) {
        message = null
        system.startRecording(videoSpec(size), deviceRotation)
    }

    private fun videoSpec(size: Dim) =
        VideoSpec(size.width, size.height, if (tab == Tab.VIDEO) fps else 30, codec, audio = sound)

    /** HEVC in software cannot keep up with a camera. H.264 is the fallback every phone has. */
    fun hasEncoder(codec: VideoCodec) =
        codec == VideoCodec.H264 || system.report.encoders.any { it.hardware && it.mime.equals(codec.mime, ignoreCase = true) }

    fun remainingSeconds(): Long = system.remainingSeconds(videoSpec(size).bitrate)

    override fun onCleared() {
        // viewModelScope is already gone here, and an open recording still has to be finished.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { withContext(NonCancellable) { system.release() } }
    }
}
