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
import io.github.yada912.decam.core.config.HudConfig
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
            Choice(listOf("off", "histogram", "parade"), config.monitoring.scope) { v -> set { it.copy(monitoring = it.monitoring.copy(scope = v)) } }
            Choice(listOf("1.0", "1.33", "1.55"), "%.2f".format(Locale.US, config.monitoring.desqueeze).let { if (it == "1.00") "1.0" else it }) { v ->
                set { it.copy(monitoring = it.monitoring.copy(desqueeze = v.toFloat())) }
            }
            Range("Peaking threshold", config.monitoring.peakingThreshold, 0.01f..0.5f) { v -> set { it.copy(monitoring = it.monitoring.copy(peakingThreshold = v)) } }
        }
        Section("Behaviour") {
            Choice(listOf("snap", "pro"), config.behavior.startupMode) { v -> set { it.copy(behavior = it.behavior.copy(startupMode = v)) } }
            Toggle("Scan while shooting", config.behavior.backgroundScanning) { v -> set { it.copy(behavior = it.behavior.copy(backgroundScanning = v)) } }
            Toggle("Look up products online", config.behavior.productLookup) { v -> set { it.copy(behavior = it.behavior.copy(productLookup = v)) } }
            Text("A product barcode is sent to Open Food Facts. Nothing else leaves the phone.", style = hud.label, color = hud.dim)
            Toggle("Haptics", config.behavior.haptics) { v -> set { it.copy(behavior = it.behavior.copy(haptics = v)) } }
        }
        JsonEditor(model, config)
        Audit(model)
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    val hud = LocalHud.current
    Column(Modifier.fillMaxWidth().panel().padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Text(title.uppercase(), style = hud.caption)
        content()
    }
}

@Composable
private fun Range(name: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val hud = LocalHud.current
    var shown by remember(value) { mutableFloatStateOf(value) }
    Column {
        Row {
            Text(name, Modifier.weight(1f), style = hud.body)
            Text("%.2f".format(Locale.US, shown), style = hud.number, color = hud.dim)
        }
        // Saved when the finger lifts, so that a drag is one file write and not a hundred.
        Slider(
            shown, { shown = it }, Modifier.semantics { contentDescription = name }, valueRange = range, onValueChangeFinished = { onChange(shown) },
            colors = SliderDefaults.colors(thumbColor = hud.text, activeTrackColor = hud.accent, inactiveTrackColor = hud.outline),
        )
    }
}

@Composable
private fun Toggle(name: String, value: Boolean, onChange: (Boolean) -> Unit) {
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
    Section("This phone") {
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
