package io.github.yada912.decam.ui

import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.yada912.decam.CameraModel
import io.github.yada912.decam.Tab
import io.github.yada912.decam.core.config.CaptureConfig
import io.github.yada912.decam.core.config.HudConfig
import io.github.yada912.decam.core.config.HudConfigCodec
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val ACCENTS = listOf("#FF453A", "#FF9F0A", "#FFD60A", "#00E676", "#64D2FF", "#BF5AF2", "#FFFFFF")

@Composable
fun SettingsScreen(model: CameraModel, close: () -> Unit) {
    val hud = LocalHud.current
    val config = hud.config
    val set = model.config::update
    Column(
        Modifier.fillMaxSize().background(hud.background).clickable(enabled = false) {}.verticalScroll(rememberScrollState()).padding(16.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", Modifier.weight(1f), style = hud.title)
            Pill(null, close, icon = "close", description = "Close settings")
        }
        Section("Look") {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                ACCENTS.forEach { hex ->
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable { set { it.copy(theme = it.theme.copy(accent = hex)) } }.semantics { contentDescription = "Accent $hex" }, Alignment.Center) {
                        Box(Modifier.size(28.dp).background(Hud.color(hex), CircleShape).border(2.dp, if (config.theme.accent == hex) hud.focus else hud.background, CircleShape))
                    }
                }
            }
            Range("Text size", config.typography.textScale, 0.8f..1.5f) { v -> set { it.copy(typography = it.typography.copy(textScale = v)) } }
            Range("Button size", config.geometry.buttonScale, 0.8f..1.4f) { v -> set { it.copy(geometry = it.geometry.copy(buttonScale = v)) } }
            Range("Corner radius", config.geometry.cornerRadiusDp, 0f..24f) { v -> set { it.copy(geometry = it.geometry.copy(cornerRadiusDp = v)) } }
            Range("Outline", config.geometry.outlineWidthDp, 0.5f..2.5f) { v -> set { it.copy(geometry = it.geometry.copy(outlineWidthDp = v)) } }
            Choice(listOf("icon-only", "text-only", "icon+text"), config.typography.labels) { v -> set { it.copy(typography = it.typography.copy(labels = v)) } }
            Toggle("Left-handed", config.layout.leftHanded) { v -> set { it.copy(layout = it.layout.copy(leftHanded = v)) } }
        }
        Section("Monitoring") {
            Text("Small screens over the Pro viewfinder", style = hud.label, color = hud.dim)
            Many(MonitorKind.entries.map { it.id to it.label }, config.monitoring.screens) { v -> set { it.copy(monitoring = it.monitoring.copy(screens = v)) } }
            Choice(MonitorLayout.SIZES.keys.toList(), config.monitoring.screenSize) { v -> set { it.copy(monitoring = it.monitoring.copy(screenSize = v)) } }
            Choice(listOf("top", "bottom"), config.monitoring.screenPosition) { v -> set { it.copy(monitoring = it.monitoring.copy(screenPosition = v)) } }
            Range("Zoom screen", config.monitoring.zoom, 2f..10f) { v -> set { it.copy(monitoring = it.monitoring.copy(zoom = v)) } }
            Range("Black counts as lost below", config.monitoring.clipLowIre, 0f..20f) { v -> set { it.copy(monitoring = it.monitoring.copy(clipLowIre = v)) } }
            Range("White counts as lost above", config.monitoring.clipHighIre, 80f..100f) { v -> set { it.copy(monitoring = it.monitoring.copy(clipHighIre = v)) } }
            Range("Zebra from", config.monitoring.zebraLowIre, 0f..90f) { v -> set { it.copy(monitoring = it.monitoring.copy(zebraLowIre = minOf(v, it.monitoring.zebraHighIre - 1))) } }
            Range("Zebra to", config.monitoring.zebraHighIre, 10f..109f) { v -> set { it.copy(monitoring = it.monitoring.copy(zebraHighIre = maxOf(v, it.monitoring.zebraLowIre + 1))) } }
            Toggle("Centre mark", config.monitoring.crosshair) { v -> set { it.copy(monitoring = it.monitoring.copy(crosshair = v)) } }
            Text("Wide lens adapter stretch", style = hud.label, color = hud.dim)
            Choice(listOf("1.0", "1.33", "1.55"), "%.2f".format(Locale.US, config.monitoring.desqueeze).let { if (it == "1.00") "1.0" else it }) { v ->
                set { it.copy(monitoring = it.monitoring.copy(desqueeze = v.toFloat())) }
            }
            Range("Peaking threshold", config.monitoring.peakingThreshold, 0.01f..0.5f) { v -> set { it.copy(monitoring = it.monitoring.copy(peakingThreshold = v)) } }
        }
        Section("Modes") {
            Text("Shown in the strip under the shutter", style = hud.label, color = hud.dim)
            Many(Tab.entries.map { it.id to it.label }, config.layout.modes) { v -> if (v.isNotEmpty()) set { it.copy(layout = it.layout.copy(modes = v)) } }
        }
        Section("Buttons") {
            Text("Top bar in Snap", style = hud.label, color = hud.dim)
            Many(listOf("auto", "clear_text", "flash", "style", "aspect", "ev", "timer", "storage", "audio").map { it to name(it) }, config.layout.snapPills) { v -> set { it.copy(layout = it.layout.copy(snapPills = v)) } }
            Text("Top bar in Pro", style = hud.label, color = hud.dim)
            Many(listOf("fps", "shutter", "lens", "iso", "wb", "codec", "storage").map { it to name(it) }, config.layout.proPills) { v -> set { it.copy(layout = it.layout.copy(proPills = v)) } }
            Text("Tools in Pro", style = hud.label, color = hud.dim)
            Many(HudConfigCodec.DECK.map { it to name(it) }, config.layout.proDeck) { v -> set { it.copy(layout = it.layout.copy(proDeck = v)) } }
        }
        Section("Automatic mode") {
            Toggle("Set the camera up from the scene in Snap", config.auto.enabled) { v -> set { it.copy(auto = it.auto.copy(enabled = v)) } }
            Toggle("In Pro too", config.auto.inPro) { v -> set { it.copy(auto = it.auto.copy(inPro = v)) } }
            Text("It protects bright areas, opens up shadows, cleans a colour cast, and picks a shorter exposure when something moves. What you set by hand always stays.", style = hud.label, color = hud.dim)
        }
        Section("Focus") {
            val c = config.focus
            Toggle("Follow faces", c.faces) { v -> set { it.copy(focus = it.focus.copy(faces = v)) } }
            Toggle("Outline faces", c.showFaces) { v -> set { it.copy(focus = it.focus.copy(showFaces = v)) } }
            Range("A tap holds for, seconds", c.tapSeconds.toFloat(), 0f..60f, whole = true) { v -> set { it.copy(focus = it.focus.copy(tapSeconds = v.toInt())) } }
            Text("At 0 it holds until you change it. Press and hold the picture to lock focus and brightness on a point.", style = hud.label, color = hud.dim)
        }
        Section("Photos") {
            fun capture(change: (CaptureConfig) -> CaptureConfig) = set { it.copy(capture = change(it.capture)) }
            val c = config.capture
            Choice(HudConfigCodec.ASPECTS.keys.toList(), c.aspect) { v -> capture { it.copy(aspect = v) } }
            Range("JPEG quality", c.jpegQuality.toFloat(), 50f..100f, whole = true) { v -> capture { it.copy(jpegQuality = v.toInt()) } }
            Toggle("Make writing in photos clearer", c.clearText) { v -> capture { it.copy(clearText = v) } }
            Text("Latin letters only. It brings out what the camera caught and never invents letters.", style = hud.label, color = hud.dim)
            Range("Self-timer, seconds", c.timerSeconds.toFloat(), 0f..60f, whole = true) { v -> capture { it.copy(timerSeconds = v.toInt()) } }
            Range("Bracket step, stops", c.bracketStops, 0.3f..4f) { v -> capture { it.copy(bracketStops = v) } }
            Choice(listOf("3 photos", "5 photos"), "${c.bracketFrames} photos") { v -> capture { it.copy(bracketFrames = v.take(1).toInt()) } }
            Toggle("Open the editor after each photo", config.behavior.editAfterPhoto) { v -> set { it.copy(behavior = it.behavior.copy(editAfterPhoto = v)) } }
            Toggle("Use the style in Pro too", config.style.inPro) { v -> set { it.copy(style = it.style.copy(inPro = v)) } }
            Toggle("Also keep the photo without its style", config.style.keepOriginal) { v -> set { it.copy(style = it.style.copy(keepOriginal = v)) } }
        }
        Section("Long exposure, panorama and speed") {
            fun capture(change: (CaptureConfig) -> CaptureConfig) = set { it.copy(capture = change(it.capture)) }
            val c = config.capture
            Range("Extra light in long exposures, stops", c.longEv, -4f..4f) { v -> capture { it.copy(longEv = v) } }
            Range("Longest sweep, degrees", c.sweepDegrees.toFloat(), 60f..360f, whole = true) { v -> capture { it.copy(sweepDegrees = v.toInt()) } }
            Text("Panorama size", style = hud.label, color = hud.dim)
            Choice(listOf("small", "auto", "large"), c.panoramaSize) { v -> capture { it.copy(panoramaSize = v) } }
            Range("Time-lapse speed", c.lapseSpeed.toFloat(), 2f..900f, whole = true) { v -> capture { it.copy(lapseSpeed = v.toInt()) } }
            Range("Slow motion speed", c.slowSpeed, 0.4f..1f) { v -> capture { it.copy(slowSpeed = v) } }
        }
        Section("Two cameras") {
            Choice(listOf("corner", "split"), config.dual.layout) { v -> set { it.copy(dual = it.dual.copy(layout = v)) } }
            Range("Small window", config.dual.size, 0.2f..0.45f) { v -> set { it.copy(dual = it.dual.copy(size = v)) } }
        }
        Section("Sound") {
            Text("The equaliser, gain and microphone are in the Audio tab, and apply to video as well.", style = hud.label, color = hud.dim)
            Toggle("Limiter", config.audio.limiter) { v -> set { it.copy(audio = it.audio.copy(limiter = v)) } }
            Toggle("Remove mains hum", config.audio.removeHum) { v -> set { it.copy(audio = it.audio.copy(removeHum = v)) } }
            Choice(listOf("50 Hz", "60 Hz"), "${config.behavior.mainsHz} Hz") { v -> set { it.copy(behavior = it.behavior.copy(mainsHz = v.take(2).toInt())) } }
            Text("The mains frequency also sets the shutter angles that do not flicker.", style = hud.label, color = hud.dim)
        }
        SavingSettings(model)
        Section("Storage") {
            Range("Always keep free, MB", config.storage.reserveMb.toFloat(), 100f..20_000f, whole = true) { v -> set { it.copy(storage = it.storage.copy(reserveMb = v.toInt())) } }
            Text("The photos and time left in the top bar already leave this out.", style = hud.label, color = hud.dim)
        }
        Section("Behaviour") {
            Choice(listOf("snap", "pro"), config.behavior.startupMode) { v -> set { it.copy(behavior = it.behavior.copy(startupMode = v)) } }
            Toggle("Scan while shooting", config.behavior.backgroundScanning) { v -> set { it.copy(behavior = it.behavior.copy(backgroundScanning = v)) } }
            Toggle("Look up products online", config.behavior.productLookup) { v -> set { it.copy(behavior = it.behavior.copy(productLookup = v)) } }
            Text("Sends the number of a product barcode to Open Food Facts. Photos, video and sound stay on the phone, unless you switch on copies to Google Drive or share them. Google's scanning library sends device and usage data to Google.", style = hud.label, color = hud.dim)
            Toggle("Haptics", config.behavior.haptics) { v -> set { it.copy(behavior = it.behavior.copy(haptics = v)) } }
        }
        JsonEditor(model, config)
        Audit(model)
    }
}

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    val hud = LocalHud.current
    Column(Modifier.fillMaxWidth().panel().padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Text(title.uppercase(), style = hud.caption)
        content()
    }
}

@Composable
private fun Range(name: String, value: Float, range: ClosedFloatingPointRange<Float>, whole: Boolean = false, onChange: (Float) -> Unit) {
    val hud = LocalHud.current
    var shown by remember(value) { mutableFloatStateOf(value) }
    Column {
        Row {
            Text(name, Modifier.weight(1f), style = hud.body)
            Text(if (whole) "${shown.toInt()}" else "%.2f".format(Locale.US, shown), style = hud.number, color = hud.dim)
        }
        // Saved when the finger lifts, so that a drag is one file write and not a hundred.
        Slider(
            shown, { shown = it }, Modifier.semantics { contentDescription = name }, valueRange = range, onValueChangeFinished = { onChange(shown) },
            colors = SliderDefaults.colors(thumbColor = hud.text, activeTrackColor = hud.accent, inactiveTrackColor = hud.outline),
        )
    }
}

@Composable
internal fun Toggle(name: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val hud = LocalHud.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = hud.body)
        Switch(
            value, onChange, Modifier.semantics { contentDescription = name },
            colors = SwitchDefaults.colors(
                checkedThumbColor = hud.onAccent, checkedTrackColor = hud.accent, uncheckedThumbColor = hud.dim,
                uncheckedTrackColor = hud.surface, uncheckedBorderColor = hud.focus,
            ),
        )
    }
}

@Composable
private fun Choice(options: List<String>, value: String, onChange: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        options.forEach { Pill(it, { onChange(it) }, active = it == value) }
    }
}

/** Any number of choices. New ones go to the end, so taking out and putting back changes the order. */
@Composable
private fun Many(options: List<Pair<String, String>>, chosen: List<String>, onChange: (List<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) -> Pill(label, { onChange(if (id in chosen) chosen - id else chosen + id) }, active = id in chosen) }
    }
}

private fun name(id: String) = when (id) {
    "ev" -> "Brightness"
    "storage" -> "Space left"
    "clear_text" -> "Clear text"
    "crosshair" -> "Centre mark"
    "false_color" -> "False colour"
    "focus_map" -> "Sharpness"
    "audio" -> "Sound"
    "fps", "iso", "lut", "wb" -> id.uppercase()
    else -> id.replace('_', ' ').replaceFirstChar(Char::uppercase)
}

@Composable
private fun JsonEditor(model: CameraModel, config: HudConfig) {
    val hud = LocalHud.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var text by remember(config) { mutableStateOf(model.config.json()) }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    fun apply(raw: String) {
        val result = model.config.applyJson(raw)
        notes = result.errors + result.warnings.ifEmpty { if (result.isValid) listOf("Applied") else emptyList() }
        // Keep a rejected text on screen, so that it can be corrected.
        text = if (result.isValid) model.config.json() else raw
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val raw = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } } }
            raw.fold(::apply) { notes = listOf("This file could not be read") }
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(model.config.json()) } } }
            notes = listOf(if (done.isSuccess) "Exported" else "This file could not be written")
        }
    }
    Section("hud_config.json") {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Pill("Apply", { apply(text) }, active = true)
            Pill("Copy", { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("hud_config", text).toClipEntry()) } })
            Pill("Import", { import.launch(arrayOf("*/*")) })
            Pill("Export", { export.launch("hud_config.json") })
            Pill("Reset", { model.config.reset(); notes = listOf("Back to the defaults") })
        }
        notes.forEach { Text(it, style = hud.label, color = hud.warning) }
        BasicTextField(
            text, { text = it },
            Modifier.fillMaxWidth().heightIn(max = 360.dp).background(hud.background).border(hud.line, hud.outline).verticalScroll(rememberScrollState()).padding(10.dp),
            textStyle = hud.number.merge(TextStyle(color = hud.text)), cursorBrush = SolidColor(hud.accent),
        )
    }
}

/** What this phone can really do, in a form that can be pasted into a report. */
@Composable
private fun Audit(model: CameraModel) {
    val hud = LocalHud.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val json by produceState("") { value = withContext(Dispatchers.Default) { model.system.diagnosticsJson() } }
    val context = LocalContext.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
    Section("This phone") {
        Text("de-cam ${version.orEmpty()}, free for noncommercial use", style = hud.label, color = hud.dim)
        with(model.system.report) { Text("$manufacturer $model, Android API $sdk, $soc, ${totalRamMb / 1024.0f} GB".replace(Regex("(\\.\\d)\\d* GB"), "$1 GB"), style = hud.body) }
        val features = model.system.features.value
        features.forEach { (feature, state) ->
            Row {
                Text(feature.name.lowercase().replace('_', ' '), Modifier.weight(1f), style = hud.label)
                Spacer(Modifier.size(8.dp))
                Text(state.reason ?: "yes", Modifier.weight(1.4f), style = hud.label, color = if (state.usable) hud.text else hud.dim)
            }
        }
        Pill("Copy full audit", { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("de-cam audit", json).toClipEntry()) } }, active = true)
    }
}
