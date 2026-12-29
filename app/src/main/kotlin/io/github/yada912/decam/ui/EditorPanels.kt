package io.github.yada912.decam.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.EditorModel
import io.github.yada912.decam.core.edit.Band
import io.github.yada912.decam.core.edit.Channel
import io.github.yada912.decam.core.edit.Develop
import io.github.yada912.decam.core.edit.Dial
import io.github.yada912.decam.core.edit.Dials
import io.github.yada912.decam.core.edit.MaskKind
import io.github.yada912.decam.core.edit.Point
import io.github.yada912.decam.core.edit.SmoothCurve
import io.github.yada912.decam.core.edit.Tool
import io.github.yada912.decam.core.edit.Zone
import io.github.yada912.decam.core.style.PhotoStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The controls of the open tool. Most are drawn from the list of dials, so a new dial appears by itself. */
@Composable
internal fun ToolPanel(model: EditorModel) {
    key(model.tool) {
        Column(Modifier.fillMaxWidth().heightIn(max = 236.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
            when (model.tool) {
                Tool.CAMERA -> CameraPanel(model)
                Tool.CURVE -> CurvePanel(model)
                Tool.MIX -> {
                    var band by remember { mutableStateOf(Band.RED) }
                    Choices(Band.entries, band, { it.label }) { band = it }
                    DialRows(model, Dials.ALL.filter { it.tool == Tool.MIX && it.group == band.label }, titles = false)
                }
                Tool.GRADE -> {
                    var zone by remember { mutableStateOf(Zone.SHADOWS) }
                    Choices(Zone.entries, zone, { it.label }) { zone = it }
                    DialRows(model, Dials.ALL.filter { it.tool == Tool.GRADE && it.group == zone.label }, titles = false)
                    DialRows(model, listOf(Dials.GRADE_BALANCE, Dials.GRADE_BLEND), titles = false)
                }
                Tool.STYLE -> StylePanel(model)
                Tool.CROP -> CropPanel(model)
                Tool.MASKS -> MaskPanel(model)
                Tool.SPOTS -> SpotPanel(model)
                else -> DialRows(model, Dials.ALL.filter { it.tool == model.tool })
            }
        }
    }
}

@Composable
private fun <T> Choices(all: List<T>, chosen: T?, label: (T) -> String, choose: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        all.forEach { Pill(label(it), { choose(it) }, active = it == chosen) }
    }
}

@Composable
private fun DialRows(model: EditorModel, dials: List<Dial>, titles: Boolean = true) {
    val hud = LocalHud.current
    var group: String? = null
    dials.filter { it.video || !model.isVideo }.forEach { d ->
        if (titles && d.group != null && d.group != group) Text(d.group!!.uppercase(), Modifier.padding(top = 6.dp), style = hud.caption)
        group = d.group
        key(d.key) { DialRow(model, d) }
    }
}

@Composable
private fun DialRow(model: EditorModel, d: Dial) {
    val value = model.value(d)
    val hue = d.min == 0f && d.max == 360f
    Slide(
        d.label, value, d.min, d.max, if (model.tool == Tool.MASKS) 0f else d.default, d.step, Develop.describe(d, value, model.shot),
        chosen = model.dial == d, read = { Develop.read(d, it, model.shot) }, colors = if (hue) HUES else null,
        choose = { model.choose(d) }, reset = { model.reset(d) }, end = model::endGesture,
    ) { model.turn(d, it) }
}

private val HUES = (0..12).map { i -> Develop.pureHue(i * 30f).let { Color(Develop.toDisplay(it[0]), Develop.toDisplay(it[1]), Develop.toDisplay(it[2])) } }

/**
 * A name, a bar and a number. The bar fills from the value where nothing changes. A tap on the number takes a typed
 * one, and a double tap on the name goes back to the start. The bar moves by how far the finger goes, so touching it
 * while scrolling changes nothing.
 */
@Composable
private fun Slide(
    name: String, value: Float, min: Float, max: Float, default: Float, step: Float, text: String,
    chosen: Boolean = false, read: (String) -> Float? = { it.trim().replace(',', '.').toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(min, max) },
    colors: List<Color>? = null, choose: () -> Unit = {}, reset: () -> Unit = {}, end: () -> Unit = {}, change: (Float) -> Unit,
) {
    val hud = LocalHud.current
    var typing by remember { mutableStateOf(false) }
    val now by rememberUpdatedState(value)
    val set by rememberUpdatedState(change)
    val done by rememberUpdatedState(end)
    val pick by rememberUpdatedState(choose)
    val back by rememberUpdatedState(reset)
    Row(Modifier.fillMaxWidth().height(hud.target), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(98.dp).height(hud.target).pointerInput(Unit) { detectTapGestures(onDoubleTap = { back() }) { pick() } }, Alignment.CenterStart) {
            Text(name, style = hud.label, color = if (chosen) hud.accent else hud.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Canvas(
            Modifier.weight(1f).height(hud.target)
                .semantics {
                    contentDescription = name
                    stateDescription = text
                    progressBarRangeInfo = ProgressBarRangeInfo(value, min..max)
                    setProgress { set(it.coerceIn(min, max)); done(); true }
                }
                .pointerInput(min, max) {
                    var v = 0f
                    detectHorizontalDragGestures(onDragStart = { v = now; pick() }, onDragEnd = { done() }, onDragCancel = { done() }) { c, dx ->
                        c.consume()
                        v = (v + dx / size.width * (max - min)).coerceIn(min, max)
                        set((v / step).roundToInt() * step)
                    }
                },
        ) {
            val inset = 9.dp.toPx()
            fun x(v: Float) = inset + (v - min) / (max - min) * (size.width - 2 * inset)
            val y = center.y
            val thick = 3.dp.toPx()
            if (colors != null) {
                drawRoundRect(Brush.horizontalGradient(colors, inset, size.width - inset), Offset(inset, y - thick), Size(size.width - 2 * inset, thick * 2), CornerRadius(thick))
            } else {
                drawLine(hud.outline, Offset(inset, y), Offset(size.width - inset, y), thick)
                drawLine(hud.accent, Offset(x(default), y), Offset(x(value), y), thick)
                if (default > min && default < max) drawLine(hud.focus, Offset(x(default), y - 5.dp.toPx()), Offset(x(default), y + 5.dp.toPx()), hud.line.toPx())
            }
            drawCircle(hud.text, inset, Offset(x(value), y))
            drawCircle(hud.background, inset, Offset(x(value), y), style = Stroke(hud.line.toPx()))
        }
        Box(Modifier.width(66.dp).height(hud.target).clickable(enabled = !typing, onClickLabel = "Type a number") { choose(); typing = true }, Alignment.CenterEnd) {
            if (typing) Typed(text) { entered ->
                typing = false
                entered?.let(read)?.let { set(it); done() }
            } else Text(text, style = hud.number, color = if (value == default) hud.dim else hud.text, maxLines = 1)
        }
    }
}

/** Calls [finish] once, with null when nothing was typed. */
@Composable
private fun Typed(start: String, finish: (String?) -> Unit) {
    val hud = LocalHud.current
    val focus = remember { FocusRequester() }
    var text by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    var had by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun close() {
        if (!had) return
        had = false
        finish(text.text.takeIf { it != start })
    }
    BasicTextField(
        text, { text = it }, Modifier.focusRequester(focus).onFocusChanged { if (it.isFocused) had = true else close() },
        // Not the number keyboard, because some of those have no minus and no slash.
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false), keyboardActions = KeyboardActions { close() },
        textStyle = hud.number.copy(color = hud.accent, textAlign = TextAlign.End), singleLine = true, cursorBrush = SolidColor(hud.accent),
    )
}

@Composable
private fun CameraPanel(model: EditorModel) {
    val hud = LocalHud.current
    if (!model.isVideo) {
        if (model.hasRaw) Choices(listOf(false, true), model.recipe.raw, { if (it) "Sensor data (raw)" else "Finished photo" }) { model.useRaw(it) }
        val s = model.shot
        val taken = listOfNotNull(
            s.iso?.let { "ISO $it" }, s.exposureSeconds?.let { Develop.describe(Dials.SHUTTER, 0f, s) }, s.aperture?.let { String.format(Locale.US, "f/%.1f", it) },
        ).joinToString(", ")
        Text(
            (if (taken.isEmpty()) "" else "Taken at $taken. ") + when {
                model.recipe.raw -> "Raw keeps light and colour that the photo threw away. Blur and light that never reached the sensor cannot come back."
                model.hasRaw -> "ISO and Shutter change the brightness as they would have then. For the most room, start from the sensor data."
                else -> "ISO and Shutter change the brightness as they would have then, but not blur. Photos taken in Pro also keep the sensor data, which leaves more room."
            },
            style = hud.label, color = hud.dim,
        )
    }
    DialRows(model, Dials.ALL.filter { it.tool == Tool.CAMERA })
}

private val STRAIGHT = listOf(Point(0f, 0f), Point(1f, 1f))

/** A finger on the line makes a point there and moves it. Pulled out of the square, or tapped twice, it is gone. */
@Composable
private fun CurvePanel(model: EditorModel) {
    val hud = LocalHud.current
    var channel by remember { mutableStateOf(Channel.ALL) }
    val histogram by model.histogram.collectAsStateWithLifecycle()
    fun points() = model.recipe.curves[channel] ?: STRAIGHT
    fun set(p: List<Point>, gesture: Any?) = model.change(model.recipe.copy(curves = if (p == STRAIGHT) model.recipe.curves - channel else model.recipe.curves + (channel to p)), gesture)
    val color = if (channel == Channel.ALL) hud.text else hud.channels[channel.ordinal - 1]
    Choices(Channel.entries, channel, { it.label }) { channel = it }
    Canvas(
        Modifier.fillMaxWidth().height(184.dp).panel().padding(9.dp).semantics { contentDescription = "Curve, ${channel.label}, ${points().size} points" }
            .pointerInput(channel) {
                val reach = 26.dp.toPx()
                var last = 0L
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun place(o: Offset) = Point((o.x / size.width).coerceIn(0f, 1f), (1 - o.y / size.height).coerceIn(0f, 1f))
                    fun far(p: Point) = Offset(p.x * size.width - down.position.x, (1 - p.y) * size.height - down.position.y).getDistance()
                    val before = points().sortedBy { it.x }
                    var i = before.indices.minBy { far(before[it]) }
                    val found = far(before[i]) < reach
                    val twice = down.uptimeMillis - last < viewConfiguration.doubleTapTimeoutMillis
                    last = down.uptimeMillis
                    if (found && twice && i in 1 until before.lastIndex) {
                        set(before - before[i], null)
                        return@awaitEachGesture
                    }
                    val start = if (found) before else {
                        val p = place(down.position)
                        // Close to the line the point goes onto it, so that touching it does not make a jump.
                        val y = SmoothCurve(before).at(p.x)
                        val on = if (abs(y - p.y) * size.height < reach) p.copy(y = y) else p
                        (before + on).sortedBy { it.x }.also { i = it.indexOf(on) }
                    }
                    if (!found && i in 1 until start.lastIndex) set(start, "curve")
                    val grabbed = start[i]
                    drag(down.id) { c ->
                        c.consume()
                        val d = c.position - down.position
                        val inner = i in 1 until start.lastIndex
                        val out = c.position.y < -reach || c.position.y > size.height + reach
                        val low = if (i == 0) 0f else start[i - 1].x + 0.02f
                        val high = if (i == start.lastIndex) 1f else start[i + 1].x - 0.02f
                        if (inner && out) set(start.filterIndexed { n, _ -> n != i }, "curve")
                        else if (low <= high) {
                            val to = Point((grabbed.x + d.x / size.width).coerceIn(low, high), (grabbed.y - d.y / size.height).coerceIn(0f, 1f))
                            set(start.mapIndexed { n, p -> if (n == i) to else p }, "curve")
                        }
                    }
                    model.endGesture()
                }
            },
    ) {
        for (i in 1..3) {
            drawLine(hud.outline, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height), hud.line.toPx())
            drawLine(hud.outline, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4), hud.line.toPx())
        }
        histogram?.let { h ->
            val from = if (channel == Channel.ALL) 3 * 256 else (channel.ordinal - 1) * 256
            val most = (1..254).maxOf { h.counts[from + it] }.coerceAtLeast(1).toFloat()
            val path = Path().apply {
                moveTo(0f, size.height)
                for (i in 0..255) lineTo(size.width * i / 255, size.height * (1 - 0.9f * sqrt((h.counts[from + i] / most).coerceAtMost(1f))))
                lineTo(size.width, size.height)
                close()
            }
            drawPath(path, color.copy(alpha = 0.16f))
        }
        drawLine(hud.outline, Offset(0f, size.height), Offset(size.width, 0f), hud.line.toPx())
        val p = points()
        val curve = SmoothCurve(p)
        val path = Path().apply {
            for (i in 0..100) {
                val at = Offset(size.width * i / 100, size.height * (1 - curve.at(i / 100f)))
                if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y)
            }
        }
        drawPath(path, color, style = Stroke(2.dp.toPx()))
        p.forEach {
            val at = Offset(it.x * size.width, (1 - it.y) * size.height)
            drawCircle(hud.background, 6.dp.toPx(), at)
            drawCircle(color, 6.dp.toPx(), at, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
private fun Percent(name: String, value: Float, min: Float = -1f, max: Float = 1f, default: Float = 0f, end: () -> Unit, change: (Float) -> Unit) {
    val shown = (value * 100).roundToInt()
    Slide(name, value * 100, min * 100, max * 100, default * 100, 1f, if (min < 0 && shown > 0) "+$shown" else "$shown", reset = { change(default); end() }, end = end) { change(it / 100) }
}

@Composable
private fun StylePanel(model: EditorModel) {
    val hud = LocalHud.current
    val r = model.recipe
    val s = r.style
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::importLut) }
    val all = PhotoStyle.PRESETS + hud.config.style.saved
    Choices(all, all.firstOrNull { it == s } ?: all.firstOrNull { it.name == s.name }, { it.name }) { model.change(r.copy(style = it)) }
    fun set(gesture: String, change: (PhotoStyle) -> PhotoStyle) = model.change(model.recipe.copy(style = change(model.recipe.style)), gesture)
    Percent("Tone", s.tone, end = model::endGesture) { v -> set("tone") { it.copy(tone = v) } }
    Percent("Colour", s.color, end = model::endGesture) { v -> set("color") { it.copy(color = v) } }
    Percent("Warmth", s.warmth, end = model::endGesture) { v -> set("warmth") { it.copy(warmth = v) } }
    Percent("Strength", s.intensity, 0f, 1f, 1f, end = model::endGesture) { v -> set("intensity") { it.copy(intensity = v) } }
    Percent("Grain", s.grain, 0f, 1f, end = model::endGesture) { v -> set("grain") { it.copy(grain = v) } }
    Text("LUT", Modifier.padding(top = 6.dp), style = hud.caption)
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Pill("None", { model.change(r.copy(lut = null)) }, active = r.lut == null)
        model.lutNames.forEach { n -> Pill(n, { model.change(r.copy(lut = n)) }, active = r.lut == n) }
        Pill("Import .cube", { import.launch(arrayOf("*/*")) }, icon = "lut")
    }
    if (r.lut != null) Percent("Strength", r.lutStrength, 0f, 1f, 1f, end = model::endGesture) { v -> model.change(model.recipe.copy(lutStrength = v), "lut") }
}

private val SHAPES = listOf("Free" to null, "1:1" to 1f, "4:3" to 4 / 3f, "3:4" to 3 / 4f, "3:2" to 3 / 2f, "2:3" to 2 / 3f, "16:9" to 16 / 9f, "9:16" to 9 / 16f, "5:4" to 5 / 4f, "4:5" to 4 / 5f)

@Composable
private fun CropPanel(model: EditorModel) {
    val hud = LocalHud.current
    val (w, h) = model.size.let { (w, h) -> if (model.recipe.crop.turns % 2 == 0) w to h else h to w }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        Pill("Turn", model::rotate, icon = "rotate")
        Pill("Mirror", model::flip, icon = "mirror", active = model.recipe.crop.flip)
        (SHAPES + ("Original" to w.toFloat() / h)).forEach { (name, a) ->
            Pill(name, { model.shape(a) }, active = model.shape == null && a == null || a != null && model.shape != null && abs(a - model.shape!!) < 1e-3f)
        }
    }
    val c = model.recipe.crop
    Text("${(c.width * w).roundToInt()} × ${(c.height * h).roundToInt()} pixels", style = hud.label, color = hud.dim)
    DialRows(model, Dials.ALL.filter { it.tool == Tool.CROP })
}

@Composable
private fun MaskPanel(model: EditorModel) {
    val hud = LocalHud.current
    val masks = model.recipe.masks
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        masks.forEachIndexed { i, m -> Pill("${i + 1} ${m.kind.label}", { model.chooseMask(i) }, active = i == model.mask) }
        MaskKind.entries.forEach { k -> Pill("+ ${k.label}", { model.addMask(k) }, available = masks.size < 4, description = "Add ${k.label.lowercase()}") }
    }
    val m = masks.getOrNull(model.mask)
    if (m == null) {
        Text("A mask changes one part of the photo. Add a gradient for a sky, a circle for a face, or paint with the brush.", style = hud.label, color = hud.dim)
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        if (m.kind == MaskKind.BRUSH) Pill(if (model.erasing) "Erasing" else "Painting", { model.erasing = !model.erasing }, active = true)
        Pill("Show area", { model.showArea(!model.showArea) }, active = model.showArea)
        Pill("Invert", { model.changeMask { it.copy(invert = !it.invert) } }, active = m.invert)
        Pill("Delete", model::removeMask, icon = "trash")
    }
    if (m.kind == MaskKind.BRUSH) Percent("Brush size", model.brush * 5, 0.02f, 1f, 0.25f, end = {}) { model.brush = it / 5 }
    if (m.kind != MaskKind.LINEAR) Percent("Feather", m.feather, 0f, 1f, 0.5f, end = model::endGesture) { v -> model.changeMask("feather") { it.copy(feather = v) } }
    DialRows(model, Dials.MASK, titles = false)
    Text("ONLY WHERE THE PHOTO IS THIS BRIGHT", Modifier.padding(top = 6.dp), style = hud.caption)
    Percent("From", m.low, 0f, 1f, end = model::endGesture) { v -> model.changeMask("low") { it.copy(low = minOf(v, it.high)) } }
    Percent("To", m.high, 0f, 1f, 1f, end = model::endGesture) { v -> model.changeMask("high") { it.copy(high = maxOf(v, it.low)) } }
}

@Composable
private fun SpotPanel(model: EditorModel) {
    val hud = LocalHud.current
    val s = model.recipe.spots.getOrNull(model.spot)
    Text(
        if (s == null) "Tap a speck of dust or a blemish to cover it. Zoom in first for small ones."
        else "The plain circle shows where the cover comes from. Drag either one.",
        Modifier.padding(vertical = 6.dp), style = hud.label, color = hud.dim,
    )
    if (s == null) return
    Percent("Size", s.radius * 10, 0.02f, 1f, 0.2f, end = model::endGesture) { v -> model.changeSpot("size") { it.copy(radius = v / 10) } }
    Row { Pill("Delete", model::removeSpot, icon = "trash") }
}

private fun clock(us: Long) = String.format(Locale.US, "%d:%04.1f", us / 60_000_000, us % 60_000_000 / 1e6)

/** The whole video as a strip. A drag looks through it, and a drag on a cut moves the cut. */
@Composable
internal fun Timeline(model: EditorModel) {
    val hud = LocalHud.current
    val edit = model.edit
    val removed = edit.sections[model.section].removed
    Canvas(
        Modifier.fillMaxWidth().height(52.dp).panel().semantics {
            contentDescription = "Timeline. Piece ${model.section + 1} of ${edit.sections.size}, at ${clock(model.position)}"
            setProgress { model.seek((it * edit.duration).toLong()); true }
        }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                fun time(x: Float) = (x / size.width * model.edit.duration).toLong()
                val cut = model.edit.sections.dropLast(1).indices.minByOrNull { abs(model.edit.sections[it].end.toFloat() / model.edit.duration * size.width - down.position.x) }
                    ?.takeIf { abs(model.edit.sections[it].end.toFloat() / model.edit.duration * size.width - down.position.x) < 14.dp.toPx() }
                if (cut == null) model.seek(time(down.position.x))
                drag(down.id) { c ->
                    c.consume()
                    if (cut == null) model.seek(time(c.position.x)) else {
                        model.moveCut(cut, time(c.position.x))
                        model.seek(model.edit.sections[cut].end)
                    }
                }
                model.endGesture()
            }
        },
    ) {
        model.frames.forEachIndexed { i, b ->
            val w = size.width / 8
            // Fills its place and loses the sides, as a gallery does.
            val image = b.asImageBitmap()
            val k = minOf(b.width / w, b.height / size.height)
            val part = IntSize((w * k).toInt().coerceIn(1, b.width), (size.height * k).toInt().coerceIn(1, b.height))
            drawImage(image, IntOffset((b.width - part.width) / 2, (b.height - part.height) / 2), part, IntOffset((w * i).roundToInt(), 0), IntSize(w.roundToInt() + 1, size.height.roundToInt()))
        }
        fun x(t: Long) = t.toFloat() / edit.duration * size.width
        edit.sections.forEachIndexed { i, s ->
            val a = Offset(x(s.start), 0f)
            val extent = Size(x(s.end) - a.x, size.height)
            if (s.removed) drawRect(hud.background.copy(alpha = 0.8f), a, extent)
            if (!s.recipe.isNeutral) drawRect(hud.accent, Offset(a.x, size.height - 4.dp.toPx()), Size(extent.width, 4.dp.toPx()))
            if (i > 0) drawLine(hud.text, a, Offset(a.x, size.height), 2.dp.toPx())
            if (i == model.section && edit.sections.size > 1) drawRect(hud.accent, a, extent, style = Stroke(2.dp.toPx()))
        }
        val now = x(model.position)
        drawLine(hud.background, Offset(now, 0f), Offset(now, size.height), 5.dp.toPx())
        drawLine(hud.text, Offset(now, 0f), Offset(now, size.height), 2.dp.toPx())
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Pill(null, model::play, icon = if (model.playing) "pause" else "play", description = if (model.playing) "Pause" else "Play")
        Text("${clock(model.position)}\nof ${clock(edit.outputDuration)}", Modifier.alpha(if (removed) 0.5f else 1f), style = hud.number, color = hud.dim)
        Pill("Cut", model::split, icon = "cut")
        Pill(if (removed) "Bring back" else "Remove", model::toggleSection, icon = if (removed) "undo" else "trash", available = edit.sections.size > 1)
        if (edit.sections.size > 1) {
            Pill("Join", { model.join() }, icon = "join")
            Pill("Look on all", model::lookOnAll)
        }
    }
}
