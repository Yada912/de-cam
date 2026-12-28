package io.github.yada912.decam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.CameraModel
import io.github.yada912.decam.Tab
import io.github.yada912.decam.core.capture.LongExposureLook
import io.github.yada912.decam.core.capture.LongExposures
import io.github.yada912.decam.core.frame.DualConfig
import io.github.yada912.decam.core.pano.Orientation
import io.github.yada912.decam.core.pano.PanoramaHint
import io.github.yada912.decam.core.pano.PanoramaKind
import io.github.yada912.decam.core.pano.Projection
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.core.style.PhotoStyle
import io.github.yada912.decam.engine.capture.PanoramaState
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

/** The one setting that matters most in each mode, kept next to the shutter. */
@Composable
fun ModePanel(model: CameraModel) {
    val hud = LocalHud.current
    val panorama by model.system.panorama.collectAsStateWithLifecycle()
    val exposure by model.system.longExposure.collectAsStateWithLifecycle()
    val recording by model.system.recording.collectAsStateWithLifecycle()
    val c = hud.config.capture
    when (model.tab) {
        Tab.DUAL -> Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            val d = hud.config.dual
            fun set(change: (DualConfig) -> DualConfig) = model.config.update { it.copy(dual = change(it.dual)) }
            Pill("Split", { set { it.copy(layout = "split") } }, active = d.layout == "split")
            listOf("top-left", "top-right", "bottom-left", "bottom-right").forEach { corner ->
                Pill(corner.replace('-', ' ').replaceFirstChar(Char::uppercase), { set { it.copy(layout = "corner", corner = corner) } }, active = d.layout == "corner" && d.corner == corner)
            }
        }
        Tab.PANO -> panorama?.let { PanoramaProgress(model, it) } ?: Options(listOf(120, 180, 270, 360).map { "$it°" to { model.capture { c -> c.copy(sweepDegrees = it) } } }, "${c.sweepDegrees}°")
        Tab.SPHERE -> panorama?.let { PanoramaProgress(model, it) } ?: Note("Press the shutter, then turn on the spot and follow the arrow. Photos are taken by themselves, and more of them the slower you turn.")
        Tab.LONG -> exposure?.let {
            Note(
                if (it.finishing) "Developing" else "${StorageEstimator.label(it.elapsedSeconds.toLong())} of ${LongExposures.label(it.totalSeconds)}, " +
                    "${it.frames} frames, light gathered ${(it.coverage * 100).toInt()}% of the time",
            )
        } ?: LongPanel(model)
        Tab.LAPSE -> if (recording.active) Note("${StorageEstimator.label(recording.elapsedSeconds)} becomes ${StorageEstimator.label(recording.seconds)}")
            else Options(listOf(5, 15, 30, 60, 120, 300, 900).map { "${it}x" to { model.capture { c -> c.copy(lapseSpeed = it) } } }, "${c.lapseSpeed}x")
        Tab.SLOMO -> if (recording.active) Note("${StorageEstimator.label(recording.elapsedSeconds)} becomes ${StorageEstimator.label(recording.seconds)}")
            else Options(listOf(0.5f, 0.4f).map { "${it}x" to { model.capture { c -> c.copy(slowSpeed = it) } } }, "${c.slowSpeed}x")
        else -> Unit
    }
}

@Composable
private fun Options(options: List<Pair<String, () -> Unit>>, selected: String) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        options.forEach { (name, choose) -> Pill(name, choose, active = name == selected) }
    }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.panel().padding(horizontal = 12.dp, vertical = 8.dp), style = LocalHud.current.label)

@Composable
private fun LongPanel(model: CameraModel) {
    val hud = LocalHud.current
    val c = hud.config.capture
    val focus = LocalFocusManager.current
    val label = LongExposures.label(c.longSeconds)
    var typed by remember(c.longSeconds) { mutableStateOf(label) }
    val times = LongExposures.PRESET_SECONDS
    fun accept() {
        val seconds = LongExposures.parse(typed)
        if (seconds == null) model.message = "Write a time such as 1/4, 45s, 2:30 or 1h 20m. The longest is 12 hours."
        else model.capture { it.copy(longSeconds = seconds) }
        typed = seconds?.let(LongExposures::label) ?: label
        focus.clearFocus()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        key(times.indexOf(c.longSeconds) < 0) {
            Ruler(times.map(LongExposures::label), times.indexOfLast { it <= c.longSeconds }) { i -> model.capture { it.copy(longSeconds = times[i]) } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Box(Modifier.width(108.dp).height(hud.target).panel(border = hud.focus).padding(horizontal = 10.dp), Alignment.CenterStart) {
                BasicTextField(
                    typed, { typed = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Custom exposure time" }, singleLine = true,
                    textStyle = hud.number, cursorBrush = SolidColor(hud.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { accept() }),
                )
            }
            if (typed != label) Pill("Set", ::accept, active = true)
            LongExposureLook.entries.forEach { look ->
                Pill(look.name.lowercase().replaceFirstChar(Char::uppercase), { model.capture { it.copy(longLook = look) } }, active = look == c.longLook)
            }
        }
    }
}

@Composable
private fun PanoramaProgress(model: CameraModel, state: PanoramaState) {
    val hud = LocalHud.current
    val motion by model.system.motion.view.collectAsStateWithLifecycle()
    val sphere = state.kind == PanoramaKind.SPHERE
    val way = state.next?.let { next -> state.lens?.let { lens -> motion?.let { Projection(it.first, lens).way(next) } } }
    val slow = state.hint == PanoramaHint.SLOWER || state.hint == PanoramaHint.HOLD_LEVEL
    Column(Modifier.fillMaxWidth().panel().padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(
                if (state.finishing) "Finishing" else when (state.hint) {
                    PanoramaHint.READY -> "Getting ready"
                    PanoramaHint.SLOWER -> "Turn slower"
                    PanoramaHint.HOLD_LEVEL -> "Keep the phone level"
                    PanoramaHint.DONE -> "Done"
                    PanoramaHint.TURN -> way?.let { (_, right, up) -> if (abs(right) >= abs(up)) (if (right > 0) "Turn right" else "Turn left") else if (up > 0) "Tilt up" else "Tilt down" } ?: "Turn to either side"
                },
                Modifier.weight(1f), style = hud.label, color = if (slow) hud.warning else hud.text,
            )
            Text("${state.shots} photos  ${(state.progress * 100).toInt()}%", style = hud.number, color = hud.dim)
        }
        val preview = state.preview
        val crop = state.crop
        if (preview != null && crop != null) Canvas(
            Modifier.height(if (sphere) 110.dp else 64.dp).aspectRatio(preview.width.toFloat() / preview.height, matchHeightConstraintsFirst = true)
                .semantics { contentDescription = "The panorama so far" },
        ) {
            drawImage(preview.asImageBitmap(), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            fun place(yaw: Double, pitch: Double) = Offset(
                ((Orientation.wrap(yaw - state.heading) / 360 + 0.5) * size.width).toFloat(),
                (((90 - pitch) / 180 * crop.fullHeight - crop.top) / crop.height * size.height).toFloat(),
            )
            motion?.second?.let { drawCircle(hud.text, 5.dp.toPx(), place(it.yaw, it.pitch), style = Stroke(2.dp.toPx())) }
            state.next?.let { d ->
                val yaw = Math.toDegrees(atan2(d[0].toDouble(), d[1].toDouble()))
                drawCircle(hud.accent, 5.dp.toPx(), place(yaw, Math.toDegrees(asin(d[2].coerceIn(-1f, 1f).toDouble()))))
            }
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(hud.outline)) { Box(Modifier.fillMaxWidth(state.progress).height(3.dp).background(hud.accent)) }
    }
}

/** Left and right is colour, up and down is tone. The rest of a look sits beside the pad. */
@Composable
fun StylePanel(model: CameraModel) {
    val hud = LocalHud.current
    val style = model.style
    val latest by rememberUpdatedState(style)
    Column(Modifier.fillMaxWidth().panel().padding(10.dp), Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            (PhotoStyle.PRESETS + hud.config.style.saved).forEach { Pill(it.name, { model.style(it, keep = true) }, active = it == style) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(
                Modifier.size(136.dp).border(hud.line, hud.outline).semantics { contentDescription = "Style pad. Colour left to right, tone bottom to top" }
                    .pointerInput(Unit) {
                        fun set(at: Offset, keep: Boolean) {
                            // The middle holds on a little, so that it is easy to find again.
                            fun value(v: Float) = (v * 2 - 1).coerceIn(-1f, 1f).let { if (it > -0.06f && it < 0.06f) 0f else it }
                            model.style(latest.copy(name = "Custom", color = value(at.x / size.width), tone = -value(at.y / size.height)), keep)
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            var last = down.position
                            set(last, false)
                            drag(down.id) {
                                it.consume()
                                last = it.position
                                set(last, false)
                            }
                            set(last, true)
                        }
                    },
            ) {
                val n = 9
                val cell = size.width / n
                for (i in 0 until n) for (j in 0 until n) {
                    val middle = i == n / 2 || j == n / 2
                    drawCircle(if (middle) hud.focus else hud.outline, (if (middle) 1.8f else 1.4f).dp.toPx(), Offset((i + 0.5f) * cell, (j + 0.5f) * cell))
                }
                val at = Offset((style.color + 1) / 2 * size.width, (1 - style.tone) / 2 * size.height)
                drawCircle(hud.accent, 9.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                drawCircle(hud.text, 3.dp.toPx(), at)
            }
            Column(Modifier.weight(1f)) {
                Fine("Strength", style.intensity, 0f..1f) { v, keep -> model.style(latest.copy(intensity = v), keep) }
                Fine("Warmth", style.warmth, -1f..1f) { v, keep -> model.style(latest.copy(warmth = v), keep) }
                Fine("Grain", style.grain, 0f..1f) { v, keep -> model.style(latest.copy(grain = v), keep) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Reset", { model.style(PhotoStyle(), keep = true) })
            if (hud.config.style.saved.any { it == style }) Pill("Remove", { model.removeStyle(style.name) }) else Pill("Save look", model::saveStyle)
            Pill("Done", { model.openPanel("style") }, active = true)
        }
    }
}

@Composable
private fun Fine(name: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float, Boolean) -> Unit) {
    val hud = LocalHud.current
    val now by rememberUpdatedState(value)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(58.dp), style = hud.label)
        Slider(
            value, { onChange(it, false) }, Modifier.weight(1f).height(44.dp).semantics { contentDescription = name }, valueRange = range,
            onValueChangeFinished = { onChange(now, true) },
            colors = SliderDefaults.colors(thumbColor = hud.text, activeTrackColor = hud.accent, inactiveTrackColor = hud.outline),
        )
    }
}
