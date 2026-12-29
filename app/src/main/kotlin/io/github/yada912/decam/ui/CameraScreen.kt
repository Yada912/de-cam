package io.github.yada912.decam.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Size
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size as Extent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.CameraModel
import io.github.yada912.decam.Covered
import io.github.yada912.decam.Tab
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.config.HudConfigCodec
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.frame.FrameRect
import io.github.yada912.decam.core.pano.PanoramaKind
import io.github.yada912.decam.core.pano.Projection
import io.github.yada912.decam.core.product.LookupResult
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.core.scan.Detection
import io.github.yada912.decam.core.scan.DetectionKind
import io.github.yada912.decam.core.scan.Gtin
import io.github.yada912.decam.core.scan.GtinResult
import io.github.yada912.decam.core.scan.NormRect
import io.github.yada912.decam.engine.camera.CameraState
import io.github.yada912.decam.engine.camera.ExposureControl
import io.github.yada912.decam.engine.camera.FlashControl
import io.github.yada912.decam.engine.camera.FocusControl
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CameraScreen(model: CameraModel, askPermissions: () -> Unit, edit: (Uri) -> Unit) {
    val hud = LocalHud.current
    LaunchedEffect(model.fresh) {
        model.fresh?.let {
            model.fresh = null
            if (!model.busy) edit(it)
        }
    }
    var settings by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Detection?>(null) }
    BackHandler(settings || opened != null || model.panel != null) {
        if (settings) settings = false else if (opened != null) opened = null else model.panel?.let { model.openPanel(it) }
    }
    // The small screens keep out from under the bars, which grow and shrink with the mode.
    var finder by remember { mutableStateOf(Rect.Zero) }
    var top by remember { mutableFloatStateOf(0f) }
    var bottom by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    LaunchedEffect(finder, top, bottom, model.chrome) {
        val h = finder.height
        if (h > 0) model.cover(if (model.chrome) Covered(((top - finder.top) / h).coerceIn(0f, 0.9f), ((finder.bottom - bottom) / h).coerceIn(0f, 0.9f)) else Covered())
    }
    Box(Modifier.fillMaxSize().background(hud.background).safeDrawingPadding()) {
        if (model.tab != Tab.AUDIO) Viewfinder(model, Modifier.align(if (model.tab.tall) Alignment.Center else BiasTop).onGloballyPositioned { finder = it.boundsInRoot() })
        val fade = tween<Float>(hud.config.behavior.animationMs)
        AnimatedVisibility(model.chrome, Modifier.fillMaxSize(), fadeIn(fade), fadeOut(fade)) {
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.onGloballyPositioned { top = it.boundsInRoot().bottom }, Arrangement.spacedBy(8.dp)) {
                    if (model.pro && model.tab != Tab.AUDIO) ProTopBar(model) { settings = true } else SnapTopBar(model) { settings = true }
                    ControlPanel(model)
                    ScanPill(model) { opened = it }
                }
                if (model.tab == Tab.AUDIO) SoundScreen(model, Modifier.weight(1f).padding(vertical = 8.dp))
                BottomBar(model, edit, Modifier.onGloballyPositioned { bottom = it.boundsInRoot().top })
            }
        }
        Status(model, askPermissions, Modifier.align(Alignment.Center))
        opened?.let { ResultCard(model, it, Modifier.align(Alignment.BottomCenter)) { opened = null } }
        if (settings) SettingsScreen(model) { settings = false }
    }
}

/** A 4:3 picture sits below the top bar, so the pills do not cover it. */
private val BiasTop = androidx.compose.ui.BiasAlignment(0f, -0.45f)

@Composable
private fun Viewfinder(model: CameraModel, modifier: Modifier) {
    val hud = LocalHud.current
    val detections by model.system.detections.collectAsStateWithLifecycle()
    // Read only while drawing, so a moving face redraws the outlines and nothing else.
    val faces = model.system.faces.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var tapped by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(tapped) {
        delay(1_200)
        tapped = null
    }
    val aspect = model.tab.aspect
    Box(modifier.fillMaxWidth().aspectRatio(aspect)) {
        AndroidView(
            factory = { context ->
                SurfaceView(context).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) = Unit
                        override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, height: Int) = model.system.setPreview(h.surface)
                        // Returns only when the GPU has let go of the surface, as Android requires.
                        override fun surfaceDestroyed(h: SurfaceHolder) = model.system.setPreview(null)
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { model.chrome = !model.chrome },
                    onLongPress = {
                        tapped = it
                        if (hud.config.behavior.haptics) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        model.lockAt(it.x / size.width, it.y / size.height)
                    },
                    onTap = {
                        tapped = it
                        model.aimAt(it.x / size.width, it.y / size.height)
                    },
                )
            },
        ) {
            if (model.pro) drawGuides(model, hud)
            // The scanner sees the 3:4 middle of a taller picture.
            val seen = minOf(1f, aspect * 4 / 3)
            fun box(b: NormRect): Rect {
                val top = size.height * (1 - seen) / 2
                return Rect(b.left * size.width, top + b.top * size.height * seen, b.right * size.width, top + b.bottom * size.height * seen)
            }
            if (model.tab == Tab.SCAN) detections.mapNotNull { it.box }.forEach { b ->
                val r = box(b)
                drawRect(hud.accent, r.topLeft, r.size, style = Stroke(hud.line.toPx() * 1.5f))
            }
            drawCrop(model, hud)
            if (hud.config.focus.showFaces) faces.value.let { f ->
                f.boxes.forEach { drawFace(it, hud.text.copy(alpha = 0.5f), hud.line.toPx()) }
                f.followed?.let { drawFace(it, hud.accent, hud.line.toPx() * 2) }
            }
            tapped?.let { drawRect(hud.accent, it - Offset(32.dp.toPx(), 32.dp.toPx()), Extent(64.dp.toPx(), 64.dp.toPx()), style = Stroke(hud.line.toPx())) }
        }
        SmallScreens(model)
        Aids(model)
        FocusLock(model)
        model.countdown?.let { Text("$it", Modifier.align(Alignment.Center), style = hud.title.copy(fontSize = hud.title.fontSize * 5)) }
    }
}

/** Only the corners, so that the outline does not hide the face. */
private fun DrawScope.drawFace(b: FrameRect, color: Color, width: Float) {
    val l = b.left * size.width
    val t = b.top * size.height
    val r = l + b.width * size.width
    val d = t + b.height * size.height
    val arm = minOf(r - l, d - t) * 0.22f
    for ((x, dx) in listOf(l to arm, r to -arm)) for ((y, dy) in listOf(t to arm, d to -arm)) {
        drawLine(color, Offset(x, y), Offset(x + dx, y), width)
        drawLine(color, Offset(x, y), Offset(x, y + dy), width)
    }
}

/** Says that a point is locked, and lets go of it when tapped. */
@Composable
private fun BoxScope.FocusLock(model: CameraModel) {
    val controls by model.system.camera.controls.collectAsStateWithLifecycle()
    if ((controls.focus as? FocusControl.Point)?.locked != true) return
    val telemetry by model.system.camera.telemetry.collectAsStateWithLifecycle()
    Pill(if (telemetry?.exposureHeld == true) "Focus locked" else "Focusing", model.system::focusAuto, Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.5f)), icon = "focus", active = true)
}

/** Names and outlines for the pictures that the GPU draws. A tap makes one large and back again. */
@Composable
private fun BoxScope.SmallScreens(model: CameraModel) {
    val hud = LocalHud.current
    // Read so that this follows every change that moves the screens.
    val features by model.system.features.collectAsStateWithLifecycle()
    val shown = remember(hud.config.monitoring, features, model.pro, model.screensOn, model.expanded, model.covered, model.tab) { model.screens() }
    BoxWithConstraints(Modifier.matchParentSize()) {
        shown.forEach { screen ->
            val r = screen.rect
            Box(
                Modifier.offset(maxWidth * r.left, maxHeight * r.top).size(maxWidth * r.width, maxHeight * r.height)
                    .border(hud.line, if (screen.kind == model.expanded) hud.accent else hud.focus)
                    .clickable(onClickLabel = "Change size") { model.expand(screen.kind) },
            ) { Text(screen.kind.label, Modifier.background(hud.background.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp), style = hud.caption, color = hud.text, maxLines = 1) }
        }
    }
}

/** The level, and the way through a panorama. Both follow the gyroscope. */
@Composable
private fun BoxScope.Aids(model: CameraModel) {
    val hud = LocalHud.current
    val panorama by model.system.panorama.collectAsStateWithLifecycle()
    val state = panorama?.takeIf { !it.finishing }
    if (state == null && !(model.pro && model.levelOn)) return
    val motion by model.system.motion.view.collectAsStateWithLifecycle()
    val (quat, view) = motion ?: return
    Canvas(Modifier.matchParentSize()) {
        val lens = state?.lens
        if (state != null && lens != null) {
            val p = Projection(quat, lens)
            // What is not in the picture yet. The dots go as the photos are taken.
            for (i in state.open.indices step 3) p.screen(state.open, i, 0.02f) { x, y ->
                val at = Offset(x * size.width, y * size.height)
                drawCircle(hud.background.copy(alpha = 0.45f), 5.dp.toPx(), at)
                drawCircle(hud.text.copy(alpha = 0.85f), 2.5.dp.toPx(), at)
            }
            drawCircle(hud.text, 22.dp.toPx(), center, style = Stroke(2.dp.toPx()))
            val next = state.next
            if (next == null) {
                if (state.kind == PanoramaKind.SWEEP) for (side in listOf(-1f, 1f)) drawArrow(side, 0f, 2, hud)
            } else {
                val (degrees, right, up) = p.way(next)
                p.screen(next, 0) { x, y ->
                    val at = Offset(x * size.width, y * size.height)
                    drawLine(hud.accent.copy(alpha = 0.6f), center, at, 2.dp.toPx())
                    drawCircle(hud.accent, 14.dp.toPx(), at, style = Stroke(3.dp.toPx()))
                }
                // The further to go, the more of it.
                if (degrees > 4) drawArrow(right, -up, if (degrees > 45) 3 else if (degrees > 18) 2 else 1, hud)
            }
        } else {
            // The nearest quarter turn, so that it also works with the phone on its side.
            val off = (view.roll - Math.round(view.roll / 90) * 90).toFloat()
            val level = abs(off) < 0.7f
            val color = if (level) hud.accent else hud.text
            val half = size.width * 0.17f
            drawLine(hud.text.copy(alpha = 0.4f), center - Offset(half * 1.5f, 0f), center - Offset(half * 1.1f, 0f), 2.dp.toPx())
            drawLine(hud.text.copy(alpha = 0.4f), center + Offset(half * 1.1f, 0f), center + Offset(half * 1.5f, 0f), 2.dp.toPx())
            rotate(-off) { drawLine(color, center - Offset(half, 0f), center + Offset(half, 0f), 2.dp.toPx()) }
        }
    }
}

/** Chevrons from the middle outwards. [x] and [y] are a unit vector on the screen. */
private fun DrawScope.drawArrow(x: Float, y: Float, count: Int, hud: Hud) {
    val arm = 13.dp.toPx()
    for (i in 0 until count) {
        val tip = center + Offset(x, y) * (52.dp + 18.dp * i).toPx()
        for (side in listOf(-1f, 1f)) {
            val end = tip + Offset(-x - side * y, -y + side * x) * (arm * 0.75f)
            drawLine(hud.background.copy(alpha = 0.6f), tip, end, 8.dp.toPx(), StrokeCap.Round)
            drawLine(hud.accent, tip, end, 4.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** Darkens what the chosen photo shape cuts away. */
private fun DrawScope.drawCrop(model: CameraModel, hud: Hud) {
    if (model.pro && hud.config.monitoring.crosshair) {
        val arm = 14.dp.toPx()
        drawLine(hud.text, center - Offset(arm, 0f), center + Offset(arm, 0f), hud.line.toPx())
        drawLine(hud.text, center - Offset(0f, arm), center + Offset(0f, arm), hud.line.toPx())
    }
    val ratio = HudConfigCodec.ASPECTS[hud.config.capture.aspect] ?: return
    if (model.tab != Tab.PHOTO && model.tab != Tab.LONG) return
    val r = FrameGeometry.guide(size.width, size.height, 1 / ratio)
    val shade = hud.background.copy(alpha = 0.65f)
    if (r.left > 1) {
        drawRect(shade, Offset.Zero, Extent(r.left, size.height))
        drawRect(shade, Offset(r.left + r.width, 0f), Extent(size.width - r.left - r.width, size.height))
    }
    if (r.top > 1) {
        drawRect(shade, Offset.Zero, Extent(size.width, r.top))
        drawRect(shade, Offset(0f, r.top + r.height), Extent(size.width, size.height - r.top - r.height))
    }
}

private fun DrawScope.drawGuides(model: CameraModel, hud: Hud) {
    val line = hud.text.copy(alpha = 0.45f)
    val names = if (model.guidesOn) hud.config.monitoring.guides else emptyList()
    names.mapNotNull { it.toFloatOrNull() ?: if (it == "1:1") 1f else null }.forEach { ratio ->
        val r = FrameGeometry.guide(size.width, size.height, ratio)
        drawRect(line, Offset(r.left, r.top), Extent(r.width, r.height), style = Stroke(hud.line.toPx()))
    }
    if (model.gridOn || "thirds" in names) for (i in 1..2) {
        drawLine(line, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height))
        drawLine(line, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3))
    }
}

@Composable
private fun SnapTopBar(model: CameraModel, openSettings: () -> Unit) {
    val hud = LocalHud.current
    val controls by model.system.camera.controls.collectAsStateWithLifecycle()
    // Reading the features here redraws the bar when a new lens can do more or less.
    val features by model.system.features.collectAsStateWithLifecycle()
    val recording by model.system.recording.collectAsStateWithLifecycle()
    val room by roomLeft(model)
    val auto by model.system.auto.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val sound = model.tab == Tab.AUDIO
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { hud.config.layout.snapPills.filter { !sound || it == "timer" }.forEach { name ->
            when (name) {
                "auto" -> Pill(if (model.autoOn) auto?.scene?.label ?: "Auto" else "Auto off", { model.toggle("auto") }, icon = "auto", active = model.autoOn, description = "Automatic mode")
                "clear_text" -> if (model.tab == Tab.PHOTO || model.tab == Tab.SCAN) Pill("Clear text", { model.toggle("clear_text") }, icon = "clear_text", active = hud.config.capture.clearText)
                "flash" -> Pill(
                    controls.flash.name.lowercase().replaceFirstChar(Char::uppercase),
                    {
                        val state = model.state(Feature.FLASH)
                        val steps = if (model.tab.tall) listOf(FlashControl.OFF, FlashControl.TORCH) else FlashControl.entries
                        if (!state.usable) model.message = state.reason
                        else model.system.camera.setControls { it.copy(flash = steps[(steps.indexOf(it.flash) + 1) % steps.size]) }
                    },
                    icon = "bolt", active = controls.flash != FlashControl.OFF, available = features[Feature.FLASH]?.usable == true,
                )
                "ev" -> {
                    val steps = (controls.exposure as? ExposureControl.Auto)?.evSteps ?: 0
                    Pill(evLabel(steps, model.system.caps?.evStepSize ?: 0.0), { model.openPanel("ev") }, icon = "ev", active = model.panel == "ev" || steps != 0)
                }
                "aspect" -> if (!model.tab.tall) Pill(hud.config.capture.aspect, { model.toggle("aspect") }, icon = "aspect", active = hud.config.capture.aspect != "4:3")
                "style" -> Pill("Style", { model.openPanel("style") }, icon = "style", active = model.panel == "style" || !model.style.isNeutral)
                "timer" -> Pill(hud.config.capture.timerSeconds.takeIf { it > 0 }?.let(::timerLabel), { model.toggle("timer") }, icon = "timer", description = "Self-timer", active = hud.config.capture.timerSeconds > 0)
                "audio" -> if (model.tab.tall) Pill("Sound", { model.openPanel("audio") }, icon = "audio", active = model.panel == "audio")
            }
        } }
        if ("storage" in hud.config.layout.snapPills) room?.let { (caption, value) -> Cell(caption, value, active = false, available = true) {} }
        if (recording.active && !sound) Text(if (recording.saving) "Saving" else StorageEstimator.label(recording.seconds), style = hud.number, color = hud.accent)
        Pill(null, openSettings, icon = "gear", description = "Settings")
    }
}

@Composable
private fun BottomBar(model: CameraModel, edit: (Uri) -> Unit, modifier: Modifier) {
    val hud = LocalHud.current
    val lens by model.system.lens.collectAsStateWithLifecycle()
    val recording by model.system.recording.collectAsStateWithLifecycle()
    val panorama by model.system.panorama.collectAsStateWithLifecycle()
    val exposure by model.system.longExposure.collectAsStateWithLifecycle()
    val working = recording.active || panorama != null || exposure != null
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        exposure?.preview?.let { Image(it.asImageBitmap(), "The exposure so far", Modifier.height(150.dp).panel(), contentScale = ContentScale.Fit) }
        when {
            model.panel == "style" -> StylePanel(model)
            model.panel == "audio" -> SoundPanel(model)
            model.pro && model.tab != Tab.AUDIO && panorama == null -> ProDeck(model)
        }
        ModePanel(model)
        val facing = model.system.caps?.facing
        val lenses = remember(facing) { facing?.let(model.system::lenses).orEmpty() }
        if (!model.pro && lenses.size > 1 && model.tab != Tab.AUDIO && model.tab != Tab.DUAL) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            lenses.forEach { Pill(it.label, { model.select(it) }, active = it == lens) }
        }
        val controls = listOf<@Composable () -> Unit>(
            { Thumbnail(model.lastSaved) { if (!model.busy) edit(it) } },
            { Shutter(model, working) },
            { if (model.tab == Tab.AUDIO) Spacer(Modifier.size(50.dp)) else Pill(null, model::flip, icon = "flip", description = "Switch camera") },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            (if (hud.config.layout.leftHanded) controls.reversed() else controls).forEach { it() }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val features by model.system.features.collectAsStateWithLifecycle()
            val strip = rememberLazyListState()
            val tabs = hud.config.layout.modes.mapNotNull { id -> Tab.entries.firstOrNull { it.id == id } }
            LaunchedEffect(model.tab, tabs) { strip.animateScrollToItem((tabs.indexOf(model.tab) - 1).coerceAtLeast(0)) }
            LazyRow(Modifier.weight(1f), strip, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tabs) { tab -> Pill(tab.label, { model.select(tab) }, active = model.tab == tab, available = tab.needs?.let { features[it]?.usable } != false) }
            }
            if (model.tab != Tab.AUDIO) Pill(if (model.pro) "SNAP" else "PRO", model::togglePro, icon = if (model.pro) "camera" else "film")
        }
    }
}

@Composable
private fun Shutter(model: CameraModel, recording: Boolean) {
    val hud = LocalHud.current
    val haptics = LocalHapticFeedback.current
    val color = if (model.tab.tall || recording) hud.accent else hud.text
    Box(
        Modifier.size(74.dp).border(3.dp, hud.text, CircleShape).padding(8.dp)
            .semantics {
                role = Role.Button
                contentDescription = if (recording) "Stop" else if (model.tab.tall) "Record" else "Take photo"
                onClick {
                    model.shutter()
                    true
                }
            }
            .pointerInput(model.tab) {
                var holding = false
                detectTapGestures(
                    onLongPress = {
                        if (model.tab == Tab.PHOTO && !model.busy) {
                            holding = true
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            model.quickTake(true)
                        }
                    },
                    onPress = {
                        tryAwaitRelease()
                        if (holding) model.quickTake(false)
                        holding = false
                    },
                    onTap = {
                        if (hud.config.behavior.haptics) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        model.shutter()
                    },
                )
            },
        Alignment.Center,
    ) {
        Box(Modifier.size(if (recording) 28.dp else 58.dp).background(color, if (recording) RoundedCornerShape(6.dp) else CircleShape))
    }
}

@Composable
private fun Thumbnail(uri: Uri?, edit: (Uri) -> Unit) {
    val hud = LocalHud.current
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, uri) {
        value = if (uri == null || Build.VERSION.SDK_INT < 29) null else withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(uri, Size(160, 160), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(
        Modifier.size(50.dp).panel().clickable(enabled = uri != null, onClickLabel = "Edit the last capture") {
            // Sound has nothing to edit here.
            val type = uri?.let(context.contentResolver::getType).orEmpty()
            if (uri != null && !type.startsWith("audio/")) edit(uri) else context.open(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        },
        Alignment.Center,
    ) {
        picture?.let { Image(it, "Last capture", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: HudIcon("camera", if (uri == null) hud.outline else hud.text)
    }
}

private fun android.content.Context.open(intent: Intent) = runCatching { startActivity(intent) }.isSuccess

@Composable
private fun ScanPill(model: CameraModel, open: (Detection) -> Unit) {
    val detections by model.system.detections.collectAsStateWithLifecycle()
    // Text is everywhere, so outside scan mode only codes are worth interrupting for.
    val shown = detections.filter { model.tab == Tab.SCAN || it.kind != DetectionKind.TEXT }.sortedBy { it.kind.ordinal }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        shown.take(4).forEach { d ->
            Pill(d.value.replace('\n', ' '), { open(d) }, Modifier.widthIn(max = 220.dp), icon = if (d.kind == DetectionKind.TEXT) "focus" else "scan", active = true)
        }
    }
}

@Composable
private fun ResultCard(model: CameraModel, detection: Detection, modifier: Modifier, close: () -> Unit) {
    val hud = LocalHud.current
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val product by model.system.product.collectAsStateWithLifecycle()
    val code = if (detection.kind == DetectionKind.PRODUCT_BARCODE) Gtin.classify(detection.value, detection.upcE) else null
    // Only web addresses. A code must not be able to dial, send a message or open another app.
    val link = detection.value.takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
    Column(modifier.fillMaxWidth().padding(8.dp).panel().clickable(enabled = false) {}.padding(16.dp), Arrangement.spacedBy(8.dp)) {
        val answer = product?.takeIf { (code as? GtinResult.Product)?.code == it.code }
        val (title, detail) = when (code) {
            is GtinResult.Product -> when (val r = answer?.result) {
                is LookupResult.Found -> (r.product.name ?: "Unnamed product") to
                    listOfNotNull(r.product.brand, r.product.category, r.product.source).joinToString("\n")
                LookupResult.Unknown -> "Not in the product database" to "The barcode is valid, but nobody has added this product yet."
                is LookupResult.Unavailable -> "Could not look this up" to "You may be offline, or the free service is busy."
                null -> if (answer != null) "Looking it up" to "" else "Product barcode" to "Online lookup is off."
            }
            is GtinResult.StoreInternal -> "Store label" to "A shop printed this code for its own use, so no database knows it."
            is GtinResult.Publication -> "Book or magazine" to "This is an ISBN or ISSN."
            else -> (if (link != null) "Link" else "Scanned text") to ""
        }
        Text(title, style = hud.title)
        if (detail.isNotEmpty()) Text(detail, style = hud.body, color = hud.dim)
        Text(detection.value, style = hud.number, maxLines = 8, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (link != null) Pill("Open", { if (!context.open(Intent(Intent.ACTION_VIEW, Uri.parse(link)))) model.message = "No app can open this link" }, active = true)
            Pill("Copy", { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Scan", detection.value).toClipEntry()) } })
            Pill("Close", close)
        }
    }
}

@Composable
private fun Status(model: CameraModel, askPermissions: () -> Unit, modifier: Modifier) {
    val hud = LocalHud.current
    val state by model.system.cameraState.collectAsStateWithLifecycle()
    LaunchedEffect(model.message) {
        if (model.message != null) delay(4_000)
        model.message = null
    }
    Column(modifier.padding(24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        (state as? CameraState.Failed)?.let {
            Column(Modifier.panel().padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Text(it.message, style = hud.body)
                if (it.recoverable) Pill("Allow or try again", askPermissions, active = true)
            }
        }
        model.message?.let { Text(it, Modifier.panel().padding(12.dp), style = hud.body) }
    }
}

fun evLabel(steps: Int, stepSize: Double): String {
    val tenths = Math.round(steps * stepSize * 10)
    return "${if (tenths > 0) "+" else if (tenths < 0) "-" else ""}${abs(tenths) / 10}.${abs(tenths) % 10}"
}
