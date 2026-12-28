package io.github.yada912.decam.ui

import android.hardware.camera2.CameraMetadata
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.CameraModel
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.exposure.ExposureMath
import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.LongBounds
import io.github.yada912.decam.core.exposure.Shutter
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorLayout
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.engine.camera.ExposureControl
import io.github.yada912.decam.engine.camera.FocusControl
import io.github.yada912.decam.engine.camera.WhiteBalanceControl
import io.github.yada912.decam.engine.gl.PictureView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/** Which phone feature a control needs. Controls that are not listed always work. */
private val NEEDS = mapOf(
    "shutter" to Feature.MANUAL_EXPOSURE, "iso" to Feature.MANUAL_EXPOSURE, 
    "lut" to Feature.LUT_PREVIEW, "level" to Feature.LEVEL,
)

private val PRESETS = listOf(
    "Auto" to CameraMetadata.CONTROL_AWB_MODE_AUTO,
    "Bulb" to CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT,
    "Tube" to CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT,
    "Sun" to CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT,
    "Cloud" to CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
)

private val KELVINS = (2500..10000 step 100).toList()

@Composable
fun ProTopBar(model: CameraModel, openSettings: () -> Unit) {
    val hud = LocalHud.current
    val telemetry by model.system.camera.telemetry.collectAsStateWithLifecycle()
    val controls by model.system.camera.controls.collectAsStateWithLifecycle()
    val features by model.system.features.collectAsStateWithLifecycle()
    val lens by model.system.lens.collectAsStateWithLifecycle()
    val recording by model.system.recording.collectAsStateWithLifecycle()
    val room by roomLeft(model)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { hud.config.layout.proPills.forEach { name ->
            val (caption, value) = when (name) {
                "fps" -> "FPS" to controls.fps.toString()
                "shutter" -> "SHUTTER" to when (val e = controls.exposure) {
                    is ExposureControl.Manual -> when (val t = e.shutter) {
                        is Shutter.Angle -> angle(t.degrees)
                        is Shutter.Speed -> ExposureMath.speedLabel(t.exposureNs)
                    }
                    is ExposureControl.Exact -> ExposureMath.speedLabel(e.exposureNs)
                    is ExposureControl.Auto -> telemetry?.exposureNs?.takeIf { it > 0 }?.let(ExposureMath::speedLabel) ?: "Auto"
                }
                "lens" -> "LENS" to listOfNotNull(lens?.label, telemetry?.aperture?.let { "f/%.1f".format(Locale.US, it) }).joinToString(" ")
                "iso" -> "ISO" to (telemetry?.iso?.toString() ?: "Auto")
                "wb" -> "WB" to when (val w = controls.whiteBalance) {
                    WhiteBalanceControl.Auto -> "Auto"
                    is WhiteBalanceControl.Kelvin -> "${w.kelvin}K"
                    is WhiteBalanceControl.Preset -> PRESETS.firstOrNull { it.second == w.awbMode }?.first ?: "Preset"
                }
                "codec" -> model.codec.name to formatLabel(model.size)
                else -> return@forEach
            }
            Cell(caption, value, model.panel == name, NEEDS[name]?.let { features[it]?.usable } != false) {
                model.openPanel(name, NEEDS[name])
            }
        } }
        // What is left and the clock must never scroll out of sight.
        if ("storage" in hud.config.layout.proPills) room?.let { (caption, value) -> Cell(caption, value, active = false, available = true) {} }
        if (recording.active) Cell(if (recording.saving) "SAVING" else "REC", StorageEstimator.label(recording.seconds), active = true, available = true) {}
        Pill(null, openSettings, icon = "gear", description = "Settings")
    }
}

/** How many photos or how much video still fits, kept up to date while the control is on screen. */
@Composable
fun roomLeft(model: CameraModel): State<Pair<String, String>?> {
    val config = LocalHud.current.config
    val state by model.system.cameraState.collectAsStateWithLifecycle()
    val recording by model.system.recording.collectAsStateWithLifecycle()
    return produceState<Pair<String, String>?>(null, model.tab, model.size, model.codec, model.fps, model.pro, config, state, recording.active) {
        while (true) {
            value = withContext(Dispatchers.IO) { model.roomLeft() }
            delay(if (recording.active) 1_000 else 3_000)
        }
    }
}

fun timerLabel(seconds: Int) = if (seconds == 0) "Timer" else "${seconds}s"

private fun formatLabel(size: Dim) = if (size.height >= 2160) "4K" else "${size.height}p"

private fun angle(degrees: Double) = if (degrees % 1 < 0.05) "${degrees.toInt()}°" else "%.1f°".format(Locale.US, degrees)

/** The ruler or small panel for whichever control is open. One place, so Snap and Pro cannot drift apart. */
@Composable
fun ControlPanel(model: CameraModel) {
    val open = model.panel ?: return
    val caps = model.system.caps ?: return
    val camera = model.system.camera
    val controls by camera.controls.collectAsStateWithLifecycle()
    val telemetry by camera.telemetry.collectAsStateWithLifecycle()
    val exposure = controls.exposure
    // A new ruler for each control, so that one never starts at another's position.
    key(open) {
        when (open) {
            "fps" -> {
                val rates = listOf(24, 25, 30, 60).filter { f -> caps.aeFpsRanges.any { it[0] <= f && f <= it[1] } }.ifEmpty { listOf(30) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rates.forEach { Pill("$it", { model.frameRate(it) }, active = it == model.fps) }
                }
            }
            "shutter" -> if (!model.tab.tall && caps.exposureNsMin != null && caps.exposureNsMax != null) {
                // Photographers think in times, and a photo may be exposed for longer than a frame lasts.
                val speeds = remember(caps) { ExposureMath.speedStops(LongBounds(caps.exposureNsMin!!, caps.exposureNsMax!!)) }
                val now = (exposure as? ExposureControl.Manual)?.shutter as? Shutter.Speed
                Ruler(listOf("Auto") + speeds.map(ExposureMath::speedLabel), 1 + speeds.indexOf(now?.exposureNs ?: -1)) { i ->
                    camera.setControls {
                        it.copy(exposure = if (i == 0) ExposureControl.Auto() else ExposureControl.Manual(Shutter.Speed(speeds[i - 1]), it.exposure.iso ?: telemetry?.iso ?: 100))
                    }
                }
            } else {
                val angles = remember(controls.fps) {
                    val safe = ExposureMath.flickerFreeAngles(controls.fps.toDouble(), model.config.config.value.behavior.mainsHz)
                    (safe + listOf(45.0, 90.0, 180.0, 270.0, 360.0)).distinctBy { Math.round(it * 10) }.sorted()
                }
                val current = (exposure as? ExposureControl.Manual)?.shutter as? Shutter.Angle
                Ruler(listOf("Auto") + angles.map(::angle), 1 + angles.indexOfFirst { current != null && Math.abs(it - current.degrees) < 0.05 }) { i ->
                    camera.setControls {
                        it.copy(exposure = if (i == 0) ExposureControl.Auto() else ExposureControl.Manual(Shutter.Angle(angles[i - 1]), it.exposure.iso ?: telemetry?.iso ?: 100))
                    }
                }
            }
            "iso" -> {
                val stops = remember(caps) { ExposureMath.isoStops(IntBounds(caps.isoMin ?: 100, caps.isoMax ?: 100)) }
                Ruler(listOf("Auto") + stops.map(Int::toString), 1 + stops.indexOf(exposure.iso ?: -1)) { i ->
                    camera.setControls {
                        val shutter = (it.exposure as? ExposureControl.Manual)?.shutter ?: Shutter.Angle(172.8)
                        it.copy(exposure = if (i == 0) ExposureControl.Auto() else ExposureControl.Manual(shutter, stops[i - 1]))
                    }
                }
            }
            "wb" -> {
                val kelvin = model.state(Feature.MANUAL_WHITE_BALANCE)
                if (kelvin.usable) {
                    val now = (controls.whiteBalance as? WhiteBalanceControl.Kelvin)?.kelvin
                    Ruler(listOf("Auto") + KELVINS.map { "${it}K" }, 1 + KELVINS.indexOf(now ?: -1)) { i ->
                        camera.setControls { it.copy(whiteBalance = if (i == 0) WhiteBalanceControl.Auto else WhiteBalanceControl.Kelvin(KELVINS[i - 1], 0)) }
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESETS.forEach { (name, mode) ->
                        Pill(name, { camera.setControls { it.copy(whiteBalance = WhiteBalanceControl.Preset(mode)) } })
                    }
                }
            }
            "ev" -> if (caps.evSteps > 0) {
                val steps = (-caps.evSteps..caps.evSteps).toList()
                Ruler(steps.map { evLabel(it, caps.evStepSize) }, steps.indexOf((exposure as? ExposureControl.Auto)?.evSteps ?: 0)) { i ->
                    camera.setControls { it.copy(exposure = ExposureControl.Auto(steps[i])) }
                }
            }
            "focus" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val features by model.system.features.collectAsStateWithLifecycle()
                val follow = features[Feature.FACE_FOCUS] ?: return@Column
                val byHand = features[Feature.MANUAL_FOCUS] ?: return@Column
                val auto = controls.focus == FocusControl.Continuous
                fun choose(faces: Boolean) {
                    model.config.update { it.copy(focus = it.focus.copy(faces = faces)) }
                    model.system.focusAuto()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Whole picture", { choose(false) }, active = auto && !(controls.followFaces && follow.usable))
                    Pill("Faces", { if (follow.usable) choose(true) else model.message = follow.reason }, active = auto && controls.followFaces && follow.usable, available = follow.usable)
                }
                if (!byHand.usable) return@Column Text(byHand.reason.orEmpty(), Modifier.panel().padding(10.dp), style = LocalHud.current.label)
                val stops = remember(caps) { (0..40).map { caps.minFocusDiopters * it / 40 } }
                val now = (controls.focus as? FocusControl.Manual)?.diopters
                Ruler(listOf("Auto") + stops.map(::distance), 1 + stops.indexOfFirst { now != null && it >= now }) { i ->
                    camera.setControls { it.copy(focus = if (i == 0) FocusControl.Continuous else FocusControl.Manual(stops[i - 1])) }
                }
            }
            "lens" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val lens by model.system.lens.collectAsStateWithLifecycle()
                model.system.lenses(caps.facing).forEach { Pill(it.label, { model.select(it) }, active = it == lens) }
            }
            "codec" -> Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                val sizes = listOf(Dim(1280, 720), Dim(1920, 1080), Dim(3840, 2160)).filter { it.height < 2160 || model.state(Feature.VIDEO_4K).usable }
                sizes.forEach { Pill(formatLabel(it), { model.format(it, model.codec) }, active = it == model.size) }
                VideoCodec.entries.filter(model::hasEncoder).forEach { Pill(it.name, { model.format(model.size, it) }, active = it == model.codec) }
            }
            "lut" -> LutPanel(model)
            "screens" -> ScreensPanel(model)
        }
    }
}

private val ExposureControl.iso: Int? get() = (this as? ExposureControl.Manual)?.iso

private fun distance(diopters: Float) = if (diopters < 0.01f) "∞" else if (diopters > 1) "${Math.round(100 / diopters)}cm" else "%.1fm".format(Locale.US, 1 / diopters)

@Composable
private fun LutPanel(model: CameraModel) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importLut) }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Pill("Off", { model.lut(null, null) }, active = model.lutName == null)
        Pill("Flat + Rec.709", model::flatProfile, active = model.lutName == "Flat to Rec.709")
        Pill("Import .cube", { pick.launch(arrayOf("*/*")) })
        Pill(if (model.bakeLut) "Recorded" else "Preview only", model::toggleBake, active = model.bakeLut)
    }
}

/** Which small screens to show, how large, and whether to show any. */
@Composable
private fun ScreensPanel(model: CameraModel) {
    val m = LocalHud.current.config.monitoring
    Column(Modifier.fillMaxWidth().panel().padding(10.dp), Arrangement.spacedBy(8.dp)) {
        MonitorKind.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { kind -> Pill(kind.label, { model.toggleScreen(kind) }, Modifier.weight(1f), active = model.screensOn && kind.id in m.screens) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Pill(if (model.screensOn) "Hide all" else "Show", { model.showScreens(!model.screensOn) })
            MonitorLayout.SIZES.keys.forEach { size ->
                Pill(size.replaceFirstChar(Char::uppercase), { model.config.update { it.copy(monitoring = it.monitoring.copy(screenSize = size)) } }, active = size == m.screenSize)
            }
        }
    }
}

@Composable
fun ProDeck(model: CameraModel) {
    val hud = LocalHud.current
    val features by model.system.features.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SoundMeters(model)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            hud.config.layout.proDeck.forEach { name ->
                val label = LABELS[name] ?: return@forEach
                val on = when (name) {
                    "peaking" -> model.peaking
                    "zebra" -> model.zebra
                    "false_color" -> model.view == PictureView.FALSE_COLOR
                    "clipping" -> model.view == PictureView.CLIPPING
                    "focus_map" -> model.view == PictureView.FOCUS_MAP
                    "screens" -> model.panel == name || model.screensOn && hud.config.monitoring.screens.isNotEmpty()
                    "level" -> model.levelOn
                    "crosshair" -> hud.config.monitoring.crosshair
                    "bracket" -> model.bracketOn
                    "timer" -> hud.config.capture.timerSeconds > 0
                    "auto" -> hud.config.auto.inPro
                    "clear_text" -> hud.config.capture.clearText
                    "guides" -> model.guidesOn
                    "grid" -> model.gridOn
                    "lut" -> model.lutName != null || model.panel == name
                    else -> model.panel == name
                }
                Pill(
                    if (name == "timer") timerLabel(hud.config.capture.timerSeconds) else label,
                    { if (name in PANELS) model.openPanel(name, NEEDS[name]) else model.toggle(name) },
                    icon = name, active = on, available = NEEDS[name]?.let { features[it]?.usable } != false,
                )
            }
        }
    }
}

private val PANELS = setOf("lut", "focus", "wb", "audio", "screens", "style")
private val LABELS = mapOf(
    "lut" to "LUT", "focus" to "Focus", "wb" to "WB", "peaking" to "Peak", "zebra" to "Zebra", "false_color" to "False",
    "screens" to "Screens", "clipping" to "Clip", "focus_map" to "Sharp", "level" to "Level", "crosshair" to "Centre",
    "bracket" to "Bracket", "timer" to "Timer", "style" to "Style", "guides" to "Guides", "grid" to "Grid", "audio" to "Audio",
    "auto" to "Auto", "clear_text" to "Text",
)
