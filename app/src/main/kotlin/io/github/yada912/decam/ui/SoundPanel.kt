package io.github.yada912.decam.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.CameraModel
import io.github.yada912.decam.core.audio.SoundChain
import io.github.yada912.decam.core.audio.SoundConfig
import io.github.yada912.decam.core.audio.Spectrum
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.engine.record.AudioInput
import io.github.yada912.decam.engine.record.AudioMode
import kotlin.math.abs

private const val MAX_DB = 12f

/** The Audio tab. The phone is a sound recorder here and the camera is off. */
@Composable
fun SoundScreen(model: CameraModel, modifier: Modifier) {
    val hud = LocalHud.current
    val recording by model.system.recording.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Text(
            StorageEstimator.label(if (recording.active) recording.seconds else 0), Modifier.padding(top = 12.dp).align(Alignment.CenterHorizontally),
            style = hud.number.copy(fontSize = hud.title.fontSize * 2.6f), color = if (recording.active) hud.accent else hud.text,
        )
        SoundMeters(model, 14.dp)
        SoundControls(model, 190.dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            listOf("wav24" to "WAV 24-bit", "wav16" to "WAV 16-bit", "m4a" to "M4A").forEach { (id, name) ->
                Pill(name, { if (recording.active) model.message = "The format can change after this recording" else model.sound { it.copy(format = id) } }, active = model.sound.format == id)
            }
        }
    }
}

/** The same controls over the viewfinder, for the sound of a video. */
@Composable
fun SoundPanel(model: CameraModel) {
    Column(Modifier.fillMaxWidth().panel().padding(10.dp), Arrangement.spacedBy(10.dp)) {
        SoundMeters(model)
        Column(Modifier.heightIn(max = 290.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { SoundControls(model, 120.dp) }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Pill("Done", { model.openPanel("audio") }, active = true)
            AudioMode.entries.forEach { Pill(if (it == AudioMode.NONE) "No sound" else it.name, { model.videoSound = it }, active = it == model.videoSound) }
        }
    }
}

@Composable
private fun SoundControls(model: CameraModel, height: Dp) {
    val hud = LocalHud.current
    val config = model.sound
    val inputs by model.system.audio.inputs.collectAsStateWithLifecycle()
    val active by model.system.audio.active.collectAsStateWithLifecycle()
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Pill("Automatic", { model.sound { it.copy(input = "auto") } }, active = config.input == "auto")
        inputs.forEach { d -> Pill(label(d), { model.sound { it.copy(input = d.key) } }, active = d.key == config.input) }
        // A microphone that was chosen and then unplugged stays chosen, and takes over when it returns.
        if (config.input != "auto" && inputs.none { it.key == config.input }) {
            Pill(config.input.replace(":", " "), { model.sound { it.copy(input = "auto") } }, active = true, available = false)
        }
    }
    Text(active?.let { "Listening to ${label(it)}" } ?: "No microphone", style = hud.label, color = hud.dim)
    Equalizer(model, height)
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        SoundChain.PRESETS.forEach { (name, shape) ->
            Pill(name, { model.sound { SoundChain.shape(shape, it) } }, active = SoundChain.sameShape(shape, config))
        }
    }
    val gains = (-24..30).toList()
    Ruler(gains.map { "${if (it > 0) "+" else ""}$it dB" }, gains.indexOf(Math.round(config.gainDb))) { i -> model.sound { it.copy(gainDb = gains[i].toFloat()) } }
    Steps("Low cut", listOf(0, 40, 80, 120, 180, 300), config.lowCutHz) { hz -> model.sound { it.copy(lowCutHz = hz) } }
    Steps("High cut", listOf(0, 16_000, 12_000, 8_000, 5_000), config.highCutHz) { hz -> model.sound { it.copy(highCutHz = hz) } }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Pill("Limiter", { model.sound { it.copy(limiter = !it.limiter) } }, active = config.limiter)
        Pill("Remove hum", { model.sound { it.copy(removeHum = !it.removeHum) } }, active = config.removeHum)
        listOf("camera" to "Camera", "voice" to "Voice", "raw" to "Raw").forEach { (id, name) ->
            Pill(name, { model.source(id) }, active = config.source == id)
        }
    }
}

private fun label(d: AudioInput) = "${d.kind} ${d.name}".trim()

private fun hertz(hz: Int) = if (hz == 0) "Off" else if (hz < 1000) "$hz" else if (hz % 1000 == 0) "${hz / 1000}k" else "${hz / 100 / 10.0}k"

@Composable
private fun Steps(name: String, steps: List<Int>, value: Int, choose: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(62.dp), style = LocalHud.current.label)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            (if (value in steps) steps else (steps + value).sorted()).forEach { hz -> Pill(hertz(hz), { choose(hz) }, active = hz == value) }
        }
    }
}

/** What the microphone hears, low to high, with the equaliser's handles on top. Drag a handle up for more of that range. */
@Composable
private fun Equalizer(model: CameraModel, height: Dp) {
    val hud = LocalHud.current
    val frame by model.system.audio.spectrum.collectAsStateWithLifecycle()
    val config by rememberUpdatedState(model.sound)
    val places = SoundChain.BANDS.map { Spectrum.position(it.toDouble()) }
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier.fillMaxWidth().height(height).panel(color = hud.background).semantics { contentDescription = "Equaliser over the live sound" }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val band = places.indices.minBy { abs(places[it] * size.width - down.position.x) }
                        fun set(y: Float, keep: Boolean) {
                            val db = ((0.5f - y / size.height) * 2 * MAX_DB * 1.15f).coerceIn(-MAX_DB, MAX_DB).let { if (abs(it) < 0.7f) 0f else Math.round(it * 2) / 2f }
                            model.sound(keep) { c: SoundConfig -> c.copy(bands = c.bands.mapIndexed { i, v -> if (i == band) db else v }) }
                        }
                        down.consume()
                        var y = down.position.y
                        set(y, false)
                        drag(down.id) {
                            it.consume()
                            y = it.position.y
                            set(y, false)
                        }
                        set(y, true)
                    }
                },
        ) {
            val bar = size.width / Spectrum.BAND_COUNT
            frame?.bands?.forEachIndexed { i, db ->
                val h = ((db + 90) / 90).coerceIn(0f, 1f) * size.height
                drawRect(hud.focus.copy(alpha = 0.55f), Offset(i * bar, size.height - h), Size(bar * 0.7f, h))
            }
            // The parts that the cuts take away.
            if (config.lowCutHz > 0) drawRect(hud.background.copy(alpha = 0.7f), Offset.Zero, Size(Spectrum.position(config.lowCutHz.toDouble()) * size.width, size.height))
            if (config.highCutHz > 0) Spectrum.position(config.highCutHz.toDouble()).let {
                drawRect(hud.background.copy(alpha = 0.7f), Offset(it * size.width, 0f), Size((1 - it) * size.width, size.height))
            }
            drawLine(hud.outline, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), hud.line.toPx())
            val points = places.mapIndexed { i, x -> Offset(x * size.width, (0.5f - config.bands[i] / MAX_DB / 2.3f) * size.height) }
            val line = Path().apply {
                moveTo(0f, points.first().y)
                points.forEach { lineTo(it.x, it.y) }
                lineTo(size.width, points.last().y)
            }
            drawPath(line, hud.accent, style = Stroke(1.5.dp.toPx()))
            points.forEach {
                drawCircle(hud.background, 6.dp.toPx(), it)
                drawCircle(hud.accent, 6.dp.toPx(), it, style = Stroke(2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("20 Hz", style = hud.caption)
            Spacer(Modifier.weight(1f))
            Text(frame?.peakHz?.let { "Loudest at ${if (it < 1000) "${Math.round(it)} Hz" else "%.2f kHz".format(java.util.Locale.US, it / 1000)}" } ?: "Quiet", style = hud.caption, color = hud.text)
            Spacer(Modifier.weight(1f))
            Text("20 kHz", style = hud.caption)
        }
    }
}

/** -60 to 0 dB. The bar is the average level, the tick is the held peak. Red means that the microphone itself was overdriven. */
@Composable
fun SoundMeters(model: CameraModel, row: Dp = 7.dp) {
    val hud = LocalHud.current
    val levels by model.system.audioLevels.collectAsStateWithLifecycle()
    if (levels.isEmpty()) {
        Text("No microphone", style = hud.caption)
        return
    }
    Canvas(Modifier.fillMaxWidth().height(row * levels.size).padding(horizontal = 2.dp)) {
        fun x(db: Float) = ((db + 60) / 60).coerceIn(0f, 1f) * size.width
        levels.forEachIndexed { i, level ->
            val top = i * row.toPx()
            val bar = Size(size.width, row.toPx() * 0.6f)
            drawRect(hud.surface, Offset(0f, top), bar)
            drawRect(if (level.clipped) hud.accent else if (level.peakDb > -12) hud.warning else hud.text, Offset(0f, top), bar.copy(width = x(level.rmsDb)))
            drawRect(hud.accent, Offset((x(level.heldPeakDb) - 2.dp.toPx()).coerceAtLeast(0f), top), Size(2.dp.toPx(), bar.height))
        }
    }
}
