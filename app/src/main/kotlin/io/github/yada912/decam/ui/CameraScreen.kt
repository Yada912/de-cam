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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import io.github.yada912.decam.Tab
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.frame.FrameGeometry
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
fun CameraScreen(model: CameraModel, askPermissions: () -> Unit) {
    val hud = LocalHud.current
    var settings by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Detection?>(null) }
    BackHandler(settings || opened != null || model.panel != null) {
        if (settings) settings = false else if (opened != null) opened = null else model.panel?.let { model.openPanel(it) }
    }
    Box(Modifier.fillMaxSize().background(hud.background).safeDrawingPadding()) {
        Viewfinder(model, Modifier.align(if (model.tab == Tab.VIDEO) Alignment.Center else BiasTop))
        val fade = tween<Float>(hud.config.behavior.animationMs)
        AnimatedVisibility(model.chrome, Modifier.fillMaxSize(), fadeIn(fade), fadeOut(fade)) {
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.pro) ProTopBar(model) { settings = true } else SnapTopBar(model) { settings = true }
                    ControlPanel(model)
                    ScanPill(model) { opened = it }
                }
                BottomBar(model)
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
    var tapped by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(tapped) {
        delay(1_200)
        tapped = null
    }
    val aspect = if (model.tab == Tab.VIDEO) 9f / 16 else 3f / 4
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
                    onTap = {
                        tapped = it
                        model.system.focusAt(it.x / size.width, it.y / size.height)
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
            tapped?.let { drawRect(hud.accent, it - Offset(32.dp.toPx(), 32.dp.toPx()), Extent(64.dp.toPx(), 64.dp.toPx()), style = Stroke(hud.line.toPx())) }
        }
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
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        hud.config.layout.snapPills.forEach { name ->
            when (name) {
                "flash" -> Pill(
                    controls.flash.name.lowercase().replaceFirstChar(Char::uppercase),
                    {
                        val state = model.state(Feature.FLASH)
                        val steps = if (model.tab == Tab.VIDEO) listOf(FlashControl.OFF, FlashControl.TORCH) else FlashControl.entries
                        if (!state.usable) model.message = state.reason
                        else model.system.camera.setControls { it.copy(flash = steps[(steps.indexOf(it.flash) + 1) % steps.size]) }
                    },
                    icon = "bolt", active = controls.flash != FlashControl.OFF, available = features[Feature.FLASH]?.usable == true,
                )
                "ev" -> {
                    val steps = (controls.exposure as? ExposureControl.Auto)?.evSteps ?: 0
                    Pill(evLabel(steps, model.system.caps?.evStepSize ?: 0.0), { model.openPanel("ev") }, icon = "ev", active = model.panel == "ev" || steps != 0)
                }
                "aspect" -> Pill("4:3", { model.message = "Photos are saved in full 4:3. A 16:9 crop is not built yet." }, icon = "aspect", available = false)
                "live" -> Pill("Live", { model.message = "Live photos are not built yet." }, icon = "live", available = false)
            }
        }
        Spacer(Modifier.weight(1f))
        if (recording.active) Text(if (recording.saving) "Saving" else StorageEstimator.label(recording.seconds), style = hud.number, color = hud.accent)
        Pill(null, openSettings, icon = "gear", description = "Settings")
    }
}

@Composable
private fun BottomBar(model: CameraModel) {
    val hud = LocalHud.current
    val lens by model.system.lens.collectAsStateWithLifecycle()
    val recording by model.system.recording.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        if (model.pro) ProDeck(model)
        val facing = model.system.caps?.facing
        val lenses = remember(facing) { facing?.let(model.system::lenses).orEmpty() }
        if (!model.pro && lenses.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            lenses.forEach { Pill(it.label, { model.select(it) }, active = it == lens) }
        }
        val controls = listOf<@Composable () -> Unit>(
            { Thumbnail(model.lastSaved) },
            { Shutter(model, recording.active) },
            { Pill(null, model::flip, icon = "flip", description = "Switch camera") },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            (if (hud.config.layout.leftHanded) controls.reversed() else controls).forEach { it() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { tab -> Pill(tab.name, { model.select(tab) }, active = model.tab == tab) }
            Pill(if (model.pro) "SNAP" else "PRO", model::togglePro, icon = if (model.pro) "camera" else "film")
        }
    }
}

@Composable
private fun Shutter(model: CameraModel, recording: Boolean) {
    val hud = LocalHud.current
    val haptics = LocalHapticFeedback.current
    val color = if (model.tab == Tab.VIDEO || recording) hud.accent else hud.text
    Box(
        Modifier.size(74.dp).border(3.dp, hud.text, CircleShape).padding(8.dp)
            .semantics {
                role = Role.Button
                contentDescription = if (recording) "Stop recording" else if (model.tab == Tab.VIDEO) "Record" else "Take photo"
                onClick {
                    model.shutter()
                    true
                }
            }
            .pointerInput(model.tab) {
                var holding = false
                detectTapGestures(
                    onLongPress = {
                        if (model.tab == Tab.PHOTO && !model.system.recording.value.active) {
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
private fun Thumbnail(uri: Uri?) {
    val hud = LocalHud.current
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, uri) {
        value = if (uri == null || Build.VERSION.SDK_INT < 29) null else withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(uri, Size(160, 160), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(
        Modifier.size(50.dp).panel().clickable(enabled = uri != null, onClickLabel = "Open the last capture") {
            context.open(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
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
